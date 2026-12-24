import QuackKit
import SwiftUI

/// The conversation. It stays at the newest line while you are there, and stays still while you read older ones.
struct Timeline: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var position = ScrollPosition(edge: .bottom)
    /// The newest line stays in view.
    @State private var following = true
    @State private var atEnd = true
    @State private var atTop = false
    @State private var touched = false
    @State private var unread = 0

    private struct Line: Identifiable { var entry: Conversation.Entry; var day: Date?; var headed: Bool; var id: String { entry.id } }
    private struct Place: Equatable { var end: Bool; var top: Bool }
    private struct Extent: Equatable { var height, y: CGFloat }
    private var chat: ChatModel { model.chat }

    var body: some View {
        ScrollView {
            // Not a lazy stack: with the anchor at the bottom and lines of unknown height it would jump. Old lines are let go instead.
            VStack(spacing: 0) {
                if chat.more { ProgressView().frame(maxWidth: .infinity).frame(height: 44).accessibilityLabel("Loading older messages") }
                ForEach(lines) { line in
                    if let day = line.day { DayLabel(day: day) }
                    MessageView(entry: line.entry, headed: line.headed).padding(.top, line.headed ? 18 : 8)
                }
                // The answer says that the duck did not move; this says why, with the way out.
                if chat.stumbled, !chat.answering, flock.whyNot != nil { ControlsNotice().padding(.top, 14) }
                if !working.isEmpty { Thinking(text: "\(working) · Thinking…").frame(maxWidth: .infinity, alignment: .leading).padding(.top, 14) }
            }
            .padding(.horizontal, 16).padding(.bottom, 12)
            .frame(maxWidth: 760).frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.bottom, for: .initialOffset)
        .defaultScrollAnchor(.top, for: .alignment)
        // Growing keeps the bottom in place while following, and also when older lines come in above.
        .defaultScrollAnchor(following || chat.prepending ? .bottom : .top, for: .sizeChanges)
        .scrollPosition($position)
        .scrollDismissesKeyboard(.interactively)
        .onScrollGeometryChange(for: Place.self) { g in
            let below = g.contentSize.height + g.contentInsets.bottom - g.contentOffset.y - g.containerSize.height
            return Place(end: below < 60, top: g.contentOffset.y + g.contentInsets.top < 500)
        } action: { _, now in
            atEnd = now.end; atTop = now.top
            if touched { following = now.end }
            if now.end { unread = 0 }
            if now.top, touched { chat.older() }
        }
        // The anchor above does not hold a view that is pinned to an edge or was scrolled by a tap on the status bar.
        .onScrollGeometryChange(for: Extent.self) { Extent(height: $0.contentSize.height, y: $0.contentOffset.y + $0.contentInsets.top) } action: { old, now in
            guard chat.prepending, !following, now.height > old.height else { return }
            let missed = now.height - old.height - (now.y - old.y)
            if abs(missed) > 1 { position.scrollTo(y: now.y + missed) }
        }
        .onScrollPhaseChange { _, phase in
            switch phase {
            case .interacting, .decelerating: touched = true
            case .idle:
                if touched {
                    following = atEnd
                    // Every pull that ends at the top asks again, also after one that came while older lines were on their way.
                    if atTop, !atEnd { chat.older() }
                }
                // A tap on the status bar comes here without a drag.
                else if atTop, !atEnd { following = false; chat.older() }
                touched = false
                if atEnd { chat.trim() }
            default: break
            }
        }
        .onChange(of: chat.entries.last?.id) { _, _ in
            if chat.entries.last?.delivery == .answering { jump() } else if following { position.scrollTo(edge: .bottom) } else if !chat.prepending { unread += 1 }
        }
        .onChange(of: chat.only) { following = true; position.scrollTo(edge: .bottom) }
        // Before the button on it, which would be called so too.
        .accessibilityLabel("Conversation")
        .overlay(alignment: .bottomTrailing) { if !following, !atEnd { latest } }
        .animation(.snappy, value: following)
        #if DEBUG
        // -scroll 4: after four seconds goes to the top, the way a tap on the status bar does. That loads older lines, and
        // the line that was the first must still be at the top of the screen.
        .task {
            let wait = UserDefaults.standard.double(forKey: "scroll")
            guard wait > 0 else { return }
            try? await Task.sleep(for: .seconds(wait))
            func all(_ view: UIView) -> [UIScrollView] { ((view as? UIScrollView).map { [$0] } ?? []) + view.subviews.flatMap(all) }
            let views = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.flatMap(all)
            guard let list = views.max(by: { $0.contentSize.height < $1.contentSize.height }) else { return }
            list.setContentOffset(CGPoint(x: 0, y: -list.adjustedContentInset.top), animated: true)
        }
        #endif
    }
    private func jump() { following = true; unread = 0; withAnimation(.snappy) { position.scrollTo(edge: .bottom) } }
    private var latest: some View {
        Button(action: jump) {
            HStack(spacing: 6) {
                if unread > 0 { Text("\(unread) new").font(.subheadline.weight(.semibold)).monospacedDigit() }
                Image(systemName: "arrow.down").font(.body.weight(.semibold))
            }
            .foregroundStyle(Theme.ink).padding(.horizontal, unread > 0 ? 14 : 0).frame(minWidth: 44, minHeight: 44).contentShape(.capsule)
        }
        .buttonStyle(.plain).glassEffect(.regular.interactive(), in: .capsule)
        .accessibilityLabel("Latest message").padding(.trailing, 14).padding(.bottom, 10)
        .transition(.scale.combined(with: .opacity))
    }
    /// Agents at work elsewhere. This phone's own answer shows itself.
    private var working: String {
        guard chat.only == nil else { return "" }
        let all = flock.working.components(separatedBy: " · ").filter { !$0.isEmpty }
        return (chat.answering ? all.filter { $0 != "Chat" } : all).joined(separator: " · ")
    }
    private var lines: [Line] {
        var old: Row?
        return chat.entries.map { entry in
            let row = entry.row
            let sameDay = old.map { Calendar.current.isDate($0.date, inSameDayAs: row.date) } ?? false
            let goesOn = sameDay && old!.isPerson == row.isPerson && old!.source == row.source && row.ts - old!.ts < 300
            defer { old = row }
            return Line(entry: entry, day: sameDay ? nil : row.date, headed: !goesOn)
        }
    }
}

private struct DayLabel: View {
    var day: Date
    var body: some View {
        Text(Calendar.current.isDateInToday(day) ? "Today" : Calendar.current.isDateInYesterday(day) ? "Yesterday" : day.formatted(.dateTime.weekday(.wide).day().month(.wide)))
            .font(.caption.weight(.semibold)).foregroundStyle(Theme.sub).frame(maxWidth: .infinity).padding(.top, 20)
            .accessibilityAddTraits(.isHeader)
    }
}
