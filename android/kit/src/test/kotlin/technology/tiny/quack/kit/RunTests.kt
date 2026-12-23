package technology.tiny.quack.kit

import java.time.ZoneOffset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RunTests {
    @Test fun aWholeRun() {
        val d = read("run.json", RunDetail)
        assertTrue(d.run.source == "chat" && d.samples.size == 38 && d.video?.frames == 39 && d.sound?.heard == 3.7)
        assertTrue(d.sample(0.0)?.t == d.samples[0].t && d.sample(99.0)?.t == d.samples.last().t && d.sample(1.05)!!.t <= 1.05)
        // Twelve drive commands are one line, inside the combo that made them, which carries the agent's thought and result.
        assertEquals(listOf("Walk forward 1 s, look right, chirp", "Walk forward", "Look: yaw -35°", "Sound: chirp"), d.steps.map { it.text })
        assertTrue(d.steps[0].let { it.ok == true && it.thought.isNotEmpty() && it.result.isNotEmpty() && !it.isPart })
        assertTrue(d.steps[1].let { it.isPart && it.count > 8 && it.seconds > 0.8 })
        assertEquals(listOf("Speed", "Head", "Nearest thing", "Motor current"), d.charts.map { it.title })
        val duck = d.duck(3.0)
        assertTrue(duck.isReal && duck.live.joints?.size == 15 && duck.live.simPose?.size == 3)
        assertTrue(d.samples.any { it.image != null } && d.step(0.5)?.text == "Walk forward")
    }
    @Test fun walkingInWords() {
        assertEquals("Walk forward", RunStep.walk(listOf(1.0, 0.0, 0.0)))
        assertEquals("Walk forward, turn left", RunStep.walk(listOf(0.5, 0.0, 0.5)))
        assertEquals("Walk backward", RunStep.walk(listOf(-1.0, 0.1, 0.0)))
        assertEquals("Stand still", RunStep.walk(listOf(0.0, 0.0, 0.0)))
        assertEquals("Step right, turn right", RunStep.walk(listOf(0.0, -1.0, -1.0)))
    }
    @Test fun chartsStaySmallAndKeepTheirPeaks() {
        val thin = RunChart.thin((0..<5000).map { RunChart.Point(it.toDouble(), if (it == 3333) 9.0 else 0.0) })
        assertTrue(thin.size <= RunChart.most && thin.any { it.value == 9.0 } && thin == thin.sortedBy { it.t })
    }
    private fun runs(vararg list: Pair<String, Double>, count: Int): Runs = json(
        "count" to count,
        "runs" to list.map { (id, ts) -> json("id" to id, "ts" to ts, "task" to "walk to $id", "source" to if (id == "a") "chat" else "manual") },
    ).read(Runs)!!
    @Test fun pagesMerge() {
        var all = RunShelf.merge(emptyList(), runs("d" to 4.0, "c" to 3.0, count = 4), 0)
        all = RunShelf.merge(all, runs("c" to 3.0, "b" to 2.0, "a" to 1.0, count = 4), 2)
        assertEquals(listOf("d", "c", "b", "a"), all.map { it.id })
        // "c" was deleted elsewhere and "e" is new; older pages stay.
        all = RunShelf.merge(all, runs("e" to 5.0, "d" to 4.0, "b" to 2.0, count = 4), 0)
        assertEquals(listOf("e", "d", "b", "a"), all.map { it.id })
        assertEquals(listOf("e"), RunShelf.merge(all, runs("e" to 5.0, count = 1), 0).map { it.id })
    }
    @Test fun filtersAndDays() {
        val day = 86_400.0; val list = runs("a" to day * 3, "b" to day * 3 - 10, "c" to day, count = 3).runs
        assertEquals(listOf("a"), list.filter(RunShelf.Filter(source = "chat")::fits).map { it.id })
        assertEquals(listOf("b"), list.filter(RunShelf.Filter(text = "WALK b")::fits).map { it.id })
        assertEquals(listOf(listOf("a"), listOf("b"), listOf("c")), RunShelf.days(list, ZoneOffset.UTC).map { d -> d.runs.map { it.id } })
        assertTrue(RunShelf.Filter(source = "chat").isWide && !RunShelf.Filter(duck = "duck").isWide)
    }
    @Test fun datasetNames() {
        assertEquals("me/duck-runs", RunSync.Form(repo = " https://huggingface.co/datasets/me/duck-runs/ ").dataset)
        for (bad in listOf("duck", "me/", "me/a..b", "me/a--b", "me/x y", "me/a.", "me/a.git", "me/a-", "")) assertNull(bad, RunSync.Form(repo = bad).dataset)
        val form = RunSync.Form(repo = "me/a", token = " hf_abc123 ")
        assertEquals("hf_abc123", form.key)
        assertFalse("a token is never printed", "abc" in form.toString())
        assertNull(form.copy(token = "hf_").key)
    }
    @Test fun aLateAnswerForAnotherFilterIsDropped() = alone {
        // The dashboard needs long for the first list; meanwhile the person chose another duck.
        val (api, _) = movesBoard { r ->
            val duck = r.url.queryParameter("duck")
            delay(if (duck.isNullOrEmpty()) 200 else 10)
            200 to json("count" to 1, "runs" to listOf(json("id" to "of $duck", "ts" to 1))).line
        }
        val shelf = RunShelf(api)
        val slow = begin({}) { shelf.refresh() }
        shelf.choose(RunShelf.Filter(duck = "b"))
        slow.join()
        assertEquals(listOf("of b"), shelf.runs.map { it.id })
        assertFalse(shelf.loading)
    }

    /** Real answers with one value after the other missing, empty, huge or of another kind. */
    @Test fun oddRecordings() {
        val whole = fixtureJSON("run.json").fields!!.toMutableMap()
        // Three moments of it say as much as all of them, and are tried in a fraction of the time.
        for (key in listOf("frames", "events")) whole[key] = JSON.Arr(whole[key]!!.array!!.take(3))
        var tried = 0
        vary(JSON.Obj(whole)) { one ->
            val run = one.read(RunDetail) ?: return@vary
            for (t in listOf(-1.0, 0.0, run.seconds / 2, run.seconds, 1e300)) {
                run.duck(t); run.step(t)
                for (chart in run.charts) for (line in chart.lines) chart.value(line, t)
            }
            tried += 1
        }
        assertTrue("$tried", tried > 1000)
        vary(JSON.parse(RehearsalTests.answer(ok = true, frames = 3))!!) { one ->
            val p = one.read(Practice) ?: return@vary
            for (t in listOf(-1.0, 0.0, p.length, 1e300)) p.duck(t)
            p.facts
        }
    }
    private val odd = listOf(null, true, -1, 0, 1e10, 1e19, -1e300, "", "odd", emptyList<Int>(), listOf(1), listOf("odd"), emptyMap<String, Int>()).map(JSON::of)
    /** Calls `use` with every variation of `json`. Of a list only the first and the last items change. */
    private fun vary(json: JSON, use: (JSON) -> Unit) {
        odd.forEach(use)
        json.fields?.let { all ->
            for ((key, value) in all) { use(JSON.Obj(all - key)); vary(value) { use(JSON.Obj(all + (key to it))) } }
        }
        json.array?.let { all ->
            for (i in setOf(0, 1, all.lastIndex).filter { it in all.indices }) {
                use(JSON.Arr(all.filterIndexed { at, _ -> at != i })); use(JSON.Arr(all + all[i]))
                vary(all[i]) { one -> use(JSON.Arr(all.mapIndexed { at, old -> if (at == i) one else old })) }
            }
        }
    }

    @Test fun chartsStandBetweenRoundNumbers() {
        assertEquals(listOf(0.0, 0.1, 0.2, 0.3), RunChart.Scale(listOf(0.02, 0.29)).ticks)
        assertEquals(listOf(-20.0, 0.0, 20.0, 40.0), RunChart.Scale(listOf(-12.0, 31.0)).ticks)
        assertEquals(0.5, RunChart.Scale(listOf(-10.0, 10.0)).part(0.0), 1e-9)
        // A value that never changes is a line in the middle, not at an edge; and nothing at all is no crash.
        assertTrue(RunChart.Scale(listOf(3.0, 3.0)).run { part(3.0) in 0.2..0.8 })
        assertTrue(RunChart.Scale(emptyList()).ticks.size > 1)
        assertEquals(listOf(0.0, 1.0), RunChart.Scale.ticks(0.0, 0.0, 5))
        for (most in listOf(0.1, 3.0, 47.0, 119.0, 3600.0)) assertTrue(RunChart.Scale.ticks(0.0, most, 5).run { size in 3..7 && first() == 0.0 && last() >= most })
    }
}

