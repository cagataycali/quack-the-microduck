package technology.tiny.quack.drive

import android.app.Activity
import android.content.Context
import android.hardware.input.InputManager
import android.media.AudioManager
import android.view.InputDevice
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.Menu
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.Window
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.Screen
import technology.tiny.quack.kit.Drive
import technology.tiny.quack.kit.GamepadGate
import technology.tiny.quack.kit.GamepadKey
import technology.tiny.quack.kit.GamepadPress
import technology.tiny.quack.kit.GamepadStick

/**
 * Everything besides the touch sticks that can move the duck, read thirty times a second while the Drive screen is open:
 * a gamepad (sticks walk and turn, B or circle stops) and a keyboard (W A S D, Q E and the arrows, Space stops).
 * It also watches the screen itself: driving ends when something covers it, and when the phone rings.
 */
class DriveHands(private val deck: DriveDeck, private val drive: Drive, private val view: View, activity: Activity?, private val lifecycle: Lifecycle, private val scope: CoroutineScope) {
    private val keys = DriveKeys(activity, ::stopAll) { isTyping }
    private var pad = GamepadGate()
    private var board = GamepadGate()
    private val stick = GamepadStick()
    private var loop: Job? = null
    private var wasLooking = false
    private val sound = view.context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val inputs = view.context.getSystemService(Context.INPUT_SERVICE) as InputManager
    private var mode = sound.mode

    private val focus = ViewTreeObserver.OnWindowFocusChangeListener { now -> if (!now) { keys.forget(); drive.release() } }
    /** A gamepad that ran out of power while its stick was pushed. */
    private val devices = object : InputManager.InputDeviceListener {
        override fun onInputDeviceAdded(id: Int) {}
        override fun onInputDeviceRemoved(id: Int) = keys.gone(id)
        override fun onInputDeviceChanged(id: Int) = keys.gone(id)
    }

    fun start() {
        if (loop != null) return
        pad = GamepadGate(); board = GamepadGate(); mode = sound.mode
        view.viewTreeObserver.addOnWindowFocusChangeListener(focus)
        inputs.registerInputDeviceListener(devices, null)
        keys.start()
        loop = scope.launch { while (true) { read(); delay(33) } }
    }
    fun stop() {
        loop?.cancel(); loop = null
        if (view.viewTreeObserver.isAlive) view.viewTreeObserver.removeOnWindowFocusChangeListener(focus)
        inputs.unregisterInputDeviceListener(devices)
        keys.stop()
        deck.rest()
    }

    private fun read() {
        val shown = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && deck.model.tab == Screen.drive && deck.model.path(Screen.drive).pages.isEmpty()
        val open = shown && view.hasWindowFocus()
        if (!shown || rings()) drive.release()

        // The gamepad.
        val left = stick.shape(keys.left.x, keys.left.y)
        val right = stick.shape(keys.right.x, keys.right.y)
        val turn = if (deck.looking) 0.0 else stick.shape(keys.right.x)
        drive.set(pad.pass(Drive.Input(left.up, -left.right, -turn), open), "gamepad")
        val looks = deck.looking && open && (right.right != 0.0 || right.up != 0.0)
        if (looks) deck.look(DrivePoint(right.right, right.up)) else if (wasLooking) deck.look(DrivePoint.zero)
        wasLooking = looks

        // The keyboard.
        drive.set(board.pass(GamepadKey.input(keys.held), open && !isTyping), "keys")
    }
    /** A call that comes in ends the walk even when it is only a card at the top of the screen. One that already goes on does not. */
    private fun rings(): Boolean {
        val now = sound.mode
        val rang = now != mode && (now == AudioManager.MODE_RINGTONE || now == AudioManager.MODE_IN_CALL)
        mode = now
        return rang
    }
    private fun stopAll() { deck.model.stopAll() }
    private val isTyping: Boolean get() = view.rootView.findFocus()?.onCheckIsTextEditor() == true
}

/** What is held on a gamepad and on a keyboard. Android tells it only as events, and only to the window in front. */
internal class DriveKeys(private val activity: Activity?, private val stopAll: () -> Unit, private val isTyping: () -> Boolean) {
    var left = DrivePoint.zero; private set
    var right = DrivePoint.zero; private set
    val held: Set<GamepadKey> get() = down.mapNotNullTo(mutableSetOf()) { codes[it.key] }
    private data class Down(val device: Int, val key: Int)
    private val down = mutableSetOf<Down>()
    private var stick = -1
    private val stopButton = GamepadPress()
    private val stopKey = GamepadPress()
    private var hook: Hook? = null

