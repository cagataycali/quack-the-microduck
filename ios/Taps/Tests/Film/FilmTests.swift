import XCTest

/// Films and photographs the app while a finger uses it. `scripts/film.sh` runs this and holds the camera; without it the case skips.
/// What happens is written in AppStore/film/takes/*.txt, so that a film can be changed without building anything.
/// AppStore/film/README.md explains the words.
@MainActor final class FilmTests: AppCase {
    private var folder = URL(filePath: "/")
    private var notes: [[String: Any]] = [], rolling: String?
    private var spots: [String: (at: CGPoint, wide: CGFloat)] = [:]
    private var moving: Task<Void, Error>?
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    override func setUp() async throws {
        try await super.setUp()
        guard let path = env("FILM") else { throw XCTSkip("scripts/film.sh runs this") }
        folder = URL(filePath: path)
    }

    // One test for each file of takes, so that the next goes on when one breaks off.
    func test01() async throws { try await play(1) }
    func test02() async throws { try await play(2) }
    func test03() async throws { try await play(3) }
    func test04() async throws { try await play(4) }
    func test05() async throws { try await play(5) }
    func test06() async throws { try await play(6) }
    func test07() async throws { try await play(7) }
    func test08() async throws { try await play(8) }
    func test09() async throws { try await play(9) }
    func test10() async throws { try await play(10) }
    func test11() async throws { try await play(11) }
    func test12() async throws { try await play(12) }
    private func play(_ number: Int) async throws {
        let all = (env("FILM_TAKES") ?? "").split(separator: " ").map(String.init)
        guard number <= all.count else { throw XCTSkip("There are only \(all.count)") }
        let name = all[number - 1]
        for line in try String(contentsOf: folder.appending(path: name + ".txt"), encoding: .utf8).split(separator: "\n").map({ $0.trimmingCharacters(in: .whitespaces) }) where !line.isEmpty && !line.hasPrefix("#") {
            do { try await act(line) } catch {
                if rolling != nil { rolling = nil; try await tell("", "cut", wait: "done") }
                try? await tell("trouble-\(name)", "photo", wait: "photographed")
                print("TREE \(name)\n\(app.debugDescription)\nEND")
                throw Trouble(description: "\(name): “\(line)”: \(error)")
            }
        }
        print("PLAYED \(name) .")
    }
    private struct Trouble: Error, CustomStringConvertible { var description: String }

    private func act(_ line: String) async throws {
        var words = line.split(separator: " ").map(String.init)
        let what = words.removeFirst(), rest = words.joined(separator: " ")
        switch what {
        case "open": try await open(words)
        case "wait": try await wait(Double(rest) ?? 1)
        case "find": spots[words[0]] = try await find(words[1], words.dropFirst(2).joined(separator: " "))
        // Until these words appear, or until they are gone. Better than seconds, because a Mac is not always equally fast.
        case "until", "gone":
            let words = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", rest)).firstMatch, wanted = what == "until", end = Date() + 25
            while words.exists != wanted {
                guard Date() < end else { throw Trouble(description: "“\(rest)” \(wanted ? "did not appear" : "stayed")") }
                try await wait(0.15)
            }
        // A busy Mac makes the app lose its picture for a moment, and then it says so. Such a take is played again.
        case "never":
            if app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", rest)).firstMatch.exists { throw Trouble(description: "“\(rest)” is on the screen") }
        case "point": spots[words[0]] = (CGPoint(x: app.frame.width * (Double(words[1]) ?? 0), y: app.frame.height * (Double(words[2]) ?? 0)), app.frame.width)
        case "press":
            let at = try spot(words[0]); try await hand([.hold(at, for: words.count > 1 ? Double(words[1]) ?? 0.11 : 0.11)]).value
        case "hand": try await hand(try ways(rest)).value
        case "begin": moving = hand(try ways(rest))
        case "finish": try await moving?.value; moving = nil
        case "type":
            // One letter after another, as fast as a person who types well.
            for letter in rest { app.typeText(String(letter)); if rolling != nil { try await wait(0.02) } }
        case "take":
            notes = []; try await tell(words[0], "roll", wait: "rolling"); rolling = words[0]
        case "mark": note(["mark": words[0], "at": Date().timeIntervalSince1970])
        case "cut":
            guard let name = rolling else { throw Trouble(description: "Nothing is filmed") }
            rolling = nil
            try JSONSerialization.data(withJSONObject: ["wide": app.frame.width, "tall": app.frame.height, "notes": notes] as [String: Any], options: [.sortedKeys]).write(to: folder.appending(path: name + ".notes.json"))
            try await tell(name, "cut", wait: "done")
        case "photo":
            let size = app.frame.size
            try words.dropFirst().map { let at = try spot($0); return "finger=\(at.x / size.width),\(at.y / size.height)" }.joined(separator: "\n").write(to: folder.appending(path: words[0] + ".fingers"), atomically: true, encoding: .utf8)
            try await tell(words[0], "photo", wait: "photographed")
        case "home": XCUIDevice.shared.press(.home)
        case "turn": XCUIDevice.shared.orientation = rest == "sideways" ? .landscapeLeft : .portrait
        case "swipe": (words.last == "home" ? springboard : app).swipeLeft()
        case "dashboard": try await tell("dashboard", "need", wait: "ready")
        case "tree": print("TREE \(rest)\n\((rest == "home" ? springboard : app).debugDescription)\nEND")
        case "close": app.terminate()
        default: throw Trouble(description: "There is no word “\(what)”")
        }
    }

