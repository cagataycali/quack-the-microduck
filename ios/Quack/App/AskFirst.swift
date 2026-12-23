import QuackKit
import SwiftUI

/// The one question before something first goes to an AI service: what goes to whom, with Allow and Not now.
/// It has a window of its own, because it can come up while another sheet or a full screen is open.
@MainActor @Observable
final class AskFirst {
    static let shared = AskFirst()
    struct Question: Identifiable {
        let id = UUID()
        var sharing: Sharing
        /// What else the person should know before a yes, such as the costs of a Thinker.
        var note: String
    }
    fileprivate var question: Question?
    @ObservationIgnored private var window: UIWindow?
    @ObservationIgnored private weak var before: UIWindow?
    @ObservationIgnored private var waiting: [CheckedContinuation<Bool, Never>] = []

    /// Nil when there is no screen to ask on.
    func ask(_ sharing: Sharing, note: String) async -> Bool? {
        if question != nil, question?.sharing != sharing { answer(false) }
        if question == nil {
            let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            guard let scene = scenes.first(where: { $0.activationState == .foregroundActive }) ?? scenes.first(where: { $0.activationState == .foregroundInactive }) else { return nil }
            open(on: scene)
            question = Question(sharing: sharing, note: note)
        }
        return await withCheckedContinuation { waiting.append($0) }
    }
    fileprivate func answer(_ yes: Bool) {
        question = nil
        let all = waiting
        waiting = []
        all.forEach { $0.resume(returning: yes) }
    }
    private func open(on scene: UIWindowScene) {
        window?.isHidden = true
        before = scene.keyWindow
        // The keyboard would stay in front of the question.
        before?.endEditing(true)
        let new = UIWindow(windowScene: scene)
        new.windowLevel = .normal + 1
        new.rootViewController = UIHostingController(rootView: AskFirstRoot())
        new.rootViewController?.view.backgroundColor = .clear
        new.makeKeyAndVisible()
        window = new
    }
    fileprivate func close() {
        guard question == nil else { return }
        window?.isHidden = true
        window = nil
        before?.makeKey()
    }
}

extension AppModel {
    /// Runs something that may go to an AI service. When it says "ask first", this asks, and after a yes runs it again.
    /// A no is like a cancel: nobody needs a message about their own answer.
    func sharing<T>(_ job: () async throws -> T) async throws -> T {
        do { return try await job() } catch QuackError.askFirst(let sharing) {
            guard await allows(sharing) else { throw CancellationError() }
            return try await job()
        }
    }
    func allows(_ sharing: Sharing, note: String = "") async -> Bool {
        guard let dashboard, let yes = await AskFirst.shared.ask(sharing, note: note) else { return false }
        if yes { Consent.phone.allow(sharing, at: dashboard) } else { Consent.phone.answered() }
        return yes
    }
    /// Siri or a widget wanted to send something a moment ago and said "Open Quack first".
    func askWhatSiriWanted() async {
        guard let flock, let kind = Consent.phone.wanted() else { return }
        do { try await flock.api.permit(kind); Consent.phone.answered() }
        catch QuackError.askFirst(let sharing) { if await allows(sharing) { say("Allowed. Now ask again.") } } catch {}
    }
}

private struct AskFirstRoot: View {
    @AppStorage(AppPreferences.appearanceKey, store: AppPreferences.store) private var appearance = AppPreferences.Appearance.system
    private let asks = AskFirst.shared
    var body: some View {
        // Read here, so that this view hears of the next question.
        let question = asks.question
        Color.clear
            .sheet(item: Binding { question } set: { if $0 == nil { asks.answer(false) } }, onDismiss: asks.close) { SharingSheet(question: $0) }
            .environment(AppModel.shared)
            .tint(Theme.green)
            .preferredColorScheme(appearance.scheme)
    }
}

private struct SharingSheet: View {
    var question: AskFirst.Question
    @State private var words = 400.0
    @State private var buttons = 130.0
    var body: some View {
        let sharing = question.sharing
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                Text(sharing.title).font(.title2.bold()).fontDesign(.rounded).foregroundStyle(Theme.ink).accessibilityAddTraits(.isHeader)
                VStack(alignment: .leading, spacing: 10) {
                    ForEach(sharing.points, id: \.self) { point in
                        HStack(alignment: .firstTextBaseline, spacing: 10) {
                            Image(systemName: "arrow.up.circle.fill").foregroundStyle(Theme.green).accessibilityHidden(true)
                            Text(point).foregroundStyle(Theme.ink)
                        }
                    }
                }
                Text(sharing.why).foregroundStyle(Theme.sub)
                if !question.note.isEmpty { Text(question.note).foregroundStyle(Theme.sub) }
                Text("You can change your answer in Settings, under Privacy.").foregroundStyle(Theme.sub)
                ForEach(sharing.services) { service in
                    if let page = service.page {
                        Link(destination: page) { Text("What \(service.name) does with it").fontWeight(.medium).frame(minHeight: 44, alignment: .leading).contentShape(.rect) }
                    }
                }
            }
            .font(.subheadline)
            .fixedSize(horizontal: false, vertical: true)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 24).padding(.top, 30).padding(.bottom, 8)
            .onGeometryChange(for: Double.self) { $0.size.height } action: { words = $0 }
        }
        .scrollBounceBehavior(.basedOnSize)
        .safeAreaInset(edge: .bottom, spacing: 0) {
            VStack(spacing: 8) {
                NextButton(title: "Allow", icon: nil) { AskFirst.shared.answer(true) }
                OtherButton(title: "Not now") { AskFirst.shared.answer(false) }
                // The question can come up while a duck walks, and it covers the Stop bar.
                if let flock = AppModel.shared.flock, flock.connection != .signedOut, flock.about.contains(where: { $0.mode == .robot }) { StopButton() }
            }
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
            .padding(.horizontal, 24).padding(.top, 10).padding(.bottom, 8)
            .background(Theme.paper)
            .onGeometryChange(for: Double.self) { $0.size.height } action: { buttons = $0 }
        }
        .background(Theme.paper)
        // As tall as its words. The system never makes it taller than the screen, and then they scroll.
        .presentationDetents([.height(words + buttons)])
        .presentationDragIndicator(.visible)
    }
}
