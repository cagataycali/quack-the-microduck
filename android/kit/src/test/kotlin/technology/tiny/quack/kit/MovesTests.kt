package technology.tiny.quack.kit

import java.io.File
import java.util.Collections.nCopies
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

fun movesPolicy(id: String = "ada/one#policy.onnx", sha: String = "v1", seconds: Double? = 2.0, seated: Boolean = false, problem: String = "") =
    Policy(id, sha, "one", "One", author = "ada", seconds = seconds, seated = seated, command = listOf(0.5, 0.0, 0.0), problem = problem)
fun movesDuck(id: String = "a", real: Boolean = false, moves: List<Move> = emptyList(), change: Live.() -> Live = { this }): Duck {
    val live = Live(online = true, control = Control(armed = true), seat = false)
    return Duck(About(id, id.uppercase(), mode = if (real) Mode.robot else Mode.sim, allowMotion = true, moves = moves), live.change())
}
val movesOne = Move("one", "One", source = "ada/one#policy.onnx@v1")
private fun Live.with(change: Control.() -> Control) = copy(control = control.change())

class MovesCheckTests {
    @Test fun whoCanLearn() {
        assertEquals(MoveLesson.Ready, MoveLesson(movesDuck()))
        assertEquals(MoveLesson.Offline("Offline"), MoveLesson(movesDuck { copy(online = false) }))
        assertEquals("No answer", MoveLesson(movesDuck { copy(online = false, error = "No answer") }).reason)
        assertEquals(MoveLesson.Asleep("Not started"), MoveLesson(movesDuck(real = true) { with { copy(blocked = "Not started") }.copy(readiness = Readiness(enabled = false)) }))
        assertEquals(MoveLesson.Down("It has fallen over"), MoveLesson(movesDuck(real = true) { with { copy(blocked = "It has fallen over") }.copy(safety = Safety(fallen = true)) }))
        assertEquals(MoveLesson.Blocked("Hot"), MoveLesson(movesDuck(real = true) { with { copy(blocked = "Hot") } }))
        assertEquals(MoveLesson.Playing, MoveLesson(movesDuck(real = true) { copy(games = listOf(GameName.ball)) }))
        assertEquals(MoveLesson.Busy("One"), MoveLesson(movesDuck { with { copy(effect = "one") } }))
        assertEquals("learning needs no controls", MoveLesson.Ready, MoveLesson(movesDuck(real = true) { with { copy(armed = false, busy = true) } }))
    }
    @Test fun whoCanRun() {
        assertEquals(MoveCheck.Unknown, MoveCheck(movesDuck(), null, false))
        assertEquals(MoveCheck.Go, MoveCheck(movesDuck(), movesOne, false))
        assertEquals(MoveCheck.Go, MoveCheck(movesDuck(), movesOne, null))
        assertEquals(MoveCheck.Stand, MoveCheck(movesDuck { copy(seat = true) }, movesOne, false))
        assertEquals("the dashboard decides", MoveCheck.Go, MoveCheck(movesDuck { copy(seat = true) }, movesOne, null))
        assertEquals(MoveCheck.Sit, MoveCheck(movesDuck(), movesOne, true))
        assertFalse(MoveCheck(movesDuck { copy(seat = null) }, movesOne, true).canRun)
        assertEquals(MoveCheck.Enable, MoveCheck(movesDuck { with { copy(armed = false) } }, movesOne, false))
        assertEquals(MoveCheck.Blocked("Playing a game"), MoveCheck(movesDuck { copy(games = listOf(GameName.solo)) }, movesOne, false))
        assertEquals(MoveCheck.Go, MoveCheck(movesDuck { copy(games = listOf(GameName.ball)) }, movesOne, false))
        val fell = movesOne.copy(trusted = false)
        assertEquals("a simulated duck may fall", MoveCheck.Go, MoveCheck(movesDuck(), fell, false))
        assertEquals(MoveCheck.Ask, MoveCheck(movesDuck(real = true), fell, false))
        assertEquals(MoveCheck.Go, MoveCheck(movesDuck(real = true), movesOne, false))
    }
    @Test fun knownMovesOfSeveralDucks() {
        val two = Move("two", "Two")
        val all = KnownMove.all(listOf(movesDuck("a", moves = listOf(two, movesOne)), movesDuck("b", moves = listOf(movesOne.copy(trusted = false)))).map { it.about })
        assertEquals(listOf("two", "one"), all.map { it.id })
        assertTrue(all[1].versions.size == 2 && !all[1].trusted && all[0].trusted)
        assertTrue(movesOne.origin == Origin("ada/one#policy.onnx", "v1") && two.origin == null)
        assertTrue(GalleryMove(movesOne)?.repo == "ada/one" && GalleryMove(two) == null)
    }
    @Test fun facts() {
        assertEquals(listOf("2.8\u00A0s", "moves 35\u00A0cm", "3\u00A0cm off the floor").joinToString(MoveFacts.dot), Move("x", "X", seconds = 2.84, travel = 0.35, height = 0.031).facts)
        assertEquals("0.5\u00A0s", Move("x", "X", seconds = 0.5, travel = 0.049, height = 0.004).facts)
        assertEquals(listOf("moves 1.2\u00A0m"), MoveFacts.effect(1.24, 0.0))
    }
}

