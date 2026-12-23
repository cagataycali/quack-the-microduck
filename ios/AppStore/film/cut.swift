// Cuts takes from scripts/film.sh into a finished film: scenes, captions, touches, sound and a poster.
//   cut <film.json> <folder with takes> <result.mp4>
// The film names moments in its takes by the marks that were written down while filming ("drive+0.4"), so it still fits
// after everything was filmed again. AppStore/film/README.md explains the file. Built and called by scripts/cut.sh.
import AppKit
import AVFoundation
import VideoToolbox

struct Film: Decodable {
    /// Pixels. `full`: the screen fills the film, as the App Store wants its previews. Otherwise devices stand on the brand's green.
    var size: [Int]
    var full: Bool?
    /// Draws the camera's black spot also when the screen fills the film. The App Store does not want it, the docs do.
    var island: Bool?
    /// The end fades into the first picture, for films that play again and again.
    var loop: Bool?
    var bits: Int
    /// Where the poster is taken, in seconds.
    var poster: Double?
    /// False leaves the sound track out; the App Store wants one.
    var sound: Bool?
    /// Said to people who cannot see the film. With it the docs' JSON file is written too.
    var about: String?
    var scenes: [Scene]
}
struct Scene: Decodable {
    /// "iphone/drive". Without one the scene is a title: only its words.
    var take: String?
    var from: String?, to: String?
    /// A picture instead of a take, shown for `long` seconds.
    var picture: String?
    var long: Double?
    var speed: Double?
    var title: String?, text: String?
    /// False hides where the finger is.
    var touch: Bool?
    /// Where the words are when the screen fills the film: "top", "middle", "bottom", or the share of its height from below.
    var place: String?
    /// A second screen beside the first one.
    var beside: String?, besideFrom: String?
    /// Parts of the picture that are cut away, in shares: left, top, right, bottom.
    var crop: [Double]?
    /// Sounds of the app at their moments: ["chirp", "sound+0.1"].
    var sounds: [[String]]?
    /// True shows it without a cross-fade.
    var cut: Bool?
}
struct Notes: Decodable {
    struct Note: Decodable { var mark: String?, at: Double?, finger: [[Double]]? }
    var wide: Double, tall: Double, notes: [Note]
}

func stop(_ why: String) -> Never { print(why); exit(1) }
let args = CommandLine.arguments
guard args.count == 4 else { stop("cut <film.json> <takes> <result.mp4>") }
let takes = URL(filePath: args[2]), result = URL(filePath: args[3])
let film: Film
do { film = try JSONDecoder().decode(Film.self, from: Data(contentsOf: URL(filePath: args[1]))) } catch { stop("\(args[1]): \(error)") }
let fps = 30.0, W = CGFloat(film.size[0]), H = CGFloat(film.size[1]), full = film.full ?? false
/// An upright film that is not full: the words stand above the device.
let upright = !full && H > W
let sRGB = CGColorSpace(name: CGColorSpace.sRGB)!
func color(_ hex: UInt32, _ alpha: CGFloat = 1) -> CGColor {
    CGColor(srgbRed: CGFloat(hex >> 16 & 255) / 255, green: CGFloat(hex >> 8 & 255) / 255, blue: CGFloat(hex & 255) / 255, alpha: alpha)
}
func canvas(_ w: CGFloat, _ h: CGFloat, clear: Bool = false) -> CGContext {
    CGContext(data: nil, width: Int(w), height: Int(h), bitsPerComponent: 8, bytesPerRow: 0, space: sRGB, bitmapInfo: (clear ? CGImageAlphaInfo.premultipliedLast : .noneSkipLast).rawValue)!
}
func rounded(_ r: CGRect, _ radius: CGFloat) -> CGPath { CGPath(roundedRect: r, cornerWidth: min(radius, r.width / 2, r.height / 2), cornerHeight: min(radius, r.width / 2, r.height / 2), transform: nil) }

// MARK: Takes

/// One recording, read from its beginning. A recording has a picture only when something changed, so the last one stays.
final class Take {
    let start: Double, long: Double, notes: Notes
    private let reader: AVAssetReader, output: AVAssetReaderTrackOutput
    private var next: (image: CVPixelBuffer, at: Double)?
    private(set) var now: CGImage?
    private var at = -1.0

