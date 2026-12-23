package technology.tiny.quack.call

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.AudioEffect
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.Args
import technology.tiny.quack.kit.AudioPlayout

/** Gets the microphone's sound on the hardware's thread. Not a Kotlin lambda, because that would box every number. */
internal fun interface Hears { fun hear(samples: FloatArray, count: Int, rate: Double) }

/**
 * The microphone and the speaker themselves. They open and close one after the other on a queue of their own, because
 * that takes long enough to make the screen stutter, and because a stop must never overtake a start.
 *
 * Each has a thread that asks for no memory while it runs, so nothing makes it wait.
 *
 * @param silenced Android gives the microphone's sound to somebody else, or gives it back. On the main thread.
 */
internal class AudioHardware(private val context: Context, private val silenced: (Boolean) -> Unit) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val queue = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + queue)

    /** The speaker's own rate. Any other would be converted on a slower way through Android. */
    val rate = manager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()?.takeIf { it in 8_000..192_000 } ?: 48_000
    private val burst = (manager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 0).coerceIn(rate / 500, rate / 50)

    @Volatile private var hears = emptyArray<Hears>()
    @Volatile private var speaker: AudioPlayout? = null
    /** When the microphone last delivered something, in nanoseconds. */
    @Volatile private var last = 0L
    /** Something came from the microphone since it was opened. */
    @Volatile var hasHeard = false; private set
    private var ears: Ears? = null
    private var mouth: Mouth? = null

    fun serve(hears: List<Hears>, speaker: AudioPlayout?) { this.hears = hears.toTypedArray(); this.speaker = speaker }
    /** Seconds since the microphone delivered anything. */
    val silence: Double get() = (SystemClock.elapsedRealtimeNanos() - last) / 1e9

    /** Opens both and says whether the phone takes its own sound out of the microphone. `route` runs between, on the queue. */
    suspend fun start(route: () -> Unit): Boolean = withContext(queue) {
        close()
        // During a phone call Android would only hand out silence.
        if (manager.mode == AudioManager.MODE_IN_CALL) throw PhoneAudio.Trouble.busy
        manager.mode = AudioManager.MODE_IN_COMMUNICATION
        route()
        last = SystemClock.elapsedRealtimeNanos(); hasHeard = false
        try {
            mouth = Mouth(track()).also(Thread::start)
            val ears = Ears(record()).also { ears = it; it.start() }
            Log.i(TAG, "Microphone on at $rate Hz, echo cancellation ${ears.cancels}")
            ears.cancels
        } catch (e: PhoneAudio.Trouble) { close(); throw e } catch (e: RuntimeException) { close(); throw PhoneAudio.Trouble.closed }
    }
    fun stop(route: () -> Unit) { scope.launch { close(); route(); manager.mode = AudioManager.MODE_NORMAL } }
    /** Something that must happen between two starts. */
    fun later(job: () -> Unit) { scope.launch { job() } }

    private fun close() { ears?.close(); ears = null; mouth?.close(); mouth = null }

    @Suppress("MissingPermission")
    private fun record(): AudioRecord {
        val least = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (least <= 0) throw PhoneAudio.Trouble("This device has no microphone that can be used now.")
        val record = AudioRecord.Builder()
            .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
            .setAudioFormat(format(AudioFormat.CHANNEL_IN_MONO))
            // Room for a moment in which the thread does not come to it, so that no word gets a hole.
            .setBufferSizeInBytes(max(least * 2, rate / 5 * 2)).build()
        if (record.state != AudioRecord.STATE_INITIALIZED) { record.release(); throw PhoneAudio.Trouble.closed }
        return record
    }
    private fun track(): AudioTrack {
        val least = max(AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), burst * 2 * 2)
        val track = AudioTrack.Builder()
            .setAudioAttributes(sound).setAudioFormat(format(AudioFormat.CHANNEL_OUT_MONO)).setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY).setBufferSizeInBytes(least * 2).build()
        if (track.state != AudioTrack.STATE_INITIALIZED) { track.release(); throw PhoneAudio.Trouble.closed }
        // As little as possible waits here, because an interruption cannot take it back. It grows when that was too little.
        if (track.performanceMode == AudioTrack.PERFORMANCE_MODE_LOW_LATENCY) track.setBufferSizeInFrames(burst * 2)
        if (Args.bool("silent")) track.setVolume(0f)
        return track
    }
    private fun format(channel: Int) = AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(channel).build()

    /** The microphone's thread. */
    private inner class Ears(private val record: AudioRecord) : Thread("Quack microphone") {
        private val raw = ShortArray(rate / 50)
        private val samples = FloatArray(raw.size)
        private val effects = listOfNotNull(
            effect { if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId) else null },
            effect { if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(record.audioSessionId) else null },
        )
        private val watch: Any? = if (Build.VERSION.SDK_INT >= 29) watch() else null
        val cancels = effects.any { it is AcousticEchoCanceler && it.enabled }
        @Volatile private var on = true

        init {
            try { record.startRecording() } catch (_: IllegalStateException) { free(); throw PhoneAudio.Trouble.closed }
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) { free(); throw PhoneAudio.Trouble.busy }
        }
        private fun effect(make: () -> AudioEffect?): AudioEffect? = try { make()?.apply { enabled = true } } catch (_: RuntimeException) { null }

        override fun run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            val rate = rate.toDouble()
            while (on) {
                val count = record.read(raw, 0, raw.size, AudioRecord.READ_BLOCKING)
                // Without sound the watch in PhoneAudio opens it again.
                if (count <= 0) { if (on) SystemClock.sleep(20); continue }
                last = SystemClock.elapsedRealtimeNanos(); hasHeard = true
                for (i in 0 until count) samples[i] = raw[i] / 32768f
                if (hums) hum(count)
                for (one in hears) one.hear(samples, count, rate)
            }
        }
        fun close() {
            on = false
            try { record.stop() } catch (_: IllegalStateException) {}
            finish()
            free()
        }
        private fun free() {
            if (Build.VERSION.SDK_INT >= 29) (watch as? AudioManager.AudioRecordingCallback)?.let(record::unregisterAudioRecordingCallback)
            effects.forEach(AudioEffect::release)
            record.release()
        }
        @RequiresApi(29)
        private fun watch() = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(all: List<AudioRecordingConfiguration>) {
                all.firstOrNull { it.clientAudioSessionId == record.audioSessionId }?.let { if (on) silenced(it.isClientSilenced) }
            }
        }.also { record.registerAudioRecordingCallback(context.mainExecutor, it) }

        /** The emulator hears nothing. `--ez hum true` talks for it. */
        private val hums = Args.bool("hum")
        private var hummed = 0L
        private fun hum(count: Int) {
            for (i in 0 until count) {
                val t = (hummed + i) / rate.toDouble()
                samples[i] = (0.09 * sin(2 * PI * 180 * t) * max(0.0, sin(2 * PI * 0.35 * t)) * (0.6 + 0.4 * sin(2 * PI * 4 * t))).toFloat()
            }
            hummed += count
        }
    }

    /** The speaker's thread. It always plays, silence too, so the first word of an answer does not wait for the hardware. */
    private inner class Mouth(private val track: AudioTrack) : Thread("Quack speaker") {
        private val samples = FloatArray(burst)
        private val raw = ShortArray(burst)
        @Volatile private var on = true

        override fun run() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            track.play()
            var gaps = track.underrunCount
            while (on) {
                val from = speaker
                if (from == null) samples.fill(0f) else from.pull(samples, burst)
                for (i in 0 until burst) raw[i] = (samples[i].coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                if (track.write(raw, 0, burst, AudioTrack.WRITE_BLOCKING) < 0) { if (on) SystemClock.sleep(20); continue }
                val now = track.underrunCount
                if (now == gaps) continue
                gaps = now
                // This phone is slower than hoped. A little more in store costs less than a crackle.
                if (track.bufferSizeInFrames < rate / 10) track.setBufferSizeInFrames(track.bufferSizeInFrames + burst)
            }
        }
        fun close() {
            on = false
            try { track.pause(); track.flush() } catch (_: IllegalStateException) {}
            finish()
            Log.i(TAG, "Speaker off after ${track.underrunCount} gaps, with room for ${track.bufferSizeInFrames * 1000 / rate} ms")
            track.release()
        }
    }

    companion object {
        private const val TAG = "QuackAudio"
        /** What the sound is, for Android's choice of volume and way. */
        val sound: AudioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        /** Hardware must not be freed under a thread that uses it. */
        private fun Thread.finish() { if (isAlive) join(1000) }
    }
}
