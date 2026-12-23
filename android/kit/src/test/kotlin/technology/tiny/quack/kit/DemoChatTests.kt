package technology.tiny.quack.kit

import java.io.File
import kotlinx.coroutines.flow.fold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import technology.tiny.quack.kit.DemoMind.Wish

/** The demo's agent: what it understands, and what a person sees it do. */
class DemoChatTests {
    /** Every sentence here is one that a person who opens the demo might type. */
    @Test fun understands() {
        val content = DemoContent
        val moves = content.library.map(content::move)
        fun wish(text: String) = DemoMind(text, listOf("Biscuit", "Puddle", "Plum"), content.faces, content.json["words"], moves.map { it.move.label }) { DemoStep.find(it, moves) != null }
        fun steps(vararg all: String) = Wish.Steps(all.asList())
        val all = listOf(
            "Battery?" to Wish.Status(false), "How are you?" to Wish.Status(false), "Hello, how are you all?" to Wish.Status(false), "Are your motors hot?" to Wish.Status(true),
            "What do you see?" to Wish.Look(""), "Take a look around" to Wish.Look(""), "Do you see the cat?" to Wish.Look("cat"), "Can you see anyone?" to Wish.Look("person"), "Is the cat home?" to Wish.Look("cat"), "Who is there?" to Wish.Look(""),
            "Where is the cat?" to Wish.Seen("cat"), "Have you seen my bag?" to Wish.Seen("backpack"), "Where are you?" to Wish.Places,
            "Look left, then chirp" to steps("look left", "chirp"), "Look left and chirp" to steps("look left", "chirp"), "walk forward" to steps("walk forward"), "Walk forward 2" to steps("walk forward 2"),
            "Please walk two steps forward, then turn right" to steps("walk forward 2", "turn right"), "Can you take a step back?" to steps("walk back 1"), "Turn around" to steps("turn around"), "turn left 90 degrees" to steps("turn left 90 degrees"),
            "sit down" to steps("sit down"), "nod" to steps("yes"), "Shake your head" to steps("no"), "red light" to steps("red light"), "turn on the light" to steps("white light"), "do the little bow" to steps("little bow"), "be curious" to steps("curious"),
            "Go to the kitchen" to Wish.Go("kitchen"), "Can you walk to the sofa?" to Wish.Go("sofa"), "go to kitchen and look left" to steps("go to kitchen", "look left"), "explore" to Wish.Explore, "Explore the flat" to Wish.Explore,
            "Dance!" to Wish.Trick, "Show me a trick" to Wish.Trick, "Surprise me" to Wish.Trick, "Play with the ball" to Wish.Play(GameName.ball), "chase the laser" to Wish.Play(GameName.laser),
            "wander around" to Wish.Play(GameName.solo), "Follow me" to Wish.Play(GameName.follow), "stop playing" to Wish.Play(null),
            "Stop!" to Wish.Stop, "stop" to Wish.Stop, "Take a photo" to Wish.Photo, "volume 40%" to Wish.Volume(40), "Be quiet" to Wish.Volume(35), "How far have you walked?" to Wish.Lifetime,
            "Remember that Robin likes tea" to Wish.Remember("Robin likes tea"), "What do you remember?" to Wish.Recall(""), "What do you know about the cat?" to Wish.Recall("cat"), "Forget the note about Robin" to Wish.ForgetNote("robin"),
            "Find moves hop" to Wish.Find("hop"), "Learn puddle hop" to Wish.Learn("puddle_hop"), "Teach Puddle a new trick" to Wish.Learn(""), "Hello" to Wish.Talk("hello"), "Thank you!" to Wish.Talk("thanks"), "Are you real?" to Wish.Talk("who"),
            "What can you do?" to Wish.Talk("help"), "Tell me about quantum gravity" to Wish.Lost, "" to Wish.Talk("hello"),
        )
        assertEquals(emptyList<String>(), all.mapNotNull { (text, wanted) -> wish(text).wish.let { if (it == wanted) null else "“$text” became $it" } })
        assertEquals(listOf("Biscuit"), wish("Biscuit, look left").ducks)
        wish("Puddle and Plum, sit down").let { assertEquals(listOf("Puddle", "Plum") to steps("sit down"), it.ducks to it.wish) }
        assertTrue(wish("Everyone dance").everyone)
        assertEquals(steps("look all around"), wish("everyone, look all around").wish)
    }

