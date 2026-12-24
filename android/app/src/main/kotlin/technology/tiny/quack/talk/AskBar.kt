package technology.tiny.quack.talk

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.isTight
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.reduceMotion
import technology.tiny.quack.look.symbol
import technology.tiny.quack.settings.Haptic

/**
 * Where you tell the duck something. Sends to the shared conversation; the Duck tab and Talk both show it.
 * Give it to `Page(bottom = …)`: there it stays above the Stop bar and above the keyboard.
 *
 * @param inTalk the Talk tab shows the answer in the conversation, the Duck tab above the bar
 */
@Composable
fun AskBar(modifier: Modifier = Modifier, inTalk: Boolean = false) {
    val model = AppModel.shared
    val chat = model.chat
    val flock = LocalFlock.current
    val dictation = rememberDictation()
    val focus = remember { FocusRequester() }
    var typing by remember { mutableStateOf(false) }
    val isEmpty by remember { derivedStateOf { chat.field.text.isBlank() } }
    val canSee by remember(flock) { derivedStateOf { chat.canSee(flock) } }
    val name by remember(flock) { derivedStateOf { flock.calm.focus?.name } }
    val signedOut = flock.connection == Flock.Connection.signedOut
    val tight = isTight()
    // As tall as the field with one line, also with big words.
    val tall = with(LocalDensity.current) { MaterialTheme.typography.bodyLarge.lineHeight.toDp() + 24.dp }.coerceAtLeast(52.dp)
    val calls = model.voice.isOn || model.session.isOn

    fun submit() { dictation.stop(); chat.submit() }
    fun dictate() {
        if (dictation.isOn) dictation.stop()
        else dictation.start(chat.draft, flock.about.flatMap { duck -> listOf(duck.name) + duck.moves.map { it.label } }) { chat.draft = it }
    }

    Column(modifier.widthIn(max = 720.dp).fillMaxWidth().padding(bottom = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        val side = Modifier.padding(horizontal = 12.dp)
        if (!inTalk && !tight) Risen(chat.latest) { AnswerPeek(it, chat.asked, side) }
        Risen(dictation.problem.ifEmpty { null }) { Trouble(it, dictation, side) }
        if (!tight) Risen(if (chat.picture) true else null) { PictureNote(side) }
        if (isEmpty && !chat.answering && !dictation.isOn && !signedOut && !tight) Suggestions { focus.requestFocus() }
        Row(side.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.Bottom) {
            if (canSee) Beside(if (chat.picture) "eye.fill" else "eye", "Send what the duck sees", chat.picture, tall) { chat.picture = !chat.picture }
            Surface(Modifier.weight(1f), RoundedCornerShape(26.dp), Theme.paper, Theme.ink, shadowElevation = 3.dp, border = BorderStroke(if (typing) 1.5.dp else 1.dp, if (typing) Theme.green else Theme.line)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    val prompt = "Ask ${name ?: "the flock"}…"
                    BasicTextField(
                        chat.field,
                        Modifier.weight(1f).focusRequester(focus).onFocusChanged { typing = it.isFocused }
                            // Return is a new line on the phone's keyboard, and sends from a real one.
                            .onPreviewKeyEvent { if (it.isRealReturn) { if (it.type == KeyEventType.KeyDown) submit(); true } else false }
                            .semantics { contentDescription = prompt },
                        enabled = !signedOut, textStyle = MaterialTheme.typography.bodyLarge.copy(color = Theme.ink), cursorBrush = SolidColor(Theme.green),
                        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Default), lineLimits = TextFieldLineLimits.MultiLine(1, if (tight) 1 else 6),
                        decorator = { inner ->
                            Box(Modifier.heightIn(min = tall).padding(start = 18.dp, top = 12.dp, bottom = 12.dp), Alignment.CenterStart) {
                                if (chat.field.text.isEmpty()) Text(prompt, Modifier.clearAndSetSemantics {}, Theme.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                inner()
                            }
                        },
                    )
                    if ((isEmpty || dictation.isOn) && !calls && !chat.answering) Microphone(dictation, !signedOut, tall, ::dictate)
                    if (chat.answering) Small("stop.fill", "End the answer", Theme.ink, Theme.paper, tall, chat::cancel)
                    else if (!isEmpty) Small("arrow.up", "Send", Theme.green, Theme.onGreen, tall, ::submit)
                }
            }
            AnimatedVisibility(isEmpty && !typing && !dictation.isOn, enter = expandHorizontally() + fadeIn(), exit = shrinkHorizontally() + fadeOut()) {
                Beside("waveform", "Talk by voice", model.voice.isOn, tall) { model.go(Screen.call) }
            }
        }
    }

    Haptic(HapticFeedbackType.ContextClick, chat.answering)
    LaunchedEffect(canSee) { if (!canSee) chat.picture = false }
    LaunchedEffect(calls) { if (calls) dictation.stop() }
    if (!inTalk) LaunchedEffect(flock.lastChat) { chat.settle() }
    if (inTalk && chat.types) LaunchedEffect(Unit) { focus.requestFocus(); chat.types = false }
    // `ask` sends, `draft` types, `typing` opens the keyboard.
    if (inTalk || model.tab == Screen.duck || Args.bool("peek")) LaunchedEffect(Unit) {
        if (begun) return@LaunchedEffect
        begun = true
        if (Args.bool("typing")) focus.requestFocus()
        Args.string("draft")?.let { chat.draft = it }
        if (Args.bool("picture")) chat.picture = true
        Args.string("ask")?.let(chat::send)
    }
}
/** The arguments of a debug build count once. */
private var begun = false

