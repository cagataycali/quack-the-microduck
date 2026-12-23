import QuackKit
import SwiftUI

/// Everything the ducks did, recorded: find a run, look at it again, say how it went, and share it for training.
/// Pushed inside another tab's NavigationStack, so it has none of its own.
struct RunsScreen: View {
    @Environment(Flock.self) private var flock
    @State private var shelf: RunShelf?
    var body: some View {
        Group { if let shelf { RunList(shelf: shelf) } else { ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity).background(Theme.stage) } }
            .navigationTitle("Runs").navigationBarTitleDisplayMode(.inline)
            .onAppear { if shelf == nil { API.tidy(); shelf = RunShelf(flock.api) } }
    }
}

private struct RunList: View {
    let shelf: RunShelf
    @Environment(AppModel.self) private var model
    @State private var open: Run?
    @State private var text = ""
    @State private var sheet: Sheet?
    @State private var sure: Sure?
    private enum Sheet: String, Identifiable { case settings, sync, export; var id: String { rawValue } }

    var body: some View {
        List {
            Section {
                if let info = shelf.info { RunState(info: info) { sheet = .settings } }
                filters.listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
            }
            .listRowBackground(Color.clear).listRowSeparator(.hidden)
            if let trouble = shelf.trouble {
                Section { Label { Text(trouble) } icon: { Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Theme.amber) }; Button("Try again") { Task { await shelf.refresh(); await shelf.search() } } }.listRowBackground(Theme.paper)
            }
            ForEach(shelf.days()) { day in
                Section {
                    ForEach(day.runs) { run in
                        Button { open = run } label: { RunRow(run: run) }
                            .swipeActions(edge: .trailing) { Button("Delete", systemImage: "trash") { delete(run) }.tint(Theme.stop) }
                            .swipeActions(edge: .leading) { Button("Success", systemImage: "hand.thumbsup.fill") { rate(run, "success") }.tint(Theme.green); Button("Failure", systemImage: "hand.thumbsdown.fill") { rate(run, "failure") }.tint(Theme.amber) }
                    }
                } header: { Text(name(day.date)) }
                .listRowBackground(Theme.paper)
            }
            if shelf.hasMore, shelf.trouble == nil {
                HStack { Spacer(); ProgressView(); Spacer() }.listRowBackground(Color.clear).listRowSeparator(.hidden)
                    .onAppear { Task { await shelf.more(); await shelf.search() } }.id(shelf.runs.count)
            }
        }
        .scrollContentBackground(.hidden).background(Theme.stage)
        .overlay { if shelf.shown.isEmpty, !shelf.loading, !shelf.hasMore, shelf.trouble == nil, shelf.info != nil { empty } else if shelf.info == nil, shelf.trouble == nil { ProgressView() } }
        .searchable(text: $text, prompt: "What it did, or what you wrote")
        .refreshable { await shelf.refresh() }
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu("More", systemImage: "ellipsis") {
                    Button(shelf.filter.isWide ? "Export all runs" : "Export these runs", systemImage: "square.and.arrow.up") { sheet = .export }.disabled((shelf.info?.count ?? 0) == 0)
                    if shelf.info?.canSync == true { Button("Send to Hugging Face", systemImage: "arrow.triangle.2.circlepath") { sheet = .sync }.disabled((shelf.info?.count ?? 0) == 0) }
                    Button("Recording settings", systemImage: "record.circle") { sheet = .settings }
                }
            }
        }
        .navigationDestination(item: $open) { RunPage(shelf: shelf, first: $0) }
        .sheet(item: $sheet) {
            switch $0 {
            case .settings: RunSettings(shelf: shelf)
            case .sync: SyncSheet(api: shelf.api, scope: .init(shelf))
            case .export: ExportSheet(api: shelf.api, scope: .init(shelf))
            }
        }
        .sure($sure)
        .task {
            await shelf.refresh()
            #if DEBUG
            let d = UserDefaults.standard
            if open == nil, let id = d.string(forKey: "run") { open = id == "first" ? shelf.runs.first : id == "video" ? shelf.runs.first { $0.images > 0 && $0.seconds > 3 } : shelf.runs.first { $0.id == id } }
            if let name = d.string(forKey: "runsheet") { sheet = Sheet(rawValue: name) }
            #endif
            // New runs arrive while somebody drives.
            while !Task.isCancelled { try? await Task.sleep(for: .seconds(6)); if !Task.isCancelled, open == nil { await shelf.refresh() } }
        }
        .task(id: text) {
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled, shelf.filter.text != text else { return }
            var f = shelf.filter; f.text = text; await shelf.choose(f)
        }
    }

    private var filters: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                chip("Duck", shelf.filter.duck, shelf.info?.ducks ?? [], name: { id in model.flock?.duck(id)?.name ?? id }) { $0.duck = $1 }
                chip("Outcome", shelf.filter.outcome, RunRating.all.map(\.id), name: { RunRating($0).title }) { $0.outcome = $1 }
                chip("Started by", shelf.filter.source, shelf.sources, name: RunRow.source) { $0.source = $1 }
            }
            .padding(.horizontal, 4)
        }
        .scrollIndicators(.hidden)
    }
    private func chip(_ title: String, _ now: String, _ all: [String], name: @escaping (String) -> String, set: @escaping (inout RunShelf.Filter, String) -> Void) -> some View {
        Menu {
            Picker(title, selection: Binding { now } set: { value in var f = shelf.filter; set(&f, value); Task { await shelf.choose(f) } }) {
                Text("All").tag("")
                ForEach(all, id: \.self) { Text(name($0)).tag($0) }
            }
        } label: {
            HStack(spacing: 5) { Text(now.isEmpty ? title : name(now)); Image(systemName: "chevron.down").font(.caption2.weight(.bold)) }
                .font(.subheadline.weight(.medium)).foregroundStyle(now.isEmpty ? Theme.ink : Theme.onGreen)
                .padding(.horizontal, 14).frame(minHeight: 36).background(now.isEmpty ? Theme.paper : Theme.green, in: .capsule)
        }
        .accessibilityLabel(title).accessibilityValue(now.isEmpty ? "All" : name(now))
    }
    @ViewBuilder private var empty: some View {
        if shelf.filter.isEmpty {
            ContentUnavailableView { Label("No runs yet", systemImage: "film.stack") } description: {
                Text(shelf.info?.enabled == true ? "Drive a duck or play a move. The run appears here to look at again and rate." : "Recording is off. Turn it on, and everything the ducks do is kept here.")
            } actions: { if shelf.info?.enabled == false { Button("Recording settings") { sheet = .settings }.buttonStyle(.glassProminent).tint(Theme.green).foregroundStyle(Theme.onGreen) } }
        } else {
            ContentUnavailableView { Label("No run fits", systemImage: "magnifyingglass") } actions: { Button("Show all runs") { text = ""; Task { await shelf.choose(.init()) } } }
        }
    }
    private func name(_ day: Date) -> String {
        Calendar.current.isDateInToday(day) ? "Today" : Calendar.current.isDateInYesterday(day) ? "Yesterday" : day.formatted(.dateTime.weekday(.wide).day().month())
    }
    private func rate(_ run: Run, _ outcome: String) {
        model.attempt { shelf.put(try await shelf.api.review(run.id, task: run.task, outcome: outcome, note: run.note)); return "Rated: \(RunRating(outcome).title.lowercased())" }
    }
    private func delete(_ run: Run) {
        sure = Sure(symbol: "trash.fill", title: "Delete this run?", text: "“\(run.name)” is deleted from the dashboard with its pictures, video and sound. It cannot be brought back.", button: "Delete") {
            model.attempt { try await shelf.delete(run.id); return "The run is deleted" }
        }
    }
}

