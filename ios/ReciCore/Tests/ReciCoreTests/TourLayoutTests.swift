import Foundation
import XCTest
@testable import ReciCore

// The tips of a tour never cover each other, a target or an arrow, on the screens and font scales
// of tests/tour-layout.json, with the sizes of the texts by its model: the cases TourLayoutTest.kt
// and web/tests/tour-layout.test.mjs run, run on the port in TourLayout.swift.
final class TourLayoutTests: XCTestCase {
    private static let fixture = Fixtures.json("tests/tour-layout.json") as! [String: Any]
    private static let model = (fixture["model"] as! [String: Any]).mapValues { num($0) }
    private static let cases = fixture["cases"] as! [[String: Any]]

    private static func num(_ o: Any?) -> Double { (o as? NSNumber)?.doubleValue ?? 0 }

    // A block of text of n characters at a font scale, at most maxW wide with its padding.
    private static func lines(_ n: Double, _ scale: Double, _ maxW: Double) -> Double {
        let m = model
        return ceil(n / max(1, floor((maxW - 2 * m["padH"]!) / (m["charWidth"]! * scale))))
    }

    private static func tip(_ n: Double, _ scale: Double, _ maxW: Double) -> TourLayout.Size {
        let m = model
        return TourLayout.Size(min(maxW, n * m["charWidth"]! * scale + 2 * m["padH"]!), lines(n, scale, maxW) * m["lineHeight"]! * scale + 2 * m["padV"]!)
    }

    private static func main(_ texts: [Double], _ scale: Double, _ maxW: Double) -> TourLayout.Size {
        let m = model
        let blocks = texts.filter { $0 > 0 }
        let text = blocks.reduce(0) { $0 + lines($1, scale, maxW) * m["lineHeight"]! * scale }
            + m["between"]! * Double(max(0, blocks.count - 1)) + (blocks.isEmpty ? 0 : m["between"]!)
        return TourLayout.Size(maxW, 2 * m["padV"]! + text + m["buttons"]! * scale)
    }

    private static func area(_ c: [String: Any]) -> TourLayout.Area {
        let a = c["area"] as! [String: Any]
        return TourLayout.Area(w: num(a["w"]), h: num(a["h"]), top: num(a["top"]), bottom: num(a["bottom"]))
    }

    private static func place(_ c: [String: Any]) -> [TourLayout.Placement] {
        let scale = num(c["scale"])
        let tips = (c["tips"] as! [Any]).map(num)
        let mainText = num(c["main"])
        let anchors = (c["anchors"] as! [[Any]]).map { a in TourLayout.Box(num(a[0]), num(a[1]), num(a[2]), num(a[3])) }
        return TourLayout.place(area(c), anchors, tip: { i, w in tip(tips[i], scale, w) },
                                main: { w, merged in main([mainText] + merged.map { tips[$0] }, scale, w) }, lone: c["lone"] as? Bool ?? false)
    }

    private static let placed: [String: [TourLayout.Placement]] = {
        var out: [String: [TourLayout.Placement]] = [:]
        for c in cases { out[c["name"] as! String] = place(c) }
        return out
    }()

    func testNothingIsOverAnythingElseOnAnyScreen() {
        for c in Self.cases {
            let name = c["name"] as! String
            for (n, p) in Self.placed[name]!.enumerated() {
                XCTAssertEqual(TourLayout.problems(Self.area(c), p), [], "\(name), screen \(n + 1)")
            }
        }
    }

    func testEveryTargetIsShownOnceInItsOrder() {
        for c in Self.cases {
            let name = c["name"] as! String
            let all = Self.placed[name]!.flatMap(\.targets)
            let count = (c["anchors"] as! [Any]).count
            XCTAssertEqual(all.count, count, name)
            XCTAssertEqual(Set(all).sorted(), Array(0..<count), name)
        }
    }

