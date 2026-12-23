package technology.tiny.quack.kit

/** What a live session needs before it can start, each with the way to get it. */
data class LiveSessionNeed(val id: String, val text: String, val way: Way) {
    enum class Way {
        /** Only time or the dashboard's owner helps. */
        none,
        /** The Thinker's own switch "may gesture". */
        allowGestures,
        settings, agents,
        /** The duck's controls: the notice above the stick says what helps. */
        controls,
        /** This phone's own permissions. */
        microphone, camera,
    }
    enum class Permission { granted, askable, denied, missing }

    companion object {
        /** What is still missing, the most basic first. Empty when the session can start. */
        fun missing(info: AgentsInfo?, duck: Duck, settings: Settings?, whyNot: String?, microphone: Permission, camera: Permission): List<LiveSessionNeed> {
            val thinker = info?.thinkers?.get(duck.id)
            if (info == null || settings == null || thinker == null) return listOf(LiveSessionNeed("loading", "Loading this duck's settings.", Way.none))
            if (info.locked) return listOf(LiveSessionNeed("locked", "This is a local preview. A live session needs your own dashboard.", Way.none))
            return buildList {
                fun need(id: String, text: String, way: Way) { add(LiveSessionNeed(id, text, way)) }

                if (!thinker.video) need("model", "Choose OpenAI and GPT-6.3 Astra as the model. Only Astra can watch and listen.", Way.settings)
                else if (settings.agent?.current?.hasKey == false) need("key", "Add an API key for ${settings.agent.current?.label ?: "OpenAI"}.", Way.settings)
                if (thinker.senses) need("senses", "${duck.name} already watches and listens by itself. Turn off its own camera and microphone for the Thinker first.", Way.agents)
                else if (thinker.live.isNotEmpty()) need("live", "${duck.name} is live on another screen. End that session first.", Way.none)
                else if (thinker.thinking) need("thinking", "${duck.name} is thinking about its last check. Wait a moment.", Way.none)
                if (!thinker.gestures) need("gestures", "Let the Thinker gesture with ${duck.name}. It answers with an expression and never walks.", Way.allowGestures)
                if (duck.isReal) {
                    if (!settings.agentCamera || !settings.agentGestures) need("allowed", "Allow agents to use the camera and to gesture.", Way.settings)
                    if (!duck.live.camera) need("picture", "Waiting for a picture from ${duck.name}'s camera.", Way.none)
                }
                val control = duck.live.control
                if (!duck.free || control.driving || control.busy) need(
                    "controls",
                    if (duck.live.games.isEmpty() && !control.driving) whyNot ?: "${duck.name} must stand idle with its controls on." else "${duck.name} is playing or being driven. End that first.",
                    Way.controls,
                ) else if (duck.expressions.all { it in settings.withPosture }) need("expressions", "${duck.name} has no expression it can answer with.", Way.none)
                // A real duck may hear through its own microphone; the dashboard only says so once the session begins.
                val hearsItself = duck.isReal && info.voice.devices.firstOrNull { it.slug == duck.id }?.connected == true
                if (!hearsItself) {
                    if (microphone == Permission.denied) need("microphone", "Quack may not use the microphone. Allow it in the phone's Settings.", Way.microphone)
                    if (microphone == Permission.missing) need("microphone", "This device has no microphone.", Way.none)
                }
                if (!duck.isReal) {
                    if (camera == Permission.denied) need("camera", "Quack may not use the camera. A simulated duck sees through it.", Way.camera)
                    if (camera == Permission.missing) need("camera", "This device has no camera. A simulated duck sees through it.", Way.none)
                }
            }
        }
    }
}
