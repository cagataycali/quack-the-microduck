package technology.tiny.quack.agents

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/** A code to scan, always dark on white: many scanners cannot read it the other way round. */
@Composable
internal fun Code(text: String, says: String, modifier: Modifier = Modifier) {
    val dots = remember(text) { QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M, EncodeHintType.MARGIN to 0)) }
    Canvas(modifier.background(Color.White, RoundedCornerShape(24.dp)).semantics { contentDescription = says; role = Role.Image }.padding(20.dp)) {
        val step = size.minDimension / dots.width
        // A little more than one step, so no light shows between two dots.
        for (y in 0 until dots.height) for (x in 0 until dots.width) if (dots.get(x, y)) drawRect(Color.Black, Offset(x * step, y * step), Size(step + 0.6f, step + 0.6f))
    }
}
