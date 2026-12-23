import Foundation

/// What a message asks for, as far as a few rules can tell. The real agent is a language model; this one knows what people
/// ask of a duck most, and says so when it is lost.
struct DemoMind {
    enum Wish: Equatable {
        case stop, up, explore, photo, places, lifetime, trick, lost
        case status(warm: Bool), look(String), seen(String), go(String), play(GameName?), volume(Int)
        case remember(String), recall(String), forgetNote(String), find(String), learn(String), forgetMove(String)
        case steps([String])
        /// Something to answer with words alone. The words are in demo.json, under "talk".
        case talk(String)
    }
    /// The ducks it names, or all of them. Empty when it names nobody.
    var ducks: [String] = []
    var everyone = false
    var wish = Wish.lost

    /// `moves` are the names of all moves there are, `known` says whether a duck has learned one; `words` are other ways to say a step, from demo.json.
    init(_ text: String, flock: [String], faces: [String: DemoTrack], words: JSON, moves: [String] = [], known: (String) -> Bool) {
        var phrase = " " + text.lowercased().replacingOccurrences(of: "’", with: "'").replacingOccurrences(of: "[?!]+", with: " ", options: .regularExpression) + " "
        func cut(_ pattern: String) -> Bool {
            guard phrase.range(of: pattern, options: .regularExpression) != nil else { return false }
            phrase = phrase.replacingOccurrences(of: pattern, with: " ", options: .regularExpression); return true
        }
        // "Puddle hop" is a move, not a wish for Puddle.
        for move in moves.map({ $0.lowercased() }) where flock.contains(where: { move.contains($0.lowercased()) }) { phrase = phrase.replacingOccurrences(of: move, with: move.replacingOccurrences(of: " ", with: "_")) }
        for name in flock where cut("\\b(?:and )?\(NSRegularExpression.escapedPattern(for: name.lowercased()))(?:'s)?\\b,?") { ducks.append(name) }
        everyone = cut("\\b(?:everyone|everybody|all of you|all (?:the )?ducks|the (?:whole )?flock|both of you)\\b,?")
        while cut("^[ ,.]*(?:hey|ok|okay|please|now|so|well|(?:can|could|would|will) you|i want you to|i would like you to|i'd like you to|let's|go and|try to|and)\\b[ ,]*") {}
        _ = cut("\\b(?:please|for me|right now|quickly|slowly|a little bit|again)\\b")
        phrase = phrase.replacingOccurrences(of: "\\s+", with: " ", options: .regularExpression).trimmingCharacters(in: CharacterSet(charactersIn: " .,"))
        wish = Self.read(phrase, original: text, faces: faces, words: words, known: known)
    }

    private static func match(_ text: String, _ pattern: String) -> [String]? {
        guard let found = try? NSRegularExpression(pattern: "^(?:\(pattern))$", options: .caseInsensitive).firstMatch(in: text, range: NSRange(text.startIndex..., in: text)) else { return nil }
        return (0..<found.numberOfRanges).map { n in Range(found.range(at: n), in: text).map { String(text[$0]).trimmingCharacters(in: .whitespaces) } ?? "" }
    }
    private static func has(_ text: String, _ pattern: String) -> Bool { text.range(of: "\\b(?:\(pattern))\\b", options: .regularExpression) != nil }

