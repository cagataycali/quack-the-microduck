import QuackKit
import SwiftUI

/// What the ducks can do, and everything they could learn.
/// Pushed inside another tab's NavigationStack, so it has none of its own.
struct MovesScreen: View {
    @Environment(Flock.self) private var flock
    var body: some View { MovesList(library: .of(flock)) }
}

private struct MovesList: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.scenePhase) private var phase
    @Bindable var library: MovesLibrary
    @State private var topic: MoveTopic?
    @State private var stage = FilmStage()
    @Namespace private var space

    var body: some View {
        ScrollViewReader { page in
            ScrollView {
                VStack(alignment: .leading, spacing: 30) {
                    if let lesson = library.teaching {
                        Button { topic = .published(library.card(lesson.policy)) } label: { LessonNotice(trainer: lesson) }.buttonStyle(CardPress()).padding(.horizontal, 20)
                    }
                    // While somebody searches, the library is what they mean.
                    if library.filter.text.isEmpty { KnownMoves(library: library) { topic = $0 } }
                    LibraryGrid(library: library, stage: stage, space: space) { topic = .published($0) }.id("library")
                }
                .padding(.vertical, 12)
            }
            .refreshable { await library.refresh() }
            .scrollDismissesKeyboard(.immediately)
            #if DEBUG
            .task { await jump(page) }
            #endif
        }
        .searchable(text: $library.filter.text, placement: .navigationBarDrawer(displayMode: .automatic), prompt: "Move, author or owner/repository")
        .autocorrectionDisabled().textInputAutocapitalization(.never)
        .background(Theme.base)
        .navigationTitle("Moves")
        .toolbar { ToolbarItem(placement: .topBarTrailing) { DuckPicker() } }
        .navigationDestination(item: $topic) { MovePage(topic: $0, library: library).navigationTransition(.zoom(sourceID: $0.id, in: space)) }
        .task {
            #if DEBUG
            // To picture what somebody sees whose dashboard never reached the gallery.
            if UserDefaults.standard.bool(forKey: "moves.fresh") { try? FileManager.default.removeItem(at: .cachesDirectory.appending(path: "gallery-1.json")) }
            #endif
            await library.open()
        }
        .onAppear { stage.open = true }.onDisappear { stage.open = false }
        .onChange(of: phase) { stage.open = phase == .active && topic == nil }
    }
    #if DEBUG
    /// For pictures: `-moves.known <number>` opens a move the duck knows, `-moves.open <owner/repository>` one of the library,
    /// `-moves.search <words>`, `-moves.show library`, and `-moves.filter official|seated|rollers|saved`.
    private func jump(_ page: ScrollViewProxy) async {
        let args = UserDefaults.standard
        if let words = args.string(forKey: "moves.search") { library.filter.text = words }
        for _ in 0..<60 where flock.chosen.first?.moves.isEmpty != false || library.gallery == nil { try? await Task.sleep(for: .milliseconds(200)) }
        switch args.string(forKey: "moves.filter") {
        case "official": library.filter.official = true
        case "seated": library.filter.seated = true
        case "rollers": library.filter.gear = .rollers
        case "saved": library.filter.saved = true
        default: break
        }
        if args.string(forKey: "moves.show") == "library" { page.scrollTo("library", anchor: .top) }
        if let id = args.string(forKey: "moves.open") {
            if let card = library.gallery?.moves.first(where: { $0.id == id }) { topic = .published(card) }
            else if let policy = try? await library.policies(id).first { topic = .published(library.card(policy)) }
        }
        if args.object(forKey: "moves.known") != nil, let one = KnownMove.all(of: flock.chosen).dropFirst(args.integer(forKey: "moves.known")).first {
            topic = GalleryMove(one.move, clip: one.move.origin.flatMap { library.clip(String($0.id.prefix { $0 != "#" })) }).map(MoveTopic.published) ?? .own(one)
        }
    }
    #endif
}
