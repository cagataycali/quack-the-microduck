package technology.tiny.quack.kit

import java.time.Instant
import kotlin.math.PI
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// What the robot's firmware answers, made ready for a screen. The shapes belong to the robot and change with its
// versions, so every field may be missing and nothing here fails: a screen shows what it does understand.

/** A label and what it says. */
data class CareFact(val label: String, val value: String) {
    companion object {
        /** Keeps only what the robot said. */
        fun list(rows: List<Pair<String, String?>>): List<CareFact> = rows.mapNotNull { (label, value) -> value?.let { CareFact(label, it) } }
        /** Any answer as a list, for things only an engineer asks for. */
        fun all(j: JSON): List<CareFact> = (j.fields ?: emptyMap()).toSortedMap().map { CareFact(CareWords.spoken(it.key), CareWords.plain(it.value)) }
    }
}
private fun count(v: JSON, unit: String = ""): String? = v.double?.let { CareWords.number(it, unit) }
private fun duration(v: JSON): String? = v.double?.let(CareWords::span)
private fun JSON.moment(): Instant? = double?.let(::instant)
private fun JSON.file(): String = string?.split("/")?.lastOrNull { it.isNotEmpty() } ?: ""

/** `robot.health` */
data class CareHealth(
    val healthy: Boolean?,
    /** Works, with a part missing or failing. */
    val degraded: Boolean,
    val reason: String,
    val percent: Double?, val volts: Double?,
    val hottestC: Double?, val meanC: Double?, val hottest: String, val boardC: Double?,
    /** The board slowed itself down to cool off: its level, and the speed now in GHz. */
    val slowed: Int?, val slowedMost: Int?, val gigahertz: Double?,
    val hz: Double?, val targetHz: Double?, val late: Int?,
    val hasBus: Boolean,
    /** Motors that do not answer on the bus. */
    val missing: List<Int>,
    val busErrors: Int?,
    /** The balance sensor: ready, warming up or missing. Null when the robot does not say. */
    val balance: String?,
    /** Rarely needed numbers, in the order to show them. */
    val more: List<CareFact>,
) {
    /** The motor bus in words, or null when the robot does not say. */
    val busText: String?
        get() = if (!hasBus) null else if (missing.isNotEmpty()) "No answer from motor " + missing.joinToString()
        else if ((busErrors ?: 0) > 0) "$busErrors failed reads in a row" else "All motors answer"

    companion object : Reads<CareHealth> {
        override fun read(json: JSON): CareHealth {
            val motors = json["motors"]; val slow = json["cpu_throttle"]; val loop = json["control_loop"]; val bus = json["bus"]; val imu = json["imu"]
            val level = slow["level"].int; val most = slow["max_level"].int
            return CareHealth(
                healthy = json["healthy"].bool, degraded = json["degraded"].bool ?: false, reason = json["reason"].string ?: "",
                percent = json["battery"]["percent"].double, volts = json["battery"]["volts"].double,
                hottestC = motors["max_c"].double, meanC = motors["mean_c"].double, hottest = motors["hottest"].string ?: "", boardC = json["cpu_temp_c"].double,
                slowed = level, slowedMost = most, gigahertz = slow["khz"].double?.div(1e6),
                hz = loop["achieved_hz"].double, targetHz = loop["target_hz"].double, late = loop["missed"].int,
                hasBus = bus.fields != null, missing = bus["missing"].array?.mapNotNull { it.int } ?: emptyList(), busErrors = bus["consecutive_errors"].int,
                balance = if (imu.fields == null) null else if (imu["missing"].bool == true) "Missing" else if (imu["ready"].bool == true) "Ready" else "Warming up",
                more = CareFact.list(listOf(
                    "Mean motor temperature" to count(motors["mean_c"], "°C"),
                    "Motor strength (PWM goal)" to count(json["goal_pwm"]),
                    "Throttle level" to if (level != null && most != null) "$level of $most" else null,
                    "Loop ticks" to count(loop["ticks"]),
                    "Last tick" to count(loop["last_tick_age_ms"], "ms ago"),
                    "Bus startup failures" to count(bus["startup_failures"]),
                    "Old balance readings" to count(imu["stale_blocks"]),
                    "Old readings in a row" to count(imu["consecutive_stale_blocks"]),
                )),
            )
        }
    }
}