/// How a run went, as a person rated it.
struct RunRating: Identifiable {
    let id: String
    init(_ id: String) { self.id = id }
    static let all = ["unrated", "success", "partial", "failure"].map(RunRating.init)
    var title: String { switch id { case "success": "Success"; case "partial": "Partly"; case "failure": "Failure"; default: "Not rated" } }
    var symbol: String { switch id { case "success": "hand.thumbsup.fill"; case "partial": "circle.lefthalf.filled"; case "failure": "hand.thumbsdown.fill"; default: "circle.dashed" } }
    var color: Color { switch id { case "success": Theme.green; case "partial": Theme.amber; case "failure": Theme.stop; default: Theme.sub } }
}

/// Whether it records, and what that takes.
private struct RunState: View {
    let info: Runs
    let open: () -> Void
    @Environment(AppModel.self) private var model
    var body: some View {
        let ducks = info.active.map { model.flock?.duck($0)?.name ?? $0 }
        Button(action: open) {
            HStack(spacing: 14) {
                Image(systemName: info.enabled ? "record.circle" : "pause.circle").font(.title2).foregroundStyle(!info.error.isEmpty ? Theme.amber : ducks.isEmpty ? info.enabled ? Theme.green : Theme.sub : Theme.stop)
                    .symbolEffect(.pulse, isActive: !ducks.isEmpty)
                VStack(alignment: .leading, spacing: 2) {
                    Text(!info.error.isEmpty ? info.error : !ducks.isEmpty ? "Recording \(ducks.formatted(.list(type: .and)))" : info.enabled ? "Ready to record" : "Recording is off").font(.headline).foregroundStyle(Theme.ink)
                    Text("\(info.count) \(info.count == 1 ? "run" : "runs") · \(CareWords.size(info.bytes)) used · \(CareWords.size(info.free)) free").font(.subheadline).foregroundStyle(Theme.sub)
                }
                Spacer(minLength: 8)
                Image(systemName: "slider.horizontal.3").foregroundStyle(Theme.green)
            }
            .padding(16).background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
        }
        .buttonStyle(.plain).listRowInsets(EdgeInsets()).accessibilityElement(children: .combine).accessibilityHint("Opens the recording settings")
    }
}

