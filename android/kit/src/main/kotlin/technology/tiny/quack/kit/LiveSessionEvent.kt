package technology.tiny.quack.kit

/** The first message over `/ws/thinker`: who asks, which duck, and how often it may think. */
data class LiveSessionStart(val peer: String, val duck: String, val epoch: Int, val seconds: Int) : Writes {
    override val json: JSON get() = json("peer" to peer, "duck" to duck, "epoch" to epoch, "seconds" to seconds)

    companion object : Reads<LiveSessionStart> {
        /** Seconds between turns. The first one is as fast as it can. */
        val paces = listOf(4, 6, 15, 30, 60)
        /** Turns a minute at most. Each one is paid. */
        fun turns(every: Int): Int = 60 / maxOf(1, every)
        override fun read(json: JSON): LiveSessionStart? = LiveSessionStart(
            json["peer"].string ?: return null, json["duck"].string ?: return null, json["epoch"].int ?: return null, json["seconds"].int ?: return null,
        )
    }
}

/** What the Thinker did in one turn: a gesture of the duck and a line for the person. */
data class LiveSessionReaction(
    val turn: Int,
    val expression: String,
    val message: String,
    val frames: Int = 0,
    /** The processing speed the model was billed at, or "". */
    val tier: String = "",
    /** Another turn is being thought about already. */
    val analyzing: Boolean = false,
) {
    val id: Int get() = turn
}

sealed interface LiveSessionEvent {
    data class Ready(
        /** Packets a second, and the sample rate of their sound. */
        val fps: Int,
        val rate: Int,
        /** Largest message, and largest picture. */
        val chunk: Int,
        val picture: Int,
        /** The duck hears through its own microphone, so this phone's stays off. */
        val duckListens: Boolean,
    ) : LiveSessionEvent {
        /** Bytes of sound in every packet. The dashboard refuses any other length. */
        val soundBytes: Int get() = rate / fps * 2
    }
    data class Thinking(val turn: Int) : LiveSessionEvent
    /** The dashboard asks whether this phone is still there before the duck moves. */
    data class Confirm(val id: String) : LiveSessionEvent
    data class Reaction(val reaction: LiveSessionReaction) : LiveSessionEvent
    data class Retry(val seconds: Double) : LiveSessionEvent
    data object Stale : LiveSessionEvent
    data class End(val text: String) : LiveSessionEvent
    data class Other(val type: String) : LiveSessionEvent

    companion object {
        fun parse(text: String): LiveSessionEvent? {
            val j = JSON.parse(text) ?: return null
            return when (val type = j["type"].string ?: return null) {
                "ready" -> {
                    val fps = j["fps"].int ?: return null
                    val rate = j["rate"].int ?: return null
                    if (fps !in 1..30 || rate !in 8000..48000) return null
                    Ready(fps, rate, maxOf(1024, j["chunk_bytes"].int ?: 32768), maxOf(1024, j["jpeg_bytes"].int ?: 262_144), j["microphone"].string == "duck")
                }
                "thinking" -> Thinking(j["turn"].int ?: 0)
                "confirm" -> Confirm(j["id"].string ?: return null)
                "reaction" -> Reaction(LiveSessionReaction(
                    j["turn"].int ?: 0, j["expression"].string ?: "", j["message"].string ?: "", j["frames"].int ?: 0, j["tier"].string ?: "", j["analyzing"].bool ?: false,
                ))
                "retry" -> Retry(j["seconds"].double ?: 0.0)
                "stale" -> Stale
                "end" -> End(j["text"].string ?: "")
                else -> Other(type)
            }
        }
    }
}

/** Cuts sound into the packets the Thinker wants, each with a picture. */
class LiveSessionPacker(
    private val ready: LiveSessionEvent.Ready,
    /** Gets the sound of every full packet. The bytes are only valid until it returns: the same memory takes the next one. */
    private val full: (ByteArray) -> Unit,
) {
    private var convert: AudioResampler? = null
    private var pcm = ByteArray(8192)
    private val packet = ByteArray(ready.soundBytes)
    private var filled = 0

    /** Adds the first `count` samples from the microphone. */
    fun add(samples: FloatArray, rate: Double, count: Int = samples.size) {
        val convert = convert?.takeIf { it.from == rate } ?: AudioResampler(rate, ready.rate.toDouble()).also { convert = it }
        val size = convert.run(samples, count) * 2
        if (pcm.size < size) pcm = ByteArray(size)
        AudioPCM.data(convert.out, size / 2, pcm)
        var from = 0
        while (from < size) {
            val n = minOf(packet.size - filled, size - from)
            pcm.copyInto(packet, filled, from, from + n)
            filled += n; from += n
            if (filled == packet.size) { filled = 0; full(packet) }
        }
    }
    companion object {
        /** Length, sound and picture, in messages the dashboard accepts. */
        fun messages(sound: ByteArray, picture: ByteArray, chunk: Int): List<ByteArray> {
            val size = sound.size + picture.size
            val packet = ByteArray(4 + size)
            for (i in 0..3) packet[i] = (size shr (24 - 8 * i)).toByte()
            sound.copyInto(packet, 4)
            picture.copyInto(packet, 4 + sound.size)
            return (packet.indices step chunk).map { packet.copyOfRange(it, minOf(it + chunk, packet.size)) }
        }
    }
}