/** `robot.vetbook`: the robot's whole life. */
data class CareLife(
    val opened: Instant?,
    /** Seconds and metres. */
    val awake: Double, val distance: Double,
    val falls: Int?,
    val time: List<Time>,
    val facts: List<CareFact>, val activity: List<CareFact>, val records: List<CareFact>,
    val motors: List<Motor>,
    /** Newest first. */
    val diary: List<Entry>,
) {
    data class Motor(
        val id: Int,
        val joint: String,
        val turns: Double,
        val hottestC: Double,
        /** How often it switched itself off to save itself. */
        val cutouts: Int,
        val facts: List<CareFact>,
        /** The motors that did this job before. */
        val retired: List<List<CareFact>>,
    )
    data class Entry(val id: Int, val date: Instant, val kind: String, val text: String)
    /** How it spent its time, in seconds. */
    data class Time(val name: String, val seconds: Double)

    companion object : Reads<CareLife> {
        override fun read(json: JSON): CareLife {
            val life = json["life"]; val tallies = life["tallies"]; val highs = life["highs"]; val lows = life["lows"]
            fun positive(v: JSON, unit: String) = v.takeIf { it.double != 0.0 }?.let { count(it, unit) }
            fun whole(v: JSON, unit: String, by: Double = 1.0) = v.double?.let { CareWords.number((it / by).rounded(), unit) }
            val skills = (life["skills"].fields ?: emptyMap()).entries
                .sortedWith(compareByDescending<Map.Entry<String, JSON>> { it.value.double ?: 0.0 }.thenBy { it.key })
                .joinToString { "${CareWords.spoken(it.key)} ${near(it.value.double ?: 0.0)}×" }
            return CareLife(
                opened = json["opened"].moment(), awake = life["powered_s"].double ?: 0.0, distance = life["distance_m"].double ?: 0.0, falls = life["falls"].int,
                time = listOf("Walking" to "walking_s", "Standing" to "standing_s", "Sitting" to "sitting_s", "Held" to "in_hands_s", "Fallen" to "fallen_s")
                    .mapNotNull { (name, key) -> life[key].double?.takeIf { it > 0 }?.let { Time(name, it) } },
                facts = CareFact.list(listOf(
                    "Falls" to count(life["falls"]), "Picked up" to count(life["pickups"]), "Petted" to count(life["pets"]),
                    "Songs" to count(life["songs"]), "Sounds" to count(tallies["sounds"]), "Beak flaps" to count(tallies["beak_flaps"]),
                    "Photos" to count(tallies["photos"]), "Charges" to count(life["charges"]), "Switched on" to life["boots"].int?.let { "$it ${if (it == 1) "time" else "times"}" },
                    "Skills" to skills.ifEmpty { null },
                )),
                activity = CareFact.list(listOf(
                    "Joints powered" to duration(life["torqued_s"]), "Theremin" to duration(life["theremin_s"]), "Choir" to duration(life["singing_s"]),
                    "Turns while walking" to whole(life["turned_rad"], "", by = 2 * PI),
                    "Controller starts" to count(life["starts"]), "Version changes" to count(life["updates"]), "Soft landings" to count(life["soft_landings"]),
                    "Ground picks" to count(life["ground_picks"]), "Sat down" to count(life["sit_downs"]), "Stood up" to count(life["stand_ups"]),
                    "Woke up" to count(life["wake_ups"]), "Motor restarts" to count(life["motor_reboots"]), "Shutdowns" to count(life["power_offs"]),
                    "Bus drops" to count(life["bus_drops"]), "Missed ticks" to count(life["missed_ticks"]), "Upside down" to duration(tallies["upside_down_s"]),
                    "Light on" to duration(tallies["flashlight_s"]), "Light activations" to count(tallies["flashlight_on"]), "Gait changes" to count(tallies["gait_changes"]),
                    "Slowed by heat" to duration(tallies["throttled_s"]), "Video" to duration(tallies["video_s"]), "Media sessions" to count(tallies["remote_visits"]),
                    "Floor seen" to count(tallies["surface_m2"], "m²"), "Depth frames" to count(tallies["tof_frames"]),
                )),
                records = CareFact.list(listOf(
                    "Top speed" to highs["top_speed_mps"].double?.let { "${CareWords.fixed(it, 2)} m/s" },
                    "Longest walk without a fall" to highs["walk_streak_m"].takeIf { (it.double ?: 0.0) > 0 }?.let { whole(it, "m") },
                    "Longest on one charge" to duration(highs["on_one_charge_s"]), "Fastest spin" to whole(highs["spin_dps"], "°/s"),
                    "Steepest tilt it survived" to whole(highs["tilt_survived_deg"], "°"),
                    "Nearest thing seen" to whole(lows["closest_mm"], "cm", by = 10.0),
                    "Farthest thing seen" to highs["farthest_mm"].double?.let { "${CareWords.fixed(it / 1000, 1)} m" },
                    "Warmest motor" to positive(life["hottest_motor_c"], "°C"), "Hottest board" to positive(life["hottest_cpu_c"], "°C"),
                    "Lowest voltage" to positive(life["lowest_volts"], "V"), "Highest voltage" to positive(life["highest_volts"], "V"),
                    "Peak current" to count(highs["peak_current_a"], "A"), "Fastest joint" to count(highs["joint_speed_dps"], "°/s"),
                )),
                motors = (json["motors"].array ?: emptyList()).mapIndexed(::motor),
                diary = (json["events"].array ?: emptyList()).mapIndexed { i, e ->
                    Entry(i, e["at"].moment() ?: Instant.EPOCH, CareWords.spoken(e["kind"].string ?: ""), e["text"].string ?: "")
                }.reversed(),
            )
        }
        private fun motor(i: Int, m: JSON): Motor {
            val worn = m["wear"]
            return Motor(
                id = m["id"].int ?: -i, joint = CareWords.spoken(m["joint"].string ?: "Motor ${i + 1}"), turns = (worn["travel_rad"].double ?: 0.0) / 2 / PI,
                hottestC = worn["hottest_c"].double ?: 0.0, cutouts = near((worn["trips"].fields ?: emptyMap()).values.sumOf { it.double ?: 0.0 }),
                facts = wear(m), retired = (m["retired"].array ?: emptyList()).map(::wear),
            )
        }
        private fun wear(m: JSON): List<CareFact> {
            val w = m["wear"]
            fun day(v: JSON) = v.double?.takeIf { it > 0 }?.let { CareWords.day(it) }
            return CareFact.list(listOf(
                "Installed" to day(m["installed"]), "Retired" to day(m["removed"]), "Model" to count(m["identity"]["model"]), "Firmware" to count(m["identity"]["firmware"]),
                "Powered" to duration(w["torqued_s"]), "Charge" to count(w["charge_as"], "A·s"), "Hot" to duration(w["hot_s"]),
                "Travel" to count(w["travel_rad"], "rad"), "Peak" to count(w["hottest_c"], "°C"),
            ) + (w["trips"].fields ?: emptyMap()).toSortedMap().map { CareWords.spoken(it.key) to count(it.value) })
        }
    }
}

