package technology.tiny.quack.system

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.Glance
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.system.widget.Widgets

/** What the widgets show: the news, the names, and the last order. Read from the phone, never from the network. */
object Board {
    data class Shown(val glance: Glance?, val catalog: Catalog, val last: String?, val outcome: Outcomes.Outcome?, /** Changes each time, so that a widget also looks at its settings and pictures again. */ val version: Int)
    private val flow = MutableStateFlow(read(0))
    val now: StateFlow<Shown> get() = flow

    private fun read(version: Int) = Shown(Glance.saved(), Catalog.saved(), Vault.defaults["lastDuck"], Outcomes.now.value, version)
    /** Something that widgets or tiles show is different now. */
    @Synchronized fun changed(context: Context) { flow.value = read(flow.value.version + 1); Widgets.redraw(context) }
    /** Has the ducks' pictures at hand before a widget is drawn. */
    suspend fun prepare() { for (bird in now.value.glance?.birds.orEmpty()) Portrait.load(bird.id) }
}
