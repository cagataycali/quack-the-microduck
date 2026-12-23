package technology.tiny.quack.twin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import technology.tiny.quack.look.Theme

/** In the place of a duck that cannot be drawn. In a small picture there is only room for the sign. */
@Composable
internal fun StageMissing(model: Boolean) = BoxWithConstraints(Modifier.fillMaxSize(), Alignment.Center) {
    val large = maxHeight >= 160.dp && maxWidth >= 200.dp
    Column(Modifier.padding(if (large) 16.dp else 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
        Icon(Icons.Rounded.ViewInAr, null, Modifier.size(if (large) 40.dp else 28.dp), Theme.sub)
        if (!large) return@Column
        Text("No 3D view", color = Theme.ink, style = MaterialTheme.typography.titleMedium)
        Text(
            if (model) "The duck's model is missing from this copy of Quack." else "This phone's graphics cannot draw the duck. Everything else works.",
            color = Theme.sub, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
        )
    }
}
