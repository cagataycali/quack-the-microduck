package technology.tiny.quack.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty
import technology.tiny.quack.app.Screen
import technology.tiny.quack.drive.DriveDeck
import technology.tiny.quack.kit.Defaults
import technology.tiny.quack.kit.Reach
import technology.tiny.quack.kit.Vault

/**
 * What the person prefers on this phone. The dashboard's own settings are in `AppModel.settings`.
 * Read and set the values directly; screens that read one follow it: `Switch(AppPreferences.haptics, { AppPreferences.haptics = it })`.
 */
object AppPreferences {
    enum class Appearance { system, light, dark; val title: String get() = if (this == system) "Automatic" else name.replaceFirstChar(Char::uppercase) }

    var haptics by Kept("haptics", true, { it == "true" }, Boolean::toString)
    /** Marks on the AprilTags in the large camera picture. */
    var aprilTags by Kept("aprilTags", true, { it == "true" }, Boolean::toString)
    /** Frames around what the duck recognises, in every camera picture. The duck and its agents go on recognising things without them. */
    var cameraObjects by Kept("cameraObjects", true, { it == "true" }, Boolean::toString)
    /** How far away things are, over that picture. */
    var cameraDepth by Kept("cameraDepth", false, { it == "true" }, Boolean::toString)
    var appearance by Kept("appearance", Appearance.system, { name -> Appearance.entries.firstOrNull { it.name == name } }, Appearance::name)
    var first by Kept("firstScreen", Screen.duck, { name -> Screen.tabs.firstOrNull { it.name == name } }, Screen::name)
    /** The pace of the Drive screen. */
    var pace by Kept("drivePace", DriveDeck.Pace.normal, { name -> DriveDeck.Pace.entries.firstOrNull { it.name == name } }, DriveDeck.Pace::name)
    /** Metres a second at full stick until the dashboard says how fast its ducks go. */
    val speed: Double get() = pace.share * Reach.usual.speed
}

/** A small value that screens can follow and that is still there tomorrow. `usual` is what it is until somebody changes it. */
class Kept<T : Any>(private val key: String, private val usual: T, private val read: (String) -> T?, private val write: (T) -> String, private val store: () -> Defaults = { Vault.defaults }) : ReadWriteProperty<Any?, T> {
    private val state by lazy { mutableStateOf(store()[key]?.let(read) ?: usual) }
    override fun getValue(thisRef: Any?, property: KProperty<*>): T = state.value
    override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) { state.value = value; store()[key] = write(value) }
}

/** Taps back at the hand when `trigger` changes, unless haptics are switched off. What `.haptic(_, trigger:)` does on iPhone. */
@Composable
fun Haptic(type: HapticFeedbackType, trigger: Any?, condition: () -> Boolean = { true }) {
    val hand = LocalHapticFeedback.current
    var before by remember { mutableStateOf(trigger) }
    LaunchedEffect(trigger) {
        if (trigger == before) return@LaunchedEffect
        before = trigger
        if (AppPreferences.haptics && condition()) hand.performHapticFeedback(type)
    }
}
