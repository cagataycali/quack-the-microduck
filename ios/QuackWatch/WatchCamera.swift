import ImageIO
import QuackKit
import SwiftUI

/// What the duck sees, about twice a second, over plain HTTPS. With the phone near, a tap looks there and the crown turns the head.
struct WatchCamera: View {
    @Environment(WristModel.self) private var model
    @Environment(\.isLuminanceReduced) private var wristDown
    @State private var picture: UIImage?
    @State private var taken = Date.now
    @State private var trouble: String?
    @State private var yaw: Double?
    @State private var mark: CGPoint?
    var body: some View {
        WatchPage(scrolls: false) {
            if model.duck?.bird.isReal == false {
                message("cube.transparent", "A simulated duck has no camera. Its 3D twin is on your iPhone.")
            } else if let picture {
                WatchPicture(picture: picture, stale: trouble == nil ? nil : taken, mark: mark, hint: hint) { point, size in
                    guard steers else { return }
                    mark = point; yaw = nil
                    Task {
                        await model.aim(x: point.x / size.width * 2 - 1, y: point.y / size.height * 2 - 1, aspect: size.width / size.height)
                        try? await Task.sleep(for: .seconds(0.6)); mark = nil
                    }
                }
                .overlay(alignment: .topTrailing) {
                    if steers {
                        Button { yaw = 0; Task { await model.lookAhead() } } label: {
                            Image(systemName: "arrow.up.to.line").font(.system(size: 14, weight: .bold)).frame(width: 34, height: 34).background(.black.opacity(0.55), in: .circle)
                        }
                        .buttonStyle(WatchPress()).foregroundStyle(.white).padding(6).accessibilityLabel("Look ahead")
                    }
                }
            } else if let trouble {
                message("video.slash.fill", trouble)
            } else {
                ProgressView()
            }
        }
        .crown { turns in
            guard steers else { return }
            // One turn of the crown is a quarter turn of the head.
            let range = model.reach.head("yaw"), next = min(max((yaw ?? model.duck?.yaw ?? 0) + turns * 90, range.lowerBound), range.upperBound)
            yaw = next
            model.look(yaw: next)
        }
        .navigationTitle("Camera")
        .task(id: "\(model.duck?.id ?? "")\(wristDown)") { await watch() }
    }
    /// The head may move: the phone is near and no game runs.
    private var steers: Bool { model.route == .phone && model.duck?.free == true }
    private var hint: String? { model.route == .alone ? "To look around, keep your iPhone nearby." : nil }
    private func message(_ symbol: String, _ text: String) -> some View {
        VStack(spacing: 8) {
            Image(systemName: symbol).font(.system(size: 28)).foregroundStyle(Theme.sub)
            Text(text).font(WatchFont.label).foregroundStyle(Theme.ink).multilineTextAlignment(.center)
        }
        .padding(.horizontal, 8)
        .accessibilityElement(children: .combine)
    }
    /// Decoded away from the main thread and no larger than the screen, because the camera's picture is far bigger.
    private nonisolated static func small(_ data: Data) async -> UIImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                  kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceShouldCacheImmediately: true,
                  kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceThumbnailMaxPixelSize: 520,
              ] as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
    }
    private func watch() async {
        guard model.duck?.bird.isReal != false else { return }
        while !Task.isCancelled {
            do {
                let data = try await model.picture()
                guard let new = await Self.small(data) else { throw QuackError.refused("This picture cannot be shown.") }
                picture = new; taken = .now; trouble = nil
            } catch is CancellationError { return } catch { trouble = error.localizedDescription }
            // With the wrist down nobody looks closely.
            try? await Task.sleep(for: .seconds(wristDown ? 10 : trouble == nil ? 0.4 : 1.5))
        }
    }
}
struct WatchPicture: View {
    var picture: UIImage
    /// When the picture was taken, if no newer one arrives.
    var stale: Date?
    var mark: CGPoint?
    var hint: String?
    var tapped: (CGPoint, CGSize) -> Void = { _, _ in }
    var body: some View {
        Image(uiImage: picture).resizable().aspectRatio(contentMode: .fit)
            .saturation(stale == nil ? 1 : 0.2).opacity(stale == nil ? 1 : 0.6)
            .overlay { GeometryReader { space in Color.clear.contentShape(.rect).onTapGesture { tapped($0, space.size) } } }
            .overlay { if let mark { Image(systemName: "scope").font(.system(size: 30, weight: .light)).foregroundStyle(Theme.amber).position(mark) } }
            .clipShape(.rect(cornerRadius: 14))
            .overlay(alignment: .bottom) {
                if let stale { note(Text("Picture from \(stale, style: .relative) ago")) } else if let hint { note(Text(hint)) }
            }
            .accessibilityLabel(stale == nil ? "Camera picture" : "Old camera picture")
    }
    private func note(_ text: Text) -> some View {
        text.font(WatchFont.small).multilineTextAlignment(.center).foregroundStyle(.white).padding(.horizontal, 8).padding(.vertical, 3)
            .background(.black.opacity(0.6), in: .rect(cornerRadius: 10)).padding(5)
    }
}
