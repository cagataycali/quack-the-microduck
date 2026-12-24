package technology.tiny.quack.kit

/**
 * The ducks at one moment, and which of them are meant. [Flock] has two of these: one with everything, which changes
 * about 15 times a second, and [Flock.calm].
 */
data class Flockmates(val about: List<About>, val live: Map<String, Live>, val open: String?, val left: Set<String>) {
    val ducks: List<Duck> get() = about.map { Duck(it, live[it.id] ?: Live()) }
    fun duck(id: String): Duck? = about.firstOrNull { it.id == id }?.let { Duck(it, live[id] ?: Live()) }
    /** The one duck shown, when there is one. */
    val focus: Duck? get() = if (about.size == 1) duck(about[0].id) else open?.let(::duck)
    /** The ducks a command goes to. */
    val targets: List<Duck> get() = focus?.let(::listOf) ?: ducks.filter { it.id !in left }
}

/**
 * The same duck without its streaming readings: no joints, no movement, no sensors, no map, whole percents. What is
 * left says what the duck is doing and may do, and changes only when that does.
 */
internal val Live.calmed: Live
    get() = copy(
        joints = null, targets = null, velocities = null, currents = null, head = null, simPose = null, simBody = null, simRoom = null,
        t = 0.0, loop = null, move = null, safety = safety?.copy(gravity = null),
        health = health.copy(cpuTempC = null, motors = null, battery = health.battery?.let { Health.Battery(it.percent.rounded()) }),
        play = JSON.Null, sees = emptyList(), found = found?.let { Found(it.words) }, nearby = emptyList(), stance = Stance(), recording = recording?.let { 0.0 }, cue = null,
        control = control.copy(stamp = 0.0), map = null, depth = null, pad = null, updates = null, diagnostics = null, imu = null,
    )
