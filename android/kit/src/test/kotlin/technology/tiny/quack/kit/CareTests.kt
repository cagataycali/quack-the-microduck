package technology.tiny.quack.kit

import java.time.Instant
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The robot's answers as `tests/robot_answers.py` has them, one per call. */
private fun answers(): JSON = fixtureJSON("care.json")

class CareTests {
    /** Numbers and dates follow the region. */
    @Before fun aKnownRegion() { Locale.setDefault(Locale.US); CareWords.hours24 = null }

    @Test fun health() {
        val h = CareHealth.read(answers()["robot.health"])
        assertTrue(h.healthy == true && !h.degraded && h.percent == 78.0 && h.volts == 7.9 && h.hottest == "left_knee" && h.hottestC == 41.0)
        assertTrue(h.busText == "All motors answer" && h.balance == null && h.late == 2 && CareFact("Last tick", "6 ms ago") in h.more)
        val ill = CareHealth.read(json("healthy" to false, "reason" to "hot", "bus" to mapOf("missing" to listOf(23, 24)), "imu" to mapOf("ready" to false), "cpu_throttle" to mapOf("level" to 2, "khz" to 1_200_000)))
        assertTrue(ill.busText == "No answer from motor 23, 24" && ill.balance == "Warming up" && ill.slowed == 2 && ill.gigahertz == 1.2 && ill.percent == null)
    }
    @Test fun life() {
        val l = CareLife.read(answers()["robot.vetbook"])
        assertTrue(l.falls == 14 && l.distance == 1830.5 && l.motors.size == 15 && l.diary.first().text == "New left foot")
        assertTrue(l.motors.first { it.id == 23 }.cutouts == 1 && l.motors[0].joint == "Left hip yaw" && l.motors[0].turns.toInt() == 639)
        assertEquals(listOf("Walking", "Standing", "Sitting", "Held", "Fallen"), l.time.map { it.name })
        assertTrue(CareFact("Top speed", "0.31 m/s") in l.records && CareFact("Skills", "Kick 33×") in l.facts)
        assertEquals(3.0, CareLife.read(json("life" to mapOf("powered_s" to 3), "motors" to emptyList<Int>(), "events" to emptyList<Int>())).awake, 0.0)
    }
    @Test fun software() {
        val a = answers()
        assertEquals("Robot software", CareProgram.list(a["update.status"]).first().name)
        val offer = CareOffer.read(a["update.check"])
        assertTrue(offer.state == CareOffer.State.ready && offer.version == "1.5.0" && offer.notes == "Better walking")
        assertEquals("1.4.0", CareRelease.list(a["update.listInstalled"]).first { it.active }.id)
        val log = CareAttempt.list(a["update.log"])
        assertTrue(log[0].worked && log[1].result == "Went back" && log[1].reason == "robotd did not start" && log[1].run == null)
        assertTrue(CareAttempt.transcript(a["update.show"]).first().startsWith("began  component: daemon"))
        val os = CareSystem.read(a["os.status"])
        assertTrue(os.ready?.version == "1.2" && os.copy == "A" && os.other?.good == true && os.others.size == 2 && os.auto == true && !os.isBusy)
        assertEquals(10.0, CareProgress.of("daemon", json("progress" to mapOf("daemon" to mapOf("phase" to "checking", "percent" to 10))))?.percent)
        assertNull(CareProgress.of("daemon", json("progress" to emptyMap<String, Any>())))
        val set = CareEdition.read(a["policy.check"])
        assertTrue(!set.isNewest && set.suggested == "v4")
        assertEquals(listOf("Map"), CareUnit.list(a["system.services"]).filter { it.isBad }.map { it.role })
    }
    @Test fun links() {
        val a = answers()
        val net = CareNet.read(a["net.status"])
        assertTrue(net.ssid == "Pond" && net.ip4 == "192.168.10.148" && net.joining.isEmpty())
        assertTrue(CareNetwork.list(a["net.scan"]).map { it.ssid } == listOf("Pond", "Garden") && CareNetwork.list(a["net.scan"])[1].open)
        assertTrue(CareAccount.read(a["account.status"]).name == "duckowner" && !CareAccount.read(a["account.status"]).expired)
        val login = CareAccount.Login.read(a["account.login"])
        assertTrue(login?.code == "ABCD-1234" && login.place == "huggingface.co/device" && login.page?.query == "user_code=ABCD-1234")
        // A page that is not encrypted is never opened.
        assertNull(CareAccount.Login.read(json("user_code" to "A", "verification_uri" to "http://example.com"))!!.page)
        assertEquals("Connected · Battery medium", CarePad.list(a["pad.status"]["pads"]).first().status)
        assertEquals("no such skill", CareBinding.list(a["pad.bindings"])[2].error)
        assertEquals(120_000.0, CarePhoto.list(a["photo.list"]).first().bytes, 0.0)
        assertEquals(listOf(CareFact("Text", "Walk")), CareTag.read(a["nfc.read"], mapOf("walk_mode" to "Walk")).facts)
        val policies = CarePolicies.read(a["robot.policies"])
        assertTrue(!policies.roller && policies.slots.map { it.name } == listOf("Walking", "Standing", "Sitting and standing up", "Picking something up"))
        assertTrue(policies.slots[1].overridden && policies.slots[1].file == "calm.onnx" && !policies.slots[3].isOn)
        assertEquals(listOf("hop", "missing"), CareSkill.list(a["robot.skills"]).map { it.id })
    }
    /** A newer firmware may answer anything. Nothing may crash and nothing may be made up. */
    @Test fun strangeAnswers() {
        for (one in listOf(null, emptyList<Int>(), emptyMap<String, Any>(), "text", 3,
            mapOf("slots" to "no", "motors" to listOf(3), "pads" to listOf(mapOf("name" to 3)), "networks" to listOf(1), "life" to 2, "events" to listOf(listOf(emptyMap<String, Any>()))),
            listOf(mapOf("unit" to 1), mapOf("component" to null)))) {
            val j = JSON.of(one)
            CareHealth.read(j); CareLife.read(j); CarePolicies.read(j); CareEdition.read(j); CareOffer.read(j); CareSystem.read(j); CareNet.read(j); CareAccount.read(j)
            CareTag.read(j, emptyMap()); CareAttempt.transcript(j); CareAttempt.list(j); CareNetwork.list(j); CareBinding.list(j); CareRelease.list(j); CareFact.all(j)
            assertTrue(CareProgram.list(j).isEmpty() && CareUnit.list(j).isEmpty() && CarePad.list(j).isEmpty() && CareSkill.list(j).isEmpty() && CarePhoto.list(j).isEmpty())
        }
    }

