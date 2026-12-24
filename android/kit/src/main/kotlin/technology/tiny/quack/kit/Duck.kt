package technology.tiny.quack.kit

enum class Shell { cream, sky, lavender, graphite }
enum class Mode { sim, robot }

/** A move the duck has learned. */
data class Move(
    val name: String,
    val label: String,
    val seconds: Double = 1.0,
    val about: String = "",
    val source: String = "",
    /** False when it fell over in its rehearsal. */
    val trusted: Boolean = true,
    val travel: Double = 0.0,
    val height: Double = 0.0,
    /** True when it lay down on the way in its rehearsal and got up again. */
    val tipped: Boolean = false,
) : Writes {
    val id: String get() = name
    override val json: JSON
        get() = json("name" to name, "label" to label, "seconds" to seconds, "about" to about, "source" to source, "trusted" to trusted, "travel" to travel, "height" to height, "tipped" to tipped)

    companion object : Reads<Move> {
        override fun read(json: JSON): Move? {
            val name = json["name"].string ?: return null
            return Move(
                name, json["label"].string ?: name.titled, json["seconds"].double ?: 1.0, json["about"].string ?: "", json["source"].string ?: "",
                json["trusted"].bool ?: true, json["travel"].double ?: 0.0, json["height"].double ?: 0.0, json["tipped"].bool ?: false,
            )
        }
    }
}

/** Who a duck is. Changes rarely; arrives in the `flock` message. */
data class About(
    val id: String,
    val name: String,
    val color: Shell = Shell.cream,
    val mode: Mode = Mode.sim,
    val allowMotion: Boolean = false,
    val version: JSON = JSON.Null,
    /** The robot protocol the dashboard was made for; the robot's own is `version["api_version"]`. */
    val clientVersion: Int? = null,
    val beacon: Long? = null,
    val expressions: List<String> = emptyList(),
    val moves: List<Move> = emptyList(),
) {
    companion object : Reads<About> {
        override fun read(json: JSON): About? {
            val id = json["id"].string ?: return null
            return About(
                id, json["name"].string ?: id, json["color"].one() ?: Shell.cream, json["mode"].one() ?: Mode.robot, json["allow_motion"].bool ?: false,
                json["version"], json["client_version"].int, json["beacon"].long, json["expressions"].strings ?: emptyList(), json["moves"].list(Move) ?: emptyList(),
            )
        }
    }
}

data class Pose(val x: Double, val y: Double, val yaw: Double) {
    companion object : Reads<Pose> {
        override fun read(json: JSON): Pose? = Pose(json["x"].double ?: return null, json["y"].double ?: return null, json["yaw"].double ?: return null)
    }
}
data class Place(val name: String, val x: Double, val y: Double) : Writes {
    val id: String get() = name
    override val json: JSON get() = json("name" to name, "x" to x, "y" to y)
    companion object : Reads<Place> {
        override fun read(json: JSON): Place? = Place(json["name"].string ?: return null, json["x"].double ?: return null, json["y"].double ?: return null)
    }
}
/** Something the camera recognised, and where on the map. */
data class Sighting(val label: String, val x: Double, val y: Double, val last: Double) {
    companion object : Reads<Sighting> {
        override fun read(json: JSON): Sighting? =
            Sighting(json["label"].string ?: return null, json["x"].double ?: return null, json["y"].double ?: return null, json["last"].double ?: return null)
    }
}
/** Something in the camera picture now. `box` is its left, top, right and bottom edge, each 0…1 of the picture. What was looked for by name has no score. */
data class Seen(val label: String, val box: List<Double>, val score: Double? = null) {
    companion object : Reads<Seen> {
        override fun read(json: JSON): Seen? = Seen(json["label"].string ?: return null, json["box"].doubles ?: return null, json["score"].double)
    }
}
/** Another duck heard over Bluetooth. */
data class Heard(val id: Long, val rssi: Double?, val age: Double?, val singing: Boolean) {
    companion object : Reads<Heard> {
        override fun read(json: JSON): Heard? = Heard(json["id"].long ?: return null, json["rssi"].double, json["age"].double, json["singing"].bool ?: return null)
    }
}

