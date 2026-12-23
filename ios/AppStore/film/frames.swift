// Contact sheets of a film, to look it over: frames <film.mp4> <folder> [every how many seconds]. Eight pictures on a sheet, each with its second.
import AppKit
import AVFoundation

let args = CommandLine.arguments, asset = AVURLAsset(url: URL(filePath: args[1])), every = args.count > 3 ? Double(args[3])! : 1
let name = URL(filePath: args[1]).deletingPathExtension().lastPathComponent, folder = URL(filePath: args[2])
let long = try await asset.load(.duration).seconds, maker = AVAssetImageGenerator(asset: asset)
maker.requestedTimeToleranceBefore = .zero; maker.requestedTimeToleranceAfter = .zero
var pictures: [(CGImage, Double)] = []
for t in stride(from: every / 2, to: long, by: every) { if let image = try? await maker.image(at: CMTime(seconds: t, preferredTimescale: 600)).image { pictures.append((image, t)) } }
for (n, from) in stride(from: 0, to: pictures.count, by: 8).enumerated() {
    let some = pictures[from..<min(from + 8, pictures.count)], first = some.first!.0, upright = first.height > first.width
    let columns = upright ? 8 : 3, h: CGFloat = upright ? 560 : 360, w = h * CGFloat(first.width) / CGFloat(first.height), rows = (some.count + columns - 1) / columns
    let c = CGContext(data: nil, width: Int((w + 6) * CGFloat(min(columns, some.count))), height: Int((h + 6) * CGFloat(rows)), bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
    c.interpolationQuality = .high
    NSGraphicsContext.current = NSGraphicsContext(cgContext: c, flipped: false)
    for (i, one) in some.enumerated() {
        let at = CGPoint(x: CGFloat(i % columns) * (w + 6), y: CGFloat(rows - 1 - i / columns) * (h + 6))
        c.draw(one.0, in: CGRect(origin: at, size: CGSize(width: w, height: h)))
        NSAttributedString(string: String(format: " %.1f ", one.1), attributes: [.font: NSFont.monospacedSystemFont(ofSize: 15, weight: .bold), .foregroundColor: NSColor.white, .backgroundColor: NSColor.black]).draw(at: at)
    }
    let file = folder.appending(path: "\(name)-\(n + 1).jpg")
    try NSBitmapImageRep(cgImage: c.makeImage()!).representation(using: .jpeg, properties: [.compressionFactor: 0.8])!.write(to: file)
    print(file.path)
}