class RehearsalTests {
    @Test fun replay() {
        val p = JSON.parse(answer(ok = true))!!.read(Practice)!!
        assertTrue("a broken frame is left out", p.frames.size == 101 && p.length == 2.0)
        for (time in listOf(-1.0, 0.0, 1.234, 99.0)) {
            val live = p.duck(time)!!.live
            assertTrue(live.joints?.size == 15 && live.simPose == listOf(0.1, 0.2, 0.0) && live.simBody == listOf(0.03, 1.0, 0.0, 0.0, 0.0))
        }
        val bare = json("ok" to false).read(Practice)!!
        assertTrue(bare.length == 0.0 && bare.duck(0.0) == null)
    }
    companion object {
        fun answer(ok: Boolean, frames: Int = 101): String {
            val frame = "[0.1,0.2,0.03,1,0,0,0" + ",0.5".repeat(15) + "]"
            return """{"name":"one","seconds":2,"ok":$ok,"travel":0.35,"height":0.03,"text":"${if (ok) "It stayed up." else "It fell over."}","hz":50,
                "frames":[${nCopies(frames, frame).joinToString(",")},[1,2]]}"""
        }
    }
}

class TrainerTests {
    private suspend fun CoroutineScope.flock(vararg ducks: Duck, reply: MovesReply): Pair<Flock, MovesBoard> {
        val (api, transport) = movesBoard(reply)
        transport.ducks = ducks.toList()
        val flock = Flock(api, this)
        flock.start()
        until("the link is open", now = { flock.connection }) { flock.about.size == ducks.size && flock.connection == Flock.Connection.open }
        return flock to transport
    }
    private suspend fun settle(trainer: MoveTrainer) = until("the trainer is done", now = { trainer.phase }) { !trainer.busy }
    private fun URLRequest.isRehearsal() = url.encodedPath.endsWith("rehearse")
    private fun URLRequest.said() = JSON.parse(body!!)!!
    private val taught = """{"results":[{"id":"a","name":"A","ok":true,"text":"A learned one."},{"id":"b","name":"B","ok":false,"text":"Wait for the duck to be idle"}],"names":{"a":"one"},"message":"x"}"""