enum class GameName { ball, laser, solo, theremin, follow }

data class Control(
    val epoch: Int = -1,
    val stamp: Double = 0.0,
    /** This connection may move the duck. */
    val armed: Boolean = false,
    val paused: Boolean = false,
    val pauseReason: String = "",
    /** Someone else has the controls. Only with an older dashboard. */
    val busy: Boolean = false,
    val holder: String? = null,
    val guest: Boolean = false,
    val driving: Boolean = false,
    /** Why the duck cannot move now, in words for the person. */
    val blocked: String? = null,
    val effect: String? = null,
    val combo: Combo? = null,
    /** A real duck's motion is on, and this person may switch it off. */
    val holding: Boolean = false,
    /** Motion stays on when nobody is connected, so agents may move the duck. */
    val keep: Boolean = false,
    /**
     * Motion is one switch for everybody and stays as somebody left it. Older dashboards gave the controls to one screen at
     * a time, so only with them there is something to take over or to keep.
     */
    val shared: Boolean = true,
) {
    data class Combo(val steps: List<String>, val at: Int) {
        companion object : Reads<Combo> {
            override fun read(json: JSON): Combo? = Combo(json["steps"].strings ?: return null, json["at"].int ?: return null)
        }
    }
    companion object : Reads<Control> {
        override fun read(json: JSON): Control? {
            val all = json.fields ?: return null
            return Control(
                json["epoch"].int ?: -1, json["stamp"].double ?: 0.0, json["armed"].bool ?: false, json["paused"].bool ?: false, json["pause_reason"].string ?: "",
                json["busy"].bool ?: false, json["holder"].string, json["guest"].bool ?: false, json["driving"].bool ?: false, json["blocked"].string,
                json["effect"].string, json["combo"].read(Combo), json["holding"].bool ?: false, json["keep"].bool ?: false,
                // Who else moves the duck now. Dashboards tell it since nobody has the controls alone.
                shared = "by" in all,
            )
        }
    }
}

data class Health(
    val healthy: Boolean? = null,
    val reason: String? = null,
    val cpuTempC: Double? = null,
    val motors: Motors? = null,
    val battery: Battery? = null,
) {
    data class Battery(val percent: Double, val volts: Double? = null) {
        companion object : Reads<Battery> { override fun read(json: JSON): Battery? = Battery(json["percent"].double ?: return null, json["volts"].double) }
    }
    data class Motors(val maxC: Double?, val hottest: String?) {
        companion object : Reads<Motors> { override fun read(json: JSON): Motors? = if (json.fields == null) null else Motors(json["max_c"].double, json["hottest"].string) }
    }
    companion object : Reads<Health> {
        override fun read(json: JSON): Health =
            Health(json["healthy"].bool, json["reason"].string, json["cpu_temp_c"].double, json["motors"].read(Motors), json["battery"].read(Battery))
    }
}

data class Loop(val hz: Double, val missed: Double) {
    companion object : Reads<Loop> { override fun read(json: JSON): Loop? = Loop(json["hz"].double ?: return null, json["missed"].double ?: return null) }
}
data class Motion(val applied: List<Double>, val requested: List<Double>, val limitedBy: List<String>, val source: String? = null) {
    companion object : Reads<Motion> {
        override fun read(json: JSON): Motion? =
            Motion(json["applied"].doubles ?: return null, json["requested"].doubles ?: return null, json["limited_by"].strings ?: return null, json["source"].string)
    }
}
data class Safety(val fallen: Boolean? = null, val pickedUp: Boolean? = null, val limp: Boolean? = null, val gravity: List<Double>? = null) {
    companion object : Reads<Safety> {
        override fun read(json: JSON): Safety? =
            if (json.fields == null) null else Safety(json["fallen"].bool, json["picked_up"].bool, json["limp"].bool, json["gravity"].doubles)
    }
}
data class Readiness(val homed: Boolean? = null, val enabled: Boolean? = null, val sitting: Boolean? = null) {
    companion object : Reads<Readiness> { override fun read(json: JSON): Readiness = Readiness(json["homed"].bool, json["enabled"].bool, json["sitting"].bool) }
}
data class Stance(
    val height: Double = 0.0,
    val roll: Double = 0.0,
    val pitch: Double = 0.0,
    /** How far the beak is open, 0…1. */
    val open: Double = 0.0,
) {
    companion object : Reads<Stance> {
        override fun read(json: JSON): Stance = Stance(json["height"].double ?: 0.0, json["roll"].double ?: 0.0, json["pitch"].double ?: 0.0, json["open"].double ?: 0.0)
    }
}
data class Light(val on: Boolean, val color: String, val level: Double) {
    companion object : Reads<Light> {
        override fun read(json: JSON): Light? = Light(json["on"].bool ?: return null, json["color"].string ?: return null, json["level"].double ?: return null)
    }
}

