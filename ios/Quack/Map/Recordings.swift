import QuackKit
import SwiftUI

/// Records how the duck moves, for up to ten minutes, and plays it back on the 3D duck.
struct RecordingsCard: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var id: String
    var about: About
    var online: Bool
    /// Seconds of the running recording.
    var running: Double?
    @State private var takes: [Take]?
    @State private var trouble: String?
    @State private var busy = false
    @State private var opening: String?
    @State private var replay: OpenReplay?
    @State private var leaving: Take?
    @State private var shared: SharedFile?
    struct OpenReplay: Identifiable { let id = UUID(); var replay: Replay }
    struct SharedFile: Identifiable { let id = UUID(); var url: URL }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                Image(systemName: "record.circle").font(.system(size: 16, weight: .medium)).foregroundStyle(Theme.green).frame(width: 28)
                VStack(alignment: .leading, spacing: 1) {
                    Text("Recordings").font(.system(.headline, design: .rounded))
                    Text(running == nil ? "Up to ten minutes of movement" : "Recording · \(Replay.clock(running ?? 0))").font(.subheadline).foregroundStyle(Theme.sub).monospacedDigit().contentTransition(.numericText())
                }
                Spacer(minLength: 0)
                Button { record(running == nil) } label: {
                    Label(running == nil ? "Record" : "Finish", systemImage: running == nil ? "circle.fill" : "stop.fill").font(.subheadline.weight(.semibold)).frame(minHeight: 26)
                }
                .buttonStyle(.glass).tint(running == nil ? Theme.green : Theme.ink).disabled(busy || !online)
            }
            if let trouble { Label(trouble, systemImage: "exclamationmark.triangle.fill").font(.subheadline).foregroundStyle(Theme.amberText) }
            if takes?.isEmpty == true, trouble == nil { Text("Nothing recorded yet. A recording plays back on the 3D duck.").font(.subheadline).foregroundStyle(Theme.sub) }
            if takes == nil, trouble == nil { ProgressView().frame(maxWidth: .infinity) }
            VStack(spacing: 0) {
                ForEach(takes ?? []) { take in
                    if take != takes?.first { Divider() }
                    row(take)
                }
            }
        }
        .padding(16).background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
        .task(id: running == nil) { await load() }
        .sheet(item: $replay) { ReplaySheet(replay: $0.replay, about: about) }
        .sheet(item: $shared) { ShareSheet(url: $0.url).presentationDetents([.medium, .large]) }
        .confirmationDialog("Delete this recording?", isPresented: Binding { leaving != nil } set: { if !$0 { leaving = nil } }, titleVisibility: .visible, presenting: leaving) { take in
            Button("Delete", role: .destructive) { change { try await flock.api.delete(take: take.id, duck: id) } }
        }
        #if DEBUG
        .task { if UserDefaults.standard.bool(forKey: "replay") { try? await Task.sleep(for: .seconds(2)); if let first = takes?.first { open(first) } } }
        #endif
    }
    private func row(_ take: Take) -> some View {
        HStack(spacing: 4) {
            Button { open(take) } label: {
                HStack(spacing: 12) {
                    Group { if opening == take.id { ProgressView() } else { Image(systemName: "play.fill").foregroundStyle(Theme.green) } }.frame(width: 28)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(take.date, format: .dateTime.weekday(.wide).hour().minute()).foregroundStyle(Theme.ink)
                        Text(take.date, format: .dateTime.day().month()).font(.caption).foregroundStyle(Theme.sub)
                    }
                    Spacer()
                    Text(Replay.clock(take.seconds)).monospacedDigit().foregroundStyle(Theme.sub)
                }
                .font(.subheadline).frame(minHeight: 52).contentShape(.rect)
            }
            .buttonStyle(.plain).disabled(opening != nil).accessibilityElement(children: .combine).accessibilityHint("Replays it")
            Menu("More", systemImage: "ellipsis") {
                Button("Share the file", systemImage: "square.and.arrow.up") { share(take) }
                Button("Delete…", systemImage: "trash", role: .destructive) { leaving = take }
            }
            .labelStyle(.iconOnly).foregroundStyle(Theme.sub).frame(width: 40, height: 44)
        }
    }
    private func load() async {
        do { takes = try await flock.api.takes(id); trouble = nil } catch is CancellationError {} catch { trouble = error.localizedDescription }
    }
    private func record(_ on: Bool) { change { try await flock.api.takes(id, record: on) } }
    private func change(_ job: @escaping () async throws -> [Take]) {
        guard !busy else { return }
        busy = true
        Task {
            defer { busy = false }
            do { let list = try await job(); withAnimation(.snappy) { takes = list; trouble = nil } } catch { model.say(error.localizedDescription, bad: true) }
        }
    }
    private func open(_ take: Take) {
        opening = take.id
        Task {
            defer { opening = nil }
            do {
                let found = try await flock.api.replay(take, duck: id)
                if found.frames.isEmpty { model.say("That recording is empty", bad: true) } else { replay = OpenReplay(replay: found) }
            } catch { model.say(error.localizedDescription, bad: true) }
        }
    }
    private func share(_ take: Take) {
        Task { do { shared = SharedFile(url: try await flock.api.takeFile(take, duck: id)) } catch { model.say(error.localizedDescription, bad: true) } }
    }
}

