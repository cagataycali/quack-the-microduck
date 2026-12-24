package technology.tiny.quack.kit

/** The dashboard's HTTP side. */
internal suspend fun DemoWorld.answer(request: DemoRequest): DemoAnswer {
    open()
    return try { route(request) } catch (no: DemoRefused) { DemoAnswer(json("detail" to no.text), no.status) }
}
private suspend fun DemoWorld.route(r: DemoRequest): DemoAnswer {
    val path = r.path
    fun number(name: String) = r.query[name]?.toIntOrNull() ?: 0
    if (r.method == "GET") when (path.getOrNull(0)) {
        "health" -> return DemoAnswer(json("ok" to true))
        "state" -> return need(r.query["duck"] ?: "").let { DemoAnswer(aboutJSON(it).with(liveJSON(it, null, detailed = true).fields.orEmpty())) }
        "config" -> return DemoAnswer(configJSON())
        "log" -> return DemoAnswer(json("rows" to store.recent(number("after")).map(DemoStore::line)))
        "camera" -> if (path.getOrNull(1) == "snapshot") {
            val d = need(r.query["duck"] ?: "")
            if (!d.isReal || !d.online) throw DemoRefused("No fresh camera frame", 503)
            return DemoAnswer(draw(shot(d), 640))
        }
        "chat" -> when (path.getOrNull(1)) {
            "history" -> return DemoAnswer(json("rows" to store.conversation(number("before"), number("after")).map(DemoStore::json)))
            "images" -> return DemoAnswer(draw(store.pictures[path.getOrNull(2)] ?: throw DemoRefused("Frame expired", 404), 640))
        }
        "sounds", "emotions" -> if (path.size == 3) return DemoAnswer(DemoSound.wav(path[1], path[2].toIntOrNull() ?: 0))
    }
    return when (path.getOrNull(0)) {
        "control" -> if (r.method == "POST" && path.getOrNull(1) == "stop") stopAnswer(r.body) else throw DemoRefused("Not Found", 404)
        "config" -> DemoAnswer(change(r.body))
        "chips" -> if (r.method == "DELETE") DemoAnswer(clearChips(r.query["duck"] ?: "")) else throw DemoRefused("Not Found", 404)
        "agents", "notes", "memory" -> DemoAnswer(agentsAnswer(r))
        "ducks" -> DemoAnswer(ducksAnswer(r))
        "guests" -> DemoAnswer(guestsAnswer(r))
        "look" -> if (r.method == "PUT" && path.size == 2) DemoAnswer(lookAnswer(r)) else throw DemoRefused("Not Found", 404)
        "moves" -> DemoAnswer(movesAnswer(r))
        "models" -> DemoAnswer(modelsAnswer(r))
        "runs" -> runsAnswer(r)
        "recordings" -> takesAnswer(r)
        "firmware" -> firmwareAnswer(r)
        else -> throw DemoRefused("Not Found", 404)
    }
}
private fun DemoWorld.stopAnswer(body: JSON): DemoAnswer {
    val wanted = body["ducks"].array.orEmpty().mapNotNull { it.string }
    wanted.forEach(::need)
    val results = ducks.filter { wanted.isEmpty() || it.id in wanted }.map { d ->
        Outcome(d.id, d.name, d.online, if (d.online) stop(d, "operator", body["source"].string ?: "", body["release"].bool ?: false) else "Stop unconfirmed. ${blocked(d) ?: ""}")
    }
    report()
    val good = results.all { it.ok }
    val text = DemoWorld.summary(results)
    return DemoAnswer(json("ok" to good, "message" to text, "detail" to text, "results" to DemoWorld.json(results)), if (good) 200 else 409)
}

// Settings

