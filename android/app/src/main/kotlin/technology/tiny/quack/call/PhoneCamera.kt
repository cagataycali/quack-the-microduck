package technology.tiny.quack.call

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Size
import android.view.OrientationEventListener
import android.view.Surface
import androidx.camera.compose.CameraXViewfinder
import androidx.camera.core.AspectRatio
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.camera.viewfinder.core.ImplementationMode
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The phone's camera for a live session: a preview on the screen, and the newest picture as a small JPEG.
 * A simulated duck has no eyes of its own and sees through it. Use it on the main thread, except for [jpeg].
 */
internal class PhoneCamera(private val context: Context, private val scope: CoroutineScope) {
    /** @param denied only the phone's Settings help */
    class Trouble(text: String, val denied: Boolean = false) : Exception(text) {
        companion object {
            val denied get() = Trouble("Quack may not use the camera. Allow it in the phone's Settings.", denied = true)
            val closed get() = Trouble("The camera could not be opened. Close other apps that use it and try again.")
        }
    }

    /** Another app took the camera, or it failed. */
    var onLost: ((String) -> Unit)? = null
    /** Where the preview wants to be drawn. Another one for each camera. */
    var preview by mutableStateOf<SurfaceRequest?>(null); private set

    /** The camera lives as long as the session, not as long as a screen. */
    private val life = object : LifecycleOwner {
        val state = LifecycleRegistry(this)
        override val lifecycle: Lifecycle get() = state
    }
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "Quack camera") }
    private var provider: ProcessCameraProvider? = null
    private var level: OrientationEventListener? = null
    private var over = false

    // On and off

    /** Returns once there is a picture: a camera that opens but shows nothing is of no use to the duck. */
    suspend fun start(front: Boolean) {
        life.state.currentState = Lifecycle.State.RESUMED
        try { provider = ProcessCameraProvider.awaitInstance(context) } catch (e: CancellationException) { throw e } catch (_: Exception) { throw Trouble("This device has no camera.") }
        if (over) return
        open(front)
        repeat(80) { if (isFresh) return; delay(100) }
        if (!isFresh) throw Trouble("No picture arrives from the camera. Close other apps that use it and try again.")
    }
    fun turn(front: Boolean) {
        if (provider == null || over) return
        scope.launch { try { open(front) } catch (e: Trouble) { onLost?.invoke(e.message.orEmpty()) } }
    }
    fun stop() {
        over = true; onLost = null
        level?.disable(); level = null
        provider?.unbindAll(); provider = null
        life.state.currentState = Lifecycle.State.DESTROYED
        preview = null
        worker.execute { synchronized(lock) { newest = null; at = 0 } }
        worker.shutdown()
    }

    private fun open(front: Boolean) {
        val provider = provider ?: throw Trouble.closed
        val sides = listOf(CameraSelector.DEFAULT_FRONT_CAMERA, CameraSelector.DEFAULT_BACK_CAMERA)
        val wanted = if (front) sides else sides.reversed()
        val side = wanted.firstOrNull { try { provider.hasCamera(it) } catch (_: Exception) { false } } ?: throw Trouble("This device has no camera.")
        val small = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy(AspectRatio.RATIO_4_3, AspectRatioStrategy.FALLBACK_RULE_AUTO))
            .setResolutionStrategy(ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
        val shown = Preview.Builder().build().apply { setSurfaceProvider { preview = it } }
        val seen = ImageAnalysis.Builder().setResolutionSelector(small).setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setOutputImageRotationEnabled(true).setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
        seen.setAnalyzer(worker, ::take)
        isUsed = false
        val camera = try { provider.unbindAll(); provider.bindToLifecycle(life, side, shown, seen) } catch (_: Exception) { throw Trouble.closed }
        follow(seen)
        camera.cameraInfo.cameraState.observe(life) { now ->
            // Android gives the camera to whoever asked last. This one would come back some day, but nobody waits for it here.
            val lost = now.error?.type == CameraState.ErrorType.CRITICAL || now.error != null && now.type == CameraState.Type.PENDING_OPEN
            if (lost && isUsed) onLost?.invoke("The camera stopped. Another app may be using it.")
        }
    }
    /** Keeps the horizon level however the phone is held, also when the screen does not turn with it. */
    private fun follow(seen: ImageAnalysis) {
        level?.disable()
        level = object : OrientationEventListener(context) {
            override fun onOrientationChanged(angle: Int) {
                if (angle == ORIENTATION_UNKNOWN) return
                val turn = when (angle) { in 45..134 -> Surface.ROTATION_270; in 135..224 -> Surface.ROTATION_180; in 225..314 -> Surface.ROTATION_90; else -> Surface.ROTATION_0 }
                if (seen.targetRotation != turn) seen.targetRotation = turn
            }
        }.also(OrientationEventListener::enable)
    }

    // Pictures

    private val lock = Any()
    /** Always the same memory: a new picture thirty times a second would make the sound wait for the memory to be cleared. */
    private var newest: Bitmap? = null
    /** When it was taken, in milliseconds. */
    @Volatile private var at = 0L
    /** The camera that is open now has shown something. */
    @Volatile private var isUsed = false

    private fun take(frame: ImageProxy) {
        frame.use {
            val now = SystemClock.elapsedRealtime()
            // The duck gets a few a second at most.
            if (now - at >= 60) synchronized(lock) { try { keep(frame, now) } catch (_: RuntimeException) { /* The next one comes at once. */ } }
        }
    }
    private fun keep(frame: ImageProxy, now: Long) {
        val plane = frame.planes[0]
        // A row can be longer than the picture. What is too much is cut off when it is made smaller.
        val wide = plane.rowStride / plane.pixelStride
        val picture = newest?.takeIf { it.width == wide && it.height == frame.height } ?: Bitmap.createBitmap(wide, frame.height, Bitmap.Config.ARGB_8888).also { newest = it }
        plane.buffer.rewind()
        picture.copyPixelsFromBuffer(plane.buffer)
        width = frame.width
        at = now; isUsed = true
    }
    private var width = 0
    /** Nothing older than a second: a frozen picture would make the duck answer to the past. */
    private val isFresh: Boolean get() = synchronized(lock) { newest != null && SystemClock.elapsedRealtime() - at < 1000 }

    /** The newest picture, at most 640 points wide or high, in as few bytes as asked. From any thread. */
    fun jpeg(limit: Int): ByteArray? {
        val small = synchronized(lock) {
            val picture = newest?.takeIf { isFresh } ?: return null
            val scale = minOf(1f, 640f / maxOf(width, picture.height))
            val cut = if (width == picture.width) picture else Bitmap.createBitmap(picture, 0, 0, width, picture.height)
            // Always a copy, because the next picture is written into the same memory.
            if (scale < 1) Bitmap.createScaledBitmap(cut, (width * scale).toInt(), (picture.height * scale).toInt(), true) else if (cut === picture) picture.copy(Bitmap.Config.ARGB_8888, false) else cut
        }
        val bytes = ByteArrayOutputStream(limit)
        try {
            for (quality in listOf(80, 60, 40, 25)) {
                bytes.reset()
                if (small.compress(Bitmap.CompressFormat.JPEG, quality, bytes) && bytes.size() <= limit) return bytes.toByteArray()
            }
        } finally { small.recycle() }
        return null
    }

    companion object {
        @SuppressLint("UnsupportedChromeOsCameraSystemFeature")
        fun exists(context: Context): Boolean = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }
}

/** What the phone's camera sees. The front camera is mirrored, as people expect; the duck gets it the right way round. */
@Composable
internal fun PhoneCameraView(camera: PhoneCamera, modifier: Modifier = Modifier) {
    Box(modifier.background(Color.Black)) {
        // Embedded, because it has round corners and lies under other things.
        camera.preview?.let { CameraXViewfinder(it, Modifier.fillMaxSize(), implementationMode = ImplementationMode.EMBEDDED) }
    }
}