    @Test fun rehearsesFirstThenTeaches() = alone {
        val (flock, transport) = flock(movesDuck("a", real = true), movesDuck("b")) { 200 to if (it.isRehearsal()) RehearsalTests.answer(ok = true) else taught }
        val trainer = MoveTrainer(movesPolicy(), flock)
        var told = emptyList<Outcome>()
        trainer.onDone = { told = trainer.results }
        trainer.teach(listOf("a", "b"))
        assertTrue(trainer.busy)
        trainer.teach(listOf("a"))
        settle(trainer)
        assertEquals(listOf("/api/moves/rehearse", "/api/moves"), transport.paths)
        assertEquals("frames=true", transport.asked[0].url.query)
        assertTrue(trainer.results.map { it.ok } == listOf(true, false) && told == trainer.results && trainer.practice?.ok == true)
        val body = transport.asked[1].said()
        assertTrue(body["ducks"].strings == listOf("a", "b") && body["anyway"].bool == false && body["sha"].string == "v1")
    }
    @Test fun aFallNeedsAYesForARealDuck() = alone {
        val (flock, transport) = flock(movesDuck("a", real = true), movesDuck("b")) { 200 to if (it.isRehearsal()) RehearsalTests.answer(ok = false) else taught }
        val trainer = MoveTrainer(movesPolicy(), flock)
        trainer.teach(listOf("a"))
        settle(trainer)
        assertTrue(trainer.phase == MoveTrainer.Phase.Asking(listOf("a")) && transport.asked.size == 1)
        trainer.cancel()
        assertEquals(MoveTrainer.Phase.Idle, trainer.phase)
        trainer.teachAnyway(emptyList())
        assertEquals(MoveTrainer.Phase.Idle, trainer.phase)
        trainer.teach(listOf("a"))
        settle(trainer)
        trainer.teachAnyway(listOf("a"))
        assertTrue(trainer.isTeaching)
        settle(trainer)
        assertEquals(2, transport.asked.size)
        assertEquals(true, transport.asked[1].said()["anyway"].bool)
        // A simulated duck may fall as often as it likes.
        trainer.teach(listOf("b"))
        settle(trainer)
        assertTrue(transport.asked.size == 3 && trainer.phase == MoveTrainer.Phase.Idle)
    }
    @Test fun stoppingTheWaitEndsItQuietly() = alone {
        val (flock, transport) = flock(movesDuck("a")) { awaitCancellation() }
        val trainer = MoveTrainer(movesPolicy(), flock)
        var ended = 0
        trainer.onDone = { ended += 1 }
        trainer.teach(listOf("a"))
        until("the rehearsal is asked for") { transport.asked.isNotEmpty() }
        trainer.cancel()
        assertTrue("whoever kept the phone awake for it must hear of it", trainer.phase == MoveTrainer.Phase.Idle && ended == 1)
        // Another one starts at once and is not disturbed by the end of the first.
        trainer.rehearse()
        until("the second one is asked for") { transport.asked.size == 2 }
        assertTrue(trainer.trouble == null && ended == 1 && trainer.busy)
        trainer.cancel(); trainer.cancel()
        assertEquals(2, ended)
    }
    @Test fun saysWhyItFailed() = alone {
        val (flock, _) = flock(movesDuck("a")) { 409 to """{"detail":"Cannot reach Hugging Face from this server"}""" }
        val trainer = MoveTrainer(movesPolicy(), flock)
        trainer.rehearse()
        settle(trainer)
        assertTrue(trainer.trouble == "Cannot reach Hugging Face from this server" && trainer.practice == null)
    }
    @Test fun aLostAnswerIsLookedUpOnTheDucks() = alone {
        val (flock, transport) = flock(movesDuck("a"), movesDuck("b")) { if (it.isRehearsal()) 200 to RehearsalTests.answer(ok = true) else throw QuackError.Unreachable }
        val trainer = MoveTrainer(movesPolicy(), flock)
        trainer.patience = 2
        trainer.teach(listOf("a", "b"))
        until("it looks at the ducks", now = { trainer.phase }) { trainer.phase is MoveTrainer.Phase.Checking }
        transport.ducks = listOf(movesDuck("a", moves = listOf(movesOne)), movesDuck("b"))
        settle(trainer)
        assertEquals(listOf(true, false), trainer.results.map { it.ok })
    }
    @Test fun optionsMakeAnotherRehearsal() = alone {
        val (flock, transport) = flock(movesDuck("a")) { 200 to RehearsalTests.answer(ok = true) }
        val trainer = MoveTrainer(movesPolicy(seconds = null), flock)
        assertNull("the dashboard chooses", trainer.lesson().seconds)
        trainer.rehearse()
        settle(trainer)
        trainer.options = trainer.options.copy(seconds = 6.0)
        assertNull(trainer.practice)
        trainer.rehearse()
        settle(trainer)
        val body = transport.asked[1].said()
        assertTrue(body["seconds"].double == 6.0 && body["command"].doubles == listOf(0.5, 0.0, 0.0))
    }
    @Test fun aGoodRehearsalNeedsNoAnyway() = alone {
        val (flock, transport) = flock(movesDuck("a", real = true)) { 200 to RehearsalTests.answer(ok = true) }
        val trainer = MoveTrainer(movesPolicy(), flock)
        trainer.teachAnyway(listOf("a"))
        assertTrue("nobody was warned yet", !trainer.busy && transport.asked.isEmpty())
        assertEquals(flock.targets.map { it.id }, flock.chosen.map { it.id })
    }
    @Test fun versions() = alone {
        val (flock, _) = flock { 200 to "{}" }
        val trainer = MoveTrainer(movesPolicy(sha = "v2"), flock); val old = movesDuck(moves = listOf(movesOne)).about
        assertTrue(trainer.known(old) == null && trainer.outdated(old) && !trainer.outdated(movesDuck().about))
        assertEquals(movesOne, MoveTrainer(movesPolicy(), flock).known(old))
    }
}

