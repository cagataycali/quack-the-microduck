package technology.tiny.quack.kit

import java.io.File

/**
 * A picture of a duck that the app drew and left in its own folder, for widgets, which cannot draw 3D themselves.
 *
 *     Still.saved(duck.id)?.let { BitmapFactory.decodeFile(it.path) }
 */
data class Still(val duck: String, val color: Shell, val away: Boolean) {
    /** The name tells the look, so a duck that got another colour gets another picture. */
    val file: File? get() = folder?.resolve(name)
    internal val name: String get() = safe(duck) + "." + color.name + (if (away) ".away" else "") + ".png"

    companion object {
        /** The app names it when it starts. */
        @Volatile var folder: File? = null

        /** An id comes from the dashboard; only plain characters may end up in a path. */
        internal fun safe(id: String): String = id.map { if (it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-') it else '_' }.joinToString("")

        /** The newest picture of a duck, or null when the app has not drawn one yet. */
        fun saved(duck: String): File? = folder?.let { files(duck, it).lastOrNull() }
        fun forget(duck: String? = null) {
            val folder = folder ?: return
            if (duck != null) files(duck, folder).forEach { it.delete() } else folder.deleteRecursively()
        }
        internal fun files(duck: String, folder: File): List<File> =
            folder.listFiles().orEmpty().filter { it.name.startsWith(safe(duck) + ".") && it.name.endsWith(".png") }.sortedBy { it.name }
    }
}
