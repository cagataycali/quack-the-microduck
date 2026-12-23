package technology.tiny.quack.system

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationManagerCompat

/** The kinds of notifications. The person can silence each of them by itself in Android's settings. */
enum class Channels(private val title: String, private val about: String, private val importance: Int) {
    /** Low, so it never rings: it changes all the time. */
    ongoing("While something runs", "What a duck does now, with Stop. Shown during calls, games, drives and errands.", NotificationManager.IMPORTANCE_LOW),
    /** Rings, because a Stop that did not arrive matters more than anything else. */
    stop("Stop did not arrive", "Says when a Stop from a widget, a tile or a notification could not reach your duck.", NotificationManager.IMPORTANCE_HIGH),
    answers("Answers", "What came of something you asked for from a widget, a shortcut or another app, and questions before a duck walks by itself.", NotificationManager.IMPORTANCE_HIGH),
    ducks("Your ducks", "A battery that runs low and a duck that fell over.", NotificationManager.IMPORTANCE_DEFAULT);

    companion object {
        /** Making them again changes nothing, except for a new name after an update. */
        fun make(context: Context) = NotificationManagerCompat.from(context).createNotificationChannels(
            entries.map { NotificationChannel(it.name, it.title, it.importance).apply { description = it.about; setShowBadge(it != ongoing) } },
        )
    }
}