class MovesLibraryTests {
    private fun CoroutineScope.open(place: File = movesFolder(), reply: MovesReply): Pair<MovesLibrary, MovesBoard> {
        val (api, transport) = movesBoard(reply)
        return MovesLibrary(Flock(api, this), GalleryShelf(api.dashboard, place), MemoryDefaults()) to transport
    }
    private val answers: MovesReply = { r ->
        200 to when (r.url.encodedPath) {
            "/api/moves/gallery" -> movesGalleryAnswer
            "/api/moves/previews" -> movesClipsAnswer
            else -> """{"more":${r.url.queryParameter("skip") != "2"},"moves":[
                {"id":"ada/microduck-first-one#policy.onnx","sha":"1","label":"First one","seated":false},
                {"id":"zoe/only-found-by-search#policy.onnx","sha":"2","label":"Search","seated":true,"problem":""}]}"""
        }
    }
    @Test fun opensFromTheShelfForADay() = alone {
        val place = movesFolder()
        val (first, asked) = open(place, answers)
        first.open()
        assertTrue(first.shown.size == 3 && first.events == listOf("some-event") && asked.asked.size == 2)
        val (second, quiet) = open(place) { throw QuackError.Unreachable }
        second.open()
        assertTrue("younger than a day", second.shown.size == 3 && quiet.asked.isEmpty())
        second.refresh()
        assertTrue("an old gallery is better than none", second.shown.size == 3 && second.trouble != null)
    }
    @Test fun searchesTheHubAfterAPause() = alone {
        val (library, transport) = open(reply = answers)
        library.open()
        library.filter = library.filter.copy(text = "fir")
        library.filter = library.filter.copy(text = "first")
        assertTrue(library.shown.map { it.owner } == listOf("ada") && library.hub.loading)
        until("the search has ended", now = { library.hub }) { !library.hub.loading }
        assertEquals("without what the gallery shows", listOf("zoe"), library.found.map { it.owner })
        assertTrue(library.found[0].clip != null && library.found[0].seated == true)
        assertEquals(1, transport.paths.count { it == "/api/moves" })
        library.filter = library.filter.copy(text = "")
        assertTrue(library.found.isEmpty() && library.shown.size == 3)
    }
    @Test fun looksForSittingMovesPageByPage() = alone {
        val (library, transport) = open(reply = answers)
        library.open()
        library.filter = library.filter.copy(seated = true)
        assertTrue(library.shown.isEmpty())
        library.lookFurther()
        assertTrue(library.sitting.map { it.owner } == listOf("zoe") && library.further.rows.size == 2 && library.further.more)
        library.lookFurther()
        assertTrue("the same rows are not counted twice", library.further.rows.size == 2 && !library.further.more)
        assertEquals("2", transport.asked.last().url.queryParameter("skip"))
    }
    @Test fun remembersBookmarks() = alone {
        val (library, _) = open(reply = answers)
        library.open()
        library.toggleSaved("bo/Microduck_second")
        library.filter = library.filter.copy(saved = true)
        assertEquals(listOf("bo"), library.shown.map { it.owner })
        library.toggleSaved("bo/Microduck_second")
        assertTrue(library.shown.isEmpty())
    }
}

/** Against the real local dashboard with a simulated duck; the dashboard reads the public Hub. */
class MovesLiveTests {
    private val api by lazy { API(localDashboard()) }
    private suspend fun CoroutineScope.connected(body: suspend (Flock, String) -> Unit) {
        val flock = Flock(api, this)
        flock.start()
        until("the link is open", now = { flock.connection }) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
        val id = flock.about[0].id
        try { flock.rested(id); body(flock, id) } finally { flock.stop() }
    }

