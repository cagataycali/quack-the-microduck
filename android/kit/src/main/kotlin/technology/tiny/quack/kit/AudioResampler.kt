package technology.tiny.quack.kit

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Sound as the dashboard wants it: signed 16-bit little-endian, one channel. The functions with `into` use memory that is
 * there already, for the threads of the hardware.
 */
object AudioPCM {
    fun data(samples: FloatArray): ByteArray = ByteArray(samples.size * 2).also { data(samples, samples.size, it) }
    fun data(samples: FloatArray, count: Int, into: ByteArray) {
        for (i in 0..<count) {
            val v = samples[i]
            // A broken sample from the hardware must not become a loud crack.
            val whole = if (v.isFinite()) (v.coerceIn(-1f, 1f) * 32767).toInt() else 0
            into[i * 2] = whole.toByte()
            into[i * 2 + 1] = (whole shr 8).toByte()
        }
    }
    fun samples(data: ByteArray): FloatArray = FloatArray(data.size / 2).also { samples(data, it.size, it) }
    fun samples(data: ByteArray, count: Int, into: FloatArray) {
        for (i in 0..<count) into[i] = (data[i * 2 + 1].toInt() shl 8 or (data[i * 2].toInt() and 0xFF)) / 32768f
    }
    /** How loud it is, 0…1 (root mean square). */
    fun level(samples: FloatArray, count: Int = samples.size): Float {
        if (count <= 0) return 0f
        var sum = 0f
        for (i in 0..<count) sum += samples[i] * samples[i]
        val level = sqrt(sum / count)
        return if (level.isFinite()) level else 0f
    }
    /** Pieces of at most `limit` bytes, never cutting a sample in two. */
    fun split(data: ByteArray, limit: Int): List<ByteArray> {
        val step = maxOf(2, limit and 1.inv())
        return (data.indices step step).map { data.copyOfRange(it, min(it + step, data.size)) }
    }
}

/**
 * Changes the sample rate of a stream, piece by piece and without a click where the pieces meet.
 * A windowed sinc: simple averaging would fold hiss into the voice, which speech models hear.
 */
class AudioResampler(val from: Double, val to: Double) {
    private val step = from / to
    private val half = if (from == to) 0 else ceil(14 / min(1.0, to / from)).toInt()
    /** For every phase between two samples, the weight of each sample around it. */
    private val weights = if (from == to) FloatArray(0) else weights(half, min(1.0, to / from) * 0.94)
    /** What came before and is still needed, then the new piece. */
    private var rest = FloatArray(4096)
    private var kept = maxOf(0, half - 1)
    private var at = kept.toDouble()

    /** What [run] made. Valid until it runs again. */
    var out = FloatArray(4096)
        private set

    operator fun invoke(input: FloatArray): FloatArray = run(input).let { out.copyOf(it) }

    /** Takes the first `count` of `input` and returns how many samples are in [out] now. */
    fun run(input: FloatArray, count: Int = input.size): Int {
        if (from == to) {
            if (out.size < count) out = FloatArray(count)
            input.copyInto(out, 0, 0, count)
            return count
        }
        // Both grow with the first pieces, and then stay as they are.
        if (rest.size < kept + count) rest = rest.copyOf(maxOf(kept + count, rest.size * 2))
        val most = (count / step).toInt() + 2
        if (out.size < most) out = FloatArray(most)
        input.copyInto(rest, kept, 0, count)
        val size = kept + count
        val taps = 2 * half
        var made = 0
        while (at.toInt() + half < size) {
            val whole = at.toInt()
            val exact = (at - whole) * PHASES
            val phase = min(PHASES - 1, exact.toInt())
            val mix = (exact - phase).toFloat()
            val low = dot(whole - half + 1, phase * taps, taps)
            // Between usual rates every sample falls exactly on a phase.
            out[made++] = if (mix == 0f) low else low + (dot(whole - half + 1, (phase + 1) * taps, taps) - low) * mix
            at += step
        }
        // Keep what the next sample still needs.
        val used = min(maxOf(0, at.toInt() - half + 1), size)
        rest.copyInto(rest, 0, used, size)
        kept = size - used
        at -= used
        return made
    }
    private fun dot(from: Int, row: Int, taps: Int): Float {
        val a = rest
        val b = weights
        // Four sums at once: a processor adds them side by side.
        var s0 = 0f; var s1 = 0f; var s2 = 0f; var s3 = 0f
        var i = 0
        while (i + 3 < taps) {
            s0 += a[from + i] * b[row + i]; s1 += a[from + i + 1] * b[row + i + 1]
            s2 += a[from + i + 2] * b[row + i + 2]; s3 += a[from + i + 3] * b[row + i + 3]
            i += 4
        }
        while (i < taps) { s0 += a[from + i] * b[row + i]; i++ }
        return s0 + s1 + s2 + s3
    }

    private companion object {
        const val PHASES = 256
        fun weights(half: Int, pass: Double): FloatArray {
            val all = FloatArray((PHASES + 1) * 2 * half)
            val row = DoubleArray(2 * half)
            for (phase in 0..PHASES) {
                val shift = phase / PHASES.toDouble()
                for (tap in row.indices) {
                    val x = tap - half + 1 - shift
                    val sinc = if (x == 0.0) 1.0 else sin(PI * x * pass) / (PI * x * pass)
                    val edge = x / half
                    row[tap] = if (abs(edge) >= 1) 0.0 else sinc * (0.42 + 0.5 * cos(PI * edge) + 0.08 * cos(2 * PI * edge))
                }
                val sum = row.sum()
                for (tap in row.indices) all[phase * row.size + tap] = (row[tap] / sum).toFloat()
            }
            return all
        }
    }
}
