import Foundation
import XCTest
@testable import ReciCore

// Авто and Своя тема by tests/themes.json, which ThemeTest.kt and web/tests/themes.test.mjs run
// too, and how the choice travels to the versions before it.
final class ThemeTests: XCTestCase {
    private let fixture = Fixtures.json("tests/themes.json") as! [String: Any]

    private func hex(_ c: UInt32) -> String { String(format: "#%06X", c) }
    private func hex(_ s: String) -> UInt32 { UInt32(s.dropFirst(), radix: 16)! }
    private func repo() -> Repo { Repo(store: Fixtures.tempStore(), words: Fixtures.words) }

    private func file(_ prefs: [String: Any]) throws -> Data {
        try JSONSerialization.data(withJSONObject: ["app": "reci", "format": 1, "prefs": prefs, "progress": [String: Any]()])
    }

    // A summer day: in the season of snow a phone that never picked a theme gets a winter one, and
    // the tests that ask for the default would follow the day they run on.
    private var today: (() -> Date)!

    override func setUp() {
        super.setUp()
        today = Season.today
        Season.today = { Season.day("2026-07-01")! }
    }

    override func tearDown() {
        Season.today = today
        super.tearDown()
    }

    func testSwatchesAreTheSharedOnes() {
        let all = fixture["swatches"] as! [String: [String: [String]]]
        for (base, sw) in [("light", Swatches.light), ("dark", Swatches.dark)] {
            XCTAssertEqual(all[base]!["bg"]!, sw.bg.map(hex), base)
            XCTAssertEqual(all[base]!["card"]!, sw.card.map(hex), base)
            XCTAssertEqual(all[base]!["accent"]!, sw.accent.map(hex), base)
            XCTAssertEqual(all[base]!["word"]!, sw.word.map(hex), base)
        }
    }

    // The editor starts from the palette on screen.
    func testEveryPaletteIsAmongTheSwatchesOfItsBase() {
        for p in themePalettes {
            let sw = p.dark ? Swatches.dark : Swatches.light
            XCTAssertTrue(sw.bg.contains(p.bg) && sw.card.contains(p.card) && sw.accent.contains(p.accent) && sw.word.contains(p.word), p.name)
        }
    }

    // A swatch twice would be two circles picked at once, and two views of one id in ForEach.
    func testNoSwatchRepeats() {
        for sw in [Swatches.light, Swatches.dark] {
            for colors in [sw.bg, sw.card, sw.accent, sw.word] { XCTAssertEqual(Set(colors).count, colors.count, "\(colors.map(hex))") }
        }
    }

    // A dark card stands out of the background in the same place of its row.
    func testADarkCardIsLighterThanItsBackground() {
        XCTAssertEqual(Swatches.dark.bg.count, Swatches.dark.card.count)
        for (bg, card) in zip(Swatches.dark.bg, Swatches.dark.card) { XCTAssertGreaterThan(luminance(card), luminance(bg), hex(card)) }
    }

    func testTheEditorOffersTheColoursAppliedBefore() {
        for o in fixture["offers"] as! [[String: Any]] {
            let dark = o["dark"] as! Bool
            let kept = (o["kept"] as? [String: Any]).map { k in
                CustomTheme(dark: k["dark"] as! Bool, bg: hex(k["bg"] as! String), card: hex(k["card"] as! String),
                            accent: hex(k["accent"] as! String), word: hex(k["word"] as! String))
            }
            let sw = dark ? Swatches.dark : Swatches.light
            let extra = o["extra"] as! [String: String]
            let want = [("bg", sw.bg), ("card", sw.card), ("accent", sw.accent), ("word", sw.word)].map { role, colors in
                (extra[role].map { [$0] } ?? []) + colors.map(hex)
            }
            let start = CustomTheme(themePalettes[dark ? 7 : 2])
            XCTAssertEqual(start.offers(kept: kept).map { $0.map(hex) }, want, o["why"] as! String)
        }
    }

