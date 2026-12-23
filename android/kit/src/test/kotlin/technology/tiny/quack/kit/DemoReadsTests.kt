package technology.tiny.quack.kit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every question the app can ask, answered by the demo and read with the app's own types. Whether the real dashboard
 * answers in the same way is what DemoShapeTests looks at.
 */
class DemoReadsTests {
    private fun ByteArray.isPicture() = size > 1000 && this[0] == 0xFF.toByte() && this[1] == 0xD8.toByte()

    @Test fun everyReadEndpointIsUnderstood() = DemoPerson.opens { me ->
        val api = me.api
        assertTrue(api.settings().agent!!.options.isNotEmpty())
        assertEquals(3, api.duckRecords().size)
        assertEquals(3, api.duckBook().ducks.size)
        assertTrue(api.friends().isNotEmpty())
        val agents = api.agents()
        assertTrue(agents.thinkers.size == 3 && agents.notes.isNotEmpty() && agents.telegram.people.isNotEmpty() && agents.voice.options.size > 1)
        assertTrue(api.log().isNotEmpty())
        val rows = api.history()
        assertTrue(rows.map { it.channel }.containsAll(listOf("chat", "voice", "thinker", "telegram")))
        // Pictures of old messages are drawn when somebody looks at them.
        val keys = rows.flatMap { it.parts }.filterIsInstance<Part.Tool>().flatMap { it.images }.map { it.key }
        assertTrue(keys.isNotEmpty())
        for (key in keys) assertTrue(api.picture(key).isPicture())
        assertTrue(api.snapshot("biscuit").isPicture())
        assertTrue(api.gallery()["policies"].array!!.isNotEmpty())
        assertTrue(api.searchMoves().moves.isNotEmpty())

        val id = api.runs().runs.first { it.images > 0 }.id
        assertTrue(api.run(id)["frames"].array!!.isNotEmpty())
        assertTrue(api.detail(id).samples.isNotEmpty())
        assertEquals(false, api.syncProgress().running)
        val take = api.takes("biscuit").first()
        assertTrue(api.recordings("biscuit")["takes"].array!!.isNotEmpty())
        assertTrue(api.data("/api/recordings/${take.id}", mapOf("duck" to "biscuit")).size > 1000)
        for (path in listOf("/api/sounds/chirp/0", "/api/emotions/curious/audio")) assertEquals(path, "RIFF", api.data(path).decodeToString(0, 4))
    }

    /** The care pages, read as they read a robot. */
    @Test fun theRealDuckCanBeCaredFor() = DemoPerson.opens { me ->
        val api = me.api
        suspend fun ask(call: String, vararg params: Pair<String, Any?>) = api.firmware("biscuit", call, json(*params), me.peer)
        val links = api.links("biscuit")
        assertTrue(links.link == "wifi" && links.radio && links.tags.isNotEmpty())
        val health = CareHealth.read(ask("robot.health"))
        assertTrue("$health", health.healthy == true && health.percent != null && health.hottest == "left_knee")
        assertNotEquals(CareLife.read(json()), CareLife.read(ask("robot.vetbook")))
        assertTrue(CareSkill.list(ask("robot.skills")).isNotEmpty())
        assertNotEquals(CarePolicies.read(json()), CarePolicies.read(ask("robot.policies")))
        assertTrue(CareNetwork.list(ask("net.scan")).size > 1)
        assertNotEquals(CareNet.read(json()), CareNet.read(ask("net.status")))
        assertNotEquals(CareAccount.read(json()), CareAccount.read(ask("account.status")))
        assertTrue(CareBinding.list(ask("pad.bindings")).isNotEmpty())
        assertTrue(CarePad.list(ask("pad.status")["pads"]).isNotEmpty())
        assertTrue(CareUnit.list(ask("system.services")).size > 3)
        assertTrue(CareProgram.list(ask("update.status")).isNotEmpty())
        assertTrue(CareRelease.list(ask("update.listInstalled", "component" to "daemon")).isNotEmpty())
        assertTrue(CareAttempt.list(ask("update.log")).isNotEmpty())
        assertTrue(ask("system.logs", "unit" to "robotd.service")["lines"].array!!.isNotEmpty())
        for (call in listOf("hello", "robot.mode", "system.info", "telemetry.status", "policy.check", "detector.check", "update.check", "os.status", "os.check", "map.status", "media.stream")) assertTrue(call, ask(call).fields!!.isNotEmpty())
        assertTrue(ask("policy.search", "query" to "hop")["models"].array!!.isNotEmpty())

        val photo = CarePhoto.list(ask("photo.list")).first()
        failure { api.data("/api/firmware/biscuit/photos/${photo.id}", mapOf("preview" to "1")) }
        ask("photo.get", "name" to photo.id, "preview" to true)
        assertTrue(api.data("/api/firmware/biscuit/photos/${photo.id}", mapOf("preview" to "1")).isPicture())
        assertEquals("microduck-report", api.report("biscuit")["kind"].string)
    }
    /** What a page changed, it finds changed when it looks again. */
    @Test fun whatIsChangedStaysChanged() = DemoPerson.opens("armed") { me ->
        val api = me.api
        suspend fun ask(call: String, vararg params: Pair<String, Any?>) = api.firmware("biscuit", call, json(*params), me.peer)
        ask("system.setName", "name" to "Crumb")
        assertEquals("Crumb", ask("system.info")["name"].string)
        val network = CareNetwork.list(ask("net.scan")).first { !it.saved && !it.open }
        assertEquals("The password is wrong.", (failure { ask("net.connect", "ssid" to network.ssid, "psk" to "short") } as QuackError).words)
        assertEquals("connected", ask("net.connect", "ssid" to network.ssid, "psk" to "long enough")["outcome"].string)
        assertEquals(network.ssid, ask("net.status")["ssid"].string)
        val new = ask("update.check")["candidate"].string!!
        // It takes longer than one answer may, so the dashboard hands out a job, and the app waits for that.
        assertEquals("applied", ask("update.apply", "component" to "daemon", "version" to new)["outcome"].string)
        assertEquals(new, ask("update.listInstalled", "component" to "daemon").array!!.first { it["active"].bool == true }["version"].string)
        // Lying down and getting up again.
        ask("robot.relax")
        me.until("a limp duck") { me.ducks["biscuit"]["safety"]["limp"].bool == true }
        assertTrue("Biscuit is" in api.getUp("biscuit", me.peer))
        me.until("a standing duck") { me.ducks["biscuit"]["safety"]["limp"].bool == false }
        // It goes away to restart, and comes back by itself.
        ask("system.reboot")
        me.until("a duck that is away") { me.ducks["biscuit"]["online"].bool == false }
        assertEquals("Wi-Fi management unavailable. The duck does not answer.", (failure { ask("net.status") } as QuackError).words)
        me.until("a duck that is back") { me.ducks["biscuit"]["online"].bool == true }
    }
}
