import QuackKit
import SwiftUI

/// Pushed inside another tab's NavigationStack, so it has none of its own.
struct FriendsScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    @Environment(\.dynamicTypeSize) private var large
    @State private var friends: [Friend]?
    @State private var error = ""
    @State private var inviting = false
    @State private var leaving: Friend?

    /// The local preview answers only its own computer, so nobody else could open a link to it.
    private var preview: Bool { model.settings?.preview == true }

    var body: some View {
        List {
            if preview {
                Section { Label("Friends can join a deployed dashboard, not this local preview.", systemImage: "info.circle").foregroundStyle(Theme.sub) }
            }
            if !error.isEmpty { Section {
                    Label(error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText)
                    if flock.connection == .lost || flock.connection == .signedOut { ScanCodeButton() }
                }
            }
            if let friends, !friends.isEmpty {
                group("Here now", friends.filter(\.online))
                group("Invited", friends.filter { !$0.online })
            }
        }
        .scrollContentBackground(.hidden)
        .background(Theme.stage)
        .overlay {
            if friends?.isEmpty == true, error.isEmpty, !preview {
                ContentUnavailableView {
                    Label("Nobody is invited", systemImage: "person.2")
                } description: { Text("A friend sees and drives only the ducks you pick, in a browser. They cannot chat, add moves or change settings.") } actions: {
                    Button("Invite a friend") { inviting = true }.buttonStyle(.glassProminent)
                }
            } else if friends == nil, error.isEmpty { ProgressView() }
        }
        .navigationTitle("Friends")
        .toolbar { ToolbarItem(placement: .topBarTrailing) { Button("Invite a friend", systemImage: "person.badge.plus") { inviting = true }.disabled(preview || flock.about.isEmpty) } }
        .sheet(isPresented: $inviting, onDismiss: { Task { await load() } }) { InviteSheet() }
        .confirmationDialog(leaving.map { $0.joined ? "End \($0.name)'s visit?" : "Take back \($0.name)'s invitation?" } ?? "", isPresented: .init { leaving != nil } set: { if !$0 { leaving = nil } }, titleVisibility: .visible, presenting: leaving) { friend in
            Button(friend.joined ? "End visit" : "Take back", role: .destructive) { end(friend) }
        } message: { Text($0.joined ? "What they do stops at once, and the link no longer works." : "The link stops working.") }
        .task(id: flock.connection == .open) {
            while !Task.isCancelled { await load(); try? await Task.sleep(for: .seconds(4)) }
        }
        #if DEBUG
        .task { if UserDefaults.standard.bool(forKey: "invite") { try? await Task.sleep(for: .seconds(1)); inviting = true } }
        #endif
    }

    @ViewBuilder private func group(_ title: LocalizedStringKey, _ rows: [Friend]) -> some View {
        if !rows.isEmpty {
            Section(title) {
                ForEach(rows) { friend in
                    HStack(alignment: .top, spacing: 12) {
                        Text(friend.name.prefix(1).uppercased()).font(.headline).fontDesign(.rounded).foregroundStyle(Theme.green)
                            .frame(width: 40, height: 40).background(Theme.mint, in: .circle).accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 3) {
                            Text(friend.name).font(.headline)
                            Text(rights(friend)).font(.subheadline).foregroundStyle(Theme.sub)
                            Text(times(friend)).font(.caption).foregroundStyle(Theme.sub)
                            if large.isAccessibilitySize { goodbye(friend).padding(.top, 6) }
                        }
                        Spacer(minLength: 0)
                        if !large.isAccessibilitySize { goodbye(friend) }
                    }
                    .padding(.vertical, 2)
                    .swipeActions { Button("End", role: .destructive) { leaving = friend } }
                }
            }
        }
    }
    private func goodbye(_ friend: Friend) -> some View {
        Button(friend.joined ? "End" : "Take back") { leaving = friend }
            .font(.subheadline).buttonStyle(.bordered).buttonBorderShape(.capsule).tint(Theme.stop)
            .accessibilityLabel(friend.joined ? "End \(friend.name)'s visit" : "Take back \(friend.name)'s invitation")
    }
    private func rights(_ friend: Friend) -> String {
        let names = friend.ducks.map { id in flock.about.first { $0.id == id }?.name ?? id }
        let may = !friend.control ? "only watches" : friend.supervised ? "drives while you are here" : "may drive"
        return (names.isEmpty ? "No duck" : names.formatted(.list(type: .and))) + " · " + may
    }
    private func times(_ friend: Friend) -> String {
        let ends = Date(timeIntervalSince1970: friend.expires).formatted(.dateTime.weekday(.abbreviated).day().month(.abbreviated).hour().minute())
        if friend.online { return "Until \(ends)" }
        // The chosen time starts when the link is opened; until then `expires` is the link's own end.
        if !friend.joined {
            let unit: Set<Duration.UnitsFormatStyle.Unit> = friend.hours < 24 ? [.hours] : [.days]
            let stay = Duration.seconds(friend.hours * 3600).formatted(.units(allowed: unit, width: .wide))
            return "Not opened yet. The link works until \(ends), the visit then lasts \(stay)."
        }
        return "Last here \(Date(timeIntervalSince1970: friend.seen).formatted(.relative(presentation: .named))) · until \(ends)"
    }
    private func load() async {
        do { friends = try await flock.api.friends(); error = "" } catch is CancellationError {} catch { self.error = error.localizedDescription }
    }
    private func end(_ friend: Friend) {
        model.attempt {
            friends = try await flock.api.endVisit(friend.id)
            return friend.joined ? "\(friend.name)'s visit ended" : "Invitation taken back"
        }
    }
}
