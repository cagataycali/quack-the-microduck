package technology.tiny.quack.kit

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Sending runs to a Hugging Face dataset. The dashboard does the work; this phone only asks how far it is. */
data class RunSync(val repo: String, val error: String, val total: Int, val checked: Int, val changed: Int, val running: Boolean) {
    val part: Double get() = if (total > 0) minOf(1.0, checked.toDouble() / total) else 0.0
    val page: HttpUrl? get() = if (repo.isEmpty()) null else "https://huggingface.co/datasets/$repo".toHttpUrlOrNull()

    /** What to send, and where. The token is used for this one transfer and never kept. */
    data class Form(val repo: String = "", val token: String = "", val create: Boolean = false, val open: Boolean = false) {
        /** "owner/name", also from a pasted link. Null when it cannot be one. */
        val dataset: String?
            get() {
                val name = repo.trim().substringAfter("huggingface.co/datasets/").trimEnd('/')
                return name.takeIf { it.matches(shape) && ".." !in it && "--" !in it && ends.none(it::endsWith) }
            }
        val key: String? get() = token.trim().takeIf { it.matches(secret) }
        /** Never the token. */
        override fun toString(): String = "Form($repo)"
    }
    companion object : Reads<RunSync> {
        private val shape = Regex("[A-Za-z0-9_\\-]+/[A-Za-z0-9_][A-Za-z0-9_.\\-]{0,95}")
        /** Hugging Face takes no name with such an end, and the dashboard refuses it too. */
        private val ends = listOf(".", "-", ".git")
        private val secret = Regex("hf_[A-Za-z0-9]+")
        override fun read(json: JSON): RunSync? = RunSync(
            json["repo"].string ?: return null, json["error"].string ?: "", json["total"].int ?: 0, json["checked"].int ?: 0, json["changed"].int ?: 0, json["running"].bool ?: false,
        )
    }
}

/** A whole run. Two minutes are a few megabytes, so it is read away from the main thread. */
suspend fun API.detail(run: String): RunDetail = get("/api/runs/$run", RunDetail, timeout = 60.0)
suspend fun API.picture(run: String, image: Int): ByteArray = data("/api/runs/$run/camera/$image", timeout = 20.0)

suspend fun API.syncProgress(): RunSync = get("/api/runs/hub", RunSync)
/**
 * Sends one run, or everything that fits a duck and an outcome. `count` is what the person saw: the dashboard refuses
 * when it no longer matches.
 */
suspend fun API.sync(form: RunSync.Form, count: Int, run: String = "", duck: String = "", outcome: String = ""): RunSync {
    val repo = form.dataset ?: throw QuackError.Refused("Enter the dataset as owner/name.")
    val token = form.key ?: throw QuackError.Refused("Enter a write token. It starts with hf_.")
    val body = json("repo" to repo, "token" to token, "create" to form.create, "public" to form.open, "count" to count, "id" to run, "duck" to duck, "outcome" to outcome)
    return call("POST", "/api/runs/hub", RunSync, body, timeout = 30.0)
}
