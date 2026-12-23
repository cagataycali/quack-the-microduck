package technology.tiny.quack.system

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** A page in a window of its own, outside the app's tabs: the settings of a widget or a tile. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlainPage(title: String, back: () -> Unit, content: @Composable (PaddingValues) -> Unit) = Scaffold(
    containerColor = Theme.stage, contentColor = Theme.ink, contentWindowInsets = WindowInsets.safeDrawing,
    topBar = {
        TopAppBar({ Text(title) }, navigationIcon = { IconButton(back) { Icon(symbol("arrow.left"), "Back") } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Theme.stage, scrolledContainerColor = Theme.paper))
    },
    content = content,
)
