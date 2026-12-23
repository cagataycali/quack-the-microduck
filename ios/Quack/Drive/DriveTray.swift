import QuackKit
import SwiftUI

extension Theme {
    /// Behind words that float over a moving picture, so they stay readable on a white wall and in a dark room.
    static let pane = Color(light: 0xFFFFFF, dark: 0x0B1512).opacity(0.5)
    static let faint = Color(light: 0x14201B, dark: 0xF1F6F1).opacity(0.72)
}

/// The drawers under the thumb. One is open at a time, and the picture stays in sight.
enum DriveTray: String, CaseIterable, Identifiable {
    case moves, faces, sounds, light, body, combo, games
    var id: String { rawValue }
    var name: LocalizedStringKey {
        switch self { case .moves: "Moves"; case .faces: "Faces"; case .sounds: "Sounds"; case .light: "Light"; case .body: "Body"; case .combo: "Combo"; case .games: "Games" }
    }
    var symbol: String {
        switch self {
        case .moves: "sparkles"
        case .faces: "face.smiling"
        case .sounds: "speaker.wave.2.fill"
        case .light: "lightbulb.fill"
        case .body: "slider.horizontal.3"
        case .combo: "list.number"
        case .games: "soccerball"
        }
    }
}

struct DriveTrayBar: View {
    var deck: DriveDeck
    /// Only the pictures, for a low screen.
    var small = false
    @Environment(\.dynamicTypeSize) private var type
    var body: some View {
        HStack(spacing: 0) {
            ForEach(DriveTray.allCases) { tray in
                let on = deck.tray == tray
                Button { withAnimation(.snappy(duration: 0.3)) { deck.open(on ? nil : tray) } } label: {
                    VStack(spacing: 2) {
                        Image(systemName: tray.symbol).font(.system(size: 18, weight: .semibold)).frame(height: 22)
                        if !small, !type.isAccessibilitySize { Text(tray.name).font(.system(size: 10, weight: .medium)).lineLimit(1).fixedSize() }
                    }
                    .foregroundStyle(on ? AnyShapeStyle(Theme.green) : AnyShapeStyle(.primary))
                    .frame(width: small ? 40 : nil).frame(minHeight: small ? 48 : 50).frame(maxWidth: small ? nil : .infinity)
                    .background { if on { Capsule().fill(Theme.green.opacity(0.16)).padding(.vertical, 2) } }
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(tray.name).accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        .padding(.horizontal, 5)
        .frame(maxWidth: small ? nil : 440)
        .glassEffect(.regular.tint(Theme.pane), in: .capsule)
        .haptic(.selection, trigger: deck.tray)
    }
}

struct DriveTrayPanel: View {
    var deck: DriveDeck
    var tray: DriveTray
    @Environment(AppModel.self) private var model
    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Text(tray.name).font(.headline).fontDesign(.rounded).accessibilityAddTraits(.isHeader)
                Spacer()
                DriveTrayAction(deck: deck, tray: tray)
                Button { withAnimation(.snappy) { deck.open(nil) } } label: {
                    Image(systemName: "xmark").font(.system(size: 13, weight: .bold)).foregroundStyle(Theme.faint).frame(width: 44, height: 44).contentShape(.rect)
                }
                .buttonStyle(.plain).accessibilityLabel("Close")
            }
            .padding(.leading, 18).padding(.trailing, 4).padding(.top, 2)
            Group {
                switch tray {
                case .moves: MovesTray(deck: deck)
                case .faces: FacesTray(deck: deck)
                case .sounds: SoundsTray(deck: deck)
                case .light: LightTray(deck: deck)
                case .body: BodyTray(deck: deck)
                case .combo: ComboTray(deck: deck)
                case .games: GamesTray(deck: deck)
                }
            }
            .frame(maxHeight: .infinity, alignment: .top)
        }
        .glassEffect(.regular.tint(Theme.pane), in: .rect(cornerRadius: 28))
        .clipShape(.rect(cornerRadius: 28))
    }
}
/// The one thing beside a tray's title.
private struct DriveTrayAction: View {
    var deck: DriveDeck
    var tray: DriveTray
    private let speaker = DriveSpeaker.shared
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        Group {
            switch tray {
            case .moves: Button("Find moves", systemImage: "magnifyingglass") { model.go(.moves) }
            case .sounds: if flock.calm.targets.contains(where: { !$0.isReal }) {
                Button(speaker.muted ? "Unmute" : "Mute", systemImage: speaker.muted ? "speaker.slash.fill" : "speaker.wave.2") { speaker.muted.toggle() }
            }
            case .body: Button("Straighten", systemImage: "arrow.counterclockwise") { deck.straighten() }.disabled(!flock.calm.targets.contains(where: \.free))
            case .games: if flock.calm.targets.contains(where: { $0.online && !$0.games.isEmpty }) { Button("End game", systemImage: "xmark.circle") { deck.endGames() } }
            default: EmptyView()
            }
        }
        .font(.subheadline.weight(.medium)).labelStyle(.titleAndIcon).buttonStyle(.plain).foregroundStyle(Theme.green).frame(minHeight: 44)
    }
}

