package technology.tiny.quack.camera

import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import technology.tiny.quack.R
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.settings.Kept

/**
 * The camera in Android's own small window, over other apps and the home screen, with Stop in it.
 * It starts by a button, or by itself when the person leaves the app if they chose so. Driving never goes on in it.
 */
object CameraFloat {
    /** The duck whose picture floats now. The whole app is this small window then. */
    var duck by mutableStateOf<String?>(null); private set
    /** The window opens when the app goes to the background while the camera is on the screen. */
    var automatic: Boolean
        get() = isAutomatic
        set(value) { isAutomatic = value; tell() }
    /** This phone has such a window, and a picture is there to put into it. */
    var possible by mutableStateOf(false); private set

    /** The camera on the screen, ready to float. */
    private class Stage(val view: Any, val duck: Duck, val feed: VideoFeed, val aspect: Double, val place: Rect)
    private var stage: Stage? = null
    private var activity: ComponentActivity? = null
    private var told: PictureInPictureParams? = null

    // The one window of the app

    /** Until the returned block runs, this activity can float. */
    fun attach(to: ComponentActivity): () -> Unit {
        activity = to; told = null
        val mode = androidx.core.util.Consumer<androidx.core.app.PictureInPictureModeChangedInfo> { if (it.isInPictureInPictureMode) began() else duck = null }
        // Before Android 12 nothing opens the window by itself.
        val leave = Runnable { if (automatic && stage != null && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) enter() }
        val stop = object : BroadcastReceiver() { override fun onReceive(context: Context, intent: Intent) = AppModel.shared.stopAll() }
        to.addOnPictureInPictureModeChangedListener(mode)
        to.addOnUserLeaveHintListener(leave)
        ContextCompat.registerReceiver(to, stop, IntentFilter(STOP), ContextCompat.RECEIVER_NOT_EXPORTED)
        tell()
        return {
            to.removeOnPictureInPictureModeChangedListener(mode)
            to.removeOnUserLeaveHintListener(leave)
            to.unregisterReceiver(stop)
            if (activity === to) { activity = null; duck = null }
        }
    }
    private fun began() {
        AppModel.shared.drive?.release()
        duck = stage?.duck?.id
    }

    // The view on the screen

    /** A camera view came up, moved, or shows another duck. Two tabs can have a camera, but the window belongs to the last one. */
    fun appear(view: Any, duck: Duck, feed: VideoFeed, aspect: Double, place: Rect) {
        // In the small window the app's own screens are out of sight.
        if (this.duck != null) return
        val now = stage
        if (now != null && now.view === view && now.duck.id == duck.id && now.aspect == aspect && now.place == place) return
        stage = Stage(view, duck, feed, aspect, place)
        tell()
    }
    fun disappear(view: Any) { if (stage?.view === view) { stage = null; tell() } }

    // Start

    fun start() {
        AppModel.shared.drive?.release()
        if (!enter()) AppModel.shared.say("The camera could not float now.", bad = true)
    }
    private fun enter(): Boolean = try { params()?.let { activity?.enterPictureInPictureMode(it) } ?: false } catch (_: IllegalStateException) { false }

    fun isSupported(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    private fun tell() {
        val activity = activity ?: return
        possible = stage != null && isSupported(activity)
        if (!isSupported(activity)) return
        val new = params() ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PictureInPictureParams.Builder().setAutoEnterEnabled(false).build() else return
        if (new == told) return
        told = new
        activity.setPictureInPictureParams(new)
    }
    private fun params(): PictureInPictureParams? {
        val stage = stage ?: return null
        val activity = activity ?: return null
        val stop = PendingIntent.getBroadcast(activity, 0, Intent(STOP).setPackage(activity.packageName), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return PictureInPictureParams.Builder()
            // Android refuses anything longer or taller.
            .setAspectRatio(Rational((stage.aspect.coerceIn(0.42, 2.38) * 1000).toInt(), 1000))
            .setActions(listOf(RemoteAction(Icon.createWithResource(activity, R.drawable.stop), "Stop", "Stop all ducks", stop)))
            .setSourceRectHint(stage.place)
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setAutoEnterEnabled(automatic).setSeamlessResizeEnabled(false) }
            .build()
    }
    private const val STOP = "technology.tiny.quack.STOP"
}
private var isAutomatic by Kept("cameraFloats", false, { it == "true" }, Boolean::toString)
