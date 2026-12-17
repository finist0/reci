import Foundation

// The palettes, Авто and Своя тема of ui/Theme.kt and ui/CustomTheme.kt, in 0xRRGGBB colours;
// App/Theme.swift makes them SwiftUI ones.
public struct ThemeColors: Equatable {
    public let name: String
    public let bg, card, accent, word, highlight: UInt32
    public let dark: Bool
    public let winter: Bool
    // The accent of a word that is a link (Theme.kt).
    public let link: UInt32

    init(_ name: String, _ bg: UInt32, _ card: UInt32, _ accent: UInt32, _ word: UInt32, _ highlight: UInt32, _ dark: Bool,
         link: UInt32? = nil, winter: Bool = false) {
        self.name = name
        self.bg = bg
        self.card = card
        self.accent = accent
        self.word = word
        self.highlight = highlight
        self.dark = dark
        self.winter = winter
        self.link = link ?? accent
    }

    // What a palette takes from its base alone, as in Theme.kt.
    public var buttonFill: UInt32 { winter ? 0x2879AF : accent }
    public var panel: UInt32 { winter ? 0x142B44 : dark ? 0x262A32 : 0xF3EDE3 }
    // Hints and marks that are off (Theme.kt).
    public var faint: UInt32 { dark ? 0x6F737B : 0xA8A29A }
}

public let themePalettes = [
    ThemeColors("Кајмак", 0xF5EFE6, 0xFFFCF7, 0xC2502D, 0x2B2D42, 0xF6DDD2, false, link: 0xA54426),
    ThemeColors("Дунав", 0xEAF1F2, 0xFFFFFF, 0x1F7A8C, 0x103B52, 0xD3E9EE, false, link: 0x1B6B7B),
    ThemeColors("Липа", 0xEEF2E6, 0xFFFFFB, 0x4F7F34, 0x263D1A, 0xDCE9CF, false, link: 0x446D2D),
    ThemeColors("Шљива", 0xF3EDF2, 0xFFFCFE, 0x8A3D6E, 0x3E1834, 0xEFDCE9, false),
    ThemeColors("Сунцокрет", 0xFAF4E3, 0xFFFDF6, 0xB87A00, 0x4A3400, 0xF6E6B8, false, link: 0x8A5C00),
    ThemeColors("Ноћ", 0x14161B, 0x1D2027, 0xD48F4E, 0xF3E7D9, 0x3A2C20, true),
    ThemeColors("Мастило", 0x0E1626, 0x172238, 0x66AAC9, 0xE2EEF7, 0x1E3A4D, true),
    ThemeColors("Шума", 0x111612, 0x1A211B, 0x7EAF63, 0xE6F0E0, 0x26382A, true),
]

// The same mode strings are carried in a backup on Android, iPhone and the web.
public enum WinterTheme: String, CaseIterable {
    case snow = "winter-snow"
    case flurries = "winter-flurries"
    case fir = "winter-fir"
    case frost = "winter-frost"
    case drifts = "winter-drifts"
    case aurora = "winter-aurora"

    public var title: String {
        switch self {
        case .snow: "Снегопад"
        case .flurries: "Крупные снежинки"
        case .fir: "Еловая ветка"
        case .frost: "Замёрзшее стекло"
        case .drifts: "Сугробы"
        case .aurora: "Северное сияние"
        }
    }

    // The tile of a theme in the settings shows a corner of its picture, tileShare of its width,
    // in the proportions of the tile: the right top one, where the themes draw their subject, or,
    // with tileBottom, the right bottom one. The whole screen shrunk to a tile shows nothing.
    public static let tileShare = 0.5
    public var tileBottom: Bool { self == .drifts }

    // Where the right of the picture is busiest, in percent from the top: the preview of the
    // glass in the settings shows that part, so the mock card lies over something to blur.
    public var glassFocus: Int {
        switch self {
        case .drifts: 100
        case .aurora: 8
        default: 0
        }
    }

    public static let palette = ThemeColors("Зимняя ночь", 0x061122, 0x0D233B, 0x80C8F8, 0xF0F7FF, 0x1E3A53, true, winter: true)
    public static let fallback = 6 // Мастило for apps that predate the winter modes.
    // The winter theme a phone that never picked one gets in winter: Еловая ветка.
    public static let winterDefault = WinterTheme.fir.rawValue
    // The statistics count the palettes 0..7 by their number and each winter theme as
    // statBase plus its place in the list.
    public static let statBase = 8
}

// The colours Своя тема offers on a base, the same as ui/CustomTheme.kt.
public struct Swatches {
    public let bg, card, accent, word: [UInt32]

