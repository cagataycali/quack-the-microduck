package technology.tiny.quack.shortcuts

import android.Manifest
import android.app.NotificationManager
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import technology.tiny.quack.R
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Permit
import technology.tiny.quack.app.Section
import technology.tiny.quack.kit.Outside
import technology.tiny.quack.look.Theme
import technology.tiny.quack.system.ActionTile
import technology.tiny.quack.system.Alerts
import technology.tiny.quack.system.NewsWork
import technology.tiny.quack.system.StopTile
import technology.tiny.quack.system.TalkTile
import technology.tiny.quack.system.ThinkerTile
import technology.tiny.quack.system.Tiles
import technology.tiny.quack.system.WakeTile
import technology.tiny.quack.system.widget.AskWidgetReceiver
import technology.tiny.quack.system.widget.DuckWidgetReceiver
import technology.tiny.quack.system.widget.FlockWidgetReceiver
import technology.tiny.quack.system.widget.PictureWidgetReceiver
import technology.tiny.quack.system.widget.TalkWidgetReceiver

@Composable
private fun Add(what: String, onClick: () -> Unit) = TextButton(onClick, Modifier.semantics { contentDescription = "Add $what" }) { Text("Add") }

/** The widgets by name. Most launchers let the app place them. */
@Composable
internal fun WidgetRows() {
    val context = LocalContext.current
    val manager = remember { AppWidgetManager.getInstance(context) } ?: return
    val can = manager.isRequestPinAppWidgetSupported
    Section("Home screen", footer = if (can) "Hold a widget to change its size or its settings." else "Hold a free place on your home screen, choose Widgets, and look for Quack.") {
        for ((receiver, name, about) in listOf(
            Triple(DuckWidgetReceiver::class.java, R.string.widget_duck, R.string.widget_duck_about), Triple(FlockWidgetReceiver::class.java, R.string.widget_flock, R.string.widget_flock_about),
            Triple(PictureWidgetReceiver::class.java, R.string.widget_picture, R.string.widget_picture_about), Triple(AskWidgetReceiver::class.java, R.string.widget_ask, R.string.widget_ask_about),
            Triple(TalkWidgetReceiver::class.java, R.string.widget_talk, R.string.widget_talk_about),
        )) row(context.getString(name), context.getString(about), trailing = if (can) ({ Add("the widget ${context.getString(name)}") { manager.requestPinAppWidget(ComponentName(context, receiver), null, null) } }) else null)
    }
}

/** The tiles by name. Android 13 and later can add them from here. */
@Composable
internal fun TileRows() {
    val context = LocalContext.current
    val can = Build.VERSION.SDK_INT >= 33
    Section("Quick Settings", footer = if (can) "Hold a tile to choose its duck or its command." else "Pull down from the top twice, tap the pencil, and drag Quack’s tiles up. Hold a tile to choose its duck or its command.") {
        fun tile(kind: Class<out technology.tiny.quack.system.QuackTile>, name: Int, sign: Int, about: String) = row(context.getString(name), about, trailing = if (can) ({
            Add("the tile ${context.getString(name)}") { Tiles.add(context, kind, name, sign) { there -> if (there) AppModel.shared.say("${context.getString(name)} is in Quick Settings") } }
        }) else null)
        tile(StopTile::class.java, R.string.tile_stop, R.drawable.tile_stop, "Every duck, also while the phone is locked")
        tile(TalkTile::class.java, R.string.tile_talk, R.drawable.tile_mic, "Opens a voice call")
        tile(WakeTile::class.java, R.string.tile_wake, R.drawable.tile_wake, "Stand up or sit down. A real duck asks first.")
        tile(ActionTile::class.java, R.string.tile_action, R.drawable.tile_action, "One command you choose")
        tile(ThinkerTile::class.java, R.string.tile_thinker, R.drawable.tile_thinker, "Lets your duck look around and act by itself")
    }
}

/** What Quack may tell while it is closed. Android has the last word, so the page looks again whenever it comes back. */
@Composable
internal fun NotificationRows() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var looks by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { looks += 1; onPauseOrDispose {} }
    val may = remember(looks) { NotificationManagerCompat.from(context).areNotificationsEnabled() }
    var on by remember { mutableStateOf(Alerts.on) }
    val warning = Theme.amberText
    val promoted = remember(looks) { Build.VERSION.SDK_INT < 36 || context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications() }
    Section("Notifications", footer = "While your duck plays, walks or talks, a notification shows it, with Stop. For warnings Quack asks your dashboard about every half hour.") {
        if (!may) row("Notifications are off", "Without them you see no Stop outside Quack.", sign = "bell.slash.fill", color = warning, trailing = {
            TextButton({
                scope.launch {
                    val permission = Manifest.permission.POST_NOTIFICATIONS
                    // Android asks twice at most. Afterwards only its settings help.
                    if (Build.VERSION.SDK_INT < 33 || Permit.has(context, permission) || Permit.isFinal(permission) || !Permit.ask(permission)) context.settings(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    looks += 1; NewsWork.plan(context)
                }
            }) { Text("Allow") }
        })
        switch("Warn me about my duck", on && may, "When a real duck’s battery is low, or it fell over", sign = "bell.fill", enabled = may) { new -> Alerts.on = new; on = new; NewsWork.plan(context) }
        if (may && !promoted) row("Show beside the clock", "Android can keep a running call or walk in sight.", sign = "clock", onClick = { context.settings("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS") })
    }
}
private fun Context.settings(page: String) {
    val intent = Intent(page).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
    try { startActivity(intent) } catch (_: ActivityNotFoundException) { try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: ActivityNotFoundException) {} }
}
/** Read again each time the page is drawn, also after coming back from the page that switches it. */
@Composable
internal fun outsideOn(): Boolean {
    var on by remember { mutableStateOf(Outside.saved().on) }
    LifecycleResumeEffect(Unit) { on = Outside.saved().on; onPauseOrDispose {} }
    return on
}
