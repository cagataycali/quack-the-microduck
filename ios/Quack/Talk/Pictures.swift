import QuackKit
import SwiftUI

/// Pictures in a message. The dashboard keeps them for about 15 minutes; what was loaded stays until the app ends.
struct Pictures: View {
    var images: [Picture]
    @State private var shown: Picture?
    var body: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 8) { ForEach(images) { image in Thumb(picture: image, height: images.count == 1 ? 190 : 130) { shown = image } } }
        }
        .scrollIndicators(.hidden).scrollBounceBehavior(.basedOnSize, axes: .horizontal)
        .fullScreenCover(item: $shown) { PictureScreen(picture: $0) }
        #if DEBUG
        // -view YES: opens the last picture, for screenshots.
        .task { if UserDefaults.standard.bool(forKey: "view") { try? await Task.sleep(for: .seconds(3)); shown = images.last } }
        #endif
    }
}

@MainActor
enum PictureStore {
    final class Item { let data: Data; let image: UIImage; init(_ d: Data, _ i: UIImage) { data = d; image = i } }
    private static let kept: NSCache<NSString, Item> = { let c = NSCache<NSString, Item>(); c.totalCostLimit = 40 << 20; return c }()
    static func saved(_ key: String) -> Item? { kept.object(forKey: key as NSString) }
    static func load(_ key: String, _ api: API) async throws -> Item {
        if let item = saved(key) { return item }
        let data = try await api.picture(key)
        guard let image = await UIImage(data: data)?.byPreparingForDisplay() else { throw QuackError.refused("Not a picture") }
        let item = Item(data, image)
        kept.setObject(item, forKey: key as NSString, cost: data.count)
        return item
    }
}

private struct Thumb: View {
    @Environment(Flock.self) private var flock
    var picture: Picture
    var height: CGFloat
    var open: () -> Void
    enum Phase { case loading, here(UIImage), gone, failed }
    @State private var phase = Phase.loading
    @State private var tries = 0
    var body: some View {
        Group {
            switch phase {
            case .here(let image):
                Button(action: open) {
                    Image(uiImage: image).resizable().scaledToFit().frame(height: height)
                        .overlay(alignment: .bottomLeading) {
                            Text(picture.label).font(.caption2.weight(.medium)).lineLimit(1).foregroundStyle(.white).padding(.horizontal, 8).padding(.vertical, 4)
                                .background(.black.opacity(0.5), in: .capsule).padding(6)
                        }
                        .clipShape(.rect(cornerRadius: 14))
                }
                .buttonStyle(.plain).accessibilityLabel("Picture: \(picture.label)").accessibilityHint("Opens it full screen")
            case .loading: ProgressView().frame(width: height * 1.33, height: height).background(Theme.base, in: .rect(cornerRadius: 14))
            case .gone: note("photo.badge.exclamationmark", "This picture is gone. The dashboard keeps pictures for 15 minutes.")
            case .failed: Button { tries += 1 } label: { note("arrow.clockwise", "This picture did not load. Tap to try again.") }.buttonStyle(.plain)
            }
        }
        .task(id: tries) {
            if let item = PictureStore.saved(picture.key) { phase = .here(item.image); return }
            phase = .loading
            do { phase = .here(try await PictureStore.load(picture.key, flock.api).image) }
            catch QuackError.refused { phase = .gone } catch QuackError.unexpected { phase = .gone }
            catch { if !Task.isCancelled { phase = .failed } }
        }
    }
    private func note(_ symbol: String, _ text: String) -> some View {
        // A row that scrolls sideways offers endless width, so the text needs a limit to wrap.
        AtMost(width: 290) { Label(text, systemImage: symbol).multilineTextAlignment(.leading) }
            .font(.footnote).foregroundStyle(Theme.sub).padding(.horizontal, 12).padding(.vertical, 10)
            .background(Theme.base, in: .rect(cornerRadius: 14))
    }
}