    private static func read(_ p: String, original: String, faces: [String: DemoTrack], words: JSON, known: (String) -> Bool) -> Wish {
        if match(p, "(?:stop|halt|freeze|stay)(?: it| that| now| moving| there| everything| walking)?|stand still|don't move") != nil { return .stop }
        // What somebody wants remembered keeps its capitals.
        if let m = match(original.trimmingCharacters(in: .whitespacesAndNewlines), ".*?\\b(?:remember|note down|keep in mind)(?: that)? (.+)"), !p.hasPrefix("what"), !p.hasPrefix("do you") { return .remember(m[1]) }
        if has(p, "what do you (?:remember|know)|your notes|memory") || p == "notes" { return .recall(match(p, ".*\\babout (?:the |my )?(.+)")?[1] ?? "") }
        if let m = match(p, "forget (?:the |my |your )?(?:notes? )?(?:about |that )?(?:the )?(.+)") { return known(m[1]) ? .forgetMove(m[1]) : .forgetNote(m[1]) }
        if has(p, "temperature|warm|hot|heat|overheat\\w*") { return .status(warm: true) }
        if has(p, "battery|batteries|status|health|telemetry|feeling|charged?|how are you(?: all)?|how are things|how is everyone|how's it going|how do you do") { return .status(warm: false) }
        if has(p, "how far|how long|distance|lifetime|walked|how old|odometer") { return .lifetime }
        if let m = match(p, "(?:where (?:is|are|did you (?:last )?see)|where's|have you seen|when did you (?:last )?see|did you see|find) (?:the |my |a |an |any |some )?(cat|dog|person|people|book|books|chair|couch|sofa|cup|ball|tv|plant|potted plant|backpack|bag|laptop|bottle|clock|vase|bed)") { return .seen(thing(m[1])) }
        if has(p, "where are you|which places|what places|your places|your map|the map") { return .places }
        if let m = match(p, "(?:.*\\b(?:do|can|did) you )?see (?:a |an |the |my |any |some )?(.+)") { return .look(["", "now", "there", "here"].contains(m[1]) ? "" : thing(m[1])) }
        if let m = match(p, "is (?:the |my |a |there a |there an |there any |there )?(.+?) (?:home|here|there|in front of you|around|in the room)") { return .look(thing(m[1])) }
        if has(p, "what (?:do|can|did) you see|what's (?:there|in front|around|going on)|what is (?:there|in front|around|going on)|take a look|have a look|look around|show me (?:what you see|your view|the camera|the room|around)|who(?: is|'s) (?:there|that|here)|describe|your camera") { return .look("") }
        if match(p, "explore(?: .*)?|look for new places|(?:grow|make) (?:the|your) map") != nil { return .explore }
        if match(p, "(?:end|stop|quit) (?:the |your )?(?:game|playing|wandering|following)(?: .*)?|stop playing|game over|enough") != nil { return .play(nil) }
        for (game, pattern) in [(GameName.ball, "(?:play|chase|follow|kick)(?: with)?(?: the| some| a)? (?:ball|soccer|football)"), (.laser, "(?:play|chase|follow|track|catch)(?: with)?(?: the)? (?:laser|laser dot|dot)"),
                                (.solo, "(?:wander|roam|play alone|play|do your (?:own )?thing|go wild|be yourself|walk around)(?: around)?(?: by yourself)?"), (.theremin, "(?:play |be )?(?:the |a )?theremin"),
                                (.follow, "(?:follow|shadow|walk with|come with) (?:me|us)")] where match(p, pattern) != nil { return .play(game) }
        if match(p, "(?:take|make|snap)(?: a| your)? (?:photo|picture|selfie)(?: .*)?") != nil { return .photo }
        if let m = match(p, "(?:set |turn )?(?:the |your )?volume(?: up| down)?(?: to)? (\\d{1,3}) ?(?:%|percent)?"), let v = Int(m[1]) { return .volume(min(100, v)) }
        if match(p, "(?:be |speak )?(?:louder|loud|turn (?:it|the volume) up)") != nil { return .volume(90) }
        if match(p, "(?:be |speak )?(?:quieter|quiet|softer|turn (?:it|the volume) down)") != nil { return .volume(35) }
        if let m = match(p, "(?:find|search|search for|look for)(?: (?:new |public |some )?(?:moves?|tricks?|policies))?(?: for| like| about)? ?(.*)") { return .find(m[1]) }
        if let m = match(p, "(?:learn|install|teach)(?: yourself| to| how to| the| a)* (.+)") { return .learn(m[1].replacingOccurrences(of: "^(?:something|anything)?(?: ?new)?(?: ?(?:moves?|tricks?))?$| (?:moves?|tricks?)$", with: "", options: .regularExpression)) }
        if let steps = steps(p, faces: faces, words: words, known: known) { return steps.count == 1 ? place(steps[0]).map(Wish.go) ?? .steps(steps) : .steps(steps) }
        if has(p, "dance|party|boogie|trick|tricks|surprise me|show me something|do something|entertain|impress") { return .trick }
        if has(p, "(?:get|stand|wake)(?: back)? up|wake|start") { return .up }
        for (name, pattern) in [("thanks", "thanks?(?: you)?|thx|well done|good (?:job|duck|boy|girl)|great|nice|cute|love you|awesome"), ("night", "good ?night|bye|goodbye|see you|sleep well"), ("joke", "joke|funny|make me laugh"),
                                ("help", "help|what can (?:you|i) (?:do|say|ask)|how does this work|commands?"), ("who", "who are you|what are you|your names?|are you (?:real|a robot|alive|an? .+)|demo|simulated"),
                                ("hello", "hello|hi|hey|good (?:morning|afternoon|evening|day)|howdy|quack")] where has(p, pattern) { return .talk(name) }
        return p.isEmpty ? .talk("hello") : .lost
    }
    private static func place(_ step: String) -> String? { match(step, "(?:go|walk|head|navigate|return|move|come)(?: back| over)? to (?:the |your |my )?([^\\d].*)")?[1] }

