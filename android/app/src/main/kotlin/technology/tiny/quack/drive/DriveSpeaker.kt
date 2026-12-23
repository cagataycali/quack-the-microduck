package technology.tiny.quack.drive

import android.media.AudioAttributes
import android.media.MediaDataSource
import android.media.MediaPlayer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.kit.API
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.settings.Kept
import technology.tiny.quack.talk.Dictation

/** Plays the sounds of simulated ducks on this phone. A real duck has its own voice. */
object DriveSpeaker {
    var muted: Boolean
        get() = isMuted
        set(value) { isMuted = value; if (value) hush() }
    private val heard = mutableMapOf<String, Int>()
    private val players = mutableMapOf<String, MediaPlayer>()
    private val sounds = mutableMapOf<String, ByteArray>()

    data class Cue(val duck: String, val number: Int, val path: String, val volume: Double, val silent: Boolean)
    fun cues(ducks: List<Duck>): List<Cue> = ducks.mapNotNull { duck ->
        val cue = duck.live.cue ?: return@mapNotNull null
        Cue(duck.id, cue[0].int ?: return@mapNotNull null, cue[1].string ?: return@mapNotNull null, duck.live.volume ?: 70.0, duck.live.control.paused || !duck.live.online)
    }
    fun hear(cues: List<Cue>, api: API, scope: CoroutineScope) {
        for (cue in fresh(cues)) scope.launch { play(cue, api) }
    }
    /** The sounds that begin now. What is silent stops at once. */
    internal fun fresh(cues: List<Cue>): List<Cue> = cues.filter { cue ->
        if (cue.silent || muted) quiet(cue.duck)
        // The first number seen belongs to a sound from before this phone looked.
        val last = heard.put(cue.duck, cue.number)
        last != null && last != cue.number && !cue.silent && !muted && (cue.path.startsWith("/api/emotions/") || cue.path.startsWith("/api/sounds/"))
    }
    fun hush() = players.keys.toList().forEach(::quiet)
    private fun quiet(duck: String) { players.remove(duck)?.release() }

    private suspend fun play(cue: Cue, api: API) {
        val data = sounds[cue.path] ?: try { api.data(cue.path) } catch (e: CancellationException) { throw e } catch (_: Exception) { return }
        sounds[cue.path] = data
        // A chirp would end up in the text that is being dictated.
        if (heard[cue.duck] != cue.number || muted || Dictation.isListening) return
        quiet(cue.duck)
        val player = MediaPlayer()
        players[cue.duck] = player
        try {
            // It chirps along with whatever plays, and asks nobody to be quiet for it.
            player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            player.setDataSource(Bytes(data))
            val level = (cue.volume / 200).toFloat().coerceIn(0f, 1f)
            player.setVolume(level, level)
            player.setOnPreparedListener { it.start() }
            player.setOnCompletionListener { if (players[cue.duck] === it) quiet(cue.duck) }
            player.setOnErrorListener { it, _, _ -> if (players[cue.duck] === it) quiet(cue.duck); true }
            player.prepareAsync()
        } catch (_: Exception) { quiet(cue.duck) }
    }
    private class Bytes(private val data: ByteArray) : MediaDataSource() {
        override fun getSize() = data.size.toLong()
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= data.size) return -1
            val count = minOf(size, data.size - position.toInt())
            data.copyInto(buffer, offset, position.toInt(), position.toInt() + count)
            return count
        }
        override fun close() {}
    }
}
private var isMuted by Kept("mutedDucks", false, { it == "true" }, Boolean::toString)

/** Listens as long as the app is connected, and plays the sounds of simulated ducks. */
@Composable
fun DriveSpeakerView() {
    val flock = LocalFlock.current
    LaunchedEffect(flock) { snapshotFlow { DriveSpeaker.cues(flock.ducks) }.collect { DriveSpeaker.hear(it, flock.api, flock.scope) } }
}
