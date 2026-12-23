import AVKit
import SwiftUI

/// The system's list of speakers and headphones. Invisible: it lies over a button of the app's own look and takes its taps.
struct RoutePicker: UIViewRepresentable {
    func makeUIView(context: Context) -> AVRoutePickerView {
        let view = AVRoutePickerView()
        view.tintColor = .clear; view.activeTintColor = .clear
        view.prioritizesVideoDevices = false
        return view
    }
    func updateUIView(_ view: AVRoutePickerView, context: Context) {}
}
