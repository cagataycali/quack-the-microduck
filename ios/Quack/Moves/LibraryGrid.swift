import QuackKit
import SwiftUI

/// The public library: a large row of featured moves, then every move that fits the filter.
struct LibraryGrid: View {
    @Environment(\.accessibilityReduceMotion) private var still
    @Environment(\.dynamicTypeSize) private var size
    @Bindable var library: MovesLibrary
    var stage: FilmStage
    var space: Namespace.ID
    var open: (GalleryMove) -> Void

    private var plays: Bool { !still && FilmRules.shared.saving == nil }

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            MovesHeading(title: "Library", detail: count)
            LibraryFilters(library: library)
            if let trouble = library.trouble { notice(trouble) }
            else if library.gallery?.stale == true { MoveNote(text: "The gallery cannot be reached now. This is the last one the dashboard saw.", symbol: "clock.arrow.circlepath", bad: false).padding(.horizontal, 20) }
            content
        }
    }
    private var count: String? {
        guard library.gallery != nil else { return nil }
        let f = library.filter
        return f.seated ? "\(library.sitting.count)" : f.official ? "\(library.officials.count + library.shown.count)" : "\(library.shown.count)"
    }
    @ViewBuilder private var content: some View {
        let f = library.filter
        // A search and two of the filters ask the Hub themselves, so they work without the gallery.
        if library.gallery == nil, f.text.count < 3, !f.seated, !f.official {
            if library.trouble == nil { waiting }
        } else if f.seated {
            grid(library.sitting)
            sittingFooter
        } else {
            if f.official { officialSet }
            // Pollen's own order starts with its favourites, so they get the large row.
            let star = f.isPlain && !size.isAccessibilitySize ? Array(library.shown.prefix(6)) : []
            if !star.isEmpty { featured(star) }
            grid(Array(library.shown.dropFirst(star.count)))
            if f.text.count > 2 { hub }
            else if library.shown.isEmpty, !f.official || library.officials.isEmpty && !library.official.loading { nothing }
        }
    }

    // MARK: Rows and grids

    private func featured(_ moves: [GalleryMove]) -> some View {
        ScrollView(.horizontal) {
            HStack(spacing: 14) {
                ForEach(moves) { move in
                    Button { open(move) } label: { FeaturedCard(move: move, plays: plays && stage.playing.contains("star " + move.id)) }
                        .buttonStyle(CardPress())
                        .matchedTransitionSource(id: move.id, in: space)
                        .onScrollVisibilityChange(threshold: 0.7) { stage.see("star " + move.id, $0) }
                        .onDisappear { stage.see("star " + move.id, false) }
                        .contextMenu { menu(move) }
                        .containerRelativeFrame(.horizontal) { width, _ in min(440, width * 0.92) }
                }
            }
            .scrollTargetLayout()
        }
        .scrollTargetBehavior(.viewAligned)
        .scrollIndicators(.hidden)
        .contentMargins(.horizontal, 20, for: .scrollContent)
        .padding(.bottom, 10)
    }
    private func grid(_ moves: [GalleryMove]) -> some View {
        let least: CGFloat = size.isAccessibilitySize ? 300 : 158
        return LazyVGrid(columns: [GridItem(.adaptive(minimum: least, maximum: 420), spacing: 14, alignment: .top)], spacing: 22) {
            ForEach(moves) { move in
                Button { open(move) } label: { MoveTile(move: move, plays: plays && stage.playing.contains(move.id), saved: library.saved.contains(move.repo)) }
                    .buttonStyle(CardPress())
                    .matchedTransitionSource(id: move.id, in: space)
                    .onScrollVisibilityChange(threshold: 0.6) { stage.see(move.id, $0) }
                    .onDisappear { stage.see(move.id, false) }
                    .contextMenu { menu(move) }
            }
        }
        .padding(.horizontal, 20)
    }
    @ViewBuilder private func menu(_ move: GalleryMove) -> some View {
        let saved = library.saved.contains(move.repo)
        Button(saved ? "Remove bookmark" : "Bookmark", systemImage: saved ? "bookmark.slash" : "bookmark") { library.toggleSaved(move.repo) }
        Link(destination: Hub.page(move.repo)) { Label("Page on Hugging Face", systemImage: "safari") }
        ShareLink(item: Hub.page(move.repo))
    }
    private var waiting: some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 158, maximum: 420), spacing: 14)], spacing: 22) {
            ForEach(0..<6, id: \.self) { _ in
                VStack(alignment: .leading, spacing: 8) {
                    NoFilm(quiet: true).aspectRatio(1.12, contentMode: .fit).clipShape(.rect(cornerRadius: 18, style: .continuous))
                    Text("Name of a move").font(.subheadline.weight(.semibold))
                    Text("Its author").font(.caption)
                }
            }
        }
        .redacted(reason: .placeholder)
        .padding(.horizontal, 20)
        .accessibilityElement(children: .ignore).accessibilityLabel("Opening the gallery")
    }

    // MARK: Other places

    @ViewBuilder private var officialSet: some View {
        let set = library.official
        if !library.officials.isEmpty {
            Text("Made for every duck").font(.headline).fontDesign(.rounded).padding(.horizontal, 20)
            grid(library.officials)
            if !library.shown.isEmpty { Text("More by Pollen Robotics").font(.headline).fontDesign(.rounded).padding(.horizontal, 20).padding(.top, 8) }
        } else if set.loading { ProgressView().frame(maxWidth: .infinity).padding() }
        if let trouble = set.trouble { retry(trouble) { await library.openOfficial() } }
    }
    @ViewBuilder private var hub: some View {
        let search = library.hub
        if !library.found.isEmpty {
            Text("More on Hugging Face").font(.headline).fontDesign(.rounded).padding(.horizontal, 20).padding(.top, library.shown.isEmpty ? 0 : 8)
            grid(library.found)
        }
        if let trouble = search.trouble { retry(trouble) { await library.moreFound() } }
        else if search.loading { ProgressView("Searching Hugging Face…").frame(maxWidth: .infinity).padding() }
        else if search.more { more("Show more") { await library.moreFound() } }
        else if library.shown.isEmpty, library.found.isEmpty { nothing }
    }
    private var sittingFooter: some View {
        VStack(spacing: 12) {
            let looked = library.further.rows.count
            Text(looked == 0 ? "Only a move's own page says how it starts, so Quack looks through them." : "Looked through \(looked) moves so far.")
                .font(.footnote).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
            if let trouble = library.further.trouble { MoveNote(text: trouble) }
            if library.further.loading { ProgressView() }
            else if library.further.more || looked == 0 || library.further.trouble != nil { more("Look through more") { await library.lookFurther() } }
        }
        .frame(maxWidth: .infinity).padding(.horizontal, 20).padding(.top, 6)
    }
    private func more(_ title: LocalizedStringKey, _ act: @escaping @MainActor () async -> Void) -> some View {
        Button { Task { await act() } } label: { Text(title).font(.subheadline.weight(.semibold)).padding(.horizontal, 10).frame(minHeight: 30) }
            .buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.green)
            .frame(maxWidth: .infinity)
    }
    private func retry(_ why: String, _ act: @escaping @MainActor () async -> Void) -> some View {
        VStack(spacing: 12) { MoveNote(text: why); more("Try again", act) }.padding(.horizontal, 20)
    }
    private func notice(_ why: String) -> some View {
        VStack(spacing: 12) {
            MoveNote(text: library.gallery.map { "\(why) Showing the gallery of \($0.fetched.formatted(.relative(presentation: .named)))." } ?? why, symbol: "wifi.exclamationmark")
            if library.loading { ProgressView() } else { more("Try again") { await library.refresh() } }
        }
        .padding(.horizontal, 20)
    }
    private var nothing: some View {
        ContentUnavailableView {
            Label(library.filter.saved && library.saved.isEmpty ? "No bookmarks yet" : "No matching move", systemImage: library.filter.saved ? "bookmark" : "magnifyingglass")
        } description: {
            Text(library.filter.saved && library.saved.isEmpty ? "Hold a move or open it to bookmark it on this phone." : "Try other words, or show every move again.")
        } actions: {
            if !library.filter.isPlain { Button("Clear filters") { withAnimation(.snappy) { library.filter = GalleryFilter() } }.buttonStyle(.bordered).buttonBorderShape(.capsule) }
        }
        .frame(maxWidth: .infinity)
    }
}

