import CoreVideo
import QuackKit
import UIKit

/// Turns camera pictures into video pictures, for the floating window and for clips. Used away from the main thread.
struct VideoPainter {
    private var pool: CVPixelBufferPool?
    private(set) var width = 640, height = 480

    /// `words` lie over a grey and dark picture: an old one must never pass for a live one.
    mutating func paint(_ frame: VideoFrame?, words: String = "") -> CVPixelBuffer? {
        if let image = frame?.image {
            // Video wants even sides.
            let wide = min(1280, image.width) & ~1, high = max(2, Int(Double(wide) / (frame?.aspect ?? 1)) & ~1)
            if (wide, high) != (width, height) { (width, height) = (wide, high); pool = nil }
        }
        if pool == nil {
            CVPixelBufferPoolCreate(nil, nil, [kCVPixelBufferPixelFormatTypeKey: kCVPixelFormatType_32BGRA, kCVPixelBufferWidthKey: width, kCVPixelBufferHeightKey: height,
                                               kCVPixelBufferIOSurfacePropertiesKey: [:] as CFDictionary] as CFDictionary, &pool)
        }
        var made: CVPixelBuffer?
        guard let pool, CVPixelBufferPoolCreatePixelBuffer(nil, pool, &made) == kCVReturnSuccess, let picture = made else { return nil }
        CVPixelBufferLockBaseAddress(picture, []); defer { CVPixelBufferUnlockBaseAddress(picture, []) }
        guard let c = CGContext(data: CVPixelBufferGetBaseAddress(picture), width: width, height: height, bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(picture),
                                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue) else { return nil }
        let all = CGRect(x: 0, y: 0, width: width, height: height)
        c.setFillColor(CGColor(red: 0.06, green: 0.075, blue: 0.07, alpha: 1)); c.fill(all)
        if let frame { c.draw(frame.image, in: all) }
        guard !words.isEmpty else { return picture }
        c.setBlendMode(.saturation); c.setFillColor(CGColor(gray: 0.5, alpha: 0.9)); c.fill(all)
        c.setBlendMode(.normal); c.setFillColor(CGColor(gray: 0, alpha: 0.55)); c.fill(all)
        UIGraphicsPushContext(c); defer { UIGraphicsPopContext() }
        c.translateBy(x: 0, y: CGFloat(height)); c.scaleBy(x: 1, y: -1)
        let text = NSAttributedString(string: words, attributes: [.font: UIFont.systemFont(ofSize: CGFloat(height) * 0.085, weight: .semibold), .foregroundColor: UIColor.white])
        let room = text.size()
        text.draw(at: CGPoint(x: (CGFloat(width) - room.width) / 2, y: (CGFloat(height) - room.height) / 2))
        return picture
    }
}