extension Run {
    /// Its title as a heading: commands arrive in small letters.
    var name: String { let t = title.isEmpty ? task : title; return t.isEmpty ? "Run" : t.prefix(1).uppercased() + t.dropFirst() }
}

struct RunRow: View {
    let run: Run
    @Environment(AppModel.self) private var model
    /// Who started it, in words. The dashboard has short names for them.
    static func source(_ s: String) -> String {
        switch s { case "manual": "Person"; case "chat": "Chat"; case "thinker": "Thinker"; case "guest": "Friend"; case "voice": "Voice"; default: CareWords.spoken(s) }
    }
    var body: some View {
        let rating = RunRating(run.outcome)
        HStack(spacing: 14) {
            Image(systemName: rating.symbol).foregroundStyle(rating.color).frame(width: 26).accessibilityLabel(rating.title)
            VStack(alignment: .leading, spacing: 3) {
                Text(run.name).font(.body.weight(.medium)).foregroundStyle(Theme.ink).lineLimit(2)
                Text([run.date.formatted(date: .omitted, time: .shortened), model.flock?.duck(run.duck)?.name ?? run.duck, RunRow.source(run.source), Replay.clock(run.seconds)].joined(separator: " · "))
                    .font(.footnote).foregroundStyle(Theme.sub)
                if !run.note.isEmpty { Text("“\(run.note)”").font(.footnote).foregroundStyle(Theme.sub).lineLimit(1) }
            }
            Spacer(minLength: 0)
            if run.images > 0 { Image(systemName: "video.fill").font(.caption).foregroundStyle(Theme.sub).accessibilityLabel("With pictures") }
        }
        .padding(.vertical, 4).contentShape(.rect).accessibilityElement(children: .combine)
    }
}
