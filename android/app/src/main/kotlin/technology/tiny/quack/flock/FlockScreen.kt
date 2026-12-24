package technology.tiny.quack.flock

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.retain.retain
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import technology.tiny.quack.app.AppModel
import technology.tiny.quack.app.Args
import technology.tiny.quack.app.LocalFlock
import technology.tiny.quack.app.Page
import technology.tiny.quack.app.Screen
import technology.tiny.quack.app.TabStack
import technology.tiny.quack.home.GlanceKeeper
import technology.tiny.quack.kit.AgentsInfo
import technology.tiny.quack.kit.Flock
import technology.tiny.quack.kit.Friend
import technology.tiny.quack.look.Theme
import technology.tiny.quack.look.symbol

/** What the board holds while another tab or a page above it is open. */
@Stable
private class FlockBoard {
    var agents by mutableStateOf<AgentsInfo?>(null)
    var friends by mutableStateOf<List<Friend>>(emptyList())
    /** The one duck whose picture is live. Null until the first duck is known, "" when the person closed it. */
    var watched by mutableStateOf<String?>(null)
    var sheet by mutableStateOf<FlockSheet?>(null)
    var searching by mutableStateOf(false)
    var query by mutableStateOf("")
    /** What the debug arguments asked for has been opened. */
    var opened = false

    suspend fun load(flock: Flock) {
        suspend fun <T> read(what: suspend () -> T): T? = try { what() } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        read { flock.api.agents() }?.let { agents = it; GlanceKeeper.shared.agents = it }
        read { flock.api.friends() }?.let { friends = it }
    }
}
private sealed interface FlockSheet {
    data object Add : FlockSheet
    data class Edit(val id: String) : FlockSheet
    data class Enable(val ids: List<String>) : FlockSheet
}

/** The control room: every duck at a glance, who is meant, and the way to everything else. */
@Composable
fun FlockScreen() = TabStack(Screen.flock) {
    val model = AppModel.shared
    val flock = LocalFlock.current
    val board = retain(flock) { FlockBoard() }
    val open = flock.connection == Flock.Connection.open
    val ids = flock.about.map { it.id }
    val subtitle by remember(flock) {
        derivedStateOf {
            val online = flock.about.count { flock.calm.duck(it.id)?.live?.online == true }
            if (flock.connection != Flock.Connection.open || flock.about.isEmpty()) "" else if (flock.about.size == 1) (if (online == 1) "Online" else "Offline") else "$online of ${flock.about.size} online"
        }
    }
    // Agents and friends have no live message of their own, so this asks while the screen is shown.
    LaunchedEffect(flock, open) { while (open) { board.load(flock); delay(5000) } }
    LaunchedEffect(ids) { if (board.watched.let { it == null || it.isNotEmpty() && it !in ids }) board.watched = flock.focus?.id ?: ids.firstOrNull() }
    LaunchedEffect(Unit) { if (!board.opened) { board.opened = true; board.openForPictures(flock) } }

    fun handle(request: FlockRequest) {
        when (request) {
            is FlockRequest.Open -> model.go(Screen.duck, request.id)
            is FlockRequest.Drive -> model.go(Screen.drive, request.id)
            is FlockRequest.Care -> model.go(Screen.care, request.id)
            is FlockRequest.Telemetry -> model.go(Screen.telemetry, request.id)
            is FlockRequest.Edit -> board.sheet = FlockSheet.Edit(request.id)
            is FlockRequest.Stop -> model.attempt { flock.halt(request.ids) }
            is FlockRequest.Release -> model.attempt { flock.halt(request.ids, release = true) }
            // Only something that can move in a room needs a yes.
            is FlockRequest.Enable -> if (request.ids.any { flock.duck(it)?.isReal == true }) board.sheet = FlockSheet.Enable(request.ids) else model.enable(request.ids)
        }
    }
    Page("Flock", subtitle, large = true, wide = true, actions = { FlockSigns { board.sheet = FlockSheet.Add } }) { room ->
        Box(Modifier.fillMaxSize()) {
            FlockList(board, room, { board.sheet = FlockSheet.Add }, ::handle)
            AnimatedVisibility(board.searching, enter = fadeIn(), exit = fadeOut()) {
                FlockSearch(board.query, { board.query = it }, room, { board.searching = false; board.query = "" }, { board.sheet = FlockSheet.Edit(it) }) { board.sheet = FlockSheet.Add }
            }
        }
    }
    when (val sheet = board.sheet) {
        FlockSheet.Add -> AddDuckSheet { board.sheet = null }
        is FlockSheet.Edit -> DuckEditor(sheet.id) { board.sheet = null }
        is FlockSheet.Enable -> EnableSheet(sheet.ids) { board.sheet = null }
        null -> {}
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FlockList(board: FlockBoard, room: PaddingValues, add: () -> Unit, ask: (FlockRequest) -> Unit) {
    val flock = LocalFlock.current
    val scope = rememberCoroutineScope()
    val pull = rememberPullToRefreshState()
    val scroll = rememberScrollState()
    var busy by remember { mutableStateOf(false) }
    // -bottom YES shows the end of the page, for pictures.
    if (Args.bool("bottom")) LaunchedEffect(scroll.maxValue) { scroll.scrollTo(scroll.maxValue) }
    PullToRefreshBox(
        busy, { scope.launch { busy = true; try { AppModel.shared.refresh(); board.load(flock) } finally { busy = false } } }, Modifier.fillMaxSize(), pull,
        indicator = { PullToRefreshDefaults.Indicator(pull, busy, Modifier.align(Alignment.TopCenter).padding(top = room.calculateTopPadding()), Theme.paper, Theme.green) },
    ) {
        // Not a lazy list: the live picture must not be thrown away and started again each time it leaves the screen.
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(room), horizontalAlignment = Alignment.CenterHorizontally) {
            Column(
                Modifier.widthIn(max = 1240.dp).fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp), Arrangement.spacedBy(16.dp),
            ) {
                FindBar { board.searching = true }
                LinkNotice()
                if (flock.about.isNotEmpty()) {
                    val several = flock.about.size > 1
                    if (several && flock.connection == Flock.Connection.open) FlockGroup(ask)
                    CardGrid {
                        for (duck in flock.about) key(duck.id) {
                            FlockCard(duck.id, several, board.agents, board.watched == duck.id, { board.watched = if (it) duck.id else "" }, ask)
                        }
                    }
                    if (!several) AddMore(add)
                }
                BrowseTiles(board.friends, board.agents)
            }
        }
    }
}

