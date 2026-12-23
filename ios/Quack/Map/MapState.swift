import QuackKit
import SwiftUI

/// What a person pointed at.
enum Picked: Equatable {
    case spot(MapSpot), place(Place), sighting(SightingGroup), duck
}
/// Something to ask before it happens.
struct MapQuestion: Identifiable {
    let id = UUID()
    var title, text, yes: String
    var destructive = false
    var act: @MainActor () -> Void
}
/// A sentence for the agent: only agents can name places.
enum NamingJob: Identifiable, Equatable {
    case name(MapSpot), remove(Place)
    var id: String { switch self { case .name(let s): "name \(s)"; case .remove(let p): "remove \(p.name)" } }
}

/// The map screen's own state: where it is looked at from and what is chosen on it.
@MainActor @Observable
final class MapState {
    enum Framing { case whole, follow, free }
    var camera = MapCamera()
    var view = MapViewport(size: .zero)
    var framing = Framing.whole
    var picked: Picked?
    var question: MapQuestion?
    var naming: NamingJob?
    /// Set once the first map was fitted to the screen.
    var fitted = false
    var opened = Date.now

    func fit(_ area: MapArea, animated: Bool = true) {
        guard view.size.width > 0 else { return }
        let camera = MapCamera.fitting(area, in: view)
        withAnimation(animated && fitted ? .smooth(duration: 0.5) : nil) { self.camera = camera }
        fitted = true
    }
    /// Brings a chosen spot out from under the card that opens for it.
    func reveal(_ spot: MapSpot, cardHeight: CGFloat) {
        let p = camera.point(spot, in: view), lowest = view.size.height - cardHeight - 30
        if p.y > lowest {
            framing = .free
            withAnimation(.smooth(duration: 0.4)) { camera = camera.moved(by: CGSize(width: 0, height: lowest - p.y)) }
        }
    }
}

extension AppModel {
    /// Lets the duck walk by itself. A real one asks first, because something in the room moves.
    func walk(_ duck: Duck, _ state: MapState, title: String, does: String, yes: String, _ act: @escaping @MainActor () -> Void) {
        guard duck.isReal else { return act() }
        state.question = MapQuestion(title: title, text: "\(duck.name) \(does) without you. Is the floor clear, with no stairs or edges?", yes: yes, act: act)
    }
    func mapStep(_ step: String, for duck: Duck) {
        send("combo", ["steps": .array([.string(step)])], to: { $0.id == duck.id })
    }
    func wander(_ on: Bool, _ duck: Duck) {
        send("play", ["name": "solo", "on": .bool(on), "alone": true], to: { $0.id == duck.id })
    }
}
