package technology.tiny.quack.kit

import kotlin.math.sqrt

/**
 * What the speaker still has to play. The dashboard sends a reply faster than it is spoken, but the first pieces come
 * unevenly, so playing begins a moment after the first piece, and again after a gap.
 *
 * The hardware pulls from its own thread; everything here is measured in samples, not by a clock. That thread never waits
 * for another one and never asks for memory: the others only append pieces and move marks, and it follows them.
 */
class AudioPlayout(val rate: Double = 48_000.0, lead: Double = 0.06) {
    /** `start` is where it begins, in samples since the first piece ever. */
    private class Piece(val samples: FloatArray, val start: Long) {
        @Volatile var next: Piece? = null
        val end: Long get() = start + samples.size
    }
    private val shortest = (rate * lead).toInt()
    private val longest = (rate * 0.24).toInt()
    private val fade = (rate * 0.005).toInt()
    private val stutter = (rate * 0.3).toInt()
    private val echo = (rate * 0.35).toInt()

    // Whoever brings or drops sound, one at a time.
    private val writers = Any()
    private var last = Piece(FloatArray(0), 0)
    @Volatile private var pushed = 0L
    /** Everything before this is not wanted any more. */
    @Volatile private var cut = 0L

    // The speaker's thread alone.
    private var piece = last
    private var at = 0L
    private var playing = false
    private var waited = 0
    private var faded = 0
    /** Samples to gather before playing begins. Grows when the network stutters. */
    private var gather = shortest
    @Volatile private var played = 0L
    /** Samples since the last sound came out of the speaker. */
    @Volatile private var quiet = (rate * 3600).toInt()

    /** How loud the speaker is now, 0…1. */
    @Volatile var level = 0f
        private set

    /** The samples belong to the playout afterwards. */
    fun push(samples: FloatArray) {
        if (samples.isEmpty()) return
        synchronized(writers) {
            val piece = Piece(samples, pushed)
            last.next = piece
            last = piece
            pushed = piece.end
        }
    }
    /** Fills the first `count` of `out`, with silence where there is nothing to play. For one thread. */
    fun pull(out: FloatArray, count: Int = out.size) {
        // One look at the marks: what comes later waits for the next time.
        val cut = cut
        val until = pushed
        var filled = 0
        if (cut > at) {
            // A few milliseconds fade out: cutting a wave in the middle clicks.
            while (playing && faded < fade && at < cut && filled < count) out[filled++] = sample() * (1 - faded++ / fade.toFloat())
            if (!playing || faded >= fade || at >= cut) {
                skip(cut)
                faded = 0; waited = 0; gather = shortest
                playing = playing && at < until
            }
        }
        if (at >= cut) {
            if (!playing && at < until) {
                // The end of a short reply may never fill the lead, so waiting that long is enough too.
                playing = until - at >= gather || waited >= gather
                waited += count
            }
            if (playing) {
                while (filled < count && at < until) {
                    val from = (at - piece.start).toInt()
                    val n = minOf(count - filled, piece.samples.size - from)
                    if (n <= 0) { piece = piece.next ?: break; continue }
                    System.arraycopy(piece.samples, from, out, filled, n)
                    filled += n; at += n
                }
                if (at >= until) { playing = false; waited = 0 }
            }
        }
        if (filled < count) out.fill(0f, filled, count)
        val still = quiet
        if (filled > 0) {
            // A short gap in the middle of speech was the network: gather more next time.
            if (still in 1..<stutter) gather = minOf(longest, gather * 2)
            quiet = count - filled
        } else quiet = if (still < Int.MAX_VALUE - count) still + count else still
        var sum = 0f
        for (i in 0..<filled) sum += out[i] * out[i]
        level = if (count > 0) sqrt(sum / count) else 0f
        played = at
    }
    private fun sample(): Float {
        while (at >= piece.end) piece = piece.next ?: return 0f
        return piece.samples[(at++ - piece.start).toInt()]
    }
    private fun skip(to: Long) {
        at = maxOf(at, to)
        while (piece.end <= at) piece = piece.next ?: return
    }

    /** Forgets what was not played yet, and returns how many seconds that was. */
    fun flush(): Double = synchronized(writers) { unplayed.also { cut = pushed } }
    /** Seconds not played yet. */
    val unplayed: Double get() = left / rate
    /** Something is being said, or was until just now: the sound needs a moment to leave the room. */
    val speaking: Boolean get() = left > 0 || quiet < echo
    private val left: Long
        get() {
            // This mark first: read the other way round, more could be played than was ever there.
            val gone = maxOf(played, cut)
            return maxOf(0, pushed - gone)
        }
}
