import Foundation
import XCTest
@testable import ReciCore

// Авто and the palettes by tests/themes.json, which ThemeTest.kt and web/tests/themes.test.mjs run
// too, and how the choice travels to the versions before it.
final class ThemeTests: XCTestCase {
    private let fixture = Fixtures.json("tests/themes.json") as! [String: Any]

    private func hex(_ c: UInt32) -> String { String(format: "#%06X", c) }

    // WCAG 2 contrast ratio of two colours 0xRRGGBB.
    private func contrast(_ a: UInt32, _ b: UInt32) -> Double {
        let (x, y) = (max(ThemeColors.luminance(a), ThemeColors.luminance(b)), min(ThemeColors.luminance(a), ThemeColors.luminance(b)))
        return (x + 0.05) / (y + 0.05)
    }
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

    func testTheChoiceAProgressFileCarries() throws {
        let r = repo()
        for o in fixture["choice"] as! [[String: Any]] {
            try Backup.import(file(o["prefs"] as! [String: Any]), into: r)
            XCTAssertEqual(r.prefs.palette(systemDark: o["systemDark"] as! Bool), themePalettes[o["palette"] as! Int], o["why"] as! String)
        }
    }

    func testANewInstallFollowsTheSystem() {
        let r = repo()
        XCTAssertEqual(r.prefs.currentThemeMode, "auto")
        XCTAssertEqual(r.prefs.palette(systemDark: false), themePalettes[2])
        XCTAssertEqual(r.prefs.palette(systemDark: true), themePalettes[7])
    }

