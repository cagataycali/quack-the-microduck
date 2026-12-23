package technology.tiny.quack.system

import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import technology.tiny.quack.R
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.Happening
import technology.tiny.quack.kit.Vault

/** Warnings about a real duck while Quack is closed: its battery runs low, or it fell over. */
object Alerts {
    private const val KEY = "alerts"
    private fun id(what: Happening) = 200 + (what.duck + what.kind).hashCode().mod(10_000)

    /** The person's own switch, on the page Shortcuts and widgets. On at first, but nothing comes without Android's permission. */
    var on: Boolean
        get() = Vault.defaults[KEY] != "off"
        set(value) { Vault.defaults[KEY] = if (value) null else "off" }
    fun allowed(context: Context): Boolean {
        val manager = NotificationManagerCompat.from(context)
        return manager.areNotificationsEnabled() && manager.getNotificationChannelCompat(Channels.ducks.name)?.importance != NotificationManager.IMPORTANCE_NONE
    }
    /** Worth asking the dashboard for, now and then. A simulated duck needs nobody. */
    fun wanted(context: Context): Boolean = on && allowed(context) && Glance.saved()?.birds?.any { it.isReal } == true

    fun look(context: Context, birds: List<Glance.Bird>) {
        val before = Happening.Told.saved()
        val (news, told) = Happening.new(birds, before)
        if (told != before) told.save()
        // What is over needs no warning any more.
        for (gone in before.keys - told.keys) { val (kind, duck) = gone.split(":", limit = 2).takeIf { it.size == 2 } ?: continue; NotificationManagerCompat.from(context).cancel(200 + (duck + kind).hashCode().mod(10_000)) }
        // On the screen the person sees it anyway.
        if (!on || AppModel.shared.visible) return
        Channels.make(context)
        for (what in news) post(context, id(what), NotificationCompat.Builder(context, Channels.ducks.name)
            .setSmallIcon(technology.tiny.quack.look.R.drawable.ic_note).setColor(context.getColor(R.color.green)).setLargeIcon(Portrait.square(what.duck))
            .setContentTitle(what.title).setContentText(what.text).setCategory(NotificationCompat.CATEGORY_STATUS).setAutoCancel(true)
            .setContentIntent(OngoingNote.open(context, "quack://duck/${what.duck}/${if (what.kind == Happening.Kind.fallen) "care" else "duck"}")).build())
    }
}