/** A sensor the app watches: what it saw, how old that is in seconds, and what is wrong with it. */
data class Sensor<T : Any>(val seen: T?, val age: Double? = 0.0, val info: JSON? = null, val trouble: String? = null) {
    companion object {
        fun <T : Any> of(kind: Reads<T>): Reads<Sensor<T>> = Reads { json ->
            if (json.fields == null) null else Sensor(json["seen"].orNull?.read(kind), json["age"].double, json["info"].orNull, json["trouble"].string)
        }
    }
}
data class MapView(
    val seen: Status? = null,
    val age: Double? = null,
    val info: JSON? = null,
    val trouble: String? = null,
    val places: List<Place> = emptyList(),
    val route: List<List<Double>> = emptyList(),
    val sightings: List<Sighting> = emptyList(),
) {
    data class Status(val pose: Pose? = null, val lost: String? = null, val collecting: Boolean? = null, val keyframes: Int? = null) {
        companion object : Reads<Status> {
            override fun read(json: JSON): Status? =
                if (json.fields == null) null else Status(json["pose"].read(Pose), json["lost"].string, json["collecting"].bool, json["keyframes"].int)
        }
    }
    companion object : Reads<MapView> {
        override fun read(json: JSON): MapView? = if (json.fields == null) null else MapView(
            json["seen"].read(Status), json["age"].double, json["info"].orNull, json["trouble"].string,
            json["places"].list(Place) ?: emptyList(), json["route"].array?.mapNotNull { it.doubles } ?: emptyList(), json["sightings"].list(Sighting) ?: emptyList(),
        )
    }
}
data class Depth(
    val rows: Int, val cols: Int, val mm: List<Double?>,
    /** Where each of them is in the camera's picture, or null outside it. A simulated duck and older dashboards have none. */
    val at: List<DepthSpot?>? = null,
) {
    companion object : Reads<Depth> {
        override fun read(json: JSON): Depth? {
            val mm = json["mm"].gaps ?: return null
            // One place too few would put every distance after it somewhere else.
            val at = json["at"].array?.map { it.read(DepthSpot) }?.takeIf { it.size == mm.size }
            return Depth(json["rows"].int ?: return null, json["cols"].int ?: return null, mm, at)
        }
    }
}
data class Pad(val seen: JSON? = null, val age: Double? = null, val info: JSON? = null, val trouble: String? = null, val imu: Sensor<JSON>? = null) {
    companion object : Reads<Pad> {
        override fun read(json: JSON): Pad? = if (json.fields == null) null else
            Pad(json["seen"].orNull, json["age"].double, json["info"].orNull, json["trouble"].string, json["imu"].read(Sensor.of(JSON)))
    }
}