/** `robot.policies`: the networks behind walking, standing and the rest. */
data class CarePolicies(val roller: Boolean, val slots: List<Slot>) {
    data class Slot(
        val id: String,
        /** The file, or "" when it is switched off. */
        val file: String,
        val origin: String, val error: String,
        val overridden: Boolean,
    ) {
        val isOn: Boolean get() = file.isNotEmpty()
        /** What it does for the duck. The slots belong to the firmware; an unknown one shows its own name. */
        val name: String
            get() = when (id) {
                "walk" -> "Walking"; "stand" -> "Standing"; "sitstand" -> "Sitting and standing up"; "ground_pick" -> "Picking something up"
                else -> CareWords.spoken(id)
            }
    }
    companion object : Reads<CarePolicies> {
        private val slot = Reads { s -> s["slot"].string?.let { Slot(it, s["path"].file(), s["origin"].string ?: "", s["error"].string ?: "", s["overridden"].bool ?: false) } }
        override fun read(json: JSON): CarePolicies = CarePolicies(json["mode"].string == "roller", json["slots"].list(slot) ?: emptyList())
    }
}

/** `robot.skills`: one motion's own settings. */
data class CareSkill(
    val id: String,
    val file: String, val error: String,
    val overridden: Boolean,
    val duration: Double?, val gain: Double?, val scale: Double?, val unwindSeconds: Double?,
    val chain: Boolean?,
    val command: List<Double>, val unwind: List<Double>,
    val seated: Boolean,
) {
    companion object : Reads<CareSkill> {
        override fun read(json: JSON): CareSkill? = CareSkill(
            json["name"].string ?: return null, json["path"].file(), json["error"].string ?: "", json["overridden"].bool ?: false,
            json["duration"].double, json["gain_ratio"].double, json["action_scale"].double, json["unwind_s"].double, json["chain"].bool,
            json["command"].array?.mapNotNull { it.double } ?: emptyList(), json["unwind"].array?.mapNotNull { it.double } ?: emptyList(), json["entry_pose"].string == "seated",
        )
        fun list(j: JSON): List<CareSkill> = j["skills"].list(CareSkill) ?: emptyList()
    }
}

