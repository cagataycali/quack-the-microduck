package technology.tiny.quack.kit

/**
 * What a message asks for, as far as a few rules can tell. The real agent is a language model; this one knows what people
 * ask of a duck most, and says so when it is lost.
 *
 * `moves` are the names of all moves there are, `known` says whether a duck has learned one; `words` are other ways to say
 * a step, from demo.json.
 */
internal class DemoMind(text: String, flock: List<String>, faces: Map<String, DemoTrack>, words: JSON, moves: List<String> = emptyList(), known: (String) -> Boolean) {
    sealed interface Wish {
        data object Stop : Wish
        data object Up : Wish
        data object Explore : Wish
        data object Photo : Wish
        data object Places : Wish
        data object Lifetime : Wish
        data object Trick : Wish
        data object Lost : Wish
        data class Status(val warm: Boolean) : Wish
        data class Look(val what: String) : Wish
        data class Seen(val what: String) : Wish
        data class Go(val place: String) : Wish
        /** Null ends the game. */
        data class Play(val game: GameName?) : Wish
        data class Volume(val percent: Int) : Wish
        data class Remember(val note: String) : Wish
        data class Recall(val about: String) : Wish
        data class ForgetNote(val about: String) : Wish
        data class Find(val query: String) : Wish
        data class Learn(val what: String) : Wish
        data class ForgetMove(val what: String) : Wish
        data class Steps(val steps: List<String>) : Wish
        /** Something to answer with words alone. The words are in demo.json, under "talk". */
        data class Talk(val about: String) : Wish
    }
    /** The ducks it names. Empty when it names nobody. */
    val ducks: List<String>
    /** It means all of them. */
    val everyone: Boolean
    val wish: Wish

    init {
        var phrase = " " + text.lowercase().replace('’', '\'').replace(Regex("[?!]+"), " ") + " "
        fun cut(pattern: String): Boolean { val before = phrase; phrase = phrase.replace(Regex(pattern), " "); return phrase != before }
        // "Puddle hop" is a move, not a wish for Puddle.
        for (move in moves.map { it.lowercase() }) if (flock.any { it.lowercase() in move }) phrase = phrase.replace(move, move.replace(' ', '_'))
        ducks = flock.filter { cut("\\b(?:and )?${Regex.escape(it.lowercase())}(?:'s)?\\b,?") }
        everyone = cut("\\b(?:everyone|everybody|all of you|all (?:the )?ducks|the (?:whole )?flock|both of you)\\b,?")
        while (cut("^[ ,.]*(?:hey|ok|okay|please|now|so|well|(?:can|could|would|will) you|i want you to|i would like you to|i'd like you to|let's|go and|try to|and)\\b[ ,]*")) Unit
        cut("\\b(?:please|for me|right now|quickly|slowly|a little bit|again)\\b")
        phrase = phrase.replace(Regex("\\s+"), " ").trim(' ', '.', ',')
        wish = read(phrase, text, faces, words, known)
    }

