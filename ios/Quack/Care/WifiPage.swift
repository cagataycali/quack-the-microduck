import QuackKit
import SwiftUI

struct WifiPage: View {
    let care: Care
    @State private var joining: CareNetwork?
    @State private var other = false
    @State private var sure: Sure?
    var body: some View {
        let net = care.desk.last(care.id, "net.status").map { CareNet($0.json) }
        let found = care.desk.last(care.id, "net.scan").map { CareNetwork.list($0.json) }
        let away = care.duck.live.away
        CarePage(topic: .wifi) {
            if away {
                Section { Label("On another Wi-Fi. You reach it over the internet, so it answers a little later.", systemImage: "globe").foregroundStyle(Theme.ink) }
            }
            Reading(care: care, call: "net.status") { _ in
                if let net {
                    Section("Now") {
                        FactRow("Network", net.joining.isEmpty ? net.ssid.isEmpty ? CareWords.spoken(net.state) : net.ssid : "Joining \(net.joining)…")
                        FactRow("Signal", net.signal.map { "\(Int(near: $0))%" })
                        FactRow("Address", net.address)
                        if !net.mac.isEmpty { FactRow("Hardware address", net.mac) }
                        // Its address on another network leads nowhere from the dashboard's.
                        if !away, let ip = net.ip4, let links = care.links, !links.locked, links.host != ip { Button("Use \(ip) for this duck") { move(to: ip, from: links.host) }.disabled(care.isBusy(.wifi)) }
                    }
                }
            }
            JobNote(care: care, topic: .wifi)
            Section {
                ForEach(found ?? []) { row($0, now: net?.ssid ?? "") }
                if found?.isEmpty == true { Text("It sees no networks.").foregroundStyle(Theme.sub) }
                Button { scan() } label: { Label(found == nil ? "Find networks" : "Look again", systemImage: "arrow.clockwise") }.disabled(care.isBusy(.wifi))
                Button("Join another network…") { other = true }.disabled(!care.isNear)
            } header: { Text("Networks it sees") } footer: { NearNote(care: care) }
        }
        .sure($sure)
        .sheet(item: $joining) { JoinSheet(care: care, network: $0, saved: $0.saved, join: join) }
        .sheet(isPresented: $other) { JoinSheet(care: care, network: nil, saved: false, join: join) }
    }

    private func row(_ n: CareNetwork, now: String) -> some View {
        HStack(spacing: 12) {
            Image(systemName: "wifi", variableValue: min(max(n.signal / 100, 0), 1)).foregroundStyle(Theme.green).frame(width: 26)
            VStack(alignment: .leading, spacing: 2) {
                Text(n.ssid.isEmpty ? "Hidden network" : n.ssid)
                Text([n.ssid == now && !now.isEmpty ? "In use" : n.saved ? "Saved" : nil, n.open ? "Open" : nil, "\(Int(near: n.signal))%"].compactMap { $0 }.joined(separator: " · ")).font(.footnote).foregroundStyle(Theme.sub)
            }
            Spacer(minLength: 8)
            if n.ssid != now, !n.ssid.isEmpty { Button("Join") { joining = n }.buttonStyle(.bordered).tint(Theme.green) }
        }
        .disabled(!care.isNear || care.isBusy(.wifi))
        .swipeActions { if n.saved { Button("Forget", role: .destructive) { forget(n, now: now) } } }
        .contextMenu { if n.saved { Button("Forget", systemImage: "trash", role: .destructive) { forget(n, now: now) } } }
        .accessibilityElement(children: .combine)
        .accessibilityActions { if n.ssid != now { Button("Join") { joining = n } }; if n.saved { Button("Forget") { forget(n, now: now) } } }
    }

