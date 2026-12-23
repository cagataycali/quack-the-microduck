import QuackKit
import SwiftUI

/// What the person prefers on this phone. The dashboard's own settings are in `AppModel.settings`.
/// Views use `@AppStorage(AppPreferences.hapticsKey, store: AppPreferences.store)`; everything else the values below.
enum AppPreferences {
    static let store = Vault.defaults
    static let hapticsKey = "haptics"
    static let appearanceKey = "appearance", firstKey = "firstScreen"

    /// The pace of the Drive screen. It keeps this one itself, outside the App Group.
    static let paceKey = "drivePace"
    static var pace: DriveDeck.Pace { (UserDefaults.standard.object(forKey: paceKey) as? Int).flatMap(DriveDeck.Pace.init(rawValue:)) ?? .normal }
    /// Metres a second at full stick until the dashboard says how fast its ducks go.
    static var speed: Double { pace.share * Reach.usual.speed }
    static var haptics: Bool { (store.object(forKey: hapticsKey) as? Bool) ?? true }
    static var first: Screen { store.string(forKey: firstKey).flatMap(Screen.init(rawValue:)) ?? .duck }

    enum Appearance: String, CaseIterable, Identifiable {
        case system, light, dark
        var id: String { rawValue }
        var name: String { self == .system ? "Automatic" : rawValue.titled }
        var scheme: ColorScheme? { switch self { case .system: nil; case .light: .light; case .dark: .dark } }
    }
}

/// `sensoryFeedback` that respects the Haptics switch in Settings. Same arguments.
extension View {
    func haptic(_ feedback: SensoryFeedback, trigger: some Equatable) -> some View {
        sensoryFeedback(feedback, trigger: trigger) { _, _ in AppPreferences.haptics }
    }
    func haptic<T: Equatable>(_ feedback: SensoryFeedback, trigger: T, condition: @escaping (T, T) -> Bool) -> some View {
        sensoryFeedback(feedback, trigger: trigger) { AppPreferences.haptics && condition($0, $1) }
    }
    func haptic<T: Equatable>(trigger: T, _ feedback: @escaping (T, T) -> SensoryFeedback?) -> some View {
        sensoryFeedback(trigger: trigger) { AppPreferences.haptics ? feedback($0, $1) : nil }
    }
}