    init(_ name: String) async throws {
        let file = takes.appending(path: name + ".mov"), asset = AVURLAsset(url: file)
        guard let track = try await asset.loadTracks(withMediaType: .video).first else { stop("No picture in \(file.path)") }
        long = try await asset.load(.duration).seconds
        notes = try JSONDecoder().decode(Notes.self, from: Data(contentsOf: takes.appending(path: name + ".notes.json")))
        start = Double(try String(contentsOf: takes.appending(path: name + ".start"), encoding: .utf8).trimmingCharacters(in: .whitespacesAndNewlines))!
        reader = try AVAssetReader(asset: asset)
        output = AVAssetReaderTrackOutput(track: track, outputSettings: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA])
        output.alwaysCopiesSampleData = false
        reader.add(output)
        guard reader.startReading() else { stop("\(file.path): \(reader.error?.localizedDescription ?? "")") }
        pull()
    }
    private func pull() {
        next = nil
        while let sample = output.copyNextSampleBuffer() {
            if let image = CMSampleBufferGetImageBuffer(sample) { next = (image, sample.presentationTimeStamp.seconds); return }
        }
    }
    /// Seconds in the recording for "mark+0.5", "mark-1" or plain seconds.
    func time(_ words: String) -> Double {
        if let plain = Double(words) { return plain }
        let cut = words.lastIndex { $0 == "+" || $0 == "-" }, name = cut.map { String(words[..<$0]) } ?? words, more = cut.flatMap { Double(words[$0...]) } ?? 0
        if name == "end" { return long + more }
        guard let mark = notes.notes.first(where: { $0.mark == name })?.at else { stop("There is no moment “\(name)”. Known: \(notes.notes.compactMap(\.mark).joined(separator: ", "))") }
        return mark - start + more
    }
    func show(_ t: Double) -> CGImage? {
        var fresh: CVPixelBuffer?
        while let one = next, one.at <= t + 0.001 || now == nil && fresh == nil { fresh = one.image; at = one.at; pull() }
        if let fresh { var image: CGImage?; VTCreateCGImageFromCVPixelBuffer(fresh, options: nil, imageOut: &image); now = image }
        return now
    }
    /// Where fingers are, as shares of the screen from its top left, and how much of them is still to be seen.
    func fingers(_ t: Double) -> [(CGPoint, Double)] {
        notes.notes.compactMap(\.finger).compactMap { way in
            let wall = t + start
            guard let first = way.first, let last = way.last, wall > first[2] - 0.12, wall < last[2] + 0.22 else { return nil }
            let after = way.firstIndex { $0[2] >= wall } ?? way.count - 1, b = way[after], a = way[max(0, after - 1)]
            let part = b[2] > a[2] ? min(1, max(0, (wall - a[2]) / (b[2] - a[2]))) : 0
            let much = wall < first[2] ? (wall - first[2] + 0.12) / 0.12 : wall > last[2] ? 1 - (wall - last[2]) / 0.22 : 1
            return (CGPoint(x: (a[0] + (b[0] - a[0]) * part) / notes.wide, y: (a[1] + (b[1] - a[1]) * part) / notes.tall), much)
        }
    }
}

// MARK: Words

func font(_ size: CGFloat, _ weight: NSFont.Weight) -> NSFont {
    let base = NSFont.systemFont(ofSize: size, weight: weight)
    return base.fontDescriptor.withDesign(.rounded).flatMap { NSFont(descriptor: $0, size: size) } ?? base
}
func lines(_ parts: [(String, NSFont, CGColor)], width: CGFloat, center: Bool) -> CGImage {
    let text = NSMutableAttributedString()
    for (n, part) in parts.enumerated() {
        let style = NSMutableParagraphStyle(); style.alignment = center ? .center : .left; style.lineHeightMultiple = 0.96; style.paragraphSpacingBefore = n == 0 ? 0 : part.1.pointSize * 0.45
        text.append(NSAttributedString(string: (n == 0 ? "" : "\n") + part.0, attributes: [.font: part.1, .foregroundColor: NSColor(cgColor: part.2)!, .paragraphStyle: style]))
    }
    let box = text.boundingRect(with: CGSize(width: width, height: 4000), options: [.usesLineFragmentOrigin, .usesFontLeading])
    let c = canvas(center ? ceil(width) : ceil(min(width, box.width + 4)), ceil(box.height + 8), clear: true)
    NSGraphicsContext.current = NSGraphicsContext(cgContext: c, flipped: false)
    text.draw(with: CGRect(x: 0, y: 0, width: width, height: box.height + 4), options: [.usesLineFragmentOrigin, .usesFontLeading])
    NSGraphicsContext.current = nil
    return c.makeImage()!
}
/// The words on a preview: a green pill, as the app draws its own.
func pill(_ words: String) -> CGImage {
    let size = W * 0.052, text = NSAttributedString(string: words, attributes: [.font: font(size, .bold), .foregroundColor: NSColor.white]), box = text.size()
    let c = canvas(ceil(box.width + size * 1.9 + 40), ceil(box.height + size * 0.9 + 40), clear: true), pill = CGRect(x: 20, y: 20, width: CGFloat(c.width) - 40, height: CGFloat(c.height) - 40)
    c.setShadow(offset: CGSize(width: 0, height: -4), blur: 16, color: CGColor(gray: 0, alpha: 0.3))
    c.addPath(rounded(pill, pill.height / 2)); c.setFillColor(color(0x008249)); c.fillPath(); c.setShadow(offset: .zero, blur: 0, color: nil)
    NSGraphicsContext.current = NSGraphicsContext(cgContext: c, flipped: false)
    text.draw(at: CGPoint(x: pill.midX - box.width / 2, y: pill.midY - box.height / 2))
    NSGraphicsContext.current = nil
    return c.makeImage()!
}

