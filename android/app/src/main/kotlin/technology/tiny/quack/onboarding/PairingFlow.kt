package technology.tiny.quack.onboarding

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.LocalNetwork
import technology.tiny.quack.kit.PairingLink
import technology.tiny.quack.kit.PairingPath
import technology.tiny.quack.kit.PairingProblem
import technology.tiny.quack.kit.claim
import technology.tiny.quack.kit.host
import technology.tiny.quack.kit.isLocal
import technology.tiny.quack.kit.path
import technology.tiny.quack.kit.place

/** Where the person is on the way from "what is this" to a paired phone. */
class PairingFlow {
    sealed interface Step {
        data object Welcome : Step
        data object Scan : Step
        /** A link opened from outside, or one that would replace a dashboard: nothing is sent before a yes. */
        data class Ask(val link: PairingLink) : Step
        data class Working(val link: PairingLink) : Step
        data class Failed(val link: PairingLink, val problem: PairingProblem) : Step
        data object Paired : Step
        /** Short pages after pairing, both optional. */
        data object Shortcuts : Step
        data object Controls : Step
    }
    var step by mutableStateOf<Step>(Step.Welcome); private set
    /** The link this phone was paired with here. Another one that arrives on the pages after it is a new question. */
    var paired: PairingLink? = null; private set
    /** Counts for haptics. */
    var pairedCount by mutableIntStateOf(0); private set
    var failedCount by mutableIntStateOf(0); private set
    private var job: Job? = null

    fun show(step: Step) {
        job?.cancel(); job = null
        this.step = step
    }

    /** Trades the code for a key and connects. The code works once, so this runs only on a scan or a tap. */
    fun pair(link: PairingLink, model: AppModel) {
        show(Step.Working(link))
        // A set link keeps the onboarding on screen while the app connects behind it.
        model.pairing = link
        job = model.scope.launch {
            try {
                // From Android 17 the person decides about the network at home. Without a yes everything there is silent.
                if (!LocalNetwork.allow(link.host)) throw PairingProblem.LocalNetwork(link.place)
                if (link.isLocal) reach(link)
                val dashboard = link.claim()
                // From here the code is used up: finish even if the person taps away.
                model.connect(dashboard)
                paired = link
                step = Step.Paired
                pairedCount += 1
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                var problem = e as? PairingProblem ?: PairingProblem.Unreachable(link.place)
                if (problem is PairingProblem.Unreachable) problem = when (link.path(within = 1.5)) {
                    PairingPath.offline -> PairingProblem.Offline
                    PairingPath.denied -> PairingProblem.LocalNetwork(link.place)
                    else -> problem
                }
                failedCount += 1
                step = Step.Failed(link, problem)
            }
        }
    }

    /** Wi-Fi that was just switched on needs a moment, and a code should not be lost to that. */
    private suspend fun reach(link: PairingLink) {
        var path = PairingPath.silent
        repeat(3) {
            path = link.path(within = 2.0)
            if (path == PairingPath.ready) return
            // A refusal comes at once.
            delay(400)
        }
        throw when (path) {
            PairingPath.denied -> PairingProblem.LocalNetwork(link.place)
            PairingPath.offline -> PairingProblem.Offline
            else -> PairingProblem.Unreachable(link.place)
        }
    }
}
