import Foundation
import ImageIO
import QuackKit
import SwiftUI

/// The last camera picture of each duck, in the App Group, for snippets and for the camera widget.
enum Album {
    private static func file(_ duck: String) -> URL? {
        FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: Vault.group)?
            .appending(path: "last-\(duck.filter { $0.isLetter || $0.isNumber || $0 == "-" }).jpg")
    }
    static func save(_ picture: Data, of duck: String) {
        guard let file = file(duck) else { return }
        try? picture.write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }
    static func date(of duck: String) -> Date? {
        guard let file = file(duck) else { return nil }
        return (try? FileManager.default.attributesOfItem(atPath: file.path(percentEncoded: false)))?[.modificationDate] as? Date
    }
    /// Decoded small: a widget with a larger picture than its own pixels is refused by the system.
    static func image(of duck: String, side: Int = 900) -> Image? {
        guard let file = file(duck), let source = CGImageSourceCreateWithURL(file as CFURL, nil) else { return nil }
        let options = [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceThumbnailMaxPixelSize: side,
                       kCGImageSourceCreateThumbnailWithTransform: true] as CFDictionary
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options).map { Image(decorative: $0, scale: 1) }
    }
    static func clear() {
        guard let folder = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: Vault.group),
              let files = try? FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil) else { return }
        for file in files where file.lastPathComponent.hasPrefix("last-") { try? FileManager.default.removeItem(at: file) }
    }
}