    private class Turn(val parts: List<Part>) {
        val text = parts.filterIsInstance<Part.Text>().joinToString("") { it.text }
        val tools = parts.filterIsInstance<Part.Tool>().filter { it.ok != null }
    }
    private suspend fun DemoPerson.ask(text: String) = Turn(api.ask(text, peer).fold(emptyList()) { all, part -> Part.add(part, all) })

    @Test fun looksAndSays() = DemoPerson.opens(selected = listOf("biscuit")) { me ->
        val turn = me.ask("What do you see?")
        val tool = turn.tools.first()
        assertTrue(tool.name == "camera" && tool.ok == true && tool.images.size == 1)
        assertTrue(turn.text, turn.text.startsWith("I see "))
    }
    @Test fun aSimulatedDuckBorrowsTheCamera() = DemoPerson.opens(selected = listOf("puddle")) { me ->
        val turn = me.ask("What do you see?")
        assertTrue(turn.text, "Puddle is simulated and has no camera, so I looked through Biscuit's." in turn.text)
    }
    @Test fun movesAndIsRemembered() = DemoPerson.opens(selected = listOf("puddle")) { me ->
        val turn = me.ask("Look left and chirp")
        assertTrue(turn.text, "Puddle looked left and chirped." in turn.text)
        assertTrue("${turn.tools}", turn.tools.first().let { it.name == "perform" && it.ok == true })
        val rows = me.api.history()
        assertEquals(listOf("user", "reply"), rows.takeLast(2).map { it.kind })
        assertTrue(rows.last().parts.isNotEmpty())
        // The end of a run is a second of rest.
        me.until("the run") { me.api.runs().runs.first().source == "chat" }
        val run = me.api.runs().runs.first()
        assertTrue("$run", run.source == "chat" && run.prompt == "Look left and chirp" && "looked left" in run.reply)
    }
    /** The real duck moves only after a person has enabled its controls. The answer says so. */
    @Test fun asksForTheControls() {
        DemoPerson.opens(selected = listOf("biscuit")) { me -> me.ask("Look left").let { assertTrue(it.text, "enable the controls first" in it.text) } }
        DemoPerson.opens("armed", selected = listOf("biscuit")) { me -> me.ask("Go to the bookshelf").let { assertTrue(it.text, "walked to the bookshelf" in it.text) } }
    }
    @Test fun everythingElseHasAnAnswer() = DemoPerson.opens("armed", selected = listOf("biscuit")) { me ->
        // DEMO_TALK=<file> writes everything down, to read how it sounds.
        val file = System.getenv("DEMO_TALK")?.let(::File)
        file?.writeText("")
        val sure = listOf(
            "Battery?", "Where is the cat?", "How far have you walked?", "Remember that tea is at four", "What do you remember?", "Forget the note about tea", "Find moves hop", "Hello", "What can you do?", "volume 40", "Where are you?",
            "Tell me about physics", "Stop",
        )
        val more = listOf(
            "Do you see the cat?", "Do you see a book?", "Dance!", "Go to the kitchen", "Go to the cat", "explore", "Play with the ball", "stop playing", "Take a photo", "Learn puddle hop", "do the puddle hop", "forget the puddle hop",
            "Learn heron stand", "everyone, look left and chirp", "Puddle, go to the kitchen", "Puddle and Plum, sit down", "Are you real?", "Are your motors hot?", "Tell me a joke", "wave", "red light", "walk to the moon",
        )
        for (text in sure + more) {
            val turn = me.ask(text)
            file?.appendText("> $text\n" + turn.tools.joinToString("") { "   [${it.name} ${if (it.ok == true) "ok" else "no"} ${it.ms} ms] ${it.text}\n" } + turn.text + "\n\n")
            assertTrue("$text: ${turn.text}", turn.text.length > 5 && "{" !in turn.text)
            assertTrue("$text: ${turn.tools}", text in more || turn.tools.all { it.ok == true })
        }
    }
}
