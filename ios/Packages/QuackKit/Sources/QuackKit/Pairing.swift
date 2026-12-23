import Foundation
import Network

/// What a scanned, pasted or typed text turned out to be. People point the camera at all kinds of codes.
public enum ScannedCode: Equatable, Sendable {
    case link(PairingLink)
    /// The address of a page, perhaps of the dashboard itself, but not a pairing code.
    case page(host: String)
    /// A pairing link to a public address without encryption. The key would travel in the open.
    case open(host: String)
    /// The start of a pairing link; the rest is missing.
    case cut
    case other

    public init(_ text: String) {
        // A copied link may come with words around it, such as a message it was sent in.
        let word = text.split(whereSeparator: \.isWhitespace).first { $0.lowercased().hasPrefix("quack:") }.map(String.init)
        guard let word else {
            let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
            if let url = URL(string: trimmed), let scheme = url.scheme?.lowercased(), ["http", "https"].contains(scheme), let host = url.host, !host.isEmpty {
                self = .page(host: host)
            } else if trimmed.contains("."), !trimmed.contains(where: \.isWhitespace), let host = URL(string: "https://" + trimmed)?.host, host.contains(".") {
                self = .page(host: host)
            } else { self = .other }
            return
        }
        if let link = PairingLink(word) { self = .link(link); return }
        let query = URLComponents(string: word)?.queryItems ?? []
        if query.contains(where: { $0.name == "code" && !($0.value ?? "").isEmpty }),
           let url = query.first(where: { $0.name == "url" })?.value.flatMap(URL.init(string:)), url.scheme == "http", let host = url.host {
            self = .open(host: host)
        } else { self = .cut }
    }

    /// What to do instead, or nil for a pairing link.
    public var advice: String? {
        switch self {
        case .link: nil
        case .page(let host): "That is the address \(host), not a pairing code. On your dashboard, open Settings → Phones and choose Pair a phone."
        case .open(let host): "\(host) does not use https, so the phone's key would not be safe on the way. Open your dashboard at its https address."
        case .cut: "Part of this link is missing. Copy it again with Copy link on the dashboard."
        case .other: "That is not a Quack code. It appears on your dashboard under Settings → Phones."
        }
    }
}

/// Why pairing did not work, in words that say what to do next.
public enum PairingProblem: Error, Equatable, Sendable {
    /// The code works once and for five minutes.
    case used
    case tooMany
    /// Something answered, but not as a dashboard that can pair phones.
    case notQuack(String)
    /// The address works, but the dashboard behind it does not run.
    case down(String)
    case unreachable(String)
    case offline
    /// The person said no to devices on the local network.
    case localNetwork(String)

    public var title: String {
        switch self {
        case .used: "This code no longer works"
        case .tooMany: "Too many attempts"
        case .notQuack: "That is not a Quack dashboard"
        case .down: "The dashboard is not running"
        case .unreachable: "The dashboard cannot be reached"
        case .offline: "You are offline"
        case .localNetwork: "Quack may not use your network"
        }
    }
    public var advice: String {
        switch self {
        case .used: "A code can be used once, within five minutes. Choose Pair a phone on your dashboard again and scan the new code."
        case .tooMany: "The dashboard takes a short break after many attempts. Wait a minute, then try again."
        case .notQuack(let host): "\(host) answered, but it cannot pair phones. Check the address, and update the dashboard if it is an older one."
        case .down(let host): "\(host) answers, but the dashboard behind it does not. Start it, then try again."
        case .unreachable(let host): PairingLink.isLocal(String(host.prefix { $0 != ":" }))
            ? "\(host) did not answer. The dashboard must be running, and this phone must be on the same network."
            : "\(host) did not answer. Check that the dashboard is running and that this phone is online."
        case .offline: "Connect to Wi‑Fi or mobile data, then try again. The code still works for a few minutes."
        case .localNetwork(let host): "\(host) is on your own network. Allow Local Network for Quack in Settings, then try again."
        }
    }
    /// The code was not used up, so the same one may still work.
    public var canRetry: Bool { switch self { case .used, .notQuack: false; default: true } }
}

extension PairingLink {
    public var host: String { url.host ?? "" }
    /// The host, with its port when that is not the usual one.
    public var place: String { url.port.map { "\(host):\($0)" } ?? host }
    public var isLocal: Bool { Self.isLocal(host) }

    /// Trades the code for this phone's key. A claim that arrives uses the code up, so call it once per tap.
    public func claim(transport: (any Transport)? = nil) async throws -> Dashboard {
        struct Answer: Decodable { var token, id, name, dashboard: String }
        let api = API(Dashboard(url: url, token: ""), transport: transport)
        let request = api.request("/api/phones/claim", method: "POST", body: try JSONEncoder().encode(["code": code]), timeout: 15)
        let data: Data, status: Int
        do {
            let (body, response) = try await api.transport.data(for: request)
            data = body; status = response.statusCode
        } catch is CancellationError { throw CancellationError() } catch { throw PairingProblem.unreachable(place) }
        // Another server also says 404, but not in the dashboard's words.
        let words = (try? JSONDecoder().decode(JSON.self, from: data))?["detail"].string
        switch status {
        case 200:
            guard let a = try? JSONDecoder().decode(Answer.self, from: data), !a.token.isEmpty else { throw PairingProblem.notQuack(place) }
            return Dashboard(url: url, token: a.token, id: a.id, name: a.name, dashboard: a.dashboard)
        case 404 where words != nil && words != "Not Found", 410, 422: throw PairingProblem.used
        case 429: throw PairingProblem.tooMany
        case 500...: throw PairingProblem.down(place)
        default: throw PairingProblem.notQuack(place)
        }
    }

    public enum Path: Sendable, Equatable { case ready, offline, denied, silent }
    /// Opens a bare connection, which also makes iOS ask for the local network, and says why it fails.
    public func path(within seconds: Double) async -> Path {
        let port = NWEndpoint.Port(rawValue: UInt16(exactly: url.port ?? (url.scheme == "https" ? 443 : 80)) ?? 443) ?? .https
        let connection = NWConnection(host: NWEndpoint.Host(host), port: port, using: .tcp)
        defer { connection.cancel() }
        let (found, out) = AsyncStream.makeStream(of: Path.self)
        connection.stateUpdateHandler = { state in
            switch state {
            case .ready: out.yield(.ready)
            case .waiting:
                let path = connection.currentPath
                out.yield(path?.unsatisfiedReason == .localNetworkDenied ? .denied : path?.status == .unsatisfied ? .offline : .silent)
            case .failed: out.yield(.silent)
            default: break
            }
        }
        connection.start(queue: .global(qos: .userInitiated))
        let limit = Task { try? await Task.sleep(for: .seconds(seconds)); out.finish() }
        defer { limit.cancel() }
        var last = Path.silent
        for await path in found { last = path; if path == .ready { break } }
        return last
    }
}