    func testDerivedColoursAreTheSharedOnes() {
        for o in fixture["custom"] as! [[String: Any]] {
            let c = CustomTheme(dark: o["dark"] as! Bool, bg: hex(o["bg"] as! String), card: hex(o["card"] as! String),
                                accent: hex(o["accent"] as! String), word: hex(o["word"] as! String))
            let name = "\(o)"
            XCTAssertEqual(hex(c.palette.highlight), o["highlight"] as? String, name)
            XCTAssertEqual(hex(c.palette.link), o["link"] as? String, name)
            XCTAssertEqual(c.nearest, o["nearest"] as? Int, name)
            XCTAssertEqual(c.warnings, o["warnings"] as? [String], name)
        }
    }

    // The link at 4.5:1 on all its backgrounds, as web/tests/palettes.test.mjs asks of the
    // palettes, the text at 4.5:1 and a speaker icon at 3:1, whatever swatches are picked; the
    // text colours are those of App/Theme.swift.
    func testEveryChoiceOfSwatchesReads() {
        for (dark, sw) in [(false, Swatches.light), (true, Swatches.dark)] {
            let (text, secondary): (UInt32, UInt32) = dark ? (0xF1EFEC, 0xA3A7AF) : (0x1E1F24, 0x6E6A64)
            for bg in sw.bg {
                for card in sw.card {
                    for accent in sw.accent {
                        let p = CustomTheme(dark: dark, bg: bg, card: card, accent: accent, word: sw.word[0]).palette
                        for back in [p.bg, p.card, p.panel, p.highlight] {
                            let name = "\(hex(bg)) \(hex(card)) \(hex(accent)) on \(hex(back))"
                            XCTAssertGreaterThanOrEqual(contrast(p.link, back), 4.5, name)
                            XCTAssertGreaterThanOrEqual(contrast(text, back), 4.5, name)
                            XCTAssertGreaterThanOrEqual(contrast(secondary, back), 3, name)
                        }
                    }
                }
            }
        }
    }

    func testTheChoiceAProgressFileCarries() throws {
        let r = repo()
        for o in fixture["choice"] as! [[String: Any]] {
            try Backup.import(file(o["prefs"] as! [String: Any]), into: r)
            let shown = r.prefs.palette(systemDark: o["systemDark"] as! Bool)
            let want = o["palette"] as? Int
            XCTAssertEqual(shown, want.map { themePalettes[$0] } ?? r.prefs.customTheme!.palette, o["why"] as! String)
        }
    }

    func testANewInstallFollowsTheSystem() {
        let r = repo()
        XCTAssertEqual(r.prefs.currentThemeMode, "auto")
        XCTAssertEqual(r.prefs.palette(systemDark: false), themePalettes[2])
        XCTAssertEqual(r.prefs.palette(systemDark: true), themePalettes[7])
    }

    // In the season of snow a phone that never picked a theme gets the fir branch; a theme picked
    // is kept, and with «Сезонное оформление» off or the snow gone it follows the system again.
    func testAPhoneThatNeverPickedGetsTheFirBranchInWinter() {
        var p = Prefs()
        Season.today = { Season.day("2026-12-20")! }
        XCTAssertEqual(p.currentThemeMode, "winter-fir")
        XCTAssertEqual(p.winterTheme, .fir)
        XCTAssertEqual(p.palette(systemDark: false), WinterTheme.palette)
        XCTAssertEqual(p.statTheme, WinterTheme.statBase + WinterTheme.allCases.firstIndex(of: .fir)!)
        p.seasonal = false
        XCTAssertEqual(p.currentThemeMode, "auto")
        p.seasonal = true
        Season.today = { Season.day("2027-03-01")! }
        XCTAssertEqual(p.currentThemeMode, "auto")
        Season.today = { Season.day("2027-02-01")! }
        // A palette picked before there were modes stays.
        p.theme = 5
        XCTAssertEqual(p.currentThemeMode, "palette")
        p.pickTheme("auto", 2)
        XCTAssertEqual(p.currentThemeMode, "auto")
    }