// MARK: The stage

let ground: CGImage = {
    let c = canvas(W, H), ramp = CGGradient(colorsSpace: sRGB, colors: [color(0x3CC683), color(0x007A45)] as CFArray, locations: [0, 1])!
    c.drawLinearGradient(ramp, start: CGPoint(x: 0, y: H), end: CGPoint(x: W * 0.4, y: 0), options: [.drawsAfterEndLocation])
    return c.makeImage()!
}()
/// A device around a screen. Corners and rim follow the form: narrow is a phone, almost square a watch or a tablet.
func device(_ screen: CGImage, in room: CGRect, island: Bool = true, crop: [Double]? = nil) -> (box: CGRect, corner: CGFloat, rim: CGFloat, phone: Bool) {
    let form = CGFloat(screen.width) / CGFloat(screen.height), phone = form < 0.55
    var box = CGRect(x: 0, y: 0, width: room.height * form, height: room.height)
    if box.width > room.width { box = CGRect(x: 0, y: 0, width: room.width, height: room.width / form) }
    box.origin = CGPoint(x: room.midX - box.width / 2, y: room.midY - box.height / 2)
    let short = min(box.width, box.height), watch = form > 0.7 && form < 1 && screen.width < 600
    return (box, short * (phone ? 0.135 : watch ? 0.23 : 0.03), short * (phone ? 0.022 : watch ? 0.06 : 0.018), phone)
}
func draw(_ c: CGContext, _ screen: CGImage, _ place: (box: CGRect, corner: CGFloat, rim: CGFloat, phone: Bool), fingers: [(CGPoint, Double)]) {
    let edge = rounded(place.box.insetBy(dx: -place.rim, dy: -place.rim), place.corner + place.rim)
    if place.rim > 0 {
        c.saveGState()
        c.setShadow(offset: CGSize(width: 0, height: -H * 0.012), blur: H * 0.04, color: CGColor(gray: 0, alpha: 0.35))
        c.addPath(edge); c.setFillColor(color(0x111813)); c.fillPath()
        c.restoreGState()
    }
    c.saveGState()
    if place.corner > 0 { c.addPath(rounded(place.box, place.corner)); c.clip() }
    c.interpolationQuality = .high
    c.draw(screen, in: place.box)
    let size = min(place.box.width, place.box.height * 0.6) * 0.058
    for (at, much) in fingers {
        let p = CGPoint(x: place.box.minX + at.x * place.box.width, y: place.box.maxY - at.y * place.box.height), r = size * (1.35 - 0.35 * CGFloat(much))
        let dot = CGRect(x: p.x - r, y: p.y - r, width: r * 2, height: r * 2)
        c.saveGState(); c.setAlpha(CGFloat(much))
        c.setShadow(offset: CGSize(width: 0, height: -2), blur: 10, color: CGColor(gray: 0, alpha: 0.45))
        c.setFillColor(CGColor(gray: 1, alpha: 0.55)); c.fillEllipse(in: dot)
        c.setShadow(offset: .zero, blur: 0, color: nil)
        c.setStrokeColor(CGColor(gray: 1, alpha: 0.95)); c.setLineWidth(max(2, r * 0.09)); c.strokeEllipse(in: dot.insetBy(dx: 1, dy: 1))
        c.restoreGState()
    }
    if place.phone, place.rim > 0 || film.island == true {
        // The camera's own black spot, which is not part of a recording.
        let b = place.box, w = b.width * 0.2155, h = b.width * 0.0833
        c.addPath(rounded(CGRect(x: b.midX - w / 2, y: b.maxY - b.width * 0.0318 - h, width: w, height: h), h / 2)); c.setFillColor(CGColor(gray: 0, alpha: 1)); c.fillPath()
    }
    c.restoreGState()
}