/// A button in a tray: a picture or a symbol, a name and a few words. Hold it to pin it to the screen.
struct DriveTile<Picture: View>: View {
    var title: String
    var detail = ""
    var warning = ""
    var playing = false
    var enabled = true
    var pin: DrivePin?
    var deck: DriveDeck
    var action: () -> Void
    @ViewBuilder var picture: Picture
    var body: some View {
        Button(action: action) {
            HStack(spacing: 10) {
                picture
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(.subheadline.weight(.semibold)).lineLimit(2).multilineTextAlignment(.leading)
                    if !warning.isEmpty { Label(warning, systemImage: "exclamationmark.triangle.fill").font(.caption2.weight(.semibold)).foregroundStyle(Theme.amberText) }
                    if !detail.isEmpty { Text(detail).font(.caption).foregroundStyle(Theme.faint).lineLimit(2).multilineTextAlignment(.leading) }
                }
                Spacer(minLength: 0)
                if playing { ProgressView().controlSize(.small) }
            }
            .padding(.horizontal, 12).padding(.vertical, 9).frame(minHeight: 54)
            .background(playing ? AnyShapeStyle(Theme.green.opacity(0.2)) : AnyShapeStyle(.primary.opacity(0.1)), in: .rect(cornerRadius: 16))
            .contentShape(.rect(cornerRadius: 16))
        }
        .buttonStyle(DrivePress()).disabled(!enabled).opacity(enabled || playing ? 1 : 0.45)
        .contextMenu { if let pin { DrivePinButton(deck: deck, pin: pin) } }
        .accessibilityElement(children: .combine)
    }
}
struct DrivePress: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed ? 0.96 : 1).animation(.snappy(duration: 0.15), value: configuration.isPressed)
            .haptic(.impact(weight: .light), trigger: configuration.isPressed) { _, down in down }
    }
}
struct DrivePinButton: View {
    var deck: DriveDeck
    var pin: DrivePin
    var body: some View {
        let on = deck.isPinned(pin)
        Button(on ? "Remove from favourites" : "Add to favourites", systemImage: on ? "star.slash" : "star") { withAnimation(.snappy) { deck.toggle(pin) } }
    }
}

/// The person's favourites, one tap away while driving.
struct DriveFavourites: View {
    var deck: DriveDeck
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var body: some View {
        let pins = deck.shown, held = flock.calm.targets.filter { $0.isReal && $0.live.control.holding }
        ScrollView(.horizontal) {
            HStack(spacing: 8) {
                if let duck = flock.calm.focus { CameraClipChip(feed: VideoFeed.shared(duck.id, on: flock.api)) }
                if !held.isEmpty {
                    Button { model.attempt { await flock.halt(held.map(\.id), release: true) } } label: {
                        Label("Release", systemImage: "hand.raised.fill").font(.subheadline.weight(.semibold)).foregroundStyle(Theme.amberText).padding(.horizontal, 13).frame(height: 44)
                            .glassEffect(.regular, in: .capsule).contentShape(.capsule)
                    }
                    .buttonStyle(DrivePress())
                    .accessibilityHint("This phone lets go of the controls")
                }
                ForEach(pins) { pin in
                    let playing = flock.calm.targets.contains { $0.control.effect == pin.name }
                    Button { deck.play(pin) } label: {
                        HStack(spacing: 6) {
                            if pin.kind == .face { FaceArt(name: pin.name).frame(width: 26, height: 22) } else { Image(systemName: symbol(pin.kind)).font(.footnote.weight(.semibold)) }
                            Text(deck.label(pin)).font(.subheadline.weight(.medium)).lineLimit(1)
                        }
                        .padding(.horizontal, 13).frame(height: 44)
                        .glassEffect(playing ? .regular.tint(Theme.green.opacity(0.4)) : .regular, in: .capsule)
                        .contentShape(.capsule)
                    }
                    .buttonStyle(DrivePress()).disabled(!deck.canPlay(pin)).opacity(deck.canPlay(pin) || playing ? 1 : 0.5)
                    .contextMenu { DrivePinButton(deck: deck, pin: pin) }
                }
            }
            .padding(.horizontal, 20)
        }
        .scrollIndicators(.hidden).scrollClipDisabled().scrollBounceBehavior(.basedOnSize, axes: .horizontal)
        .accessibilityLabel("Favourites")
    }
    private func symbol(_ kind: DrivePin.Kind) -> String {
        switch kind { case .face: "face.smiling"; case .move: DriveTray.moves.symbol; case .sound: DriveTray.sounds.symbol; case .combo: DriveTray.combo.symbol }
    }
}
