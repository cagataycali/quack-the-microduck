// swift-tools-version: 6.0
// Draws the large images of the App Store page. `swift run` here, or scripts/store_art.sh. The app does not use it.
import PackageDescription

let package = Package(
    name: "art",
    platforms: [.macOS(.v15)],
    dependencies: [.package(path: "../../Packages/QuackKit")],
    targets: [.executableTarget(name: "art", dependencies: ["QuackKit"])],
    swiftLanguageModes: [.v5]
)
