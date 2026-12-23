import QuackKit
import SwiftUI

/// Draws a decoded picture straight into a layer, so a new one costs no layout and no redraw of what is around it.
struct CameraPicture: UIViewRepresentable {
    var image: CGImage?
    /// Fills its frame and is stretched softly: for the tiny picture around the real one.
    var soft = false
    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.isUserInteractionEnabled = false
        view.clipsToBounds = true
        view.layer.contentsGravity = soft ? .resizeAspectFill : .resize
        view.layer.magnificationFilter = .linear
        return view
    }
    func updateUIView(_ view: UIView, context: Context) { view.layer.contents = image }
}

/// Where a picture goes in a view. It fills the view when that hides little of it; otherwise all of it stays visible.
enum CameraPlace {
    static func rect(aspect: Double, in size: CGSize, insets: EdgeInsets) -> CGRect {
        let full = CGRect(origin: .zero, size: size)
        let room = CGRect(x: insets.leading, y: insets.top, width: max(1, size.width - insets.leading - insets.trailing),
                          height: max(1, size.height - insets.top - insets.bottom))
        guard aspect > 0, size.width > 0, size.height > 0 else { return full }
        let shape = size.width / size.height
        if 1 - min(shape / aspect, aspect / shape) < 0.27 {
            let scale = max(size.width / aspect, size.height)
            return CGRect(x: (size.width - scale * aspect) / 2, y: (size.height - scale) / 2, width: scale * aspect, height: scale)
        }
        let height = min(room.width / aspect, room.height)
        return CGRect(x: room.midX - height * aspect / 2, y: room.minY + (room.height - height) / 2, width: height * aspect, height: height)
    }
}

/// Frames around what the duck recognises, and marks on the ball or the dot it plays with.
struct CameraSights: View {
    var duck: Duck
    var body: some View {
        GeometryReader { geo in
            let w = geo.size.width, h = geo.size.height
            ForEach(Array(duck.sees.enumerated()), id: \.offset) { _, seen in
                if seen.box.count == 4 {
                    let box = CGRect(x: seen.box[0] * w, y: seen.box[1] * h, width: max(0, seen.box[2] - seen.box[0]) * w, height: max(0, seen.box[3] - seen.box[1]) * h)
                    RoundedRectangle(cornerRadius: 8).stroke(Theme.amber, lineWidth: 2)
                        .shadow(color: .black.opacity(0.5), radius: 1)
                        .overlay(alignment: .topLeading) {
                            // Too small a picture for words: the frames alone still help.
                            if w > 220 {
                                Text("\(seen.label.titled) \(Int(near: seen.score * 100))%")
                                    .font(.caption2.weight(.semibold)).monospacedDigit().foregroundStyle(.black).lineLimit(1).fixedSize()
                                    .padding(.horizontal, 6).padding(.vertical, 2)
                                    .background(Theme.amber, in: .rect(cornerRadius: 6))
                                    // Over a small thing the words stand above it instead of hiding it.
                                    .padding(4).offset(y: box.width < 130 || box.height < 40 ? (box.minY > 26 ? -26 : box.height) : 0)
                            }
                        }
                        .frame(width: box.width, height: box.height)
                        .position(x: box.midX, y: box.midY)
                }
            }
            mark(duck.play["ball"], radius: duck.play["ball"]["r"].double ?? 0.03, color: Color(hex: 0xD79BFF), in: geo.size)
            mark(duck.play["laser"], radius: 0.015, color: Color(hex: 0xFF5A4E), in: geo.size)
        }
        .animation(.linear(duration: 0.12), value: duck.sees)
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
    @ViewBuilder private func mark(_ thing: JSON, radius: Double, color: Color, in size: CGSize) -> some View {
        if let x = thing["at"][0].double, let y = thing["at"][1].double {
            Circle().stroke(color, lineWidth: 2.5).frame(width: radius * 2 * size.width, height: radius * 2 * size.width)
                .position(x: x * size.width, y: y * size.height)
        }
    }
}