/** How a duck is now. Arrives about 15 times a second in the `state` message. */
data class Live(
    val online: Boolean = false,
    /** On another Wi-Fi than the dashboard, and reached over the internet. */
    val away: Boolean = false,
    val error: String = "",
    val policy: String? = null,
    val locomotion: String? = null,
    /**
     * Radians, 15 joints: left leg 0–4 (hip yaw, hip roll, hip pitch, knee, ankle), neck pitch, head pitch, head yaw,
     * head roll, beak, right leg 10–14.
     */
    val joints: List<Double>? = null,
    val targets: List<Double>? = null,
    val velocities: List<Double>? = null,
    val currents: List<Double>? = null,
    val head: List<Double>? = null,
    /** Simulated ducks only: x, y and yaw in the room. */
    val simPose: List<Double>? = null,
    /** Simulated ducks only: height or null, then the trunk's quaternion w, x, y, z. */
    val simBody: List<Double?>? = null,
    val simRoom: List<Double>? = null,
    val t: Double = 0.0,
    val loop: Loop? = null,
    val move: Motion? = null,
    val safety: Safety? = null,
    val health: Health = Health(),
    val readiness: Readiness = Readiness(),
    /** Sitting, standing, or null when it cannot sit. */
    val seat: Boolean? = null,
    val games: List<GameName> = emptyList(),
    val play: JSON = JSON.Null,
    val sees: List<Seen> = emptyList(),
    /** Null where the dashboard cannot look for things by name. */
    val found: Found? = null,
    /** Nothing before the first tag, for a simulated duck and on older dashboards. */
    val scanned: Scanned? = null,
    val nearby: List<Heard> = emptyList(),
    val stance: Stance = Stance(),
    val light: Light? = null,
    val volume: Double? = null,
    val petted: Boolean = false,
    val camera: Boolean = false,
    val collecting: Boolean = false,
    val captureError: Boolean = false,
    /** Seconds of the running telemetry recording. */
    val recording: Double? = null,
    /** A number that changes with every sound, and the sound's path on the dashboard. */
    val cue: JSON? = null,
    val control: Control = Control(blocked = "Waiting for the dashboard"),
    // Only for the one selected duck, and only while watched.
    val map: MapView? = null,
    val depth: Sensor<Depth>? = null,
    val pad: Pad? = null,
    val updates: JSON? = null,
    val diagnostics: JSON? = null,
    val imu: Sensor<JSON>? = null,
) {
    companion object : Reads<Live> {
        override fun read(json: JSON): Live? {
            if (json.fields == null) return null
            return Live(
                online = json["online"].bool ?: false, away = json["away"].bool ?: false, error = json["error"].string ?: "", policy = json["policy"].string, locomotion = json["locomotion"].string,
                joints = json["joints"].doubles, targets = json["targets"].doubles, velocities = json["velocities"].doubles, currents = json["currents_ma"].doubles,
                head = json["head"].doubles, simPose = json["sim_pose"].doubles, simBody = json["sim_body"].gaps, simRoom = json["sim_room"].doubles,
                t = json["t"].double ?: 0.0, loop = json["loop"].read(Loop), move = json["move"].read(Motion), safety = json["safety"].read(Safety),
                health = json["health"].read(Health) ?: Health(), readiness = json["readiness"].read(Readiness) ?: Readiness(), seat = json["seat"].bool,
                games = json["games"].array?.mapNotNull { it.one<GameName>() } ?: emptyList(), play = json["play"],
                sees = json["sees"].list(Seen) ?: emptyList(), found = json["found"].read(Found), scanned = json["scanned"].read(Scanned), nearby = json["nearby"].list(Heard) ?: emptyList(), stance = json["stance"].read(Stance) ?: Stance(),
                light = json["light"].read(Light), volume = json["volume"].double, petted = json["petted"].bool ?: false, camera = json["camera"].bool ?: false,
                collecting = json["collecting"].bool ?: false, captureError = json["capture_error"].bool ?: false,
                recording = json["recording"].double, cue = json["cue"].orNull, control = json["control"].read(Control) ?: Control(),
                map = json["map"].read(MapView), depth = json["depth"].read(Sensor.of(Depth)), pad = json["pad"].read(Pad), updates = json["updates"].orNull,
                diagnostics = json["diagnostics"].orNull, imu = json["imu"].read(Sensor.of(JSON)),
            )
        }
    }
}

/** One word for how a duck is doing. `warn` when a person should look. */
data class Mood(val text: String, val warn: Boolean)

/** A duck as the app shows it: who it is and how it is now. */
data class Duck(val about: About, val live: Live = Live()) {
    val id: String get() = about.id
    val name: String get() = about.name

