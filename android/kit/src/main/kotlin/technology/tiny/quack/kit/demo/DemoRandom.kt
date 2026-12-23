package technology.tiny.quack.kit

/** Random numbers that are the same in every run and on both kinds of phone, so screenshots can be repeated. */
internal class DemoRandom(seed: Long) {
    private var state = seed * GOLDEN or 1

    fun next(): Long {
        state += GOLDEN
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }
    /** `from` and `to` included. The high half of the number times 2⁵³ + 1, which is how Swift does it. */
    fun double(from: Double, to: Double): Double {
        val r = next()
        val low = r shl 53
        val carry = if (java.lang.Long.compareUnsigned(low + r, low) < 0) 1 else 0
        return (to - from) * ((r ushr 11) + carry) * UNIT + from
    }
    /** 0 until `n`. */
    fun below(n: Int): Int {
        val r = next()
        return (((r ushr 32) * n + (((r and 0xFFFFFFFFL) * n) ushr 32)) ushr 32).toInt()
    }
    fun <T : Any> pick(all: List<T>): T? = if (all.isEmpty()) null else all[below(all.size)]
    /** In Swift's order, too. */
    fun <T> shuffled(all: List<T>): List<T> {
        val out = all.toMutableList()
        for (i in 0 until out.size - 1) { val other = i + below(out.size - i); val one = out[i]; out[i] = out[other]; out[other] = one }
        return out
    }
    fun key(prefix: String = ""): String = prefix + java.lang.Long.toHexString(next()).padStart(16, '0')

    private companion object {
        const val GOLDEN = -0x61c8864680b583ebL
        const val UNIT = 1.0 / (1L shl 53)
    }
}
