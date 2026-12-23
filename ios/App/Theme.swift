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
    let buttonFill: Color
    let tourFill, tourLabel, tourEdge: Color
    let divider: Color
    let faint: Color
    let dark: Bool
    let winter: Bool
    let known: Color
    // The accent of a word that is a link (Theme.kt).
    let link: Color
    let panel: Color
    // The card of the letters of the search and its keys: mixed from the colours of the theme.
    let keysCard: Color
    let keysKey: Color

    init(_ c: ThemeColors) {
        name = c.name
        bg = Color(hex: c.bg)
        card = Color(hex: c.card)
        accent = Color(hex: c.accent)
        word = Color(hex: c.word)
        highlight = Color(hex: c.highlight)
        buttonFill = Color(hex: c.buttonFill)
        tourFill = Color(hex: c.tourFill)
        tourLabel = Color(hex: c.tourLabel)
        tourEdge = Color(hex: c.tourEdge)
        divider = Color(hex: c.divider)
        faint = Color(hex: c.faint)
        dark = c.dark
        winter = c.winter
        link = Color(hex: c.link)
        panel = Color(hex: c.panel)
        keysCard = mix(c.bg, c.card, 0.45)
        keysKey = mix(c.bg, c.dark ? 0xF1EFEC : 0x1E1F24, 0.04)
        // The Know mark is always green: the accent where it is green itself, the Lipa green elsewhere.
        let r = (c.accent >> 16) & 0xFF, g = (c.accent >> 8) & 0xFF, b = c.accent & 0xFF
        known = Color(hex: g > r && g > b ? c.accent : c.dark ? 0x5B9440 : 0x4F7F34)
    }

    var text: Color { Color(hex: dark ? 0xF1EFEC : 0x1E1F24) }
    var secondary: Color { Color(hex: dark ? 0xA3A7AF : 0x6E6A64) }
    var titleRed: Color { Color(hex: dark ? 0xE5574A : 0xB8322A) }
}

// A colour t of the way from a to b.
private func mix(_ a: UInt32, _ b: UInt32, _ t: Double) -> Color {
    func c(_ x: UInt32, _ shift: UInt32) -> Double { Double((x >> shift) & 0xFF) / 255 }
    func m(_ shift: UInt32) -> Double { c(a, shift) + (c(b, shift) - c(a, shift)) * t }
    return Color(red: m(16), green: m(8), blue: m(0))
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

    static func serif(_ points: CGFloat, _ weight: Font.Weight = .regular) -> Font {
        guard let font = UIFont.serif(points, weight) else { return .system(size: points * uiScale, weight: weight, design: .serif) }
        return Font(font)
    }

    static func display(_ size: CGFloat) -> Font { .custom("RuslanDisplay", size: size * uiScale) }
}

extension UIFont {
    // Literata is a variable font: the weight is a position on its "wght" axis. Font.serif draws
    // with it; the table of forms measures its words with it.
    static func serif(_ points: CGFloat, _ weight: Font.Weight = .regular) -> UIFont? {
        let size = points * uiScale
        let wght: Double = weight == .bold ? 700 : weight == .semibold ? 600 : weight == .medium ? 500 : 400
        guard let base = UIFont(name: "Literata-Regular", size: size) else { return nil }
        // "wght" and "opsz": the large headwords want Literata's large-size drawing.
        let axes: [Int: Double] = [0x7767_6874: wght, 0x6F70_737A: min(max(Double(size), 7), 72)]
        let desc = base.fontDescriptor.addingAttributes([UIFontDescriptor.AttributeName(rawValue: kCTFontVariationAttribute as String): axes])
        return UIFont(descriptor: desc, size: size)
    }
}

// A text with the arrow of a direction at the middle of its small letters: in most fonts the
// ink of → and ⇄ stands a little above it, at the axis of the plus. The arrows move by the
// difference, measured once per arrow, size and weight in the system font of the text.
private var arrowShifts: [String: CGFloat] = [:]

private func arrowShift(_ arrow: Character, _ size: CGFloat, _ weight: UIFont.Weight) -> CGFloat {
    let key = "\(arrow)/\(size)/\(weight.rawValue)"
    if let s = arrowShifts[key] { return s }
    let font = UIFont.systemFont(ofSize: size, weight: weight)
    var chars = Array(String(arrow).utf16)
    var glyphs = [CGGlyph](repeating: 0, count: chars.count)
    var shift: CGFloat = 0
    if CTFontGetGlyphsForCharacters(font as CTFont, &chars, &glyphs, chars.count), glyphs[0] != 0 {
        var box = CGRect.zero
        CTFontGetBoundingRectsForGlyphs(font as CTFont, .horizontal, glyphs, &box, 1)
        shift = font.xHeight / 2 - box.midY
    }
    arrowShifts[key] = shift
    return shift
}

func arrowed(_ text: String, size: CGFloat, weight: UIFont.Weight) -> AttributedString {
    var out = AttributedString()
    for ch in text {
        var a = AttributedString(String(ch))
        if ch == "→" || ch == "⇄" { a.swiftUI.baselineOffset = arrowShift(ch, size * uiScale, weight) }
        out += a
    }
    return out
}
