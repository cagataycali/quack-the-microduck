import QuackKit
import SwiftUI

/// Everything about one move, from its film to the ducks that know it.
struct MovePage: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.accessibilityReduceMotion) private var still
    var topic: MoveTopic
    var library: MovesLibrary
    /// The moves in its repository. Usually one.
    @State private var policies: [Policy] = []
    @State private var picked: String?
    @State private var trouble: String?
    @State private var loading = false
    @State private var onScreen = false
    /// The person started the film although films do not play by themselves now.
    @State private var asked = false

    private var card: GalleryMove? { if case .published(let card) = topic { card } else { nil } }
    /// The moves of the demo flock are invented, so they have no page.
    private var published: Bool { !flock.api.dashboard.isDemo }
    private var policy: Policy? { policies.first { $0.id == picked } }
    private var title: String {
        if let policy, policies.count > 1 { return policy.label }
        switch topic { case .published(let card): return card.title; case .own(let known): return known.move.label }
    }
    /// It lives in the library, so a lesson goes on when this page closes and is found again when it opens.
    private var trainer: MoveTrainer? { policy.flatMap { $0.problem.isEmpty ? library.trainer(for: $0) : nil } }
    /// What each duck calls it.
    private var versions: [String: Move] {
        Dictionary(uniqueKeysWithValues: flock.about.compactMap { duck in
            let move: Move? = switch topic {
            case .own(let known): duck.moves.first { $0.name == known.id && $0.origin == nil }
            case .published(let card): duck.moves.first { move in
                guard let id = move.origin?.id else { return false }
                return picked.map { $0 == id } ?? (id == card.id || !card.id.contains("#") && id.hasPrefix(card.id + "#"))
            }
            }
            return move.map { (duck.id, $0) }
        })
    }

    private var clip: Clip? { card?.clip ?? card.flatMap { library.clip($0.repo) } }
    private var plays: Bool { onScreen && (asked || !still && FilmRules.shared.saving == nil) }

    var body: some View {
        let known = versions
        ScrollViewReader { page in
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                hero
                VStack(alignment: .leading, spacing: 20) {
                    heading
                    if let card { FactStrip(card: card, policy: policy).padding(.horizontal, -20).contentMargins(.horizontal, 10, for: .scrollContent) }
                    if policies.count > 1 { several }
                    if let policy, !policy.problem.isEmpty { MoveNote(text: "A duck cannot learn this one. \(policy.problem.sentence).") }
                    // Right after a lesson, "run it" belongs where the lesson was, not further up.
                    let fresh = trainer?.results.contains(where: \.ok) == true
                    if !known.isEmpty, !fresh { KnowsCard(title: title, versions: known, seated: policy?.seated, newest: policy?.sha) }
                    if let trainer {
                        RehearsalCard(trainer: trainer).id("rehearsal")
                        if trainer.busy || trainer.policy.endless || flock.about.contains(where: { trainer.known(by: $0) == nil }) { TeachCard(trainer: trainer) }
                        if !known.isEmpty, fresh { KnowsCard(title: title, versions: known, seated: policy?.seated, newest: policy?.sha, fresh: true) }
                        Color.clear.frame(height: 0).id("end")
                    }
                    if loading { ProgressView("Reading the move…").frame(maxWidth: .infinity).padding(.vertical, 8) }
                    if let trouble { unread(trouble) }
                    if card != nil, published { links }
                }
                .padding(.horizontal, 20)
            }
            .padding(.bottom, 28)
            .frame(maxWidth: 720).frame(maxWidth: .infinity)
            .animation(.snappy, value: known.keys.sorted())
            .animation(.snappy, value: picked)
            .animation(.snappy, value: trainer?.practice)
            .animation(.snappy, value: trainer?.phase)
        }
        #if DEBUG
        .task(id: trainer == nil) { await rehearseForPicture(page) }
        #endif
        }
        .background(Theme.base)
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let card {
                ToolbarItemGroup(placement: .topBarTrailing) {
                    let saved = library.saved.contains(card.repo)
                    Button(saved ? "Remove bookmark" : "Bookmark", systemImage: saved ? "bookmark.fill" : "bookmark") { library.toggleSaved(card.repo) }
                        .contentTransition(.symbolEffect(.replace)).haptic(.selection, trigger: saved)
                    if published { ShareLink(item: Hub.page(card.repo)) }
                }
            }
        }
        .task { await load() }
        .onAppear { onScreen = true }.onDisappear { onScreen = false }
    }

    // MARK: Top

    private var hero: some View {
        FilmView(clip: clip, plays: plays, width: 1200, name: title)
            .aspectRatio(16 / 10, contentMode: .fit)
            .overlay(alignment: .bottomTrailing) {
                if clip != nil, !plays, onScreen {
                    Button { asked = true } label: { Label("Play", systemImage: "play.fill").font(.subheadline.weight(.semibold)).padding(.horizontal, 6).frame(minHeight: 30) }
                        .buttonStyle(.glass).padding(12)
                        .accessibilityHint(FilmRules.shared.saving ?? "Films do not play by themselves")
                }
            }
            .overlay(alignment: .bottomLeading) { if clip?.byAuthor == true { FilmTag(text: "Filmed by the author", symbol: "person.fill").padding(12) } }
            .clipShape(.rect(cornerRadius: Theme.radius + 4, style: .continuous))
            .padding(.horizontal, 20)
    }
    private var heading: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.largeTitle.bold()).fontDesign(.rounded).accessibilityAddTraits(.isHeader)
            if let card {
                let author = HStack(spacing: 5) {
                    Text("by \(card.author)")
                    if card.official { Image(systemName: "checkmark.seal.fill").accessibilityLabel("Official") }
                }
                .font(.subheadline.weight(.medium)).frame(minHeight: 30, alignment: .top)
                if published { Link(destination: Hub.page(card.owner)) { author }.tint(Theme.green) } else { author.foregroundStyle(Theme.sub) }
            }
            if !about.isEmpty { Text(about).font(.body).foregroundStyle(Theme.ink).fixedSize(horizontal: false, vertical: true).textSelection(.enabled) }
        }
    }
    private var about: String {
        if let policy, !policy.about.isEmpty { return policy.about }
        switch topic { case .published(let card): return card.about; case .own(let known): return known.move.about }
    }
    private var several: some View {
        HStack {
            Text("\(policies.count) moves on this page").font(.subheadline).foregroundStyle(Theme.sub)
            Spacer()
            Picker("Move", selection: $picked) { ForEach(policies) { Text($0.label).tag(Optional($0.id)) } }.tint(Theme.green)
        }
        .padding(.leading, 18).padding(.trailing, 8).frame(minHeight: 52)
        .background(Theme.paper, in: .rect(cornerRadius: 18, style: .continuous))
    }
    private func unread(_ why: String) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            MoveNote(text: why)
            Button { Task { await load() } } label: { Text("Try again").font(.subheadline.weight(.semibold)).frame(minHeight: 30) }.buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.green)
        }
    }
    private var links: some View {
        VStack(spacing: 0) {
            if let card {
                row("Page on Hugging Face", "safari", policy.flatMap { URL(string: $0.url) }.flatMap { Hub.allows($0) ? $0 : nil } ?? Hub.page(card.repo))
                if let simulator = card.simulator { Divider().padding(.leading, 52); row("Try it in Pollen's simulator", "cube", simulator) }
            }
        }
        .background(Theme.paper, in: .rect(cornerRadius: Theme.radius + 4, style: .continuous))
    }
    private func row(_ title: LocalizedStringKey, _ symbol: String, _ url: URL) -> some View {
        Link(destination: url) {
            HStack(spacing: 14) {
                Image(systemName: symbol).font(.body.weight(.medium)).foregroundStyle(Theme.green).frame(width: 22)
                Text(title).foregroundStyle(Theme.ink)
                Spacer()
                Image(systemName: "arrow.up.right").font(.footnote.weight(.semibold)).foregroundStyle(Theme.sub)
            }
            .padding(.horizontal, 16).frame(minHeight: 52).contentShape(.rect)
        }
    }

    #if DEBUG
    /// For pictures: `-moves.do rehearse|teach` presses the button and scrolls there.
    private func rehearseForPicture(_ page: ScrollViewProxy) async {
        guard let trainer, let job = UserDefaults.standard.string(forKey: "moves.do") else { return }
        if job == "teach" { trainer.teach(flock.chosen.map(\.id)) } else if job == "rehearse" { trainer.rehearse() }
        while trainer.busy { try? await Task.sleep(for: .milliseconds(200)) }
        try? await Task.sleep(for: .milliseconds(600))
        page.scrollTo(job == "teach" ? "end" : "rehearsal", anchor: job == "teach" ? .bottom : .top)
    }
    #endif

    private func load() async {
        guard let card, policies.isEmpty, !loading else { return }
        loading = true; trouble = nil
        defer { loading = false }
        do {
            let found = try await library.policies(card.repo)
            policies = found
            picked = (found.first { $0.id == card.id } ?? found.first { $0.problem.isEmpty } ?? found.first)?.id
            if found.isEmpty { trouble = "This repository has no move that a duck can run." }
        } catch is CancellationError {} catch { trouble = error.localizedDescription }
    }
}
