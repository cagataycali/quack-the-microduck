import QuackKit
import SwiftUI

/// The facts of a move in a row, as the App Store shows them for an app.
struct FactStrip: View {
    var card: GalleryMove
    var policy: Policy?

    private struct Fact: Identifiable { var id: String; var value: String; var symbol: String?; var note: String }
    private var facts: [Fact] {
        var all: [Fact] = []
        if let policy, policy.problem.isEmpty {
            all.append(Fact(id: "Length", value: policy.seconds.map { String(format: "%.1f", $0) } ?? "∞", symbol: nil, note: policy.seconds == nil ? "until stopped" : "seconds"))
            all.append(Fact(id: "Starts", value: "", symbol: policy.seated ? "chair.fill" : "figure.stand", note: policy.seated ? "sitting" : "standing"))
        }
        if policy != nil || !card.changed.isEmpty {
            let rolls = card.rollers || policy?.mode == "roller"
            all.append(Fact(id: "On", value: "", symbol: rolls ? "circle.circle.fill" : "shoeprints.fill", note: rolls ? "rollers" : "its feet"))
        }
        let likes = max(card.likes, policy?.likes ?? 0)
        if likes > 0 || !card.changed.isEmpty { all.append(Fact(id: "Likes", value: likes.formatted(.number.notation(.compactName)), symbol: nil, note: likes == 1 ? "person" : "people")) }
        if card.downloads > 0 { all.append(Fact(id: "Downloads", value: card.downloads.formatted(.number.notation(.compactName)), symbol: nil, note: "on the Hub")) }
        if !card.event.isEmpty { all.append(Fact(id: "Event", value: "", symbol: "trophy.fill", note: card.event.replacingOccurrences(of: "-", with: " "))) }
        if !card.license.isEmpty { all.append(Fact(id: "Licence", value: "", symbol: "doc.text.fill", note: card.license)) }
        if let date = card.date { all.append(Fact(id: "Changed", value: date.formatted(.dateTime.day().month(.abbreviated)), symbol: nil, note: date.formatted(.dateTime.year()))) }
        return all
    }
    var body: some View {
        let facts = facts
        if !facts.isEmpty {
            ScrollView(.horizontal) {
                HStack(spacing: 0) {
                    ForEach(facts) { fact in
                        VStack(spacing: 5) {
                            Text(fact.id).font(.caption2.weight(.semibold)).textCase(.uppercase).foregroundStyle(Theme.sub)
                            Group {
                                if let symbol = fact.symbol { Image(systemName: symbol) } else { Text(fact.value).fontDesign(.rounded).monospacedDigit() }
                            }
                            .font(.title3.bold()).foregroundStyle(Theme.ink).frame(minHeight: 26)
                            Text(fact.note).font(.caption).foregroundStyle(Theme.sub).lineLimit(1)
                        }
                        .frame(minWidth: 84).padding(.horizontal, 10)
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel("\(fact.id): \(fact.value) \(fact.note)")
                        if fact.id != facts.last?.id { Rectangle().fill(Theme.line).frame(width: 1, height: 38).accessibilityHidden(true) }
                    }
                }
                .padding(.vertical, 4)
            }
            .scrollIndicators(.hidden)
            .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
        }
    }
}
