// Draws the app icons from the pixel duck in Shared/Theme/PixelDuck.swift, and a sheet to judge them at real sizes.
//   swift AppStore/icon/make.swift [preview.png]
import AppKit

let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
let source = try! String(contentsOf: root.appending(path: "Shared/Theme/PixelDuck.swift"), encoding: .utf8)
/// The quoted rows after a marker comment, up to the end of that list.
func rows(_ marker: String) -> [[Character]] {
    let part = source.components(separatedBy: "    // \(marker)\n")[1].components(separatedBy: "\n    ]")[0]
    return part.split(separator: "\n").compactMap { line in
        let bits = line.split(separator: "\"", omittingEmptySubsequences: false)
        return bits.count == 3 ? Array(bits[1]) : nil
    }
}
var duck = Array(rows("head").dropLast()) + rows("body")
for (y, row) in rows("jaw").enumerated() { for (x, ink) in row.enumerated() where ink != "." { duck[12 + y][x] = ink } }

let space = CGColorSpace(name: CGColorSpace.sRGB)!
func color(_ hex: UInt32) -> CGColor {
    CGColor(srgbRed: CGFloat(hex >> 16 & 255) / 255, green: CGFloat(hex >> 8 & 255) / 255, blue: CGFloat(hex & 255) / 255, alpha: 1)
}
typealias Inks = [Character: UInt32]
let colours: Inks = ["o": 0x1B1D2B, "w": 0xFFFAF0, "s": 0xF2E3C3, "v": 0x25272B, "g": 0x33353A, "p": 0x121415, "x": 0xFFFFFF,
                     "l": 0xFFC24D, "a": 0xFF9A0F, "d": 0xD46A00]
// The system lays its tint over these greys.
let greys: Inks = ["o": 0x000000, "w": 0xFFFFFF, "s": 0xC4C4C4, "v": 0x222222, "g": 0x2E2E2E, "p": 0x000000, "x": 0xFFFFFF,
                   "l": 0xDDDDDD, "a": 0xA8A8A8, "d": 0x7A7A7A]

struct Icon {
    var inks = colours
    /// Top and bottom of the background; nil leaves it clear (only for layers).
    var sky: (UInt32, UInt32)?
    /// Icon Composer's round canvas is 1088 squares wide, all others are 1024.
    var size = 1024, cell = 34, top = 92
    /// Which squares belong to this layer: row, column and ink.
    var only: (Int, Int, Character) -> Bool = { _, _, _ in true }

    func draw() -> CGImage {
        let info = sky == nil ? CGImageAlphaInfo.premultipliedLast : .noneSkipLast
        let c = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0, space: space, bitmapInfo: info.rawValue)!
        c.translateBy(x: 0, y: CGFloat(size)); c.scaleBy(x: 1, y: -1)
        if let sky {
            let ramp = CGGradient(colorsSpace: space, colors: [color(sky.0), color(sky.1)] as CFArray, locations: [0, 1])!
            c.drawLinearGradient(ramp, start: .zero, end: CGPoint(x: 0, y: size), options: [])
        }
        c.setShouldAntialias(false)
        let left = (size - cell * 27) / 2
        for y in 0..<(size - top) / cell + 1 {
            for (x, ink) in duck[min(y, duck.count - 1)].enumerated() {
                guard let hex = inks[ink], only(y, x, ink) else { continue }
                c.setFillColor(color(hex))
                c.fill(CGRect(x: left + x * cell, y: top + y * cell, width: cell, height: cell))
            }
        }
        return c.makeImage()!
    }
}
func write(_ image: CGImage, _ path: String) {
    let url = path.hasPrefix("/") ? URL(fileURLWithPath: path) : root.appending(path: path)
    try! FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
    try! NSBitmapImageRep(cgImage: image).representation(using: .png, properties: [:])!.write(to: url)
}

let light = Icon(sky: (0x3CC683, 0x007A45))
let dark = Icon(sky: (0x24382D, 0x0C130F))
let tinted = Icon(inks: greys, sky: (0x1C1C1C, 0x000000))
// A round icon cuts the corners, so the duck stands lower and smaller.
let watch = Icon(sky: (0x3CC683, 0x007A45), cell: 32, top: 150)
// Flat pictures for a website or a press page. The app itself uses the layers below.
write(light.draw(), "AppStore/icon/icon-1024.png")
write(dark.draw(), "AppStore/icon/icon-1024-dark.png")

// Layers for Icon Composer: the system adds depth and light, and makes its own dark, tinted and clear looks.
func isEye(_ y: Int, _ x: Int, _ ink: Character) -> Bool { (5...11).contains(y) && (16...22).contains(x) && "ladpx".contains(ink) }
func layers(_ icon: Icon, _ folder: String) {
    var part = icon
    part.sky = nil
    part.only = { y, _, _ in y > 15 }
    write(part.draw(), folder + "/Assets/body.png")
    part.only = { y, x, ink in y < 16 && !isEye(y, x, ink) }
    write(part.draw(), folder + "/Assets/head.png")
    part.only = isEye
    write(part.draw(), folder + "/Assets/eye.png")
}
layers(light, "Quack/AppIcon.icon")
layers(Icon(size: 1088, cell: 34, top: 160), "QuackWatch/AppIcon.icon")

if CommandLine.arguments.count > 1 {
    let sizes: [CGFloat] = [180, 120, 87, 60, 40, 29]
    let sheet = CGContext(data: nil, width: 660, height: 860, bitsPerComponent: 8, bytesPerRow: 0, space: space, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    sheet.setFillColor(color(0x8AA0B5)); sheet.fill(CGRect(x: 0, y: 0, width: 660, height: 860))
    for (n, image) in [light, dark, tinted, watch].map({ $0.draw() }).enumerated() {
        var x: CGFloat = 20
        for s in sizes {
            let box = CGRect(x: x, y: 860 - CGFloat(n) * 210 - 110 - s / 2, width: s, height: s)
            sheet.saveGState()
            let corner = n == 3 ? s / 2 : s * 0.225
            sheet.addPath(CGPath(roundedRect: box, cornerWidth: corner, cornerHeight: corner, transform: nil)); sheet.clip()
            sheet.interpolationQuality = .high
            sheet.draw(image, in: box)
            sheet.restoreGState()
            x += s + 18
        }
    }
    write(sheet.makeImage()!, CommandLine.arguments[1])
}
