import QuackKit
import SwiftUI

/// Where you tell the duck something. Sends to the shared conversation; the Duck tab and Talk both show it.
struct AskBar: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    /// The Talk tab shows the answer in the conversation, the Duck tab above the bar.
    var inTalk = false
    @FocusState private var typing: Bool
    @State private var dictation = Dictation()

    private var chat: ChatModel { model.chat }
    private var isEmpty: Bool { chat.draft.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
    private var prompt: String { "Ask \(flock.calm.focus?.name ?? "the flock")…" }

    var body: some View {
        @Bindable var chat = model.chat
        VStack(spacing: 8) {
            if !inTalk, let latest = chat.latest { AnswerPeek(answer: latest) }
            if !dictation.problem.isEmpty { trouble }
            if chat.picture { PictureNote() }
            if isEmpty, !chat.answering, !dictation.isOn { Suggestions { typing = true } }
            GlassEffectContainer(spacing: 8) {
                HStack(alignment: .bottom, spacing: 8) {
                    if chat.canSee(flock) {
                        round(chat.picture ? "eye.fill" : "eye", "Send what the duck sees", on: chat.picture) { withAnimation(.snappy) { chat.picture.toggle() } }
                            .accessibilityAddTraits(chat.picture ? .isSelected : [])
                    }
                    field($chat.draft)
                    if isEmpty, !typing, !dictation.isOn {
                        round("waveform", "Talk by voice", on: model.voice.isOn) { model.go(.call) }.transition(.scale.combined(with: .opacity))
                    }
                }
            }
        }
        .padding(.horizontal, 12).padding(.bottom, 8)
        .frame(maxWidth: 720)
        .animation(.snappy, value: isEmpty).animation(.snappy, value: typing).animation(.snappy, value: chat.answering)
        .haptic(.impact(weight: .light), trigger: chat.answering)
        .onChange(of: chat.canSee(flock)) { _, can in if !can { chat.picture = false } }
        .onChange(of: model.voice.isOn || model.session.isOn) { _, on in if on { dictation.stop() } }
        .onChange(of: flock.lastChat) { if !inTalk { chat.settle() } }
        .onDisappear { dictation.stop() }
        #if DEBUG
        .task {
            let args = UserDefaults.standard
            // -ask "text" sends, -draft "text" types, -typing YES opens the keyboard.
            guard inTalk || model.tab == .duck || args.bool(forKey: "peek") else { return }
            if args.bool(forKey: "typing") { typing = true }
            if let text = args.string(forKey: "draft") { chat.draft = text }
            if let text = args.string(forKey: "ask"), !text.isEmpty, !chat.answering {
                args.removeVolatileDomain(forName: UserDefaults.argumentDomain)
                chat.send(text)
            }
        }
        #endif
    }

    private func field(_ draft: Binding<String>) -> some View {
        HStack(alignment: .bottom, spacing: 0) {
            TextField(prompt, text: draft, axis: .vertical)
                .lineLimit(1...6).focused($typing).padding(.leading, 16).padding(.vertical, 11)
                .accessibilityLabel(prompt)
                // Return is a new line on the phone's keyboard, and sends from a real one.
                .onKeyPress(.return, phases: .down) { press in
                    guard press.modifiers.isEmpty else { return .ignored }
                    submit(); return .handled
                }
            Group {
                if chat.answering {
                    small("stop.fill", "End the answer", Theme.ink, Theme.paper) { chat.cancel() }
                } else if !isEmpty {
                    small("arrow.up", "Send", Theme.green, Theme.onGreen, submit)
                }
                if isEmpty || dictation.isOn, !model.voice.isOn, !model.session.isOn, !chat.answering {
                    Button(action: dictate) {
                        Image(systemName: dictation.isOn ? "waveform" : "mic").font(.body.weight(.medium))
                            .symbolEffect(.variableColor.iterative, isActive: dictation.state == .on)
                            .foregroundStyle(dictation.isOn ? Theme.green : Theme.sub).frame(width: 44, height: 44).contentShape(.rect)
                    }
                    .buttonStyle(.plain).accessibilityLabel(dictation.isOn ? "End dictation" : "Dictate")
                }
            }
        }
        .frame(minHeight: 44)
        .glassEffect(.regular.interactive(), in: .rect(cornerRadius: 22))
        .disabled(flock.connection == .signedOut)
    }
    private func round(_ symbol: String, _ label: String, on: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.body.weight(.semibold)).foregroundStyle(on ? Theme.onGreen : Theme.ink)
                .frame(width: 44, height: 44).contentShape(.circle)
        }
        .buttonStyle(.plain)
        .glassEffect(on ? .regular.tint(Theme.green).interactive() : .regular.interactive(), in: .circle)
        .accessibilityLabel(label)
    }
    private func small(_ symbol: String, _ label: String, _ fill: Color, _ ink: Color, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: symbol).font(.subheadline.weight(.bold)).foregroundStyle(ink)
                .frame(width: 32, height: 32).background(fill, in: .circle).frame(width: 44, height: 44).contentShape(.rect)
        }
        .buttonStyle(.plain).accessibilityLabel(label)
    }
    private var trouble: some View {
        HStack {
            Label(dictation.problem, systemImage: "mic.slash").font(.subheadline)
            Spacer()
            if dictation.refused { Button("Settings") { if let url = URL(string: UIApplication.openSettingsURLString) { UIApplication.shared.open(url) } } }
            Button("Close", systemImage: "xmark") { dictation.problem = "" }.labelStyle(.iconOnly).frame(minWidth: 32, minHeight: 32)
        }
        .padding(.horizontal, 14).padding(.vertical, 8).glassEffect(.regular, in: .rect(cornerRadius: 18))
    }

    private func submit() { dictation.stop(); chat.submit() }
    private func dictate() {
        if dictation.isOn { dictation.stop(); return }
        dictation.start(after: chat.draft, names: flock.about.flatMap { [$0.name] + $0.moves.map(\.label) }) { chat.draft = $0 }
    }
}

