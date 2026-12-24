package technology.tiny.quack.system

import android.app.NotificationManager
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import androidx.test.uiautomator.By
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.DuckCase
import technology.tiny.quack.Server
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.eventually
import technology.tiny.quack.flock.enable
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.DuckActivity
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.Outside
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.system.widget.AskWidgetReceiver
import technology.tiny.quack.system.widget.DuckWidgetReceiver
import technology.tiny.quack.system.widget.FlockWidgetReceiver
import technology.tiny.quack.system.widget.PictureWidgetReceiver
import technology.tiny.quack.system.widget.TalkWidgetReceiver
import technology.tiny.quack.system.widget.WidgetSettings
import technology.tiny.quack.system.widget.Widgets

/** What works without the app's screens: commands, notifications and other apps, against a simulated and a pretend real duck. */
class OutsideTaps : DuckCase() {
    private fun start(server: Server = sim) {
        main { Vault.defaults["lastDuck"] = null; Outside.clear() }
        open(server, Screen.shortcuts)
        val ids = AppModel.shared.flock!!.about.map { it.id }
        eventually("the phone knows the names") { Catalog.saved().ducks.map { it.id } == ids && Catalog.saved().sounds.isNotEmpty() }
    }
    private fun notes(): List<StatusBarNotification> = context.getSystemService(NotificationManager::class.java).activeNotifications.toList()
    private fun note(title: String) = notes().firstOrNull { it.notification.extras.getCharSequence("android.title")?.toString() == title }
    private fun StatusBarNotification.press(name: String) = notification.actions.first { it.title.toString() == name }.actionIntent.send()
    /** Carries it out as a widget or a tile does, and waits for the answer. */
    private fun order(order: Order): Outcomes.State {
        var number = 0L
        main { number = QuackService.order(context, order) }
        return answer(number)
    }
    private fun answer(number: Long): Outcomes.State {
        var state: Outcomes.State? = null
        eventually("an answer", 20.0) { Outcomes.now.value?.takeIf { it.number == number && it.state !is Outcomes.State.Running }?.let { state = it.state }; state != null }
        return state!!
    }
    private val walking get() = Order(Order.Kind.combo, what = "walk forward 6, look up")