/// The filters worth a tap, then order and event in a menu.
private struct LibraryFilters: View {
    @Bindable var library: MovesLibrary
    var body: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                Menu {
                    Picker("Order", selection: $library.filter.order) { ForEach(GalleryFilter.Order.allCases) { Text($0.title).tag($0) } }
                } label: {
                    Chip(text: library.filter.order.title, symbol: "arrow.up.arrow.down", on: library.filter.order != .featured)
                }
                chip("Official", "checkmark.seal", library.filter.official) { library.filter.official.toggle() }
                chip("Walks", "shoeprints.fill", library.filter.gear == .feet) { gear(.feet) }
                chip("Rolls", "circle.circle", library.filter.gear == .rollers) { gear(.rollers) }
                chip("Starts sitting", "chair", library.filter.seated) { library.filter.seated.toggle() }
                chip("Bookmarks", "bookmark", library.filter.saved) { library.filter.saved.toggle() }
                chip("With film", "film", library.filter.filmed) { library.filter.filmed.toggle() }
                if !library.events.isEmpty {
                    Menu {
                        Picker("Event", selection: $library.filter.event) {
                            Text("Every event").tag("")
                            ForEach(library.events, id: \.self) { Text($0.replacingOccurrences(of: "-", with: " ").titled).tag($0) }
                        }
                    } label: {
                        Chip(text: library.filter.event.isEmpty ? "Event" : library.filter.event.replacingOccurrences(of: "-", with: " ").titled, symbol: "trophy", on: !library.filter.event.isEmpty)
                    }
                }
                chip("Changed hardware", "wrench.adjustable", library.filter.gear == .modified) { gear(.modified) }
            }
        }
        .scrollIndicators(.hidden)
        .contentMargins(.horizontal, 20, for: .scrollContent)
        .haptic(.selection, trigger: library.filter.gear)
        .task(id: library.filter.official) { if library.filter.official { await library.openOfficial() } }
        .task(id: library.filter.seated) { if library.filter.seated, library.further.rows.isEmpty { await library.lookFurther() } }
    }
    private func gear(_ one: GalleryFilter.Gear) { library.filter.gear = library.filter.gear == one ? nil : one }
    private func chip(_ text: String, _ symbol: String, _ on: Bool, _ act: @escaping () -> Void) -> some View {
        Button { withAnimation(.snappy) { act() } } label: { Chip(text: text, symbol: symbol, on: on) }
            .buttonStyle(.plain)
            .accessibilityAddTraits(on ? .isSelected : [])
    }
}
private struct Chip: View {
    var text: String
    var symbol: String
    var on: Bool
    var body: some View {
        Label(text, systemImage: symbol)
            .font(.subheadline.weight(.medium))
            .foregroundStyle(on ? Theme.onGreen : Theme.ink)
            .padding(.horizontal, 14).frame(minHeight: 36)
            .background(on ? Theme.green : Theme.paper, in: .capsule)
            .frame(minHeight: 44).contentShape(.rect)
    }
}