    // In the season of snow a phone that never picked a theme gets the fir branch; a theme picked
    // is kept, and with the snow gone it follows the system again.
    func testAPhoneThatNeverPickedGetsTheFirBranchInWinter() {
        var p = Prefs()
        Season.today = { Season.day("2026-12-20")! }
        XCTAssertEqual(p.currentThemeMode, "winter-fir")
        XCTAssertEqual(p.winterTheme, .fir)
        XCTAssertEqual(p.palette(systemDark: false), WinterTheme.palette)
        XCTAssertEqual(p.statTheme, WinterTheme.statBase + WinterTheme.allCases.firstIndex(of: .fir)!)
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

    func testWinterAccentsReadOnCards() {
        let p = WinterTheme.palette
        XCTAssertGreaterThanOrEqual(contrast(p.accent, p.card), 4.5)
    }

    // The dimmed screen under a tip, as Scrim in App/Tour.swift leaves it.
    private func dimmed(_ c: UInt32) -> UInt32 {
        func channel(_ shift: UInt32, _ scrim: Double) -> UInt32 {
            let v = Double((c >> shift) & 0xFF)
            return UInt32((0.42 * v + 0.58 * scrim).rounded()) << shift
        }
        return channel(16, 0x0C) | channel(8, 0x11) | channel(0, 0x0E)
    }

    func testALabelReadsOnTheButtonsAndTheMarksInEveryThemeAndTheEdgeOfATipStandsOutInTheDarkOnes() {
        let all = themePalettes + [WinterTheme.palette]
        let tour = fixture["tour"] as! [[String: String]]
        XCTAssertEqual(all.map(\.name), tour.map { $0["name"]! })
        for (p, o) in zip(all, tour) {
            XCTAssertEqual([hex(p.buttonFill), hex(p.buttonLabel), hex(p.tourEdge)], [o["fill"]!, o["label"]!, o["edge"]!], p.name)
            for (label, fill) in [(p.buttonLabel, p.buttonFill), (p.markLabel, p.known), (p.markLabel, p.secondary)] {
                XCTAssertGreaterThanOrEqual(contrast(label, fill), 4.5, "\(p.name): \(hex(label)) on \(hex(fill))")
            }
            if p.dark {
                for under in [p.bg, p.card] { XCTAssertGreaterThanOrEqual(contrast(p.tourEdge, dimmed(under)), 3.0, p.name) }
            }
        }
    }

    func testTheEdgesOfTheCellsOfTheSnakeAreTheSharedOnesAndStandOut() {
        let all = themePalettes + [WinterTheme.palette]
        let snake = fixture["snake"] as! [[String: String]]
        XCTAssertEqual(all.map(\.name), snake.map { $0["name"]! })
        for (p, o) in zip(all, snake) {
            XCTAssertEqual([hex(p.chosenEdge), hex(p.finishedEdge)], [o["chosen"]!, o["finished"]!], p.name)
            for (edge, fill) in [(p.chosenEdge, p.buttonFill), (p.finishedEdge, p.known)] { XCTAssertGreaterThanOrEqual(contrast(edge, fill), 1.5, p.name) }
        }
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

    // The settings of the phone go through the store and come back after a restart.
    func testTheChoiceSurvivesARestart() {
        let store = Fixtures.tempStore()
        let r = Repo(store: store, words: Fixtures.words)
        var p = r.prefs
        p.pickTheme("palette", 4)
        r.prefs = p
        let again = Store(dir: store.dir)
        XCTAssertEqual(again.prefs.currentThemeMode, "palette")
        XCTAssertEqual(again.prefs.theme, 4)
    }

    // What any version reads from a file this one saves: theme, a number of one of the eight
    // palettes. A string there would break the import of the iPhone app and every later start
    // of the Android one, which reads it with getInt.
    func testASavedFileGivesOlderVersionsAPalette() throws {
        let r = repo()
        for (mode, theme) in [("auto", 2), ("palette", 4)] {
            var p = r.prefs
            p.pickTheme(mode, theme)
            r.prefs = p
            let out = try JSONSerialization.jsonObject(with: Backup.export(r)) as! [String: Any]
            let prefs = out["prefs"] as! [String: Any]
            XCTAssertEqual(prefs["theme"] as? Int, theme)
            XCTAssertTrue(themePalettes.indices.contains(prefs["theme"] as! Int))
            XCTAssertNil(prefs["theme"] as? String)
        }
    }

    // Своя тема, gone after 2.14: a phone or a file that kept it shows the palette stored with it
    // for older versions, the one nearest to its colours, and counts it so in the statistics; its
    // colours go into no file.
    func testOwnThemeOfAnOlderVersionGivesThePaletteNearestToIt() throws {
        let own: [String: Any] = ["theme": 5, "themeMode": "custom", "customDark": true, "customBg": "#000000",
                                  "customCard": "#1E1E1E", "customAccent": "#F2B84B", "customWord": "#FFFFFF"]
        let r = repo()
        try Backup.import(file(own), into: r)
        XCTAssertEqual(r.prefs.palette(systemDark: false), themePalettes[5])
        XCTAssertEqual(r.prefs.palette(systemDark: true), themePalettes[5])
        XCTAssertEqual(r.prefs.statTheme, 5)
        let out = try JSONSerialization.jsonObject(with: Backup.export(r)) as! [String: Any]
        let prefs = out["prefs"] as! [String: Any]
        XCTAssertEqual(prefs["theme"] as? Int, 5)
        XCTAssertEqual(prefs["themeMode"] as? String, "custom")
        XCTAssertEqual(prefs.keys.filter { $0.hasPrefix("custom") }, [])
        // Kept on this phone by 2.14.
        let store = Fixtures.tempStore()
        var stored = own
        stored["theme"] = 6
        stored["customDark"] = false
        try FileManager.default.createDirectory(at: store.dir, withIntermediateDirectories: true)
        try JSONSerialization.data(withJSONObject: stored).write(to: store.dir.appendingPathComponent("prefs.json"))
        let again = Store(dir: store.dir)
        XCTAssertEqual(again.prefs.palette(systemDark: false), themePalettes[6])
        XCTAssertEqual(again.prefs.statTheme, 6)
    }

    // tests/progress-sample.json, saved before there were modes, picks Ноћ.
    func testAnOldFileReplacesTheChoice() throws {
        let r = repo()
        var p = r.prefs
        p.pickTheme("palette", 1)
        r.prefs = p
        try Backup.import(Data(contentsOf: Fixtures.root.appendingPathComponent("tests/progress-sample.json")), into: r)
        XCTAssertEqual(r.prefs.currentThemeMode, "palette")
        XCTAssertEqual(r.prefs.palette(systemDark: false), themePalettes[5])
    }
}
