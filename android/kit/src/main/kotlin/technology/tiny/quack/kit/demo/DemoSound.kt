package technology.tiny.quack.kit

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Soft quacks and voices, made from sine waves, so the demo has sound without any recordings. */
internal object DemoSound {
    const val RATE = 24_000

    /** A tone that glides from one pitch to another, and when it starts and how long it is in seconds. */
    class Tone(val hz: Double, val to: Double, val at: Double, val long: Double)

    /** A quack is a few harmonics that glide down, with a little growl. */
    fun tones(notes: List<Tone>, volume: Double = 0.22): ShortArray {
        val out = DoubleArray((((notes.maxOfOrNull { it.at + it.long } ?: 0.0) + 0.05) * RATE).toInt())
        for (note in notes) {
            var phase = 0.0
            val first = (note.at * RATE).toInt()
            val n = (note.long * RATE).toInt()
            for (i in 0..<min(n, out.size - first)) {
                val t = i.toDouble() / n
                phase += 2 * PI * (note.hz + (note.to - note.hz) * t) / RATE
                val shape = min(1.0, t * 12) * (1 - t).pow(0.8)
                val growl = 1 + 0.25 * sin(2 * PI * 38 * i / RATE)
                out[first + i] += shape * growl * (sin(phase) + 0.5 * sin(2 * phase) + 0.28 * sin(3 * phase) + 0.12 * sin(5 * phase))
            }
        }
        return ShortArray(out.size) { ((out[it] * volume).coerceIn(-1.0, 1.0) * 32_000).toInt().toShort() }
    }
    private fun notes(name: String, variant: Int): List<Tone> {
        val up = if (variant == 0) 1.0 else 1.07
        fun tone(hz: Int, to: Int, at: Double, long: Double) = Tone(hz * up, to * up, at, long)
        return when (name) {
            "greet" -> listOf(tone(420, 520, 0.0, 0.13), tone(560, 430, 0.17, 0.22))
            "chirp" -> listOf(tone(880, 1250, 0.0, 0.09), tone(1000, 1350, 0.12, 0.1))
            "coo" -> listOf(tone(330, 270, 0.0, 0.5))
            "inquire" -> listOf(tone(430, 400, 0.0, 0.12), tone(430, 680, 0.15, 0.24))
            "peck" -> listOf(tone(620, 400, 0.0, 0.05), tone(620, 400, 0.12, 0.05), tone(640, 400, 0.24, 0.05))
            "bwep" -> listOf(tone(300, 720, 0.0, 0.16))
            "wheee" -> listOf(tone(500, 1100, 0.0, 0.45), tone(1100, 900, 0.42, 0.35))
            "alarm" -> listOf(Tone(700.0, 640.0, 0.0, 0.16), Tone(700.0, 640.0, 0.22, 0.16), Tone(700.0, 640.0, 0.44, 0.16))
            "sad", "devastated" -> listOf(Tone(420.0, 330.0, 0.0, 0.35), Tone(380.0, 270.0, 0.45, 0.5), Tone(330.0, 220.0, 1.1, 0.7))
            "angry", "defiant" -> listOf(Tone(360.0, 260.0, 0.0, 0.18), Tone(380.0, 250.0, 0.26, 0.2), Tone(400.0, 240.0, 0.54, 0.3))
            "laugh", "excited" -> (0..5).map { Tone(520.0 + it % 2 * 90, 400.0, it * 0.16, 0.12) }
            else -> listOf(Tone(440.0, 540.0, 0.0, 0.14), Tone(520.0, 430.0, 0.22, 0.2))
        }
    }

    private fun little(size: Int) = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
    fun bytes(samples: ShortArray): ByteArray = little(samples.size * 2).also { to -> samples.forEach(to::putShort) }.array()
    fun wav(name: String, variant: Int): ByteArray {
        val sound = bytes(tones(notes(name, variant)))
        fun ByteBuffer.put(text: String) = put(text.encodeToByteArray())
        return little(44 + sound.size).put("RIFF").putInt(36 + sound.size).put("WAVEfmt ").putInt(16).putShort(1).putShort(1)
            .putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16).put("data").putInt(sound.size).put(sound).array()
    }

    /** How loud a piece of sound is, 0…1. */
    fun level(sound: ByteArray): Double {
        val samples = ByteBuffer.wrap(sound).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
        if (!samples.hasRemaining()) return 0.0
        val n = samples.remaining()
        return sqrt((0..<n).sumOf { (samples[it] / 32768.0).pow(2) } / n)
    }
    /** A word as a duck would hum it: one soft note for each syllable, falling toward the end of the sentence. */
    fun speech(word: String, place: Double): ShortArray {
        var beats = 0
        var vowel = false
        for (letter in word.lowercase()) { val v = letter in "aeiouy"; if (v && !vowel) beats += 1; vowel = v }
        val seed = word.codePoints().toArray().fold(7) { sum, letter -> (sum * 31 + letter) and 0xFFFF }
        val ends = word.last() in ".!?"
        val count = max(1, min(4, beats))
        val notes = (0..<count).map { n ->
            val hz = 330.0 - 60 * place + ((seed shr (n * 3)) and 7) * 16
            Tone(hz, if (word.endsWith("?") && n == count - 1) hz * 1.35 else hz * if (ends) 0.78 else 0.94, n * 0.125, 0.15)
        }
        val rest = if (ends) 0.3 else if (word.last() in ",:") 0.16 else 0.02
        return tones(notes, 0.09).let { it.copyOf(it.size + (RATE * rest).toInt()) }
    }
}
