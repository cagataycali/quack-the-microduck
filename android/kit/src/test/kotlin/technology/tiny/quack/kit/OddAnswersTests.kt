package technology.tiny.quack.kit

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Values that belong nowhere. */
private val odd: List<JSON> = listOf(null, true, -1, 0, 1e10, 1e19, -1e300, "", "odd", emptyList<Any>(), listOf(1), listOf("odd"), json()).map(JSON::of)

/** Calls `use` with every variation of `json`. Of a list only the first and the last items change. */
fun vary(json: JSON, use: (JSON) -> Unit) {
    odd.forEach(use)
    json.fields?.let { all ->
        for ((key, value) in all) {
            use(JSON.of(all - key))
            vary(value) { use(JSON.of(all + (key to it))) }
        }
    }
    json.array?.let { all ->
        for (i in setOf(0, 1, all.size - 1).filter(all.indices::contains)) {
            use(JSON.of(all.filterIndexed { at, _ -> at != i }))
            use(JSON.of(all + all[i]))
            vary(all[i]) { one -> use(JSON.of(all.mapIndexed { at, old -> if (at == i) one else old })) }
        }
    }
}

/**
 * Real answers of the dashboard with one value after the other missing, empty, huge or of another kind. The app may show less
 * then, but a number that does not fit or a list that is too short must never end it.
 */
class OddAnswersTests {
    /** Everything that is asked of a duck here. */
    private fun show(duck: Duck, grid: Grid?): Int {
        val live = duck.live
        val words = mutableListOf(duck.mood.text, duck.performing, "${duck.battery} ${duck.ready} ${duck.canEnable} ${duck.canWalk} ${duck.versionsDiffer} ${duck.canRelease}")
        words += DriveGame.all.map { "${it.runs(duck)} ${it.canStart(duck)}" } + DriveGame.news(duck).map { it.detail }
        words += "${DriveLook(live.head, Reach.usual)}" + DriveNotice.all(listOf(duck))
        words += Glance.Bird(duck).json.line + Catalog.Entry(duck, live.map?.places ?: emptyList()).json.line
        words += Remote.seen(live.sees) + live.play.text + Steps.question(listOf("explore", "hop"), duck)
        live.map?.places?.forEach { words += Steps.go(it) }
        val pose = live.map?.seen?.pose
        if (grid != null && pose != null) words += grid.cell(pose.x, pose.y).let { "${grid.cell(it.col, it.row)}" }
        assertEquals(live.calmed, live.calmed.calmed)
        return words.sumOf { it.length }
    }

    @Test fun ducks() {
        val about = (Packet.parse(fixture("flock.json")) as Packet.Flock).ducks[0]
        val grid = (Packet.parse(fixture("grid.json")) as Packet.Map).grid
        // What games, recordings and combinations add.
        val state = fixtureJSON("state-driving.json")["ducks"]["duck"].fields!! + mapOf(
            "games" to listOf("ball", "laser", "theremin", "follow", "solo"),
            "play" to mapOf(
                "ball" to mapOf("alone" to true, "phase" to "chase", "at" to listOf(0.5, 0.5), "target" to listOf(1, 0), "kicks" to 2, "r" to 0.1),
                "laser" to mapOf("at" to listOf(0.1, 0.2), "target" to listOf(1, 1)), "theremin" to mapOf("hz" to 440, "hand" to 0.2),
                "follow" to mapOf("what" to "person", "target" to listOf(1, 1)), "chorale" to mapOf("voices" to 3),
            ),
            "recording" to 12.5, "sees" to listOf(mapOf("label" to "cat", "box" to listOf(0, 0, 1, 1), "score" to 0.9)),
            "nearby" to listOf(mapOf("id" to 7, "rssi" to -60, "age" to 1, "singing" to true)),
        ).mapValues { JSON.of(it.value) }
        var tried = 0
        fun use(one: JSON) { one.read(Live)?.let { show(Duck(about, it), grid); tried += 1 } }
        vary(JSON.of(state), ::use)
        val control = json("epoch" to 1, "stamp" to 1, "armed" to true, "combo" to mapOf("steps" to listOf("walk forward 1", "sit"), "at" to 1), "effect" to "curious")
        vary(control) { use(JSON.of(state + ("control" to it))) }
        assertTrue("$tried", tried > 2000)
        vary(fixtureJSON("flock.json")) { one -> (Packet.parse(one.line) as? Packet.Flock)?.ducks?.forEach { show(Duck(it), null) } }
    }

