package technology.tiny.quack.system

import technology.tiny.quack.kit.ActionEntity
import technology.tiny.quack.kit.Catalog
import technology.tiny.quack.kit.DriveGame
import technology.tiny.quack.kit.Order

/** What a person can choose for a button outside the app, with the names of their own ducks. */
object Picks {
    /** What the duck does with its body, its face and its speaker. */
    fun actions(duck: Catalog.Entry?, catalog: Catalog = Catalog.saved()): List<Pick> {
        // With a duck chosen, only what that one can do.
        val own = if (duck == null) catalog else catalog.copy(ducks = listOf(duck))
        return ActionEntity.all(own).map { action ->
            val group = when (action.kind) { ActionEntity.Kind.express -> "Expressions"; ActionEntity.Kind.move -> "Moves"; ActionEntity.Kind.sound -> "Sounds"; ActionEntity.Kind.step -> "Turning and looking" }
            Pick(group, action.label(catalog), action.symbol, Order.make(action, duck?.id))
        }
    }
    /** Everything there is. What moves a real duck far asks first, in the small window. */
    fun all(duck: Catalog.Entry?, catalog: Catalog = Catalog.saved()): List<Pick> {
        val id = duck?.id
        fun pick(group: String, order: Order, title: String = order.label(catalog)) = Pick(group, title, order.symbol, order)
        val places = (duck?.places ?: catalog.places)
        val real = duck?.isReal ?: catalog.ducks.any { it.isReal }
        return listOf(
            pick("Most used", Order(Order.Kind.stop), "Stop all ducks"), pick("Most used", Order(Order.Kind.talk, id)), pick("Most used", Order(Order.Kind.see, id)), pick("Most used", Order(Order.Kind.check, id)),
            pick("Most used", Order(Order.Kind.wake, id, on = true)), pick("Most used", Order(Order.Kind.wake, id, on = false)), pick("Most used", Order(Order.Kind.thinker, id), "Thinker on or off"),
        ) + places.map { pick("Places", Order(Order.Kind.send, id, it.name)) } +
            listOf("forward", "backward", "left", "right").map { pick("Walking", Order(Order.Kind.walk, id, it)) } +
            actions(duck, catalog) +
            DriveGame.all.filter { real || !it.real }.map { pick("Games", Order(Order.Kind.play, id, it.name.name)) } + pick("Games", Order(Order.Kind.endGame, id)) +
            pick("Light", Order(Order.Kind.light, id, on = true)) + pick("Light", Order(Order.Kind.light, id, on = false)) + catalog.lights.map { pick("Light", Order(Order.Kind.light, id, it, on = true)) }
    }
}
