package technology.tiny.quack.talk

import android.annotation.SuppressLint
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.text.format.DateFormat
import androidx.compose.runtime.snapshotFlow
import java.util.Date
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Settings
import technology.tiny.quack.kit.Sharing
import technology.tiny.quack.kit.shortTime

/** The conversation's place in the app. */
internal object AppHome : ChatModel.Home {
    private val model: AppModel get() = AppModel.shared
    override val scope: CoroutineScope get() = model.scope
    override val flock: Flock? get() = model.flock
    override val settings: Settings? get() = model.settings
    override suspend fun allows(sharing: Sharing): Boolean = model.allows(sharing)

    override suspend fun awake(job: suspend () -> Unit) {
        model.awake += "chat"
        val leaving = scope.launch { snapshotFlow { model.visible }.first { !it }; AnswerJob.start() }
        try { job() } finally { leaving.cancel(); AnswerJob.end(); model.awake -= "chat" }
    }
}

/**
 * Android freezes an app soon after the person left it, and the dashboard ends an answer whose listener has gone. This
 * asks for the time to hear the rest. It does nothing by itself: the answer goes on in [ChatModel].
 */
@SuppressLint("SpecifyJobSchedulerIdRange")
class AnswerJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        if (!wanted) return false
        running = this to params
        return true
    }
    override fun onStopJob(params: JobParameters): Boolean {
        running = null
        if (wanted) AppModel.shared.chat.cancel()
        return false
    }

    companion object {
        private const val ID = 7301
        private var app: Context? = null
        private var wanted = false
        private var running: Pair<AnswerJob, JobParameters>? = null

        internal fun keep(app: Context) { this.app = app }
        internal fun start() {
            // Older systems leave an app alone for longer than an answer takes.
            val app = app?.takeIf { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S } ?: return
            wanted = true
            val jobs = app.getSystemService(JobScheduler::class.java)
            val job = JobInfo.Builder(ID, ComponentName(app, AnswerJob::class.java))
            if (jobs.schedule(job.setExpedited(true).build()) != JobScheduler.RESULT_SUCCESS) jobs.schedule(job.setExpedited(false).setOverrideDeadline(0).build())
        }
        internal fun end() {
            if (!wanted) return
            wanted = false
            running?.let { (job, params) -> job.jobFinished(params, false) } ?: app?.getSystemService(JobScheduler::class.java)?.cancel(ID)
            running = null
        }
    }
}

/** What Talk and Agents need to know about this phone. Called once at launch. */
fun prepareTalk(app: Context) {
    AnswerJob.keep(app)
    // Follows the phone's 12- or 24-hour setting, which plain Java does not know.
    shortTime = { DateFormat.getTimeFormat(app).format(Date.from(it)) }
}
