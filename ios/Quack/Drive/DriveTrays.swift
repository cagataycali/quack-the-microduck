import QuackKit
import SwiftUI

/// Two tiles in a row, or one when the words are big.
private func columns(_ type: DynamicTypeSize, _ least: CGFloat = 140) -> [GridItem] {
    type.isAccessibilitySize ? [GridItem(.flexible())] : [GridItem(.adaptive(minimum: least), spacing: 8)]
}
private struct TrayScroll<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View { ScrollView { content.padding(.horizontal, 14).padding(.bottom, 14) }.scrollBounceBehavior(.basedOnSize) }
}

struct MovesTray: View {
    var deck: DriveDeck
    @Environment(\.dynamicTypeSize) private var type
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        let moves = deck.moves
        TrayScroll {
            if moves.isEmpty {
                DriveEmpty(symbol: DriveTray.moves.symbol, text: "Nothing learned yet. Find moves that people published for this duck.") {
                    Button("Find moves") { model.go(.moves) }.buttonStyle(.glassProminent)
                }
            } else {
                LazyVGrid(columns: columns(type), spacing: 8) {
                    ForEach(moves) { move in
                        DriveTile(title: move.label, detail: move.facts, warning: move.trusted ? "" : "Falls over",
                                  playing: flock.calm.targets.contains { $0.control.effect == move.name },
                                  enabled: flock.calm.targets.contains(where: deck.canDo(move.name)), pin: .init(.move, move.name), deck: deck) { deck.perform(move) } picture: { EmptyView() }
                            .accessibilityHint(move.about)
                    }
                }
            }
        }
    }
}

struct FacesTray: View {
    var deck: DriveDeck
    @Environment(Flock.self) private var flock
    var body: some View {
        let faces = deck.faces
        TrayScroll {
            if faces.isEmpty { DriveEmpty(symbol: "face.dashed", text: "The duck offers no expressions now.") { EmptyView() } }
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 78), spacing: 8)], spacing: 8) {
                ForEach(faces, id: \.self) { face in
                    let playing = flock.calm.targets.contains { $0.control.effect == face }, able = flock.calm.targets.contains(where: deck.canShow(face))
                    Button { deck.express(face) } label: {
                        VStack(spacing: 4) {
                            FaceArt(name: face).frame(width: 46, height: 38)
                            Text(face.titled).font(.caption.weight(.medium)).lineLimit(1).minimumScaleFactor(0.8)
                        }
                        .padding(.vertical, 9).frame(maxWidth: .infinity)
                        .background(playing ? AnyShapeStyle(Theme.green.opacity(0.24)) : AnyShapeStyle(.primary.opacity(0.1)), in: .rect(cornerRadius: 16))
                        .contentShape(.rect(cornerRadius: 16))
                    }
                    .buttonStyle(DrivePress()).disabled(!able).opacity(able || playing ? 1 : 0.45)
                    .contextMenu { DrivePinButton(deck: deck, pin: .init(.face, face)) }
                    .accessibilityLabel(face.titled)
                }
            }
        }
    }
}

