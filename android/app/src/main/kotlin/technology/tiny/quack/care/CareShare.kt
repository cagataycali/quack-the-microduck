package technology.tiny.quack.care

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import technology.tiny.quack.kit.QuackError
import technology.tiny.quack.talk.start

// Handing what the robot gave to another app or to the phone's gallery.

/** Opens a page in the browser. */
internal fun Context.browse(address: String) = start(Intent(Intent.ACTION_VIEW, address.toUri()))

/** Other apps may read this one file, and only while they show it. The one shared before is gone then. */
internal suspend fun Context.shareFile(data: ByteArray, name: String, type: String) {
    val written = withContext(Dispatchers.IO) { File(cacheDir, "shared/$name").also { it.parentFile?.run { deleteRecursively(); mkdirs() }; it.writeBytes(data) } }
    val address = FileProvider.getUriForFile(this, "$packageName.files", written)
    val file = Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, address).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(name, address) }
    start(Intent.createChooser(file, null))
}

/** Before Android 10 a copy in the gallery would need a permission for all files. There, sharing does it. */
internal val canSave: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
internal suspend fun Context.savePicture(jpeg: ByteArray, name: String) = withContext(Dispatchers.IO) { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) insert(jpeg, name) }
@RequiresApi(Build.VERSION_CODES.Q)
private fun Context.insert(jpeg: ByteArray, name: String) {
    val refusal = QuackError.Refused("This phone did not let Quack save a picture.")
    val facts = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, name); put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Quack"); put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val place = contentResolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), facts) ?: throw refusal
    try {
        (contentResolver.openOutputStream(place) ?: throw refusal).use { it.write(jpeg) }
        contentResolver.update(place, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
    } catch (e: Exception) { contentResolver.delete(place, null, null); throw if (e is QuackError) e else refusal }
}
/** A name from the robot, safe as the name of a file. */
internal fun fileName(name: String, ending: String): String = name.removeSuffix(ending).map { if (it.isLetterOrDigit() || it in "-_ ") it else '-' }.joinToString("").trim('-', ' ').ifEmpty { "Quack" } + ending
