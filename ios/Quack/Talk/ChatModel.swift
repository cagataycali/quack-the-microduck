import QuackKit
import SwiftUI

/// The shared conversation: loads what every channel said, sends messages and streams the answer.
/// Lives in `AppModel`, so an answer goes on while other screens are open.
@MainActor @Observable
final class ChatModel {
    enum Loading: Equatable { case never, loading, loaded, failed(String) }

    /// What the timeline shows, oldest first. A new word of the answer does not change it; see `answer`.
    private(set) var entries: [Conversation.Entry] = []
    private(set) var answer: Conversation.Answer?
    private(set) var answering = false
    private(set) var loading = Loading.never
    /// The newest answer has a tool in it that failed, perhaps because motion is off.
    private(set) var stumbled = false
    /// There is more to read above.
    private(set) var more = false
    /// Older lines are being put in above, so what is on screen must stay where it is.
    private(set) var prepending = false
    /// The last answer to this phone, for the Duck tab. It stays until it is tapped away or gets old.
    private(set) var latest: Conversation.Answer?
    /// The words of the suggestion that was tapped last, when they are not the ones that stood on it.
    private(set) var asked = ""
    /// What is being typed, the same in the Duck tab and in Talk.
    var draft = ""
    /// The next message takes along what the duck sees.
    var picture = false
    /// The keyboard should come up in Talk, because somebody wants to go on with the draft there.
    var writing = false
    /// The AprilTags that were picked, to know their names in the draft. Which ones are picked now, only the draft says.
    private var tags: [Int: AprilTag] = [:]
    /// Shows one channel only.
    var only: Channel? { didSet { if only != oldValue { publish(); fill() } } }

    @ObservationIgnored private var talk = Conversation()
    @ObservationIgnored private weak var source: Flock?
    @ObservationIgnored private var job: Task<Void, Never>?
    @ObservationIgnored private var refreshing = false
    @ObservationIgnored private var again = false
    @ObservationIgnored private var paging = false
    /// Somebody reached the top while older lines were on their way.
    @ObservationIgnored private var wantsOlder = false
    @ObservationIgnored private var drawing: Task<Void, Never>?
    @ObservationIgnored private var forgetting: Task<Void, Never>?

    private var flock: Flock? {
        let now = AppModel.shared.flock
        if source !== now { restart(now) }
        return now
    }
    /// Another dashboard has another conversation. Told at once, or the first look at the conversation would take away
    /// what was typed before it.
    func restart(_ flock: Flock?) {
        job?.cancel(); job = nil
        source = flock; talk = Conversation(); loading = .never; latest = nil; draft = ""; picture = false; only = nil; tags = [:]; writing = false
        publish()
    }

    // MARK: Picked tags

    /// Puts a tag into the draft, or takes it out again.
    func pick(_ tag: AprilTag) { meet([tag]); draft = TagMention.toggle(draft, tag) }
    func meet(_ found: [AprilTag]) { for tag in found { tags[tag.id] = tag } }
    var picked: [AprilTag] { TagMention.picked(draft, among: tags.values) }
    func unpick() { draft = TagMention.clear(draft, of: tags.values) }

    // MARK: Sending

    /// Sends a message to the agent. `picture` adds what the duck sees.
    func send(_ text: String, picture: Bool = false) {
        let text = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, let flock, !answering else { return }
        forgetting?.cancel(); asked = ""
        talk.send(text, picture: picture, newest: flock.lastChat)
        if only != nil, only != .chat { only = nil }
        publish()
        job = Task { await run(text, picture, flock) }
    }
    func send(_ chip: Chip) {
        guard !answering else { return }
        send(chip.say)
        if chip.say != chip.label { asked = chip.say }
    }
    /// Sends what is typed.
    func submit() {
        let text = draft, picture = picture
        guard !answering, !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty else { return }
        draft = ""; self.picture = false
        send(text, picture: picture)
    }
    /// Ends the answer. The duck itself is stopped with Stop.
    func cancel() { job?.cancel() }
    /// Asks again. Only a person does this: the duck may have moved already.
    func retry(_ id: String) {
        guard !answering, let old = talk.retry(id) else { return }
        send(old.text, picture: old.picture)
    }
    func dismiss(_ id: String) { talk.dismiss(id); publish() }
    func dismissLatest() { latest = nil }

