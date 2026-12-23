package technology.tiny.quack

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.test.uiautomator.By
import org.junit.Test
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.Flock

/** One window takes the place of another. */
class WindowTests : AppCase() {
    /** A shortcut on the icon does this while the app is open. The old window stops only after the new one has started. */
    @Test fun aNewWindowKeepsTheLink() {
        open(screen = Screen.flock)
        val app = context.applicationContext as Application
        var gone = false
        val watcher = object : Application.ActivityLifecycleCallbacks {
            override fun onActivityDestroyed(activity: Activity) { if (activity is MainActivity) gone = true }
            override fun onActivityCreated(activity: Activity, state: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) {}
        }
        app.registerActivityLifecycleCallbacks(watcher)
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("quack://open/map"), context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            eventually("the old window is gone") { gone }
            eventually("the new window shows the map") { AppModel.shared.tab == Screen.map }
            eventually("the app is still connected") { AppModel.shared.visible && AppModel.shared.flock?.connection == Flock.Connection.open }
            eventually("the duck stands on the map") { has(By.descContains(" metres")) }
        } finally { app.unregisterActivityLifecycleCallbacks(watcher) }
    }
}