    private static let lightSurfaces: [UInt32] = [
        0xF5EFE6, 0xFFFCF7, 0xEAF1F2, 0xFFFFFF, 0xEEF2E6, 0xFFFFFB, 0xF3EDF2, 0xFFFCFE, 0xFAF4E3, 0xFFFDF6,
        0xF2F2EF, 0xE9EEF6, 0xF7ECEB, 0xEFEAF6, 0xE6F2EC, 0xF4EEDD, 0xFCF3EA, 0xEBEBE4, 0xF0F5F9, 0xFAF0F4]

    public static let light = Swatches(
        bg: lightSurfaces,
        card: lightSurfaces,
        accent: [0xC2502D, 0x1F7A8C, 0x4F7F34, 0x8A3D6E, 0xB87A00, 0xB23A3A, 0xC8611E, 0x7A7A1F, 0x2E8A4E, 0x0E7C7B,
                 0x0A72A0, 0x2F5DA8, 0x4B4FB5, 0x7445A8, 0xA63D8C, 0xC23A6E, 0x8C5A2B, 0x4E6378, 0x555A63, 0xD99A1E],
        word: [0x2B2D42, 0x103B52, 0x263D1A, 0x3E1834, 0x4A3400, 0x1E1F24, 0x3A2A1E, 0x1F3A5F, 0x4A1C1C, 0x2E2A4F,
               0x0F3D3A, 0x3B3B3B, 0x5A2D0C, 0x2D4A2B, 0x45304A, 0x5C4033, 0x5C6B7A, 0x7B6F63, 0x6E5A8A, 0x8A6A3C])

    // Near black, only hue sets colours apart: graphite, navy, forest, black, wine, brown, teal,
    // purple, olive and blue, each card a lighter shade of the background of the same place.
    public static let dark = Swatches(
        bg: [0x14161B, 0x0E1626, 0x111612, 0x000000, 0x2E0F1A, 0x2A1A0F, 0x0B2529, 0x21123A, 0x24260F, 0x0B2245],
        card: [0x1D2027, 0x172238, 0x1A211B, 0x2C2C2C, 0x3D1824, 0x362417, 0x123236, 0x2C1D45, 0x30331A, 0x14305A],
        accent: [0xD48F4E, 0x66AAC9, 0x7EAF63, 0xDF7262, 0xC89B22, 0xCDBB4F, 0x51B296, 0x719BE0, 0x9082DF, 0xB780D8,
                 0xD880B6, 0x98A2B1],
        word: [0xF3E7D9, 0xE2EEF7, 0xE6F0E0, 0xFFFFFF, 0xFFE4A8, 0xFFD3C7, 0xE3D4FF, 0xC4EEE2, 0xF7C9DA, 0xA9B4C2, 0x8E96A3])
}

private func channels(_ c: UInt32) -> [Double] { [Double((c >> 16) & 0xFF), Double((c >> 8) & 0xFF), Double(c & 0xFF)] }

// Rounded half up on every platform, so the three apps derive the same colours.
func mix(_ a: UInt32, _ b: UInt32, _ t: Double) -> UInt32 {
    zip(channels(a), channels(b)).reduce(0) { c, ch in c << 8 | UInt32((ch.0 + (ch.1 - ch.0) * t + 0.5).rounded(.down)) }
}

