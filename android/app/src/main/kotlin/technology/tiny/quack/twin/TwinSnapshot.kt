package technology.tiny.quack.twin

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.DuckCamera
import technology.tiny.quack.kit.DuckPose
import technology.tiny.quack.kit.DuckView
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.Still
import technology.tiny.quack.kit.stand

/** A still picture of a duck with a clear background, for widgets, notifications and the watch, which cannot draw it live. */
object TwinSnapshot {
    /** `width` and `height` are pixels. Without a pose the duck simply stands. Null when the model or the graphics chip is missing. */
    suspend fun image(
        context: Context, color: Shell, width: Int, height: Int, pose: DuckPose? = null, away: Boolean = false, dark: Boolean = false, view: DuckView = DuckView.front,
    ): Bitmap? {
        val model = DuckMeshes.load(context) ?: return null
        val stands = pose ?: DuckPose(model.rest)
        // The duck fills the picture: a widget has no room to waste.
        val camera = DuckCamera.see(view.copy(azimuth = view.azimuth + stands.heading, zoom = view.zoom * 1.04f), width.toFloat() / height)
        val figure = TwinFrame.Figure(model.stand(stands), color, away, simple = width < 300)
        return TwinEngine.of(context).picture(TwinFrame(camera, listOf(figure), dark, bare = true, contact = TwinFrame.contact(dark, null)), width, height)
    }

    /** Where the pictures for widgets lie. The app says it to [Still] when it starts, before a widget asks. */
    fun folder(context: Context): File = context.filesDir.resolve("stills")

    /** Draws each duck once per look and leaves it where widgets find it (`Still.saved`). True when there is a new picture. */
    suspend fun keep(context: Context, ducks: List<Duck>): Boolean {
        if (Still.folder == null) Still.folder = folder(context)
        var new = false
        for (duck in ducks) {
            val still = Still(duck.id, duck.about.color, !duck.live.online)
            val file = still.file ?: continue
            if (withContext(Dispatchers.IO) { file.exists() }) continue
            val picture = image(context, still.color, 450, 510, away = still.away) ?: continue
            withContext(Dispatchers.IO) {
                runCatching {
                    // Written beside it first, so that a widget never reads half a picture.
                    val half = file.resolveSibling(file.name + ".new")
                    half.parentFile?.mkdirs()
                    half.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    Still.forget(duck.id)
                    new = half.renameTo(file) || new
                }
            }
            picture.recycle()
        }
        return new
    }
}
