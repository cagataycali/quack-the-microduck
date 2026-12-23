package technology.tiny.quack.kit

/**
 * What makes a JPEG of the demo camera's picture. The app has the phone's canvas for it and names it at launch:
 * `DemoTransport.painter = …`. Tests have the one of a computer.
 */
interface Painter {
    /** Draws a page of this size and packs it as a JPEG. May be called from any thread, and from several at once. */
    fun jpeg(wide: Int, tall: Int, draw: (DemoPage) -> Unit): ByteArray
}

/** A page to draw on. Outlines are x, y, x, y … in pixels from the top left and close themselves; colours are 0xAARRGGBB. */
interface DemoPage {
    fun fill(outline: FloatArray, color: Int)
    fun fill(outline: FloatArray, light: DemoLight)
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float, color: Int)
}

/** Colours in circles around a point. `stops` say where each is, 0…1 of `radius`; the last goes on beyond it. */
class DemoLight(val x: Float, val y: Float, val radius: Float, val colors: IntArray, val stops: FloatArray)
