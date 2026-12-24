package technology.tiny.quack.kit

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

// What a screen is told about a duck: the messages of the dashboard's `/ws`, field by field.

internal fun DemoWorld.aboutJSON(d: DemoDuck): JSON = json(
    "id" to d.id, "name" to d.name, "color" to d.color, "mode" to d.mode, "allow_motion" to d.allowMotion,
    "version" to if (d.online) json("api_version" to 79, "daemon_version" to if (d.isReal) "1.4.0" else "simulator") else json(), "client_version" to 79,
    "beacon" to if (d.isReal && d.online) 20713 else null,
    "expressions" to if (d.online) content.faces.keys.sorted() else emptyList(), "moves" to if (d.online) d.moves.map { it.move } else emptyList(),
)

internal fun DemoWorld.liveJSON(d: DemoDuck, peer: DemoPeer?, detailed: Boolean): JSON {
    val c = d.control
    val online = d.online
    val t = now - began
    val mover = c.driver ?: c.show?.peer
    val data = mutableMapOf<String, Any?>(
        "online" to online, "away" to false, "error" to if (online) "" else blocked(d), "locomotion" to if (online) "walk" else null, "petted" to (now < d.pettedUntil), "camera" to (online && d.isReal),
        "glances" to if (d.isReal) true else null,
        "scanned" to null,
        "collecting" to (d.id in captures), "capture_error" to false, "recording" to takes.under[d.id]?.let { floor(now - it.since) },
        "stance" to json("height" to c.stance.height, "roll" to c.stance.roll, "pitch" to c.stance.pitch, "open" to c.stance.open),
        "beak" to if (online) json("open" to c.stance.open, "holds" to if (d.isReal && c.stance.open == 0.0) false else null) else null,
        "games" to if (online) d.games.keys else emptyList(), "play" to if (online) d.playJSON(t) else json(),
        "sees" to if (online) d.sees.map { json("label" to it.label, "box" to it.box, "score" to it.score) } else emptyList(),
        "nearby" to if (online && d.isReal) listOf(json("id" to 41822, "rssi" to (-68 + 4 * sin(t / 9)).rounded(), "age" to 240, "singing" to false)) else emptyList(),
        "cue" to c.cue?.takeIf { it.peer == peer?.id }?.let { listOf(it.n, it.path) },
        "control" to json(
            "epoch" to c.epoch, "stamp" to real, "armed" to !c.off, "paused" to c.off, "pause_reason" to if (c.off) "Motion is off" else "",
            "holding" to (peer != null && d.isReal && !c.off), "keep" to !c.off, "busy" to false, "holder" to null, "guest" to false,
            "by" to if (mover?.line != null && mover !== peer) "Another screen" else null, "next" to emptyList<String>(),
            "blocked" to blocked(d), "driving" to (c.driver != null), "effect" to c.effect,
            "combo" to c.show?.let { show -> json("steps" to show.steps.map { it.label }, "at" to show.at) },
        ),
    )
    if (d.isReal) data["found"] = foundJSON(d)
    if (!online) {
        for (key in listOf("t", "policy", "loop", "move", "safety", "joints", "head", "sim_pose", "sim_body", "sim_room", "light", "volume", "seat")) data[key] = null
        data["health"] = json()
        data["readiness"] = json("enabled" to null, "homed" to null, "sitting" to null)
        return JSON.of(data)
    }
    data["t"] = t
    data["policy"] = d.policy
    data["joints"] = d.joints.map(::reading)
    data["head"] = readings(d.head.neck, d.head.nod, d.head.look, d.head.tilt)
    data["sim_pose"] = if (d.isReal) null else readings(d.x, d.y, d.yaw)
    data["sim_body"] = if (d.isReal) null else d.body
    data["sim_room"] = if (d.isReal) null else readings(d.ball.x, d.ball.y, d.dot.x, d.dot.y)
    val asked = if (d.twist.isZero) d.pace else d.twist
    val ramps = !d.twist.isZero && hypot(d.pace.x, d.pace.y) < 0.5 * hypot(d.twist.x, d.twist.y)
    data["move"] = json("applied" to readings(d.pace.x, d.pace.y, d.pace.turn), "requested" to readings(asked.x, asked.y, asked.turn), "limited_by" to if (ramps) listOf("ramp") else emptyList())
    data["loop"] = if (d.isReal) json("hz" to (499 + 2 * sin(t)).rounded() / 10, "missed" to floor(t / 40)) else json("hz" to 50, "missed" to 0)
    data["safety"] = json("fallen" to d.fallen, "picked_up" to d.pickedUp, "limp" to d.limp, "gravity" to if (d.fallen) listOf(0.94, 0.1, -0.3) else readings(sin(d.lean), sin(d.sway), -cos(d.lean)))
    val motors = json("max_c" to (d.heat * 10).rounded() / 10)
    data["health"] = json(
        "healthy" to !d.limp, "battery" to json("volts" to (d.volts * 100).rounded() / 100, "percent" to d.battery.rounded()),
        "motors" to if (d.isReal) motors.with("hottest" to "left_knee", "mean_c" to (d.heat * 10 - 48).rounded() / 10) else motors, "cpu_temp_c" to (d.cpu * 10).rounded() / 10,
    )
    data["readiness"] = json("enabled" to d.started, "homed" to d.started, "sitting" to d.sitting)
    data["seat"] = d.sitting
    data["volume"] = d.volume
    data["light"] = json("on" to d.light, "color" to d.lightColor, "level" to reading(d.lightLevel))
    if (!detailed) return JSON.of(data)
    data["targets"] = d.targets.map(::reading)
    data["velocities"] = if (d.isReal) d.velocities.map(::reading) else null
    data["currents_ma"] = if (d.isReal) d.velocities.mapIndexed { n, v -> (38 + 14 * sin(t * 0.7 + n) + abs(v) * 70).rounded() } else null
    for (view in peer?.views.orEmpty()) data[view] = sensor(view, d, t)
    return JSON.of(data)
}