    private fun duck(mode: Mode = Mode.robot, change: (Live) -> Live = { it }): Duck =
        Duck(About("duck", "Duck", mode = mode, allowMotion = true), change(Live(online = true, readiness = Readiness(homed = true, enabled = true), control = Control())))

    @Test fun adviceStaysQuietWhenAllIsWell() {
        val r = CareAdvice.Reading(health = CareHealth.read(answers()["robot.health"]))
        assertTrue(CareAdvice.list(duck(), r).isEmpty() && CareAdvice.list(duck(Mode.sim)).isEmpty())
    }
    @Test fun adviceNamesTheWorstFirst() {
        val a = answers()
        val r = CareAdvice.Reading(
            system = CareSystem.read(a["os.status"]), units = CareUnit.list(a["system.services"]),
            health = CareHealth.read(json("healthy" to true, "battery" to mapOf("percent" to 9))),
        )
        val list = CareAdvice.list(duck(), r)
        assertTrue(list.map { it.id } == listOf("battery", "services", "system") && list[0].level == CareAdvice.Level.urgent)
        val fallen = Safety(fallen = true)
        assertEquals(CareAdvice.Deed.GetUp, CareAdvice.list(duck { it.copy(safety = fallen) }, r).first().deed)
        // A duck that lies down on purpose, in a move, has not fallen.
        assertFalse(CareAdvice.list(duck { it.copy(safety = fallen, control = it.control.copy(effect = "roll")) }, r).any { it.id == "fallen" })
        assertEquals(listOf("Waiting for the robot"), CareAdvice.list(duck { it.copy(online = false, error = "Waiting for the robot") }, r).map { it.detail })
        assertTrue(CareAdvice.list(duck { it.copy(online = false, error = "Stale robot telemetry") }, r).first().detail.startsWith("It stopped answering"))
        assertEquals(CareAdvice.Deed.Open(CareTopic.power), CareAdvice.list(duck { it.copy(readiness = Readiness(homed = false)) }).first().deed)
        // What the robot leaves out of its own answer is known from the live state.
        assertEquals(listOf("health"), CareAdvice.list(duck { it.copy(health = Health(healthy = false)) }, CareAdvice.Reading(health = CareHealth.read(json()))).map { it.id })
    }
    @Test fun words() {
        assertEquals(listOf("40 s", "1.5 h", "3 days", "10 min"), listOf(40.0, 5400.0, 86400.0 * 3, 600.0).map(CareWords::span))
        assertEquals(listOf("120 kB", "400 MB"), listOf(120_000.0, 400_000_000.0).map(CareWords::size))
        assertTrue(CareWords.triple("1, 0 -0.5") == listOf(1.0, 0.0, -0.5) && CareWords.triple("1 2") == null && CareWords.triple("a b c") == null)
        assertTrue(CareWords.number(41.0, "°C") == "41 °C" && CareWords.number(7.9, "V") == "7.9 V")
    }
    @Test fun wordsOfARegion() {
        val evening = Instant.parse("2026-12-05T19:05:00Z")
        CareWords.hours24 = true
        assertTrue(Regex("[012]\\d:05$").containsMatchIn(CareWords.day(evening)))
        CareWords.hours24 = false
        assertTrue(Regex("\\d:05\\W[AP]M$").containsMatchIn(CareWords.day(evening)))
        Locale.setDefault(Locale.GERMANY)
        assertTrue(Regex("\\d:05\\W[AaPp][Mm]$").containsMatchIn(CareWords.day(evening)))
        // The text stays English, and what somebody edits can be read again everywhere.
        assertTrue("December" in CareWords.day(evening, long = true, time = false))
        assertEquals(listOf(0.5, 0.0, 1234.0), CareWords.triple(listOf(0.5, 0.0, 1234.0).joinToString(" ", transform = CareWords::typed)))
    }
}