private struct FeaturedCard: View {
    var move: GalleryMove
    var plays: Bool
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            FilmView(clip: move.clip, plays: plays, width: 1100, name: move.title).aspectRatio(16 / 9, contentMode: .fit)
            VStack(alignment: .leading, spacing: 5) {
                Text(move.title).font(.title3.bold()).fontDesign(.rounded).foregroundStyle(Theme.ink).lineLimit(1)
                // Two lines are kept, so all cards are equally tall.
                Text(move.about.isEmpty ? "by \(move.author)" : move.about).font(.subheadline).foregroundStyle(Theme.sub).lineLimit(2, reservesSpace: true)
            }
            .multilineTextAlignment(.leading)
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.paper)
        }
        .clipShape(.rect(cornerRadius: Theme.radius + 4, style: .continuous))
        .contentShape(.rect(cornerRadius: Theme.radius + 4, style: .continuous))
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(move.title) by \(move.author)")
        .accessibilityValue(move.about)
    }
}

private struct MoveTile: View {
    var move: GalleryMove
    var plays: Bool
    var saved: Bool
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            FilmView(clip: move.clip, plays: plays, name: move.title)
                .aspectRatio(1.12, contentMode: .fit)
                .overlay(alignment: .bottomLeading) { if move.rollers { FilmTag(text: "Rolls", symbol: "circle.circle").padding(8) } }
                .overlay(alignment: .topTrailing) {
                    if saved { Image(systemName: "bookmark.fill").font(.footnote.weight(.bold)).foregroundStyle(Theme.amber).padding(7).background(.ultraThinMaterial, in: .circle).padding(8) }
                }
                .clipShape(.rect(cornerRadius: 18, style: .continuous))
            VStack(alignment: .leading, spacing: 2) {
                Text(move.title).font(.subheadline.weight(.semibold)).foregroundStyle(Theme.ink).lineLimit(2)
                HStack(spacing: 4) {
                    Text(move.author).lineLimit(1)
                    Spacer(minLength: 4)
                    if move.likes > 0 { Label("\(move.likes)", systemImage: "heart.fill").labelStyle(TightLabel()).monospacedDigit() }
                }
                .font(.caption).foregroundStyle(Theme.sub)
            }
            .multilineTextAlignment(.leading)
        }
        .contentShape(.rect)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(move.title) by \(move.author)")
        .accessibilityValue([move.rollers ? "Needs rollers" : nil, move.likes > 0 ? "\(move.likes) likes" : nil, saved ? "Bookmarked" : nil].compactMap { $0 }.joined(separator: ", "))
        .accessibilityAddTraits(.isButton)
    }
}
struct TightLabel: LabelStyle {
    func makeBody(configuration: Configuration) -> some View { HStack(spacing: 3) { configuration.icon.imageScale(.small); configuration.title } }
}
/// A card that gives way a little under the finger.
struct CardPress: ButtonStyle {
    @Environment(\.accessibilityReduceMotion) private var still
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed && !still ? 0.97 : 1).animation(.snappy(duration: 0.2), value: configuration.isPressed)
    }
}