/** `policy.check` and `detector.check`: a published set and which version of it is on the robot. */
data class CareEdition(
    val installed: String?, val newest: String?,
    val versions: List<String>,
    /** Why the robot could not ask for newer ones. */
    val unreachable: String,
) {
    /** What "Install" would mean without choosing. */
    val suggested: String? get() = newest ?: versions.firstOrNull()
    val isNewest: Boolean get() = installed != null && installed == newest

    companion object : Reads<CareEdition> {
        override fun read(json: JSON): CareEdition =
            CareEdition(json["installed"].string, json["available"].string, json["versions"].array?.mapNotNull { it.string } ?: emptyList(), json["unreachable"].string ?: "")
    }
}

/** `update.status`: one program on the robot. */
data class CareProgram(
    val id: String,
    val installed: String?, val pinned: String?,
    val phase: String, val reason: String,
    val healthy: Boolean?,
    val checked: Instant?,
) {
    val name: String get() = if (id == "daemon") "Robot software" else CareWords.spoken(id)
    val isBusy: Boolean get() = phase.isNotEmpty() && phase != "idle"

    companion object : Reads<CareProgram> {
        override fun read(json: JSON): CareProgram? = CareProgram(
            json["component"].string ?: return null, json["installed"].string, json["pinned"].string, json["phase"].string ?: "idle", json["reason"].string ?: "",
            json["healthy"].bool, json["last_checked"].moment(),
        )
        fun list(j: JSON): List<CareProgram> = j.list(CareProgram) ?: emptyList()
    }
}
/** `update.check` */
data class CareOffer(val state: State, val version: String, val notes: String, val reason: String, val needed: Boolean) {
    enum class State { newest, ready, unfit }
    companion object : Reads<CareOffer> {
        override fun read(json: JSON): CareOffer = CareOffer(
            when (json["state"].string) { "available" -> State.ready; "incompatible" -> State.unfit; else -> State.newest },
            json["candidate"].string ?: "", json["changelog"].string ?: "", json["reason"].string ?: "", json["mandatory"].bool ?: false,
        )
    }
}
/** `update.listInstalled`: a version that is on the robot. */
data class CareRelease(val id: String, val active: Boolean, val fallback: Boolean) {
    companion object : Reads<CareRelease> {
        override fun read(json: JSON): CareRelease? = CareRelease(json["version"].string ?: return null, json["active"].bool ?: false, json["golden"].bool ?: false)
        fun list(j: JSON): List<CareRelease> = j.list(CareRelease) ?: emptyList()
    }
}
/** `update.log`: an update that was tried. */
data class CareAttempt(
    val id: Int,
    val date: Instant,
    val from: String, val to: String, val result: String, val reason: String,
    val worked: Boolean,
    val run: Int?,
) {
    companion object {
        fun list(j: JSON): List<CareAttempt> = (j.array ?: emptyList()).mapIndexed { i, a ->
            val kind = a["outcome"]["kind"].string ?: ""
            val result = when (kind) { "success" -> "Worked"; "rolled_back" -> "Went back"; "aborted" -> "Did not start"; "stuck" -> "Got stuck"; else -> CareWords.spoken(kind) }
            CareAttempt(i, a["at"].moment() ?: Instant.EPOCH, a["from"].string ?: "new", a["to"].string ?: "unknown", result, a["outcome"]["reason"].string ?: "", kind == "success", a["run"].int)
        }
        /** `update.show`: every step of one update, one a line. */
        fun transcript(j: JSON): List<String> = (j["events"].array ?: emptyList()).map { e ->
            val facts = (e.fields ?: emptyMap()).filter { (key, value) -> key != "at" && key != "event" && !value.isNull && value.string != "" }.toSortedMap()
            (listOf(e["event"].string ?: "") + facts.map { "${it.key}: ${it.value.text}" }).joinToString("  ")
        }
    }
}
/** The live progress of an update, from `flock.watch(…, Sense.updates)`. */
data class CareProgress(val phase: String, val detail: String, val percent: Double?, val date: Instant?) {
    companion object : Reads<CareProgress> {
        override fun read(json: JSON): CareProgress? =
            if (json.fields == null) null else CareProgress(CareWords.spoken(json["phase"].string ?: "Working"), json["detail"].string ?: "", json["percent"].double, json["received"].moment())
        /** The progress of one program in the duck's live state. */
        fun of(program: String, updates: JSON?): CareProgress? = updates?.let { read(it["progress"][program]) }
    }
}

