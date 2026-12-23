import QuackKit
import SwiftUI

/// One run: look at it again, see why it went as it did, and say how it was.
struct RunPage: View {
    let shelf: RunShelf
    @State private var run: Run
    @State private var player: RunPlayer?
    @State private var trouble: String?
    @State private var round = 0
    @State private var sheet: Sheet?
    @State private var sure: Sure?
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Environment(\.horizontalSizeClass) private var width
    private enum Sheet: String, Identifiable { case export, sync; var id: String { rawValue } }

    init(shelf: RunShelf, first: Run) { self.shelf = shelf; _run = State(initialValue: first) }

    var body: some View {
        ScrollViewReader { reader in
            ScrollView {
                VStack(spacing: 16) {
                    if let player { content(player) }
                    else if let trouble { ContentUnavailableView { Label("This run did not open", systemImage: "film.stack") } description: { Text(trouble) } actions: { Button("Try again") { round += 1 } }.padding(.top, 60) }
                    else { ProgressView("Opening the run…").padding(.top, 120) }
                }
                .padding(16).id("top")
            }
            .onChange(of: run.id) { withAnimation { reader.scrollTo("top", anchor: .top) } }
        }
        .background(Theme.stage).pictured()
        .navigationTitle(run.date.formatted(date: .abbreviated, time: .shortened)).navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Menu("More", systemImage: "ellipsis") {
                    Button("Export this run", systemImage: "square.and.arrow.up") { sheet = .export }
                    if shelf.info?.canSync == true { Button("Send to Hugging Face", systemImage: "arrow.triangle.2.circlepath") { sheet = .sync } }
                    Divider()
                    Button("Delete run", systemImage: "trash", role: .destructive) { delete() }
                }
            }
        }
        .sheet(item: $sheet) { if $0 == .export { ExportSheet(api: shelf.api, scope: .init(run)) } else { SyncSheet(api: shelf.api, scope: .init(run)) } }
        .sure($sure)
        .task(id: "\(run.id) \(round)") { await open() }
        .onDisappear { player?.close() }
    }

    @ViewBuilder private func content(_ player: RunPlayer) -> some View {
        let duck = model.flock?.duck(run.duck)
        if width == .regular {
            HStack(alignment: .top, spacing: 16) {
                VStack(spacing: 16) { RunStage(player: player, name: duck?.name ?? run.duck, color: duck?.color ?? .cream); RunNow(player: player); RunCharts(player: player) }
                VStack(spacing: 16) { about; review; RunSteps(player: player) }.frame(maxWidth: 420)
            }
        } else {
            about
            RunStage(player: player, name: duck?.name ?? run.duck, color: duck?.color ?? .cream)
            RunNow(player: player)
            review
            RunSteps(player: player)
            RunCharts(player: player)
        }
    }
    private var review: some View {
        RunReview(shelf: shelf, run: run, saved: { run = $0 }, next: shelf.next(after: run.id).map { next in { run = next } }).id(run.id)
    }
    private var about: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(run.name).font(.title2.bold()).fontDesign(.rounded).accessibilityAddTraits(.isHeader)
            Text([model.flock?.duck(run.duck)?.name ?? run.duck, run.mode == "sim" ? "Simulated" : "Real", RunRow.source(run.source), Replay.clock(run.seconds)].joined(separator: " · ")).font(.subheadline).foregroundStyle(Theme.sub)
            if !run.prompt.isEmpty, run.prompt != run.task { Text("“\(run.prompt)”").foregroundStyle(Theme.sub).padding(.top, 2) }
            if !run.reply.isEmpty { MarkdownText(run.reply).padding(12).frame(maxWidth: .infinity, alignment: .leading).background(Theme.mint, in: .rect(cornerRadius: 14)).padding(.top, 4) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func open() async {
        guard player?.detail.run.id != run.id else { return }
        player?.close(); player = nil; trouble = nil
        do { player = RunPlayer(try await shelf.api.detail(run: run.id), api: shelf.api) }
        catch is CancellationError {} catch { trouble = error.localizedDescription }
        #if DEBUG
        if let at = UserDefaults.standard.string(forKey: "runAt").flatMap(Double.init) { player?.seek(at) }
        if let look = UserDefaults.standard.string(forKey: "runLook").flatMap(RunPlayer.Look.init) { player?.look = look }
        #endif
    }
    private func delete() {
        let id = run.id
        sure = Sure(symbol: "trash.fill", title: "Delete this run?", text: "It is deleted from the dashboard with its pictures, video and sound. It cannot be brought back.", button: "Delete") {
            model.attempt { try await shelf.delete(id); dismiss(); return "The run is deleted" }
        }
    }
}

