import AVFoundation
import NaturalLanguage
import QuackKit
import SwiftUI

/// Tells the agent something and shows its answer as it comes.
struct WatchTalk: View {
    @Environment(WristModel.self) private var model
    @AppStorage("readAloud") private var aloud = false
    @State private var speaker = WatchSpeaker()
    private let ideas = ["What do you see?", "How are you?", "Look around"]
    var body: some View {
        ScrollViewReader { place in
            WatchPage {
                VStack(alignment: .leading, spacing: 8) {
                    if model.talk.isEmpty {
                        WatchDictate { model.tell($0) }
                        if model.route == .alone { hint }
                        ForEach(ideas, id: \.self) { idea in
                            Button { model.tell(idea) } label: { WatchRow(title: idea) }.buttonStyle(WatchPress())
                        }
                    }
                    ForEach(model.talk) { WatchExchange(exchange: $0) }
                    if model.asking {
                        Button("Cancel") { model.cancelTelling() }.font(WatchFont.label).buttonStyle(WatchPress()).foregroundStyle(Theme.sub).frame(maxWidth: .infinity, minHeight: 32)
                    } else if !model.talk.isEmpty {
                        WatchDictate { model.tell($0) }
                        if model.route == .alone { hint }
                    }
                    Color.clear.frame(height: 1).id("end")
                }
            }
            .onChange(of: model.talk.last?.parts) { withAnimation { place.scrollTo("end", anchor: .bottom) } }
            .onChange(of: model.talk.count) { withAnimation { place.scrollTo("end", anchor: .bottom) } }
        }
        .navigationTitle("Talk")
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                Button("Read aloud", systemImage: aloud ? "speaker.wave.2.fill" : "speaker.slash.fill") { aloud.toggle(); if !aloud { speaker.stop() } }
                    .foregroundStyle(aloud ? Theme.green : Theme.ink)
                    .accessibilityValue(aloud ? "On" : "Off")
            }
        }
        .onChange(of: model.asking) { _, asking in
            if asking { speaker.stop() } else if aloud, let text = model.talk.last?.text { speaker.say(text) }
        }
        .onDisappear { speaker.stop() }
    }
    private var hint: some View {
        Text("Without your iPhone the duck can answer and stop, but not move.").font(WatchFont.small).foregroundStyle(Theme.sub).padding(.horizontal, 6).fixedSize(horizontal: false, vertical: true)
    }
}
struct WatchExchange: View {
    var exchange: WristModel.Exchange
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(exchange.question).font(WatchFont.body).foregroundStyle(Theme.ink)
                .padding(.horizontal, 11).padding(.vertical, 6).background(Theme.mint, in: .rect(cornerRadius: 15))
                .frame(maxWidth: .infinity, alignment: .trailing).padding(.leading, 18)
                .accessibilityLabel("You said: \(exchange.question)")
            if !exchange.text.isEmpty { Text(MarkdownBlock.line(exchange.text)).font(WatchFont.body).foregroundStyle(Theme.ink).padding(.horizontal, 4) }
            if let working = exchange.working { doing(working) } else if !exchange.done, exchange.text.isEmpty { doing("Thinking") }
            if let trouble = exchange.trouble { Label(trouble, systemImage: "exclamationmark.triangle.fill").font(WatchFont.label).foregroundStyle(Theme.amberText).padding(.horizontal, 4) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
    private func doing(_ text: String) -> some View {
        HStack(spacing: 7) { ProgressView().controlSize(.small).frame(width: 16, height: 16); Text(text).font(WatchFont.label).foregroundStyle(Theme.sub) }.padding(.horizontal, 4)
    }
}
/// Opens the watch's own input: dictation, scribble or the keyboard.
struct WatchDictate: View {
    var said: (String) -> Void
    var body: some View {
        TextFieldLink(prompt: Text("What should I tell the duck?")) { label } onSubmit: { said($0) }.buttonStyle(WatchPress())
    }
    private var label: some View {
        Label("Say something", systemImage: "mic.fill").font(WatchFont.title).foregroundStyle(Theme.onGreen)
            .lineLimit(1).minimumScaleFactor(0.7)
            .padding(.horizontal, 12)
            .frame(maxWidth: .infinity, minHeight: 40).background(Theme.green, in: .capsule)
    }
}

/// Reads answers aloud on the watch, in the language they are written in.
@MainActor final class WatchSpeaker {
    private let voice = AVSpeechSynthesizer()
    func say(_ text: String) {
        guard !text.isEmpty else { return }
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .spokenAudio, options: .duckOthers)
        let words = AVSpeechUtterance(string: text)
        if let language = NLLanguageRecognizer.dominantLanguage(for: text)?.rawValue { words.voice = AVSpeechSynthesisVoice(language: language) }
        voice.speak(words)
    }
    func stop() { if voice.isSpeaking { voice.stopSpeaking(at: .immediate) } }
}