    fun start() { activity?.window?.let { hook = Hook(it.callback).also { new -> it.callback = new } } }
    fun stop() {
        val mine = hook ?: return
        mine.on = false; hook = null
        // Someone may have put their own in front meanwhile. Then this one only passes things on.
        activity?.window?.let { if (it.callback === mine) it.callback = mine.next }
        forget()
    }
    fun forget() { left = DrivePoint.zero; right = DrivePoint.zero; down.clear(); stopButton(false); stopKey(false) }
    fun gone(device: Int) {
        down.removeAll { it.device == device }
        if (device == stick) { left = DrivePoint.zero; right = DrivePoint.zero }
    }

    fun motion(event: MotionEvent): Boolean {
        if (!event.isFromSource(InputDevice.SOURCE_JOYSTICK) || event.actionMasked != MotionEvent.ACTION_MOVE) return false
        stick = event.deviceId
        // Most gamepads have the right stick on Z and RZ. Where those are missing it is on RX and RY.
        val z = event.device?.getMotionRange(MotionEvent.AXIS_Z, event.source) != null && event.device?.getMotionRange(MotionEvent.AXIS_RZ, event.source) != null
        left = at(event, MotionEvent.AXIS_X, MotionEvent.AXIS_Y)
        right = if (z) at(event, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ) else at(event, MotionEvent.AXIS_RX, MotionEvent.AXIS_RY)
        // The cross and the triggers come with the same events; they are for getting around the screen.
        return left != DrivePoint.zero || right != DrivePoint.zero
    }
    private fun at(event: MotionEvent, x: Int, y: Int) = DrivePoint(event.getAxisValue(x).toDouble(), -event.getAxisValue(y).toDouble())

    fun key(event: KeyEvent): Boolean {
        val now = event.action == KeyEvent.ACTION_DOWN
        if (event.keyCode == KeyEvent.KEYCODE_BUTTON_B) { if (stopButton(now)) stopAll(); return true }
        // The arrows of a gamepad or a remote control are for getting around the screen. Only a keyboard with letters drives.
        if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed || event.isFromSource(InputDevice.SOURCE_GAMEPAD) || event.isFromSource(InputDevice.SOURCE_JOYSTICK)) return let(event)
        if (event.keyCode == KeyEvent.KEYCODE_SPACE) { if (isTyping()) return false; if (stopKey(now)) stopAll(); return true }
        if (event.keyCode !in codes) return false
        if (!now) return down.remove(Down(event.deviceId, event.keyCode))
        if (isTyping()) return false
        // A repeat of a key that was pressed before this screen looked is not a new press.
        if (event.repeatCount == 0) down += Down(event.deviceId, event.keyCode)
        return true
    }
    /** With a modifier it is a shortcut for something else. A key that is let go still counts as let go. */
    private fun let(event: KeyEvent): Boolean { if (event.action == KeyEvent.ACTION_UP) down.remove(Down(event.deviceId, event.keyCode)); return false }

    /** Hears the window's keys before the buttons on the screen do. */
    private inner class Hook(val next: Window.Callback) : Window.Callback by next {
        var on = true
        override fun dispatchKeyEvent(event: KeyEvent): Boolean = on && key(event) || next.dispatchKeyEvent(event)
        override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean = on && motion(event) || next.dispatchGenericMotionEvent(event)
        // Kotlin does not pass these two on by itself, because Java gave them a body.
        override fun onPointerCaptureChanged(hasCapture: Boolean) = next.onPointerCaptureChanged(hasCapture)
        override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>?, menu: Menu?, deviceId: Int) = next.onProvideKeyboardShortcuts(data, menu, deviceId)
    }

    companion object {
        val codes: Map<Int, GamepadKey> = mapOf(
            KeyEvent.KEYCODE_W to GamepadKey.forward, KeyEvent.KEYCODE_DPAD_UP to GamepadKey.forward, KeyEvent.KEYCODE_S to GamepadKey.back, KeyEvent.KEYCODE_DPAD_DOWN to GamepadKey.back,
            KeyEvent.KEYCODE_A to GamepadKey.stepLeft, KeyEvent.KEYCODE_D to GamepadKey.stepRight,
            KeyEvent.KEYCODE_Q to GamepadKey.turnLeft, KeyEvent.KEYCODE_DPAD_LEFT to GamepadKey.turnLeft, KeyEvent.KEYCODE_E to GamepadKey.turnRight, KeyEvent.KEYCODE_DPAD_RIGHT to GamepadKey.turnRight,
        )
    }
}
