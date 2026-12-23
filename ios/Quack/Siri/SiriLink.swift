import AppIntents
import QuackKit
import SwiftUI
import WidgetKit

/// Keeps Siri and the widgets in step with the app: the names they may use, and the Lock Screen while a duck plays or is
/// driven. It looks every few seconds instead of watching `Flock`, which changes 15 times a second.
@MainActor
final class SiriLink {
    static let shared = SiriLink()
    private var known: Catalog?
    private var places: [String: [Place]] = [:]
    private var asked: Set<String> = []
    private var home: URL?
    let playing = LiveKeeper()

    func run(_ model: AppModel) async {
        if known == nil { let old = Catalog.saved(); known = old; places = Dictionary(old.ducks.map { ($0.id, $0.places) }) { $1 } }
        LiveKeeper.clear()
        while !Task.isCancelled {
            keep(model)
            playing.keep(model)
            try? await Task.sleep(for: .seconds(2))
        }
    }

    private func keep(_ model: AppModel) {
        guard let flock = model.flock else { return forget() }
        guard flock.connection == .open, !flock.about.isEmpty else { return }
        let url = flock.api.dashboard.url
        // Two dashboards may both have a duck called "duck".
        if home != nil, home != url { places = [:]; asked = [] }
        home = url
        learnPlaces(flock)
        let old = known ?? Catalog()
        var new = Catalog(ducks: flock.ducks.map { duck in
            var entry = Catalog.Entry(duck, places: places[duck.id] ?? [])
            // Whether it can sit is only known while the duck is online.
            if !duck.live.online, let before = old.ducks.first(where: { $0.id == duck.id }) { entry.canSit = before.canSit }
            return entry
        }, sounds: old.sounds, lights: old.lights, withPosture: old.withPosture, speed: old.speed)
        if let s = model.settings { new.sounds = s.sounds; new.lights = s.lights; new.withPosture = s.withPosture; new.speed = s.reach.speed }
        new.liked = (model.shelf.pins ?? []).compactMap { pin in
            switch pin.kind { case .face: "express:" + pin.name; case .move: "move:" + pin.name; case .sound: "sound:" + pin.name; case .combo: nil }
        }
        guard new != old else { return }
        new.save(); known = new
        QuackShortcuts.updateAppShortcutParameters()
        // Their settings list ducks and actions by name.
        WidgetCenter.shared.reloadAllTimelines(); ControlCenter.shared.reloadAllControls()
    }
    /// The dashboard sends a duck's places only with its map, and the map only to who asks. So ask once for each duck.
    private func learnPlaces(_ flock: Flock) {
        for duck in flock.ducks { if let map = duck.live.map { places[duck.id] = map.places } }
        guard let duck = flock.focus, duck.live.online, duck.live.map == nil, asked.insert(duck.id).inserted else { return }
        Task {
            flock.watch("siri", .map)
            try? await Task.sleep(for: .seconds(6))
            if let map = flock.duck(duck.id)?.live.map { places[duck.id] = map.places }
            flock.watch("siri", nil)
        }
    }
    /// Unpaired without `wipe`, for example by an older version of the app.
    private func forget() {
        // A phone that was not unlocked since it started cannot read the key. That is not the same as having none.
        guard known != Catalog(), UIApplication.shared.isProtectedDataAvailable, Vault.load() == nil else { return }
        wipe()
    }
    /// No dashboard any more: nothing of the old one may stay behind, no name and no picture. The privacy policy promises
    /// it, so `AppModel.disconnect` calls this itself. Somebody may close the app in the next moment.
    func wipe() {
        known = Catalog(); places = [:]; asked = []
        Catalog.clear(); Glance.clear(); Album.clear(); Still.forget(); Moment.last = nil
        QuackShortcuts.updateAppShortcutParameters()
        WidgetCenter.shared.reloadAllTimelines(); ControlCenter.shared.reloadAllControls()
    }
}

extension View {
    /// On the root view: keeps Siri up to date, and lets people say "this duck" for the one on the screen.
    func siriLink(_ model: AppModel) -> some View {
        task { await SiriLink.shared.run(model) }
            .modifier(OnScreenDuck(flock: model.flock))
            .modifier(Leaving(model: model))
    }
}
private struct OnScreenDuck: ViewModifier {
    var flock: Flock?
    func body(content: Content) -> some View {
        // `open` and `about` change rarely, unlike the live state.
        let id = flock.flatMap { $0.about.count == 1 ? $0.about[0].id : $0.open }
        content.appEntityIdentifier(id.map { EntityIdentifier(for: DuckEntity.self, identifier: $0) })
    }
}
private struct Leaving: ViewModifier {
    var model: AppModel
    @Environment(\.scenePhase) private var phase
    func body(content: Content) -> some View {
        content.onChange(of: phase) { _, now in
            if now == .background { SiriLink.shared.playing.left(model) } else if now == .active { SiriLink.shared.playing.back() }
        }
    }
}