/** `os.status`: the operating system, in two copies. */
data class CareSystem(
    val installed: String?,
    val copy: String,
    val newest: Build?,
    val other: Other?,
    val others: List<Build>,
    val phase: String, val message: String, val last: String,
    val progress: Double,
    val auto: Boolean?,
    val ring: String?,
) {
    data class Build(val id: String, val version: String, val channel: String, val bytes: Double)
    /** The copy that is not in use: its build, and whether it started last time. */
    data class Other(val build: String?, val good: Boolean)
    val isBusy: Boolean get() = phase.isNotEmpty() && phase != "idle"
    /** A newer system than the one in use. */
    val ready: Build? get() = newest?.takeIf { it.id != installed }

    companion object : Reads<CareSystem> {
        private val build = Reads { b -> b["build"].string?.let { Build(it, b["version"].string ?: it, b["channel"].string ?: "", b["size"].double ?: 0.0) } }
        override fun read(json: JSON): CareSystem {
            val installed = json["installed_build"].string
            return CareSystem(
                installed = installed, copy = json["slot"].string ?: "", newest = json["available"].read(build),
                other = if (json["other"].fields == null) null else Other(json["other"]["build"].string, json["other"]["good"].bool ?: true),
                others = (json["builds"].list(build) ?: emptyList()).filter { it.id != installed }.reversed(),
                phase = json["phase"].string ?: "idle", message = json["message"].string ?: "", last = json["last_result"].string ?: "",
                progress = json["progress"].double ?: 0.0, auto = json["auto_updates"].bool, ring = json["ring"].string,
            )
        }
    }
}

/** `system.services`: one program and whether it runs. */
data class CareUnit(val id: String, val state: String, val version: String) {
    val name: String get() = id.replace(".service", "")
    /** What the program does for the duck. */
    val role: String
        get() = when (name) {
            "robotd" -> "Movement"; "mediad" -> "Camera and link"; "configd" -> "Settings"; "updaterd" -> "Updates"; "btd" -> "Bluetooth"; "padd" -> "Gamepad"
            "netpadd" -> "Network gamepad"; "autod" -> "Wander"; "tofd" -> "Depth sensor"; "nfcd" -> "Tags and photos"; "mapd" -> "Map"
            else -> name
        }
    val isBad: Boolean get() = state == "failed" || state == "restarting"
    val isThere: Boolean get() = state != "absent"

    companion object : Reads<CareUnit> {
        override fun read(json: JSON): CareUnit? = CareUnit(json["unit"].string ?: return null, json["state"].string ?: "", json["identity"]["version"].string ?: "")
        fun list(j: JSON): List<CareUnit> = j.list(CareUnit) ?: emptyList()
    }
}

/** `net.status` */
data class CareNet(val ssid: String, val joining: String, val state: String, val address: String, val mac: String, val ip4: String?, val signal: Double?) {
    companion object : Reads<CareNet> {
        override fun read(json: JSON): CareNet {
            val ip4 = json["ip4"].string
            return CareNet(
                json["ssid"].string ?: "", json["joining"]["ssid"].string ?: "", CareWords.spoken(json["state"].string ?: "Unknown"),
                ip4 ?: json["ip6"].string ?: "", json["mac"].string ?: "", ip4, json["signal"].double,
            )
        }
    }
}
/** `net.scan`: a Wi-Fi network in reach of the duck. */
data class CareNetwork(val ssid: String, val signal: Double, val open: Boolean, val saved: Boolean) {
    val id: String get() = ssid + if (open) "·open" else ""
    companion object {
        /** Strongest first, each name once. */
        fun list(j: JSON): List<CareNetwork> = (j["networks"].array ?: emptyList())
            .map { CareNetwork(it["ssid"].string ?: "", it["signal"].double ?: 0.0, it["security"].string == "open", it["saved"].bool ?: false) }
            .sortedByDescending { it.signal }.distinctBy { it.id }
    }
}

