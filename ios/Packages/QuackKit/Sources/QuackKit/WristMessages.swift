import Foundation

// What the watch and the phone say to each other, directly between the two devices.
// watchOS has no WebSockets for an app like this one (Apple TN3135), so the watch cannot hold the live link itself:
// the phone holds it and answers. What needs no live link, such as Stop, the watch also does alone over HTTPS.

/// From the watch to the phone.
public enum WristAsk: Codable, Hashable, Sendable {
    /// "I am open. How are the ducks?" Repeated while the watch app is open, which also keeps the phone awake.
    case state
    /// "Send me the dashboard's key."
    case pairing
    case actions(duck: String)
    case choose(duck: String)
    /// Nil keeps what is set, and also takes over from the owner's other screens.
    case enable(duck: String, keep: Bool?)
    /// Never answered: the next one is already on its way.
    case drive(WristDrive)
    /// Degrees. What is nil stays as it is.
    case look(duck: String, yaw: Double?, pitch: Double?)
    case aim(duck: String, x: Double, y: Double, aspect: Double)
    case act(duck: String, action: String, params: [String: JSON])
    /// Steps in the dashboard's own words, for Siri. `sure`: the person has agreed to what the phone asked.
    case perform(duck: String?, steps: [String], sure: Bool?)
    case stop
    /// The watch may not send something to an AI service yet. The phone answers with what it knows, and asks when it is opened.
    case askFirst(SharedKind)
    /// Words for the agent, which may then move the duck in this phone's name.
    case tell(String, duck: String?)
    /// Only for the demo flock; see `WristDemo`.
    case demo(method: String, path: String, query: [String: String], body: Data?)
}

/// From the phone to the watch, as an answer or by itself.
public enum WristAnswer: Codable, Hashable, Sendable {
    case state(WristState)
    case pairing(WristPairing)
    case actions([WristAction], for: String, reach: Reach)
    case done(String)
    case errand(duck: String, text: String, finished: Bool)
    case demo(status: Int, body: Data)
    /// Nothing happened yet: the person has to agree first.
    case question(title: String, text: String)
    case failed(String)
}

/// The dashboard this phone is paired with, or none. It holds the key: never print it.
public struct WristPairing: Codable, Hashable, Sendable {
    public var dashboard: Dashboard?
    public var chosen: String?
    /// The last known state, for the watch face.
    public var glance: Glance?
    /// The names Siri on the watch may hear.
    public var catalog: Catalog?
    /// What may go to an AI service. Only the phone asks; the watch follows its answers.
    public var grants: Consent.Grants?
    public var date: Date
    public init(dashboard: Dashboard?, chosen: String? = nil, glance: Glance? = nil, catalog: Catalog? = nil, grants: Consent.Grants? = nil, date: Date = .now) {
        self.dashboard = dashboard; self.chosen = chosen; self.glance = glance; self.catalog = catalog; self.grants = grants; self.date = date
    }
}

public enum WristWire {
    /// The key in WatchConnectivity's dictionaries.
    public static let key = "quack"
    public static func pack<T: Encodable>(_ value: T) -> Data { (try? JSONEncoder().encode(value)) ?? Data() }
    public static func open<T: Decodable>(_ type: T.Type = T.self, _ data: Data?) -> T? {
        data.flatMap { try? JSONDecoder().decode(type, from: $0) }
    }
}

/// The way from the watch to the phone. WatchConnectivity in the app, a plain object in tests.
@MainActor public protocol WristPipe: AnyObject {
    /// The phone is near and can be woken.
    var reachable: Bool { get }
    func ask(_ ask: WristAsk, within seconds: Double) async throws -> WristAnswer
    /// Sends without waiting. `failed` is called when it did not get through.
    func tell(_ ask: WristAsk, failed: @escaping @MainActor () -> Void)
}
extension WristPipe {
    /// The phone's words, or its refusal as an error.
    public func words(_ ask: WristAsk, within seconds: Double = 8) async throws -> String {
        switch try await self.ask(ask, within: seconds) {
        case .done(let text): return text
        case .failed(let why): throw QuackError.refused(why)
        default: return ""
        }
    }
}
