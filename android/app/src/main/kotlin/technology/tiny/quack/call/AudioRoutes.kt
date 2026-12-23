package technology.tiny.quack.call

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.RequiresApi

/** Where the sound comes out, and with it which microphone hears. */
internal data class AudioRoute(val id: Int, val kind: Kind, val name: String) {
    enum class Kind { speaker, phone, wired, wireless }
    /** The phone's own loudspeaker or earpiece. */
    val builtIn: Boolean get() = kind == Kind.speaker || kind == Kind.phone
    val symbol: String get() = when (kind) { Kind.speaker -> "speaker.wave.2.fill"; Kind.phone -> "iphone.gen3"; Kind.wired, Kind.wireless -> "headphones" }

    companion object {
        val usual = AudioRoute(-1, Kind.speaker, "Speaker")
        /** What a call uses: what the person chose, else headphones when there are some, else the phone itself. */
        fun pick(all: List<AudioRoute>, chosen: Int?, loud: Boolean): AudioRoute? = all.firstOrNull { it.id == chosen }
            ?: all.firstOrNull { it.kind == Kind.wireless } ?: all.firstOrNull { it.kind == Kind.wired }
            ?: all.firstOrNull { it.kind == if (loud) Kind.speaker else Kind.phone } ?: all.firstOrNull()
    }
}

/** Speaker, earpiece and headphones, as Android knows them. [go] and [leave] take a while, so they run on the hardware's queue. */
internal class AudioRoutes(context: Context) {
    private val manager = context.getSystemService(AudioManager::class.java)
    private val new = Build.VERSION.SDK_INT >= 31
    private var watch: AudioDeviceCallback? = null
    private var moves: Any? = null

    /** What can be chosen now. */
    val all: List<AudioRoute> get() = devices.mapNotNull(::route).distinctBy { if (it.builtIn) it.kind else it.name to it.kind }
    val now: AudioRoute? get() = if (new) manager.communicationDevice?.let(::route) else {
        val kind = @Suppress("DEPRECATION") when {
            manager.isBluetoothScoOn -> AudioRoute.Kind.wireless
            manager.isSpeakerphoneOn -> AudioRoute.Kind.speaker
            else -> null
        }
        all.let { all -> if (kind != null) all.firstOrNull { it.kind == kind } else all.firstOrNull { it.kind == AudioRoute.Kind.wired } ?: all.firstOrNull { it.kind == AudioRoute.Kind.phone } }
    }
    private val devices: List<AudioDeviceInfo> get() = if (new) manager.availableCommunicationDevices else manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

    fun go(to: AudioRoute) {
        if (new) {
            if (manager.communicationDevice?.id != to.id) devices.firstOrNull { it.id == to.id }?.let(manager::setCommunicationDevice)
        } else @Suppress("DEPRECATION") {
            val wireless = to.kind == AudioRoute.Kind.wireless
            if (wireless != manager.isBluetoothScoOn) { if (wireless) manager.startBluetoothSco() else manager.stopBluetoothSco(); manager.isBluetoothScoOn = wireless }
            manager.isSpeakerphoneOn = to.kind == AudioRoute.Kind.speaker
        }
    }
    fun leave() {
        if (new) manager.clearCommunicationDevice() else @Suppress("DEPRECATION") {
            if (manager.isBluetoothScoOn) { manager.stopBluetoothSco(); manager.isBluetoothScoOn = false }
            manager.isSpeakerphoneOn = false
        }
    }

    /** Something was plugged in or connected, something went away, or the sound took another way. All on the main thread. */
    fun observe(came: () -> Unit, gone: () -> Unit, moved: () -> Unit) {
        if (watch != null) return
        var known = devices.map { it.id }.toSet()
        val watch = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = look()
            override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = look()
            // Android tells of everything that is there already when somebody begins to listen.
            private fun look() {
                val now = devices
                val more = now.any { it.id !in known && route(it)?.builtIn == false }
                known = now.map { it.id }.toSet()
                if (more) came() else gone()
            }
        }
        this.watch = watch
        manager.registerAudioDeviceCallback(watch, Handler(Looper.getMainLooper()))
        if (new) follow(moved)
    }
    @RequiresApi(31)
    private fun follow(moved: () -> Unit) {
        val moves = AudioManager.OnCommunicationDeviceChangedListener { moved() }
        manager.addOnCommunicationDeviceChangedListener({ Handler(Looper.getMainLooper()).post(it) }, moves)
        this.moves = moves
    }
    fun forget() {
        watch?.let(manager::unregisterAudioDeviceCallback); watch = null
        if (new) (moves as? AudioManager.OnCommunicationDeviceChangedListener)?.let(manager::removeOnCommunicationDeviceChangedListener)
        moves = null
    }

    private fun route(device: AudioDeviceInfo): AudioRoute? {
        // Wired headphones have no name of their own. Android gives them the phone's.
        val name = device.productName?.toString().orEmpty().takeIf { it.isNotBlank() && it != Build.MODEL } ?: "Headphones"
        return when (device.type) {
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRoute(device.id, AudioRoute.Kind.speaker, "Speaker")
            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> AudioRoute(device.id, AudioRoute.Kind.phone, "Phone")
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET -> AudioRoute(device.id, AudioRoute.Kind.wired, name)
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID -> AudioRoute(device.id, AudioRoute.Kind.wireless, name)
            else -> null
        }
    }
}
