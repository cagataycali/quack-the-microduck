import Foundation
@testable import QuackKit

/// The dashboard's code, which the live tests start: this repository, or what DUCK_THE_MINI names.
let dashboardCode = ProcessInfo.processInfo.environment["DUCK_THE_MINI"].map { URL(filePath: $0) }
    ?? (0..<6).reduce(URL(filePath: #filePath)) { path, _ in path.deletingLastPathComponent() }

private let given = ProcessInfo.processInfo.environment
/// The dashboard with a simulated duck that `scripts/kit.sh` started for this part of the test run, with the key it made for it.
let testDashboard = Dashboard(url: URL(string: given["QUACK_TEST_URL"] ?? "http://127.0.0.1:1")!, token: given["QUACK_TEST_KEY"] ?? "")