    companion object {
        /** Everything the pattern caught, when it describes the whole text. */
        private fun match(text: String, pattern: String): List<String>? = Regex("^(?:$pattern)$", RegexOption.IGNORE_CASE).find(text)?.groupValues?.map { it.trim() }
        private fun has(text: String, pattern: String): Boolean = Regex("\\b(?:$pattern)\\b").containsMatchIn(text)

        private val games = listOf(
            GameName.ball to "(?:play|chase|follow|kick)(?: with)?(?: the| some| a)? (?:ball|soccer|football)",
            GameName.laser to "(?:play|chase|follow|track|catch)(?: with)?(?: the)? (?:laser|laser dot|dot)",
            GameName.solo to "(?:wander|roam|play alone|play|do your (?:own )?thing|go wild|be yourself|walk around)(?: around)?(?: by yourself)?",
            GameName.theremin to "(?:play |be )?(?:the |a )?theremin",
            GameName.follow to "(?:follow|shadow|walk with|come with) (?:me|us)",
        )
        private val talks = listOf(
            "thanks" to "thanks?(?: you)?|thx|well done|good (?:job|duck|boy|girl)|great|nice|cute|love you|awesome", "night" to "good ?night|bye|goodbye|see you|sleep well",
            "joke" to "joke|funny|make me laugh", "help" to "help|what can (?:you|i) (?:do|say|ask)|how does this work|commands?",
            "who" to "who are you|what are you|your names?|are you (?:real|a robot|alive|an? .+)|demo|simulated",
            "hello" to "hello|hi|hey|good (?:morning|afternoon|evening|day)|howdy|quack",
        )

        private fun read(p: String, original: String, faces: Map<String, DemoTrack>, words: JSON, known: (String) -> Boolean): Wish {
            if (match(p, "(?:stop|halt|freeze|stay)(?: it| that| now| moving| there| everything| walking)?|stand still|don't move") != null) return Wish.Stop
            // What somebody wants remembered keeps its capitals.
            if (!p.startsWith("what") && !p.startsWith("do you")) match(original.trim(), ".*?\\b(?:remember|note down|keep in mind)(?: that)? (.+)")?.let { return Wish.Remember(it[1]) }
            if (has(p, "what do you (?:remember|know)|your notes|memory") || p == "notes") return Wish.Recall(match(p, ".*\\babout (?:the |my )?(.+)")?.get(1) ?: "")
            match(p, "forget (?:the |my |your )?(?:notes? )?(?:about |that )?(?:the )?(.+)")?.let { return if (known(it[1])) Wish.ForgetMove(it[1]) else Wish.ForgetNote(it[1]) }
            if (has(p, "temperature|warm|hot|heat|overheat\\w*")) return Wish.Status(warm = true)
            if (has(p, "battery|batteries|status|health|telemetry|feeling|charged?|how are you(?: all)?|how are things|how is everyone|how's it going|how do you do")) return Wish.Status(warm = false)
            if (has(p, "how far|how long|distance|lifetime|walked|how old|odometer")) return Wish.Lifetime
            match(p, "(?:where (?:is|are|did you (?:last )?see)|where's|have you seen|when did you (?:last )?see|did you see|find) (?:the |my |a |an |any |some )?(cat|dog|person|people|book|books|chair|couch|sofa|cup|ball|tv|plant|potted plant|backpack|bag|laptop|bottle|clock|vase|bed)")
                ?.let { return Wish.Seen(thing(it[1])) }
            if (has(p, "where are you|which places|what places|your places|your map|the map")) return Wish.Places
            match(p, "(?:.*\\b(?:do|can|did) you )?see (?:a |an |the |my |any |some )?(.+)")?.let { return Wish.Look(if (it[1] in setOf("", "now", "there", "here")) "" else thing(it[1])) }
            match(p, "is (?:the |my |a |there a |there an |there any |there )?(.+?) (?:home|here|there|in front of you|around|in the room)")?.let { return Wish.Look(thing(it[1])) }
            if (has(p, "what (?:do|can|did) you see|what's (?:there|in front|around|going on)|what is (?:there|in front|around|going on)|take a look|have a look|look around|show me (?:what you see|your view|the camera|the room|around)|who(?: is|'s) (?:there|that|here)|describe|your camera")) return Wish.Look("")
            if (match(p, "explore(?: .*)?|look for new places|(?:grow|make) (?:the|your) map") != null) return Wish.Explore
            if (match(p, "(?:end|stop|quit) (?:the |your )?(?:game|playing|wandering|following)(?: .*)?|stop playing|game over|enough") != null) return Wish.Play(null)
            for ((game, pattern) in games) if (match(p, pattern) != null) return Wish.Play(game)
            if (match(p, "(?:take|make|snap)(?: a| your)? (?:photo|picture|selfie)(?: .*)?") != null) return Wish.Photo
            match(p, "(?:set |turn )?(?:the |your )?volume(?: up| down)?(?: to)? (\\d{1,3}) ?(?:%|percent)?")?.let { return Wish.Volume(minOf(100, it[1].toInt())) }
            if (match(p, "(?:be |speak )?(?:louder|loud|turn (?:it|the volume) up)") != null) return Wish.Volume(90)
            if (match(p, "(?:be |speak )?(?:quieter|quiet|softer|turn (?:it|the volume) down)") != null) return Wish.Volume(35)
            match(p, "(?:find|search|search for|look for)(?: (?:new |public |some )?(?:moves?|tricks?|policies))?(?: for| like| about)? ?(.*)")?.let { return Wish.Find(it[1]) }
            match(p, "(?:learn|install|teach)(?: yourself| to| how to| the| a)* (.+)")?.let {
                return Wish.Learn(it[1].replace(Regex("^(?:something|anything)?(?: ?new)?(?: ?(?:moves?|tricks?))?$| (?:moves?|tricks?)$"), ""))
            }
            steps(p, faces, words, known)?.let { all -> return all.singleOrNull()?.let(::place)?.let(Wish::Go) ?: Wish.Steps(all) }
            if (has(p, "dance|party|boogie|trick|tricks|surprise me|show me something|do something|entertain|impress")) return Wish.Trick
            if (has(p, "(?:get|stand|wake)(?: back)? up|wake|start")) return Wish.Up
            for ((name, pattern) in talks) if (has(p, pattern)) return Wish.Talk(name)
            return if (p.isEmpty()) Wish.Talk("hello") else Wish.Lost
        }
        private fun place(step: String): String? = match(step, "(?:go|walk|head|navigate|return|move|come)(?: back| over)? to (?:the |your |my )?([^\\d].*)")?.get(1)

        private val things = mapOf(
            "someone" to "person", "somebody" to "person", "anyone" to "person", "anybody" to "person", "people" to "person", "me" to "person", "human" to "person", "kitty" to "cat", "miso" to "cat",
            "sofa" to "couch", "books" to "book", "plant" to "potted plant", "bag" to "backpack", "anything" to "", "something" to "",
        )
        /** People say things in other words than the camera does. */
        fun thing(word: String): String = word.replace(Regex("^(?:the |a |an |my |any )"), "").let { things[it] ?: it }

        private val numbers = mapOf("one" to "1", "two" to "2", "three" to "3", "four" to "4", "five" to "5", "six" to "6", "ten" to "10", "a" to "1", "a few" to "3", "some" to "2")
        private const val WAY = "forwards?|ahead|back|backwards?|left|right"

        /** "walk two steps forward and look left" as steps that a duck understands, or null when any of it is something else. */
        fun steps(text: String, faces: Map<String, DemoTrack>, words: JSON, known: (String) -> Boolean): List<String>? {
            val out = mutableListOf<String>()
            for (part in DemoStep.split(text)) {
                val p = plain(part)
                val same = words[p].strings
                if (same != null) { out += same; continue }
                val step = try { DemoStep.read(p, faces) } catch (_: DemoRefused) { return null }
                // A word that no rule knows is a move, if anybody has learned it.
                if (step.kind == DemoStep.Kind.move && !known(p)) return null
                out += p
            }
            return out.ifEmpty { null }
        }
        /** The same step in the words of the dashboard. */
        private fun plain(part: String): String {
            var p = part.replace(Regex("^(?:please |you |also |go and |go |finally |do |give me )+(?=\\w{3,} ?\\w*)"), "")
            if (place(part) != null || p.isEmpty() || p.substringBefore(' ') in setOf("left", "right", "forward", "back", "to")) p = part
            for ((word, digit) in numbers) if (word.length > 1) p = p.replace(Regex("\\b$word\\b(?= (?:steps?|seconds?|metres?|meters?|times?))"), digit)
            fun walk(way: String, n: String) = "walk ${way.ifEmpty { "forward" }} ${numbers[n] ?: n}"
            val some = match(p, "(?:walk|take|go|move|make)? ?(a|\\d+) (?:little |small |big )?(?:steps?|seconds?) ?(?:to the )?($WAY)?")
            val far = match(p, "(walk|go|move|step) ($WAY)?(?: for)? ?(a|\\d+) ?(?:steps?|seconds?|metres?|meters?|m)")
            val turn = match(p, "(walk|go|move|step|turn|look|lean) (?:to (?:the|your) )?(\\w+)(?: a (?:bit|little)| around| to me)?")
            if (some != null) p = walk(some[2], some[1])
            else if (far != null && far[3].isNotEmpty()) p = walk(far[2], far[3])
            else if (turn != null && turn[2] in setOf("left", "right", "forward", "back", "up", "down")) p = "${turn[1]} ${turn[2]}"
            return p.replace(Regex("^(?:the|a|your) (?=\\w)"), "")
        }

        /** What a duck did, in words: "walked forward". Null for what nobody would mention. */
        fun done(step: DemoStep): String? {
            val label = step.label.replace(Regex(" [0-9.]+ ?(?:s|°)$"), "")
            fun rest(first: String) = label.drop(first.length).trim()
            return when (step.kind) {
                DemoStep.Kind.wait -> null
                DemoStep.Kind.head -> "looked " + rest("look")
                DemoStep.Kind.survey -> "looked all around"
                DemoStep.Kind.drive -> if (label.startsWith("turn")) "turned " + rest("turn") else "walked " + rest("walk")
                DemoStep.Kind.pose -> when {
                    label.startsWith("lean") -> "leaned " + rest("lean")
                    label.startsWith("crouch") || label == "squat" || label == "get low" -> "crouched"
                    label.startsWith("straight") || label.startsWith("stand straight") -> "straightened up"
                    else -> "stretched"
                }
                DemoStep.Kind.mouth -> if (label.startsWith("open")) "opened the beak" else "closed the beak"
                DemoStep.Kind.light -> if (!step.on) "switched the light off" else "switched on " + if (label.startsWith("the ")) label else "the $label"
                DemoStep.Kind.sound -> when (label) { "chirp" -> "chirped"; "greet" -> "said hello"; else -> "said “$label”" }
                DemoStep.Kind.seat -> if (step.name == "sit") "sat down" else "stood up"
                DemoStep.Kind.express -> "made the $label face"
                DemoStep.Kind.move -> "did the $label"
                DemoStep.Kind.go -> "walked to " + if ("(" in label) label.substring(label.indexOf('(')) else if (step.name.startsWith("the ") || step.name == "start") step.name else "the ${step.name}"
                DemoStep.Kind.explore -> "explored a new corner"
            }
        }
        /** "a, b and c". */
        fun list(words: List<String>): String = if (words.size < 2) words.firstOrNull() ?: "" else words.dropLast(1).joinToString(", ") + " and " + words.last()
    }
}
