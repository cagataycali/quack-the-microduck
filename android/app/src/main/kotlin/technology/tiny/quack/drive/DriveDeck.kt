package technology.tiny.quack.drive

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.camera.hasCamera
import technology.tiny.quack.kit.Clock
import technology.tiny.quack.kit.Drive
import technology.tiny.quack.kit.DriveCombo
import technology.tiny.quack.kit.DriveDial
import technology.tiny.quack.kit.DriveLook
import technology.tiny.quack.kit.DrivePin
import technology.tiny.quack.kit.DriveShelf
import technology.tiny.quack.kit.Duck
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.GamepadStick
import technology.tiny.quack.kit.Move
import technology.tiny.quack.kit.Reach
import technology.tiny.quack.kit.rounded
import technology.tiny.quack.kit.shown
import technology.tiny.quack.kit.titled
import technology.tiny.quack.kit.words
import technology.tiny.quack.settings.AppPreferences
import technology.tiny.quack.settings.Kept

/** What the Drive screen remembers: what is shown where, how fast, and what the sticks and sliders ask for. */
class DriveDeck(internal val model: AppModel, internal val flock: Flock, private val drive: Drive) {
    enum class Scene(val title: String, val symbol: String) {
        camera("Camera", "video.fill"), twin("3D duck", "bird.fill"), map("Map", "map.fill");
        companion object { fun named(name: String?): Scene? = entries.firstOrNull { it.name == name } }
    }
    enum class Pace(val title: String, val symbol: String, /** Of the duck's own top speed. */ val share: Double) {
        gentle("Gentle", "tortoise.fill", 0.5), normal("Normal", "bird.fill", 0.75), fast("Fast", "hare.fill", 1.0)
    }

    /** What the person chose to see; null shows the camera when there is one. */
    var chosen by mutableStateOf<Scene?>(null)
    var corner: Scene?
        get() = Scene.named(cornerName)
        set(value) { cornerName = value?.name ?: "none" }
    var pace: Pace by AppPreferences::pace
    /** The drawer that is open under the picture. */
    var tray by mutableStateOf<DriveTray?>(null); private set
    /** Asked before something that needs a look at the real duck first. */
    var question by mutableStateOf<DriveQuestion?>(null)
    /** Where the hints over the picture begin and where the picture ends, in the window. Nothing while there are no hints. */
    var hints by mutableStateOf<Float?>(null)
    var floor by mutableFloatStateOf(0f)
    /** The combo being put together. */
    var combo by mutableStateOf(DriveCombo())
    /** The right stick moves the head instead of turning the duck. */
    var looking: Boolean
        get() = eyes
        set(value) { eyes = value; drive.set(Drive.Input.zero, "turn"); look(DrivePoint.zero) }
    private var eyes by mutableStateOf(false)

    private val stick = GamepadStick()
    private var gaze: Job? = null
    private var push = DrivePoint.zero

    /** How the head goes: null leaves it to the robot. */
    var response by mutableStateOf<Double?>(null)
    val head = dial<DriveLook> { flock.send("head", it.params(response), to = Duck::free) }
    val pose = dial<DrivePose> { flock.send("pose", mapOf("height" to it.height, "roll" to it.roll, "pitch" to it.pitch)) { duck -> duck.free && duck.live.seat != true } }
    val beak = dial<Double> { flock.send("mouth", mapOf("level" to it), to = Duck::free) }
    val volume = dial<Double> { flock.send("volume", mapOf("level" to it)) }
    val light = dial<DriveLamp> { flock.send("light", mapOf("on" to it.on, "name" to it.color, "level" to it.level)) }
    private fun <T : Any> dial(send: suspend (T) -> Unit) = DriveDial(flock.scope, failed = ::say, send = send)
    fun say(error: Throwable) = model.say(error.words, bad = true)

    val reach: Reach get() = model.settings?.reach ?: Reach.usual
    fun speed(pace: Pace): Double = (pace.share * reach.speed * 100).rounded() / 100

    fun scenes(duck: Duck): List<Scene> = if (duck.hasCamera) Scene.entries else listOf(Scene.twin, Scene.map)
    fun main(duck: Duck): Scene = scenes(duck).let { all -> chosen?.takeIf { it in all } ?: all[0] }
    fun small(duck: Duck): Scene? {
        val corner = corner ?: return null
        val main = main(duck)
        val all = scenes(duck)
        return if (corner != main && corner in all) corner else all.firstOrNull { it != main }
    }
    /** The big and the small picture change places. */
    fun swap(duck: Duck) {
        val small = small(duck) ?: return
        val old = main(duck)
        show(small); corner = old
    }
    fun show(scene: Scene) {
        // What the person drives by changes, so they start again.
        drive.release()
        chosen = scene
    }
    /** The sticks and a drawer share the lower half of an upright phone, so a drawer ends driving. */
    fun open(tray: DriveTray?) {
        rest()
        this.tray = tray
    }
    /** Nothing moves any more by what was held. */
    fun rest() { drive.release(); look(DrivePoint.zero) }

