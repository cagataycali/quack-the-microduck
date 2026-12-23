import Foundation

extension API {
    /// Saves something large, such as an export or a video, straight into a file. `progress` gets the bytes so far, and
    /// all of them when the dashboard knows. The file lives in the temporary folder until the caller deletes it.
    public func save(_ path: String, query: [String: String] = [:], as name: String, progress: @escaping @Sendable (Int64, Int64?) -> Void = { _, _ in }) async throws -> URL {
        let folder = FileManager.default.temporaryDirectory.appending(path: "quack-files").appending(path: UUID().uuidString)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        // The name comes from the dashboard or a person: no slashes.
        let file = folder.appending(path: name.replacingOccurrences(of: "/", with: "-"))
        if transport is NetworkTransport {
            var request = self.file(path, query: query)
            request.timeoutInterval = 600
            try await Download(file: file, progress: progress).run(request)
        } else { try await data(path, query: query, timeout: 60).write(to: file) }
        return file
    }
    /// Removes files of earlier exports.
    public static func tidy() { try? FileManager.default.removeItem(at: FileManager.default.temporaryDirectory.appending(path: "quack-files")) }
}

private final class Download: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    let file: URL
    let progress: @Sendable (Int64, Int64?) -> Void
    private var waiting: CheckedContinuation<Void, Error>?
    private var problem: Error?
    init(file: URL, progress: @escaping @Sendable (Int64, Int64?) -> Void) { self.file = file; self.progress = progress }

    func run(_ request: URLRequest) async throws {
        let queue = OperationQueue(); queue.maxConcurrentOperationCount = 1
        let session = URLSession(configuration: .ephemeral, delegate: self, delegateQueue: queue)
        defer { session.finishTasksAndInvalidate() }
        let task = session.downloadTask(with: request)
        try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { c in queue.addOperation { self.waiting = c; task.resume() } }
        } onCancel: { task.cancel() }
    }
    func urlSession(_: URLSession, task: URLSessionTask, willPerformHTTPRedirection _: HTTPURLResponse, newRequest request: URLRequest) async -> URLRequest? {
        SameAddress.allows(from: task.originalRequest?.url, to: request.url) ? request : nil
    }
    func urlSession(_: URLSession, downloadTask: URLSessionDownloadTask, didWriteData _: Int64, totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) {
        progress(totalBytesWritten, totalBytesExpectedToWrite > 0 ? totalBytesExpectedToWrite : nil)
    }
    func urlSession(_: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {
        let status = (downloadTask.response as? HTTPURLResponse)?.statusCode ?? 0
        guard (200..<300).contains(status) else { problem = API.failure(status, (try? Data(contentsOf: location)) ?? Data()); return }
        do { try FileManager.default.moveItem(at: location, to: file) } catch { problem = error }
    }
    func urlSession(_: URLSession, task: URLSessionTask, didCompleteWithError error: Error?) {
        let ended = waiting; waiting = nil
        if let error = error as? URLError { ended?.resume(throwing: error.code == .cancelled ? CancellationError() : QuackError.unreachable) }
        else if let problem = problem ?? error { ended?.resume(throwing: problem) } else { ended?.resume() }
    }
}