// MARK: Cut

struct Shot { var scene: Scene, take: Take?, picture: CGImage?, beside: Take?, from: Double, long: Double, begins: Double, words: CGImage?, besideFrom: Double }
var shots: [Shot] = [], begins = 0.0
var samples = [Float]()
let rate = 48_000.0
for scene in film.scenes {
    let take = scene.take == nil ? nil : try await Take(scene.take!), beside = scene.beside == nil ? nil : try await Take(scene.beside!)
    let from = take?.time(scene.from ?? "0") ?? 0, speed = scene.speed ?? 1
    let long = scene.long ?? take.map { ($0.time(scene.to ?? "end") - from) / speed } ?? 2
    guard long > 0 else { stop("The scene “\(scene.title ?? scene.take ?? "")” ends before it begins") }
    if let take, from + long * speed > take.long + 0.6 { print("  “\(scene.take!)” is only \(take.long) s long, and the scene goes to \(from + long * speed) s") }
    var picture: CGImage?
    if let name = scene.picture {
        guard let found = NSImage(contentsOf: takes.appending(path: name))?.cgImage(forProposedRect: nil, context: nil, hints: nil) else { stop("No picture \(name)") }
        picture = found
    }
    var words: CGImage?
    let alone = take == nil && picture == nil
    if full, !alone { words = scene.title.map(pill) } else if scene.title != nil || scene.text != nil {
        let big = alone ? min(H * 0.105, W * 0.12) : upright ? W * 0.075 : H * 0.082
        words = lines([(scene.title ?? "", font(big, .heavy), color(0xFFFFFF)), (scene.text ?? "", font(min(H * 0.038, W * (upright && !alone ? 0.042 : 0.05)), .medium), color(0xFFFFFF, 0.92))].filter { !$0.0.isEmpty }, width: alone ? W * 0.8 : upright ? W * 0.92 : W * 0.36, center: alone || upright)
    }
    shots.append(Shot(scene: scene, take: take, picture: picture, beside: beside, from: from, long: long, begins: begins, words: words, besideFrom: beside?.time(scene.besideFrom ?? "0") ?? 0))
    for sound in scene.sounds ?? [] {
        // The same tones the app plays, from the same source.
        let tones = DemoSound.tones(DemoSound.notes(sound[0])), at = Int((begins + ((take?.time(sound[1]) ?? 0) - from) / speed) * rate), step = DemoSound.rate / rate
        let n = Int(Double(tones.count) / step)
        if samples.count < at + n { samples += [Float](repeating: 0, count: at + n - samples.count) }
        for i in 0..<n where at + i >= 0 {
            let x = Double(i) * step, k = Int(x), a = Float(tones[k]) / 32768, b = Float(tones[min(k + 1, tones.count - 1)]) / 32768
            samples[at + i] += a + (b - a) * Float(x - Double(k))
        }
    }
    begins += long
}
let long = begins, frames = Int((long * fps).rounded())

