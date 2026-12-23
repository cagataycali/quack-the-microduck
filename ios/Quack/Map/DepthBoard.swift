import QuackKit
import SwiftUI

/// What the distance sensor in the head sees: eight by eight distances, near ones dark.
struct DepthBoard: View {
    @Environment(Flock.self) private var flock
    var id: String
    var body: some View {
        if let duck = flock.duck(id) {
            let depth = duck.live.depth, seen = depth?.seen, nearest = seen?.nearest
            ScrollView {
                VStack(spacing: 20) {
                    VStack(spacing: 4) {
                        Text(nearest.map { MapLength.words($0.metres) } ?? (seen == nil ? "—" : "Clear"))
                            .font(.system(size: 56, weight: .bold, design: .rounded)).contentTransition(.numericText())
                        Text(words(duck, depth, nearest)).font(.headline).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
                    }
                    .accessibilityElement(children: .combine)
                    if let seen { DepthPicture(depth: seen).frame(maxWidth: 440) } else { empty(depth) }
                    if seen != nil {
                        VStack(spacing: 10) {
                            HStack(spacing: 10) {
                                Text("Near")
                                LinearGradient(colors: stride(from: 0.0, through: 1, by: 0.125).map { DepthPicture.shade(1 - $0) }, startPoint: .leading, endPoint: .trailing)
                                    .frame(height: 8).clipShape(.capsule)
                                Text("Far")
                            }
                            .font(.caption.weight(.medium))
                            Text("Centimetres, as \(duck.name) sees it. A dash means nothing in reach there.")
                                .multilineTextAlignment(.center)
                            if let age = depth?.age, age > 1 { Text("Measured \(MapAge.words(age))") }
                        }
                        .font(.footnote).foregroundStyle(Theme.sub).frame(maxWidth: 440)
                    }
                }
                .padding(.horizontal, 18).padding(.top, 14).padding(.bottom, 24).frame(maxWidth: .infinity)
            }
            .animation(.smooth(duration: 0.2), value: nearest)
        }
    }
    private func words(_ duck: Duck, _ depth: Sensor<Depth>?, _ nearest: Depth.Nearest?) -> String {
        if !duck.live.online { return "\(duck.name) is offline" }
        if let trouble = depth?.trouble { return trouble }
        if depth?.seen == nil { return "Waiting for the distance sensor" }
        return nearest.map { "Nearest thing: \($0.side)" } ?? "Nothing in reach"
    }
    private func empty(_ depth: Sensor<Depth>?) -> some View {
        RoundedRectangle(cornerRadius: 24).fill(Theme.base).aspectRatio(1, contentMode: .fit).frame(maxWidth: 440)
            .overlay { if depth?.trouble == nil { ProgressView() } else { Image(systemName: "ruler").font(.largeTitle).foregroundStyle(Theme.sub) } }
    }
}

struct DepthPicture: View {
    var depth: Depth
    var body: some View {
        let nearest = depth.nearest
        Canvas { c, size in
            guard depth.isWhole else { return }
            let gap = 3.0, w = (size.width - gap * Double(depth.cols - 1)) / Double(depth.cols), h = (size.height - gap * Double(depth.rows - 1)) / Double(depth.rows)
            for (i, mm) in depth.mm.enumerated() {
                let box = CGRect(x: Double(i % depth.cols) * (w + gap), y: Double(i / depth.cols) * (h + gap), width: w, height: h)
                let shape = Path(roundedRect: box, cornerRadius: min(w, h) * 0.24)
                let near = mm.map(Depth.nearness)
                c.fill(shape, with: .color(near.map(DepthPicture.shade) ?? Theme.base))
                if i == nearest?.index { c.stroke(shape, with: .color(Theme.amber), lineWidth: 3) }
                let text = Text(mm.map { String(Int(near: $0 / 10)) } ?? "–").font(.system(size: min(w, h) * 0.34, weight: .semibold, design: .rounded))
                    .foregroundStyle(near == nil ? Theme.sub : near! > 0.5 ? .white : Color(hex: 0x10241A))
                c.draw(text, at: CGPoint(x: box.midX, y: box.midY))
            }
        }
        .aspectRatio(Double(max(1, depth.cols)) / Double(max(1, depth.rows)), contentMode: .fit)
        .accessibilityElement()
        .accessibilityLabel("Distances")
        .accessibilityValue(nearest.map { "Nearest thing \(MapLength.words($0.metres)) away, \($0.side)" } ?? "Nothing in reach")
    }
    /// From the dashboard's palest mint to its deepest green.
    static func shade(_ near: Double) -> Color { Color(hex: 0xE2F3E8).mix(with: Color(hex: 0x00532F), by: near, in: .perceptual) }
}
