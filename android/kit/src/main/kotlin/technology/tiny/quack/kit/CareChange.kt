package technology.tiny.quack.kit

import kotlinx.coroutines.CancellationException

/**
 * Puts another version of a program on the robot and believes it only when the robot itself says that it runs.
 * The robot restarts parts of itself while it does this, so its first answer alone proves nothing.
 * Returns what to tell the person; throws when the change is not confirmed.
 */
suspend fun CareDesk.change(duck: String, program: String, call: String, version: String? = null, onlyCheck: Boolean = false): String {
    // Progress keeps arriving when the page is closed.
    flock.watch("care change", Sense.updates)
    try {
        val answer = try { ask(duck, call, sparse("component" to program, "version" to version, "dry_run" to if (onlyCheck) true else null)) }
        catch (e: CancellationException) { throw e } catch (e: Exception) { look(duck, program); throw e }
        val now = look(duck, program)
        if (answer["outcome"].string == "dry_run_passed") return "${answer["candidate"].string ?: version ?: "The version"} fits this robot. Nothing was changed."
        val wanted = answer["to"].string ?: answer["version"].string
        val active = now.releases.firstOrNull { it.active }?.id
        if (answer["started"].bool == true || wanted == null || wanted != active || wanted != now.program?.installed || now.program.healthy == false) {
            val why = if (answer["started"].bool == true) CareWords.away else "The change is not confirmed."
            throw QuackError.Refused("$why In use: ${active ?: "unknown"}. Look at the earlier updates below.")
        }
        if (answer["outcome"].string != "already_current") return "$wanted runs now"
        val stale = (answer["stale"].array ?: emptyList()).mapNotNull { it.string }
        return "$wanted runs already" + if (stale.isEmpty()) "" else ". Still to restart: ${stale.joinToString()}"
    } finally { flock.watch("care change", null) }
}

private class Offered(val releases: List<CareRelease>, val program: CareProgram?)
private suspend fun CareDesk.look(duck: String, program: String): Offered {
    suspend fun tried(call: String, params: JSON = json()): JSON? = try { ask(duck, call, params) } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    val releases = tried("update.listInstalled", json("component" to program))?.let(CareRelease::list) ?: emptyList()
    val programs = tried("update.status")?.let(CareProgram::list) ?: emptyList()
    tried("update.log")
    return Offered(releases, programs.firstOrNull { it.id == program })
}