struct ShareSheet: UIViewControllerRepresentable {
    var url: URL
    func makeUIViewController(context: Context) -> UIActivityViewController { UIActivityViewController(activityItems: [url], applicationActivities: nil) }
    func updateUIViewController(_ view: UIActivityViewController, context: Context) {}
}

/// A recording on the 3D duck, with the way it went and what it did.
struct ReplaySheet: View {
    @Environment(\.dismiss) private var dismiss
    var replay: Replay
    var about: About
    @State private var time = 0.0
    @State private var playing = true
    @State private var chapters: [Replay.Chapter] = []

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    TwinView(duck: replay.duck(about, at: time))
                        .frame(height: 320).clipShape(.rect(cornerRadius: 28))
                        .overlay(alignment: .topLeading) {
                            Text("Recording").font(.caption.weight(.semibold)).padding(.horizontal, 10).padding(.vertical, 5).glassEffect(.regular, in: .capsule).padding(12)
                        }
                        .overlay(alignment: .bottomTrailing) { if replay.walked > 0.1 { Trail(replay: replay, time: time).frame(width: 96, height: 96).padding(12) } }
                    HStack(spacing: 14) {
                        Button(playing ? "Pause" : "Play", systemImage: playing ? "pause.fill" : "play.fill") {
                            if !playing, time >= replay.length { time = 0 }
                            playing.toggle()
                        }
                        .labelStyle(.iconOnly).font(.title3).contentTransition(.symbolEffect(.replace)).frame(width: 48, height: 48).glassEffect(.regular.tint(Theme.green).interactive(), in: .circle).foregroundStyle(Theme.onGreen).buttonStyle(.plain)
                        VStack(spacing: 2) {
                            Slider(value: $time, in: 0...max(0.1, replay.length)) { if $0 { playing = false } }.accessibilityLabel("Time")
                            HStack { Text(Replay.clock(time)); Spacer(); Text(Replay.clock(replay.length)) }.font(.caption).monospacedDigit().foregroundStyle(Theme.sub)
                        }
                    }
                    VStack(alignment: .leading, spacing: 12) {
                        Fact("Walked", MapLength.words(replay.walked))
                        if let from = replay.frames.first?.battery, let to = replay.frames.last?.battery { Fact("Battery", from == to ? "\(Int(near: from))%" : "\(Int(near: from))% to \(Int(near: to))%") }
                        if chapters.count > 1 {
                            Divider()
                            ForEach(chapters) { chapter in
                                let now = time >= chapter.start && time < chapter.start + max(0.3, chapter.seconds)
                                Button { time = chapter.start } label: {
                                    HStack {
                                        Text(chapter.name).fontWeight(now ? .semibold : .regular).foregroundStyle(now ? Theme.green : Theme.ink)
                                        Spacer()
                                        Text("\(Replay.clock(chapter.start)) · \(String(format: "%.1f s", chapter.seconds))").foregroundStyle(Theme.sub).monospacedDigit()
                                    }
                                    .font(.subheadline).frame(minHeight: 32).contentShape(.rect)
                                }
                                .buttonStyle(.plain)
                            }
                        }
                    }
                    .padding(16).background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
                }
                .padding(16)
            }
            .background(Theme.stage)
            .navigationTitle(Text(replay.take.date, format: .dateTime.weekday(.wide).hour().minute())).navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } }
        }
        .task { chapters = replay.chapters { name in about.moves.first { $0.name == name }?.label ?? name.titled } }
        .task(id: playing) {
            var last = ContinuousClock.now
            while playing, !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(33))
                let now = ContinuousClock.now, step = now - last
                last = now
                time = min(replay.length, time + Double(step.components.seconds) + Double(step.components.attoseconds) / 1e18)
                if time >= replay.length { playing = false }
            }
        }
    }

    /// The way it went, seen from above.
    private struct Trail: View {
        var spots: [MapSpot]
        var here: MapSpot?
        init(replay: Replay, time: Double) {
            // Enough points for a thumbnail.
            let all = replay.frames.compactMap(\.spot), step = max(1, all.count / 240)
            spots = stride(from: 0, to: all.count, by: step).map { all[$0] }
            here = replay.frame(at: time)?.spot
        }
        var body: some View {
            Canvas { c, size in
                guard let first = spots.first else { return }
                let area = spots.reduce(MapArea(around: first, radius: 0.15)) { $0.including($1, margin: 0.05) }
                let view = MapViewport(size: size, top: 10, bottom: 10, leading: 10, trailing: 10), camera = MapCamera.fitting(area, in: view, closest: 400)
                var path = Path(); path.addLines(spots.map { camera.point($0, in: view) })
                c.stroke(path, with: .color(Theme.green), style: StrokeStyle(lineWidth: 2.5, lineCap: .round, lineJoin: .round))
                if let here { let p = camera.point(here, in: view); c.fill(Path(ellipseIn: CGRect(around: p, radius: 6)), with: .color(.white)); c.fill(Path(ellipseIn: CGRect(around: p, radius: 4.5)), with: .color(Theme.amber)) }
            }
            .background(Theme.paper.opacity(0.85), in: .rect(cornerRadius: 16))
            .accessibilityElement().accessibilityLabel("The way it went, seen from above")
        }
    }
}
