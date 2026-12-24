package technology.tiny.quack.kit

/**
 * The same one-shot commands on the watch: `Remote.phone = WristRemote(pipe)`. There they travel through the phone, which
 * holds the live link, and everything that calls [Remote] works on both devices unchanged.
 */
class WristRemote(private val pipe: WristPipe) : RemotePhone {
    override suspend fun run(steps: List<String>, duck: String?, sure: Boolean, within: Double): Errand =
        when (val answer = pipe.ask(WristAsk.Perform(duck, steps, sure), within + 4)) {
            is WristAnswer.Errand -> Errand(answer.duck, answer.text, answer.finished)
            is WristAnswer.Question -> throw Steps.Question(answer.title, answer.text)
            is WristAnswer.Failed -> throw QuackError.Refused(answer.why)
            else -> throw QuackError.Unreachable
        }
    override suspend fun act(action: String, params: Map<String, Any?>, duck: String?): String {
        val id = duck ?: Vault.defaults["lastDuck"] ?: Glance.saved()?.birds?.firstOrNull()?.id ?: throw QuackError.Refused("Choose a duck first.")
        val all = params.mapValues { JSON.of(it.value) }
        // The phone says whether the duck may move, as for its own shortcuts. A real duck's motion stays as it is.
        if (action != "play" || all["on"]?.bool != false) pipe.words(WristAsk.Enable(id, null), within = 12.0)
        return pipe.words(WristAsk.Act(id, action, all))
    }
    /** With the phone near the agent may move the duck. Without it the agent still answers, over HTTPS. */
    override suspend fun ask(message: String, duck: String?, picture: Boolean): String {
        val api = Remote.api()
        // The phone's answer may be newer than the one here. If it has none, it asks the next time it is opened.
        if (api.unasked(message) != null) {
            val news = (maybe { pipe.ask(WristAsk.AskFirst(SharedKind.messages), within = 4.0) } as? WristAnswer.Pairing)?.pairing
            if (news != null && news.dashboard == api.dashboard) api.consent.set(news.grants ?: emptyMap(), at = api.dashboard)
        }
        val peer = (maybe { pipe.ask(WristAsk.State, within = 4.0) } as? WristAnswer.State)?.state?.peer ?: ""
        val birds = Glance.saved()?.birds.orEmpty()
        val meant = birds.firstOrNull { it.id == duck }?.takeIf { birds.size > 1 }
        return Remote.said(api, if (meant == null) message else "${meant.name}, $message", peer, picture)
    }
    override suspend fun see(question: String, duck: String?): Sight {
        val api = Remote.api()
        val one = api.state(duck ?: Vault.defaults["lastDuck"] ?: "")
        Remote.mustBeOnline(one)
        val picture = api.snapshot(one.id)
        val info = maybe { api.agents() }
        val words = if (info != null && info.model && !info.locked) ask(question, one.id, picture = true) else Remote.seen(one.live.sees)
        return Sight(one.id, one.name, picture, words)
    }
}
