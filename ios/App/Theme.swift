import CoreText
import ReciCore
import SwiftUI
import UIKit

extension Color {
    init(hex: UInt32) {
        self.init(red: Double((hex >> 16) & 0xFF) / 255, green: Double((hex >> 8) & 0xFF) / 255, blue: Double(hex & 0xFF) / 255)
    }
}

// The palettes of ReciCore's Themes.swift in SwiftUI colours.
struct Palette {
    let name: String
    let bg, card, accent, word, highlight: Color
    let dark: Bool
    let known: Color
    // The accent of a word that is a link (Theme.kt).
    let link: Color
    let panel: Color

    init(_ c: ThemeColors) {
        name = c.name
        bg = Color(hex: c.bg)
        card = Color(hex: c.card)
        accent = Color(hex: c.accent)
        word = Color(hex: c.word)
        highlight = Color(hex: c.highlight)
        dark = c.dark
        link = Color(hex: c.link)
        panel = Color(hex: c.panel)
        // The Know mark is always green: the accent where it is green itself, the Lipa green elsewhere.
        let r = (c.accent >> 16) & 0xFF, g = (c.accent >> 8) & 0xFF, b = c.accent & 0xFF
        known = Color(hex: g > r && g > b ? c.accent : c.dark ? 0x5B9440 : 0x4F7F34)
    }

    var text: Color { Color(hex: dark ? 0xF1EFEC : 0x1E1F24) }
    var secondary: Color { Color(hex: dark ? 0xA3A7AF : 0x6E6A64) }
    var faint: Color { Color(hex: dark ? 0x6F737B : 0xA8A29A) }
    var divider: Color { Color(hex: dark ? 0x2B2E35 : 0xEAE3D8) }
    var titleRed: Color { Color(hex: dark ? 0xE5574A : 0xB8322A) }
}

let markDontKnow = Color(hex: 0xD64545)
let markUnsure = Color(hex: 0xE0A526)

let palettes = themePalettes.map(Palette.init)

// An iPad shows the phone layout a size larger, as Android tablets do.
let uiScale: CGFloat = UIDevice.current.userInterfaceIdiom == .pad ? 1.15 : 1

// Text without a size of its own and the system controls follow Dynamic Type, not uiScale: on an
// iPad they go one step up from the user's choice.
struct LargerOnPad: ViewModifier {
    @Environment(\.dynamicTypeSize) private var size

    func body(content: Content) -> some View {
        let all = DynamicTypeSize.allCases
        let i = all.firstIndex(of: size) ?? 0
        content.dynamicTypeSize(uiScale > 1 ? all[min(i + 1, all.count - 1)] : size)
    }
}

extension Font {
    static func ui(_ size: CGFloat, _ weight: Font.Weight = .regular, design: Font.Design = .default) -> Font {
        .system(size: size * uiScale, weight: weight, design: design)
    }

    // Literata is a variable font: the weight is a position on its "wght" axis.
    static func serif(_ points: CGFloat, _ weight: Font.Weight = .regular) -> Font {
        let size = points * uiScale
        let wght: Double = weight == .bold ? 700 : weight == .semibold ? 600 : weight == .medium ? 500 : 400
        guard let base = UIFont(name: "Literata-Regular", size: size) else { return .system(size: size, weight: weight, design: .serif) }
        // "wght" and "opsz": the large headwords want Literata's large-size drawing.
        let axes: [Int: Double] = [0x7767_6874: wght, 0x6F70_737A: min(max(Double(size), 7), 72)]
        let desc = base.fontDescriptor.addingAttributes([UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String): axes])
        return Font(UIFont(descriptor: desc, size: size))
    }

    static func display(_ size: CGFloat) -> Font { .custom("RuslanDisplay", size: size * uiScale) }
}
