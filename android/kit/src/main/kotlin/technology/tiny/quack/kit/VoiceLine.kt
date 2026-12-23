package technology.tiny.quack.kit

/**
 * The sound of a call, between the hardware and the dashboard. There is no hardware in it, so tests can talk to it.
 * [hear] runs on the microphone's thread, `speaker.pull` on the speaker's, the rest wherever the socket is read.
 * Neither of the first two asks for memory once the call runs.
 */
class VoiceLine(
    /** The rate at which the speaker plays. */
    rate: Double = 48_000.0,
) {
    val speaker = AudioPlayout(rate)

    private val lock = Any()
    private var outbox: AudioOutbox? = null
    private var input = 0.0
    private var up: AudioResampler? = null
    private var echo = EchoGuard()
    private val before = Kept((EARLY * 48_000).toInt() * 2 + 2 * FRAME)
    private var missed = Kept(0)
    // Memory for the piece at hand.
    private var pcm = ByteArray(2 * FRAME)
    private var none = ByteArray(2 * FRAME)
    private var still = FloatArray(FRAME)
    private var early = FloatArray(FRAME)

    /** Between an interruption and the next reply: nobody waits for the conversion of sound in here. */
    private val gate = Any()
    private var deaf = 0.0
    @Volatile private var down: AudioResampler? = null

    /** The phone takes the duck's voice out of the microphone itself, so everything heard goes to the dashboard. */
    var cancelsEcho: Boolean
        get() = synchronized(lock) { echo.cancelled }
        set(value) = synchronized(lock) { if (echo.cancelled != value) echo = EchoGuard(value) }
    /** The dashboard then receives silence, which keeps its sense of when a sentence ended. */
    @Volatile var muted = false
        set(value) = synchronized(lock) { field = value; if (value) { missed.clear(); before.clear() } }
    /** How loud the microphone is now, 0…1. Zero while muted. */
    @Volatile var level = 0f
        private set

    /** The call is up. What was said since the microphone opened goes out first. */
    internal fun open(input: Double, output: Double, into: AudioOutbox) {
        down = AudioResampler(output, speaker.rate)
        synchronized(gate) { deaf = 0.0 }
        synchronized(lock) {
            outbox = into; this.input = input
            up = null
            missed = Kept((input * HELD).toInt() * 2 + 2 * FRAME)
            before.each { sound, size, rate ->
                if (early.size < size / 2) early = FloatArray(size / 2)
                AudioPCM.samples(sound, size / 2, early)
                val made = convert(early, size / 2, rate)
                pass(pcm, made)
            }
            before.clear()
        }
    }
    /** The connection is gone. What was already received plays on, and new words wait for the next one. */
    internal fun close() {
        synchronized(gate) { deaf = 0.0 }
        synchronized(lock) { outbox = null; input = 0.0; missed.clear() }
    }

    /** The first `count` of `heard` came from the microphone. */
    fun hear(heard: FloatArray, rate: Double, count: Int = heard.size) {
        if (count <= 0 || rate <= 0) return
        val duck = speaker.speaking
        synchronized(lock) {
            if (muted && still.size < count) still = FloatArray(count)
            val samples = if (muted) still else heard
            level = AudioPCM.level(samples, count)
            if (outbox == null) {
                if (muted) return
                room(count)
                AudioPCM.data(samples, count, pcm)
                before.add(pcm, count * 2, rate)
                while (before.seconds > EARLY && before.pieces > 1) before.drop()
                return
            }
            val size = convert(samples, count, rate)
            if (size == 0) return
            when (echo.check(level, count / rate, duck)) {
                EchoGuard.Verdict.open -> { missed.clear(); pass(pcm, size) }
                EchoGuard.Verdict.echo -> {
                    missed.add(pcm, size, input)
                    while (missed.bytes > (input * HELD).toInt() * 2 && missed.pieces > 1) missed.drop()
                    pass(none, size)
                }
                EchoGuard.Verdict.interrupt -> {
                    cut()
                    missed.each { sound, held, _ -> pass(sound, held) }
                    missed.clear()
                    pass(pcm, size)
                }
            }
        }
    }
    /** Stops the duck in the middle of its reply, as talking over it does. */
    fun interrupt() = synchronized(lock) { if (outbox != null && speaker.unplayed > 0) cut() }

    /** Sound of the reply. For the one who reads the socket. */
    internal fun play(data: ByteArray) {
        if (synchronized(gate) { isDeaf }) return
        val sound = down?.invoke(AudioPCM.samples(data)) ?: return
        // It may have been interrupted while this was converted.
        synchronized(gate) { if (!isDeaf) speaker.push(sound) }
    }
    internal fun take(event: VoiceEvent) {
        when (event) {
            VoiceEvent.Flush -> synchronized(gate) { speaker.flush(); deaf = 0.0 }
            VoiceEvent.Reply -> synchronized(gate) { deaf = 0.0 }
            else -> {}
        }
    }
    private val isDeaf: Boolean get() = deaf > 0 && Clock.now() < deaf

    // With the lock held

    private fun room(samples: Int) { if (pcm.size < samples * 2) { pcm = ByteArray(samples * 2); none = ByteArray(samples * 2) } }
    /** Puts the sound into [pcm] as the dashboard wants it, and returns how many bytes that are. */
    private fun convert(samples: FloatArray, count: Int, rate: Double): Int {
        // Headphones that come or go bring another rate.
        val up = up?.takeIf { it.from == rate } ?: AudioResampler(rate, input).also { up = it }
        val made = up.run(samples, count)
        room(made)
        AudioPCM.data(up.out, made, pcm)
        return made * 2
    }
    private fun pass(sound: ByteArray, size: Int) {
        val outbox = outbox ?: return
        if (outbox.bytes >= MOST) return
        var from = 0
        while (from < size) { val n = minOf(FRAME, size - from); outbox.put(sound, from, n); from += n }
    }
    private fun cut() {
        // The rest of this reply is still on its way. It ends with `flush`, or with the next `reply`.
        val unheard = synchronized(gate) { deaf = Clock.now() + 4; speaker.flush() }
        // The dashboard keeps only what was heard of the reply in the conversation.
        outbox?.put(VoiceEvent.barge(unheard), urgent = true)
    }

    companion object {
        /** The largest piece of sound the dashboard accepts. */
        const val FRAME = 4096
        /** Words kept while the call is not up yet, in seconds. */
        internal const val EARLY = 3.0
        /** Without echo cancellation: sound held back before it is clear that a person speaks. Their first word is in it. */
        internal const val HELD = 0.4
        /** More than this waiting means the network cannot follow. */
        internal const val MOST = 200_000
    }
}

