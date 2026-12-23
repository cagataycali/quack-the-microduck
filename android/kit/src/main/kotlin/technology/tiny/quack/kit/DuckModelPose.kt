package technology.tiny.quack.kit

import kotlin.math.IEEErem
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** How a duck stands in the room now: everything a 3D view needs to draw it. Nobody changes it once it is made. */
data class DuckPose(
    /** Radians, 15 joints in the order of `Live.joints`. */
    val joints: FloatArray,
    /** Where it stands and which way it looks. Only simulated ducks tell. */
    val place: Vec2 = Vec2.zero,
    val heading: Float = 0f,
    /** The trunk's lean. */
    val lean: Quat = Quat.still,
    /** How far the trunk is above where it stands, or null when the feet are on the floor. */
    val height: Float? = null,
) {
    override fun equals(other: Any?): Boolean =
        this === other || other is DuckPose && joints.contentEquals(other.joints) && place == other.place && heading == other.heading && lean == other.lean && height == other.height
    override fun hashCode(): Int = 31 * joints.contentHashCode() + place.hashCode()

    companion object {
        /** `rest` stands in for a duck that sends no joints, for example one that is offline. */
        operator fun invoke(live: Live, rest: FloatArray): DuckPose {
            val sent = live.joints?.takeIf { all -> live.online && all.size == rest.size && all.all { it.isFinite() } }
            var pose = DuckPose(if (sent == null) rest else FloatArray(sent.size) { sent[it].toFloat() })
            live.simPose?.takeIf { p -> p.size == 3 && p.all { it.isFinite() } }?.let { p ->
                pose = pose.copy(place = Vec2(p[0].toFloat(), p[1].toFloat()), heading = p[2].toFloat())
            }
            val b = live.simBody
            val g = live.safety?.gravity
            if (b != null && b.size == 5 && b.drop(1).all { it != null }) {
                val q = Quat(b[2]!!.toFloat(), b[3]!!.toFloat(), b[4]!!.toFloat(), b[1]!!.toFloat())
                pose = pose.copy(lean = if (q.length > 0.5f) q.normalized else Quat.still, height = b[0]?.toFloat())
            } else if (live.online && g != null && g.size == 3) {
                pose = pose.copy(lean = lean(Vec3(g[0].toFloat(), g[1].toFloat(), g[2].toFloat())))
            }
            return pose
        }
        /** The trunk's lean from the gravity it measures, so that a real duck that fell also lies down here. */
        internal fun lean(gravity: Vec3): Quat {
            if (!(gravity.length > 0.5f)) return Quat.still
            val g = gravity.normalized
            if (g.z > 0.9999f) return Quat.of(PI.toFloat(), Vec3(1f, 0f, 0f))
            return Quat.between(g, Vec3(0f, 0f, -1f))
        }
    }
}

/** How far a bone has turned from its place. */
fun DuckModel.turn(bone: DuckModel.Bone, joints: FloatArray): Quat {
    val j = bone.joint ?: return Quat.still
    return if (j in joints.indices) Quat.of(joints[j], bone.axis) else Quat.still
}
/** Where the whole duck goes so that it stands on the floor. `place` is left out: a view may keep the duck in the middle. */
fun DuckModel.root(pose: DuckPose): DuckModel.Placement = root(pose, if (pose.height == null) frames(pose.joints) else emptyList())