    // MARK: The app

    /// open <screen> [duck=Biscuit] [scenes=armed] [launch arguments]: the demo flock. `duck=all` shows all, `duck=-` leaves it.
    private func open(_ words: [String]) async throws {
        var duck = "Biscuit", scenes = "armed", more: [String] = []
        for word in words.dropFirst() {
            if word.hasPrefix("duck=") { duck = String(word.dropFirst(5)) } else if word.hasPrefix("scenes=") { scenes = String(word.dropFirst(7)) } else { more.append(word.replacingOccurrences(of: "_", with: " ")) }
        }
        app.terminate()
        // The status bar says 9:41, so the times in the app should too: a time zone in which it is 9:41 now.
        let now = Calendar(identifier: .iso8601).dateComponents(in: .gmt, from: Date())
        var ahead = 9 * 60 + 41 - ((now.hour ?? 0) * 60 + (now.minute ?? 0))
        if ahead < -14 * 60 { ahead += 24 * 60 }
        app.launchEnvironment["TZ"] = String(format: "GMT%@%02d%02d", ahead < 0 ? "-" : "+", abs(ahead) / 60, abs(ahead) % 60)
        // "fresh" is the app as somebody finds it who just installed it.
        if words[0] == "fresh" { app.launchArguments = ["-demo", "NO", "-fresh", "YES"] + more; app.launch(); return }
        demo(at: words[0], (scenes == "-" ? [] : ["-demoScene", scenes]) + more)
        guard duck != "-" else { return }
        let name = duck == "all" ? "All ducks" : duck
        let picker = app.buttons.matching(NSPredicate(format: "label == 'All ducks' OR label MATCHES '[0-9] of [0-9] ducks' OR label BEGINSWITH 'Biscuit,' OR label BEGINSWITH 'Puddle,' OR label BEGINSWITH 'Plum,'")).firstMatch
        guard picker.waitForExistence(timeout: 40) else { throw Trouble(description: "The duck menu is not there") }
        guard !picker.label.hasPrefix(name) else { return }
        if duck == "all" {
            picker.tap()
            var row: XCUIElement?
            for _ in 0..<20 where row == nil {
                try await wait(0.3)
                row = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", name)).allElementsBoundByIndex.last(where: \.isHittable)
            }
            guard let row else { throw Trouble(description: "\(name) is not in the menu") }
            row.tap()
        } else {
            // The menu's rows have the same names as others on the screen, and the app's own link needs no menu.
            app.open(URL(string: "quack://duck/\(duck.lowercased())/\(words[0])")!)
        }
        for _ in 0..<40 { try await wait(0.25); if picker.exists, picker.label.hasPrefix(name) { return } }
        throw Trouble(description: "\(name) was not chosen")
    }
    /// button, starts (a button whose name starts so), tab, image, other, text or any; with `home:` in front, on the Home Screen.
    private func find(_ kind: String, _ label: String) async throws -> (CGPoint, CGFloat) {
        let away = kind.hasPrefix("home:"), from = away ? springboard : app, kind = away ? String(kind.dropFirst(5)) : kind
        let has = NSPredicate(format: "label CONTAINS %@", label)
        let one: XCUIElement = switch kind {
        case "button": from.buttons[label].firstMatch
        case "starts": from.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", label)).firstMatch
        case "tab": from.tabBars.buttons[label].firstMatch.exists ? from.tabBars.buttons[label].firstMatch : from.buttons[label].firstMatch
        case "image": from.images.matching(has).firstMatch
        case "text": from.staticTexts.matching(has).firstMatch
        case "field": from.textFields.firstMatch.exists ? from.textFields.firstMatch : from.searchFields.firstMatch.exists ? from.searchFields.firstMatch : from.textViews.firstMatch
        case "cell": from.cells.matching(has).firstMatch
        case "switch": from.switches.matching(has).firstMatch
        case "other": from.otherElements[label].firstMatch
        default: from.descendants(matching: .any).matching(has).firstMatch
        }
        guard one.waitForExistence(timeout: 12) else { throw Trouble(description: "Not on the screen: \(kind) \(label)") }
        return (CGPoint(x: one.frame.midX, y: one.frame.midY), one.frame.width)
    }

    // MARK: Fingers

