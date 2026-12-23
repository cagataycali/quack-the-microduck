package technology.tiny.quack.twin

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import technology.tiny.quack.kit.DuckMesh
import technology.tiny.quack.kit.DuckModel

/** The duck's model, read once and shared by every view that shows a duck. */
internal object DuckMeshes {
    private const val FILE = "duck.bin"
    private val reading = Mutex()
    @Volatile private var bones: DuckModel? = null
    /** The skin waits here for the graphics chip. After that only the chip has it. */
    private var skin: DuckMesh? = null

    /** The duck without its skin. Null only when the app was built without its model. */
    suspend fun load(context: Context): DuckModel? = bones ?: withContext(Dispatchers.Default) {
        reading.withLock {
            bones ?: runCatching { read(context) }.onFailure { Log.w("Quack", "No model: $it") }.getOrNull()?.also { synchronized(this@DuckMeshes) { skin = DuckMesh(it) } }?.bare?.also { bones = it }
        }
    }
    /** For the drawing thread. It is read again when Android had taken the graphics memory away. */
    fun take(context: Context): DuckMesh = synchronized(this) { skin.also { skin = null } } ?: DuckMesh(read(context))
    private fun read(context: Context) = DuckModel(context.assets.open(FILE).use { it.readBytes() })
}