    @Test fun maps() {
        // A small map, so that every field can be tried.
        val grid = mapOf(
            "res_m" to 0.05, "origin" to listOf(-0.1, -0.1), "width" to 3, "height" to 3, "cells" to "?.#...###",
            "keyframes" to listOf(mapOf("x" to 0, "y" to 0, "yaw" to 0)), "pose" to mapOf("x" to 0, "y" to 0, "yaw" to 1),
        )
        fun answer(grid: Map<String, Any?>) = json("type" to "grid", "duck" to "duck", "grid" to grid)
        var drawn = 0
        fun use(one: JSON) {
            val read = (Packet.parse(one.line) as? Packet.Map)?.grid ?: return
            val area = read.seenArea
            read.cell(1e300, -1e300).let { read.cell(it.col, it.row) }
            read.cell(area.cols.first, area.rows.last)
            assertTrue(read.floorArea >= 0 && read.hasSeen == (read.cells.any { it != Grid.Cell.unseen.byte }))
            drawn += 1
        }
        vary(answer(grid), ::use)
        for (huge in listOf(1L shl 40, Int.MAX_VALUE.toLong())) { use(answer(grid + mapOf("width" to huge, "height" to huge))); use(answer(grid + ("width" to huge))) }
        assertTrue("$drawn", drawn > 100)
    }

    @Test fun paths() {
        // Some of these come from the dashboard, such as the sound a duck makes now.
        val api = API(Dashboard("https://duck.invalid".toHttpUrl(), "x", "odd"))
        for (path in listOf("", "sounds/a.wav", "//odd", "/a b/ü?x#y", "https://odd.invalid/x", "\u0000", "../..", "@odd.invalid")) assertEquals(path, "duck.invalid", api.request(path).url.host)
    }

    @Test fun everythingElse() {
        fun kinds(j: JSON) {
            j.read(Settings)?.let { s ->
                for (axis in listOf("yaw", "pitch", "odd")) { s.reach.head(axis); s.reach.body(axis) }
                for (kind in SharedKind.entries) Sharing.made(kind, s, null)?.let { it.points.size + it.title.length + it.refusal().length }
                s.agent?.options?.forEach { one -> ModelDraft(one).run { model = "x"; efforts.size + tiers.size + limits.length + privacy.length + (problem?.length ?: 0) } }
                Preferences(s).json.line
            }
            j.read(AgentsInfo)?.let { a -> AIService.of(a.voice); a.thinkers.values.forEach { it.settings.json.line; it.thoughts.forEach { row -> row.date } } }
            j.read(Runs)?.runs?.forEach { it.date }
            j.read(API.Page)?.moves?.forEach { API.Lesson(it).json.line }
            j.read(API.Rows)?.rows?.forEach { it.date; Part.said(it.parts); it.parts.map { part -> part.json.line } }
            j.read(API.Links); j.read(API.Stopped); j.read(Generation)
            j.read(DuckBook)?.let { book -> DuckForm.suggested(book.ducks).problem(book) }
            j["friends"].list(Friend)
        }
        for (name in listOf("config", "agents", "runs", "moves", "history", "log", "firmware", "ducks", "guests", "stop")) vary(fixtureJSON("$name.json"), ::kinds)
        fixture("chat-stream.ndjson").lines().mapNotNull(JSON::parse).forEach { line -> vary(line) { one -> one.read(Part)?.let { Part.add(it, listOf(Part.Text("a"))) } } }
    }

    /** What was kept on this phone may come from an older version, or be half written. */
    @Test fun whatWasKept() {
        val duck = Duck(About("a", "A", moves = listOf(Move("hop", "Hop"))))
        val kept = listOf(
            Dashboard.demo, Glance("Pond", birds = listOf(Glance.Bird(duck))), Catalog(listOf(Catalog.Entry(duck, listOf(Place("door", 1.0, 1.0)))), liked = listOf("sound:a")),
            DriveCombo("Hello", listOf("sit")), DrivePin(DrivePin.Kind.face, "f"),
        )
        for (one in kept) vary(one.json) { j ->
            Dashboard.read(j); Glance.read(j); Catalog.read(j)?.let { it.duck(null, null); it.light }; DriveCombo.read(j)?.all; DrivePin.read(j)
            val store = MemoryDefaults()
            for (key in listOf("drivePins", "driveCombos", "consent", "consentWanted")) store[key] = JSON.of(listOf(j)).line
            DriveShelf(store); Consent(store).run { wanted(); grants(Dashboard.demo) }
        }
        for (text in listOf("", "{", "null", "[]", "odd")) {
            val store = MemoryDefaults().also { s -> listOf("drivePins", "driveCombos", "consent").forEach { s[it] = text } }
            assertEquals(emptyList<DriveCombo>(), DriveShelf(store).combos)
            assertTrue(Consent(store).grants(Dashboard.demo).isEmpty())
        }
    }
}