    private func scan() {
        care.run("Looking for networks", on: .wifi) { let n = CareNetwork.list(try await care.ask("net.scan")).count; return n == 0 ? "It sees no networks" : "" }
    }
    private func join(_ ssid: String, _ password: String) {
        care.run("Joining \(ssid)", on: .wifi) {
            let answer = try await care.ask("net.connect", .object(["ssid": .string(ssid)].merging(password.isEmpty ? [:] : ["psk": .string(password)]) { $1 }))
            let net = try? CareNet(await care.ask("net.status"))
            care.refresh()
            if let net, net.ssid == ssid, net.joining.isEmpty, net.ip4 != nil { return "Joined \(ssid)" }
            return answer["started"].bool == true ? CareWords.away : "It is still joining. Pull down in a moment to see its address."
        }
    }
    private func forget(_ n: CareNetwork, now: String) {
        let inUse = n.ssid == now
        sure = Sure(symbol: "wifi.slash", title: "Forget \(n.ssid)?",
                    text: inUse ? "\(care.name) uses this network now. It will leave the dashboard, and Quack loses it until it joins a network again over Bluetooth." : "To use it again, the robot needs its password again.",
                    first: inUse ? "I can reach it over Bluetooth" : nil, button: "Forget") {
            care.run("Forgetting \(n.ssid)", on: .wifi) {
                let answer = try await care.ask("net.forget", ["ssid": .string(n.ssid)])
                _ = try? await care.ask("net.scan")
                care.refresh()
                return answer["started"].bool == true ? CareWords.away : "Forgot \(n.ssid)"
            }
        }
    }
    /// The robot got a new address: the dashboard should look for it there.
    private func move(to ip: String, from host: String) {
        sure = Sure(symbol: "network", title: "Use \(ip)?", text: "The dashboard connects to \(care.name) at its new address and forgets the old one.", button: "Use it", danger: false) {
            care.run("Changing the address", on: .wifi) {
                let api = care.desk.flock.api
                guard let now = try await api.duckRecords().first(where: { $0.id == care.id }), now.mode == .robot, now.host == host, !now.locked
                else { throw QuackError.refused("Its settings changed. Go back and open Care again.") }
                _ = try await api.change(care.id, DuckForm(name: now.name, color: now.color, mode: now.mode, host: ip, allowMotion: now.allowMotion))
                care.refresh()
                return "Address saved"
            }
        }
    }
}

/// Which link carries a change, and why there is none.
struct NearNote: View {
    let care: Care
    var body: some View {
        if let links = care.links {
            if !care.isNear { Text(links.why.isEmpty ? "This needs a link to the robot that is not there now." : links.why) }
            else if care.isBluetooth { Text("Changes go over Bluetooth. Keep the duck near the dashboard's computer.") }
        }
    }
}

private struct JoinSheet: View {
    let care: Care
    let network: CareNetwork?
    let saved: Bool
    let join: (String, String) -> Void
    @State private var ssid = ""
    @State private var password = ""
    @State private var shown = false
    @FocusState private var focused: Bool
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        let name = network?.ssid ?? ssid.trimmingCharacters(in: .whitespaces), needs = network?.open != true
        NavigationStack {
            Form {
                Section {
                    if let network { FactRow("Network", network.ssid) } else { TextField("Name", text: $ssid).textInputAutocapitalization(.never).autocorrectionDisabled().focused($focused) }
                    if needs {
                        HStack {
                            Group { if shown { TextField("Password", text: $password) } else { SecureField("Password", text: $password) } }.textInputAutocapitalization(.never).autocorrectionDisabled().focused($focused)
                            Button { shown.toggle() } label: { Image(systemName: shown ? "eye.slash" : "eye").foregroundStyle(Theme.sub) }.buttonStyle(.plain).accessibilityLabel(shown ? "Hide the password" : "Show the password")
                        }
                    }
                } footer: { Text(saved ? "It knows this network. Leave the password empty to use the saved one." : needs ? "The password goes to the robot and is not kept in Quack." : "An open network: anyone nearby can use it.") }
                Section { Label("\(care.name) must stay on the dashboard's network, or Quack loses it.", systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) }
            }
            .navigationTitle(network == nil ? "Another network" : "Join").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("Join") { join(name, password); dismiss() }.disabled(name.isEmpty || (!password.isEmpty && password.count < 8)) }
            }
            .onAppear { focused = true }
        }
        .presentationDetents([.medium, .large])
    }
}
