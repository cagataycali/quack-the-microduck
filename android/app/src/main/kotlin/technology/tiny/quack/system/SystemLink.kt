package technology.tiny.quack.system

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.MainActivity
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Permit
import technology.tiny.quack.app.Screen
import technology.tiny.quack.home.GlanceKeeper
import technology.tiny.quack.kit.ActionEntity
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.Dashboard
import technology.tiny.quack.kit.DrivePin
import technology.tiny.quack.kit.DuckActivity
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.Happening
import technology.tiny.quack.kit.LiveKeeper
import technology.tiny.quack.kit.Outside
import technology.tiny.quack.kit.Place
import technology.tiny.quack.kit.Sense
import technology.tiny.quack.kit.Still
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.system.widget.Widgets

/**
 * Keeps everything outside the window in step with the app: the names that widgets and shortcuts may use, and the
 * notification while a duck plays or is driven. It looks every two seconds instead of watching `Flock`, which changes 15
 * times a second, and it sleeps as soon as nothing keeps the app awake.
 */
object SystemLink {
    private const val GAME = "game"
    private const val HOME = "home of the names"
    private const val MISSED = "missed a notification"
    private const val ASKED = "asked POST_NOTIFICATIONS"
    private val playing = LiveKeeper()
    private var card: DuckActivity? = null
    private var known: Catalog? = null
    private var places = mapOf<String, List<Place>>()
    private var asked = setOf<String>()
    private var job: Job? = null