/// What the duck did and saw at the playhead, with one bar for everything.
private struct RunStage: View {
    let player: RunPlayer
    let name: String
    let color: Shell
    var body: some View {
        @Bindable var player = player
        VStack(spacing: 14) {
            (player.look == .twin ? Theme.stage : Color.black).aspectRatio(4 / 3, contentMode: .fit)
                .overlay {
                    switch player.look {
                    case .twin: Twin(player: player, name: name, color: color)
                    case .camera:
                        if let picture = player.picture { Image(uiImage: picture).resizable().scaledToFit().accessibilityLabel("What \(name) saw") } else { ProgressView().tint(.white) }
                    case .video:
                        if let video = player.video { RunVideo(player: video).accessibilityLabel("Video of the run") } else if player.trouble == nil { ProgressView(player.loading ?? "Loading the video…").tint(.white).foregroundStyle(.white) }
                    }
                }
                .clipShape(.rect(cornerRadius: 16))
            if player.looks.count > 1 {
                Picker("Show", selection: $player.look) { ForEach(player.looks) { Text($0 == .twin ? "3D" : $0 == .camera ? "Camera" : "Video").tag($0) } }.pickerStyle(.segmented)
            }
            if let trouble = player.trouble { Label(trouble, systemImage: "exclamationmark.triangle.fill").font(.footnote).foregroundStyle(Theme.amberText) }
            Scrubber(player: player)
        }
        .padding(14).background(Theme.paper, in: .rect(cornerRadius: 24))
    }

    private struct Twin: View {
        let player: RunPlayer
        let name: String
        let color: Shell
        var body: some View { TwinView(duck: player.detail.duck(at: player.t, name: name, color: color)) }
    }
    private struct Scrubber: View {
        let player: RunPlayer
        var body: some View {
            VStack(spacing: 2) {
                Slider(value: Binding { player.t } set: { player.seek($0) }, in: 0...max(player.end, 0.1)) { editing in if editing { player.pause() } }
                    .tint(Theme.green).accessibilityLabel("Position").accessibilityValue("\(Int(near: player.t)) of \(Int(near: player.end)) seconds")
                HStack {
                    Text(Replay.clock(player.t)).frame(minWidth: 44, alignment: .leading)
                    Spacer()
                    Text(Replay.clock(player.end)).frame(minWidth: 44, alignment: .trailing)
                }
                .font(.footnote).monospacedDigit().foregroundStyle(Theme.sub)
                HStack(spacing: 28) {
                    Button { player.seek(player.t - 5) } label: { Image(systemName: "gobackward.5").font(.title3).frame(width: 48, height: 48) }.foregroundStyle(Theme.sub).accessibilityLabel("Back five seconds")
                    Button { player.toggle() } label: { Image(systemName: player.playing ? "pause.fill" : "play.fill").font(.title2).frame(width: 60, height: 60).contentTransition(.symbolEffect(.replace)) }
                        .buttonStyle(.plain).foregroundStyle(Theme.onGreen).background(Theme.green, in: .circle).accessibilityLabel(player.playing ? "Pause" : "Play")
                    if player.canHear {
                        Button { player.toggleSound() } label: { Image(systemName: player.sound == nil ? "speaker.slash.fill" : "speaker.wave.2.fill").font(.title3).frame(width: 48, height: 48) }
                            .foregroundStyle(player.sound == nil ? Theme.sub : Theme.green).accessibilityLabel(player.sound == nil ? "Play the recorded sound" : "Sound off")
                    } else { Color.clear.frame(width: 48, height: 48).accessibilityHidden(true) }
                }
            }
            .haptic(.selection, trigger: player.playing)
        }
    }
}

/// What it was doing at the playhead, in words.
private struct RunNow: View {
    let player: RunPlayer
    var body: some View {
        if let s = player.detail.sample(at: player.t) {
            VStack(alignment: .leading, spacing: 10) {
                Text(CareWords.spoken(s.effect ?? s.policy ?? "Idle")).font(.headline).contentTransition(.opacity)
                HStack(alignment: .top, spacing: 8) {
                    value("Forward", s.applied, 0, "m/s"); value("Left", s.applied, 1, "m/s"); value("Turn", s.applied, 2, "rad/s")
                }
                let said = [s.fallen ? "It has fallen" : nil, s.held ? "Somebody holds it" : nil, s.limits.isEmpty ? nil : "Held back by " + s.limits.map(CareWords.spoken).joined(separator: ", ").lowercased()].compactMap { $0 }
                ForEach(said, id: \.self) { Label($0, systemImage: "exclamationmark.triangle.fill").font(.subheadline).foregroundStyle(Theme.amberText) }
                if !s.sees.isEmpty { Label("Sees " + s.sees.map(CareWords.spoken).joined(separator: ", ").lowercased(), systemImage: "eye.fill").font(.subheadline).foregroundStyle(Theme.sub) }
            }
            .frame(maxWidth: .infinity, alignment: .leading).padding(16).background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
        }
    }
    private func value(_ name: String, _ v: [Double], _ i: Int, _ unit: String) -> some View {
        VStack(alignment: .leading, spacing: 1) {
            Text(v.indices.contains(i) ? String(format: "%.2f", v[i]) : "—").font(.headline).monospacedDigit()
            Text("\(name), \(unit)").font(.caption).foregroundStyle(Theme.sub)
        }
        .frame(maxWidth: .infinity, alignment: .leading).accessibilityElement(children: .combine)
    }
}
