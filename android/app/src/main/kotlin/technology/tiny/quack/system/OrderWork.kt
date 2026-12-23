package technology.tiny.quack.system

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Order

/** An order from another app while Quack is in the background, where Android starts no service. It begins at once. */
class OrderWork(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val order = Order.read(inputData.getString("order")) ?: return Result.failure()
        // A walk that Android began a second time by itself would be a surprise.
        if (runAttemptCount > 0) return Result.failure()
        Doing.run(applicationContext, order, inputData.getLong("number", 0), inputData.getBoolean("sure", false), JSON.parse(inputData.getString("asker").orEmpty())?.let(Asker::read))
        return Result.success()
    }
    /** Before Android 12 an urgent job is a service after all. */
    override suspend fun getForegroundInfo(): ForegroundInfo {
        Channels.make(applicationContext)
        return ForegroundInfo(OngoingNote.QUIET + 1000, OngoingNote.quiet(applicationContext))
    }
    companion object {
        fun start(context: Context, order: Order, sure: Boolean, number: Long, asker: Asker?) {
            val work = OneTimeWorkRequestBuilder<OrderWork>().setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
                .setInputData(workDataOf("order" to order.json.line, "sure" to sure, "number" to number, "asker" to asker?.json?.line)).build()
            // One after another: two walks at once would only take the controls from each other.
            WorkManager.getInstance(context).enqueueUniqueWork("order", ExistingWorkPolicy.APPEND_OR_REPLACE, work)
        }
    }
}
