package technology.tiny.quack.wear.face

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.wear.LocalWatch
import technology.tiny.quack.wear.PhoneLink
import technology.tiny.quack.wear.WatchPage
import technology.tiny.quack.wear.WatchRow
import technology.tiny.quack.wear.WatchTheme
import technology.tiny.quack.wear.WatchTitle

/** Which duck a place on the watch face shows. The system opens it when a face is made. */
class FaceActivity : ComponentActivity() {
    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        // Closed without a choice, the place shows the duck last used.
        setResult(RESULT_OK)
        val place = intent.getIntExtra(ComplicationDataSourceService.EXTRA_CONFIG_COMPLICATION_ID, -1)
        val birds = Glance.saved()?.birds.orEmpty()
        if (place < 0 || birds.size < 2) return finish()
        fun choose(duck: String?) { FaceChoices(this)[place] = duck; finish() }
        setContent {
            WatchTheme {
                CompositionLocalProvider(LocalWatch provides PhoneLink.shared(this).model) {
                    AppScaffold {
                        WatchPage {
                            item { WatchTitle("Duck") }
                            item { WatchRow("The duck last used", { choose(null) }) }
                            items(birds, key = { it.id }) { bird -> WatchRow(bird.name, { choose(bird.id) }) }
                        }
                    }
                }
            }
        }
    }
}
