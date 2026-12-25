package technology.tiny.quack.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import okhttp3.HttpUrl.Companion.toHttpUrl
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.DuckActivity
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.Outside
import technology.tiny.quack.kit.Vault

/**
 * Only in debug builds: shows and ends cards from the command line, to look at them without a call.
 *
 *     adb shell am broadcast -n technology.tiny.quack/.system.Lab --es card call --es line Hello --ez microphone true
 *     adb shell am broadcast -n technology.tiny.quack/.system.Lab --es end call --es line "The dashboard hung up"
 *
 * `--es do "make sound:chirp"` opens the small window for a command.
 * `--es pair http://10.0.2.2:8123 --es token <key>` keeps a dashboard, for commands while the app does not run, and
 * `--ez outside true` lets other apps in with the key "lab"; `--ez walks true` also for a real duck.
 */
class Lab : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // What another app would hear.
        if (intent.action == Outside.ANSWER) { Log.i("QuackLab", "answer to ${intent.getStringExtra("action")}: ok ${intent.getBooleanExtra("ok", false)}, ${intent.getStringExtra("text")}"); return }
        val line = intent.getStringExtra("line") ?: "I see a door and a chair."
        DuckActivity.Kind.named(intent.getStringExtra("card"))?.let { kind ->
            val old = cards[kind]
            if (old != null) old.update(line, 86, intent.getBooleanExtra("speaking", false))
            else cards[kind] = CallActivity(kind, "lab", intent.getStringExtra("name") ?: "Pip", line, 86, intent.getBooleanExtra("microphone", false))
        }
        DuckActivity.Kind.named(intent.getStringExtra("end"))?.let { cards.remove(it)?.end(intent.getStringExtra("line").orEmpty()) }
        intent.getStringExtra("pair")?.let { Vault.save(Dashboard(it.toHttpUrl(), intent.getStringExtra("token").orEmpty())) }
        if (intent.hasExtra("outside")) Outside(intent.getBooleanExtra("outside", false), "lab", intent.getBooleanExtra("walks", false)).save()
        // While the app is on the screen: the small window, as from a widget or the launcher.
        intent.getStringExtra("do")?.split(" ", limit = 2)?.let { (kind, what) -> context.startActivity(OrderActivity.intent(context, Order(Order.Kind.valueOf(kind), what = what))) }
        Log.i("QuackLab", "cards ${Ongoing.cards.keys}, held ${cards.map { (kind, card) -> kind to card.holds }}")
    }
    private companion object { val cards = mutableMapOf<DuckActivity.Kind, CallActivity>() }
}
