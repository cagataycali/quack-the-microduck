package technology.tiny.quack.kit

/** Where the head points, in degrees, as the `head` action takes it. +yaw is left, +pitch is down. */
data class DriveLook(val yaw: Double = 0.0, val pitch: Double = 0.0, val roll: Double = 0.0, val neck: Double = 0.0) {
    /** Where it points after a stick was held for some seconds. `right` and `up` are −1…1. */
    fun move(right: Double, up: Double, seconds: Double, within: Reach): DriveLook {
        fun by(share: Double, range: ClosedFloatingPointRange<Double>) = share * (range.endInclusive - range.start) * seconds / SWEEP
        return copy(
            yaw = (yaw - by(right, within.head("yaw"))).coerceIn(within.head("yaw")),
            pitch = (pitch - by(up, within.head("pitch"))).coerceIn(within.head("pitch")),
        )
    }
    /** `alpha` is the share of the way the head goes per tick; null leaves it to the robot. */
    fun params(alpha: Double? = null): Map<String, JSON> {
        fun one(v: Double) = JSON.of((v * 10).rounded() / 10)
        val all = mapOf("yaw" to one(yaw), "pitch" to one(pitch), "roll" to one(roll), "neck" to one(neck))
        return if (alpha == null) all else all + ("alpha" to JSON.of(alpha))
    }

    companion object {
        /** Seconds a fully pushed stick takes from one end of the reach to the other. */
        private const val SWEEP = 2.4
        /** From [Live.head]: neck, pitch, yaw and roll in radians, kept within reach. */
        operator fun invoke(head: List<Double>?, within: Reach): DriveLook {
            if (head?.size != 4) return DriveLook()
            fun degrees(v: Double, axis: String) = Math.toDegrees(v).rounded().coerceIn(within.head(axis))
            return DriveLook(neck = degrees(head[0], "neck"), pitch = degrees(head[1], "pitch"), yaw = degrees(head[2], "yaw"), roll = degrees(head[3], "roll"))
        }
    }
}
