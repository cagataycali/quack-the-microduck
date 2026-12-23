import Foundation
import Observation

/// What Hugging Face answered to a search, page by page.
public struct HubSearch: Sendable, Equatable {
    public var text = ""
    public var rows: [Policy] = []
    public var more = false, loading = false
    public var trouble: String?
}

/// The moves library of one dashboard: the gallery, searches on the Hub, bookmarks and running lessons.
/// Screens only read finished lists from it.
@MainActor @Observable
public final class MovesLibrary {
    private static var current: MovesLibrary?
    /// One per connection, so a page that opens again finds its lesson still running.
    public static func of(_ flock: Flock) -> MovesLibrary {
        if let current, current.flock === flock { return current }
        let made = MovesLibrary(flock)
        current = made
        return made
    }

    public private(set) var gallery: Gallery?
    public private(set) var loading = false
    /// Why the newest gallery could not be loaded.
    public private(set) var trouble: String?
    /// The filtered gallery.
    public private(set) var shown: [GalleryMove] = []
    /// Events in the gallery, for the filter.
    public private(set) var events: [String] = []
    public var filter = GalleryFilter() { didSet { if filter != oldValue { sift(); if filter.text != oldValue.text { typed() } } } }
    /// More moves on the Hub for the words in the search field.
    public private(set) var hub = HubSearch() { didSet { gather() } }
    /// Pollen's own set for the duck, which is not in the gallery.
    public private(set) var official = HubSearch() { didSet { gather() } }
    /// The search for moves that start sitting looks through the Hub page by page.
    public private(set) var further = HubSearch() { didSet { gather() } }
    /// The three searches as cards: without what the gallery shows already, Pollen's set, and the ones that start sitting.
    public private(set) var found: [GalleryMove] = []
    public private(set) var officials: [GalleryMove] = []
    public private(set) var sitting: [GalleryMove] = []
    public private(set) var saved: Set<String>

    @ObservationIgnored public let flock: Flock
    @ObservationIgnored private let shelf: GalleryShelf
    @ObservationIgnored private let store: UserDefaults
    @ObservationIgnored private var typing: Task<Void, Never>?
    @ObservationIgnored private var details: [String: (at: ContinuousClock.Instant, found: [Policy])] = [:]
    @ObservationIgnored private var trainers: [String: MoveTrainer] = [:]
    private static let marks = "moves.saved"

    public init(_ flock: Flock, shelf: GalleryShelf? = nil, store: UserDefaults = .standard) {
        self.flock = flock; self.store = store
        self.shelf = shelf ?? GalleryShelf(flock.api.dashboard)
        saved = Set(store.stringArray(forKey: Self.marks) ?? [])
    }

    // MARK: The gallery

    /// Shows the kept gallery at once and asks for a new one when it is older than a day.
    public func open() async {
        if gallery == nil, let kept = await shelf.load() { show(kept) }
        if let gallery, Date.now.timeIntervalSince(gallery.fetched) < GalleryShelf.day { return }
        await refresh()
    }
    public func refresh() async {
        guard !loading else { return }
        loading = true
        defer { loading = false }
        do {
            let new = try await flock.api.library()
            guard !new.moves.isEmpty else { throw QuackError.refused("The gallery is empty.") }
            trouble = nil
            show(new)
            // A gallery from the dashboard's memory is not worth a day.
            if !new.stale { await shelf.save(new) }
        } catch is CancellationError {} catch { trouble = error.localizedDescription }
    }
    private func show(_ new: Gallery) {
        gallery = new
        events = Set(new.moves.map(\.event)).subtracting([""]).sorted()
        sift()
    }
    private func sift() {
        var plain = filter
        plain.seated = false
        shown = filter.seated ? [] : plain.apply(to: gallery?.moves ?? [], saved: saved)
        gather()
    }
    public func clip(_ repo: String) -> Clip? { gallery?.clips[repo] ?? gallery?.moves.first { $0.id == repo }?.clip }
    public func card(_ policy: Policy) -> GalleryMove { GalleryMove(policy, clip: clip(policy.repo)) }

    public func toggleSaved(_ id: String) {
        if saved.remove(id) == nil { saved.insert(id) }
        store.set(saved.sorted(), forKey: Self.marks)
        sift()
    }

    // MARK: The Hub

    private func gather() {
        var words = GalleryFilter()
        words.text = filter.text; words.gear = filter.gear
        let here = Set(shown.map(\.repo))
        let new = (found: hub.rows.filter { !here.contains($0.repo) }.map(card).filter { filter.gear != .feet || !$0.rollers },
                   officials: words.apply(to: official.rows.map(card)), sitting: words.apply(to: further.rows.filter(\.seated).map(card)))
        if found != new.found { found = new.found }
        if officials != new.officials { officials = new.officials }
        if sitting != new.sitting { sitting = new.sitting }
    }
    private func typed() {
        typing?.cancel()
        let text = filter.text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard text.count > 2 else { hub = HubSearch(); return }
        hub = HubSearch(text: text, loading: true)
        typing = Task {
            // Every search makes the dashboard read many files from the Hub, so wait for a pause.
            try? await Task.sleep(for: .milliseconds(600))
            guard !Task.isCancelled else { return }
            await load(\.hub, text)
        }
    }
    public func moreFound() async { await load(\.hub, hub.text) }
    public func openOfficial() async { if official.rows.isEmpty { await load(\.official, Hub.official) } }
    /// The gallery does not say which moves start sitting; only each move's own manifest does. They are rare, so this goes
    /// on for a few pages until it finds one more.
    public func lookFurther() async {
        guard !further.loading else { return }
        let before = sitting.count
        for _ in 0..<4 {
            await load(\.further, "")
            if sitting.count > before || !further.more || further.trouble != nil || Task.isCancelled { return }
        }
    }

    private func load(_ search: ReferenceWritableKeyPath<MovesLibrary, HubSearch>, _ text: String) async {
        self[keyPath: search].text = text
        self[keyPath: search].loading = true
        self[keyPath: search].trouble = nil
        do {
            let page = try await flock.api.searchMoves(String(text.prefix(193)), skip: self[keyPath: search].rows.count)
            guard self[keyPath: search].text == text else { return }
            let known = Set(self[keyPath: search].rows.map(\.id))
            self[keyPath: search].rows += page.moves.filter { !known.contains($0.id) }
            self[keyPath: search].more = page.more && !page.moves.isEmpty
        } catch is CancellationError { return } catch {
            guard self[keyPath: search].text == text else { return }
            self[keyPath: search].trouble = error.localizedDescription
        }
        self[keyPath: search].loading = false
    }

    /// The moves in a repository, with everything needed to run them.
    public func policies(_ repo: String) async throws -> [Policy] {
        if let kept = details[repo], ContinuousClock.now - kept.at < .seconds(600) { return kept.found }
        var found: [Policy] = []
        while true {
            let page = try await flock.api.searchMoves(repo, skip: found.count)
            found += page.moves
            if !page.more || page.moves.isEmpty || found.count > 200 { break }
        }
        details[repo] = (.now, found)
        return found
    }

    // MARK: Lessons

    public func trainer(for policy: Policy) -> MoveTrainer {
        if let trainer = trainers[policy.source] { return trainer }
        let made = MoveTrainer(policy, flock: flock)
        trainers[policy.source] = made
        return made
    }
    /// A lesson that runs now, also when its page is closed.
    public var teaching: MoveTrainer? { trainers.values.first(where: \.isTeaching) }
}