private val models = mapOf(
    "anthropic" to listOf("claude-opus-5-6", "claude-sonnet-5-6", "claude-haiku-5-5"), "openai" to listOf("gpt-6.3-astra", "gpt-6.3-mini"), "gemini" to listOf("gemini-3.8-pro", "gemini-3.8-flash"),
    "bedrock" to listOf("anthropic.claude-sonnet-5-6"), "ollama" to listOf("qwen4:8b"),
)
private class Brain(val id: String, val label: String, val key: String)
private val brains = listOf(
    Brain("local", "Local commands", ""), Brain("anthropic", "Anthropic", "required"), Brain("openai", "OpenAI", "required"), Brain("gemini", "Google Gemini", "required"),
    Brain("bedrock", "Amazon Bedrock", "optional"), Brain("ollama", "Ollama", ""), Brain("compatible", "OpenAI-compatible", "optional"),
)
private fun DemoWorld.generationJSON(provider: String): JSON {
    val p = if (provider == preferences.provider) preferences else DemoPreferences()
    return json(
        "levels" to if (provider == "ollama" || provider == "compatible") emptyList() else listOf("low", "medium", "high"), "output" to 8192,
        "can_set_verbosity" to (provider == "openai"), "fast_supported" to (provider == "openai"), "tier" to p.tier, "effort" to p.effort, "verbosity" to p.verbosity,
    )
}
private fun DemoWorld.configJSON(): JSON {
    val first = ducks.first()
    val options = brains.map {
        val mine = it.id == preferences.provider
        json(
            "id" to it.id, "label" to it.label, "model" to if (mine) preferences.model else models[it.id]?.first() ?: "", "key" to it.key, "has_key" to (it.id == "anthropic" || it.id == "openai"),
            "url" to if (it.id == "ollama" || it.id == "compatible") "" else null, "region" to if (it.id == "bedrock") "eu-central-1" else null, "generation" to generationJSON(it.id),
        )
    }
    fun ranges(all: Map<String, Span>) = all.mapValues { listOf(it.value.start, it.value.endInclusive) }
    return json(
        "name" to "Demo flock", "id" to first.id, "origin" to demoAddress, "mode" to first.mode, "sounds" to DemoStep.sounds, "lights" to DemoStep.lights,
        "preview" to false, "with_posture" to content.faces.filter { it.value.seats }.keys.sorted(), "reach" to json("head" to ranges(DemoStep.head), "body" to ranges(DemoStep.body), "speed" to DemoStep.TOP),
        "guest" to null, "robot_id" to first.robotID, "allow_motion" to true, "color" to first.color, "model" to preferences.model,
        "agent" to json("provider" to preferences.provider, "locked" to false, "options" to options), "personality" to preferences.personality,
        "agent_gestures" to preferences.gestures, "agent_moves" to preferences.moves, "agent_camera" to preferences.camera, "agent_tags" to preferences.tags,
    )
}
private fun DemoWorld.change(body: JSON): JSON {
    val personality = body["personality"].string ?: throw DemoRefused("Invalid request", 422)
    val gestures = body["agent_gestures"].bool ?: throw DemoRefused("Invalid request", 422)
    val old = preferences
    val choice = body["agent"]
    val provider = choice["provider"].string
    preferences = old.copy(personality = personality.trim(), gestures = gestures, moves = body["agent_moves"].bool ?: false, camera = body["agent_camera"].bool ?: old.camera, tags = body["agent_tags"].bool ?: old.tags)
    if (provider != null) {
        preferences = preferences.copy(
            provider = provider, model = choice["model"].string.orEmpty().ifEmpty { models[provider]?.first() ?: "" },
            effort = choice["effort"].string ?: old.effort, tier = choice["tier"].string ?: old.tier, verbosity = choice["verbosity"].string ?: old.verbosity,
        )
        store.add("operator", "settings", "Agent · ${provider.replaceFirstChar { it.uppercase() }} · ${preferences.model}")
    }
    store.add("operator", "settings", "Updated cockpit preferences")
    return configJSON()
}
private fun DemoWorld.modelsAnswer(r: DemoRequest): JSON {
    val provider = r.body["provider"].string ?: ""
    if (brains.none { it.id == provider }) throw DemoRefused("Invalid request", 422)
    if (r.path.size == 2) return generationJSON(provider)
    return json("models" to (models[provider] ?: throw DemoRefused("Type the model's name. This provider has no list.")))
}