var last: CGImage?, before: CGImage?, first: CGImage?, current = -1
let fade = 0.28
func render(_ n: Int) -> CGContext {
    let t = Double(n) / fps, index = shots.lastIndex { $0.begins <= t + 0.0001 } ?? 0, shot = shots[index], inside = t - shot.begins
    if index != current { before = last; current = index }
    let c = canvas(W, H)
    let screen = shot.take?.show(shot.from + inside * (shot.scene.speed ?? 1)) ?? shot.picture
    if full, let screen {
        // As wide as the film; the few rows that are left over go away in equal parts.
        let tall = W * CGFloat(screen.height) / CGFloat(screen.width)
        draw(c, screen, (CGRect(x: 0, y: (H - tall) / 2, width: W, height: tall), 0, 0, true), fingers: shot.scene.touch == false ? [] : shot.take?.fingers(shot.from + inside * (shot.scene.speed ?? 1)) ?? [])
    } else {
        c.draw(ground, in: CGRect(x: 0, y: 0, width: W, height: H))
        if let screen {
            let shown = shot.scene.crop.flatMap { s in screen.cropping(to: CGRect(x: Double(screen.width) * s[0], y: Double(screen.height) * s[1], width: Double(screen.width) * (1 - s[0] - s[2]), height: Double(screen.height) * (1 - s[1] - s[3]))) } ?? screen
            let room = upright ? CGRect(x: W * 0.06, y: H * 0.028, width: W * 0.88, height: H * 0.832) : CGRect(x: W * 0.45, y: H * 0.055, width: W * 0.51, height: H * 0.89)
            let other = shot.beside?.show(shot.besideFrom + inside)
            let left = other == nil ? room : CGRect(x: room.minX, y: room.minY, width: room.width * 0.62, height: room.height)
            draw(c, shown, device(shown, in: left), fingers: shot.scene.crop == nil ? shot.take?.fingers(shot.from + inside * (shot.scene.speed ?? 1)) ?? [] : [])
            if let other { draw(c, other, device(other, in: CGRect(x: room.minX + room.width * 0.68, y: room.midY - room.height * 0.25, width: room.width * 0.32, height: room.height * 0.5)), fingers: shot.beside?.fingers(shot.besideFrom + inside) ?? []) }
        }
    }
    if let words = shot.words {
        let w = CGFloat(words.width), h = CGFloat(words.height)
        // The words come a moment after the picture and go a moment before it.
        let much = min(1, max(0, (inside - 0.12) / 0.3)) * (index == shots.count - 1 && !full ? 1 : min(1, max(0, (shot.long - inside - 0.05) / 0.25))), up = (1 - much) * H * 0.012
        let x = full || upright || shot.take == nil && shot.picture == nil ? (W - w) / 2 : W * 0.075
        let y = full && shot.words != nil && (shot.take != nil || shot.picture != nil) ? H * (["top": 0.80, "middle": 0.5, "bottom": 0.2][shot.scene.place ?? "top"] ?? CGFloat(Double(shot.scene.place ?? "") ?? 0.8)) - h / 2 : upright && (shot.take != nil || shot.picture != nil) ? H * 0.934 - h / 2 : (H - h) / 2
        c.saveGState(); c.setAlpha(much); c.interpolationQuality = .high
        c.draw(words, in: CGRect(x: x, y: y - up, width: w, height: h)); c.restoreGState()
    }
    if inside < fade, let before, shot.scene.cut != true {
        let t = inside / fade
        c.saveGState(); c.setAlpha(1 - t * t * (3 - 2 * t)); c.draw(before, in: CGRect(x: 0, y: 0, width: W, height: H)); c.restoreGState()
    }
    if film.loop == true, let first, long - t < fade {
        let t = max(0, (long - t) / fade)
        c.saveGState(); c.setAlpha(1 - t * t * (3 - 2 * t)); c.draw(first, in: CGRect(x: 0, y: 0, width: W, height: H)); c.restoreGState()
    }
    last = c.makeImage()
    if first == nil { first = last }
    return c
}

try? FileManager.default.removeItem(at: result)
let writer = try AVAssetWriter(url: result, fileType: .mp4)
writer.shouldOptimizeForNetworkUse = true
let video = AVAssetWriterInput(mediaType: .video, outputSettings: [
    AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: Int(W), AVVideoHeightKey: Int(H),
    AVVideoColorPropertiesKey: [AVVideoColorPrimariesKey: AVVideoColorPrimaries_ITU_R_709_2, AVVideoTransferFunctionKey: AVVideoTransferFunction_ITU_R_709_2, AVVideoYCbCrMatrixKey: AVVideoYCbCrMatrix_ITU_R_709_2],
    AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: film.bits, AVVideoProfileLevelKey: AVVideoProfileLevelH264High40, AVVideoExpectedSourceFrameRateKey: 30, AVVideoMaxKeyFrameIntervalKey: 60, AVVideoAllowFrameReorderingKey: true] as [String: Any]])