    func testAPickedPaletteStaysWhateverTheSystem() {
        var p = Prefs()
        p.pickTheme("palette", 2)
        XCTAssertEqual(p.palette(systemDark: true), themePalettes[2])
        p.pickTheme("palette", 6)
        XCTAssertEqual(p.palette(systemDark: false), themePalettes[6])
        p.pickTheme("auto", 2)
        XCTAssertEqual(p.palette(systemDark: true), themePalettes[7])
    }

    func testWinterAccentsReadOnCardsAndWhiteLabelsOnButtons() {
        let p = WinterTheme.palette
        XCTAssertGreaterThanOrEqual(contrast(0xFFFFFF, p.buttonFill), 4.5)
        XCTAssertGreaterThanOrEqual(contrast(p.accent, p.card), 4.5)
    }

    // The faint text (a mark that is off, a hint) on the dark card of the winter themes.
    func testWinterFaintTextReadsOnTheCard() {
        let p = WinterTheme.palette
        XCTAssertGreaterThanOrEqual(contrast(p.faint, p.card), 3.0)
    }

    func testWinterPaletteAndTitlesAreTheSharedOnes() {
        let winter = Fixtures.json("tests/winter-themes.json") as! [String: Any]
        XCTAssertEqual(WinterTheme.allCases.map(\.title), winter["titles"] as? [String])
        XCTAssertEqual(WinterTheme.allCases.map(\.glassFocus), winter["glassFocus"] as? [Int])
        let tile = winter["tile"] as! [String: Any]
        XCTAssertEqual(WinterTheme.tileShare, tile["share"] as? Double)
        XCTAssertEqual(WinterTheme.allCases.filter(\.tileBottom).map(\.rawValue), tile["bottom"] as? [String])
        let o = winter["palette"] as! [String: Any]
        let p = WinterTheme.palette
        XCTAssertEqual(p.name, o["name"] as? String)
        XCTAssertEqual(hex(p.bg), o["bg"] as? String)
        XCTAssertEqual(hex(p.card), o["card"] as? String)
        XCTAssertEqual(hex(p.accent), o["accent"] as? String)
        XCTAssertEqual(hex(p.word), o["word"] as? String)
        XCTAssertEqual(hex(p.highlight), o["highlight"] as? String)
        XCTAssertEqual(p.dark, o["dark"] as? Bool)
        XCTAssertEqual(hex(p.buttonFill), o["button"] as? String)
    }

    func testWinterChoiceTravelsWithTheProgressFile() throws {
        let winter = Fixtures.json("tests/winter-themes.json") as! [String: Any]
        XCTAssertEqual(WinterTheme.allCases.map(\.rawValue), winter["modes"] as? [String])
        XCTAssertEqual(WinterTheme.fallback, winter["fallback"] as? Int)
        let r = repo()
        for theme in WinterTheme.allCases {
            try Backup.import(file(["theme": WinterTheme.fallback, "themeMode": theme.rawValue]), into: r)
            XCTAssertEqual(r.prefs.winterTheme, theme)
            XCTAssertEqual(r.prefs.palette(systemDark: false), WinterTheme.palette)
            XCTAssertEqual(r.prefs.palette(systemDark: true), WinterTheme.palette)
            let saved = try JSONEncoder().encode(r.prefs)
            XCTAssertEqual(try JSONDecoder().decode(Prefs.self, from: saved).winterTheme, theme)
        }
        try Backup.import(file(["theme": WinterTheme.fallback, "themeMode": "winter-future"]), into: r)
        XCTAssertEqual(r.prefs.palette(systemDark: false), themePalettes[WinterTheme.fallback])
    }

    func testCustomThemeIsSavedWithTheNearestPalette() {
        let c = CustomTheme(dark: true, bg: 0x000000, card: 0x1E1E1E, accent: 0xF2B84B, word: 0xFFFFFF)
        var p = Prefs()
        p.saveCustomTheme(c)
        XCTAssertEqual(p.currentThemeMode, "custom")
        XCTAssertEqual(p.customTheme, c)
        XCTAssertEqual(p.theme, c.nearest)
        XCTAssertTrue(themePalettes[p.theme].dark)
        XCTAssertEqual(p.palette(systemDark: false), c.palette)
    }

