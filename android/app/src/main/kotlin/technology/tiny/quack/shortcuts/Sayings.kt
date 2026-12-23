package technology.tiny.quack.shortcuts

import technology.tiny.quack.kit.ActionEntity
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.Order

/** One command on the page: what it is called, what else there is like it, and whether it can be tried right here. */
internal class Saying(val order: Order, val about: String, val title: String = order.label(), val tries: Boolean = true)

/** The same commands as on iPhone, where they are sentences for Siri, with names from the person's own ducks. */
internal fun sayings(catalog: Catalog): List<Saying> = buildList {
    add(Saying(Order(Order.Kind.stop), "Ends walking, games and combos of every duck", "Stop all ducks"))
    add(Saying(Order(Order.Kind.walk, what = "forward"), "Also backward, left and right"))
    add(Saying(Order(Order.Kind.turn, what = "around"), "Also left and right"))
    add(Saying(Order(Order.Kind.look, what = "down"), "Also up, left, right and ahead"))
    ActionEntity.usual(0, catalog)?.let { action ->
        val more = ActionEntity.all(catalog).filter { it.kind != ActionEntity.Kind.step && it != action }.take(3).map { it.label(catalog).lowercase() }
        add(Saying(Order.make(action), if (more.isEmpty()) "Any expression, move or sound" else "Also ${if (more.size > 1) more.dropLast(1).joinToString(", ") + " or " else ""}${more.last()}"))
    }
    catalog.places.firstOrNull()?.let { add(Saying(Order(Order.Kind.send, what = it.name), "Any place you named on the map")) }
    add(Saying(Order(Order.Kind.see), "Shows the camera picture", tries = false))
    add(Saying(Order(Order.Kind.check), "Mood and battery"))
    add(Saying(Order(Order.Kind.talk), "Opens a voice call", tries = false))
}
