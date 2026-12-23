package technology.tiny.quack.system

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import technology.tiny.quack.app.Question
import technology.tiny.quack.app.QuackTheme
import technology.tiny.quack.app.StopButton
import technology.tiny.quack.kit.Order
import technology.tiny.quack.kit.Steps
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/**
 * The small window over whatever is on the screen, for a command from the launcher or a question that a widget cannot
 * ask. It asks when it has to, says what came of it, and goes. The command itself runs in [QuackService], so closing
 * this window ends nothing. Android opens it only on an unlocked phone.
 */
class OrderActivity : ComponentActivity() {
    private var order: Order? = null
    private var question by mutableStateOf<Steps.Question?>(null)
    private var number by mutableLongStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        take(intent, again = savedInstanceState != null)
        setContent { QuackTheme { Window() } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); take(intent, again = false) }
    override fun onStart() { super.onStart(); Outcomes.watched = number }
    override fun onStop() { if (Outcomes.watched == number) Outcomes.watched = 0; super.onStop() }

    private fun take(intent: Intent, again: Boolean) {
        val order = Order.read(intent.getStringExtra(ORDER)) ?: return finish()
        this.order = order
        question = order.question()
        // Made again after the phone was turned: the command has long begun.
        if (question == null && !again) go(sure = false)
        if (again && question == null) finish()
    }
    private fun go(sure: Boolean) {
        val order = order ?: return finish()
        question = null
        if (order.kind.opens) { Door.open(this, order); return finish() }
        number = QuackService.order(this, order, sure)
        Outcomes.watched = number
    }

    @Composable
    private fun Window() {
        val order = order ?: return
        val outcome by Outcomes.now.collectAsState()
        val state = outcome?.takeIf { it.number == number }?.state
        // The live duck may need a question that this phone did not know of.
        (question ?: (state as? Outcomes.State.Asks)?.question)?.let { asks ->
            Question(asks.title, asks.text, "Go", onDismiss = { if (question != null || state is Outcomes.State.Asks) finish() }, no = "No") { go(sure = true) }
            return
        }
        // Words that someone asked for wait to be read. "Pip looks up." does not have to.
        val stays = state is Outcomes.State.Failed || state is Outcomes.State.Done && (order.kind == Order.Kind.tell || order.kind == Order.Kind.see || order.kind == Order.Kind.check)
        LaunchedEffect(state, number) { if (state is Outcomes.State.Done && !stays) { delay(1_800); finish() } }
        Box(Modifier.fillMaxSize().clickable(still, null) { finish() }.background(Color.Black.copy(alpha = 0.32f)).safeDrawingPadding().padding(16.dp), Alignment.BottomCenter) {
            Surface(Modifier.widthIn(max = 480.dp).fillMaxWidth().clickable(still, null) {}, RoundedCornerShape(28.dp), Theme.paper, Theme.ink, shadowElevation = 8.dp) {
                Column(Modifier.padding(20.dp), Arrangement.spacedBy(14.dp)) { Answered(order, state, stays) }
            }
        }
    }
    @Composable
    private fun Answered(order: Order, state: Outcomes.State?, stays: Boolean) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val failed = state is Outcomes.State.Failed
            if (state == null || state is Outcomes.State.Running) CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 3.dp)
            else Icon(symbol(if (failed) "exclamationmark.triangle.fill" else order.symbol), null, Modifier.size(26.dp), tint = if (failed || order.kind == Order.Kind.stop) Theme.stop else Theme.green)
            Text(order.label(), Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
        }
        val picture by produceState<android.graphics.Bitmap?>(null, state) {
            val bytes = (state as? Outcomes.State.Done)?.answer?.picture ?: return@produceState
            value = withContext(Dispatchers.Default) { android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
        }
        val text = when (state) {
            is Outcomes.State.Done -> state.answer.text
            is Outcomes.State.Failed -> state.why
            else -> ""
        }
        if (text.isNotEmpty()) Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(14.dp)) {
            picture?.let { Image(it.asImageBitmap(), "What the duck sees", Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)), contentScale = ContentScale.FillWidth) }
            Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyLarge, color = Theme.ink)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) {
            if ((state == null || state is Outcomes.State.Running) && order.stirs) StopButton { QuackService.order(this@OrderActivity, Order(Order.Kind.stop)) }
            if (state is Outcomes.State.Failed) TextButton({ go(sure = false) }) { Text("Try again") }
            if (stays) Button(::finish) { Text("Close") }
        }
    }
    /** A tap beside the window closes it, without a ripple. */
    private val still = MutableInteractionSource()

    companion object {
        private const val ORDER = "order"
        fun intent(context: Context, order: Order): Intent =
            Intent(Intent.ACTION_VIEW, Uri.fromParts("quack-order", order.json.line, null), context, OrderActivity::class.java).putExtra(ORDER, order.json.line)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        fun pending(context: Context, order: Order): PendingIntent = PendingIntent.getActivity(context, 0, intent(context, order), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