    // The settings of the phone go through the store and come back after a restart.
    func testTheChoiceSurvivesARestart() {
        let store = Fixtures.tempStore()
        let r = Repo(store: store, words: Fixtures.words)
        let c = CustomTheme(dark: false, bg: 0xE9EEF6, card: 0xFFFFFF, accent: 0x2F5DA8, word: 0x1F3A5F)
        var p = r.prefs
        p.saveCustomTheme(c)
        r.prefs = p
        let again = Store(dir: store.dir)
        XCTAssertEqual(again.prefs.customTheme, c)
        XCTAssertEqual(again.prefs.currentThemeMode, "custom")
    }

    // What any version reads from a file this one saves: theme, a number of one of the eight
    // palettes. A string there would break the import of the iPhone app and every later start
    // of the Android one, which reads it with getInt.
    func testASavedFileGivesOlderVersionsAPalette() throws {
        let r = repo()
        let custom = CustomTheme(dark: false, bg: 0xE9EEF6, card: 0xFFFFFF, accent: 0x2F5DA8, word: 0x1F3A5F)
        let picks: [((inout Prefs) -> Void, Int)] = [({ $0.pickTheme("auto", 2) }, 2), ({ $0.pickTheme("palette", 4) }, 4),
                                                     ({ $0.saveCustomTheme(custom) }, 1)]
        for (pick, theme) in picks {
            var p = r.prefs
            pick(&p)
            r.prefs = p
            let out = try JSONSerialization.jsonObject(with: Backup.export(r)) as! [String: Any]
            let prefs = out["prefs"] as! [String: Any]
            XCTAssertEqual(prefs["theme"] as? Int, theme)
            XCTAssertTrue(themePalettes.indices.contains(prefs["theme"] as! Int))
            XCTAssertNil(prefs["theme"] as? String)
        }
    }

    func testASavedFileBringsTheChoiceBack() throws {
        let r = repo()
        let c = CustomTheme(dark: true, bg: 0x000000, card: 0x1E1E1E, accent: 0xF2B84B, word: 0xFFFFFF)
        var p = r.prefs
        p.saveCustomTheme(c)
        r.prefs = p
        let saved = try Backup.export(r)
        let other = repo()
        try Backup.import(saved, into: other)
        XCTAssertEqual(other.prefs.currentThemeMode, "custom")
        XCTAssertEqual(other.prefs.palette(systemDark: false), c.palette)
    }

    // tests/progress-sample.json, saved before there were modes, picks Ноћ: it replaces Своя.
    func testAnOldFileReplacesTheChoice() throws {
        let r = repo()
        var p = r.prefs
        p.saveCustomTheme(CustomTheme(dark: false, bg: 0xE9EEF6, card: 0xFFFFFF, accent: 0x2F5DA8, word: 0x1F3A5F))
        r.prefs = p
        try Backup.import(Data(contentsOf: Fixtures.root.appendingPathComponent("tests/progress-sample.json")), into: r)
        XCTAssertEqual(r.prefs.currentThemeMode, "palette")
        XCTAssertEqual(r.prefs.palette(systemDark: false), themePalettes[5])
    }

    func testBrokenColoursAreNoTheme() {
        XCTAssertNotNil(CustomTheme(dark: false, hex: ["#FFFFFF", "#FFFFFF", "#2F5DA8", "#000000"]))
        XCTAssertNil(CustomTheme(dark: false, hex: ["#FFFFFF", "#FFFFFF", "#2F5DA8", nil]))
        XCTAssertNil(CustomTheme(dark: false, hex: ["#FFFFFF", "white", "#2F5DA8", "#000000"]))
        XCTAssertNil(CustomTheme(dark: false, hex: ["#FFFFFF", "#FFFFFFF", "#2F5DA8", "#000000"]))
        XCTAssertNil(CustomTheme(dark: false, hex: ["#FFFFFF", "#+FFFFF", "#2F5DA8", "#000000"]))
    }
}