    func testAnOrdinaryPhoneShowsEachStepOnOneScreen() {
        let ordinary = Self.cases.filter { $0["oneScreen"] as? Bool == true }
        XCTAssertGreaterThanOrEqual(ordinary.count, 12, "the fixture has ordinary phones")
        for c in ordinary { XCTAssertEqual(Self.placed[c["name"] as! String]!.count, 1, c["name"] as! String) }
    }

    func testALoneTipIsToldInTheMainTip() {
        for c in Self.cases where c["lone"] as? Bool == true {
            XCTAssertEqual(Self.placed[c["name"] as! String]!.map(\.merged), [[0]], c["name"] as! String)
        }
    }

    // The largest font on the smallest phone still shows every target, some of them on further
    // screens or in the main tip.
    func testTheLargestFontOnTheSmallestPhoneSplitsTheStep() {
        XCTAssertGreaterThan(Self.placed["320x568 x2 card 1"]!.count, 1)
    }

    func testASegmentRunsThroughABoxOnlyInsideIt() {
        let b = TourLayout.Box(10, 10, 20, 20)
        XCTAssertTrue(TourLayout.cuts(.init(0, 15), .init(30, 15), b))
        XCTAssertFalse(TourLayout.cuts(.init(0, 10), .init(30, 10), b))
        XCTAssertFalse(TourLayout.cuts(.init(0, 0), .init(9, 30), b))
    }

    // A tip after a skip off the card has no target: the main tip alone, at the bottom.
    func testAStepWithNoTargetIsTheMainTipAlone() {
        let ar = TourLayout.Area(w: 360, h: 640, top: 24, bottom: 24)
        let all = TourLayout.place(ar, [], tip: { _, _ in .init(0, 0) }, main: { w, _ in .init(w, 100) })
        XCTAssertEqual(all.count, 1)
        XCTAssertEqual(all[0].targets, [])
        XCTAssertEqual(TourLayout.problems(ar, all[0]), [])
        XCTAssertEqual(all[0].main.b, 640 - 24 - TourLayout.margin)
    }

    // How far the middle of an arrow is from the straight line between its ends.
    private static func bulge(_ a: TourLayout.Arrow) -> Double {
        hypot(a.via.x - (a.from.x + a.to.x) / 2, a.via.y - (a.from.y + a.to.y) / 2) / 2
    }

    func testALoneTipToldInTheMainTipSitsNextToItsTarget() {
        for c in Self.cases {
            let name = c["name"] as! String
            for p in Self.placed[name]! where p.rings.count == 1 && p.tips[0] == nil {
                let r = p.rings[0]
                XCTAssertTrue(abs(p.main.t - r.b - TourLayout.gap) < 0.01 || abs(r.t - p.main.b - TourLayout.gap) < 0.01, name)
            }
        }
    }

    func testNearlyEveryArrowGoesAlmostStraight() {
        let arrows = Self.placed.values.flatMap { $0.flatMap(\.arrows) }
        XCTAssertGreaterThanOrEqual(Double(arrows.filter { Self.bulge($0) <= 5.01 }.count), 0.9 * Double(arrows.count))
    }

    func testAnArrowWithNothingInItsWayGoesAlmostStraightOntoTheFlatEdgeOfTheRing() {
        let ar = TourLayout.Area(w: 390, h: 844)
        for (x, y) in [(40.0, 60.0), (250.0, 60.0), (40.0, 700.0), (300.0, 700.0)] {
            let all = TourLayout.place(ar, [TourLayout.Box(x, y, x + 60, y + 44)], tip: { _, _ in .init(0, 0) }, main: { w, _ in .init(w, 120) }, lone: true)
            XCTAssertEqual(all.count, 1)
            let a = all[0].arrows[0], r = all[0].rings[0]
            let inset = min(TourLayout.corner, r.h / 2)
            XCTAssertLessThanOrEqual(Self.bulge(a), 5.01, "\(x),\(y)")
            XCTAssertTrue(a.to.x >= r.l + inset - 0.01 && a.to.x <= r.r - inset + 0.01, "\(x),\(y)")
            XCTAssertEqual(TourLayout.problems(ar, all[0]), [])
        }
    }
}
