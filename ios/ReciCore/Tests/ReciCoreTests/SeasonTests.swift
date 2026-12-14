import Foundation
import XCTest
@testable import ReciCore

// The season of a date by tests/seasons.json, which season.test.mjs and SeasonTest.kt read too,
// the setting that turns it off and the icon each season asks for.
final class SeasonTests: XCTestCase {
    private var dates: [(String, String)] {
        let o = Fixtures.json("tests/seasons.json") as! [String: Any]
        return (o["dates"] as! [[String]]).map { ($0[0], $0[1]) }
    }

    func testEachDateOfTheFixtureGetsItsSeason() {
        XCTAssertGreaterThan(dates.count, 15)
        for (date, season) in dates {
            let p = date.split(separator: "-").map { Int($0)! }
            XCTAssertEqual(Season.of(year: p[0], month: p[1], day: p[2]).rawValue, season, date)
            XCTAssertEqual(Season.of(Season.day(date)!).rawValue, season, date)
        }
    }

    // The day of a moment is the one of the phone's time zone.
    func testTheDayIsTheOneOfThePhone() {
        var belgrade = Calendar(identifier: .gregorian)
        belgrade.timeZone = TimeZone(identifier: "Europe/Belgrade")!
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(identifier: "UTC")!
        // 30 November 23:30 UTC is already 1 December in Belgrade.
        let moment = utc.date(from: DateComponents(year: 2026, month: 11, day: 30, hour: 23, minute: 30))!
        XCTAssertEqual(Season.of(moment, calendar: utc), Season.none)
        XCTAssertEqual(Season.of(moment, calendar: belgrade), Season.snow)
    }

    func testTheSettingOffShowsNoSeason() {
        var prefs = Prefs()
        XCTAssertTrue(prefs.seasonal)
        for (date, season) in dates {
            prefs.seasonal = true
            XCTAssertEqual(Season.current(prefs, on: Season.day(date)!).rawValue, season, date)
            prefs.seasonal = false
            XCTAssertEqual(Season.current(prefs, on: Season.day(date)!), Season.none, date)
        }
    }

    func testTheSettingGoesWithTheProgressFile() throws {
        var prefs = Prefs()
        prefs.seasonal = false
        let data = try JSONEncoder().encode(prefs)
        XCTAssertEqual((try JSONSerialization.jsonObject(with: data) as! [String: Any])["seasonal"] as? Bool, false)
        XCTAssertEqual(try JSONDecoder().decode(Prefs.self, from: data).seasonal, false)
        // A file of an earlier version has none: the look is on.
        XCTAssertEqual(try JSONDecoder().decode(Prefs.self, from: Data("{}".utf8)).seasonal, true)
    }

    func testEachSeasonAsksForItsIconOnlyWhenAnotherIsShown() {
        XCTAssertEqual(Season.none.iconName, nil)
        XCTAssertEqual(Season.snow.iconName, "AppIconSnow")
        XCTAssertEqual(Season.garland.iconName, "AppIconGarland")
        for season in Season.allCases {
            for shown in [nil, "AppIconSnow", "AppIconGarland"] as [String?] {
                let change = season.iconChange(from: shown)
                if shown == season.iconName {
                    XCTAssertNil(change, "\(season) over \(shown ?? "the usual")")
                } else {
                    XCTAssertEqual(change, season.iconName ?? "", "\(season) over \(shown ?? "the usual")")
                }
            }
        }
    }

    // The icons the app may ask for are in the asset catalogue, as the build of the app takes
    // them (project.yml lists them for it).
    func testTheIconsOfTheSeasonsAreThere() throws {
        let catalogue = Fixtures.root.appendingPathComponent("ios/App/Assets.xcassets")
        let project = try String(contentsOf: Fixtures.root.appendingPathComponent("ios/project.yml"), encoding: .utf8)
        for name in Season.allCases.compactMap(\.iconName) {
            let set = catalogue.appendingPathComponent("\(name).appiconset")
            XCTAssertTrue(FileManager.default.fileExists(atPath: set.appendingPathComponent("Contents.json").path), name)
            XCTAssertTrue(FileManager.default.fileExists(atPath: set.appendingPathComponent("icon-1024.png").path), name)
            XCTAssertTrue(project.contains(name), "project.yml does not name \(name)")
        }
    }
}
