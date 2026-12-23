import CryptoKit
import Foundation

/// Fetches the public films and posters of the gallery, and keeps them for next time.
///
/// Players and image views would tell Hugging Face about the phone, its language and the session. This sends a plain
/// request to Hugging Face alone, without cookies, and hands out a file.
public actor GalleryMedia {
    public static let shared = GalleryMedia()
    let folder: URL
    let limit: Int
    /// One film may be this large. The rest stay a poster with a link.
    static let largest = 24 << 20
    private let session: URLSession
    private struct Job { let task: Task<URL, Error>; var waiting: Set<UUID> = [] }
    private var running: [URL: Job] = [:]

    public init(folder: URL = .cachesDirectory.appending(path: "gallery"), limit: Int = 200 << 20, configuration: URLSessionConfiguration = .ephemeral) {
        self.folder = folder; self.limit = limit
        let c = configuration
        c.httpCookieStorage = nil; c.httpShouldSetCookies = false; c.urlCredentialStorage = nil; c.urlCache = nil
        c.httpAdditionalHeaders = Self.headers
        c.timeoutIntervalForRequest = 20
        c.httpMaximumConnectionsPerHost = 4
        session = URLSession(configuration: c, delegate: OnlyTheHub(), delegateQueue: nil)
    }
    /// The same for every phone.
    static let headers = ["User-Agent": "Quack", "Accept-Language": "*", "Accept": "*/*"]

    public static func isFilm(_ url: URL) -> Bool { url.pathExtension.lowercased() == "mp4" }
    func place(_ url: URL) -> URL {
        let name = SHA256.hash(data: Data(url.absoluteString.utf8)).prefix(16).map { String(format: "%02x", $0) }.joined()
        return folder.appending(path: name + "." + (Self.isFilm(url) ? "mp4" : "jpg"))
    }
    /// The file when it is here already.
    public func kept(_ url: URL) -> URL? {
        let file = place(url)
        guard FileManager.default.fileExists(atPath: file.path) else { return nil }
        // The oldest go first when space runs out, so using one makes it young again.
        try? FileManager.default.setAttributes([.modificationDate: Date.now], ofItemAtPath: file.path)
        return file
    }
    /// The file, fetched when needed. The download ends when nobody waits for it any more.
    public func file(_ url: URL) async throws -> URL {
        if let file = kept(url) { return file }
        guard Hub.allows(url) else { throw QuackError.refused("Only previews on Hugging Face can be shown.") }
        let me = UUID()
        var job = running[url].flatMap { $0.task.isCancelled ? nil : $0 } ?? Job(task: Task { try await fetch(url) })
        job.waiting.insert(me)
        running[url] = job
        let task = job.task
        defer { if leave(url, task, me) { running[url] = nil } }
        return try await withTaskCancellationHandler { try await task.value } onCancel: {
            Task { if await self.leave(url, task, me) { task.cancel() } }
        }
    }
    /// True when `me` was the last one waiting.
    private func leave(_ url: URL, _ task: Task<URL, Error>, _ me: UUID) -> Bool {
        guard running[url]?.task == task else { return false }
        running[url]!.waiting.remove(me)
        return running[url]!.waiting.isEmpty
    }
    private func fetch(_ url: URL) async throws -> URL {
        var request = URLRequest(url: url)
        // Low Data Mode: the system itself refuses films, whatever the screen asked for.
        request.allowsConstrainedNetworkAccess = !Self.isFilm(url)
        let (part, response): (URL, URLResponse)
        do { (part, response) = try await session.download(for: request) } catch let error as URLError {
            throw error.code == .cancelled ? CancellationError() : QuackError.refused("Hugging Face cannot be reached.")
        }
        defer { try? FileManager.default.removeItem(at: part) }
        let size = (try? part.resourceValues(forKeys: [.fileSizeKey]).fileSize) ?? 0
        guard (response as? HTTPURLResponse)?.statusCode == 200, Hub.allows(response.url), size > 0 else { throw QuackError.refused("This preview is not available.") }
        guard size <= Self.largest else { throw QuackError.refused("This film is too large to play here.") }
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        let file = place(url)
        try? FileManager.default.removeItem(at: file)
        try FileManager.default.moveItem(at: part, to: file)
        trim()
        return file
    }
    private func trim() {
        let keys: Set<URLResourceKey> = [.fileSizeKey, .contentModificationDateKey]
        let files = ((try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: Array(keys))) ?? []).compactMap { url in
            (try? url.resourceValues(forKeys: keys)).map { (url: url, size: $0.fileSize ?? 0, used: $0.contentModificationDate ?? .distantPast) }
        }.sorted { $0.used < $1.used }
        var total = files.reduce(0) { $0 + $1.size }
        for file in files where total > limit { try? FileManager.default.removeItem(at: file.url); total -= file.size }
    }
}

/// Hugging Face sends downloads on to its own file servers. Anywhere else is refused.
private final class OnlyTheHub: NSObject, URLSessionTaskDelegate {
    func urlSession(_: URLSession, task: URLSessionTask, willPerformHTTPRedirection _: HTTPURLResponse, newRequest request: URLRequest) async -> URLRequest? {
        guard Hub.allows(request.url) else { return nil }
        var plain = request
        plain.allHTTPHeaderFields = GalleryMedia.headers
        return plain
    }
}
