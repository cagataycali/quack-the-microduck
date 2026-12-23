import QuackKit
import SwiftUI

/// What this duck can do, from the dashboard's own lists.
struct WatchActions: View {
    @Environment(WristModel.self) private var model
    var body: some View {
        WatchPage {
            VStack(alignment: .leading, spacing: 7) {
                WatchObstacle()
                if !model.favourites.isEmpty {
                    Text("Again").font(WatchFont.label).foregroundStyle(Theme.sub).padding(.leading, 6)
                    LazyVGrid(columns: [GridItem(spacing: 7), GridItem()], spacing: 7) {
                        ForEach(model.favourites) { WatchActionButton(action: $0, small: true) }
                    }
                }
                ForEach(WristAction.Group.allCases) { group in
                    let all = model.actions.filter { $0.group == group }
                    if all.count == 1 { WatchActionButton(action: all[0]) }
                    else if !all.isEmpty {
                        NavigationLink { WatchActionList(group: group) } label: {
                            WatchRow(title: group.title, symbol: group.symbol) {
                                Text("\(all.count)").font(WatchFont.label).monospacedDigit().foregroundStyle(Theme.sub)
                            }
                        }
                        .buttonStyle(WatchPress())
                    }
                }
                if model.actions.isEmpty, model.route == .phone {
                    ProgressView().frame(maxWidth: .infinity).padding(.vertical, 16)
                }
            }
        }
        .navigationTitle("Actions")
        .task { await model.loadActions() }
    }
}
struct WatchActionList: View {
    @Environment(WristModel.self) private var model
    var group: WristAction.Group
    var body: some View {
        WatchPage {
            LazyVStack(spacing: 6) {
                ForEach(model.actions.filter { $0.group == group }) { WatchActionButton(action: $0) }
                if group == .game {
                    Text("A game lasts while Quack is open, here or on your iPhone.").font(WatchFont.small).foregroundStyle(Theme.sub).padding(.horizontal, 6)
                }
            }
        }
        .navigationTitle(group.title)
    }
}
struct WatchActionButton: View {
    @Environment(WristModel.self) private var model
    var action: WristAction
    var small = false
    @State private var asking = false
    var body: some View {
        Button { if action.question == nil { go() } else { asking = true } } label: {
            HStack(spacing: small ? 6 : 9) {
                if model.busy.contains(action.id) { ProgressView().controlSize(.small).frame(width: small ? 18 : 22) }
                else { Image(systemName: action.group.symbol).font(.system(size: small ? 13 : 15, weight: .semibold)).foregroundStyle(Theme.green).frame(width: small ? 18 : 22) }
                Text(action.label).font(small ? WatchFont.label : WatchFont.title).foregroundStyle(Theme.ink).lineLimit(2).minimumScaleFactor(0.75)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }
            .padding(.horizontal, small ? 9 : 11)
            .frame(maxWidth: .infinity, minHeight: small ? 40 : 44)
            .background(Theme.base, in: .rect(cornerRadius: 15))
            .contentShape(.rect(cornerRadius: 15))
        }
        .buttonStyle(WatchPress())
        .disabled(!model.can(action)).opacity(model.can(action) || model.busy.contains(action.id) ? 1 : 0.45)
        .confirmationDialog(action.question ?? "", isPresented: $asking, titleVisibility: .visible) { Button(action.label, action: go) }
    }
    private func go() { Task { await model.run(action) } }
}
extension WristAction.Group {
    var symbol: String {
        switch self {
        case .face: "face.smiling.inverse"
        case .move: "sparkles"
        case .sound: "speaker.wave.2.fill"
        case .body: "figure.seated.side"
        case .light: "lightbulb.fill"
        case .game: "soccerball"
        }
    }
}
