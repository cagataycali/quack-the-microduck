import QuackKit
import SwiftUI

struct AccountPage: View {
    let care: Care
    @State private var sure: Sure?
    @Environment(\.openURL) private var openURL
    var body: some View {
        CarePage(topic: .account) {
            Reading(care: care, call: "account.status", every: care.desk.last(care.id, "account.status").flatMap { CareAccount($0.json).login } == nil ? nil : 4) { json in
                let account = CareAccount(json)
                Section {
                    FactRow("Signed in as", account.name ?? "Nobody")
                    if account.expired { Label("The sign-in has expired.", systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) }
                    if let login = account.login { code(login) }
                    else if !account.error.isEmpty { Label(account.error, systemImage: "exclamationmark.triangle.fill").foregroundStyle(Theme.amberText) }
                    Button(account.name != nil ? "Change account" : account.login != nil ? "New code" : "Sign in") { ask(account) }.disabled(care.isBusy(.account))
                    if account.name != nil {
                        Button("Sign out", role: .destructive) {
                            care.run("Signing out", on: .account) { _ = try await care.ask("account.logout"); _ = try? await care.ask("account.status"); return "Signed out" }
                        }
                        .disabled(care.isBusy(.account))
                    }
                } header: { Text("Hugging Face") } footer: {
                    Text("Signed in, the robot can publish its lifetime card, and it is registered with Pollen's relay for remote access through this account. Relayed video uses the account's bandwidth. Sign out to remove it from the relay. Quack cannot check the relay.")
                }
            }
            JobNote(care: care, topic: .account)
            Reading(care: care, call: "telemetry.status") { json in
                Section {
                    Toggle("Share usage data", isOn: Binding { json["enabled"].bool == true } set: { on in
                        care.run("Saving", on: .account) { care.desk.keep(try await care.ask("telemetry.set", ["enabled": .bool(on)]), for: "telemetry.status", of: care.id); return "" }
                    })
                    .tint(Theme.green).disabled(care.isBusy(.account))
                } header: { Text("Privacy") } footer: { Text("Anonymous usage data goes from the robot to Pollen, its maker.") }
            }
        }
        .sure($sure)
    }

    private func code(_ login: CareAccount.Login) -> some View {
        VStack(spacing: 14) {
            Text("Enter this code at \(login.place)").font(.subheadline).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
            Text(login.code).font(.system(.largeTitle, design: .monospaced, weight: .bold)).textSelection(.enabled).minimumScaleFactor(0.5).lineLimit(1)
                .accessibilityLabel(login.code.map(String.init).joined(separator: " "))
            if let page = login.page {
                Button { UIPasteboard.general.string = login.code; openURL(page) } label: { Text("Copy and open").font(.headline).frame(maxWidth: .infinity, minHeight: 30) }.buttonStyle(.glassProminent).tint(Theme.green).foregroundStyle(Theme.onGreen)
            }
            Label("This page notices when you are done.", systemImage: "hourglass").font(.footnote).foregroundStyle(Theme.sub)
        }
        .frame(maxWidth: .infinity).padding(.vertical, 10)
    }

    private func ask(_ account: CareAccount) {
        sure = Sure(symbol: "person.crop.circle.badge.plus", title: account.name.map { "Replace \($0)?" } ?? "Sign the robot in?",
                    text: "The robot gets remote access through Pollen's relay, and video through it uses this account's bandwidth.", button: "Get a code", danger: false) {
            care.run("Asking for a code", on: .account) {
                let login = try await care.ask("account.login", ["force": .bool(account.name != nil || account.login != nil)])
                var now = care.desk.last(care.id, "account.status")?.json.object ?? [:]
                now["login"] = login
                care.desk.keep(.object(now), for: "account.status", of: care.id)
                return ""
            }
        }
    }
}