/** `account.status`: the Hugging Face account the robot itself is signed in to. */
data class CareAccount(val name: String?, val expired: Boolean, val login: Login?, val error: String) {
    data class Login(
        val code: String,
        /** Only an encrypted page: the code signs the robot in. */
        val page: HttpUrl?,
        val place: String,
    ) {
        companion object : Reads<Login> {
            override fun read(json: JSON): Login? {
                val code = json["user_code"].string ?: return null
                val bare = json["verification_uri"].string ?: ""; val whole = json["verification_uri_complete"].string ?: bare
                return Login(code, listOf(whole, bare).mapNotNull { it.toHttpUrlOrNull() }.firstOrNull { it.isHttps }, bare.replace("https://", ""))
            }
        }
    }
    companion object : Reads<CareAccount> {
        override fun read(json: JSON): CareAccount = CareAccount(
            json["account"]["username"].string, (json["account"]["token_expires_in"].double ?: 0.0) < 0 && json["account"]["refreshable"].bool != true,
            json["login"].read(Login), json["last_error"].string ?: "",
        )
    }
}

/** `pad.status`: a gamepad that talks to the robot itself. */
data class CarePad(val id: String, val name: String, val connected: Boolean, val paired: Boolean?, val trusted: Boolean?, val battery: String) {
    val status: String
        get() = listOf(if (connected) "Connected" else "Away", if (paired == false) "not paired" else "", if (trusted == false) "not trusted" else "", battery)
            .filter { it.isNotEmpty() }.joinToString(" · ")

    companion object : Reads<CarePad> {
        override fun read(json: JSON): CarePad? = CarePad(
            json["mac"].string ?: return null, json["name"].string ?: "Gamepad", json["connected"].bool ?: false, json["paired"].bool, json["trusted"].bool,
            json["battery"]["level"].string?.let { "Battery $it" + if (json["battery"]["charging"].bool == true) ", charging" else "" } ?: "",
        )
        fun list(j: JSON): List<CarePad> = j.list(CarePad) ?: emptyList()
        /** "BTN_SOUTH" → "A" */
        fun button(key: String): String = when (key) {
            "BTN_SOUTH" -> "A"; "BTN_EAST" -> "B"; "BTN_NORTH" -> "X"; "BTN_WEST" -> "Y"; "BTN_TL" -> "LB"; "BTN_TR" -> "RB"
            "BTN_SELECT" -> "Select"; "BTN_START" -> "Start"; "BTN_MODE" -> "Home"
            else -> key.replace("BTN_", "")
        }
    }
}
/** `pad.bindings`: what a button of that gamepad does. */
data class CareBinding(val id: String, val skill: String, val error: String, val overridden: Boolean) {
    companion object : Reads<CareBinding> {
        override fun read(json: JSON): CareBinding? = CareBinding(json["button"].string ?: return null, json["skill"].string ?: "", json["error"].string ?: "", json["overridden"].bool ?: false)
        fun list(j: JSON): List<CareBinding> = j["bindings"].list(CareBinding) ?: emptyList()
    }
}

/** `photo.list`: a picture the duck took and keeps. */
data class CarePhoto(val id: String, val bytes: Double, val date: Instant) {
    companion object : Reads<CarePhoto> {
        override fun read(json: JSON): CarePhoto? = CarePhoto(json["name"].string ?: return null, json["bytes"].double ?: 0.0, json["taken_s"].moment() ?: Instant.EPOCH)
        /** Newest first. */
        fun list(j: JSON): List<CarePhoto> = (j["photos"].list(CarePhoto) ?: emptyList()).sortedByDescending { it.date }
    }
}

/** `nfc.read` */
data class CareTag(val id: String, val reason: String, val facts: List<CareFact>) {
    companion object {
        /** `known`: what each text on a tag makes the duck do, from the dashboard. */
        fun read(json: JSON, known: Map<String, String>): CareTag = CareTag(
            json["uid"].string ?: "", json["reason"].string ?: "",
            (json["records"].array ?: emptyList()).map { r -> val value = r["value"].string ?: ""; CareFact(CareWords.spoken(r["type"].string ?: "Text"), known[value] ?: value) },
        )
    }
}