/** Looks like a field and opens the search, where the keyboard waits. */
@Composable
private fun FindBar(open: () -> Unit) = Surface(open, Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp), color = Theme.paper, contentColor = Theme.sub) {
    Row(Modifier.heightIn(min = 52.dp).padding(horizontal = 18.dp, vertical = 10.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        Icon(symbol("magnifyingglass"), null)
        Text("Ducks, moves, places, settings", style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun AddMore(add: () -> Unit) {
    val line = Theme.line
    Surface(add, Modifier.fillMaxWidth(), shape = RoundedCornerShape(Theme.radius), color = Color.Transparent, contentColor = Theme.green) {
        Row(
            Modifier.heightIn(min = 56.dp).drawBehind {
                val wide = 1.5.dp.toPx()
                drawRoundRect(line, Offset(wide / 2, wide / 2), Size(size.width - wide, size.height - wide), CornerRadius(Theme.radius.toPx()), Stroke(wide, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))))
            }.padding(12.dp),
            Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
        ) { Icon(symbol("plus.circle.fill"), null); Text("Add another duck", style = MaterialTheme.typography.titleSmall) }
    }
}

@Composable
private fun FlockSigns(add: () -> Unit) {
    val model = AppModel.shared
    var open by remember { mutableStateOf(false) }
    IconButton(add) { Icon(symbol("plus"), "Add a duck") }
    Box {
        IconButton({ open = true }) { Icon(symbol("ellipsis"), "More") }
        DropdownMenu(open, { open = false }, shape = RoundedCornerShape(Theme.radius), containerColor = Theme.paper) {
            @Composable
            fun line(title: String, sign: String, screen: Screen) = DropdownMenuItem({ Text(title, style = MaterialTheme.typography.bodyLarge) }, { open = false; model.go(screen) }, leadingIcon = { Icon(symbol(sign), null, tint = Theme.sub) })
            line("Scan a dashboard's code", "qrcode.viewfinder", Screen.pair)
            line("Invite a friend", "person.badge.plus", Screen.friends)
            line("Settings", "gearshape", Screen.settings)
        }
    }
}

/** `flockSearch <text>` and `flockSheet add|edit|enable` open what a picture should show. */
private suspend fun FlockBoard.openForPictures(flock: Flock) {
    Args.string("flockSearch")?.let { searching = true; query = it }
    val wanted = Args.string("flockSheet") ?: return
    delay(1000)
    sheet = when (wanted) {
        "add" -> FlockSheet.Add
        "edit" -> FlockSheet.Edit(Args.string("duck") ?: flock.about.lastOrNull()?.id.orEmpty())
        "enable" -> FlockSheet.Enable(flock.facts.filter { it.online }.map { it.id })
        else -> null
    }
}
