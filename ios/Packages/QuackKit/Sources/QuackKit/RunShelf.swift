import Foundation
import Observation

/// The recorded runs of a dashboard: pages of twenty, newest first, with filters. The dashboard filters by duck and
/// outcome; who started a run and the words in it are looked up here, in what is loaded.
@MainActor @Observable
public final class RunShelf {
    public struct Filter: Hashable, Sendable {
        public var duck = "", outcome = "", source = "", text = ""
        public init(duck: String = "", outcome: String = "", source: String = "", text: String = "") { self.duck = duck; self.outcome = outcome; self.source = source; self.text = text }
        /// Only these reach the dashboard, for exports and syncs too.
        public var isWide: Bool { duck.isEmpty && outcome.isEmpty }
        public var isLocal: Bool { !source.isEmpty || !words.isEmpty }
        public var isEmpty: Bool { isWide && !isLocal }
        var words: [Substring] { text.split(separator: " ") }
        public func fits(_ run: Run) -> Bool {
            guard source.isEmpty || run.source == source else { return false }
            let all = [run.task, run.title, run.note, run.reply, run.prompt, run.duck, run.source].joined(separator: " ")
            return words.allSatisfy { all.localizedCaseInsensitiveContains($0) }
        }
    }
    public struct Day: Hashable, Sendable, Identifiable { public var date: Date; public var runs: [Run]; public var id: Date { date } }

    public let api: API
    public private(set) var filter = Filter()
    /// Storage, recording settings and the number of runs that fit duck and outcome.
    public private(set) var info: Runs?
    public private(set) var runs: [Run] = []
    public private(set) var loading = false
    public private(set) var trouble: String?
    @ObservationIgnored private var round = 0

    public init(_ api: API) { self.api = api }

    /// More pages wait on the dashboard.
    public var hasMore: Bool { runs.count < (info?.count ?? 0) }
    public var shown: [Run] { filter.isLocal ? runs.filter(filter.fits) : runs }
    public func days(_ calendar: Calendar = .current) -> [Day] { Self.days(shown, calendar) }
    nonisolated static func days(_ runs: [Run], _ calendar: Calendar = .current) -> [Day] {
        Dictionary(grouping: runs) { calendar.startOfDay(for: $0.date) }.map { Day(date: $0.key, runs: $0.value.sorted { $0.ts > $1.ts }) }.sorted { $0.date > $1.date }
    }
    /// Who starts runs: a person here, an agent, a friend.
    public var sources: [String] { Array(Set(runs.map(\.source)).union(filter.source.isEmpty ? [] : [filter.source])).filter { !$0.isEmpty }.sorted() }

    public func choose(_ next: Filter) async {
        let wide = next.duck != filter.duck || next.outcome != filter.outcome
        filter = next
        if wide { round += 1; runs = []; info?.count = 0; await refresh() }
        await search()
    }
    /// Loads older pages until a local filter has something to show, or everything was looked at.
    public func search() async {
        let start = round
        while filter.isLocal, hasMore, shown.count < 20, start == round, trouble == nil, !Task.isCancelled { await more() }
    }
    public func refresh() async { await load(0) }
    public func more() async { if hasMore { await load(runs.count) } }

    private func load(_ offset: Int) async {
        let mine = round
        loading = true
        defer { if mine == round { loading = false } }
        do {
            let page = try await api.runs(offset: offset, duck: filter.duck, outcome: filter.outcome)
            guard mine == round else { return }
            runs = Self.merge(runs, page, at: offset)
            info = page; trouble = nil
        } catch is CancellationError {} catch { if mine == round { trouble = error.localizedDescription } }
    }
    /// Puts a page into the list. New runs push older ones onto later pages, so a page can repeat what is there; and what
    /// the first page no longer has, somebody deleted.
    nonisolated static func merge(_ old: [Run], _ page: Runs, at offset: Int) -> [Run] {
        var all = Dictionary(old.map { ($0.id, $0) }) { a, _ in a }
        if offset == 0 {
            let end = page.runs.count < page.count ? page.runs.last?.ts ?? .infinity : -.infinity
            let there = Set(page.runs.map(\.id))
            all = all.filter { $0.value.ts < end || there.contains($0.key) }
        }
        for run in page.runs { all[run.id] = run }
        return all.values.sorted { ($0.ts, $0.id) > ($1.ts, $1.id) }
    }

    // MARK: Changing

    public func put(_ run: Run) { if let i = runs.firstIndex(where: { $0.id == run.id }) { runs[i] = run } }
    public func delete(_ id: String) async throws {
        try await api.delete(run: id)
        runs.removeAll { $0.id == id }
        info?.count -= 1
    }
    public func set(enabled: Bool? = nil, camera: Bool? = nil, audio: Bool? = nil, text: Bool? = nil) async throws {
        guard var next = info else { return }
        next.enabled = enabled ?? next.enabled; next.camera = camera ?? next.camera; next.audio = audio ?? next.audio; next.text = text ?? next.text
        let before = info
        info = next
        do { try await api.runSettings(enabled: next.enabled, camera: next.camera, audio: next.audio, text: next.text) } catch { info = before; throw error }
    }
    /// The run after this one in the list, to go on rating.
    public func next(after id: String) -> Run? {
        let list = shown
        return list.firstIndex { $0.id == id }.flatMap { list.indices.contains($0 + 1) ? list[$0 + 1] : nil }
    }
}