private val nothing = json("seen" to null, "age" to null, "info" to null, "trouble" to null)
private fun fresh(seen: JSON, info: JSON = JSON.Null) = json("seen" to seen, "age" to 0.04, "info" to info, "trouble" to null)

internal fun DemoWorld.sensor(view: String, d: DemoDuck, t: Double): JSON {
    val gaze = readings(cos(d.head.look / 2), 0.0, sin(d.head.nod / 2), sin(d.head.look / 2))
    return when (view) {
        "map" -> {
            val route = d.control.show?.route.orEmpty()
            fresh(json("pose" to json("x" to reading(d.x), "y" to reading(d.y), "yaw" to reading(d.yaw)), "collecting" to d.collecting, "keyframes" to d.map.stops.size)).with(
                "places" to d.places,
                "route" to if (route.isEmpty()) emptyList() else (listOf(DemoSpot(d.x, d.y)) + route).map { readings(it.x, it.y) },
                "sightings" to d.sightings.map { json("label" to it.label, "x" to reading(it.x), "y" to reading(it.y), "last" to it.last) },
            )
        }
        "depth" -> fresh(depthJSON(d, places = true), if (d.isReal) json("seq" to (t * 15).rounded(), "rows" to 8, "cols" to 8) else JSON.Null)
        "pad" -> (if (!d.isReal) nothing else fresh(
            json(
                "name" to "Xbox Wireless Controller", "held" to emptyList<String>(), "last" to "BTN_SOUTH",
                "axes" to json("ABS_X" to (300 * sin(t)).rounded(), "ABS_Y" to (260 * cos(t * 0.8)).rounded(), "ABS_RX" to 0, "ABS_RY" to 0),
            ),
        )).with("imu" to nothing.with("seen" to json()))
        "updates" -> json("progress" to firmware[d.id]?.progress.orEmpty(), "error" to null)
        "diagnostics" -> diagnostics(d, t, gaze)
        else -> if (!d.isReal) nothing else fresh(
            json(
                "quat" to gaze, "gyro" to readings(0.01 * sin(t * 4), 0.02 * cos(t * 3), 0.0),
                "accel" to readings(9.81 * sin(d.head.nod), 0.0, 9.81 * cos(d.head.nod)), "t_ns" to (now * 1e9).rounded(),
            ),
        )
    }
}
internal fun depthJSON(d: DemoDuck, places: Boolean = false): JSON {
    val all = d.depth()
    val depth = json("rows" to 8, "cols" to 8, "mm" to all.map { it?.first })
    // Only a real duck's sensor and camera are known well enough for this.
    return if (places) depth.with("at" to if (d.isReal) all.map { hit -> hit?.second?.let { listOf(it.x, it.y) } } else null) else depth
}
private fun DemoWorld.diagnostics(d: DemoDuck, t: Double, gaze: List<Double>): JSON {
    val seen = json(
        "odom" to json("position" to readings(d.x, d.y, 0.2), "yaw" to reading(d.yaw)), "model" to json("trunk_height_m" to 0.2),
        "frames" to json("tof" to json("pos" to listOf(0, 0, 0), "quat" to gaze)),
        "camera" to if (d.isReal) json("width" to 640, "height" to 480, "rotate" to 0, "fps" to 10) else json(),
        "detectors" to if (d.isReal) json("duck" to json("took_ms" to 41)) else json(), "frame_age_ms" to if (d.isReal) 60 else null,
    ).with(d.gamesJSON(now))
    // A simulated duck has no ears and no sensor in its chest.
    return if (!d.isReal) seen else seen.with(
        "imu" to json(
            "quat" to readings(cos(d.lean / 2), 0.0, sin(d.lean / 2), 0.0), "gyro" to readings(0.01 * sin(t * 3), 0.01 * cos(t * 2), d.pace.turn),
            "accel" to readings(0.1 * sin(t * 5), 0.05, 9.81),
        ),
        "hearing" to json("level" to reading(0.04 + 0.03 * abs(sin(t * 1.7))), "petting" to (now < d.pettedUntil), "voice" to false),
        "sample_time_ms" to (clock.wall * 1000).rounded(),
    )
}
