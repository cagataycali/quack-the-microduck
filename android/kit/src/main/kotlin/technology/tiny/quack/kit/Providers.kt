package technology.tiny.quack.kit

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.text.NumberFormat

/**
 * The agents' model while a person edits it: what was saved, what changed and what may be sent.
 * The rules are the dashboard's own (`AgentModel.tsx` and `app/providers.py`).
 */
class ModelDraft(val saved: Provider) {
    /** The dashboard never sends a saved key back, so a key can only be kept, replaced or removed. */
    sealed interface Key {
        data object Keep : Key
        data object Remove : Key
        data class New(val text: String) : Key { override fun toString() = "New" }
    }
    data class Option(val id: String, val label: String)

    private var theModel by mutableStateOf(saved.model)
    private var theURL by mutableStateOf(saved.url)
    /** Another model or address forgets how the first one was tuned. */
    var model: String
        get() = theModel
        set(value) { if (value != theModel) { theModel = value; forgetTuning() } }
    /** Null when this provider has no address of its own. */
    var url: String?
        get() = theURL
        set(value) { if (value != theURL) { theURL = value; forgetTuning() } }
    var region by mutableStateOf(saved.region)
    var key by mutableStateOf<Key>(Key.Keep)
    /** Null leaves what the dashboard remembers for this model. */
    var effort by mutableStateOf<String?>(null)
    var verbosity by mutableStateOf<String?>(null)
    var tier by mutableStateOf<String?>(null)
    /** What the dashboard says another model than the saved one can do. Ask with [lookup]. */
    var found by mutableStateOf<Generation?>(null)
    private fun forgetTuning() { effort = null; verbosity = null; tier = null; found = null }

    /** "Local commands" runs on the dashboard's computer and has nothing to set. */
    val isLocal: Boolean get() = saved.id == "local"
    val isSavedModel: Boolean get() = model == saved.model && url == saved.url
    /** A key belongs to an address: with another one the dashboard drops it. */
    val hasSavedKey: Boolean get() = saved.hasKey && url == saved.url
    val generation: Generation? get() = if (isLocal || model.isBlank()) null else if (isSavedModel) saved.generation else found

    val lookup: ModelChoice? get() = if (isLocal || isSavedModel || model.isBlank()) null else ModelChoice(saved.id, model, url = url)
    val choice: ModelChoice
        get() {
            val sent = when (val key = key) { Key.Keep -> null; Key.Remove -> ""; is Key.New -> key.text.trim() }
            return ModelChoice(saved.id, model.trim(), sent, url?.trim(), region?.trim(), effort, tier, verbosity)
        }
    /** Why it cannot be saved yet, in the dashboard's words. */
    val problem: String? get() = if (isLocal) null else connectionProblem ?: if (model.isBlank()) "Choose a model" else null
    /** Why the dashboard cannot ask the provider for its models yet. */
    val connectionProblem: String?
        get() {
            if (isLocal) return null
            val holdsKey = when (val key = key) { Key.Keep -> hasSavedKey; Key.Remove -> false; is Key.New -> key.text.isNotBlank() }
            if (saved.key == "required" && !holdsKey) return "Add an API key for ${saved.label}"
            if (url?.isBlank() == true) return "Enter the server's base URL"
            if (region?.isBlank() == true) return "Enter an AWS region such as us-east-1"
            return null
        }
    fun differs(from: Settings.Agent): Boolean = saved.id != from.provider || !isSavedModel || region != saved.region || key != Key.Keep ||
        effort.let { it != null && it != saved.generation.effort } || verbosity.let { it != null && it != saved.generation.verbosity } ||
        tier.let { it != null && it != saved.generation.tier }

    // What can be chosen

    val efforts: List<Option>
        get() {
            val g = generation ?: return emptyList()
            val best = g.levels.lastOrNull()?.let { "Highest supported · " + level(it) } ?: "Highest when supported"
            return listOf(Option("auto", best), Option("default", "Provider default")) + g.levels.map { Option(it, level(it)) }
        }
    val verbosities: List<Option>
        get() = if (generation?.canSetVerbosity != true) emptyList() else listOf(Option("default", "Provider default")) + listOf("low", "medium", "high").map { Option(it, it.titled) }
    val tiers: List<Option>
        get() = if (generation?.fastSupported != true) emptyList() else
            listOf(Option("auto", "OpenAI project default"), Option("default", "Standard"), Option("fast", "Fast · 2× token price"))
    val limits: String
        get() = (generation?.output?.let { "Up to ${NumberFormat.getIntegerInstance().format(it)} output tokens." } ?: "The server sets the output limit.") +
            " More reasoning can increase cost and response time."
    val privacy: String
        get() = "Shared chat, notes, robot status and authorized camera frames go to ${saved.label}. Usage may be billed to your account." +
            if (saved.key.isEmpty()) "" else " Your key is stored on the dashboard's computer."

    companion object {
        /** `ModelDraft(agent)` edits the model in use, `ModelDraft(agent, "openai")` another provider's. Null when there is none. */
        operator fun invoke(agent: Settings.Agent, provider: String? = null): ModelDraft? = agent.options.firstOrNull { it.id == (provider ?: agent.provider) }?.let(::ModelDraft)
        fun level(name: String): String = if (name == "xhigh") "Extra high" else name.titled
    }
}

/** The models a provider offers to this key. The dashboard asks the provider, so it can take some seconds. */
suspend fun API.modelNames(choice: ModelChoice): List<String> = models(choice)["models"].array?.mapNotNull { it.string } ?: emptyList()
/** Seconds for one small request there and back. */
suspend fun API.ping(): Double {
    val start = Clock.now()
    data("/api/health", timeout = 5.0)
    return Clock.now() - start
}
