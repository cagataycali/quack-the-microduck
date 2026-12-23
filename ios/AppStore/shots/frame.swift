// Puts a screenshot on the brand's green under a caption, in the size App Store Connect wants and without transparency.
//   frame <screenshot.png> <result.png> <width>x<height> <caption, | for a new line> [duck] [finger=x,y …]
// The whole screen is shown, with the bar that holds Stop. `duck` lets the app icon's duck look over the edge.
// `finger` draws where a finger touches, in shares of the screen from its top left.
//   frame <screenshot.png> <result.png> <width> plain      only the screen, smaller, for README and docs
import AppKit

let args = CommandLine.arguments
guard args.count > 4, let shot = NSImage(contentsOfFile: args[1])?.cgImage(forProposedRect: nil, context: nil, hints: nil) else { print("frame <in> <out> <width>x<height> <caption> [duck] [finger=x,y]"); exit(1) }
let form = CGFloat(shot.width) / CGFloat(shot.height), phone = form < 0.55, watch = form > 0.7 && shot.width < 600, plain = args[4] == "plain"
// iPhone Duo, closed and open. The outside is almost square in the corners at its hinge, on the left.
let closed = shot.width == 1398, duo = closed || shot.width == 2007
let wanted = args[3].split(separator: "x").compactMap { Double($0) }, w = CGFloat(wanted[0]), h = plain ? (w / form).rounded() : CGFloat(wanted[1]), space = CGColorSpace(name: CGColorSpace.sRGB)!
let more = args.dropFirst(5), peeks = more.contains("duck")
let fingers = more.filter { $0.hasPrefix("finger=") }.map { $0.dropFirst(7).split(separator: ",").compactMap { Double($0) } }
func color(_ hex: UInt32) -> CGColor {
    CGColor(srgbRed: CGFloat(hex >> 16 & 255) / 255, green: CGFloat(hex >> 8 & 255) / 255, blue: CGFloat(hex & 255) / 255, alpha: 1)
}
func rounded(_ r: CGRect, _ radius: CGFloat) -> CGPath { CGPath(roundedRect: r, cornerWidth: radius, cornerHeight: radius, transform: nil) }
func rounded(_ r: CGRect, left: CGFloat, right: CGFloat) -> CGPath {
    let p = CGMutablePath(), corners = [(CGPoint(x: r.minX, y: r.maxY), left), (CGPoint(x: r.maxX, y: r.maxY), right), (CGPoint(x: r.maxX, y: r.minY), right), (CGPoint(x: r.minX, y: r.minY), left)]
    p.move(to: CGPoint(x: r.minX, y: r.midY))
    for (n, one) in corners.enumerated() { p.addArc(tangent1End: one.0, tangent2End: n == 3 ? CGPoint(x: r.minX, y: r.midY) : corners[n + 1].0, radius: one.1) }
    p.closeSubpath(); return p
}
let c = CGContext(data: nil, width: Int(w), height: Int(h), bitsPerComponent: 8, bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
let ramp = CGGradient(colorsSpace: space, colors: [color(0x3CC683), color(0x007A45)] as CFArray, locations: [0, 1])!
c.drawLinearGradient(ramp, start: CGPoint(x: 0, y: h), end: .zero, options: [])

/// The camera's black spot belongs to the phone, and a screenshot shows it only sometimes.
func island(_ box: CGRect) {
    if closed {
        // Measured in the screenshots that show it: 111 of 1398 pixels across, 1199 from the left and 88 from the top.
        let one = box.width / 1398
        c.setFillColor(CGColor(gray: 0, alpha: 1)); c.fillEllipse(in: CGRect(x: box.minX + 1199 * one, y: box.maxY - (88 + 111) * one, width: 111 * one, height: 111 * one)); return
    }
    let across = box.width * 0.2155, high = box.width * 0.0833
    c.addPath(rounded(CGRect(x: box.midX - across / 2, y: box.maxY - box.width * 0.0318 - high, width: across, height: high), high / 2)); c.setFillColor(CGColor(gray: 0, alpha: 1)); c.fillPath()
}
func save() { try! NSBitmapImageRep(cgImage: c.makeImage()!).representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: args[2])) }
if plain {
    let all = CGRect(x: 0, y: 0, width: w, height: h)
    c.interpolationQuality = .high; c.draw(shot, in: all); if phone || closed { island(all) }
    save(); exit(0)
}

