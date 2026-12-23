package technology.tiny.quack.agents

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.API
import technology.tiny.quack.kit.AgentsInfo
import technology.tiny.quack.kit.words

/** The agents' settings while a screen shows them: read every few seconds, changed one at a time. */
class AgentsModel {
    var info by mutableStateOf<AgentsInfo?>(null); private set
    /** Why the last thing failed, in the dashboard's words. */
    var problem by mutableStateOf("")
    /** Something is being changed. */
    var busy by mutableStateOf(false); private set
    /** The page a debug build was asked for has been opened. */
    internal var opened = false
    /** Rises with each change, so an older reading cannot undo it on screen. */
    private var turn = 0
    /** The problem is only that nothing could be read, so the next reading clears it. */
    private var offline = false

    suspend fun watch(api: API) {
        while (true) {
            val mine = turn
            try {
                val new = api.agents()
                if (mine == turn) { info = new; if (offline) { problem = ""; offline = false } }
            } catch (e: CancellationException) { throw e } catch (e: Exception) { if (mine == turn) { problem = e.words; offline = true } }
            delay(2500)
        }
    }
    /** Returns true when the dashboard took it. */
    suspend fun change(job: suspend () -> AgentsInfo?): Boolean {
        if (busy) return false
        turn += 1; busy = true; problem = ""; offline = false
        return try { AppModel.shared.sharing(job)?.let { info = it }; true } catch (_: CancellationException) { false } catch (e: Exception) { problem = e.words; false } finally { turn += 1; busy = false }
    }
    /** In the app's own scope: a change that was sent is finished also when the screen closes. */
    fun act(job: suspend () -> AgentsInfo?) { AppModel.shared.scope.launch { change(job) } }
}
