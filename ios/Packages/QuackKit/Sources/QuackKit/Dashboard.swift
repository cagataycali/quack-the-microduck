import Foundation
import Security

/// A paired dashboard, and this phone's key to it.
public struct Dashboard: Codable, Hashable, Sendable {
    public var url: URL
    public var token: String
    public var id: String
    /// The name the owner gave this phone.
    public var name: String
    /// The dashboard's own name.
    public var dashboard: String
    public init(url: URL, token: String, id: String = "", name: String = "", dashboard: String = "Quack") {
        self.url = url; self.token = token; self.id = id; self.name = name; self.dashboard = dashboard
    }
    /// The built-in pretend dashboard. Nothing leaves the phone.
    public static let demo = Dashboard(url: URL(string: "https://demo.quack.invalid")!, token: "", id: "demo", name: "Demo", dashboard: "Demo flock")
    public var isDemo: Bool { id == "demo" && token.isEmpty }
}

/// What the dashboard's QR code says: `quack://pair?url=<origin>&code=<code>`.
public struct PairingLink: Hashable, Sendable {
    public var url: URL
    public var code: String
    public init?(_ text: String) {
        guard let parts = URLComponents(string: text.trimmingCharacters(in: .whitespacesAndNewlines)),
              parts.scheme?.lowercased() == "quack", parts.host?.lowercased() == "pair",
              let origin = parts.queryItems?.first(where: { $0.name == "url" })?.value,
              let code = parts.queryItems?.first(where: { $0.name == "code" })?.value, !code.isEmpty, code.count <= 100,
              let url = URL(string: origin), let host = url.host, !host.isEmpty, url.user == nil, url.password == nil,
              // The key travels with every request, so only a private network may go without encryption.
              url.scheme == "https" || url.scheme == "http" && Self.isLocal(host)
        else { return nil }
        self.url = url; self.code = code
    }
    static func isLocal(_ host: String) -> Bool {
        if host == "localhost" || host.hasSuffix(".local") { return true }
        let n = host.split(separator: ".").compactMap { UInt8($0) }
        guard n.count == 4, host.split(separator: ".").count == 4 else { return false }
        return n[0] == 127 || n[0] == 10 || n[0] == 192 && n[1] == 168 || n[0] == 172 && (16...31).contains(n[1])
    }
}

/// Where the key lives: the keychain, shared by the app, its widgets and Siri through the App Group.
public enum Vault {
    public static let bundle = Bundle.main.object(forInfoDictionaryKey: "QuackBundle") as? String ?? "technology.tiny.quack"
    public static let group = "group." + bundle
    /// Small shared settings and the last known state, for widgets.
    public static let defaults = UserDefaults(suiteName: group) ?? .standard

    static var query: [CFString: Any] {
        var q: [CFString: Any] = [kSecClass: kSecClassGenericPassword, kSecAttrService: "dashboard", kSecAttrAccount: "current",
                                  kSecUseDataProtectionKeychain: true]
        #if !os(macOS)
        q[kSecAttrAccessGroup] = group
        #endif
        return q
    }
    public static func load() -> Dashboard? {
        var q = query
        q[kSecReturnData] = true
        var found: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &found) == errSecSuccess, let data = found as? Data else { return nil }
        return try? JSONDecoder().decode(Dashboard.self, from: data)
    }
    @discardableResult
    public static func save(_ dashboard: Dashboard?) -> Bool {
        SecItemDelete(query as CFDictionary)
        guard let dashboard, let data = try? JSONEncoder().encode(dashboard) else { return dashboard == nil }
        var q = query
        q[kSecValueData] = data
        // Widgets and Siri also need it while the phone is locked.
        q[kSecAttrAccessible] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        return SecItemAdd(q as CFDictionary, nil) == errSecSuccess
    }
}
