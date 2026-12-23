import QuackKit
import SwiftUI

/// One conversation with every channel in it, and the ways to talk: writing, voice and live.
struct TalkScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.horizontalSizeClass) private var width
    @State private var showsLog = false

    private var chat: ChatModel { model.chat }
    #if DEBUG
    /// -peek YES: the bar as the Duck tab shows it. -only telegram: the filter.
    private let inTalk = !UserDefaults.standard.bool(forKey: "peek")
    #else
    private let inTalk = true
    #endif
    private struct News: Equatable { var chat: Int; var open, here: Bool }

    var body: some View {
        TabStack(tab: .talk) {
            content
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(Theme.paper)
                .safeAreaBar(edge: .top, spacing: 0) { Ways() }
                .safeAreaBar(edge: .bottom, spacing: 0) { AskBar(inTalk: inTalk) }
                // On an iPad the bar is wider than its buttons, and the soft edge lets the words between them through.
                .scrollEdgeEffectStyle(width == .regular ? .hard : .automatic, for: .top)
                .navigationTitle("Talk").navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) { DuckPicker() }
                    ToolbarItem(placement: .primaryAction) { filter }
                }
                .navigationDestination(isPresented: $showsLog) { ActivityScreen() }
        }
        .task(id: News(chat: flock.lastChat, open: flock.connection == .open, here: model.tab == .talk)) {
            if model.tab == .talk { chat.refresh() }
        }
        #if DEBUG
        .task {
            if UserDefaults.standard.bool(forKey: "log") { showsLog = true }
            if let only = UserDefaults.standard.string(forKey: "only") { chat.only = Channel(rawValue: only) }
        }
        #endif
    }

    @ViewBuilder private var content: some View {
        if !chat.entries.isEmpty { Timeline() } else {
            switch chat.loading {
            case .never, .loading: ProgressView("Loading the conversation…").tint(Theme.green)
            case .failed(let why):
                ContentUnavailableView { Label("No conversation yet", systemImage: "wifi.exclamationmark") } description: { Text(why) } actions: {
                    Button("Try again") { chat.refresh() }.buttonStyle(.glassProminent)
                }
            case .loaded: empty
            }
        }
    }
    private var empty: some View {
        ScrollView {
            VStack(spacing: 12) {
                PixelDuck().frame(width: 84, height: 84).accessibilityHidden(true)
                Text(chat.only.map { "Nothing from \($0.name) yet" } ?? "Say something to \(flock.calm.focus?.name ?? "your ducks")").font(.title2.bold()).fontDesign(.rounded)
                Text(chat.only == nil ? "Ask how it feels, or for a little show. What you say by voice, on Telegram and what the Thinker does appears here too."
                    : "Everything said there will appear here.").foregroundStyle(Theme.sub)
                if chat.only != nil { Button("Show everything") { chat.only = nil }.buttonStyle(.glass) }
            }
            .multilineTextAlignment(.center).padding(32).frame(maxWidth: 440).frame(maxWidth: .infinity)
        }
        .defaultScrollAnchor(.center).scrollBounceBehavior(.basedOnSize)
    }
    private var filter: some View {
        @Bindable var chat = model.chat
        return Menu {
            Picker("Show", selection: $chat.only) {
                Label("Everything", systemImage: "tray.full").tag(Channel?.none)
                ForEach(Channel.allCases, id: \.self) { Label($0.name, systemImage: $0.symbol).tag(Channel?.some($0)) }
            }
            Divider()
            Button("Activity log", systemImage: "clock.arrow.circlepath") { showsLog = true }
        } label: {
            Label("Show", systemImage: chat.only == nil ? "line.3.horizontal.decrease" : "line.3.horizontal.decrease.circle.fill")
        }
        .accessibilityValue(chat.only?.name ?? "Everything")
    }
}

/// The other ways to talk, and what they are doing now.
private struct Ways: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                if let only = model.chat.only {
                    Button { model.chat.only = nil } label: { Label("Only \(only.name)", systemImage: "xmark").font(.subheadline.weight(.medium)).padding(.horizontal, 14).frame(minHeight: 40) }
                        .buttonStyle(.plain).foregroundStyle(Theme.amberText).glassEffect(.regular.interactive(), in: .capsule)
                        .accessibilityLabel("Showing only \(only.name). Show everything")
                }
                way(.call, "Voice", model.voice.isOn ? "In a call" : flock.calls.isEmpty ? nil : flock.calls, "waveform", on: model.voice.isOn || !flock.calls.isEmpty)
                way(.live, "Live", model.session.isOn ? "Watching" : nil, "eye.fill", on: model.session.isOn)
                way(.agents, "Agents", nil, "sparkles", on: false)
            }
            .padding(.horizontal, 16).padding(.vertical, 6)
        }
        .scrollIndicators(.hidden).scrollBounceBehavior(.basedOnSize, axes: .horizontal)
    }
    private func way(_ screen: Screen, _ name: LocalizedStringKey, _ state: String?, _ symbol: String, on: Bool) -> some View {
        NavigationLink(value: screen) {
            HStack(spacing: 7) {
                Image(systemName: symbol).symbolEffect(.variableColor.iterative, isActive: on)
                Text(name).fontWeight(.semibold)
                if let state { Text(state).lineLimit(1).opacity(0.85) }
            }
            .font(.subheadline).foregroundStyle(on ? Theme.onGreen : Theme.ink).padding(.horizontal, 14).frame(minHeight: 40).contentShape(.capsule)
        }
        .buttonStyle(.plain)
        .glassEffect(on ? .regular.tint(Theme.green).interactive() : .regular.interactive(), in: .capsule)
        .accessibilityElement(children: .combine)
    }
}
