package technology.tiny.quack.kit

/** The pages of Care. */
enum class CareTopic {
    health, power, lifetime, diagnostics,
    policies, gamepad, photos, tags, recognition,
    looks, wifi, account,
    updates, system, services, report;

    /** A simulated duck has a body and a life, but no board, radio or programs. */
    val needsRobot: Boolean get() = this != health && this != lifetime
}

/** One thing about a duck that a person should know, and what to do about it. The first is the one thing to do now. */
data class CareAdvice(val id: String, val level: Level, val title: String, val detail: String, val button: String, val deed: Deed) {
    enum class Level { urgent, soon, idea }
    sealed interface Deed {
        data class Open(val topic: CareTopic) : Deed
        data object GetUp : Deed
        data object Reconnect : Deed
        data object Nothing : Deed
    }

    /** What was read from the robot. Leave out what is not known yet: nothing is guessed. */
    data class Reading(
        val links: API.Links? = null,
        val health: CareHealth? = null,
        val programs: List<CareProgram> = emptyList(),
        val system: CareSystem? = null,
        val units: List<CareUnit> = emptyList(),
        val policies: CarePolicies? = null,
    )

    companion object {
        fun list(duck: Duck, r: Reading = Reading()): List<CareAdvice> {
            val out = mutableListOf<CareAdvice>()
            fun add(id: String, level: Level, title: String, detail: String, button: String, deed: Deed) { out += CareAdvice(id, level, title, detail, button, deed) }
            val name = duck.name; val live = duck.live
            if (!live.online) {
                add("offline", Level.urgent, "$name is offline", CareWords.offline(live.error), "Check again", Deed.Reconnect)
                // The management link has its own way in, so its state still helps.
                if (duck.isReal && r.links?.radio == true) add(
                    "radio", Level.idea, "Its settings still answer",
                    "The dashboard reaches $name over ${if (r.links.link == "bluetooth") "Bluetooth" else "Wi-Fi"} management.", "Look at its Wi-Fi", Deed.Open(CareTopic.wifi),
                )
                return out
            }
            val health = r.health
            val performing = live.control.effect != null || live.control.combo != null
            if (duck.fallen && !performing) add("fallen", Level.urgent, "$name has fallen", "It can stand up by itself when there is room around it.", "Help it up", Deed.GetUp)
            val percent = health?.percent ?: live.health.battery?.percent
            if (percent != null && percent < 30) {
                val volts = health?.volts ?: live.health.battery?.volts
                val text = "${near(percent)}% left" + (volts?.let { " at ${CareWords.fixed(it, 1)} V" } ?: "") + "."
                if (percent < 15) add("battery", Level.urgent, "Charge it now", "$text Let it rest first.", "See its health", Deed.Open(CareTopic.health))
                else add("battery", Level.soon, "Charge it soon", text, "See its health", Deed.Open(CareTopic.health))
            }
            if (health?.degraded == true) add("health", Level.soon, "Something works less well", health.reason.ifEmpty { "A part of its hardware is missing or failing." }, "See its health", Deed.Open(CareTopic.health))
            else if ((health?.healthy ?: live.health.healthy) == false) {
                val why = if (health != null) health.reason else live.health.reason ?: ""
                add("health", Level.urgent, "$name is not well", why.ifEmpty { "It says something is wrong." }, "See its health", Deed.Open(CareTopic.health))
            }
            if (health != null && health.missing.isNotEmpty()) add(
                "bus", Level.urgent, if (health.missing.size == 1) "A motor does not answer" else "${health.missing.size} motors do not answer",
                "${health.busText}. Restarting the motors often brings them back.", "Open Power", Deed.Open(CareTopic.power),
            )
            if (live.safety?.limp == true && !duck.fallen) add("limp", Level.soon, "$name is limp", "Its joints have no power. Start it when it stands on the floor.", "Open Power", Deed.Open(CareTopic.power))
            else if (duck.isReal && (live.readiness.homed == false || live.readiness.enabled == false))
                add("asleep", Level.soon, "$name has not started", "Its joints are not ready to walk yet.", "Open Power", Deed.Open(CareTopic.power))
            if (!duck.isReal) return out

            for (program in r.programs) if (program.healthy == false)
                add("program-" + program.id, Level.urgent, "${program.name} has a problem", program.reason.ifEmpty { "It is not healthy." }, "Open updates", Deed.Open(CareTopic.updates))
            val bad = r.units.filter { it.isBad }
            if (bad.size == 1) add(
                "services", Level.soon, "${bad[0].role} is not running",
                "The program ${bad[0].name} ${if (bad[0].state == "failed") "stopped with an error" else "keeps restarting"}. Its log says why.", "See the log", Deed.Open(CareTopic.services),
            )
            else if (bad.isNotEmpty()) add("services", Level.soon, "${bad.size} programs are not running", bad.joinToString { it.role } + ".", "See the log", Deed.Open(CareTopic.services))
            for (slot in r.policies?.slots ?: emptyList()) if (slot.error.isNotEmpty())
                add("slot-" + slot.id, Level.soon, "${slot.name} could not be loaded", slot.error, "Open policies", Deed.Open(CareTopic.policies))
            if ((health?.slowed ?: 0) > 0) add("slow", Level.soon, "The board is hot", "It slowed itself down to cool off. A short rest helps.", "See its health", Deed.Open(CareTopic.health))
            if (r.links != null && !r.links.radio)
                add("radio", Level.soon, "Some settings cannot be changed", r.links.why.ifEmpty { "The management link does not answer." }, "Check again", Deed.Reconnect)
            val build = r.system?.ready
            if (build != null && !r.system.isBusy) add(
                "system", Level.idea, "A system update is ready",
                "Version ${build.version}" + (if (build.bytes > 0) ", ${CareWords.size(build.bytes)}" else "") + ". $name restarts for it.", "See the update", Deed.Open(CareTopic.system),
            )
            if (!duck.allowMotion) add("motion", Level.idea, "Movement is off", "$name may not move until you allow it in its settings on the Flock tab.", "", Deed.Nothing)
            return out.sortedBy { it.level }
        }
    }
}