    @Test fun stopFromTheNotificationWhileAway() {
        start(); allowSim()
        main { QuackService.order(context, walking) }
        eventually("it walks") { sim.state().at("control.combo") != null }
        phone.pressHome()
        // Leaving closes the app's own link, and that must not take the walk with it.
        eventually("the app is away") { !AppModel.shared.visible }
        // An answer has the duck's name for a title too.
        fun card() = notes().firstOrNull { it.id == OngoingNote.id(DuckActivity.Kind.errand) }
        try { eventually("a card with its steps") { card()?.notification?.extras?.getCharSequence("android.text")?.startsWith("walk forward", ignoreCase = true) == true } } catch (e: AssertionError) {
            throw AssertionError("No card. Notes: ${notes().map { "${it.id} ${it.notification.extras.getCharSequence("android.title")}: ${it.notification.extras.getCharSequence("android.text")}" }}, cards ${Ongoing.cards}, outcome ${Outcomes.now.value}, control ${sim.state().at("control")}")
        }
        assertTrue("It still walks", sim.state().at("control.combo") != null)
        card()!!.press("Stop")
        eventually("it stands") { sim.state().at("control.combo") == null }
        eventually("the card is gone") { Ongoing.cards.isEmpty() }
    }
    /** The buttons outside the app say "Stop all ducks". The duck shown last may not be the one that walks. */
    @Test fun stopReachesADuckThatIsNotShown() = withPuddle { id ->
        start()
        main { AppModel.shared.enable(listOf("duck", id)) }
        eventually("Puddle may move") { sim.state(id).bool("control.armed") && AppModel.shared.flock!!.duck(id)?.ready == true }
        assertEquals("Duck is the one shown last", "duck", Catalog.saved().duck(null)?.id)
        main { QuackService.order(context, walking.copy(duck = id)) }
        eventually("Puddle walks") { sim.state(id).at("control.combo") != null }
        val said = order(Order(Order.Kind.stop))
        assertTrue("$said", said is Outcomes.State.Done)
        // Not after the walk has ended by itself.
        eventually("Puddle stands", 2.0) { sim.state(id).at("control.combo") == null }
    }
    /** The dashboard hangs. The person has to hear that, and the button for another try has to work. */
    @Test fun stopThatDoesNotArriveSaysSo() {
        start()
        pause()
        try {
            val said = order(Order(Order.Kind.stop))
            assertTrue("It must not say that the duck stands", said is Outcomes.State.Failed)
            assertNotNull(note("Stop did not arrive"))
        } finally { wake() }
        note("Stop did not arrive")!!.press("Stop again")
        eventually("the warning goes away") { note("Stop did not arrive") == null }
    }
    @Test fun aRealDuckAsksFirst() {
        start(robot)
        val rest = Order(Order.Kind.wake, on = false)
        assertTrue(order(rest) is Outcomes.State.Asks)
        val asks = "Let ${Catalog.saved().ducks[0].name} rest?"
        eventually("the question is a notification") { note(asks) != null }
        note(asks)!!.press("No")
        eventually("nothing is asked any more") { notes().none { it.id == Doing.QUESTION } }
        // The small window asks the same, and closing it is a no.
        main { context.startActivity(OrderActivity.intent(context, rest)) }
        need(By.textStartsWith("It sits down")); tap("No")
        eventually("the window is gone") { !has(By.textStartsWith("It sits down")) }
        assertTrue("It still stands", robot.state().bool("online") && robot.state().at("seat") != true)
    }
    @Test fun anotherAppNeedsTheKeyAndLeave() {
        start(robot)
        val heard = LinkedBlockingQueue<Intent>()
        val ear = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { heard += i } }
        ContextCompat.registerReceiver(context, ear, IntentFilter(Outside.ANSWER), ContextCompat.RECEIVER_EXPORTED)
        fun ask(name: String, key: String = "", vararg extras: Pair<String, String>): Pair<Boolean, String> {
            heard.clear()
            context.sendBroadcast(Intent(Outside.PREFIX + name).setPackage(context.packageName).putExtra(Outside.SECRET, key).putExtra(Outside.REPLY, context.packageName).apply { extras.forEach { (k, v) -> putExtra(k, v) } })
            val answer = heard.poll(25, TimeUnit.SECONDS) ?: throw AssertionError("No answer to $name")
            return answer.getBooleanExtra("ok", false) to answer.getStringExtra("text").orEmpty()
        }
        try {
            assertFalse("Off at first", ask("STOP").first)
            main { Outside(on = true, key = "abc").save() }
            assertTrue("Stop needs no key", ask("STOP").first)
            assertTrue(ask("CHECK", "wrong").second.startsWith("The key is wrong"))
            assertTrue(ask("CHECK", "abc").first)
            val refused = ask("WALK", "abc", "direction" to "forward")
            assertFalse(refused.first); assertTrue(refused.second, refused.second.contains("may not move"))
            assertFalse("It did not move", robot.state().driving)
        } finally { context.unregisterReceiver(ear); main { Outside.clear() } }
    }
    @Test fun forgettingLeavesNothing() {
        start()
        assertTrue(order(Order(Order.Kind.see)) !is Outcomes.State.Running)
        Album.save("duck", ByteArray(8)); main { Outside(on = true, key = "abc", walks = true).save() }
        main { AppModel.shared.disconnect() }
        assertEquals(Catalog(), Catalog.saved()); assertNull(Glance.saved()); assertNull(Album.date("duck")); assertEquals(Outside(), Outside.saved())
        assertTrue(notes().toString(), notes().isEmpty())
        eventually("nothing comes back") { Catalog.saved() == Catalog() && Glance.saved() == null }
    }
    /** Every kind of widget, the camera twice, bound to Android as a home screen does it. Each gets choices, and the camera on. */
    private fun withWidgets(test: (List<Int>) -> Unit) {
        shell("appwidget grantbind --package ${context.packageName} --user 0")
        val manager = AppWidgetManager.getInstance(context)
        lateinit var host: AppWidgetHost
        main { host = AppWidgetHost(context, 77); host.deleteHost() }
        try {
            val kinds = listOf(DuckWidgetReceiver::class, FlockWidgetReceiver::class, PictureWidgetReceiver::class, PictureWidgetReceiver::class, AskWidgetReceiver::class, TalkWidgetReceiver::class)
            val ids = kinds.map { kind -> host.allocateAppWidgetId().also { assertTrue("Android takes the widget", manager.bindAppWidgetIdIfAllowed(it, ComponentName(context, kind.java))) } }
            for (id in ids) WidgetSettings.save(id, chosen)
            eventually("the camera is on") { Widgets.cameras(context) == listOf(AppModel.shared.flock!!.about[0].id) }
            assertTrue(ids.all { WidgetSettings.of(it) == chosen })
            test(ids)
        } finally { main { host.deleteHost() }; shell("appwidget revokebind --package ${context.packageName} --user 0") }
    }
    private val chosen get() = WidgetSettings(AppModel.shared.flock?.about?.first()?.id ?: "duck", first = "look:up", second = "look:down", camera = true)

    @Test fun forgettingResetsEveryWidget() {
        start()
        withWidgets { ids ->
            main { AppModel.shared.disconnect() }
            for (id in ids) assertEquals(WidgetSettings(), WidgetSettings.of(id))
            assertTrue(Widgets.cameras(context).isEmpty())
            // The next dashboard begins without them.
            start(robot)
            for (id in ids) assertEquals(WidgetSettings(), WidgetSettings.of(id))
            assertTrue("No camera is on for the next dashboard", Widgets.cameras(context).isEmpty())
        }
    }
    /** Another dashboard takes the place of the old one without "Forget" in between. */
    @Test fun anotherDashboardResetsEveryWidget() {
        start()
        withWidgets { ids ->
            open(robot, Screen.shortcuts)
            eventually("every choice is gone") { ids.all { WidgetSettings.of(it) == WidgetSettings() } }
            assertTrue(Widgets.cameras(context).isEmpty())
        }
    }
    /** A simulated duck pauses after Stop, which every test begins with. */
    private fun allowSim() {
        main { AppModel.shared.enable(AppModel.shared.flock!!.targets.map { it.id }) }
        // The app too has to know, or its next command still carries the old number of the controls.
        eventually("the controls are on") { sim.state().bool("control.armed") && AppModel.shared.flock!!.targets.all { it.ready } }
    }
}
