package technology.tiny.quack.kit

import kotlin.math.hypot
import technology.tiny.quack.kit.DemoMind.Wish

/** What the agents suggest on one screen, and since when. */
internal class DemoOffer(val since: Double, val all: List<Chip>)

/*
 * What can be asked next. The real agents set it with their tool `set_chips` when the situation has changed; this one
 * does so after its answers, and it only offers what `DemoMind` understands and the duck can do.
 */
internal const val CHIP_SECONDS = 1800.0

internal fun DemoWorld.chipsJSON(): JSON {
    fun list(all: List<Chip>?) = all.orEmpty().map { json("label" to it.label, "say" to it.say) }
    val good = chips.filter { (id, offer) -> now - offer.since < CHIP_SECONDS && offer.all.isNotEmpty() && (id.isEmpty() || duck(id) != null) }
    return json("type" to "chips", "all" to list(good[""]?.all), "ducks" to (good - "").mapValues { list(it.value.all) })
}
/** Whoever clears a duck's suggestions sees the flock's in their place, so those go too. */
internal fun DemoWorld.clearChips(duck: String): JSON {
    if (duck.isNotEmpty()) need(duck)
    chips = chips - duck - ""
    return chipsJSON()
}
/** One that was taken is used up. */
internal fun DemoWorld.take(chip: String) { chips = chips.mapValues { (_, offer) -> DemoOffer(offer.since, offer.all.filter { it.say != chip }) } }

/** Changes the suggestions to what fits after `text` was answered. */
internal suspend fun DemoWorld.suggest(talk: DemoTalk, text: String) {
    val mind = mind(text)
    val who = targets(talk, mind)
    val screen = talk.duck ?: talk.peer?.selected?.singleOrNull()?.let(::duck)
    var all = ideas(mind.wish, who, talk)
    // Asked from another duck's screen, or the flock's, it has to say whom it means.
    if (mind.ducks.isNotEmpty() && who.map { it.id } != listOf(screen?.id)) all = all.map { chip -> Chip(chip.label, "${DemoMind.list(who.map { it.name })}, ${chip.say.replaceFirstChar { it.lowercase() }}") }
    val key = screen?.id.orEmpty()
    if (all.isEmpty() || all == chips[key]?.all) return
    use(talk, "set_chips", mapOf("chips" to all.map { if (it.say == it.label) it.label else mapOf("label" to it.label, "say" to it.say) }, "name" to screen?.name.orEmpty())) {
        chips = chips + (key to DemoOffer(now, all))
        DemoSaid("On the screens now: ${all.joinToString(" · ") { it.label }}")
    }
}

private fun DemoWorld.ideas(wish: Wish, who: List<DemoDuck>, talk: DemoTalk): List<Chip> {
    fun talks(topic: String) = content.json["chips"][topic].strings.orEmpty().map { Chip(it) }
    // A real duck stays where it is until a person has switched its controls on.
    val free = who.firstOrNull { armed(it, talk.peer) && !it.fallen }
    fun go(besides: String = ""): List<Chip> {
        val d = free ?: return emptyList()
        return random.shuffled(d.places.filter { hypot(it.x - d.x, it.y - d.y) > 0.4 && it.name.lowercase() != besides }).take(2).map { Chip("To the ${it.name}", "Go to the ${it.name}") }
    }
    val all = when (wish) {
        is Wish.Look, Wish.Photo -> who.firstOrNull { it.isReal }?.sees.orEmpty().map { it.label }.distinct().sorted().take(2).map { Chip("Where is the $it?") } + talks("look")
        is Wish.Seen -> (if (free?.sightings.orEmpty().any { it.label == wish.what }) listOf(Chip("Go there", "Go to the ${wish.what}")) else emptyList()) + talks("seen")
        is Wish.Go -> talks("go") + go(besides = wish.place)
        Wish.Explore -> talks("go") + go()
        Wish.Places -> go() + talks("places")
        is Wish.Steps, Wish.Trick, Wish.Up -> (if (free == null) emptyList() else talks("steps")) + go()
        is Wish.Play -> if (wish.game == null) talks("steps") + go() else talks("play")
        is Wish.Find -> findMoves(wish.query).filter { it["problem"].string.isNullOrEmpty() }.take(3).mapNotNull { it["label"].string }.map { Chip("Learn ${it.lowercase()}") } + talks("find")
        is Wish.Learn, is Wish.ForgetMove -> listOfNotNull(free?.moves?.firstOrNull()?.let { Chip(it.move.label) }) + talks("find")
        is Wish.Remember, is Wish.Recall, is Wish.ForgetNote -> talks("notes")
        is Wish.Status, Wish.Lifetime -> talks("status") + go().take(1)
        Wish.Stop, is Wish.Volume, is Wish.Talk, Wish.Lost -> talks("hello") + go().take(1)
    }
    // Not the same question again.
    return ((if (who.any { it.fallen }) listOf(Chip("Get up")) else emptyList()) + all).filter { it.say.lowercase() != talk.turn.prompt.lowercase() }
}
