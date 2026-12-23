import QuackKit
import SwiftUI

/// What was tapped, and what can be done with it.
struct MapCard: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var id: String
    var state: MapState
    var picked: Picked

    var body: some View {
        if let duck = flock.duck(id) {
            let grid = flock.grids[id], here = MapStatus.pose(duck, grid: grid)?.spot
            VStack(alignment: .leading, spacing: 14) {
                HStack(alignment: .top, spacing: 12) {
                    icon(duck)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(title(duck)).font(.system(.title3, design: .rounded, weight: .semibold)).lineLimit(2)
                        Text(detail(duck, grid, here)).font(.subheadline).foregroundStyle(Theme.sub).fixedSize(horizontal: false, vertical: true)
                    }
                    Spacer(minLength: 0)
                    Button("Close", systemImage: "xmark") { withAnimation(.snappy) { state.picked = nil } }
                        .labelStyle(.iconOnly).font(.footnote.weight(.bold)).foregroundStyle(Theme.sub)
                        .frame(width: 30, height: 30).background(Theme.ink.opacity(0.07), in: .circle).frame(width: 44, height: 44).padding(-7)
                }
                if picked != .duck, !duck.ready, duck.live.control.combo == nil { ControlsNotice() }
                buttons(duck)
            }
            .padding(18)
            .glassEffect(.regular, in: .rect(cornerRadius: 28))
            .accessibilityElement(children: .contain)
        }
    }

    @ViewBuilder private func buttons(_ duck: Duck) -> some View {
        let layout = AnyLayout(ViewThatFitsRow())
        layout {
            if picked != .duck {
                Button { go(duck) } label: {
                    Label(duck.live.control.combo == nil ? "Send \(duck.name) \(spotLike ? "here" : "there")" : "\(duck.name) is busy", systemImage: "figure.walk.motion")
                        .frame(maxWidth: .infinity, minHeight: 26)
                }
                .buttonStyle(.glassProminent)
                .disabled(!duck.ready)
            }
            switch picked {
            case .place(let place):
                Button { state.naming = .remove(place) } label: { Label("Remove", systemImage: "trash").frame(maxWidth: .infinity, minHeight: 26) }.buttonStyle(.glass)
            default:
                Button { spot(duck).map { state.naming = .name($0) } } label: { Label("Name it", systemImage: "mappin.and.ellipse").frame(maxWidth: .infinity, minHeight: 26) }
                    .buttonStyle(.glass)
                    .accessibilityLabel("Name this place")
            }
        }
        .font(.subheadline.weight(.semibold))
        .lineLimit(1)
    }

    private var spotLike: Bool { if case .spot = picked { true } else { false } }
    private func spot(_ duck: Duck) -> MapSpot? {
        switch picked {
        case .spot(let s): s
        case .place(let p): p.spot
        case .sighting(let g): g.newest.spot
        case .duck: MapStatus.pose(duck, grid: flock.grids[id])?.spot
        }
    }
    private func title(_ duck: Duck) -> String {
        switch picked {
        case .spot(let s): MapLength.coordinates(s) + " m"
        case .place(let p): p.name
        case .sighting(let g): g.title
        case .duck: duck.name
        }
    }
    private func detail(_ duck: Duck, _ grid: FloorGrid?, _ here: MapSpot?) -> String {
        guard let spot = spot(duck) else { return "\(duck.name) does not know where it is." }
        let far = here.map { "\(MapLength.words($0.distance(to: spot))) from \(duck.name)" }
        let at = MapLength.coordinates(spot) + " m"
        switch picked {
        case .spot:
            let ground = switch grid?.kind(at: spot) {
            case .wall: "A wall or furniture. It stops on the nearest open floor."
            case .floor: "Open floor."
            default: "Not seen yet. It looks for a way as it walks."
            }
            return [far, ground].compactMap { $0 }.joined(separator: ". ").replacingOccurrences(of: "..", with: ".")
        case .place: return [far, at].compactMap { $0 }.joined(separator: " · ")
        case .sighting(let g):
            let seen = "Seen " + MapAge.words(Date.now.timeIntervalSince1970 - g.newest.last)
            return [seen, far].compactMap { $0 }.joined(separator: ", ")
        case .duck: return "At \(at)"
        }
    }
    @ViewBuilder private func icon(_ duck: Duck) -> some View {
        let (symbol, ink, paper): (String, Color, Color) = switch picked {
        case .spot: ("mappin", Theme.onGreen, Theme.green)
        case .place: ("mappin.circle.fill", Theme.paper, Theme.ink)
        case .sighting(let g): (SightingIcon.symbol(g.newest.label), Theme.amberText, Theme.cream)
        case .duck: ("location.north.fill", .white, Theme.amber)
        }
        Image(systemName: symbol).font(.system(size: 18, weight: .semibold)).foregroundStyle(ink).frame(width: 42, height: 42).background(paper, in: .circle).accessibilityHidden(true)
    }
    private func go(_ duck: Duck) {
        guard let spot = spot(duck) else { return }
        let map = duck.live.map
        let (step, name): (String, String) = switch picked {
        case .place(let p): (MapTrip.step(to: p), p.name)
        case .sighting(let g): (MapTrip.step(to: g.newest, among: map?.sightings ?? [], places: map?.places ?? []), "the \(g.newest.label)")
        default: (MapTrip.step(to: spot), MapLength.coordinates(spot) + " m")
        }
        model.walk(duck, state, title: "Send \(duck.name) to \(name)?", does: "walks there", yes: "Send it") {
            model.mapStep(step, for: duck)
            withAnimation(.snappy) { state.picked = nil }
        }
    }
}

/// Buttons side by side, or below each other when the text is large.
struct ViewThatFitsRow: Layout {
    var spacing: CGFloat = 10
    private func fits(_ width: CGFloat, _ views: Subviews) -> Bool {
        let share = (width - spacing * CGFloat(views.count - 1)) / CGFloat(max(1, views.count))
        return views.allSatisfy { $0.sizeThatFits(.init(width: nil, height: nil)).width <= share } || need(views) <= width
    }
    private func need(_ views: Subviews) -> CGFloat { views.reduce(-spacing) { $0 + $1.sizeThatFits(.unspecified).width + spacing } }
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? need(subviews), tall = subviews.map { $0.sizeThatFits(.init(width: width, height: nil)).height }
        return CGSize(width: width, height: fits(width, subviews) ? tall.max() ?? 0 : tall.reduce(-spacing) { $0 + $1 + spacing })
    }
    func placeSubviews(in b: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard fits(b.width, subviews) else {
            var y = b.minY
            for v in subviews { let h = v.sizeThatFits(.init(width: b.width, height: nil)).height; v.place(at: CGPoint(x: b.minX, y: y), proposal: .init(width: b.width, height: h)); y += h + spacing }
            return
        }
        // The room that is left goes to all of them alike.
        let extra = max(0, b.width - need(subviews)) / CGFloat(max(1, subviews.count))
        var x = b.minX
        for v in subviews {
            let w = v.sizeThatFits(.unspecified).width + extra
            v.place(at: CGPoint(x: x, y: b.minY), proposal: .init(width: w, height: b.height)); x += w + spacing
        }
    }
}
