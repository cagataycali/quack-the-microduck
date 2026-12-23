import CoreImage.CIFilterBuiltins
import QuackKit
import SwiftUI

/// The dashboard's Telegram bot, and who may write to it.
struct TelegramScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(Flock.self) private var flock
    var agents: AgentsModel
    @State private var token = ""
    @State private var link: Invite?
    @State private var removing = false
    @State private var leaving: TelegramInfo.Person?
    struct Invite: Identifiable { var url: URL; var until: Date; var people: Int; var id: URL { url } }

    var body: some View {
        List {
            if let info = agents.info?.telegram {
                ProblemSection(text: agents.problem.isEmpty ? info.error : agents.problem)
                if info.hasToken { bot(info); people(info); remove } else { start }
            }
        }
        .scrollDismissesKeyboard(.interactively).disabled(agents.busy)
        .waits(for: agents)
        .navigationTitle("Telegram").navigationBarTitleDisplayMode(.inline)
        .sheet(item: $link) { TelegramInviteSheet(invite: $0) }
        .onChange(of: agents.info?.telegram.people.count) { _, now in
            if let link, let now, now > link.people { self.link = nil; model.say("Somebody joined") }
        }
        .confirmationDialog("Remove \(leaving?.name ?? "this person")?", isPresented: .init { leaving != nil } set: { if !$0 { leaving = nil } }, titleVisibility: .visible, presenting: leaving) { person in
            Button("Remove", role: .destructive) { agents.act { try await flock.api.remove(telegramPerson: person.id) } }
        } message: { _ in Text("They cannot write to your ducks any more.") }
        .confirmationDialog("Remove the bot?", isPresented: $removing, titleVisibility: .visible) {
            Button("Remove bot", role: .destructive) { agents.act { try await flock.api.set(telegram: false, token: "") } }
        } message: { Text("This disconnects the bot and everyone who uses it.") }
    }
    @ViewBuilder private var start: some View {
        Section {
            step(1, "Open @BotFather in Telegram and send /newbot.")
            step(2, "Give your bot a name.")
            step(3, "Copy the token it sends you, and paste it here.")
            if let url = URL(string: "https://t.me/BotFather") { Link("Open @BotFather", destination: url) }
        } header: { Text("Make a bot") } footer: { Text("Then you can chat with your ducks, get photos and stop them from Telegram.") }
        Section {
            SecureField("Bot token", text: $token).privacySensitive()
            Button("Connect bot") {
                let new = token.trimmingCharacters(in: .whitespacesAndNewlines)
                Task { if await agents.change({ try await flock.api.set(telegram: true, token: new) }) { token = "" } }
            }
            .disabled(token.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
        } footer: { Text("The token goes to your dashboard and never comes back to this device.") }
    }
    private func step(_ n: Int, _ text: LocalizedStringKey) -> some View {
        Label { Text(text) } icon: { Text("\(n)").font(.subheadline.bold()).foregroundStyle(Theme.green) }
    }
    private func bot(_ info: TelegramInfo) -> some View {
        Section {
            Toggle(isOn: .init { info.on } set: { on in agents.act { try await flock.api.set(telegram: on) } }) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(info.username.isEmpty ? "Telegram bot" : "@\(info.username)").font(.headline)
                    Text(info.words).font(.subheadline).foregroundStyle(info.error.isEmpty ? Theme.sub : Theme.amberText)
                }
            }
            if info.on, !info.username.isEmpty, let url = URL(string: "https://t.me/\(info.username)") { Link("Open in Telegram", destination: url) }
        }
    }
    private func people(_ info: TelegramInfo) -> some View {
        Section {
            ForEach(info.people) { person in
                HStack {
                    Label(person.name, systemImage: "person.crop.circle.fill").foregroundStyle(Theme.ink)
                    Spacer()
                    Button("Remove", role: .destructive) { leaving = person }.buttonStyle(.borderless).font(.subheadline)
                        .accessibilityLabel("Remove \(person.name)")
                }
            }
            Button("Add a person", systemImage: "person.badge.plus") {
                agents.act {
                    let answer = try await flock.api.telegramLink()
                    guard let url = answer["url"].string.flatMap(URL.init(string:)) else { throw QuackError.refused("The dashboard sent no link.") }
                    link = Invite(url: url, until: .now.addingTimeInterval(answer["seconds"].double ?? 600), people: info.people.count)
                    return nil
                }
            }
            .disabled(info.state != "on")
        } header: { Text("People") } footer: {
            Text(info.people.isEmpty ? "Nobody is connected yet. The bot ignores strangers." : "Everyone here can use the same tools as you, also to move a duck whose controls are kept on. The Thinker writes to the first person.")
        }
    }
    private var remove: some View { Section { Button("Remove bot", role: .destructive) { removing = true } } }
}

/// A link that lets one person in: to scan from this screen, or to send.
private struct TelegramInviteSheet: View {
    @Environment(\.dismiss) private var dismiss
    var invite: TelegramScreen.Invite
    private var code: UIImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(invite.url.absoluteString.utf8); filter.correctionLevel = "M"
        guard let small = filter.outputImage?.transformed(by: .init(scaleX: 12, y: 12)), let image = CIContext().createCGImage(small, from: small.extent) else { return nil }
        return UIImage(cgImage: image)
    }
    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 18) {
                    if let code {
                        Image(uiImage: code).interpolation(.none).resizable().scaledToFit().frame(maxWidth: 230).padding(16)
                            .background(.white, in: .rect(cornerRadius: 24)).accessibilityLabel("Code that opens the bot in Telegram")
                    }
                    Text("Scan it with the other phone, or send the link.").font(.headline).fontDesign(.rounded)
                    Text("It lets one person in, once. Ends \(invite.until, format: .relative(presentation: .named)).").font(.subheadline).foregroundStyle(Theme.sub)
                    ShareLink(item: invite.url) { Label("Send the link", systemImage: "square.and.arrow.up").frame(maxWidth: .infinity) }.buttonStyle(.glassProminent).controlSize(.large)
                    Link("Open in Telegram on this device", destination: invite.url).font(.subheadline.weight(.semibold))
                }
                .multilineTextAlignment(.center).padding(24)
            }
            .navigationTitle("Add a person").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } } }
        }
        .presentationDetents([.large])
    }
}