    // What the ducks offer

    /** The duck whose values the sliders show. */
    val lead: Duck? get() = flock.calm.let { calm -> calm.focus ?: calm.targets.firstOrNull { it.free } ?: calm.targets.firstOrNull() }
    /** What any of the ducks can do, once each. The dashboard asks only those that know it. */
    val moves: List<Move> get() = flock.calm.targets.flatMap { it.moves }.distinctBy { it.name }
    val faces: List<String> get() = flock.calm.targets.flatMap { it.expressions }.distinct()
    val sounds: List<String> get() = model.settings?.sounds ?: emptyList()

    // Favourites, the same ones as on the Duck tab

    val shelf: DriveShelf get() = model.shelf
    val shown: List<DrivePin> get() = lead?.let { shelf.shown(it, sounds) } ?: emptyList()
    fun isPinned(pin: DrivePin): Boolean = shelf.isPinned(pin, shown)
    fun toggle(pin: DrivePin) = shelf.toggle(pin, shown)
    fun label(pin: DrivePin): String = if (pin.kind == DrivePin.Kind.move) stepName(pin.name) else pin.name.titled
    /** A move by its own name, anything else in the dashboard's words. */
    fun stepName(step: String): String = moves.firstOrNull { it.name == step }?.label ?: step.titled

    // Head and body

    val seenLook: DriveLook get() = DriveLook(lead?.let { flock.duck(it.id) }?.live?.head, reach)
    fun look(edit: DriveLook.() -> DriveLook) = head.change((head.held ?: seenLook).edit())
    fun straighten() {
        head.change(DriveLook())
        beak.change(0.0)
        if (lead?.live?.seat != true) pose.change(DrivePose())
    }

    // Sticks

    fun left(thumb: DrivePoint?) {
        val at = stick.shape(thumb?.x ?: 0.0, thumb?.y ?: 0.0)
        drive.set(Drive.Input(x = at.up, y = -at.right), "walk")
    }
    fun right(thumb: DrivePoint?) {
        if (looking) stick.shape(thumb?.x ?: 0.0, thumb?.y ?: 0.0).let { look(DrivePoint(it.right, it.up)) }
        else drive.set(Drive.Input(turn = -stick.shape(thumb?.x ?: 0.0)), "turn")
    }
    /** Moves the head on while it is pushed. It stays where it is when the stick is let go. */
    fun look(push: DrivePoint) {
        this.push = push
        if (push == DrivePoint.zero) { gaze?.cancel(); gaze = null; return }
        if (gaze?.isActive == true) return
        val reach = reach
        var look = head.held ?: seenLook
        gaze = flock.scope.launch {
            var last = Clock.now()
            while (true) {
                delay(33)
                val now = Clock.now()
                look = look.move(this@DriveDeck.push.x, this@DriveDeck.push.y, now - last, reach)
                last = now
                head.change(look)
            }
        }
    }
    /** One short step that ends by itself. */
    fun step(name: String) = model.send("combo", mapOf("steps" to listOf(name)), quiet = true, to = Duck::free)
}
private var cornerName by Kept("driveCorner", DriveDeck.Scene.map.name, { it }, { it })

data class DrivePose(val height: Double = 0.0, val roll: Double = 0.0, val pitch: Double = 0.0)
data class DriveLamp(val on: Boolean = false, val color: String = "white", val level: Double = 1.0)

/** What it does on the walking stick, as shares of full speed to the right and up. Null while it stands. */
fun Duck.walks(speed: Double): DrivePoint? {
    val v = live.move?.applied ?: return null
    if (v.size < 2 || DrivePoint(v[0], v[1]).length <= 0.01 || speed <= 0) return null
    return DrivePoint(-v[1] / speed, v[0] / speed).within
}
/** What it does on the turning stick. A whole stick is one radian a second. */
val Duck.turns: DrivePoint?
    get() {
        val v = live.move?.applied ?: return null
        return if (v.size > 2 && kotlin.math.abs(v[2]) > 0.03) DrivePoint((-v[2]).coerceIn(-1.0, 1.0), 0.0) else null
    }