struct SoundsTray: View {
    var deck: DriveDeck
    @Environment(\.dynamicTypeSize) private var type
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        let ready = flock.calm.targets.contains(where: \.ready), volume = deck.lead?.volume
        TrayScroll {
            VStack(spacing: 12) {
                LazyVGrid(columns: columns(type, 96), spacing: 8) {
                    ForEach(model.settings?.sounds ?? [], id: \.self) { sound in
                        if sound == HeldSound.name { HeldSound(deck: deck, enabled: ready) } else {
                            Button { deck.sound(sound) } label: { SoundFace(name: sound, on: false) }
                                .buttonStyle(DrivePress()).disabled(!ready).opacity(ready ? 1 : 0.45)
                                .contextMenu { DrivePinButton(deck: deck, pin: .init(.sound, sound)) }
                        }
                    }
                }
                if let volume {
                    DriveSlider(title: "Volume", value: (deck.volume.held ?? volume / 100) * 100, range: 0...100, neutral: 0, low: "speaker.fill", high: "speaker.wave.3.fill",
                                text: { "\(Int(near: $0))%" }, enabled: ready) { deck.volume.change($0 / 100) }
                } else { Text("This duck does not say how loud it is.").font(.footnote).foregroundStyle(Theme.faint) }
            }
        }
    }
}
private struct SoundFace: View {
    var name: String
    var on: Bool
    var hint: LocalizedStringKey?
    var body: some View {
        VStack(spacing: 1) {
            Label(name.titled, systemImage: "waveform").font(.subheadline.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.8).symbolEffect(.variableColor.iterative, isActive: on)
            if let hint { Text(hint).font(.caption2).opacity(0.7) }
        }
        .foregroundStyle(on ? AnyShapeStyle(Theme.onGreen) : AnyShapeStyle(.primary))
        .padding(.horizontal, 8).frame(maxWidth: .infinity, minHeight: 50)
        .background(on ? AnyShapeStyle(Theme.green) : AnyShapeStyle(.primary.opacity(0.1)), in: .rect(cornerRadius: 16))
        .contentShape(.rect(cornerRadius: 16))
    }
}
/// The one sound that lasts as long as it is held. The dashboard wants to hear so ten times a second.
private struct HeldSound: View {
    static let name = "wheee"
    var deck: DriveDeck
    var enabled: Bool
    @State private var ride: Task<Void, Never>?
    var body: some View {
        SoundFace(name: Self.name, on: ride != nil, hint: "Hold")
            .overlay { DrivePad(enabled: enabled) { $0 == nil ? land() : take() } }
            .opacity(enabled ? 1 : 0.45)
            .accessibilityElement().accessibilityLabel("\(Self.name.titled), hold").accessibilityAddTraits(.isButton)
            .accessibilityAction { take(); Task { try? await Task.sleep(for: .seconds(1.5)); land() } }
    }
    private func take() {
        guard ride == nil else { return }
        if AppPreferences.haptics { UIImpactFeedbackGenerator(style: .medium).impactOccurred() }
        ride = Task {
            do {
                while !Task.isCancelled {
                    try await AppModel.shared.flock?.send("sound", ["name": .string(Self.name), "on": true])
                    try await Task.sleep(for: .milliseconds(110))
                }
            } catch is CancellationError {} catch { DriveDeck.say(error); ride = nil }
        }
    }
    private func land() {
        guard ride != nil else { return }
        ride?.cancel(); ride = nil
        DriveSpeaker.shared.hush()
        Task { try? await AppModel.shared.flock?.send("sound", ["name": .string(Self.name), "on": false]) }
    }
}

struct LightTray: View {
    var deck: DriveDeck
    @Environment(AppModel.self) private var model
    var body: some View {
        let seen = deck.lead?.light, enabled = deck.lead?.ready == true && seen != nil
        let lamp = deck.light.held ?? seen.map { DriveLamp(on: $0.on, color: $0.color, level: $0.level) } ?? DriveLamp()
        TrayScroll {
            VStack(spacing: 14) {
                Toggle("On", isOn: Binding { lamp.on } set: { change(lamp) { $0.on = $1 }($0) }).font(.body.weight(.medium)).tint(Theme.green)
                HStack(spacing: 0) {
                    ForEach(model.settings?.lights ?? [], id: \.self) { name in
                        let on = lamp.on && lamp.color == name
                        Button { change(lamp) { $0.on = true; $0.color = $1 }(name) } label: {
                            Circle().fill(DriveLamp.paint(name)).stroke(.primary.opacity(0.25), lineWidth: 1).frame(width: 32, height: 32)
                                .padding(4).overlay { if on { Circle().stroke(Theme.green, lineWidth: 3) } }
                                .frame(maxWidth: .infinity, minHeight: 48).contentShape(.rect)
                        }
                        .buttonStyle(DrivePress()).accessibilityLabel(name.titled).accessibilityAddTraits(on ? .isSelected : [])
                    }
                }
                DriveSlider(title: "Brightness", value: lamp.level * 100, range: 5...100, neutral: 5, low: "sun.min.fill", high: "sun.max.fill",
                            text: { "\(Int(near: $0))%" }, enabled: true) { change(lamp) { $0.on = true; $0.level = $1 / 100 }($0) }
                if seen == nil { Text("The duck does not report its light now.").font(.footnote).foregroundStyle(Theme.faint) }
            }
            .disabled(!enabled).opacity(enabled ? 1 : 0.5)
        }
    }
    private func change<T>(_ lamp: DriveLamp, _ edit: @escaping (inout DriveLamp, T) -> Void) -> (T) -> Void {
        { value in var next = lamp; edit(&next, value); deck.light.change(next) }
    }
}
struct DriveLamp: Equatable {
    var on = false, color = "white", level = 1.0
    /// The names are colours of the web, so an unknown one shows as grey.
    static func paint(_ name: String) -> Color {
        let known: [String: UInt32] = ["white": 0xFFFFFF, "red": 0xFF3B30, "green": 0x34C759, "blue": 0x2F6BFF, "yellow": 0xFFD60A, "cyan": 0x32D7F0, "magenta": 0xE83BE8, "orange": 0xFF9500, "purple": 0xAF52DE, "pink": 0xFF5C8A]
        return Color(hex: known[name] ?? 0x9AA09C)
    }
}

