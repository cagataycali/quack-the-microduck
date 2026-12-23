import AVFoundation
import PhotosUI
import QuackKit
import SwiftUI
import Vision
import VisionKit

/// Reads the setup code from the QR label on the duck's card, with the camera or from a photo. The picture stays on the phone.
struct SetupScanner: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    let found: (String) -> Void
    @State private var photo: PhotosPickerItem?
    @State private var trouble = ""
    @State private var access = AVCaptureDevice.authorizationStatus(for: .video)

    var body: some View {
        NavigationStack {
            Group {
                if DataScannerViewController.isSupported, access == .authorized {
                    LiveScanner { text in if let code = SetupCode.find(in: text) { found(code) } else { trouble = "That is another QR code. Look for the one on the duck's card." } }
                        .ignoresSafeArea()
                        .overlay {
                            RoundedRectangle(cornerRadius: 28).strokeBorder(.white.opacity(0.9), lineWidth: 3).frame(width: 240, height: 240).accessibilityHidden(true)
                        }
                } else if access == .denied || access == .restricted {
                    ContentUnavailableView {
                        Label("No camera access", systemImage: "video.slash")
                    } description: { Text("Allow the camera in Settings, or choose a photo of the card.") } actions: {
                        Button("Open Settings") { URL(string: UIApplication.openSettingsURLString).map { openURL($0) } }
                    }
                } else if !DataScannerViewController.isSupported {
                    ContentUnavailableView("Choose a photo", systemImage: "qrcode", description: Text("This device cannot scan live. Take a close photo of the card and choose it below."))
                } else { ProgressView() }
            }
            .safeAreaInset(edge: .bottom) {
                VStack(spacing: 12) {
                    if !trouble.isEmpty { Text(trouble).font(.subheadline).multilineTextAlignment(.center).padding(12).glassEffect(.regular, in: .rect(cornerRadius: 16)) }
                    PhotosPicker(selection: $photo, matching: .images) { Label("Choose a photo", systemImage: "photo").font(.headline).frame(minHeight: 34).padding(.horizontal, 12) }
                        .buttonStyle(.glass)
                }
                .padding(20)
            }
            .navigationTitle("Setup code")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel", systemImage: "xmark") { dismiss() } } }
        }
        .task {
            if access == .notDetermined { _ = await AVCaptureDevice.requestAccess(for: .video); access = AVCaptureDevice.authorizationStatus(for: .video) }
        }
        .onChange(of: photo) { _, item in if let item { Task { await read(item) } } }
    }
    private func read(_ item: PhotosPickerItem) async {
        trouble = ""
        defer { photo = nil }
        guard let data = try? await item.loadTransferable(type: Data.self) else { trouble = "That photo could not be opened."; return }
        let request = DetectBarcodesRequest()
        let codes = (try? await request.perform(on: data)) ?? []
        if let code = codes.lazy.compactMap({ $0.payloadString.flatMap(SetupCode.find) }).first { found(code) } else { trouble = "No setup code found. Try a closer photo." }
    }
}

private struct LiveScanner: UIViewControllerRepresentable {
    let read: (String) -> Void
    func makeUIViewController(context: Context) -> DataScannerViewController {
        let scanner = DataScannerViewController(recognizedDataTypes: [.barcode(symbologies: [.qr])], isHighlightingEnabled: true)
        scanner.delegate = context.coordinator
        try? scanner.startScanning()
        return scanner
    }
    func updateUIViewController(_ scanner: DataScannerViewController, context: Context) { if !scanner.isScanning { try? scanner.startScanning() } }
    static func dismantleUIViewController(_ scanner: DataScannerViewController, coordinator: Reader) { scanner.stopScanning() }
    func makeCoordinator() -> Reader { Reader(read: read) }
    final class Reader: NSObject, DataScannerViewControllerDelegate {
        let read: (String) -> Void
        init(read: @escaping (String) -> Void) { self.read = read }
        func dataScanner(_ scanner: DataScannerViewController, didAdd items: [RecognizedItem], allItems: [RecognizedItem]) {
            for case .barcode(let code) in items { if let text = code.payloadStringValue { read(text) } }
        }
    }
}
