import QuackKit
import SwiftUI

/// What fills the Drive screen: the camera, the duck in 3D or the map, and all of the ducks when several are meant.
struct DriveStage: View {
    var deck: DriveDeck
    /// Room taken by the controls.
    var insets: EdgeInsets
    @Environment(Flock.self) private var flock
    var body: some View {
        if let duck = flock.calm.focus {
            Moving(id: duck.id) { DriveScene(scene: deck.main(for: duck), duck: $0, insets: insets, big: true, corner: deck.small(for: duck) != nil, floor: deck.floor, covers: [deck.cover].compactMap(\.self)) }.id("\(duck.id) \(deck.main(for: duck))").transition(.opacity)
        } else { Theme.stage }
    }
}

struct DriveScene: View {
    var scene: DriveDeck.Scene
    var duck: Duck
    var insets = EdgeInsets()
    var big = false
    /// Another picture lies over its right top corner.
    var corner = false
    var floor: CGFloat?
    var covers: [CGRect] = []
    var body: some View {
        switch scene {
        case .camera: CameraView(duck: duck, boxes: big, aims: big, insets: insets, main: big, floor: floor, covers: covers)
        case .twin:
            // The floor fades out under the controls, and the duck stands beside the small picture.
            TwinView(duck: duck, interactive: big)
                .mask { VStack(spacing: 0) { Color.black; LinearGradient(colors: [.black, .clear], startPoint: .top, endPoint: .bottom).frame(height: big ? 70 : 0) } }
                .mask { HStack(spacing: 0) { Color.black; LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: big && corner ? 60 : 0) } }
                .padding(insets).padding(.trailing, big && corner ? 44 : 0)
                .background(Theme.stage)
        case .map: MapCanvas(duck: duck).padding(insets).background(Theme.stage)
        }
    }
}

/// The small picture in the corner. Tap it to make it big; hold it to choose another.
struct DriveCorner: View {
    var deck: DriveDeck
    var duck: Duck
    var width: CGFloat
    var body: some View {
        if let small = deck.small(for: duck) {
            Button { withAnimation(.snappy) { deck.swap(for: duck) } } label: {
                // Only the picture moves. Around it the menu would be made anew many times a second, and its entries turn grey.
                Moving(id: duck.id) { DriveScene(scene: small, duck: $0) }
                    .allowsHitTesting(false)
                    .frame(width: width, height: width * 0.75)
                    .clipShape(.rect(cornerRadius: 16))
                    .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(.white.opacity(0.55), lineWidth: 1.5) }
                    .shadow(color: .black.opacity(0.25), radius: 10, y: 4)
                    .contentShape(.rect(cornerRadius: 16))
            }
            .buttonStyle(.plain)
            .onGeometryChange(for: CGRect.self) { $0.frame(in: .global) } action: { deck.cover = $0 }
            .onDisappear { deck.cover = nil }
            .contextMenu { DriveSceneMenu(deck: deck, duck: duck, corner: true) }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(Text("Small picture: \(Text(small.name))"))
            .accessibilityHint("Makes it big")
            .accessibilityAddTraits(.isButton)
        }
    }
}
/// What fills the screen, and what the camera can do.
struct DriveSceneButton: View {
    var deck: DriveDeck
    var duck: Duck
    @Environment(Flock.self) private var flock
    @State private var looksFor = false
    var body: some View {
        Menu {
            Section("Show") { DriveSceneMenu(deck: deck, duck: duck) }
            if CameraView.exists(on: duck) {
                let feed = VideoFeed.shared(duck.id, on: flock.api), clip = CameraKeeper.shared.since != nil
                Section("Camera") {
                    LookForButton(duck: duck, looksFor: $looksFor)
                    Button("Save picture", systemImage: "square.and.arrow.down") { CameraKeeper.shared.picture(feed) }
                    Button(clip ? "End the clip" : "Record a clip", systemImage: clip ? "stop.circle" : "record.circle") { CameraKeeper.shared.clip(feed) }
                    CameraFloatOption()
                }
            }
        } label: { Label("What to show", systemImage: deck.main(for: duck).symbol).labelStyle(.iconOnly) }
            .lookFor(duck.id, isPresented: $looksFor)
    }
}
struct DriveSceneMenu: View {
    var deck: DriveDeck
    var duck: Duck
    /// For the small picture instead of the big one.
    var corner = false
    var body: some View {
        let main = deck.main(for: duck), small = deck.small(for: duck)
        ForEach(deck.scenes(for: duck).filter { !corner || $0 != main }) { scene in
            Toggle(isOn: Binding { scene == (corner ? small : main) } set: { _ in
                withAnimation(.snappy) { if corner { deck.corner = scene } else if scene == small { deck.swap(for: duck) } else { deck.show(scene) } }
            }) { Label(scene.name, systemImage: scene.symbol) }
        }
        if corner || small == nil {
            Button(small == nil ? "Show the small picture" : "Hide", systemImage: small == nil ? "pip.enter" : "pip.exit") {
                withAnimation(.snappy) { deck.corner = small == nil ? .map : nil }
            }
        }
    }
}

/// Several ducks at once, each with its own picture. It takes the room that the controls leave, so none is covered.
struct DriveWall: View {
    var ducks: [Duck]
    @Environment(AppModel.self) private var model
    var body: some View {
        GeometryReader { geo in
            let grid = DriveGrid.fit(ducks.count, in: geo.size)
            ScrollView {
                VStack(spacing: 8) {
                    ForEach(Array(stride(from: 0, to: ducks.count, by: grid.columns)), id: \.self) { from in
                        HStack(spacing: 8) { ForEach(ducks[from..<min(ducks.count, from + grid.columns)]) { duck in tile(duck, grid.tile) } }
                    }
                }
                .frame(maxWidth: .infinity, minHeight: geo.size.height)
            }
            .scrollDisabled(!grid.scrolls).scrollClipDisabled(!grid.scrolls)
        }
    }
    private func tile(_ duck: Duck, _ size: CGSize) -> some View {
        Button { model.show(duck: duck.id) } label: {
            Moving(id: duck.id) { DriveScene(scene: CameraView.exists(on: $0) ? .camera : .twin, duck: $0) }
                .allowsHitTesting(false)
                .frame(width: size.width, height: size.height)
                .overlay(alignment: .bottomLeading) {
                    HStack(spacing: 5) { StatusDot(online: duck.online, warn: duck.mood.warn); Text(duck.name).font(.caption.weight(.semibold)).lineLimit(1) }
                        .padding(.horizontal, 8).padding(.vertical, 4).glassEffect(.regular.tint(Theme.pane), in: .capsule).padding(5)
                        .frame(maxWidth: size.width, alignment: .leading)
                }
                .clipShape(.rect(cornerRadius: 16))
                .overlay { RoundedRectangle(cornerRadius: 16).strokeBorder(Theme.line, lineWidth: 1) }
        }
        .buttonStyle(.plain).accessibilityLabel(duck.name).accessibilityHint("Shows this duck alone")
    }
}