let pixels = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: video, sourcePixelBufferAttributes: [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA, kCVPixelBufferWidthKey as String: Int(W), kCVPixelBufferHeightKey as String: Int(H)])
writer.add(video)
var audio: AVAssetWriterInput?
if film.sound ?? true {
    let input = AVAssetWriterInput(mediaType: .audio, outputSettings: [AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: rate, AVNumberOfChannelsKey: 2, AVEncoderBitRateKey: 256_000])
    writer.add(input); audio = input
}
guard writer.startWriting() else { stop("\(writer.error!)") }
writer.startSession(atSourceTime: .zero)
let group = DispatchGroup()
if let audio {
    let total = Int(long * rate), part = 4_800
    samples += [Float](repeating: 0, count: max(0, total - samples.count))
    var form = AudioStreamBasicDescription(mSampleRate: rate, mFormatID: kAudioFormatLinearPCM, mFormatFlags: kAudioFormatFlagIsFloat | kAudioFormatFlagIsPacked, mBytesPerPacket: 8, mFramesPerPacket: 1, mBytesPerFrame: 8, mChannelsPerFrame: 2, mBitsPerChannel: 32, mReserved: 0)
    var about: CMAudioFormatDescription?
    CMAudioFormatDescriptionCreate(allocator: nil, asbd: &form, layoutSize: 0, layout: nil, magicCookieSize: 0, magicCookie: nil, extensions: nil, formatDescriptionOut: &about)
    var at = 0; group.enter()
    audio.requestMediaDataWhenReady(on: DispatchQueue(label: "sound")) {
        while audio.isReadyForMoreMediaData {
            guard at < total else { audio.markAsFinished(); group.leave(); return }
            let n = min(part, total - at), both = (0..<n).flatMap { [samples[at + $0], samples[at + $0]] }
            var block: CMBlockBuffer?, sample: CMSampleBuffer?
            CMBlockBufferCreateWithMemoryBlock(allocator: nil, memoryBlock: nil, blockLength: n * 8, blockAllocator: nil, customBlockSource: nil, offsetToData: 0, dataLength: n * 8, flags: kCMBlockBufferAssureMemoryNowFlag, blockBufferOut: &block)
            _ = both.withUnsafeBytes { CMBlockBufferReplaceDataBytes(with: $0.baseAddress!, blockBuffer: block!, offsetIntoDestination: 0, dataLength: n * 8) }
            CMAudioSampleBufferCreateReadyWithPacketDescriptions(allocator: nil, dataBuffer: block!, formatDescription: about!, sampleCount: n, presentationTimeStamp: CMTime(value: CMTimeValue(at), timescale: CMTimeScale(rate)), packetDescriptions: nil, sampleBufferOut: &sample)
            audio.append(sample!); at += n
        }
    }
}
var n = 0, poster: CGImage?
group.enter()
video.requestMediaDataWhenReady(on: DispatchQueue(label: "picture")) {
    while video.isReadyForMoreMediaData {
        guard n < frames else { video.markAsFinished(); group.leave(); return }
        autoreleasepool {
            let c = render(n)
            if poster == nil, Double(n) / fps >= film.poster ?? 0 { poster = c.makeImage() }
            var buffer: CVPixelBuffer?; CVPixelBufferPoolCreatePixelBuffer(nil, pixels.pixelBufferPool!, &buffer)
            CVPixelBufferLockBaseAddress(buffer!, [])
            let to = CGContext(data: CVPixelBufferGetBaseAddress(buffer!), width: Int(W), height: Int(H), bitsPerComponent: 8, bytesPerRow: CVPixelBufferGetBytesPerRow(buffer!), space: sRGB, bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue)!
            to.draw(last!, in: CGRect(x: 0, y: 0, width: W, height: H))
            CVPixelBufferUnlockBaseAddress(buffer!, [])
            pixels.append(buffer!, withPresentationTime: CMTime(value: CMTimeValue(n), timescale: 30))
            n += 1
        }
    }
}
await withCheckedContinuation { done in group.notify(queue: .global()) { done.resume() } }
await writer.finishWriting()
guard writer.status == .completed else { stop("\(result.lastPathComponent): \(writer.error?.localizedDescription ?? "not finished")") }
let base = result.deletingPathExtension()
if let poster { try NSBitmapImageRep(cgImage: poster).representation(using: .jpeg, properties: [.compressionFactor: 0.82])!.write(to: base.appendingPathExtension("jpg")) }
if let about = film.about {
    // The shape of the docs' own clips.
    let words = String(decoding: try JSONEncoder().encode(about), as: UTF8.self)
    try "{\"width\": \(Int(W)), \"height\": \(Int(H)), \"seconds\": \(String(format: "%.2f", Double(frames) / fps)), \"about\": \(words)}\n".write(to: base.appendingPathExtension("json"), atomically: true, encoding: .utf8)
}
let size = try FileManager.default.attributesOfItem(atPath: result.path)[.size] as! Int
print("\(result.lastPathComponent): \(Int(W)) × \(Int(H)), \(String(format: "%.1f", Double(frames) / fps)) s, \(String(format: "%.1f", Double(size) / 1e6)) MB")
