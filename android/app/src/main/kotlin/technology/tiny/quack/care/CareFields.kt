package technology.tiny.quack.care

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** A field to write into, inside a row or a sheet. */
@Composable
fun Field(
    text: String, change: (String) -> Unit, label: String, modifier: Modifier = Modifier, hint: String = "", single: Boolean = false, enabled: Boolean = true,
    keys: KeyboardOptions = KeyboardOptions.Default, done: KeyboardActions = KeyboardActions.Default,
) = OutlinedTextField(
    text, change, modifier.fillMaxWidth(), enabled, label = { Text(label) }, placeholder = if (hint.isEmpty()) null else ({ Text(hint, color = Theme.sub) }),
    singleLine = single, maxLines = if (single) 1 else 6, shape = RoundedCornerShape(16.dp), keyboardOptions = keys, keyboardActions = done,
)

/** Looks for something: in what is shown while typing, or elsewhere once the keyboard's search key is pressed. */
@Composable
fun SearchField(text: String, prompt: String, modifier: Modifier = Modifier, search: (() -> Unit)? = null, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        text, change, modifier.fillMaxWidth(), placeholder = { Text(prompt) }, singleLine = true, shape = CircleShape,
        leadingIcon = { Icon(symbol("magnifyingglass"), null) },
        trailingIcon = if (text.isEmpty()) null else ({ IconButton({ change("") }) { Icon(symbol("xmark"), "Clear the search") } }),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { search?.invoke(); focus.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Theme.paper, unfocusedContainerColor = Theme.paper, unfocusedBorderColor = Theme.line),
    )
}

/** What the bars cover, and some air around the content. */
@Composable
internal fun PaddingValues.with(side: Dp, top: Dp, bottom: Dp): PaddingValues {
    val way = LocalLayoutDirection.current
    return PaddingValues(calculateStartPadding(way) + side, calculateTopPadding() + top, calculateEndPadding(way) + side, calculateBottomPadding() + bottom)
}
