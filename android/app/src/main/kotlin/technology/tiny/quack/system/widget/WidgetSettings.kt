package technology.tiny.quack.system.widget

import technology.tiny.quack.kit.ActionEntity
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.JSON
import technology.tiny.quack.kit.Reads
import technology.tiny.quack.kit.Vault
import technology.tiny.quack.kit.Writes
import technology.tiny.quack.kit.keep
import technology.tiny.quack.kit.read
import technology.tiny.quack.kit.sparse

/** What the person chose for one widget. Without a choice it follows the duck last shown in the app and what is pinned there. */
data class WidgetSettings(
    val duck: String? = null,
    /** Ids of actions for its two buttons. Null is the usual one. */
    val first: String? = null,
    val second: String? = null,
    /** Shows the camera. Off at first: a home screen is seen by others, and the picture shows somebody's home. */
    val camera: Boolean = false,
) : Writes {
    override val json: JSON get() = sparse("duck" to duck, "first" to first, "second" to second, "camera" to camera)

    fun actions(catalog: Catalog): List<ActionEntity> = listOf(first, second).mapIndexedNotNull { place, chosen -> chosen?.let(::ActionEntity) ?: ActionEntity.usual(place, catalog) }

    companion object : Reads<WidgetSettings> {
        private fun key(widget: Int) = "widget $widget"
        override fun read(json: JSON): WidgetSettings = WidgetSettings(json["duck"].string, json["first"].string, json["second"].string, json["camera"].bool ?: false)
        fun of(widget: Int): WidgetSettings = Vault.defaults.read(key(widget), WidgetSettings) ?: WidgetSettings()
        fun save(widget: Int, settings: WidgetSettings) = Vault.defaults.keep(key(widget), settings)
        fun forget(widget: Int) { Vault.defaults[key(widget)] = null }
    }
}