struct BodyTray: View {
    var deck: DriveDeck
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        let duck = deck.lead.flatMap { flock.duck($0.id) }, reach = deck.reach, free = flock.calm.targets.contains(where: \.free)
        let look = deck.head.held ?? deck.seenLook, driving = flock.calm.targets.contains(where: \.control.driving)
        let still = free && duck?.seat != true && !driving
        let stance = duck?.stance ?? Stance(), pose = deck.pose.held ?? DrivePose(height: stance.height, roll: stance.roll, pitch: stance.pitch)
        TrayScroll {
            VStack(spacing: 6) {
                seat(free: free && !driving)
                title("Head") {
                    if duck?.isReal == true {
                        Menu {
                            Picker("Head response", selection: Bindable(deck).response) {
                                Text("As the robot likes").tag(Double?.none); Text("Smooth").tag(Double?.some(0.1)); Text("Quick").tag(Double?.some(0.4)); Text("At once").tag(Double?.some(1))
                            }
                        } label: { Label("Response", systemImage: "speedometer").font(.footnote.weight(.medium)) }
                    }
                }
                // Right and up are to the right on every slider, whatever the sign of the joint.
                turn("Turn", look.yaw, reach.head("yaw"), ["left", "right"], ["arrow.left", "arrow.right"], free) { v in deck.look { $0.yaw = v } }
                turn("Nod", look.pitch, reach.head("pitch"), ["down", "up"], ["arrow.down", "arrow.up"], free) { v in deck.look { $0.pitch = v } }
                turn("Tilt", look.roll, reach.head("roll"), ["left", "right"], ["arrow.counterclockwise", "arrow.clockwise"], free, flipped: false) { v in deck.look { $0.roll = v } }
                turn("Neck", look.neck, reach.head("neck"), ["down", "up"], ["arrow.down.to.line", "arrow.up.to.line"], free) { v in deck.look { $0.neck = v } }
                title("Body") { EmptyView() }
                DriveSlider(title: "Height", value: pose.height, range: reach.body("height"), neutral: 0, low: "arrow.down.to.line", high: "arrow.up.to.line",
                            text: { "\(Int(near: $0)) mm" }, enabled: still) { v in deck.pose.change(pose.with { $0.height = v.rounded() }) }
                turn("Side", pose.roll, reach.body("roll"), ["left", "right"], ["arrow.left", "arrow.right"], still, flipped: false) { v in deck.pose.change(pose.with { $0.roll = v }) }
                turn("Front", pose.pitch, reach.body("pitch"), ["back", "forward"], ["arrow.backward.to.line", "arrow.forward.to.line"], still, flipped: false) { v in deck.pose.change(pose.with { $0.pitch = v }) }
                DriveSlider(title: "Beak", value: (deck.beak.held ?? stance.open) * 100, range: 0...100, neutral: 0, low: "mouth", high: "mouth.fill",
                            text: { "\(Int(near: $0))%" }, enabled: free) { deck.beak.change($0 / 100) }
                if duck?.seat == true { Text("Sitting, it moves only its head and beak.").font(.footnote).foregroundStyle(Theme.faint).padding(.top, 4) }
            }
        }
    }
    @ViewBuilder private func seat(free: Bool) -> some View {
        let targets = flock.calm.targets
        if targets.contains(where: { $0.seat != nil }) {
            let canSit: (Duck) -> Bool = { $0.free && $0.live.seat == false && $0.live.locomotion != "roller" }
            let down = targets.contains(where: canSit) || !targets.contains { $0.seat == true }
            Button {
                model.send("seat", ["name": down ? "sit" : "stand"], to: { down ? canSit($0) : $0.free && $0.live.seat == true })
            } label: { Label(down ? "Sit down" : "Stand up", systemImage: down ? "chair.fill" : "figure.stand").font(.subheadline.weight(.semibold)).frame(maxWidth: .infinity, minHeight: 32) }
                .buttonStyle(.glass).disabled(!free || down && !targets.contains(where: canSit))
            if targets.contains(where: { $0.locomotion == "roller" }) {
                Text("Switch to walk mode in Care to sit or wander.").font(.footnote).foregroundStyle(Theme.amberText)
            }
        }
    }
    private func title(_ text: LocalizedStringKey, @ViewBuilder more: () -> some View) -> some View {
        HStack { Text(text).font(.footnote.weight(.semibold)).foregroundStyle(Theme.faint).accessibilityAddTraits(.isHeader); Spacer(); more() }.padding(.top, 8)
    }
    private func turn(_ title: LocalizedStringKey, _ value: Double, _ range: ClosedRange<Double>, _ ways: [String], _ symbols: [String], _ enabled: Bool, flipped: Bool = true,
                      change: @escaping (Double) -> Void) -> some View {
        let sign = flipped ? -1.0 : 1.0, shown = flipped ? -range.upperBound ... -range.lowerBound : range
        return DriveSlider(title: title, value: value * sign, range: shown, neutral: 0, low: symbols[0], high: symbols[1],
                           text: { v in Int(near: v) == 0 ? "0°" : "\(Int(near: abs(v)))° \(v < 0 ? ways[0] : ways[1])" }, enabled: enabled) { change(($0 * sign).rounded()) }
    }
}
struct DrivePose: Equatable {
    var height = 0.0, roll = 0.0, pitch = 0.0
    func with(_ edit: (inout DrivePose) -> Void) -> DrivePose { var p = self; edit(&p); return p }
}

