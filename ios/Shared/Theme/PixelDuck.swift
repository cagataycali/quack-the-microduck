import QuackKit
import SwiftUI
import WidgetKit

/// The logo: the dashboard's pixel duck. Crisp at any size, still by default.
/// In tinted widgets and on the Lock Screen it becomes one colour with depth.
struct PixelDuck: View {
    /// The duck's own colour; without one it is the cream duck of the logo.
    var shell = Shell.cream
    /// Blinks and quacks by itself now and then, unless Reduce Motion is on.
    var animated = false
    /// Raise it to make the duck quack once, for example on a tap.
    var quacks = 0
    /// Also draws the neck and body, as on the app icon, for places where it looks over an edge.
    var bust = false

    @Environment(\.widgetRenderingMode) private var mode
    @Environment(\.accessibilityReduceMotion) private var still
    @State private var pose = Pose()
    struct Pose: Equatable { var open = false, blink = false }

    var body: some View {
        let art = bust ? DuckPixels.bust : DuckPixels.head
        ZStack {
            // The amber parts are a layer of their own, so an accented widget can tint them.
            layer(art, accent: false)
            layer(art, accent: true).widgetAccentable()
        }
        .aspectRatio(CGFloat(art.columns) / CGFloat(art.rows), contentMode: .fit)
        .accessibilityHidden(true)
        .task(id: animated && !still) { if animated && !still { await live() } }
        .onChange(of: quacks) { Task { await quack() } }
    }

    private func layer(_ art: DuckPixels, accent: Bool) -> some View {
        let pose = pose, flat = mode != .fullColor, shell = shell
        return Canvas { context, size in
            // Whole device pixels: no seams and no blur between the squares.
            let scale = context.environment.displayScale
            let cell = min(size.width / CGFloat(art.columns), size.height / CGFloat(art.rows))
            let left = (size.width - cell * CGFloat(art.columns)) / 2, top = (size.height - cell * CGFloat(art.rows)) / 2
            func edge(_ v: CGFloat) -> CGFloat { (v * scale).rounded() / scale }
            for (ink, runs) in art.runs(open: pose.open, blink: pose.blink) where ink.isAccent == accent {
                var path = Path()
                for run in runs {
                    let x = edge(left + CGFloat(run.x) * cell), y = edge(top + CGFloat(run.y) * cell)
                    path.addRect(CGRect(x: x, y: y, width: edge(left + CGFloat(run.x + run.count) * cell) - x,
                                        height: edge(top + CGFloat(run.y + 1) * cell) - y))
                }
                context.fill(path, with: .color(flat ? .white.opacity(ink.depth) : ink.color(shell)))
            }
        }
    }

    private func live() async {
        while !Task.isCancelled {
            guard await wait(.random(in: 1.8...3.6)) else { return }
            pose.blink = true
            guard await wait(0.13) else { return }
            pose.blink = false
            if Int.random(in: 0..<3) == 0 { await quack() }
        }
    }
    private func quack() async {
        for _ in 0..<2 {
            pose.open = true
            _ = await wait(0.16)
            pose.open = false
            _ = await wait(0.12)
        }
    }
    private func wait(_ seconds: Double) async -> Bool { (try? await Task.sleep(for: .seconds(seconds))) != nil || !Task.isCancelled }
}

/// The squares of the duck. `AppStore/icon/make.swift` draws the app icon from these same rows.
struct DuckPixels {
    enum Ink: Character, CaseIterable {
        case line = "o", shell = "w", shade = "s", brow = "v", visor = "g", pupil = "p", glint = "x"
        case light = "l", amber = "a", deep = "d"
        var isAccent: Bool { self == .light || self == .amber || self == .deep }
        /// How strong this part is where the system paints everything in one colour.
        var depth: Double {
            switch self {
            case .line: 0; case .shell, .glint: 1; case .shade: 0.78; case .brow, .visor: 0.2; case .pupil: 0.08
            case .light: 1; case .amber: 0.8; case .deep: 0.6
            }
        }
        func color(_ shell: Shell) -> Color {
            switch self {
            case .line: Color(hex: 0x1B1D2B)
            case .brow: Color(hex: shell == .graphite ? 0x1D1E22 : 0x25272B)
            case .visor: Color(hex: shell == .graphite ? 0x26272B : 0x33353A)
            case .pupil: Color(hex: 0x121415)
            case .glint: .white
            case .light: Color(hex: 0xFFC24D)
            case .amber: Color(hex: 0xFF9A0F)
            case .deep: Color(hex: 0xD46A00)
            case .shell:
                switch shell { case .cream: Color(hex: 0xFFFAF0); case .sky: Color(hex: 0xB4E0F8); case .lavender: Color(hex: 0xDACEF9); case .graphite: Color(hex: 0x74767F) }
            case .shade:
                switch shell { case .cream: Color(hex: 0xF2E3C3); case .sky: Color(hex: 0x86C9EE); case .lavender: Color(hex: 0xBBA8EC); case .graphite: Color(hex: 0x585A62) }
            }
        }
    }
    struct Run { var x, y, count: Int }

