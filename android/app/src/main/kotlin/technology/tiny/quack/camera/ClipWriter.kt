package technology.tiny.quack.camera

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.view.Surface
import java.io.File
import kotlin.math.roundToInt
import technology.tiny.quack.kit.QuackError

/** Writes camera pictures into an MP4 file. Used by one thread at a time, never the main thread. */
class ClipWriter(private val file: File) {
    private var codec: MediaCodec? = null
    private var surface: Surface? = null
    private var muxer: MediaMuxer? = null
    private var track = -1
    private var from = 0 to 0
    private var width = 0
    private var height = 0
    private var first = -1L
    private var last = -1L
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val info = MediaCodec.BufferInfo()

    fun add(picture: Bitmap) {
        val codec = codec ?: begin(picture)
        // A camera that changes its size in the middle would break the file.
        if (from != picture.width to picture.height) return
        val to = surface ?: return
        val canvas = to.lockHardwareCanvas()
        try { canvas.drawBitmap(picture, null, Rect(0, 0, width, height), paint) } finally { to.unlockCanvasAndPost(canvas) }
        drain(codec, end = false)
    }
    private fun begin(picture: Bitmap): MediaCodec {
        val new = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        codec = new
        val can = new.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC).videoCapabilities
        val scale = minOf(1f, MOST / maxOf(picture.width, picture.height))
        fun side(length: Int, step: Int) = maxOf(step, (length * scale).roundToInt() / step * step)
        width = side(picture.width, maxOf(2, can?.widthAlignment ?: 2)); height = side(picture.height, maxOf(2, can?.heightAlignment ?: 2))
        from = picture.width to picture.height
        new.configure(
            MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, (width * height * 5).coerceIn(1_500_000, 6_000_000))
                setInteger(MediaFormat.KEY_FRAME_RATE, 30)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            },
            null, null, MediaCodec.CONFIGURE_FLAG_ENCODE,
        )
        surface = new.createInputSurface()
        new.start()
        muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        return new
    }
    private fun drain(codec: MediaCodec, end: Boolean) {
        val until = System.nanoTime() + 5_000_000_000
        while (true) {
            val i = codec.dequeueOutputBuffer(info, if (end) 50_000 else 0)
            when {
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> muxer?.run { track = addTrack(codec.outputFormat); start() }
                i == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!end) return else if (System.nanoTime() > until) throw failed
                i >= 0 -> {
                    val data = codec.getOutputBuffer(i)
                    // The first packet describes the video. The file already knows that from the format.
                    if (data != null && info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && track >= 0) {
                        if (first < 0) first = info.presentationTimeUs
                        // Each picture is later than the one before, or the file would not take it.
                        info.presentationTimeUs = maxOf(info.presentationTimeUs - first, last + 1)
                        last = info.presentationTimeUs
                        muxer?.writeSampleData(track, data, info)
                    }
                    codec.releaseOutputBuffer(i, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                }
            }
        }
    }
    /** Closes the file. It throws when there is nothing in it. */
    fun finish() {
        val codec = codec ?: throw failed
        codec.signalEndOfInputStream()
        drain(codec, end = true)
        if (last < 0) throw failed
        muxer?.stop()
    }
    /** Always the last call, whether it worked or not. */
    fun close() {
        runCatching { codec?.stop() }
        codec?.release(); codec = null
        surface?.release(); surface = null
        runCatching { muxer?.release() }; muxer = null
    }
    private val failed get() = QuackError.Refused("The clip could not be saved.")
    private companion object { const val MOST = 1280f }
}