/// What can be asked. A tap sends it; holding it down lets you change it first.
private struct Suggestions: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var edit: () -> Void
    var body: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                ForEach(list, id: \.self) { text in
                    Button(text) { model.chat.send(text) }
                        .font(.subheadline.weight(.medium)).foregroundStyle(Theme.ink).buttonStyle(.plain)
                        .padding(.horizontal, 14).frame(minHeight: 36).contentShape(.capsule).glassEffect(.regular.interactive(), in: .capsule)
                        .contextMenu { Button("Edit first", systemImage: "pencil") { model.chat.draft = text; edit() } }
                }
            }
        }
        .scrollIndicators(.hidden).scrollClipDisabled()
        .disabled(flock.connection == .signedOut)
    }
    private var list: [String] {
        var all = ["Battery?", "Look left, then chirp", "What do you remember?", "Find moves hop"]
        if model.chat.canSee(flock) { all.insert("What do you see?", at: 1) }
        if flock.calm.targets.contains(where: \.fallen) { all.insert("Get up", at: 0) }
        return all
    }
}

/// The next message takes a picture along. Says where it goes.
private struct PictureNote: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @State private var image: UIImage?
    var body: some View {
        HStack(spacing: 12) {
            Group {
                if let image { Image(uiImage: image).resizable().scaledToFill() } else { Image(systemName: "camera.fill").foregroundStyle(Theme.sub) }
            }
            .frame(width: 60, height: 44).background(Theme.base).clipShape(.rect(cornerRadius: 10)).accessibilityHidden(true)
            Text(flock.api.dashboard.isDemo ? "Your next message takes along what \(flock.calm.focus?.name ?? "the flock") sees. In the demo it stays on this device."
                 : "What \(flock.calm.focus?.name ?? "the flock") sees goes to \(model.chat.provider) with your next message.").font(.footnote)
            Spacer(minLength: 0)
            Button("Leave the picture out", systemImage: "xmark") { withAnimation(.snappy) { model.chat.picture = false } }
                .labelStyle(.iconOnly).buttonStyle(.plain).foregroundStyle(Theme.sub).frame(width: 36, height: 44).contentShape(.rect)
        }
        .padding(8).glassEffect(.regular, in: .rect(cornerRadius: 20))
        .task(id: flock.calm.focus?.id) {
            let duck = flock.calm.targets.first { $0.live.camera }?.id ?? ""
            image = (try? await flock.api.snapshot(duck)).flatMap(UIImage.init(data:))
        }
    }
}

/// The answer, in short, above the bar of the Duck tab. A tap opens the conversation.
private struct AnswerPeek: View {
    @Environment(AppModel.self) private var model
    var answer: Conversation.Answer
    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Button { model.go(.talk) } label: {
                HStack(alignment: .top, spacing: 10) {
                    symbol.frame(width: 22, height: 22)
                    Text(line).font(.subheadline).lineLimit(4).multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
                }
                .contentShape(.rect)
            }
            .buttonStyle(.plain).accessibilityHint("Opens the conversation")
            Button("Hide", systemImage: "xmark") { withAnimation(.snappy) { model.chat.dismissLatest() } }
                .labelStyle(.iconOnly).font(.footnote.weight(.semibold)).buttonStyle(.plain).foregroundStyle(Theme.sub).frame(width: 28, height: 22).contentShape(.rect.inset(by: -10))
        }
        .padding(14).glassEffect(.regular, in: .rect(cornerRadius: Theme.radius))
        .transition(.move(edge: .bottom).combined(with: .opacity))
    }
    @ViewBuilder private var symbol: some View {
        switch answer.state {
        case .waiting, .writing: ProgressView().controlSize(.small)
        case .failed: Image(systemName: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText)
        case .done, .stopped: Image(systemName: "bubble.left.fill").foregroundStyle(Theme.green)
        }
    }
    private var line: String {
        if case .failed(let why) = answer.state { return why }
        let words = MarkdownBlock.read(answer.text, growing: true).map(\.plain).filter { !$0.isEmpty }.joined(separator: " ")
        if !words.isEmpty { return words }
        if case .tool(let tool)? = answer.parts.last { return tool.ok == nil ? "\(tool.name.titled)…" : tool.text.isEmpty ? tool.name.titled : MarkdownBlock.summary(tool.text) }
        return answer.state == .stopped ? "Answer ended." : "Thinking…"
    }
}