    /// People say things in other words than the camera does.
    static func thing(_ word: String) -> String {
        let w = word.replacingOccurrences(of: "^(?:the |a |an |my |any )", with: "", options: .regularExpression)
        return ["someone": "person", "somebody": "person", "anyone": "person", "anybody": "person", "people": "person", "me": "person", "human": "person", "kitty": "cat", "miso": "cat", "sofa": "couch", "books": "book", "plant": "potted plant",
                "bag": "backpack", "anything": "", "something": ""][w] ?? w
    }

    /// "walk two steps forward and look left" as steps that a duck understands, or nil when any of it is something else.
    static func steps(_ text: String, faces: [String: DemoTrack], words: JSON, known: (String) -> Bool) -> [String]? {
        let numbers = ["one": "1", "two": "2", "three": "3", "four": "4", "five": "5", "six": "6", "ten": "10", "a": "1", "a few": "3", "some": "2"]
        var out: [String] = []
        for part in DemoStep.split(text) {
            var p = part.replacingOccurrences(of: "^(?:please |you |also |go and |go |finally |do |give me )+(?=\\w{3,} ?\\w*)", with: "", options: .regularExpression)
            if DemoMind.place(part) != nil || p.isEmpty || ["left", "right", "forward", "back", "to"].contains(p.split(separator: " ").first.map(String.init) ?? "") { p = part }
            for (word, digit) in numbers where word.count > 1 { p = p.replacingOccurrences(of: "\\b\(word)\\b(?= (?:steps?|seconds?|metres?|meters?|times?))", with: digit, options: .regularExpression) }
            if let m = match(p, "(?:walk|take|go|move|make)? ?(a|\\d+) (?:little |small |big )?(?:steps?|seconds?) ?(?:to the )?(forwards?|ahead|back|backwards?|left|right)?") { p = "walk \(m[2].isEmpty ? "forward" : m[2]) \(numbers[m[1]] ?? m[1])" }
            else if let m = match(p, "(walk|go|move|step) (forwards?|ahead|back|backwards?|left|right)?(?: for)? ?(a|\\d+) ?(?:steps?|seconds?|metres?|meters?|m)"), !m[3].isEmpty { p = "walk \(m[2].isEmpty ? "forward" : m[2]) \(numbers[m[3]] ?? m[3])" }
            else if let m = match(p, "(walk|go|move|step|turn|look|lean) (?:to (?:the|your) )?(\\w+)(?: a (?:bit|little)| around| to me)?"), ["left", "right", "forward", "back", "up", "down"].contains(m[2]) { p = "\(m[1]) \(m[2])" }
            p = p.replacingOccurrences(of: "^(?:the|a|your) (?=\\w)", with: "", options: .regularExpression)
            if let same = words[p].array?.compactMap(\.string) { out += same; continue }
            guard let step = try? DemoStep.read(p, faces: faces) else { return nil }
            // A word that no rule knows is a move, if anybody has learned it.
            guard step.kind != .move || known(p) else { return nil }
            out.append(p)
        }
        return out.isEmpty ? nil : out
    }

    /// What a duck did, in words: "walked forward". Nil for what nobody would mention.
    static func done(_ step: DemoStep) -> String? {
        let label = step.label.replacingOccurrences(of: " [0-9.]+ ?(?:s|°)$", with: "", options: .regularExpression)
        func rest(_ first: String) -> String { String(label.dropFirst(first.count)).trimmingCharacters(in: .whitespaces) }
        switch step.kind {
        case .wait: return nil
        case .head: return "looked " + rest("look")
        case .survey: return "looked all around"
        case .drive: return label.hasPrefix("turn") ? "turned " + rest("turn") : "walked " + rest("walk")
        case .pose: return label.hasPrefix("lean") ? "leaned " + rest("lean") : label.hasPrefix("crouch") || label == "squat" || label == "get low" ? "crouched" : label.hasPrefix("straight") || label.hasPrefix("stand straight") ? "straightened up" : "stretched"
        case .mouth: return label.hasPrefix("open") ? "opened the beak" : "closed the beak"
        case .light: return step.on ? "switched on \(label.hasPrefix("the ") ? label : "the " + label)" : "switched the light off"
        case .sound: return label == "chirp" ? "chirped" : label == "greet" ? "said hello" : "said “\(label)”"
        case .seat: return step.name == "sit" ? "sat down" : "stood up"
        case .express: return "made the \(label) face"
        case .move: return "did the \(label)"
        case .go: return "walked to " + (label.contains("(") ? String(label.drop { $0 != "(" }) : step.name.hasPrefix("the ") || step.name == "start" ? step.name : "the " + step.name)
        case .explore: return "explored a new corner"
        }
    }
    /// "a, b and c".
    static func list(_ words: [String]) -> String { words.count < 2 ? words.first ?? "" : words.dropLast().joined(separator: ", ") + " and " + words.last! }
}