/// A slider that snaps to its middle and shows its value in words.
struct DriveSlider: View {
    var title: LocalizedStringKey
    var value: Double
    var range: ClosedRange<Double>
    var neutral: Double
    var low, high: String
    var text: (Double) -> String
    var enabled: Bool
    var change: (Double) -> Void
    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Text(title).font(.subheadline)
                Spacer()
                Text(text(value)).font(.subheadline).monospacedDigit().foregroundStyle(Theme.faint)
            }
            Slider(value: Binding { min(range.upperBound, max(range.lowerBound, value)) } set: { v in
                // Close to the middle is the middle: the way back to straight must be easy.
                let near = (range.upperBound - range.lowerBound) * 0.025
                change(abs(v - neutral) < near ? neutral : v)
            }, in: range, neutralValue: min(range.upperBound, max(range.lowerBound, neutral))) { Text(title) } minimumValueLabel: { symbol(low) } maximumValueLabel: { symbol(high) }
                .tint(Theme.green)
                .accessibilityValue(text(value))
        }
        .disabled(!enabled).opacity(enabled ? 1 : 0.45)
    }
    private func symbol(_ name: String) -> some View { Image(systemName: name).font(.caption.weight(.semibold)).foregroundStyle(Theme.faint).frame(width: 22) }
}

struct GamesTray: View {
    var deck: DriveDeck
    @Environment(\.dynamicTypeSize) private var type
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        let targets = flock.targets, real = targets.contains(where: \.isReal)
        let photo: (Duck) -> Bool = { $0.free && $0.isReal && $0.live.seat != true }
        TrayScroll {
            VStack(spacing: 10) {
                ForEach(targets.filter { $0.online && !$0.games.isEmpty }) { duck in
                    ForEach(DriveGame.news(duck), id: \.self) { news in
                        HStack(spacing: 10) {
                            Image(systemName: "gamecontroller.fill").foregroundStyle(Theme.green)
                            VStack(alignment: .leading, spacing: 1) {
                                Text(targets.count > 1 ? "\(duck.name) · \(news.title)" : news.title).font(.subheadline.weight(.semibold))
                                if !news.detail.isEmpty { Text(news.detail).font(.caption).monospacedDigit().foregroundStyle(Theme.faint) }
                            }
                            Spacer()
                        }
                        .padding(12).background(Theme.green.opacity(0.16), in: .rect(cornerRadius: 16)).accessibilityElement(children: .combine)
                    }
                }
                LazyVGrid(columns: columns(type), spacing: 8) {
                    ForEach(DriveGame.all.filter { !$0.real || real }) { game in
                        DriveTile(title: game.label, detail: game.about, playing: targets.contains(where: game.runs), enabled: targets.contains(where: game.canStart), deck: deck) { deck.start(game) }
                            picture: { Image(systemName: game.symbol).font(.title3).foregroundStyle(Theme.green).frame(width: 28) }
                    }
                    if real {
                        DriveTile(title: "Take a photo", detail: "Poses, counts down and keeps it", playing: targets.contains { $0.control.effect == "photo" }, enabled: targets.contains(where: photo), deck: deck) {
                            model.send("photo", to: photo)
                        } picture: { Image(systemName: "camera.fill").font(.title3).foregroundStyle(Theme.green).frame(width: 28) }
                    }
                }
            }
        }
    }
}

struct DriveEmpty<Action: View>: View {
    var symbol: String
    var text: LocalizedStringKey
    @ViewBuilder var action: Action
    var body: some View {
        VStack(spacing: 12) {
            Image(systemName: symbol).font(.title).foregroundStyle(Theme.faint)
            Text(text).font(.subheadline).foregroundStyle(Theme.faint).multilineTextAlignment(.center)
            action
        }
        .frame(maxWidth: .infinity).padding(.vertical, 24)
    }
}