private val KeyEvent.isRealReturn: Boolean
    get() = (key == Key.Enter || key == Key.NumPadEnter) && !isShiftPressed && !isAltPressed && !isCtrlPressed && !isMetaPressed && nativeKeyEvent.flags and android.view.KeyEvent.FLAG_SOFT_KEYBOARD == 0

/** Comes up from the bar, and still says something while it leaves. */
@Composable
private fun <T : Any> Risen(now: T?, content: @Composable (T) -> Unit) {
    var last by remember { mutableStateOf(now) }
    if (now != null) last = now
    AnimatedVisibility(now != null, enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(), exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut()) { last?.let { content(it) } }
}

/** A round button beside the field, as tall as the field with one line. */
@Composable
private fun Beside(sign: String, label: String, on: Boolean, size: Dp, onClick: () -> Unit) {
    Surface(
        onClick, Modifier.size(size).semantics { contentDescription = label; if (on) selected = true }, shape = CircleShape,
        color = if (on) Theme.green else Theme.paper, contentColor = if (on) Theme.onGreen else Theme.ink, shadowElevation = 3.dp, border = if (on) null else BorderStroke(1.dp, Theme.line),
    ) { Box(contentAlignment = Alignment.Center) { Icon(symbol(sign), null) } }
}
@Composable
private fun Small(sign: String, label: String, fill: Color, ink: Color, tall: Dp, onClick: () -> Unit) {
    IconButton(onClick, Modifier.height(tall).padding(horizontal = 2.dp).size(48.dp)) { Box(Modifier.size(36.dp).background(fill, CircleShape), Alignment.Center) { Icon(symbol(sign), label, Modifier.size(20.dp), tint = ink) } }
}
/** Its ring grows with the voice. */
@Composable
private fun Microphone(dictation: Dictation, enabled: Boolean, tall: Dp, onClick: () -> Unit) {
    val green = Theme.green
    val still = reduceMotion()
    IconButton(onClick, Modifier.height(tall).padding(horizontal = 2.dp).size(48.dp), enabled) {
        if (dictation.state == Dictation.State.on) {
            val breath = if (still) null else rememberInfiniteTransition(label = "listening").animateFloat(0.8f, 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "breath")
            Box(Modifier.size(40.dp).graphicsLayer { val size = (breath?.value ?: 0.9f) + dictation.level * 0.25f; scaleX = size; scaleY = size; alpha = 0.22f }.background(green, CircleShape))
        }
        Icon(symbol(if (dictation.isOn) "waveform" else "mic.fill"), if (dictation.isOn) "End dictation" else "Dictate", tint = if (dictation.isOn) green else Theme.sub)
    }
}

/** Why dictation stopped. */
@Composable
private fun Trouble(text: String, dictation: Dictation, modifier: Modifier) {
    val context = LocalContext.current
    Surface(modifier.fillMaxWidth(), RoundedCornerShape(18.dp), Theme.cream, Theme.ink, shadowElevation = 3.dp) {
        Row(Modifier.padding(start = 14.dp, end = 2.dp, top = 4.dp, bottom = 4.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
            Icon(symbol("mic.slash"), null, Modifier.size(20.dp), tint = Theme.amberText)
            Text(text, Modifier.weight(1f).padding(vertical = 8.dp).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
            if (dictation.refused) TextButton({ Dictation.openSettings(context) }) { Text("Settings") }
            IconButton({ dictation.problem = "" }) { Icon(symbol("xmark"), "Close", Modifier.size(20.dp), tint = Theme.sub) }
        }
    }
}