    /// "walk" or "walk*0.1,-0.3": a place that was found, moved by shares of its width.
    private func spot(_ words: String) throws -> CGPoint {
        let parts = words.split(separator: "*", maxSplits: 1).map(String.init)
        guard let known = spots[parts[0]] else { throw Trouble(description: "“\(parts[0])” was not found before") }
        let by = parts.count > 1 ? parts[1].split(separator: ",").compactMap { Double($0) } : [0, 0]
        guard by.count == 2 else { throw Trouble(description: "Write two shares: \(words)") }
        return CGPoint(x: known.at.x + by[0] * known.wide, y: known.at.y + by[1] * known.wide)
    }
    /// "walk 0 | walk*0,-0.3 0.4 | walk*0,-0.3 3 & turn 1 | …": stops with their seconds, `&` between fingers.
    private func ways(_ words: String) throws -> [Way] {
        try words.components(separatedBy: " & ").map { finger in
            Way.along(try finger.components(separatedBy: " | ").map { stop in
                let parts = stop.split(separator: " ").map(String.init)
                guard parts.count == 2, let when = Double(parts[1]) else { throw Trouble(description: "A stop is a place and seconds: \(stop)") }
                return (try spot(parts[0]), when)
            })
        }
    }
    private var sideways: Bool { app.frame.width > app.frame.height && XCUIDevice.shared.orientation.isLandscape }
    /// iPhone Duo, open and upright. Its inside is a display of its own, and fingers on it are counted from the opposite corner (measured on the map).
    private var turnedBook: Bool { app.frame.size == CGSize(width: 669, height: 951) }
    private func play(_ ways: [Way], as side: UIInterfaceOrientation) -> Task<Void, Error> {
        let fingers = ways.map { way in
            let finger = Finger()
            finger.points = way.stops.map { NSValue(cgPoint: $0.at) }; finger.times = way.stops.map { NSNumber(value: $0.when) }
            return finger
        }
        return Task { try await withCheckedThrowingContinuation { (done: CheckedContinuation<Void, Error>) in
            Fingers.play(fingers, orientation: side, display: turnedBook ? 3 : 0) { if let error = $0 { done.resume(throwing: error) } else { done.resume() } }
        } }
    }
    /// Plays the fingers and writes their ways down, so that the cut can show where they touch.
    private func hand(_ ways: [Way]) -> Task<Void, Error> {
        let now = Date().timeIntervalSince1970
        for way in ways { note(["finger": way.stops.map { [$0.at.x, $0.at.y, now + $0.when] }]) }
        let job = sideways ? play(ways.map { way in
            // Fingers are counted from the corner that is the top left when the iPad stands upright.
            Way(stops: way.stops.map { (CGPoint(x: app.frame.height - $0.at.y, y: $0.at.x), $0.when) })
        }, as: .portrait) : turnedBook ? play(ways.map { way in Way(stops: way.stops.map { (CGPoint(x: app.frame.width - $0.at.x, y: app.frame.height - $0.at.y), $0.when) }) }, as: .portrait) : play(ways), long = ways.compactMap(\.stops.last?.when).max() ?? 0
        Task { _ = try? await job.value; print(String(format: "HAND %.1f s, took %.1f s, %d stops", long, Date().timeIntervalSince1970 - now, ways.map(\.stops.count).max() ?? 0)) }
        return job
    }

    // MARK: The camera, which scripts/film.sh holds

    private func note(_ one: [String: Any]) { if rolling != nil { notes.append(one) } }
    private func tell(_ name: String, _ what: String, wait answer: String) async throws {
        try Data().write(to: folder.appending(path: "\(name).\(what)"))
        let sign = folder.appending(path: "\(name).\(answer)").path
        for _ in 0..<2400 {
            if FileManager.default.fileExists(atPath: sign) { try? FileManager.default.removeItem(atPath: sign); return }
            try await wait(0.025)
        }
        throw Trouble(description: "scripts/film.sh did not answer \(name).\(what)")
    }
}

private extension Way {
    /// Soft at both ends of every stretch, as a thumb is.
    static func along(_ points: [(CGPoint, Double)]) -> Way {
        var stops: [(at: CGPoint, when: Double)] = [(points[0].0, points[0].1)]
        for (a, b) in zip(points, points.dropFirst()) {
            let n = max(1, Int((b.1 - a.1) * (a.0 == b.0 ? 8 : 60)))
            for i in 1...n {
                let t = Double(i) / Double(n), soft = t * t * (3 - 2 * t)
                // Nobody holds a thumb perfectly still.
                let shake = 0.5 * sin((a.1 + (b.1 - a.1) * t) * 7)
                stops.append((CGPoint(x: a.0.x + (b.0.x - a.0.x) * soft + shake, y: a.0.y + (b.0.y - a.0.y) * soft - shake), a.1 + (b.1 - a.1) * t))
            }
        }
        return Way(stops: stops)
    }
}
