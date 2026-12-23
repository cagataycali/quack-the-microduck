package technology.tiny.quack.system

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import java.time.Instant
import technology.tiny.quack.MainActivity
import technology.tiny.quack.R
import technology.tiny.quack.kit.DuckActivity

/**
 * The ongoing notification: who, what, for how long, how far, and Stop. From Android 16 on it is also a Live Update,
 * beside the clock and at the top of the locked screen.
 */
internal object OngoingNote {
    fun id(kind: DuckActivity.Kind) = 100 + kind.ordinal

    /** `held` is the one the service itself shows. Only that one may look like a phone call. */
    fun of(context: Context, card: Ongoing.Card, held: Boolean): Notification {
        val about = card.activity
        val state = about.state
        val note = base(context, about).setContentText(state.line).setOngoing(true).setOnlyAlertOnce(true)
            .setDeleteIntent(QuackService.pending(context, QuackService.HIDE, about.kind.name))
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            // Behind a lock that hides what is private, the words of the duck are left out. Stop is not.
            .setPublicVersion(actions(context, base(context, about), about.kind, call = false).setOngoing(true).build())
            .setRequestPromotedOngoing(true)
        about.short.ifEmpty { null }?.let(note::setShortCriticalText)
        val end = state.until
        if (end != null) note.setWhen(end.toEpochMilli()).setUsesChronometer(true).setChronometerCountDown(true)
        else note.setWhen(about.started.toEpochMilli()).setUsesChronometer(true)
        val call = held && about.kind == DuckActivity.Kind.call
        when {
            call -> note.setStyle(NotificationCompat.CallStyle.forOngoingCall(person(context, about), QuackService.pending(context, QuackService.END, about.kind.name)))
            about.kind == DuckActivity.Kind.errand && Build.VERSION.SDK_INT >= 36 -> note.setStyle(progress(context, state))
            about.kind == DuckActivity.Kind.errand -> note.setProgress(maxOf(1, state.steps), state.step, state.steps < 2)
            else -> note.setStyle(NotificationCompat.BigTextStyle().bigText(state.line))
        }
        return actions(context, note, about.kind, call).build()
    }
    /** What is left for a moment after the end. */
    fun last(context: Context, about: DuckActivity, reason: String): Notification =
        base(context, about).setContentText(reason).setAutoCancel(true).setOnlyAlertOnce(true).setTimeoutAfter(20_000).setWhen(Instant.now().toEpochMilli()).setShowWhen(true).build()

    const val QUIET = 99
    /** For a command that takes a second. Android shows it only when it takes longer than ten. */
    fun quiet(context: Context): Notification = NotificationCompat.Builder(context, Channels.ongoing.name)
        .setSmallIcon(technology.tiny.quack.look.R.drawable.ic_note).setColor(context.getColor(R.color.green))
        .setContentTitle("Talking to your dashboard").setOngoing(true).setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_DEFERRED).build()

    private fun base(context: Context, about: DuckActivity) = NotificationCompat.Builder(context, Channels.ongoing.name)
        .setSmallIcon(technology.tiny.quack.look.R.drawable.ic_note)
        .setColor(context.getColor(R.color.green))
        .setContentTitle(about.name).setSubText(about.about)
        // Each stays on its own. In a bundle Stop would be one more tap away.
        .setGroup("ongoing ${about.kind.name}")
        .setLargeIcon(Portrait.square(about.duck))
        .setCategory(if (about.kind == DuckActivity.Kind.call) NotificationCompat.CATEGORY_CALL else NotificationCompat.CATEGORY_PROGRESS)
        .setContentIntent(open(context, "quack://open/${about.kind.screen}"))
    private fun actions(context: Context, to: NotificationCompat.Builder, kind: DuckActivity.Kind, call: Boolean): NotificationCompat.Builder {
        // A call brings its own button to hang up.
        if (!kind.onlyStops && !call) to.addAction(0, kind.button, QuackService.pending(context, QuackService.END, kind.name))
        return to.addAction(R.drawable.tile_stop, if (kind.onlyStops) "Stop" else "Stop the duck", QuackService.pending(context, QuackService.STOP))
    }
    private fun person(context: Context, about: DuckActivity) = Person.Builder().setName(about.name).setKey(about.duck).setImportant(true)
        .setIcon(IconCompat.createWithBitmap(Portrait.square(about.duck))).build()
    private fun progress(context: Context, state: DuckActivity.State): NotificationCompat.ProgressStyle {
        val style = NotificationCompat.ProgressStyle().setProgressTrackerIcon(IconCompat.createWithResource(context, technology.tiny.quack.look.R.drawable.ic_note))
        if (state.steps < 2) return style.setProgressIndeterminate(true)
        // One piece for each step, so that a person sees how many there are.
        repeat(state.steps) { style.addProgressSegment(NotificationCompat.ProgressStyle.Segment(10)) }
        return style.setProgress((state.step * 10 + 5).coerceIn(0, state.steps * 10))
    }

    fun open(context: Context, link: String): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(Intent.ACTION_VIEW, Uri.parse(link), context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