/** Answers requests from a list, one after another. */
private class Script(vararg steps: Any) : Transport {
    private val steps = ArrayDeque(steps.toList())
    val asked = mutableListOf<URLRequest>()
    override suspend fun data(request: URLRequest): HTTPAnswer {
        asked += request
        return when (val step = steps.removeFirst()) {
            is Throwable -> throw step
            is Pair<*, *> -> HTTPAnswer((step.second as String).encodeToByteArray(), step.first as Int)
            else -> HTTPAnswer((step as String).encodeToByteArray(), 200)
        }
    }
    override fun lines(request: URLRequest): Flow<String> = emptyFlow()
    /** These tests only call; nothing comes over the live link. */
    override fun socket(request: URLRequest): Socket = object : Socket {
        override suspend fun send(frame: SocketFrame) = throw SocketClosed(1006)
        override suspend fun receive(): SocketFrame = throw SocketClosed(1006)
        override fun close() {}
    }
}

class CareJobTests {
    private fun api(s: Script) = API(Dashboard("http://127.0.0.1:1".toHttpUrl(), ""), s)

    @Test fun aLongJobSurvivesALostConnection() = alone {
        val s = Script("""{"job":"k"}""", QuackError.Unreachable, QuackError.Unreachable, """{"job":"k"}""", """{"result":{"outcome":"applied"}}""")
        val answer = api(s).patiently("duck", "update.apply", pause = 1.milliseconds)
        assertTrue(answer["outcome"].string == "applied" && s.asked.size == 5 && s.asked[4].url.encodedPath == "/api/firmware/duck/jobs/k")
    }
    @Test fun aLostAnswerIsNotCalledSuccess() = alone {
        val s = Script("""{"job":"k"}""", QuackError.Unreachable, 404 to """{"detail":"That job is gone"}""")
        assertEquals(QuackError.Refused(CareWords.away), failure { api(s).patiently("duck", "net.connect", pause = 1.milliseconds) })
    }
    @Test fun theDeskKeepsJobsAndSaysHowTheyEnded() = alone {
        val s = Script("""{"result":{"healthy":true}}""", 409 to """{"detail":"Stop the duck first"}""")
        val desk = CareDesk(Flock(api(s), this))
        val ended = mutableListOf<String>()
        desk.onEnd = { _, note -> ended += note.text }
        assertTrue(desk.start("Asking", "duck", CareTopic.health) { desk.ask("duck", "robot.health"); "Well" })
        assertTrue(!desk.start("Again", "duck", CareTopic.health) { "" } && desk.job("duck", CareTopic.health)?.doing == "Asking")
        until("it holds: desk.job(duck, CareTopic.health) == null") { desk.job("duck", CareTopic.health) == null }
        assertTrue(desk.note("duck", CareTopic.health) == CareDesk.Note("Well", false) && desk.last("duck", "robot.health")?.json?.get("healthy")?.bool == true)
        desk.start("Shutting down", "duck", CareTopic.power) { desk.ask("duck", "robot.shutdown"); "" }
        until("it holds: desk.job(duck, CareTopic.power) == null") { desk.job("duck", CareTopic.power) == null }
        assertTrue(desk.note("duck", CareTopic.power) == CareDesk.Note("Stop the duck first", true) && ended == listOf("Well", "Stop the duck first"))
    }
    /** The page says that a password is not kept in Quack. */
    @Test fun theDeskForgetsPasswords() = alone {
        val desk = CareDesk(Flock(api(Script("""{"result":{}}""")), this))
        val params = json("ssid" to "Garden", "psk" to "secret-pond")
        desk.ask("duck", "net.connect", params)
        assertNull(desk.last("duck", "net.connect", params))
    }
    @Test fun aNewDashboardEndsTheJobsOfTheOld() = alone {
        val desk = CareDesk.of(Flock(api(Script()), this))
        desk.start("Waiting", "duck", CareTopic.wifi) { kotlinx.coroutines.awaitCancellation() }
        assertTrue(CareDesk.of(desk.flock) === desk)
        assertTrue(CareDesk.of(Flock(api(Script()), this)) !== desk)
        until("it holds: desk.jobs.isEmpty()") { desk.jobs.isEmpty() }
        assertNull(desk.note("duck", CareTopic.wifi))
    }

