import QuackKit
import SwiftUI

/// The pictures it keeps. They stay on the robot until somebody deletes them there.
struct PhotosPage: View {
    let care: Care
    @State private var open: CarePhoto?
    @State private var trouble: String?
    var body: some View {
        let photos = care.desk.last(care.id, "photo.list").map { CarePhoto.list($0.json) }
        ScrollView {
            VStack(spacing: 16) {
                if let trouble {
                    VStack(spacing: 10) { Text(trouble).multilineTextAlignment(.center); Button("Try again") { Task { await look() } }.buttonStyle(.bordered).tint(Theme.green) }
                        .padding(16).frame(maxWidth: .infinity).background(Theme.paper, in: .rect(cornerRadius: Theme.radius))
                }
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 12)], spacing: 12) {
                    ForEach(photos ?? []) { photo in
                        Button { open = photo } label: { PhotoTile(care: care, photo: photo) }.buttonStyle(.plain)
                            .accessibilityLabel("Photo from \(photo.date.formatted(date: .long, time: .shortened))")
                    }
                }
                if photos == nil, trouble == nil { ProgressView("Asking \(care.name)…").padding(.top, 80) }
                if photos?.isEmpty == true { ContentUnavailableView("No photos", systemImage: "photo.on.rectangle.angled", description: Text("Take a photo from Play: the duck poses, and the picture is kept on the robot.")).padding(.top, 40) }
                NearNote(care: care).font(.footnote).foregroundStyle(Theme.sub).multilineTextAlignment(.center)
            }
            .padding(16)
        }
        .background(Theme.stage)
        .refreshable { await look() }
        .task { await look() }
        .navigationTitle(CareTopic.photos.title).navigationBarTitleDisplayMode(.inline)
        .navigationDestination(item: $open) { PhotoPage(care: care, photo: $0) }
    }
    private func look() async {
        do { _ = try await care.ask("photo.list"); trouble = nil } catch is CancellationError {} catch { trouble = error.localizedDescription }
    }
}

/// Small pictures already fetched, so scrolling and coming back do not ask the robot again.
@MainActor private enum PhotoShelf {
    static let small = NSCache<NSString, UIImage>()
}

private struct PhotoTile: View {
    let care: Care
    let photo: CarePhoto
    @State private var picture: UIImage?
    @State private var missing = false
    var body: some View {
        Color.clear.aspectRatio(4 / 3, contentMode: .fit)
            .overlay {
                if let picture { Image(uiImage: picture).resizable().scaledToFill() }
                else if missing { Image(systemName: "photo.badge.exclamationmark").foregroundStyle(Theme.sub) }
                else if care.isBluetooth { Image(systemName: "photo").font(.title2).foregroundStyle(Theme.sub) }
                else { ProgressView() }
            }
            .overlay(alignment: .bottomLeading) {
                Text(photo.date, format: .dateTime.day().month().hour().minute()).font(.caption.weight(.medium)).padding(.horizontal, 8).padding(.vertical, 4).background(.regularMaterial, in: .capsule).padding(8)
            }
            .background(Theme.paper).clipShape(.rect(cornerRadius: Theme.radius)).contentShape(.rect)
            .task {
                let key = "\(care.id) \(photo.id)" as NSString
                picture = PhotoShelf.small.object(forKey: key)
                // Bluetooth carries one small picture in many seconds: only the ones somebody opens.
                guard picture == nil, !care.isBluetooth else { return }
                guard let data = try? await care.desk.flock.api.photo(care.id, photo.id, small: true), let image = await UIImage(data: data)?.byPreparingForDisplay() else { missing = !Task.isCancelled; return }
                PhotoShelf.small.setObject(image, forKey: key); picture = image
            }
    }
}

/// One picture: the small one at once, then the full one.
private struct PhotoPage: View {
    let care: Care
    let photo: CarePhoto
    @State private var picture: UIImage?
    @State private var file: URL?
    @State private var trouble: String?
    @State private var round = 0
    @State private var sure: Sure?
    @State private var zoom = 1.0
    @GestureState private var pinch = 1.0
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        ScrollView([.horizontal, .vertical]) {
            Group {
                if let picture { Image(uiImage: picture).resizable().scaledToFit().accessibilityLabel("Photo from \(photo.date.formatted(date: .long, time: .shortened))") }
                else { Color.clear.overlay { if trouble == nil { ProgressView() } } }
            }
            .containerRelativeFrame([.horizontal, .vertical]) { side, _ in side * min(max(zoom * pinch, 1), 5) }
        }
        .scrollIndicators(.hidden)
        .gesture(MagnifyGesture().updating($pinch) { value, now, _ in now = value.magnification }.onEnded { zoom = min(max(zoom * $0.magnification, 1), 5) })
        .onTapGesture(count: 2) { withAnimation(.smooth) { zoom = zoom > 1 ? 1 : 2.5 } }
        .background(Theme.stage)
        .safeAreaInset(edge: .bottom) {
            VStack(spacing: 6) {
                if let trouble { Text(trouble).multilineTextAlignment(.center); Button("Try again") { round += 1 } }
                else if file == nil { Label(care.isBluetooth ? "Loading the full picture. Over Bluetooth this takes a while." : "Loading the full picture…", systemImage: "arrow.down.circle") }
                else { Text("\(photo.date.formatted(date: .long, time: .shortened)) · \(CareWords.size(photo.bytes))") }
            }
            .font(.footnote).foregroundStyle(Theme.sub).padding(12)
        }
        .navigationTitle("Photo").navigationBarTitleDisplayMode(.inline)
        .toolbar {
            if let file { ToolbarItem(placement: .topBarTrailing) { ShareLink(item: file, preview: SharePreview("Photo by \(care.name)", image: Image(uiImage: picture ?? UIImage()))) } }
            ToolbarItem(placement: .topBarTrailing) { Button("Delete", systemImage: "trash", role: .destructive) { delete() } }
        }
        .sure($sure)
        .task(id: round) { await load() }
    }
    private func load() async {
        trouble = nil
        let api = care.desk.flock.api, key = "\(care.id) \(photo.id)" as NSString
        picture = picture ?? PhotoShelf.small.object(forKey: key)
        do {
            if picture == nil, let small = UIImage(data: try await api.photo(care.id, photo.id, small: true)) { picture = small; PhotoShelf.small.setObject(small, forKey: key) }
            let full = try await api.photo(care.id, photo.id, small: false)
            guard let image = await UIImage(data: full)?.byPreparingForDisplay() else { throw QuackError.refused("The robot sent a picture that cannot be opened.") }
            let name = photo.id.replacingOccurrences(of: "/", with: "-")
            let url = FileManager.default.temporaryDirectory.appending(path: name.hasSuffix(".jpg") ? name : name + ".jpg")
            try full.write(to: url, options: .completeFileProtection)
            picture = image; file = url
        } catch is CancellationError {} catch { trouble = error.localizedDescription }
    }
    private func delete() {
        sure = Sure(symbol: "trash.fill", title: "Delete this photo?", text: "It is deleted from the robot and cannot be brought back.", button: "Delete") {
            care.run("Deleting", on: .photos) {
                _ = try await care.ask("photo.delete", ["name": .string(photo.id)])
                _ = try? await care.ask("photo.list")
                return "The photo is deleted"
            }
            dismiss()
        }
    }
}