/** The last moments of sound, piece by piece, in memory that is there from the start. The oldest piece makes room. */
private class Kept(private val room: Int) {
    private val data = ByteArray(room)
    private val sizes = IntArray(1024)
    private val rates = DoubleArray(1024)
    private var first = 0
    private var from = 0
    private var one = ByteArray(2 * VoiceLine.FRAME)
    var pieces = 0; private set
    var bytes = 0; private set
    var seconds = 0.0; private set

    fun add(sound: ByteArray, size: Int, rate: Double) {
        if (size > room) return
        while (bytes + size > room || pieces == sizes.size) drop()
        val at = (from + bytes) % room
        val whole = minOf(size, room - at)
        sound.copyInto(data, at, 0, whole)
        sound.copyInto(data, 0, whole, size)
        val last = (first + pieces) % sizes.size
        sizes[last] = size; rates[last] = rate
        pieces += 1; bytes += size; seconds += size / 2 / rate
        if (one.size < size) one = ByteArray(size)
    }
    fun drop() {
        val size = sizes[first]
        seconds -= size / 2 / rates[first]
        from = (from + size) % room; first = (first + 1) % sizes.size
        pieces -= 1; bytes -= size
    }
    fun clear() { first = 0; from = 0; pieces = 0; bytes = 0; seconds = 0.0 }
    /** The oldest first. The bytes are only valid until the next piece. */
    inline fun each(body: (ByteArray, Int, Double) -> Unit) {
        var at = from
        for (i in 0..<pieces) {
            val n = (first + i) % sizes.size
            val whole = minOf(sizes[n], room - at)
            data.copyInto(one, 0, at, at + whole)
            data.copyInto(one, whole, 0, sizes[n] - whole)
            at = (at + sizes[n]) % room
            body(one, sizes[n], rates[n])
        }
    }
}
