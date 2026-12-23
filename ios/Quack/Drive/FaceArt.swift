import SwiftUI

/// The dashboard's small drawings of the duck's face. They are only pictures: an expression without one gets the plain face.
struct FaceArt: View {
    var name: String
    private enum Eye { case plain, happy, closed, sad, angry }
    private struct Look { var eye = Eye.plain; var open = false; var tilt = 0.0; var glance = false; var lively = false; var tear = false; var shakes = false }
    private static let looks: [String: Look] = [
        "curious": .init(tilt: -13, glance: true), "defiant": .init(eye: .angry, tilt: -13), "angry": .init(eye: .angry, open: true),
        "sad": .init(eye: .sad, tilt: 11, tear: true), "devastated": .init(eye: .sad, open: true, tilt: 11, tear: true), "mock": .init(open: true, tilt: 11),
        "excited": .init(eye: .happy, open: true, lively: true), "laugh": .init(eye: .happy, open: true), "yes": .init(eye: .happy), "yes_fast": .init(eye: .happy, lively: true),
        "no": .init(eye: .closed, shakes: true), "impatient": .init(eye: .closed, lively: true), "mmh": .init(eye: .closed),
    ]
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let look = Self.looks[name] ?? Look(), shell = Color(hex: 0xFFEFD0), ink = Color(hex: 0x2A2622), line = scheme == .dark ? Color(hex: 0xF1F6F1) : ink
        Canvas { c, size in
            let k = min(size.width / 42, size.height / 35)
            c.translateBy(x: (size.width - 42 * k) / 2, y: (size.height - 35 * k) / 2); c.scaleBy(x: k, y: k)
            let thin = StrokeStyle(lineWidth: 1.65, lineCap: .round, lineJoin: .round)
            func path(_ make: (inout Path) -> Void) -> Path { Path(make) }
            func p(_ x: Double, _ y: Double) -> CGPoint { CGPoint(x: x, y: y) }
            var f = c
            f.translateBy(x: 21, y: 18); f.rotate(by: .degrees(look.tilt)); f.translateBy(x: -21, y: -18)
            func shape(_ path: Path, _ fill: Color) { f.fill(path, with: .color(fill)); f.stroke(path, with: .color(ink), style: thin) }
            shape(path { $0.move(to: p(5, 20)); $0.addLine(to: p(5, 18)); $0.addCurve(to: p(19, 5), control1: p(5, 9), control2: p(10, 5)); $0.addLine(to: p(23, 5))
                $0.addCurve(to: p(37, 18), control1: p(32, 5), control2: p(37, 9)); $0.addLine(to: p(37, 20)); $0.closeSubpath() }, shell)
            shape(path { $0.move(to: p(10, 20)); $0.addCurve(to: p(21, 8), control1: p(10, 12), control2: p(14, 8)); $0.addCurve(to: p(32, 20), control1: p(28, 8), control2: p(32, 12)); $0.closeSubpath() }, Color(hex: 0x404348))
            f.fill(Path(ellipseIn: CGRect(x: 15.6, y: 9, width: 10.8, height: 10.8)), with: .color(Color(hex: 0xFFB31C)))
            func stroke(_ path: Path) { f.stroke(path, with: .color(ink), style: thin) }
            switch look.eye {
            case .happy: stroke(path { $0.move(to: p(18, 15)); $0.addQuadCurve(to: p(24, 15), control: p(21, 9)) })
            case .closed: stroke(path { $0.move(to: p(18, 14.5)); $0.addLine(to: p(24, 14.5)) })
            case .sad: stroke(path { $0.move(to: p(18, 13)); $0.addQuadCurve(to: p(24, 13), control: p(21, 18)) })
            case .angry: stroke(path { $0.move(to: p(18, 12)); $0.addLine(to: p(23, 15)); $0.addLine(to: p(18, 17)) })
            case .plain:
                f.fill(Path(ellipseIn: CGRect(x: (look.glance ? 22.4 : 21) - 3.4, y: 11, width: 6.8, height: 6.8)), with: .color(Color(hex: 0x121518)))
                f.fill(Path(ellipseIn: CGRect(x: 21.35, y: 11.85, width: 2.3, height: 2.3)), with: .color(.white))
            }
            if look.open { shape(path { $0.addLines([p(6, 20), p(36, 20), p(34, 27), p(8, 27)]); $0.closeSubpath() }, Color(hex: 0x4B2B1A)) }
            shape(path { $0.addLines([p(4, 20), p(38, 20), p(38, 23), p(4, 23)]); $0.closeSubpath() }, Color(hex: 0xFFA51B))
            shape(path { $0.addLines(look.open ? [p(6, 27), p(36, 27), p(33, 30), p(9, 30)] : [p(5, 23), p(37, 23), p(34, 27), p(8, 27)]); $0.closeSubpath() }, Color(hex: 0xFF9624))
            if look.glance {
                c.stroke(path { $0.move(to: p(34, 5)); $0.addQuadCurve(to: p(38, 3), control: p(35, 1)); $0.addQuadCurve(to: p(37, 8), control: p(41, 5)); $0.addLine(to: p(37, 9)); $0.move(to: p(37, 12)); $0.addLine(to: p(37.01, 12)) },
                         with: .color(line), style: .init(lineWidth: 1.9, lineCap: .round))
            }
            if look.lively {
                c.stroke(path { for (a, b) in [(p(4, 10), p(1, 8)), (p(7, 7), p(5, 3)), (p(38, 10), p(41, 8)), (p(35, 7), p(37, 3))] { $0.move(to: a); $0.addLine(to: b) } },
                         with: .color(Color(hex: 0xEC9800)), style: .init(lineWidth: 2, lineCap: .round))
            }
            if look.tear { c.fill(path { $0.move(to: p(36, 17)); $0.addCurve(to: p(37, 21), control1: p(28, 25), control2: p(37, 26)); $0.closeSubpath() }, with: .color(Color(hex: 0x57AFEA))) }
            if look.shakes {
                c.stroke(path { $0.move(to: p(3, 11)); $0.addQuadCurve(to: p(2, 20), control: p(-1, 17)); $0.move(to: p(39, 11)); $0.addQuadCurve(to: p(40, 20), control: p(43, 17)) },
                         with: .color(line), style: .init(lineWidth: 1.6, lineCap: .round))
            }
        }
        .accessibilityHidden(true)
    }
}
