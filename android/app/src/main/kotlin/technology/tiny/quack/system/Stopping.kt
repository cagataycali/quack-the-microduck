package technology.tiny.quack.system

import android.app.Notification
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.CancellationException
import technology.tiny.quack.R
import technology.tiny.quack.app.Permit
import technology.tiny.quack.kit.Remote
import technology.tiny.quack.kit.words

/** Posts it when the person allows notifications. Nobody is asked here. */
internal fun post(context: Context, id: Int, note: Notification) {
    if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
    try { NotificationManagerCompat.from(context).notify(id, note) } catch (_: SecurityException) {}
}

/** Stop from anywhere outside the app. It says so when it could not reach the duck. */
internal object Stopping {
    private const val ID = 90

    /** Null when the dashboard said yes, else what went wrong. */
    suspend fun now(context: Context, duck: String?): String? = try {
        Remote.stop(duck)
        NotificationManagerCompat.from(context).cancel(ID)
        null
    } catch (e: CancellationException) { throw e } catch (e: Exception) { failed(context, duck, e) }

    fun failed(context: Context, duck: String?, why: Exception): String {
        val reason = why.words.removePrefix("Stop unconfirmed. ").trimEnd()
        val text = (if (reason.isEmpty() || reason.last() in ".!?") reason else "$reason.") + " Your duck may still be moving."
        post(context, ID, NotificationCompat.Builder(context, Channels.stop.name)
            .setSmallIcon(technology.tiny.quack.look.R.drawable.ic_note).setColor(context.getColor(R.color.green))
            .setContentTitle("Stop did not arrive").setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setCategory(NotificationCompat.CATEGORY_ERROR).setAutoCancel(true)
            .setContentIntent(OngoingNote.open(context, "quack://open/duck"))
            .addAction(R.drawable.tile_stop, "Stop again", QuackService.pending(context, QuackService.STOP, duck)).build())
        return text
    }
}