    @Test fun theWholeGallery() = alone {
        val start = Clock.now()
        val g = api.library()
        assertTrue(g.moves.size > 100 && g.clips.size > g.moves.size && Clock.now() - start < 20)
        assertTrue(g.moves.count { it.clip != null } > g.moves.size / 2)
        // What the phone keeps is the same again.
        assertEquals(g.copy(fetched = g.fetched.truncatedTo(java.time.temporal.ChronoUnit.MILLIS)), JSON.parse(g.json.line)!!.read(Gallery))
    }
    @Test fun learnRunForget() = alone(300.0) {
        connected { flock, id ->
            val before = flock.duck(id)!!.moves
            val problem = runCatching { learnAndRun(id, flock) }.exceptionOrNull()
            // Whatever happened, the duck is left as it was.
            flock.halt(listOf(id))
            flock.nextState()
            for (new in flock.duck(id)!!.moves - before.toSet()) assertTrue("forgot" in api.forget(new.name, id))
            problem?.let { throw it }
        }
    }
    /** What the screens say about refusals comes from the server, so its words and codes must keep arriving. */
    @Test fun refusals() = alone {
        assertTrue(failure { api.searchMoves("nobody-at-all-1/no-such-thing") } is QuackError)
        assertTrue(api.searchMoves("qqzzxxqqzzxx").moves.isEmpty())
        assertTrue(failure { api.forget("no-such-move", "duck") } is QuackError)
        val official = api.searchMoves(Hub.official).moves
        assertTrue(official.all { it.official } && official.any { it.problem.isNotEmpty() } && official.any { it.endless })
        // One duck's trouble is an outcome, not an error of the whole request.
        val impossible = official.first { it.problem.isNotEmpty() }
        val answer = api.teach(API.Lesson(impossible, listOf("duck")))
        assertTrue(answer.names.isEmpty() && answer.results.first().let { !it.ok && it.text.isNotEmpty() })
        assertTrue(failure { api.practise(API.Lesson(impossible)) } is QuackError)
    }
    @Test fun endlessMovesTakeTheirLengthFromThePerson() = alone(200.0) {
        val flock = Flock(api, this)
        val policy = api.searchMoves(Hub.official).moves.first { it.endless }
        val trainer = MoveTrainer(policy, flock)
        trainer.options = MoveOptions(1.5, listOf(0.2, 0.0, 0.0))
        trainer.rehearse()
        until("the rehearsal has ended", 150.0, { trainer.phase }) { !trainer.busy }
        val practice = trainer.practice
        assertNotNull(trainer.trouble, practice)
        assertTrue(practice!!.seconds == 1.5 && practice.length > 1.5)
    }
    @Test fun aSittingDuckStandsUpFirst() = alone {
        connected { flock, id ->
            until("the duck knows a move", 30.0) { flock.duck(id)!!.moves.isNotEmpty() }
            val move = flock.duck(id)!!.moves.first()
            fun check() = MoveCheck(flock.duck(id)!!, move, false)
            suspend fun seat(name: String, down: Boolean) {
                flock.send("seat", mapOf("name" to name), listOf(id))
                until("it is done with: $name", now = { flock.duck(id)?.live?.control }) { flock.duck(id)!!.let { it.seat == down && it.ready } }
            }
            seat("sit", true)
            assertEquals(MoveCheck.Stand, check())
            assertTrue(failure { flock.send("move", mapOf("name" to move.name), listOf(id)) } is QuackError)
            seat("stand", false)
            assertEquals(MoveCheck.Go, check())
            flock.halt(listOf(id), release = true)
            until("motion is off") { flock.duck(id)?.live?.control?.paused == true }
            assertEquals(MoveCheck.Enable, check())
            flock.enable(ids = listOf(id))
            assertTrue(flock.duck(id)!!.ready)
        }
    }
    private suspend fun learnAndRun(id: String, flock: Flock) {
        val library = MovesLibrary(flock, GalleryShelf(api.dashboard, movesFolder()), MemoryDefaults())
        // Any short move by somebody else that the duck does not know yet.
        val policy = api.searchMoves().moves.first { p ->
            !p.official && p.problem.isEmpty() && !p.seated && (p.seconds ?: 99.0) < 4 && flock.duck(id)!!.moves.none { it.source == p.source }
        }
        assertTrue(library.policies(policy.repo).any { it.source == policy.source })
        val trainer = library.trainer(policy)
        trainer.teach(listOf(id))
        until("the lesson has ended", 200.0, { trainer.phase }) { !trainer.busy }
        assertTrue(trainer.trouble ?: trainer.results.firstOrNull()?.text ?: "", trainer.trouble == null && trainer.results.first().ok)
        assertTrue(trainer.practice!!.frames.size > 50 && abs(trainer.practice!!.length - trainer.practice!!.seconds) < 5)
        until("the duck says that it knows it", now = { flock.duck(id)?.moves }) { trainer.known(flock.duck(id)!!.about) != null }
        val move = trainer.known(flock.duck(id)!!.about)!!
        flock.rested(id)
        assertEquals(MoveCheck.Go, MoveCheck(flock.duck(id)!!, move, policy.seated))
        flock.send("move", mapOf("name" to move.name), listOf(id))
        flock.nextState()
        assertEquals(move.name, flock.duck(id)!!.live.control.effect)
    }
}