private fun DuckModel.root(pose: DuckPose, frames: List<DuckModel.Placement>): DuckModel.Placement {
    val rotation = Quat.of(pose.heading, Vec3.up) * pose.lean
    pose.height?.let { height ->
        val trunk = rotation.act(Vec3(0f, 0f, DuckModel.trunk))
        return DuckModel.Placement(Vec3(-trunk.x, -trunk.y, DuckModel.trunk + standing + height - trunk.z), rotation)
    }
    // Whatever is lowest touches the floor: the soles, or a side when it fell.
    var lx = Float.POSITIVE_INFINITY; var ly = lx; var lz = lx
    var hx = Float.NEGATIVE_INFINITY; var hy = hx
    val p = FloatArray(3)
    for (part in hull) {
        val frame = frames[part.bone]
        val rows = Rows(DuckModel.Placement(rotation.act(frame.position), rotation * frame.rotation))
        for (i in part.points.indices step 3) {
            rows.place(part.points, i, p, 0)
            lx = min(lx, p[0]); ly = min(ly, p[1]); lz = min(lz, p[2])
            hx = max(hx, p[0]); hy = max(hy, p[1])
        }
    }
    if (!lz.isFinite()) return DuckModel.Placement(Vec3.zero, rotation)
    // A duck that lies down is long: keep its middle where it stood.
    val t = ((1 - rotation.act(Vec3.up).z - 0.1f) / 0.5f).coerceIn(0f, 1f)
    val lying = t * t * (3 - 2 * t) / 2
    return DuckModel.Placement(Vec3(-(lx + hx) * lying, -(ly + hy) * lying, -lz), rotation)
}
/** Where each bone is, seen from the root. */
internal fun DuckModel.frames(joints: FloatArray): List<DuckModel.Placement> {
    val all = ArrayList<DuckModel.Placement>(bones.size)
    for (bone in bones) {
        val turned = DuckModel.Placement(bone.place.position, bone.place.rotation * turn(bone, joints))
        val parent = bone.parent?.let { all[it] }
        all += if (parent == null) turned else DuckModel.Placement(parent(turned.position), parent.rotation * turned.rotation)
    }
    return all
}
/** Where every bone is in the room, as three rows of four numbers each: what the graphics chip needs to draw this pose at `spot`. */
fun DuckModel.stand(pose: DuckPose, spot: Vec2 = Vec2.zero, to: FloatArray = FloatArray(bones.size * 12)): FloatArray {
    val frames = frames(pose.joints)
    val root = root(pose, frames)
    val at = root.position + Vec3(spot, 0f)
    frames.forEachIndexed { i, frame -> DuckModel.Placement(root.rotation.act(frame.position) + at, root.rotation * frame.rotation).rows(to, i * 12) }
    return to
}

/**
 * Fills in the frames between the dashboard's 15 updates a second. A new pose is reached in about the time until the next
 * one comes, so a steady movement stays steady.
 */
class DuckGlide(pose: DuckPose) {
    var now = pose; private set
    private var from = pose
    private var to = pose
    private var began = 0.0
    private var length = 0.0
    private var heard: Double? = null
    private var pace = 1 / 15.0
    /** There is something new to draw. */
    var moving = false; private set

    /** For half a second it only swayed or looked around slowly: half as many pictures show that just as well. */
    val isCalm: Boolean get() = quiet > 7
    private var quiet = 0
    private val isSlow: Boolean
        get() {
            val seconds = max(length, 0.01).toFloat()
            var turn = 0f
            for (i in from.joints.indices) turn = max(turn, abs(from.joints[i] - to.joints[i]))
            return turn / seconds < 0.35f && from.place.distance(to.place) / seconds < 0.03f && abs(around(to.heading - from.heading)) / seconds < 0.2f
        }

    /** `at` is a steady clock in seconds. Changes too small to see are left out, so that a duck that stands still costs nothing. */
    fun aim(pose: DuckPose, at: Double, jump: Boolean = false) {
        heard?.let { if (at - it < 0.5) pace += (min(max(at - it, 0.04), 0.16) - pace) * 0.2 }
        heard = at
        // A new place far away is a new start, not a walk.
        if (jump || pose.place.distance(now.place) > 0.6f || (pose.height == null) != (now.height == null)) {
            moving = moving || pose != now
            now = pose; from = pose; to = pose; length = 0.0
            return
        }
        if (!differs(pose, if (moving) to else now)) { quiet += 1; return }
        step(at)
        from = now; to = pose; began = at; length = pace * 1.1; moving = true
        quiet = if (isSlow) quiet + 1 else 0
    }
    /** Moves on to `time`. False when nothing changed since the last frame. */
    fun step(time: Double): Boolean {
        if (!moving) return false
        val k = if (length > 0) min(1.0, max(0.0, (time - began) / length)).toFloat() else 1f
        if (k >= 1) { now = to; moving = false; return true }
        val a = from.height
        val b = to.height
        now = DuckPose(
            FloatArray(from.joints.size) { from.joints[it] + (to.joints[it] - from.joints[it]) * k },
            from.place + (to.place - from.place) * k,
            from.heading + around(to.heading - from.heading) * k,
            Quat.slerp(from.lean, to.lean, k),
            if (a != null && b != null) a + (b - a) * k else now.height,
        )
        return true
    }

    companion object {
        /** The short way around. */
        fun around(angle: Float): Float = angle.IEEErem(2 * PI.toFloat())
        internal fun differs(a: DuckPose, b: DuckPose): Boolean =
            a.joints.indices.any { abs(a.joints[it] - b.joints[it]) > 0.0008f } || a.place.distance(b.place) > 0.0003f || abs(around(a.heading - b.heading)) > 0.001f ||
                abs(a.lean dot b.lean) < 0.9999995f || abs((a.height ?: 0f) - (b.height ?: 0f)) > 0.0002f
    }
}
