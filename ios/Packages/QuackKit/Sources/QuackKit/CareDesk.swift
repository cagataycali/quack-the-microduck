import Foundation
import Observation

/// Work with the robots' firmware that outlives a screen: an update goes on while you look at the map, and every page
/// shows its last answer at once when you come back.
@MainActor @Observable
public final class CareDesk {
    /// Something that is being done to a duck now.
    public struct Job: Identifiable, Hashable, Sendable {
        public let id = UUID()
        public var duck: String
        public var topic: CareTopic
        /// "Updating to 1.5.0"
        public var doing: String
        public var since = Date.now
    }
    /// How the last job of a page ended.
    public struct Note: Hashable, Sendable { public var text: String; public var bad: Bool }
    public struct Answer: Sendable { public var json: JSON; public var date: Date }

    public let flock: Flock
    public private(set) var jobs: [Job] = []
    private var notes: [String: Note] = [:]
    private var answers: [String: Answer] = [:]
    /// The page that is open now, so its results are not told twice.
    @ObservationIgnored public var open: CareTopic?
    /// Called when a job ends, so a screen elsewhere can say so.
    @ObservationIgnored public var onEnd: ((Job, Note) -> Void)?
    @ObservationIgnored private var tasks: [UUID: Task<Void, Never>] = [:]

    public init(_ flock: Flock) { self.flock = flock }
    private static var current: CareDesk?
    /// The desk of this dashboard. A new dashboard gets a new one.
    public static func of(_ flock: Flock) -> CareDesk {
        if let current, current.flock === flock { return current }
        current?.tasks.values.forEach { $0.cancel() }
        let desk = CareDesk(flock)
        current = desk
        return desk
    }

    // MARK: Asking

    private func key(_ duck: String, _ call: String, _ params: JSON) -> String { "\(duck) \(call) \(params.line)" }
    /// The last answer, for showing something before the new one comes.
    public func last(_ duck: String, _ call: String, _ params: JSON = [:]) -> Answer? { answers[key(duck, call, params)] }
    /// Puts an answer in place without asking again, after a change that said what it did.
    public func keep(_ json: JSON, for call: String, _ params: JSON = [:], of duck: String) { answers[key(duck, call, params)] = Answer(json: json, date: .now) }
    /// Asks the robot and remembers what it said.
    @discardableResult
    public func ask(_ duck: String, _ call: String, _ params: JSON = [:]) async throws -> JSON {
        let json = try await flock.api.patiently(duck, call, params, peer: flock.peer)
        keep(json, for: call, params, of: duck)
        return json
    }

    // MARK: Jobs

    public func job(_ duck: String, _ topic: CareTopic) -> Job? { jobs.first { $0.duck == duck && $0.topic == topic } }
    public func jobs(of duck: String) -> [Job] { jobs.filter { $0.duck == duck } }
    public func note(_ duck: String, _ topic: CareTopic) -> Note? { notes["\(duck) \(topic.rawValue)"] }
    public func clearNote(_ duck: String, _ topic: CareTopic) { notes["\(duck) \(topic.rawValue)"] = nil }

    /// Does something that goes on when the screen closes. One thing at a time per duck and page.
    /// `work` returns what to say at the end; an empty text says nothing.
    @discardableResult
    public func start(_ doing: String, _ duck: String, _ topic: CareTopic, _ work: @escaping @MainActor () async throws -> String) -> Bool {
        guard job(duck, topic) == nil else { return false }
        let job = Job(duck: duck, topic: topic, doing: doing)
        clearNote(duck, topic)
        jobs.append(job)
        tasks[job.id] = Task { [weak self] in
            var note: Note?
            do { let said = try await work(); if !said.isEmpty { note = Note(text: said, bad: false) } }
            catch is CancellationError {} catch { note = Note(text: error.localizedDescription, bad: true) }
            guard let self else { return }
            self.jobs.removeAll { $0.id == job.id }
            self.tasks[job.id] = nil
            if let note { self.notes["\(duck) \(topic.rawValue)"] = note; self.onEnd?(job, note) }
        }
        return true
    }
}

extension API {
    /// Calls the robot's firmware and waits as long as it takes, also through a tunnel, a lift or a locked phone: the
    /// dashboard keeps the job, so a lost answer to "is it done?" is only asked again.
    public func patiently(_ duck: String, _ name: String, _ params: JSON = [:], peer: String = "", pause: Duration = .seconds(2)) async throws -> JSON {
        try await wait(duck, for: try await call("POST", "/api/firmware/\(duck)", ["call": .string(name), "params": params, "peer": .string(peer)] as JSON, timeout: 40), pause: pause)
    }
    func wait(_ duck: String, for first: JSON, pause: Duration = .seconds(2)) async throws -> JSON {
        var answer = first, lost = 0
        while let job = answer["job"].string {
            try Task.checkCancellation()
            do {
                answer = try await get("/api/firmware/\(duck)/jobs/\(job)", timeout: 40)
                lost = 0
            } catch QuackError.unreachable {
                lost += 1
                guard lost < 60 else { throw QuackError.refused(CareWords.away) }
                try await Task.sleep(for: pause)
            } catch QuackError.refused(let why) where why == "That job is gone" {
                // It ended and told us, but the answer never arrived.
                throw QuackError.refused(CareWords.away)
            }
        }
        // `started` without a result: the robot went away in the middle, as it does when it restarts.
        return answer["result"]
    }

    // MARK: The robot's photos

    /// Fetches a photo from the robot to the dashboard, then from there. A small one comes quickly, a whole one can take a while over Bluetooth.
    public func photo(_ duck: String, _ name: String, small: Bool) async throws -> Data {
        let path = "/api/firmware/\(duck)/photos/\(name)", query = small ? ["preview": "1"] : [:]
        if let ready = try? await data(path, query: query, timeout: 20) { return ready }
        _ = try await patiently(duck, "photo.get", ["name": .string(name), "preview": .bool(small)])
        return try await data(path, query: query, timeout: 40)
    }
    /// The support report as a file's contents.
    public func supportReport(_ duck: String) async throws -> Data {
        let e = JSONEncoder(); e.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
        return try e.encode(await wait(duck, for: try await call("POST", "/api/firmware/\(duck)/report", timeout: 40)))
    }
}