// WCAG 2 relative luminance and contrast ratio.
func luminance(_ c: UInt32) -> Double {
    let v: [Double] = channels(c).map { x in
        let s = x / 255
        return s <= 0.03928 ? s / 12.92 : pow((s + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * v[0] + 0.7152 * v[1] + 0.0722 * v[2]
}

func contrast(_ a: UInt32, _ b: UInt32) -> Double {
    let (x, y) = (max(luminance(a), luminance(b)), min(luminance(a), luminance(b)))
    return (x + 0.05) / (y + 0.05)
}

// Своя тема: a light or dark base and four colours, each from the swatches of that base; the
// rest of a palette follows from them, as web/js/theme.js and ui/CustomTheme.kt derive it, all
// three checked against tests/themes.json.
public struct CustomTheme: Equatable {
    public var dark: Bool
    public var bg, card, accent, word: UInt32

    public init(dark: Bool, bg: UInt32, card: UInt32, accent: UInt32, word: UInt32) {
        self.dark = dark
        self.bg = bg
        self.card = card
        self.accent = accent
        self.word = word
    }

    // The colours as Prefs keeps them, "#RRGGBB"; nil while any of them is missing or broken.
    public init?(dark: Bool, hex: [String?]) {
        let c = hex.compactMap { h in
            h.flatMap { $0.count == 7 && $0.first == "#" && $0.dropFirst().allSatisfy(\.isHexDigit) ? UInt32($0.dropFirst(), radix: 16) : nil }
        }
        guard c.count == 4 else { return nil }
        self.init(dark: dark, bg: c[0], card: c[1], accent: c[2], word: c[3])
    }

    // Opening the editor on a palette starts from its colours: each one is among the swatches.
    public init(_ p: ThemeColors) {
        self.init(dark: p.dark, bg: p.bg, card: p.card, accent: p.accent, word: p.word)
    }

    public static let name = "Своя"

    // The link goes toward black, or white on a dark base, as the light palettes darken theirs
    // by hand, until it reads at 4.5:1 on every background it may sit on.
    public var palette: ThemeColors {
        let hl = mix(card, accent, dark ? 0.15 : 0.2)
        let p = ThemeColors(Self.name, bg, card, accent, word, hl, dark)
        let steps = (0...20).map { mix(accent, dark ? 0xFFFFFF : 0, Double($0) / 20) }
        let link = steps.first { l in [bg, card, p.panel, hl].allSatisfy { contrast(l, $0) >= 4.5 } } ?? steps[20]
        return ThemeColors(Self.name, bg, card, accent, word, hl, dark, link: link)
    }

    // What the editor warns about: "word" reads poorly on the card, "accent" hardly shows on it.
    // The text colours of the base read on every surface swatch.
    public var warnings: [String] {
        (contrast(word, card) < 4.5 ? ["word"] : []) + (contrast(accent, card) < 3 ? ["accent"] : [])
    }

    // The swatches the editor offers for bg, card, accent and word: those of the base, and first
    // the colour of kept, the theme applied before, that is not among them, one picked from an
    // older set of swatches, so that it shows picked and can be picked back.
    public func offers(kept: CustomTheme?) -> [[UInt32]] {
        let sw = dark ? Swatches.dark : Swatches.light
        let old = kept?.dark == dark ? kept : nil
        return [(sw.bg, old?.bg), (sw.card, old?.card), (sw.accent, old?.accent), (sw.word, old?.word)].map { colors, k in
            k.map { colors.contains($0) ? colors : [$0] + colors } ?? colors
        }
    }

    // The palette of the same base closest in its four colours: the one stored as the theme for
    // the versions without Своя.
    public var nearest: Int {
        func distance(_ a: UInt32, _ b: UInt32) -> Double {
            zip(channels(a), channels(b)).reduce(0) { $0 + ($1.0 - $1.1) * ($1.0 - $1.1) }
        }
        return themePalettes.indices.filter { themePalettes[$0].dark == dark }.min { i, j in
            let (p, q) = (themePalettes[i], themePalettes[j])
            let dp = distance(bg, p.bg) + distance(card, p.card) + distance(accent, p.accent) + distance(word, p.word)
            let dq = distance(bg, q.bg) + distance(card, q.card) + distance(accent, q.accent) + distance(word, q.word)
            return dp < dq
        }!
    }

    public var hex: [String] { [bg, card, accent, word].map { String(format: "#%06X", $0) } }
}

extension Prefs {
    // "auto" follows the system between Липа and Шума, "custom" is Своя тема, anything else, a
    // mode of a later version too, the palette of theme. Without a mode, from a version before
    // them, Липа, the default then, stands for Авто, and so does a phone that never picked a
    // theme; in the season of snow (with «Сезонное оформление» on) both get the fir branch.
    public var currentThemeMode: String {
        if let themeMode { return themeMode }
        if theme != 2 { return "palette" }
        return Season.current(self, on: Season.today()) != Season.none ? WinterTheme.winterDefault : "auto"
    }
    public var winterTheme: WinterTheme? { WinterTheme(rawValue: currentThemeMode) }
    // The theme as the statistics count it.
    public var statTheme: Int {
        winterTheme.flatMap { WinterTheme.allCases.firstIndex(of: $0) }.map { WinterTheme.statBase + $0 } ?? theme
    }

    // Своя тема as last applied; nil until then, or with a colour missing or broken.
    public var customTheme: CustomTheme? { CustomTheme(dark: customDark, hex: [customBg, customCard, customAccent, customWord]) }

    // The palette on screen; with the colours of Своя broken the palette stored for older
    // versions stands in.
    public func palette(systemDark: Bool) -> ThemeColors {
        if winterTheme != nil { return WinterTheme.palette }
        let picked = themePalettes.indices.contains(theme) ? themePalettes[theme] : themePalettes[2]
        switch currentThemeMode {
        case "auto": return themePalettes[systemDark ? 7 : 2]
        case "custom": return customTheme?.palette ?? picked
        default: return picked
        }
    }

    public mutating func pickTheme(_ mode: String, _ theme: Int) {
        themeMode = mode
        self.theme = theme
    }

    public mutating func saveCustomTheme(_ c: CustomTheme) {
        pickTheme("custom", c.nearest)
        customDark = c.dark
        (customBg, customCard, customAccent, customWord) = (c.hex[0], c.hex[1], c.hex[2], c.hex[3])
    }
}