/// One picture, full screen, with zoom and share. Stop stays in reach.
private struct PictureScreen: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    var picture: Picture
    var body: some View {
        NavigationStack {
            Group {
                if let item = PictureStore.saved(picture.key) { ZoomImage(image: item.image).ignoresSafeArea().accessibilityLabel(picture.label) }
                else { ContentUnavailableView("This picture is gone", systemImage: "photo.badge.exclamationmark", description: Text("The dashboard keeps pictures for 15 minutes.")) }
            }
            .background(.black)
            .navigationTitle(picture.label).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Close", systemImage: "xmark") { dismiss() } }
                ToolbarItem(placement: .primaryAction) {
                    Button { model.stopAll() } label: { Text("STOP").font(.subheadline.weight(.heavy)).foregroundStyle(.white) }
                        .buttonStyle(.glassProminent).tint(Theme.stop).accessibilityLabel("Stop all ducks")
                }
                ToolbarItem(placement: .bottomBar) {
                    Text("The dashboard keeps it for 15 minutes. Share it to keep it.").font(.caption).foregroundStyle(.secondary).fixedSize(horizontal: false, vertical: true)
                }
                ToolbarSpacer(placement: .bottomBar)
                ToolbarItem(placement: .bottomBar) {
                    if let item = PictureStore.saved(picture.key) {
                        ShareLink(item: SharedPicture(data: item.data, name: picture.label), preview: SharePreview(picture.label, image: Image(uiImage: item.image)))
                    }
                }
            }
        }
        .preferredColorScheme(.dark)
    }
}
private struct SharedPicture: Transferable {
    var data: Data
    var name: String
    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .jpeg) { $0.data }.suggestedFileName { $0.name + ".jpg" }
    }
}

/// Pinch, drag and double-tap, the way Photos does it.
private struct ZoomImage: UIViewRepresentable {
    var image: UIImage
    func makeUIView(context: Context) -> Zoomer { Zoomer(image) }
    func updateUIView(_ view: Zoomer, context: Context) {}

    final class Zoomer: UIScrollView, UIScrollViewDelegate {
        private let picture: UIImageView
        private var fitted = CGSize.zero
        init(_ image: UIImage) {
            picture = UIImageView(image: image)
            super.init(frame: .zero)
            picture.contentMode = .scaleAspectFit
            addSubview(picture); delegate = self; maximumZoomScale = 6
            showsVerticalScrollIndicator = false; showsHorizontalScrollIndicator = false; contentInsetAdjustmentBehavior = .never
            let twice = UITapGestureRecognizer(target: self, action: #selector(zoom(_:)))
            twice.numberOfTapsRequired = 2
            addGestureRecognizer(twice)
            isAccessibilityElement = true; accessibilityTraits = .image
        }
        required init?(coder: NSCoder) { nil }
        override func layoutSubviews() {
            super.layoutSubviews()
            if fitted != bounds.size, let size = picture.image?.size, size.width > 0, size.height > 0, bounds.width > 0 {
                fitted = bounds.size; zoomScale = 1
                let scale = min(bounds.width / size.width, bounds.height / size.height)
                picture.frame = CGRect(origin: .zero, size: CGSize(width: size.width * scale, height: size.height * scale))
                contentSize = picture.frame.size
            }
            center()
        }
        func viewForZooming(in scrollView: UIScrollView) -> UIView? { picture }
        func scrollViewDidZoom(_ scrollView: UIScrollView) { center() }
        private func center() {
            picture.center = CGPoint(x: max(contentSize.width, bounds.width) / 2, y: max(contentSize.height, bounds.height) / 2)
        }
        @objc private func zoom(_ tap: UITapGestureRecognizer) {
            guard zoomScale == 1 else { return setZoomScale(1, animated: true) }
            let at = tap.location(in: picture), side = CGSize(width: bounds.width / 3, height: bounds.height / 3)
            self.zoom(to: CGRect(x: at.x - side.width / 2, y: at.y - side.height / 2, width: side.width, height: side.height), animated: true)
        }
    }
}