    /** From the first time the window is shown. Nothing happens for a widget or a tile alone. */
    fun start(app: Application) = app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) { if (activity is MainActivity) run(app) }
        override fun onActivityCreated(activity: Activity, state: Bundle?) {}
        override fun onActivityResumed(activity: Activity) {}
        override fun onActivityPaused(activity: Activity) {}
        override fun onActivityStopped(activity: Activity) {}
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
        override fun onActivityDestroyed(activity: Activity) {}
    })

    private fun run(context: Context) {
        val model = AppModel.shared
        GlanceKeeper.shared.start(context)
        if (job?.isActive == true) return
        job = model.scope.launch {
            if (known == null) known = Catalog.saved().also { old -> places = old.ducks.associate { it.id to it.places } }
            var turn = 0
            do {
                // The window calls the model right after this began.
                delay(if (turn == 0) 300 else 2_000)
                learn(context, model)
                play(context, model)
                ask(context, model)
                if (turn % 5 == 0) warn(context, model)
                if (turn == 4) launch { Widgets.previews(context) }
                turn += 1
            } while (model.visible || model.keepsAwake)
            // What widgets and warnings need while Quack is closed.
            NewsWork.plan(context)
        }
    }

    // Names

    /** What is kept outside the window came from this dashboard, and not from one before it. */
    fun knows(dashboard: Dashboard?): Boolean = dashboard != null && Vault.defaults[HOME] == dashboard.url.toString()

    private fun learn(context: Context, model: AppModel) {
        val flock = model.flock ?: return forget(context)
        if (flock.connection != Flock.Connection.open || flock.about.isEmpty()) return
        val url = flock.api.dashboard.url.toString()
        // Two dashboards may both have a duck called "duck".
        if (Vault.defaults[HOME] != url) {
            if (Vault.defaults[HOME] != null) {
                wipe(context)
                // The keeper of the news may have written the new ducks already, and does so again only after a change.
                Glance(flock.api.dashboard.dashboard, birds = flock.ducks.map { Glance.Bird(it) }).save()
            }
            Vault.defaults[HOME] = url
        }
        learnPlaces(flock, model)
        val old = known ?: Catalog()
        val entries = flock.ducks.map { duck ->
            val entry = Catalog.Entry(duck, places[duck.id].orEmpty())
            // Whether it can sit is only known while the duck is online.
            if (duck.live.online) entry else entry.copy(canSit = old.ducks.firstOrNull { it.id == duck.id }?.canSit ?: entry.canSit)
        }
        val settings = model.settings
        val new = Catalog(
            entries, settings?.sounds ?: old.sounds, settings?.lights ?: old.lights, settings?.withPosture ?: old.withPosture, settings?.reach?.speed ?: old.speed,
            model.shelf.pins.orEmpty().mapNotNull { pin ->
                when (pin.kind) {
                    DrivePin.Kind.face -> ActionEntity(ActionEntity.Kind.express, pin.name)
                    DrivePin.Kind.move -> ActionEntity(ActionEntity.Kind.move, pin.name)
                    DrivePin.Kind.sound -> ActionEntity(ActionEntity.Kind.sound, pin.name)
                    DrivePin.Kind.combo -> null
                }?.id
            },
        )
        if (new == old) return
        new.save(); known = new
        shown(context)
    }
    /** The dashboard sends a duck's places only with its map, and the map only to who asks. So ask once for each duck. */
    private fun learnPlaces(flock: Flock, model: AppModel) {
        for (duck in flock.ducks) duck.live.map?.let { places = places + (duck.id to it.places) }
        val duck = flock.focus?.takeIf { it.live.online && it.live.map == null && it.id !in asked } ?: return
        asked = asked + duck.id
        model.scope.launch {
            flock.watch("system", Sense.map)
            try { delay(6_000) } finally { flock.watch("system", null) }
        }
    }
    /** Unpaired without [wipe], for example by an older version of the app. */
    private fun forget(context: Context) { if (known != Catalog() && Vault.load() == null) wipe(context) }
    /**
     * Another dashboard, or none: nothing of the old one may stay behind, no name, no picture and no permission for other
     * apps. The privacy policy promises it, so `AppModel.disconnect` calls this itself and waits for nothing.
     */
    fun wipe(context: Context) {
        known = Catalog(); places = emptyMap(); asked = emptySet(); Vault.defaults[HOME] = null
        Catalog.clear(); Glance.clear(); Album.clear(); Still.forget(); Happening.Told.clear(); Outside.clear(); Outcomes.clear(); TileSettings.clear(); Widgets.forget(context)
        NotificationManagerCompat.from(context).cancelAll()
        shown(context); NewsWork.plan(context)
    }
    private fun shown(context: Context) { Board.changed(context); LauncherShortcuts.update(context) }

    // The notification

    private fun play(context: Context, model: AppModel) {
        val flock = model.flock?.takeIf { it.connection == Flock.Connection.open }
        val other = Ongoing.cards[DuckActivity.Kind.errand]?.activity?.let { it.started != card?.started } == true
        val verdict = playing.keep(flock != null, flock?.targets.orEmpty(), model.drive?.active == true, model.visible, busy = (model.awake - GAME).isNotEmpty(), told = other)
        val old = card
        val new = verdict.card
        card = new
        if (new != null) Ongoing.show(context, new)
        // The new one first: without any card the service would go.
        if (old != null && (new == null || new.kind != old.kind)) {
            Ongoing.end(old, verdict.last)
            // A person who waits for the end of a trip has gone somewhere else meanwhile.
            if (old.kind == DuckActivity.Kind.errand && flock != null && !model.visible) Doing.over(context, old)
        }
        // Written only when it changes, and last: without a reason to stay awake the link closes.
        if (verdict.holds != GAME in model.awake) model.awake = if (verdict.holds) model.awake + GAME else model.awake - GAME
    }
    /**
     * Asks for notifications when the person comes back from another app and could not see there what the duck did: then
     * they know what it is for. Once, and never while anything moves, because Android's question covers Stop.
     */
    private fun ask(context: Context, model: AppModel) {
        // The first call asks for the same. Whoever comes first is the only one.
        if (Build.VERSION.SDK_INT < 33 || Vault.defaults[ASKED] != null) return
        if (Permit.has(context, Manifest.permission.POST_NOTIFICATIONS)) return
        if (!model.visible) { if (Ongoing.cards.isNotEmpty() && Vault.defaults[MISSED] == null) Vault.defaults[MISSED] = "yes"; return }
        if (Vault.defaults[MISSED] == null || Ongoing.cards.isNotEmpty() || model.tab == Screen.drive) return
        Vault.defaults[ASKED] = "asked"
        model.say("With notifications you see your duck and Stop outside Quack too")
        model.scope.launch { if (Permit.ask(Manifest.permission.POST_NOTIFICATIONS)) NewsWork.plan(context) }
    }
    private fun warn(context: Context, model: AppModel) {
        val flock = model.flock?.takeIf { it.connection == Flock.Connection.open && it.about.isNotEmpty() && !it.api.dashboard.isDemo } ?: return
        Alerts.look(context, flock.ducks.map { Glance.Bird(it, thinker = false, call = false) })
    }
}
