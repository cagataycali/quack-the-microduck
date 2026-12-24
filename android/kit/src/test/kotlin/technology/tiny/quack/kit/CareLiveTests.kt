package technology.tiny.quack.kit

import java.io.File
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Test

private suspend fun CoroutineScope.connected(api: API, body: suspend (Flock) -> Unit) {
    val flock = Flock(api, this)
    flock.start()
    try {
        until("the link is open") { flock.connection == Flock.Connection.open && flock.about.isNotEmpty() }
        flock.rested(flock.about[0].id)
        body(flock)
    } finally { flock.stop() }
}

/** Care against the real dashboard with its simulated duck. */
class CareLiveTests {
    @Test fun aSimulatedDuckAnswersWhatItCan() = alone {
        val api = API(localDashboard())
        connected(api) { flock ->
            val id = flock.about[0].id; val desk = CareDesk(flock)
            assertTrue(api.links(id).sim)
            val health = CareHealth.read(desk.ask(id, "robot.health"))
            assertTrue(health.healthy == true && health.percent != null)
            val life = CareLife.read(desk.ask(id, "robot.vetbook"))
            assertTrue(life.awake >= 0 && life.facts.isNotEmpty())
            // What only a real duck has is refused with a reason, not with an empty answer.
            assertTrue(failure { desk.ask(id, "net.status") } is QuackError.Refused)
            assertTrue(failure { api.supportReport(id) } is QuackError.Refused)
        }
    }
}

/**
 * The real dashboard with its LabDuck, a pretend real robot, for the calls a simulated duck refuses.
 * `ios/scripts/fake_robot.py` cannot reach anything beyond this Mac.
 */
class CareRobotTests {
    companion object {
        private var port = 0
        private val script = File("../../ios/scripts/fake_robot.py").canonicalFile
        private fun run(vararg words: String) {
            val p = ProcessBuilder(listOf("python3", script.path, "$port") + words).redirectErrorStream(true).start()
            val said = p.inputStream.bufferedReader().readText()
            if (!p.waitFor(60, TimeUnit.SECONDS) || p.exitValue() != 0) throw AssertionError("The pretend robot did not start: $said")
        }
        @BeforeClass @JvmStatic fun begin() {
            port = testDashboard().toHttpUrl().port + 1600
            assumeTrue("The pretend robot is missing", script.exists())
            run("--empty", "--fast")
        }
        @AfterClass @JvmStatic fun end() { if (port != 0) run("stop") }
    }
    @Before fun aKnownRegion() = Locale.setDefault(Locale.US)

    private val api by lazy { API(Dashboard("http://127.0.0.1:$port".toHttpUrl(), "fake-robot-key")) }
    private fun robot(body: suspend CoroutineScope.(CareDesk, String) -> Unit) = alone {
        connected(api) { flock ->
            val id = flock.about.first { it.mode == Mode.robot }.id
            flock.show(id)
            until("it holds: flock.duck(id)?.live?.online == true") { flock.duck(id)?.live?.online == true }
            body(CareDesk(flock), id)
        }
    }

