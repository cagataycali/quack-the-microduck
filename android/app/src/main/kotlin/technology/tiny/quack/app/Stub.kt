package technology.tiny.quack.app

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import technology.tiny.quack.look.PixelDuck

/** Stands where a screen is still being built. Gone when the last one is there. */
@Composable
internal fun Stub(name: String, room: PaddingValues = PaddingValues()) =
    Unavailable(name, "bird", room = room, text = "This part is still being built.", picture = { PixelDuck(Modifier.size(96.dp), animated = true) })
