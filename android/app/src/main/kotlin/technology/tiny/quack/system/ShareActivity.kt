package technology.tiny.quack.system

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.ScannedCode

/**
 * What another app shares with Quack. Text becomes the draft of a message to the duck, which the person still sends. A
 * picture is only searched for a pairing code: the dashboard takes no pictures from a phone.
 */
class ShareActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val model = AppModel.shared
        val text = (intent.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: intent.getCharSequenceExtra(Intent.EXTRA_SUBJECT))?.toString()?.trim().orEmpty()
        @Suppress("DEPRECATION")
        val picture = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java) else intent.getParcelableExtra(Intent.EXTRA_STREAM)
        when {
            picture != null -> model.scope.launch {
                val found = withContext(Dispatchers.Default) { read(picture) }
                val code = found?.let { ScannedCode(it) }
                when {
                    code is ScannedCode.Link -> model.pairing = code.link
                    code != null -> model.say(code.advice ?: "This is no pairing code.", bad = true)
                    else -> model.say("There is no pairing code in this picture. Your duck only sees through its own camera.", bad = true)
                }
            }
            text.isEmpty() -> model.say("Nothing to share was found.", bad = true)
            // The code from the dashboard, sent to oneself from another device.
            ScannedCode(text) is ScannedCode.Link -> model.pairing = (ScannedCode(text) as ScannedCode.Link).link
            model.flock == null -> model.say("Pair Quack with your dashboard first.", bad = true)
            else -> { model.chat.draft = listOf(model.chat.draft.trim(), text).filter { it.isNotEmpty() }.joinToString("\n"); model.go(Screen.talk) }
        }
        Door.show(this)
        finish()
    }
    private fun read(address: Uri): String? = try {
        val picture = decode(address)
        val pixels = IntArray(picture.width * picture.height).also { picture.getPixels(it, 0, picture.width, 0, 0, picture.width, picture.height) }
        MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(picture.width, picture.height, pixels))), mapOf(DecodeHintType.TRY_HARDER to true)).text
    } catch (_: ReaderException) { null } catch (_: java.io.IOException) { null } catch (_: SecurityException) { null }

    /** Small enough for the memory, large enough for a code in a photo of a screen. */
    private fun decode(address: Uri): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, address)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = minOf(1.0, 1600.0 / maxOf(info.size.width, info.size.height))
        decoder.setTargetSize((info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1))
    }
}
