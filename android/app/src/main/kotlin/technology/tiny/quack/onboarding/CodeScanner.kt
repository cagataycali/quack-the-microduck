package technology.tiny.quack.onboarding

import android.Manifest.permission.CAMERA
import android.content.Context
import android.content.pm.PackageManager
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.SurfaceRequest
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.lifecycle.awaitInstance
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.LifecycleOwner
import java.util.concurrent.Executors
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import technology.tiny.quack.app.Permit
import technology.tiny.quack.kit.Clock

/** The back camera, looking for QR codes. */
class CodeScanner(private val context: Context) {
    /** `asking`: Android has not asked the person yet. `denied`: it may ask once more. `blocked`: only its settings can change that. */
    enum class Access { asking, ready, denied, blocked, missing }
    var access by mutableStateOf(now(Access.asking)); private set
    var hasTorch by mutableStateOf(false); private set
    var torch by mutableStateOf(false)
    /** What the viewfinder draws, once the camera runs. */
    var picture by mutableStateOf<SurfaceRequest?>(null); private set

    private fun now(otherwise: Access): Access = when {
        !context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) -> Access.missing
        Permit.has(context, CAMERA) -> Access.ready
        Permit.isFinal(CAMERA) -> Access.blocked
        else -> otherwise
    }
    suspend fun ask() { Permit.ask(CAMERA); access = now(Access.denied) }
    /** Coming back from Settings may have changed the permission. */
    fun look() { access = now(if (access == Access.denied) Access.denied else Access.asking) }

    /** Looks for codes until it is cancelled. The camera rests while `owner` is in the background. */
    suspend fun run(owner: LifecycleOwner, found: (String) -> Unit) {
        val provider = try { ProcessCameraProvider.awaitInstance(context) } catch (_: Exception) { access = Access.missing; return }
        val side = listOf(CameraSelector.DEFAULT_BACK_CAMERA, CameraSelector.DEFAULT_FRONT_CAMERA)
            .firstOrNull { side -> runCatching { provider.hasCamera(side) }.getOrDefault(false) } ?: run { access = Access.missing; return }
        val preview = Preview.Builder().build().apply { setSurfaceProvider { picture = it } }
        val codes = Channel<String>(Channel.CONFLATED)
        val thread = Executors.newSingleThreadExecutor()
        // Enough points for a small code on a screen across the table, and few enough to look at each picture.
        val size = ResolutionSelector.Builder().setResolutionStrategy(ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)).build()
        val eye = ImageAnalysis.Builder().setResolutionSelector(size).build().apply { setAnalyzer(thread, Look { codes.trySend(it) }) }
        try {
            val camera = try { provider.bindToLifecycle(owner, side, preview, eye) } catch (_: Exception) { access = Access.missing; return }
            hasTorch = camera.cameraInfo.hasFlashUnit()
            // A little closer than usual, so nobody has to hold the phone against the screen, where it is not sharp.
            camera.cameraInfo.zoomState.value?.let { camera.cameraControl.setZoomRatio(1.2f.coerceIn(it.minZoomRatio, it.maxZoomRatio)) }
            coroutineScope {
                launch { snapshotFlow { torch }.collect { if (hasTorch) camera.cameraControl.enableTorch(it) } }
                var last = ""
                var at = -10.0
                for (text in codes) {
                    // The camera sees the same code many times a second.
                    if (text == last && Clock.now() - at < 3) continue
                    last = text; at = Clock.now()
                    found(text)
                }
            }
        } finally {
            torch = false; picture = null
            provider.unbind(preview, eye); thread.shutdown()
        }
    }

    /** Reads each picture on a thread of its own; a new one waits until the last is done. */
    private class Look(val found: (String) -> Unit) : ImageAnalysis.Analyzer {
        private var light = ByteArray(0)
        private var turn = 0
        override fun analyze(image: ImageProxy) = image.use {
            val plane = it.planes[0]
            val bytes = plane.buffer
            if (light.size != bytes.remaining()) light = ByteArray(bytes.remaining())
            bytes.get(light)
            turn = (turn + 1) % 3
            CodeReader.read(light, plane.rowStride, it.width, it.height, turn)?.let(found)
            Unit
        }
    }
}
