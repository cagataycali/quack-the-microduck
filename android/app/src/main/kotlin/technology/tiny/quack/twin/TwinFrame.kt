package technology.tiny.quack.twin

import technology.tiny.quack.kit.DuckCamera
import technology.tiny.quack.kit.Shell
import technology.tiny.quack.kit.Vec2

/**
 * Everything one picture shows. The app's thread makes it, the drawing thread only reads it, so neither waits for the other.
 */
internal class TwinFrame(
    val camera: DuckCamera,
    val ducks: List<Figure>,
    val dark: Boolean,
    /** Only the duck and the spot under its feet, on nothing: for pictures that lie on something else. */
    val bare: Boolean = false,
    /** Many ducks share the floor: no spot for one, and a wide light. */
    val group: Boolean = false,
    /** The part of the floor that gets shadows: its middle, and how far it goes to each side. */
    val middle: Vec2 = Vec2.zero,
    val reach: Float = 0.3f,
    /** How far the floor has slid under a duck that stays in the middle, so that a walk looks like one. */
    val slide: Vec2 = Vec2.zero,
    /** The feet's soft dark spot. It fades when the duck is in the air. */
    val contact: Float = 0f,
    val ball: Vec2? = null,
    val rings: List<Ring> = emptyList(),
) {
    /** `bones` are [technology.tiny.quack.kit.stand]'s numbers. The same list means the same shadow, so it is drawn only once. */
    class Figure(val bones: FloatArray, val color: Shell, val away: Boolean, val simple: Boolean)
    /** A ring on the floor, or a dot when it has no inside. */
    class Ring(val at: Vec2, val inner: Float, val outer: Float, val hue: Int, val strength: Float)

    companion object {
        const val BALL = 0x8A3FD1
        const val DOT = 0xFF2418

        /** What marks the ball and the laser's dot, so that they are found on a large floor. */
        fun marks(ball: Vec2?, dot: Vec2?): List<Ring> = buildList {
            if (ball != null) add(Ring(ball, 0.046f, 0.05f, BALL, 0.7f))
            if (dot != null) { add(Ring(dot, -1f, 0.014f, DOT, 1f)); add(Ring(dot, 0.046f, 0.05f, DOT, 0.7f)) }
        }
        fun contact(dark: Boolean, height: Float?): Float = (if (dark) 0.9f else 0.42f) * maxOf(0f, 1 - maxOf(0f, height ?: 0f) * 12)
    }
}
