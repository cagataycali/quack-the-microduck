import QuackKit
import SwiftUI

/// Quack's look, the dashboard's own colours: paper and mint, green for go, the duck's amber, red only for Stop.
enum Theme {
    static let green = Color(light: 0x008249, dark: 0x48D98C)
    static let onGreen = Color(light: 0xFFFFFF, dark: 0x101B15)
    static let mint = Color(light: 0xE4F5EB, dark: 0x153C2B)
    static let amber = Color(light: 0xE89306, dark: 0xFFB92E)
    static let amberText = Color(light: 0x875200, dark: 0xFFCD69)
    static let cream = Color(light: 0xFFF6DF, dark: 0x392F19)
    static let stop = Color(light: 0xBE2A2A, dark: 0xD33B3B)
    static let ink = Color(light: 0x171C1A, dark: 0xF1F6F1)
    static let sub = Color(light: 0x626C66, dark: 0xADB7B0)
    static let paper = Color(light: 0xFFFFFF, dark: 0x181C1A)
    static let base = Color(light: 0xF5F7F5, dark: 0x212724)
    static let stage = Color(light: 0xF3F6F3, dark: 0x111714)
    static let line = Color(light: 0xDEE3DF, dark: 0x313934)
    /// Corner radius of cards.
    static let radius: CGFloat = 20
}

extension Color {
    init(hex: UInt32) {
        self.init(red: Double(hex >> 16 & 255) / 255, green: Double(hex >> 8 & 255) / 255, blue: Double(hex & 255) / 255)
    }
    init(light: UInt32, dark: UInt32) {
        #if os(watchOS)
        self.init(hex: dark)
        #else
        self.init(uiColor: UIColor { UIColor(Color(hex: $0.userInterfaceStyle == .dark ? dark : light)) })
        #endif
    }
}
extension Shell {
    /// The duck's own colour.
    var color: Color {
        switch self {
        case .cream: Color(hex: 0xFFEFD0)
        case .sky: Color(hex: 0x86C9EE)
        case .lavender: Color(hex: 0xC1B0EE)
        case .graphite: Color(hex: 0x44454A)
        }
    }
    var name: String { rawValue.titled }
}
