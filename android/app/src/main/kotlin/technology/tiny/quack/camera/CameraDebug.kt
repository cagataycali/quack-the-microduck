package technology.tiny.quack.camera

import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import technology.tiny.quack.BuildConfig
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.kit.VideoFeed
import technology.tiny.quack.settings.AppPreferences

/** For pictures without a finger: `--es tags 198,12` picks those, `--ez depth true` shows the distances, `--ez plain true` takes the frames away, `--ez find true` opens what to look for. Always nothing in a release. */
internal object CameraDebug {
    private var done = false
    suspend fun start(feed: VideoFeed, find: () -> Unit) {
        if (!BuildConfig.DEBUG || done) return
        done = true
        if (Args.bool("find")) find()
        if (Args.bool("plain")) AppPreferences.cameraObjects = false
        if (Args.bool("depth")) AppPreferences.cameraDepth = true
        val ids = Args.string("tags")?.split(",")?.mapNotNull { it.trim().toIntOrNull() } ?: return
        val seen = snapshotFlow { feed.frame?.tags?.tags?.takeIf { all -> all.map { it.id }.containsAll(ids) } }.mapNotNull { it }.firstOrNull() ?: return
        for (id in ids) AppModel.shared.chat.tags.toggle(seen.first { it.id == id })
    }
}