    let columns: Int, rows: Int
    private let poses: [[(Ink, [Run])]]
    func runs(open: Bool, blink: Bool) -> [(Ink, [Run])] { poses[(open ? 1 : 0) + (blink ? 2 : 0)] }

    static let head = DuckPixels(under: headRows)
    static let bust = DuckPixels(under: headRows.dropLast() + bodyRows)

    /// The beak's lower half moves down by one square when it opens; what is under it shows as the open mouth.
    private init(under: some Collection<String>) {
        let under = under.map(Array.init)
        columns = under[0].count; rows = under.count
        poses = (0..<4).map { pose in
            var grid = under
            if pose & 2 != 0 { for (y, row) in Self.eyelid { for (x, ink) in row { grid[y][x] = ink } } }
            for (y, row) in Self.jaw.enumerated() {
                for (x, ink) in row.enumerated() where ink != "." { grid[Self.jawTop + y + (pose & 1)][x] = ink }
            }
            var found: [Ink: [Run]] = [:]
            for (y, row) in grid.enumerated() {
                var x = 0
                while x < row.count {
                    var end = x + 1
                    while end < row.count, row[end] == row[x] { end += 1 }
                    if let ink = Ink(rawValue: row[x]) { found[ink, default: []].append(Run(x: x, y: y, count: end - x)) }
                    x = end
                }
            }
            return Ink.allCases.compactMap { ink in found[ink].map { (ink, $0) } }
        }
    }

    // head
    private static let headRows = [
        ".......ooooooo.............",
        ".....oowwwwwwwoooo.........",
        "....owwwwwwwwwwwwwoooo.....",
        "...owwwwwwwwwwwwwwwwwwoo...",
        "..oswwwwwwwwwwvvvvvvvvwwo..",
        ".ossswwwwwwwwwgggglllgggso.",
        ".osssswwwwwwwggggaaallgggso",
        ".ossssswwwwwggggaappxllggso",
        "ossssssssssswgggdapppalggso",
        "oasssssssssswgggddpppaaggso",
        ".oaaaassssssgggggddaaagggso",
        ".oaaaassssssggggggdddgggllo",
        "..ooaaasssssgggggggoooooooo",
        "....oaaaasssgggoooo........",
        ".....ooddaaaaaa............",
        ".......oooooooo............",
        "...........................",
    ]
    // jaw
    private static let jawTop = 12
    private static let jaw: [[Character]] = [
        "...................lllllllo",
        "...............lllllllaaaao",
        "...............aaaaaddoooo.",
        "...............ooooooo.....",
    ].map(Array.init)
    // body
    private static let bodyRows = [
        ".........ovggggvo..........",
        ".........ovggggvo..........",
        ".........ovgggggo..........",
        "......oooovgggggooooo......",
        ".....owwwwwwwwwwwwwwwo.....",
        "....owwwwwwwwwwwwwwwwso....",
        "....owwwwwwwwwwwwwwwsso....",
        "....oswwwwwwwwwwwwwssso....",
        "....ossssssssssssssssso....",
        "....ossssssssssssssssso....",
        "....ossssssssssssssssso....",
    ]
    /// The closed eye, drawn over the pupil: row, then column and ink.
    private static let eyelid: [(Int, [(Int, Character)])] = [
        (7, [(18, "l"), (19, "l"), (20, "l")]), (8, [(18, "p"), (19, "p"), (20, "p")]), (9, [(18, "a"), (19, "a"), (20, "a")]),
    ]
}
