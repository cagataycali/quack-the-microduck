package technology.tiny.quack.system

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.News
import technology.tiny.quack.kit.Remote
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.system.widget.Widgets

/**
 * Asks the dashboard for news now and then while Quack is closed: for widgets, and for the warnings a person wants.
 * Nobody asks without one of the two, and never more often than every half hour. Android puts it together with the work
 * of other apps, so it costs next to nothing.
 */
class NewsWork(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        // Unpaired in the meantime.
        if (Vault.load() == null) { plan(applicationContext); Board.changed(applicationContext); return Result.success() }
        look(applicationContext, fresh = 60.0, camera = true)
        return Result.success()
    }
    companion object {
        private const val NAME = "news"
        /** Without a network it runs too: then the widgets show how old their news is. */
        suspend fun look(context: Context, fresh: Double, camera: Boolean) {
            val news = News.load(fresh)
            if (camera) for (duck in Widgets.cameras(context)) {
                // A yes for the camera counts for one dashboard, also when that is forgotten while its picture is on the way.
                if (!SystemLink.knows(Vault.load())) break
                val picture = try { Remote.api().snapshot(duck) } catch (e: CancellationException) { throw e } catch (_: Exception) { continue }
                if (SystemLink.knows(Vault.load())) Album.save(duck, picture)
            }
            if (news != null) Alerts.look(context, news.birds)
            Board.changed(context)
        }
        fun plan(context: Context) {
            val work = WorkManager.getInstance(context)
            if (Vault.load()?.isDemo != false || !Widgets.any(context) && !Alerts.wanted(context)) { work.cancelUniqueWork(NAME); return }
            work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.KEEP, PeriodicWorkRequestBuilder<NewsWork>(30, TimeUnit.MINUTES, 15, TimeUnit.MINUTES).build())
        }
        fun now(context: Context) { WorkManager.getInstance(context).enqueueUniqueWork("$NAME now", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<NewsWork>().build()) }
    }
}
