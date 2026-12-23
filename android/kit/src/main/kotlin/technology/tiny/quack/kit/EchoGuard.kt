package technology.tiny.quack.kit

import kotlin.math.pow

/** Tells a person who talks over the duck from the duck's own voice in the microphone. The same rule as the dashboard's. */
class EchoGuard(
    /**
     * The phone takes the duck's voice out of the microphone itself. Then everything is passed on, and this only notices
     * the interruption, sooner and more exactly than the speech model could.
     */
    val cancelled: Boolean = false,
) {
    enum class Verdict {
        /** Pass it on. */
        open,
        /** Only the duck's own voice. */
        echo,
        /** The person began to talk over the duck: stop the duck, then pass it on. */
        interrupt,
    }
    private var level = 0f
    private var loud = 0.0
    private var spoke = 0.0
    private var speaking = false
    private var open = false

    /** `level` is the loudness of a piece of `seconds`; `speaking` says whether the duck can be heard now. */
    fun check(level: Float, seconds: Double, speaking: Boolean): Verdict {
        if (!speaking) { this.speaking = false; open = false; return Verdict.open }
        if (!this.speaking) { this.speaking = true; loud = 0.0; spoke = 0.0 }
        if (open) return Verdict.open
        val quiet = if (cancelled) Verdict.open else Verdict.echo
        spoke += seconds
        if (spoke < 0.5) {
            // Learn how loud the duck itself arrives here.
            this.level = maxOf(this.level * 0.97f, level)
            return quiet
        }
        if (level > maxOf(0.02f, this.level * 2)) {
            loud += seconds
            // One loud click is not a person.
            open = loud >= 0.2
            return if (open) Verdict.interrupt else quiet
        }
        loud = maxOf(0.0, loud - seconds)
        this.level = maxOf(level, this.level * 0.5.pow(seconds / 1.5).toFloat())
        return quiet
    }
}