    private func run(_ text: String, _ picture: Bool, _ flock: Flock) async {
        // The dashboard ends an answer whose listener has gone, so ask iOS for time when the app goes to the background.
        let app = UIApplication.shared, model = AppModel.shared
        var pass = UIBackgroundTaskIdentifier.invalid
        pass = app.beginBackgroundTask(withName: "Answer") { [weak self] in self?.job?.cancel(); app.endBackgroundTask(pass); pass = .invalid }
        model.awake.insert("chat")
        do {
            if let sharing = try await flock.api.unasked(message: text), await !model.allows(sharing) {
                // The words go back to where they were typed.
                if source === flock, let old = talk.takeBack() { draft = old.text; self.picture = old.picture }
            } else {
                for try await part in flock.api.ask(text, peer: try await connected(flock), picture: picture) {
                    talk.hear(part); draw()
                }
                if Task.isCancelled { talk.stop() } else { talk.finish() }
            }
        } catch {
            if Task.isCancelled || error is CancellationError { talk.stop() } else { talk.fail(error.localizedDescription) }
        }
        model.awake.remove("chat")
        if source === flock { publish(); refresh(); forgetLater() }
        if app.applicationState == .background, !model.keepsAwake { flock.stop() }
        if pass != .invalid { app.endBackgroundTask(pass) }
    }
    /// This connection's name on the dashboard. After a short loss of the link the message waits for it.
    private func connected(_ flock: Flock) async throws -> String {
        for _ in 0..<40 where flock.peer.isEmpty || flock.connection != .open {
            if flock.connection == .signedOut { throw QuackError.signedOut }
            try await Task.sleep(for: .milliseconds(200))
        }
        guard !flock.peer.isEmpty else { throw QuackError.unreachable }
        return flock.peer
    }
    private func forgetLater() {
        forgetting?.cancel()
        forgetting = Task { try? await Task.sleep(for: .seconds(30)); if !Task.isCancelled { withAnimation { latest = nil } } }
    }

    // MARK: History

    /// Loads what is new. Call it when `flock.lastChat` changes and when the conversation appears.
    func refresh() {
        guard let flock else { return }
        if refreshing { again = true; return }
        // A lower number than ours: the dashboard started over.
        if flock.lastChat > 0, flock.lastChat < talk.cursor { talk = Conversation() }
        refreshing = true
        if loading != .loaded { loading = .loading }
        Task {
            repeat {
                again = false
                let after = talk.cursor
                do {
                    let rows = try await flock.api.history(after: after)
                    guard source === flock else { break }
                    talk.take(newer: rows, after: after); loading = .loaded
                } catch { if loading != .loaded { loading = .failed(error.localizedDescription) } }
                publish()
            } while again
            refreshing = false
            fill()
        }
    }
    /// Without the Talk tab in view only a message of this phone is worth a look at the history.
    func settle() { if talk.isUnsettled, !answering { refresh() } }
    /// Loads older lines, and goes on while a filter leaves nothing new to see.
    func older() {
        if paging { wantsOlder = true; return }
        guard let flock, more, loading == .loaded, let first = talk.rows.first?.id else { return }
        paging = true; wantsOlder = false
        Task {
            var before = first
            let shown = entries.count
            for _ in 0..<8 {
                guard let rows = try? await flock.api.history(before: before), source === flock else { break }
                prepending = true
                talk.take(older: rows); publish()
                before = talk.rows.first?.id ?? 0
                if !talk.more || entries.count >= shown + (only == nil ? 1 : 12) { break }
            }
            // The list has to be laid out with the new lines before it may follow the bottom again.
            try? await Task.sleep(for: .milliseconds(120))
            prepending = false; paging = false
            if wantsOlder, source === flock { older() }
        }
    }
    /// With a filter the newest page may hold nothing to show.
    private func fill() { if only != nil, entries.count < 12, !paging { older() } }
    /// The newest lines are on screen, so the oldest can go.
    func trim() {
        guard !paging, talk.rows.count > 160 else { return }
        talk.trim(); publish()
    }

    // MARK: To the screen

    /// Words come faster than anybody reads; twenty times a second is smooth.
    private func draw() {
        guard drawing == nil else { return }
        drawing = Task { try? await Task.sleep(for: .milliseconds(50)); drawing = nil; publish() }
    }
    private func publish() {
        let entries = talk.entries(in: only), answer = talk.answer
        if self.entries != entries { self.entries = entries }
        if self.answer != answer { self.answer = answer }
        if let answer, latest != answer { latest = answer }
        if answering != talk.isAnswering { answering = talk.isAnswering }
        if more != talk.more { more = talk.more }
        let parts = answer?.parts ?? entries.last { $0.row.channel == "chat" }?.row.parts ?? []
        let stumbled = parts.contains { if case .tool(let tool) = $0 { return tool.ok == false }; return false }
        if self.stumbled != stumbled { self.stumbled = stumbled }
    }

    // MARK: What the duck sees

    /// The agent can look at a picture: a real model, and a duck with a camera.
    func canSee(_ flock: Flock) -> Bool {
        guard let agent = AppModel.shared.settings?.agent, agent.provider != "local", !agent.provider.isEmpty else { return false }
        return flock.calm.targets.contains { $0.live.camera }
    }
    var provider: String { AppModel.shared.settings?.agent?.current?.label ?? "the model" }
}