// What kind of thing the screen belongs to decides its rim and corners.
let lines = args[4].split(separator: "|").map(String.init)
let foot = h * 0.028, wide = min(w * (watch ? 0.6 : 0.82), h * (peeks ? 0.775 : 0.8) * form), tall = wide / form
let box = CGRect(x: (w - wide) / 2, y: foot + (watch ? h * 0.05 : 0), width: wide, height: tall)
let corner = wide * (closed ? 59 / 466 : duo ? 55 / 669 : phone ? 0.135 : watch ? 0.23 : 0.035), rim = wide * (phone ? 0.02 : watch ? 0.06 : 0.016)
let hinge = closed ? wide * 8 / 466 : corner

// The caption, as large as fits, in the middle of the room above the screen.
let side = peeks ? min(w * 0.26, h * 0.12) : 0
let room = CGRect(x: w * 0.05, y: box.maxY + rim + side * 0.62, width: w * 0.9, height: h - h * 0.018 - box.maxY - rim - side * 0.62)
var size = w * 0.115
func line(_ text: String) -> NSAttributedString {
    let base = NSFont.systemFont(ofSize: size, weight: .heavy)
    let font = base.fontDescriptor.withDesign(.rounded).flatMap { NSFont(descriptor: $0, size: size) } ?? base
    return NSAttributedString(string: text, attributes: [.font: font, .foregroundColor: NSColor.white])
}
let step: CGFloat = 1.08
while lines.contains(where: { line($0).size().width > room.width }) || size * step * CGFloat(lines.count) > room.height * (phone ? 1 : 0.8) { size *= 0.98 }
NSGraphicsContext.current = NSGraphicsContext(cgContext: c, flipped: false)
let above = room.midY + size * step * CGFloat(lines.count) / 2
for (n, text) in lines.enumerated() {
    let drawn = line(text)
    drawn.draw(at: CGPoint(x: (w - drawn.size().width) / 2, y: above - size * step * CGFloat(n + 1) - size * 0.06))
}
if peeks {
    let folder = URL(fileURLWithPath: #filePath).deletingLastPathComponent().appending(path: "../../Quack/AppIcon.icon/Assets")
    c.interpolationQuality = .none
    for part in ["body", "head", "eye"] {
        guard let image = NSImage(contentsOf: folder.appending(path: part + ".png"))?.cgImage(forProposedRect: nil, context: nil, hints: nil) else { continue }
        c.draw(image, in: CGRect(x: box.midX - side / 2, y: box.maxY + rim - side * 0.34, width: side, height: side))
    }
}
c.saveGState()
c.setShadow(offset: CGSize(width: 0, height: -h * 0.006), blur: w * 0.05, color: CGColor(gray: 0, alpha: 0.35))
c.addPath(rounded(box.insetBy(dx: -rim, dy: -rim), left: hinge + rim, right: corner + rim)); c.setFillColor(color(0x111813)); c.fillPath()
c.restoreGState()
c.addPath(rounded(box, left: hinge, right: corner)); c.clip()
c.interpolationQuality = .high
c.draw(shot, in: box)
if phone || closed { island(box) }
for at in fingers where at.count == 2 {
    let r = min(box.width, box.height * 0.6) * 0.075, dot = CGRect(x: box.minX + at[0] * box.width - r, y: box.maxY - at[1] * box.height - r, width: r * 2, height: r * 2)
    c.setShadow(offset: CGSize(width: 0, height: -4), blur: r * 0.4, color: CGColor(gray: 0, alpha: 0.4))
    c.setFillColor(CGColor(gray: 1, alpha: 0.5)); c.fillEllipse(in: dot)
    c.setShadow(offset: .zero, blur: 0, color: nil)
    c.setStrokeColor(CGColor(gray: 1, alpha: 0.95)); c.setLineWidth(r * 0.09); c.strokeEllipse(in: dot)
}
save()