    private suspend fun CoroutineScope.change(apply: String, installed: String, running: String, healthy: Boolean = true, onlyCheck: Boolean = false): String {
        val s = Script(
            """{"result":$apply}""",
            """{"result":[{"version":"$installed","active":true,"golden":false},{"version":"1.3.0","active":false,"golden":true}]}""",
            """{"result":[{"component":"daemon","installed":"$running","phase":"idle","healthy":$healthy}]}""",
            """{"result":[]}""",
        )
        return CareDesk(Flock(api(s), this)).change("duck", "daemon", "update.apply", version = "1.5.0", onlyCheck = onlyCheck)
    }
    @Test fun anUpdateIsDoneOnlyWhenTheRobotRunsIt() = alone {
        assertEquals("1.5.0 runs now", change("""{"outcome":"applied","to":"1.5.0"}""", "1.5.0", "1.5.0"))
        assertEquals("1.5.0 runs already. Still to restart: mediad", change("""{"outcome":"already_current","version":"1.5.0","stale":["mediad"]}""", "1.5.0", "1.5.0"))
        assertEquals("1.5.0 fits this robot. Nothing was changed.", change("""{"outcome":"dry_run_passed","candidate":"1.5.0"}""", "1.4.0", "1.4.0", onlyCheck = true))
    }
    @Test fun anUnconfirmedUpdateIsNeverCalledDone() = alone {
        // It went back, it runs the old one still, it is ill afterwards, or the connection went away.
        val applied = """{"outcome":"applied","to":"1.5.0"}"""
        assertNotNull(failure { change(applied, "1.4.0", "1.4.0") } as? QuackError)
        assertNotNull(failure { change(applied, "1.5.0", "1.4.0") } as? QuackError)
        assertNotNull(failure { change(applied, "1.5.0", "1.5.0", healthy = false) } as? QuackError)
        assertNotNull(failure { change("""{"started":true}""", "1.5.0", "1.5.0") } as? QuackError)
    }
}
