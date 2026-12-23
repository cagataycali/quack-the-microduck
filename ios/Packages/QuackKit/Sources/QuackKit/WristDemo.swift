import Foundation

/// The demo flock on the watch. A real dashboard is one place that both devices ask, but the pretend one lives inside each
/// app. So with the phone near, the watch asks the phone's: what it sees, says and switches then belongs to the ducks it walks.
final class WristDemo: Transport {
    let phone: @MainActor @Sendable () -> (any WristPipe)?
    private let own = DemoTransport.shared
    init(_ phone: @escaping @MainActor @Sendable () -> (any WristPipe)?) { self.phone = phone }

    /// Nil when the phone is away or did not answer.
    private func ask(_ request: URLRequest) async throws -> (status: Int, body: Data)? {
        guard let url = request.url, let parts = URLComponents(url: url, resolvingAgainstBaseURL: false) else { return nil }
        let query = Dictionary((parts.queryItems ?? []).map { ($0.name, $0.value ?? "") }) { $1 }
        let wish = WristAsk.demo(method: request.httpMethod ?? "GET", path: parts.path, query: query, body: request.httpBody)
        guard let pipe = await phone(), await pipe.reachable, let answer = try? await pipe.ask(wish, within: request.timeoutInterval) else {
            try Task.checkCancellation()
            return nil
        }
        switch answer {
        case .demo(let status, let body): return (status, body)
        case .failed(let why): throw QuackError.refused(why)
        default: return nil
        }
    }
    func data(for request: URLRequest) async throws -> (Data, HTTPURLResponse) {
        guard let (status, body) = try await ask(request) else { return try await own.data(for: request) }
        return (body, HTTPURLResponse(url: request.url ?? Dashboard.demo.url, statusCode: status, httpVersion: "HTTP/1.1", headerFields: nil)!)
    }
    func lines(for request: URLRequest) -> AsyncThrowingStream<String, Error> {
        AsyncThrowingStream { out in
            let job = Task {
                do {
                    if let (_, body) = try await ask(request) {
                        for line in String(decoding: body, as: UTF8.self).split(separator: "\n") { out.yield(String(line)) }
                    } else {
                        for try await line in own.lines(for: request) { out.yield(line) }
                    }
                    out.finish()
                } catch { out.finish(throwing: error) }
            }
            out.onTermination = { _ in job.cancel() }
        }
    }
    func socket(for request: URLRequest) -> any Socket { own.socket(for: request) }
}
