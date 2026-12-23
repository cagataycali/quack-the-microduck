// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "QuackKit",
    platforms: [.iOS(.v18), .watchOS(.v11), .macOS(.v15)],
    products: [.library(name: "QuackKit", targets: ["QuackKit"])],
    targets: [
        .target(name: "QuackKit", resources: [.process("Resources")]),
        .testTarget(name: "QuackKitTests", dependencies: ["QuackKit"], resources: [.copy("Fixtures")]),
    ],
    swiftLanguageModes: [.v5]
)
