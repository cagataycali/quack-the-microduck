import Foundation

/// The dashboard's code, which the live tests start: this repository, or what DUCK_THE_MINI names.
let dashboardCode = ProcessInfo.processInfo.environment["DUCK_THE_MINI"].map { URL(filePath: $0) }
    ?? (0..<6).reduce(URL(filePath: #filePath)) { path, _ in path.deletingLastPathComponent() }
