import Foundation

// The palettes, Авто and the winter themes of ui/Theme.kt, in 0xRRGGBB colours;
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
    public var secondary: UInt32 { dark ? 0xA3A7AF : 0x6E6A64 }
    // What is filled with the colour of the theme and has a label on it: a button, a chip that is
    // on, a tick. The label reads at 4.5:1. It is dark on the pale accents of the dark palettes and
    // white elsewhere, on the link shade where the accent is too light, on a deeper blue in winter.
    public var buttonFill: UInt32 {
        winter ? 0x2879AF : dark || 1.05 / (Self.luminance(accent) + 0.05) >= 4.5 ? accent : link
    }
    public var buttonLabel: UInt32 { dark && !winter ? bg : 0xFFFFFF }
    // The Know mark is always green: the accent where it is green itself, the Lipa green elsewhere.
    public var known: UInt32 {
        let r = (accent >> 16) & 0xFF, g = (accent >> 8) & 0xFF, b = accent & 0xFF
        return g > r && g > b ? accent : dark ? 0x5B9440 : 0x4F7F34
    }
    // On the green of Know, and on the grey of an article to read later.
    public var markLabel: UInt32 { dark ? bg : 0xFFFFFF }
    // The edges of a chosen cell of the letter snake and of a finished one: the fill, taken three
    // fifths of the way to the colour of words, so darker than the fill in a light theme and lighter
    // in a dark one.
    public var chosenEdge: UInt32 { edge(buttonFill) }
    public var finishedEdge: UInt32 { edge(known) }

    private func edge(_ fill: UInt32) -> UInt32 {
        func channel(_ shift: UInt32) -> UInt32 {
            let f = (fill >> shift) & 0xFF, w = (word >> shift) & 0xFF
            return ((2 * f + 3 * w + 2) / 5) << shift
        }
        return channel(16) | channel(8) | channel(0)
    }

    // The edge of a tip of a tour: the divider of a dark theme is lost on the dimmed screen.
    public var tourEdge: UInt32 { dark ? faint : divider }
    public var divider: UInt32 { dark ? 0x2B2E35 : 0xEAE3D8 }
    public var panel: UInt32 { winter ? 0x142B44 : dark ? 0x262A32 : 0xF3EDE3 }
    // Hints and marks that are off (Theme.kt).
    public var faint: UInt32 { dark ? 0x6F737B : 0xA8A29A }

    // WCAG 2 relative luminance.
    static func luminance(_ c: UInt32) -> Double {
        func channel(_ shift: UInt32) -> Double {
            let v = Double((c >> shift) & 0xFF) / 255
            return v <= 0.03928 ? v / 12.92 : pow((v + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }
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

extension Prefs {
    // "auto" follows the system between Липа and Шума, anything else, a mode of a later version
    // too, the palette of theme. So does "custom", Своя тема of the versions up to 2.14: its
    // colours are no longer read, and theme holds the palette nearest to them. Without a mode,
    // from a version before them, Липа, the default then, stands for Авто, and so does a phone
    // that never picked a theme; in the season of snow both get the fir branch.
    public var currentThemeMode: String {
        if let themeMode { return themeMode }
        if theme != 2 { return "palette" }
        return Season.of(Season.today()) != Season.none ? WinterTheme.winterDefault : "auto"
    }
    public var winterTheme: WinterTheme? { WinterTheme(rawValue: currentThemeMode) }
    // The theme as the statistics count it.
    public var statTheme: Int {
        winterTheme.flatMap { WinterTheme.allCases.firstIndex(of: $0) }.map { WinterTheme.statBase + $0 } ?? theme
    }

    // The palette on screen.
    public func palette(systemDark: Bool) -> ThemeColors {
        if winterTheme != nil { return WinterTheme.palette }
        if currentThemeMode == "auto" { return themePalettes[systemDark ? 7 : 2] }
        return themePalettes.indices.contains(theme) ? themePalettes[theme] : themePalettes[2]
    }

    public mutating func pickTheme(_ mode: String, _ theme: Int) {
        themeMode = mode
        self.theme = theme
    }
}
