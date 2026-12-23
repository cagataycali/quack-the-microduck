package technology.tiny.quack.kit

/** What a screen or an agent asks a duck to do. */
internal data class DemoCommand(
    val action: String,
    val epoch: Int = -1,
    val stamp: Double = 0.0,
    val x: Double = 0.0, val y: Double = 0.0, val turn: Double = 0.0, val speed: Double = 0.2, val camera: Boolean = false,
    val yaw: Double = 0.0, val pitch: Double = 0.0, val roll: Double = 0.0, val neck: Double = 0.0, val height: Double = 0.0,
    val level: Double = 1.0, val on: Boolean = false, val alone: Boolean = false, val keep: Boolean = false, val aspect: Double = 1.33,
    val name: String = "",
    val steps: List<String> = emptyList(),
) {
    /** The arguments that a recorded run keeps of it. Null when it is nothing to record. */
    val args: Map<String, Any?>?
        get() = when (action) {
            "drive" -> mapOf("x" to x, "y" to y, "turn" to turn, "speed" to speed, "camera" to camera)
            "head" -> mapOf("yaw" to yaw, "pitch" to pitch, "roll" to roll, "neck" to neck, "alpha" to 0.4)
            "aim" -> mapOf("x" to x, "y" to y, "aspect" to aspect)
            "pose" -> mapOf("height" to height, "roll" to roll, "pitch" to pitch)
            "mouth", "volume" -> mapOf("level" to level)
            "express", "seat" -> mapOf("name" to name)
            "sound" -> mapOf("name" to name, "on" to on)
            "light" -> mapOf("name" to name, "level" to level, "on" to on)
            "play" -> mapOf("name" to name, "on" to on, "alone" to alone)
            "move" -> mapOf("name" to name, "command" to listOf(0, 0, 0))
            "combo" -> mapOf("steps" to steps)
            "photo" -> emptyMap()
            else -> null
        }

    companion object {
        private val actions = setOf("arm", "stop", "drive", "release", "head", "aim", "pose", "mouth", "express", "sound", "light", "volume", "photo", "play", "seat", "move", "combo")
        private val wide = -1e6..1e6
        private val numbers = mapOf(
            "x" to -1.0..1.0, "y" to -1.0..1.0, "turn" to -1.0..1.0, "speed" to 0.03..DemoStep.TOP, "level" to 0.0..1.0, "aspect" to 0.2..5.0,
            "yaw" to wide, "pitch" to wide, "roll" to wide, "neck" to wide, "height" to wide,
        )
        private val switches = setOf("camera", "on", "alone", "keep")

        /** Null when a real dashboard would call it an invalid command, so that a mistake shows here too. */
        fun read(json: JSON): DemoCommand? {
            for ((key, value) in json.fields ?: return null) {
                val good = when (key) {
                    "id", "to" -> true
                    "action" -> value.string in actions
                    "name" -> value.string?.let { it.letters <= 40 } ?: false
                    "steps" -> value.strings != null
                    "alpha" -> value.double != null
                    "command" -> value.array?.size == 3
                    in switches -> value.bool != null
                    else -> value.double?.let { v -> numbers[key]?.contains(v) } ?: false
                }
                if (!good) return null
            }
            fun number(key: String, usual: Double = 0.0) = json[key].double ?: usual
            fun switch(key: String) = json[key].bool ?: false
            return DemoCommand(
                json["action"].string ?: return null, x = number("x"), y = number("y"), turn = number("turn"), speed = number("speed", 0.2), camera = switch("camera"),
                yaw = number("yaw"), pitch = number("pitch"), roll = number("roll"), neck = number("neck"), height = number("height"),
                level = number("level", 1.0), on = switch("on"), alone = switch("alone"), keep = switch("keep"), aspect = number("aspect", 1.33),
                name = json["name"].string ?: "", steps = json["steps"].strings.orEmpty(),
            )
        }
    }
}
