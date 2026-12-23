package technology.tiny.quack.wear.face

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Icon
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.wear.watchface.complications.data.ColorRamp
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.MonochromaticImageComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.SmallImage
import androidx.wear.watchface.complications.data.SmallImageComplicationData
import androidx.wear.watchface.complications.data.SmallImageType
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.WristFace
import technology.tiny.quack.look.DuckPixels
import technology.tiny.quack.look.QuackColors
import technology.tiny.quack.wear.MainActivity
import technology.tiny.quack.wear.R
import technology.tiny.quack.wear.StopActivity

/** One duck on the watch face. The system asks every twenty minutes, and the app says when something changed. */
abstract class DuckFace : SuspendingComplicationDataSourceService() {
    abstract fun show(face: WristFace, type: ComplicationType): ComplicationData?

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        // An always-on face may want its answer at once. Then what is known has to do.
        val glance = if (request.immediateResponseRequired) Glance.saved() else WristFace.news()
        return show(WristFace.of(glance, FaceChoices(this)[request.complicationInstanceId]), request.complicationType)
    }
    override fun getPreviewData(type: ComplicationType): ComplicationData? = show(WristFace.sample, type)
    override fun onComplicationDeactivated(complicationInstanceId: Int) { FaceChoices(this)[complicationInstanceId] = null }

    protected val tap: PendingIntent get() = open(MainActivity::class.java)
    protected fun duck(face: WristFace): SmallImage = SmallImage.Builder(Icon.createWithBitmap(square(DuckPixels.head.bitmap(4, face.bird?.color ?: Shell.cream), if (face.dim) 115 else 255)), SmallImageType.ICON)
        .setAmbientImage(Icon.createWithBitmap(square(DuckPixels.head.bitmap(4, flat = Color.White)))).build()
    /** Painted by the watch face in its own colour. */
    protected fun outline(): MonochromaticImage = MonochromaticImage.Builder(Icon.createWithBitmap(square(DuckPixels.head.bitmap(4, flat = Color.White)))).build()
}

/** The battery as a ring, with the duck in it. */
class BatteryFace : DuckFace() {
    override fun show(face: WristFace, type: ComplicationType): ComplicationData? {
        val level = face.battery
        val number = if (level == null) "–" else "$level%"
        return when (type) {
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder((level ?: 0).toFloat(), 0f, 100f, words(face.spoken)).setText(words(number)).setMonochromaticImage(outline()).setSmallImage(duck(face))
                .setColorRamp(color(level).let { ColorRamp(intArrayOf(it, it), interpolated = false) }).setTapAction(tap).build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(words(number), words(face.spoken)).setMonochromaticImage(outline()).setSmallImage(duck(face)).setTapAction(tap).build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(words(face.short), words(face.spoken)).setMonochromaticImage(outline()).setSmallImage(duck(face)).setTapAction(tap).build()
            else -> null
        }
    }
    private fun color(level: Int?): Int = QuackColors.dark.let { if (level == null) it.sub else if (level < 15) it.stop else if (level < 30) it.amber else it.green }.toArgb()
}

/** What it does, else how it is. */
class MoodFace : DuckFace() {
    override fun show(face: WristFace, type: ComplicationType): ComplicationData? {
        val bird = face.bird
        // Seven letters is what every watch face has room for. The rest gets cut, so the short form says less.
        val mood = if (bird == null) "–" else if (face.stale) "?" else if (!bird.online) "Offline" else if (face.needsHelp) "Help" else face.mood
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(words(mood), words(face.spoken)).setMonochromaticImage(outline()).setSmallImage(duck(face)).setTapAction(tap).build()
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(words(if (bird == null) face.short else face.mood), words(face.spoken)).apply { if (bird != null) setTitle(words(bird.name)) }
                .setMonochromaticImage(outline()).setSmallImage(duck(face)).setTapAction(tap).build()
            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(duck(face), words(face.spoken)).setTapAction(tap).build()
            else -> null
        }
    }
}

/** Stop on the watch face. It never changes, so nothing has to be asked. */
class StopFace : SuspendingComplicationDataSourceService() {
    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? = getPreviewData(request.complicationType)
    override fun getPreviewData(type: ComplicationType): ComplicationData? {
        val tap = open(StopActivity::class.java)
        val square = MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_stop_mark)).build()
        return when (type) {
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(words("STOP"), words("Stop all ducks")).setMonochromaticImage(square).setTapAction(tap).build()
            ComplicationType.MONOCHROMATIC_IMAGE -> MonochromaticImageComplicationData.Builder(square, words("Stop all ducks")).setTapAction(tap).build()
            ComplicationType.SMALL_IMAGE -> SmallImageComplicationData.Builder(
                SmallImage.Builder(Icon.createWithResource(this, R.drawable.ic_stop_app), SmallImageType.ICON).setAmbientImage(Icon.createWithResource(this, R.drawable.ic_stop_mark)).build(), words("Stop all ducks"),
            ).setTapAction(tap).build()
            else -> null
        }
    }
}

private fun words(text: String): ComplicationText = PlainComplicationText.Builder(text).build()
private fun Context.open(screen: Class<*>): PendingIntent =
    PendingIntent.getActivity(this, 0, Intent(this, screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
/** Watch faces draw icons as a square, and stretch those that are none. */
private fun square(picture: Bitmap, alpha: Int = 255): Bitmap {
    val side = maxOf(picture.width, picture.height)
    val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    Canvas(out).drawBitmap(picture, (side - picture.width) / 2f, (side - picture.height) / 2f, Paint().apply { this.alpha = alpha })
    return out
}
