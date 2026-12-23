import AppIntents
import QuackKit
import SwiftUI

/// A button on a Siri card.
struct CardButton<Action: AppIntent>: View {
    var title: LocalizedStringKey
    var symbol: String
    var color: Color = Theme.green
    var filled = false
    var action: Action
    var body: some View {
        Button(intent: action) {
            Label(title, systemImage: symbol).font(.subheadline.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.7)
                .frame(maxWidth: .infinity, minHeight: 44).padding(.horizontal, 6)
                .foregroundStyle(filled ? .white : color)
                .background(filled ? AnyShapeStyle(color) : AnyShapeStyle(color.opacity(0.14)), in: .capsule)
        }
        .buttonStyle(.plain)
    }
}

/// After a movement: what the duck did, and what it could do next.
struct NextCard: View {
    var moment: Moment
    var bird: Glance.Bird?
    private var ideas: [ActionEntity] {
        let again = moment.again.map(ActionEntity.init(id:))
        return [again, ActionEntity.usual(0), ActionEntity.usual(1)].compactMap { $0 }.reduce(into: []) { all, one in
            if all.count < 2, !all.contains(where: { $0.id == one.id }) { all.append(one) }
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(spacing: 12) {
                DuckBadge(color: bird?.color, size: 46)
                VStack(alignment: .leading, spacing: 2) {
                    if !moment.duck.isEmpty { Text(moment.duck).font(.caption.weight(.semibold)).foregroundStyle(Theme.sub) }
                    Text(moment.said).font(.body.weight(.medium)).foregroundStyle(Theme.ink).lineLimit(6).fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 0)
            }
            HStack(spacing: 8) {
                ForEach(ideas) { idea in
                    CardButton(title: idea.id == moment.again ? "Again" : "\(idea.label)", symbol: idea.id == moment.again ? "arrow.clockwise" : idea.symbol,
                               action: DoAction(idea, duck: bird?.id))
                }
                CardButton(title: "Stop", symbol: "stop.fill", color: Theme.stop, filled: true, action: StopDucks())
            }
        }
        .padding(16)
    }
}

struct StatusCard: View {
    var birds: [Glance.Bird]
    var date: Date
    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            if birds.isEmpty {
                HStack(spacing: 12) { DuckBadge(color: nil, size: 46); Text("No ducks yet. Add one in Quack.").foregroundStyle(Theme.sub) }
            }
            ForEach(birds.prefix(4)) { bird in
                HStack(spacing: 12) {
                    DuckBadge(color: bird.color, size: 46).opacity(bird.online ? 1 : 0.45)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(bird.name).font(.headline).fontDesign(.rounded).foregroundStyle(Theme.ink)
                        HStack(spacing: 5) {
                            StatusDot(online: bird.online, warn: bird.warn)
                            Text(bird.doing.isEmpty ? bird.mood : bird.doing).font(.subheadline).foregroundStyle(Theme.sub).lineLimit(1)
                        }
                    }
                    Spacer(minLength: 4)
                    if let battery = bird.battery { BatteryRing(percent: battery).frame(width: 44, height: 44) }
                }
                .accessibilityElement(children: .ignore).accessibilityLabel(bird.sentence)
            }
            if birds.count > 4 { Text("And \(birds.count - 4) more").font(.caption).foregroundStyle(Theme.sub) }
            HStack(spacing: 8) {
                CardButton(title: "Check again", symbol: "arrow.clockwise", action: CheckDucks())
                CardButton(title: "Stop", symbol: "stop.fill", color: Theme.stop, filled: true, action: StopDucks())
            }
        }
        .padding(16)
    }
}

struct CameraCard: View {
    var duck, name, said: String
    var picture: Image?
    var date: Date?
    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            if let picture {
                picture.resizable().scaledToFit().clipShape(.rect(cornerRadius: 16)).frame(maxWidth: .infinity)
                    .overlay(alignment: .bottomLeading) {
                        Label(name, systemImage: "camera.fill").font(.caption.weight(.semibold)).foregroundStyle(.white)
                            .padding(.horizontal, 10).padding(.vertical, 5).background(.black.opacity(0.45), in: .capsule).padding(8)
                    }
                    .accessibilityLabel("What \(name) sees")
            }
            if !said.isEmpty { Text(said).font(.body).foregroundStyle(Theme.ink).lineLimit(8).fixedSize(horizontal: false, vertical: true) }
            else if let date { Text("Taken \(date.formatted(date: .omitted, time: .standard))").font(.subheadline).foregroundStyle(Theme.sub) }
            HStack(spacing: 8) {
                CardButton(title: "Look again", symbol: "arrow.clockwise", action: LookAgain(duck: duck))
                CardButton(title: "Stop", symbol: "stop.fill", color: Theme.stop, filled: true, action: StopDucks())
            }
        }
        .padding(16)
    }
}

/// The pixel duck on a tile of the duck's own colour.
struct DuckBadge: View {
    var color: Shell?
    var size: CGFloat
    var body: some View {
        PixelDuck(shell: color ?? .cream).padding(size * 0.12).frame(width: size, height: size)
            .background((color?.color ?? Theme.mint).opacity(0.45), in: .rect(cornerRadius: size * 0.28))
            .accessibilityHidden(true)
    }
}

/// The battery as a ring around its number.
struct BatteryRing: View {
    var percent: Int
    var width: CGFloat = 4.5
    var color: Color { percent < 15 ? Theme.stop : percent < 30 ? Theme.amber : Theme.green }
    var body: some View {
        Circle().stroke(color.opacity(0.2), lineWidth: width)
            .overlay { Circle().trim(from: 0, to: CGFloat(min(max(percent, 0), 100)) / 100).stroke(color, style: .init(lineWidth: width, lineCap: .round)).rotationEffect(.degrees(-90)) }
            .overlay { Text("\(percent)").font(.system(.footnote, design: .rounded, weight: .bold)).monospacedDigit().minimumScaleFactor(0.6).foregroundStyle(Theme.ink).padding(width + 1) }
            .padding(width / 2)
            .accessibilityElement(children: .ignore).accessibilityLabel("Battery \(percent) percent")
    }
}