    @Test fun everythingThatOnlyReads() = robot { desk, id ->
        val links = api.links(id)
        assertTrue(!links.sim && links.radio && links.link == "wifi" && links.tags.isNotEmpty())
        assertNotNull(CareHealth.read(desk.ask(id, "robot.health")).busText)
        assertTrue(CareLife.read(desk.ask(id, "robot.vetbook")).motors.isNotEmpty())
        assertTrue(CarePolicies.read(desk.ask(id, "robot.policies")).slots.isNotEmpty())
        assertTrue(CareSkill.list(desk.ask(id, "robot.skills")).isNotEmpty())
        assertTrue(CareProgram.list(desk.ask(id, "update.status")).isNotEmpty())
        assertTrue(CareRelease.list(desk.ask(id, "update.listInstalled", json("component" to "daemon"))).isNotEmpty())
        val past = CareAttempt.list(desk.ask(id, "update.log")).firstNotNullOf { it.run }
        assertTrue(CareAttempt.transcript(desk.ask(id, "update.show", json("run" to past))).isNotEmpty())
        assertEquals("idle", CareSystem.read(desk.ask(id, "os.status")).phase)
        assertTrue(CareUnit.list(desk.ask(id, "system.services")).isNotEmpty())
        assertTrue(desk.ask(id, "system.logs", json("unit" to "robotd.service", "lines" to 200, "boot" to 0))["lines"].array?.isEmpty() == false)
        assertNotNull(desk.ask(id, "system.info")["name"].string)
        assertTrue(CareNet.read(desk.ask(id, "net.status")).ssid.isNotEmpty())
        assertNotNull(CareAccount.read(desk.ask(id, "account.status")).name)
        assertNotNull(desk.ask(id, "telemetry.status")["enabled"].bool)
        assertTrue(CarePad.list(desk.ask(id, "pad.status")["pads"]).isNotEmpty())
        assertTrue(CareBinding.list(desk.ask(id, "pad.bindings")).isNotEmpty())
        assertNotNull(CareEdition.read(desk.ask(id, "policy.check")).suggested)
        for (detector in listOf("duck", "person")) assertNotNull(CareEdition.read(desk.ask(id, "detector.check", json("detector" to detector))).suggested)
        assertTrue(desk.ask(id, "policy.search", json("query" to "walk"))["models"].array?.isEmpty() == false)
        assertNotNull(desk.ask(id, "hello").fields)
        assertNotNull(desk.ask(id, "media.stream").fields)
        val report = api.supportReport(id)
        assertTrue(report.size > 500 && JSON.parse(report)?.fields != null)
    }
    @Test fun theLiveReadings() = robot { desk, id ->
        // The dashboard sends only what is watched now, so each one is looked at while it is watched.
        suspend fun arrives(sense: Sense, there: (Live) -> Boolean) {
            desk.flock.watch("care test", sense)
            try { until(what = sense.name) { desk.flock.duck(id)?.live?.let(there) == true } } finally { desk.flock.watch("care test", null) }
        }
        arrives(Sense.diagnostics) { it.diagnostics?.get("odom")?.fields != null }
        arrives(Sense.imu) { it.imu != null }
        arrives(Sense.pad) { it.pad != null }
    }
    /** What a shortcut does before a command: with motion off, a real duck stays as it is until a person switches it on. */
    @Test fun shortcutsLeaveMotionOff() = robot { desk, id ->
        val flock = desk.flock
        flock.halt(listOf(id), release = true)
        until("motion is off", 20.0, { flock.duck(id)?.live?.control }) { flock.duck(id)!!.let { !it.live.control.armed && it.canEnable } }
        val duck = flock.duck(id)!!
        assertTrue("${duck.live.control}", duck.live.control.shared && duck.mood.text == "Motion off")
        assertEquals(QuackError.Refused("Motion is off for ${duck.name}. Switch motion on in Quack first."), failure { Remote.takeControls(id, flock) })
        assertTrue("Stop needs no motion", !flock.halt().startsWith("Stop unconfirmed"))
        flock.nextState()
        assertTrue(!flock.duck(id)!!.live.control.armed)
        until("it can be switched on", 20.0) { flock.duck(id)!!.canEnable }
        flock.enable(ids = listOf(id))
        until("it is ready", 20.0, { flock.duck(id)?.live?.control }) { flock.duck(id)!!.ready }
        Remote.takeControls(id, flock)
        // Stop leaves it on, for everybody.
        flock.halt(); flock.nextState()
        assertTrue(flock.duck(id)!!.live.control.armed)
    }
    @Test fun power() = robot { desk, id ->
        for ((call, params) in listOf(
            "robot.enable" to json(), "robot.enable" to json("on" to false), "robot.init" to json(), "robot.rest" to json(), "robot.relax" to json(),
            "robot.rebootMotors" to json("ids" to listOf(23, 24)), "robot.rebootMotors" to json("ids" to emptyList<Int>()), "system.reboot" to json(), "robot.shutdown" to json(),
        )) desk.ask(id, call, params)
        assertTrue(api.getUp(id, desk.flock.peer).isNotEmpty())
    }
    @Test fun nameNetworkAndAccount() = robot { desk, id ->
        desk.ask(id, "system.setName", json("name" to "Test duck"))
        desk.ask(id, "system.setLooks", json("colour" to "sky", "pattern" to "stars"))
        val info = desk.ask(id, "system.info")
        assertTrue(info["name"].string == "Test duck" && info["looks"]["pattern"].string == "stars")

        val seen = CareNetwork.list(desk.ask(id, "net.scan"))
        assertTrue(seen.size > 1)
        runCatching { desk.ask(id, "net.connect", json("ssid" to "Garden", "psk" to "wrong")) }
        assertTrue(CareNet.read(desk.ask(id, "net.status")).ssid != "Garden")
        desk.ask(id, "net.connect", json("ssid" to "Garden"))
        assertEquals("Garden", CareNet.read(desk.ask(id, "net.status")).ssid)
        desk.ask(id, "net.forget", json("ssid" to seen[0].ssid))
        assertEquals(false, CareNetwork.list(desk.ask(id, "net.scan")).first { it.ssid == seen[0].ssid }.saved)

        desk.ask(id, "account.logout")
        assertNull(CareAccount.read(desk.ask(id, "account.status")).name)
        assertNotNull(desk.ask(id, "account.login", json("force" to true)).read(CareAccount.Login)?.page)
        assertEquals(false, desk.ask(id, "telemetry.set", json("enabled" to false))["enabled"].bool)
    }
    @Test fun policiesPadPhotosAndTags() = robot { desk, id ->
        val slot = CarePolicies.read(desk.ask(id, "robot.policies")).slots.first { it.id != "walk" && it.isOn }
        for (params in listOf(json("slot" to slot.id, "disable" to true), json("slot" to slot.id), json("reset_all" to true))) desk.ask(id, "robot.loadPolicy", params)
        desk.ask(id, "robot.reloadPolicies")
        desk.ask(id, "robot.setMode", json("mode" to "roller"))
        assertTrue(CarePolicies.read(desk.ask(id, "robot.policies")).roller)
        desk.ask(id, "robot.setMode", json("mode" to "walk"))
        desk.ask(id, "robot.setSkill", json("name" to "hop", "duration" to 1.5, "command" to listOf(0, 0, 1), "entry_pose" to "standing", "chain" to true))
        assertEquals(true, CareSkill.list(desk.ask(id, "robot.skills")).first { it.id == "hop" }.overridden)
        desk.ask(id, "robot.removeSkill", json("name" to "hop"))
        desk.ask(id, "policy.install", json("version" to "v4"))
        assertEquals("v4", CareEdition.read(desk.ask(id, "policy.check")).installed)
        desk.ask(id, "detector.install", json("detector" to "duck", "version" to "v2"))

        val button = CareBinding.list(desk.ask(id, "pad.bindings")).first()
        desk.ask(id, "pad.bind", json("button" to button.id, "skill" to "kick"))
        desk.ask(id, "pad.bind", json("button" to button.id))
        val pad = CarePad.list(desk.ask(id, "pad.status")["pads"]).first()
        desk.ask(id, "pad.forget", json("mac" to pad.id))
        assertTrue(CarePad.list(desk.ask(id, "pad.status")["pads"]).isEmpty())
        desk.ask(id, "pad.pair")

        val photos = CarePhoto.list(desk.ask(id, "photo.list")); val first = photos.first()
        val small = api.photo(id, first.id, small = true); val full = api.photo(id, first.id, small = false)
        assertTrue(small[0] == 0xFF.toByte() && small[1] == 0xD8.toByte() && full.size > small.size)
        desk.ask(id, "photo.delete", json("name" to first.id))
        assertEquals(photos.size - 1, CarePhoto.list(desk.ask(id, "photo.list")).size)

        assertEquals(true, desk.ask(id, "nfc.write", json("text" to "walk_mode"))["written"].bool)
        assertTrue(CareTag.read(desk.ask(id, "nfc.read"), emptyMap()).facts.isNotEmpty())
        for (on in listOf(true, false)) desk.ask(id, "nfc.hold", json("on" to on))

        desk.ask(id, "robot.vetbookNote", json("text" to "A test"))
        assertEquals("A test", CareLife.read(desk.ask(id, "robot.vetbook")).diary.first().text)
        assertNotNull(desk.ask(id, "vetbook.share", json("listed" to false)).fields)
    }
    /** The whole way of an update: offered, checked, installed with progress, believed, and back again. */
    @Test fun updates() = robot { desk, id ->
        val offer = CareOffer.read(desk.ask(id, "update.check", json("component" to "daemon")))
        assertEquals(CareOffer.State.ready, offer.state)
        assertTrue("fits" in desk.change(id, "daemon", "update.apply", offer.version, onlyCheck = true))
        desk.start("Updating", id, CareTopic.updates) { desk.change(id, "daemon", "update.apply", offer.version) }
        var heard: CareProgress? = null
        until("the job ends", 60.0) {
            heard = CareProgress.of("daemon", desk.flock.duck(id)?.live?.updates) ?: heard
            desk.job(id, CareTopic.updates) == null
        }
        assertEquals(CareDesk.Note("${offer.version} runs now", bad = false), desk.note(id, CareTopic.updates))
        assertNotNull(heard?.percent)
        assertEquals("1.4.0 runs now", desk.change(id, "daemon", "update.select", "1.4.0"))

        desk.ask(id, "os.check")
        desk.ask(id, "os.set", json("auto_updates" to false))
        assertEquals(false, CareSystem.read(desk.ask(id, "os.status")).auto)
        val build = CareSystem.read(desk.ask(id, "os.status")).ready!!
        desk.ask(id, "os.apply", json("build" to build.id))
        while (CareSystem.read(desk.ask(id, "os.status")).installed != build.id) delay(100)
        assertNull(CareSystem.read(desk.ask(id, "os.status")).ready)
    }
}