/** Against the real local dashboard with a simulated duck. */
class RunLiveTests {
    private val api by lazy { API(localDashboard()) }
    private suspend fun CoroutineScope.connected(body: suspend (Flock) -> Unit) {
        val flock = Flock(api, this)
        flock.start()
        until("the link is open", now = { flock.connection }) { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
        try { flock.rested(flock.about[0].id); body(flock) } finally { flock.stop() }
    }
    private suspend fun eventually(seconds: Double, what: String, met: suspend () -> Boolean) {
        val limit = Clock.now() + seconds
        while (!met()) { if (Clock.now() > limit) throw AssertionError("Too late: $what"); delay(200) }
    }

    @Test fun aRunFromCommandToExport() = alone {
        connected { flock ->
            val id = flock.about[0].id
            // Every test shares this duck. A command joins a run that is still open, so the one before has to end first.
            eventually(60.0, "the end of the run before") { id !in api.runs().active }
            val before = api.runs().runs.map { it.id }.toSet()
            suspend fun mine() = api.runs().runs.firstOrNull { it.id !in before && it.duck == id }
            flock.send("head", mapOf("yaw" to 20, "pitch" to 0, "roll" to 0, "neck" to 0))
            eventually(20.0, "a run with frames") { (mine()?.frames ?: 0) >= 5 }
            val key = mine()!!.id
            flock.halt()
            val shelf = RunShelf(api)
            // A run ends a few seconds after its last command.
            eventually(60.0, "the end of the run") {
                shelf.refresh()
                shelf.runs.any { it.id == key && it.seconds > 0 } && id !in shelf.info!!.active
            }
            assertTrue(shelf.trouble == null && shelf.info!!.enabled && shelf.info!!.free > 0)
            val run = shelf.runs.first { it.id == key }
            assertTrue(run.duck == id && run.mode == "sim" && shelf.days().isNotEmpty())

            val detail = api.detail(run = run.id)
            assertTrue(detail.samples.size > 3 && detail.samples[0].joints?.size == 15 && detail.steps.any { it.action == "head" })
            assertTrue(detail.duck(0.3).live.joints != null)

            val rated = api.review(run.id, task = "Look left", outcome = "partial", note = "From the phone's test")
            assertTrue(rated.outcome == "partial" && rated.note == "From the phone's test")
            shelf.put(rated)
            shelf.choose(RunShelf.Filter(outcome = "partial"))
            assertTrue(run.id in shelf.runs.map { it.id })
            shelf.choose(RunShelf.Filter(outcome = "failure"))
            assertTrue(run.id !in shelf.runs.map { it.id })
            shelf.choose(RunShelf.Filter(source = run.source, text = "look left"))
            assertTrue(run.id in shelf.shown.map { it.id })

            var seen = 0L
            val zip = api.save("/api/runs/export", mapOf("id" to run.id), name = "one/run.zip") { so, _ -> seen = so }
            assertTrue(zip.name == "one-run.zip" && zip.length() == seen && zip.readBytes().take(2) == "PK".encodeToByteArray().toList())
            val all = api.save("/api/runs/export", mapOf("duck" to id, "outcome" to "partial"), name = "some.zip")
            assertTrue(all.length() > 200)
            API.tidy()
            assertFalse(zip.exists())
            // A video nobody recorded is an error, not an empty file.
            assertTrue(failure { api.save("/api/runs/${run.id}/video", name = "none.mp4") } is QuackError)
            // Nor is there a picture of a simulated duck.
            assertTrue(failure { api.picture(run = run.id, 0) } is QuackError)

            shelf.choose(RunShelf.Filter())
            shelf.set(camera = false)
            shelf.refresh()
            assertTrue(!shelf.info!!.camera && shelf.info!!.enabled)
            shelf.set(camera = true)

            shelf.delete(run.id)
            shelf.refresh()
            assertTrue(run.id !in shelf.runs.map { it.id })
            assertTrue(failure { api.detail(run = run.id) } is QuackError)
        }
    }
    /** Only looks: a sync sends to Hugging Face, and a test never does. */
    @Test fun syncProgressCanBeRead() = alone {
        val now = api.syncProgress()
        assertTrue(!now.running && now.part == 0.0)
        assertTrue(failure { api.sync(RunSync.Form(repo = "not a name"), count = 1) } is QuackError)
        // The dashboard reads the form before it does anything, so a wrong count shows that every field arrives as it wants it.
        assertTrue(failure { api.sync(RunSync.Form(repo = "me/none", token = "hf_x"), count = 987_654) } is QuackError.Refused)
    }
}