    val isReal: Boolean get() = about.mode == Mode.robot
    /** May act now. The same rule as the dashboard's `ready`. */
    val ready: Boolean get() = live.online && live.control.let { it.armed && it.blocked.isNullOrEmpty() && it.effect == null && it.combo == null }
    val canWalk: Boolean get() = ready && live.seat != true
    /** Ready, and no game is running. */
    val free: Boolean get() = ready && live.games.isEmpty()
    /** Motion can be switched on from here. */
    val canEnable: Boolean get() = live.online && live.control.let { !it.armed && it.blocked.isNullOrEmpty() && (!it.busy || it.guest) }
    val battery: Int? get() = live.health.battery?.let { near(it.percent) }
    val fallen: Boolean get() = live.safety?.fallen == true

    val mood: Mood
        get() {
            val c = live.control
            if (!live.online) return Mood("Offline", true)
            val busy = c.effect != null || c.combo != null
            if (fallen && !busy) return Mood("Fallen", true)
            if (live.safety?.pickedUp == true) return Mood("Held", true)
            if (live.safety?.limp == true) return Mood("Limp", true)
            if (c.paused) return Mood("Motion off", true)
            if (live.petted) return Mood("Petted", false)
            val policy = live.policy ?: ""
            return Mood(about.moves.firstOrNull { it.name == policy }?.label ?: if (policy.isEmpty()) "Ready" else policy.titled, false)
        }
    /** What it is performing now, or "". */
    val performing: String
        get() {
            val combo = live.control.combo
            if (combo != null && combo.at in combo.steps.indices) return "${combo.at + 1} of ${combo.steps.size} · ${combo.steps[combo.at]}"
            val effect = live.control.effect ?: return ""
            return about.moves.firstOrNull { it.name == effect }?.label ?: effect.titled
        }

    // Everything about it and everything live can also be asked of the duck itself.
    val color: Shell get() = about.color
    val mode: Mode get() = about.mode
    val allowMotion: Boolean get() = about.allowMotion
    val version: JSON get() = about.version
    val clientVersion: Int? get() = about.clientVersion
    val beacon: Long? get() = about.beacon
    val expressions: List<String> get() = about.expressions
    val moves: List<Move> get() = about.moves
    val online: Boolean get() = live.online
    val away: Boolean get() = live.away
    val error: String get() = live.error
    val policy: String? get() = live.policy
    val locomotion: String? get() = live.locomotion
    val joints: List<Double>? get() = live.joints
    val head: List<Double>? get() = live.head
    val simPose: List<Double>? get() = live.simPose
    val simBody: List<Double?>? get() = live.simBody
    val simRoom: List<Double>? get() = live.simRoom
    val move: Motion? get() = live.move
    val safety: Safety? get() = live.safety
    val health: Health get() = live.health
    val readiness: Readiness get() = live.readiness
    val seat: Boolean? get() = live.seat
    val games: List<GameName> get() = live.games
    val play: JSON get() = live.play
    val sees: List<Seen> get() = live.sees
    val found: Found? get() = live.found
    val shownBoxes: List<Seen> get() = live.shownBoxes
    val nearby: List<Heard> get() = live.nearby
    val stance: Stance get() = live.stance
    val light: Light? get() = live.light
    val volume: Double? get() = live.volume
    val petted: Boolean get() = live.petted
    val camera: Boolean get() = live.camera
    val collecting: Boolean get() = live.collecting
    val captureError: Boolean get() = live.captureError
    val recording: Double? get() = live.recording
    val cue: JSON? get() = live.cue
    val control: Control get() = live.control
    val map: MapView? get() = live.map
    val depth: Sensor<Depth>? get() = live.depth
    val pad: Pad? get() = live.pad
    val updates: JSON? get() = live.updates
    val diagnostics: JSON? get() = live.diagnostics
    val imu: Sensor<JSON>? get() = live.imu
}

/** "ground_pick" → "Ground pick". */
val String.titled: String get() = take(1).uppercase() + drop(1).replace("_", " ")
