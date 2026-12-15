import ReciCore
import SwiftUI
import UIKit

// The seasonal look of the card screen (ReciCore Season.swift), drawn as web/js/season.js and
// ui/SeasonLook.kt of Android draw it: a drift of snow on the top edge of the card, a garland
// under it at New Year, three small snowflakes under the card and small piles of snow on the top
// edges of the chip of the words and of the answers (the buttons beside the chip have no surface
// here to lie on). It lies only in the gaps between them and in the top padding of the card,
// takes no taps and is hidden from VoiceOver.
enum SeasonDay {
    // UI tests run on a summer day, whatever the day: none meets the snow in winter unless it asks
    // for a day with "-uitest-today YYYY-MM-DD".
    static var today: Date {
        let args = ProcessInfo.processInfo.arguments
        if let i = args.firstIndex(of: "-uitest-today"), i + 1 < args.count, let d = Season.day(args[i + 1]) { return d }
        if args.contains(where: { $0.hasPrefix("-uitest") }) { return Season.day("2026-07-01")! }
        return Date()
    }

    // The UI tests leave the icon as it is, as its alert would stand over the screen, unless one
    // asks for the switch with "-uitest-icon".
    static var switchesIcon: Bool {
        let args = ProcessInfo.processInfo.arguments
        return !args.contains(where: { $0.hasPrefix("-uitest") }) || args.contains("-uitest-icon")
    }

    // The parts are hidden from VoiceOver; the UI tests see them, to find where they lie.
    static let exposed = ProcessInfo.processInfo.arguments.contains { $0.hasPrefix("-uitest") }

    // The alternate icons of the built app, as its Info.plist lists them: what the UI tests check
    // the build against.
    static var alternateIcons: [String] {
        let icons = Bundle.main.object(forInfoDictionaryKey: "CFBundleIcons") as? [String: Any]
        let names = (icons?["CFBundleAlternateIcons"] as? [String: Any])?.keys
        return names.map { $0.sorted() } ?? []
    }

    @MainActor private static var switching = false

    // Puts up the icon of the season, if the phone shows another. The system says so in an alert
    // of its own; an icon it refused is asked for again the next time the app comes up.
    @MainActor static func showIcon(_ season: Season) {
        let app = UIApplication.shared
        guard switchesIcon, app.supportsAlternateIcons, !switching,
              let change = season.iconChange(from: app.alternateIconName) else { return }
        switching = true
        app.setAlternateIconName(change.isEmpty ? nil : change) { _ in
            Task { @MainActor in switching = false }
        }
    }
}

// A seeded random of the same numbers on every platform, for the same drift.
private struct Seeded {
    var seed: Int64 = 11
    init(_ seed: Int64 = 11) { self.seed = seed }
    mutating func next() -> CGFloat {
        seed = seed * 16807 % 2147483647
        return CGFloat(seed) / 2147483647
    }
}

// The drift on the top edge of a card w wide: `above` over the edge, the lower edge 3.5 under it
// with drips of at most 8 onto the card, whose text starts 16 or more below and whose star 10
// below. The ends lie on the rounded corners. From the top of the drift. With a garland the drips
// give way to small lumps at the points where its wire hangs (`pins`, from the left of the card):
// there and at its ends the drift comes down to seasonPinned under the edge, and no lower.
let seasonPinned: CGFloat = 5

func seasonDrift(_ w: CGFloat, _ above: CGFloat, pins: [CGFloat]? = nil) -> Path {
    var r = Seeded()
    let e = above
    let t = { (x: CGFloat) in 2.5 + (above - 3) * pow(sin(.pi * x / w), 0.6) }
    var p = Path()
    var x: CGFloat = 14
    p.move(to: CGPoint(x: 12, y: e + 5))
    p.addQuadCurve(to: CGPoint(x: x, y: e - t(x)), control: CGPoint(x: 12, y: e - 2))
    while x < w - 40 {
        let nx = min(x + 26 + r.next() * 26, w - 16)
        let mx = (x + nx) / 2
        let cy = max(0.3, e - t(mx) - 1.5 - r.next() * 2)
        p.addQuadCurve(to: CGPoint(x: nx, y: e - t(nx)), control: CGPoint(x: mx, y: cy))
        x = nx
    }
    p.addQuadCurve(to: CGPoint(x: w - 12, y: e + 5), control: CGPoint(x: w - 12, y: e - 2))
    if let pins {
        // Shallow scallops, at most 24 wide, between the lumps that hold the wire.
        func edge(_ from: CGFloat, _ to: CGFloat) {
            let k = max(1, Int(((from - to) / 24).rounded(.up)))
            let s = (from - to) / CGFloat(k)
            for i in 1...k {
                p.addQuadCurve(to: CGPoint(x: from - CGFloat(i) * s, y: e + 3.5), control: CGPoint(x: from - (CGFloat(i) - 0.5) * s, y: e + 5))
            }
        }
        var at = w - 16
        for pin in pins.reversed() {
            edge(at, pin + 4)
            p.addQuadCurve(to: CGPoint(x: pin - 4, y: e + 3.5), control: CGPoint(x: pin, y: e + 2 * seasonPinned - 3.5))
            at = pin - 4
        }
        edge(at, 16)
        p.closeSubpath()
        return p
    }
    var bx = w - 16
    while bx > 18 {
        let drip = r.next() < 0.3
        let nx = max(bx - (drip ? 8 : 14 + r.next() * 10), 16)
        let depth = drip ? 7 + r.next() : 5
        p.addQuadCurve(to: CGPoint(x: nx, y: e + 3.5), control: CGPoint(x: (bx + nx) / 2, y: e + depth))
        bx = nx
    }
    p.closeSubpath()
    return p
}

// A pile of snow w wide and at most h high lying on a flat top edge, from the left end of the
// pile: thicker to the left and tapering to the right, with a lump here and there, unlike from
// pile to pile (`seed`). The bottom lies on the edge at y = h. `fill` is the whole pile, `edge`
// its top outline only, so no line runs along the surface it lies on.
func seasonCap(_ w: CGFloat, _ h: CGFloat, seed: Int64) -> (fill: Path, edge: Path) {
    var r = Seeded(seed)
    let n = max(4, Int((w / 9).rounded()))
    var xs = [CGFloat](repeating: 0, count: n + 1), ys = [CGFloat](repeating: h, count: n + 1)
    for i in 1..<n {
        let u = CGFloat(i) / CGFloat(n)
        let f = pow(sin(.pi * pow(u, 0.6)), 0.6)
        let a = 0.12 * r.next()
        let lump: CGFloat = r.next() < 0.3 ? 0.2 : 0
        xs[i] = w * u
        ys[i] = h - min(h, h * f * (0.75 + a + lump))
    }
    xs[n] = w
    var edge = Path()
    edge.move(to: CGPoint(x: 0, y: h))
    for i in 1..<n {
        let to = i + 1 < n ? CGPoint(x: (xs[i] + xs[i + 1]) / 2, y: (ys[i] + ys[i + 1]) / 2) : CGPoint(x: w, y: h)
        edge.addQuadCurve(to: to, control: CGPoint(x: xs[i], y: ys[i]))
    }
    var fill = edge
    fill.closeSubpath()
    return (fill, edge)
}

// The garland from the left corner of a card w wide to short of its star: the points where its
// wire hangs, from the left of the card. A light hangs in the middle of each span.
func seasonGarlandPins(_ w: CGFloat) -> [CGFloat] {
    let x0: CGFloat = 24, x1 = w - 62
    let n = max(3, Int(((x1 - x0) / 38).rounded()))
    return (0...n).map { x0 + CGFloat($0) * (x1 - x0) / CGFloat(n) }
}

// A six-armed snowflake of size s in a box of that size.
func seasonFlake(_ s: CGFloat) -> Path {
    var p = Path()
    let r = s / 2
    for k in 0..<6 {
        let a = CGFloat.pi / 3 * CGFloat(k) + .pi / 2
        p.move(to: CGPoint(x: r, y: r))
        p.addLine(to: CGPoint(x: r + r * cos(a), y: r - r * sin(a)))
        if s >= 6 {
            let bx = r + r * 0.55 * cos(a), by = r - r * 0.55 * sin(a)
            for side in [-1.0, 1.0] as [CGFloat] {
                let b = a + side * .pi / 4
                p.move(to: CGPoint(x: bx, y: by))
                p.addLine(to: CGPoint(x: bx + r * 0.4 * cos(b), y: by - r * 0.4 * sin(b)))
            }
        }
    }
    return p
}

private struct SeasonColors {
    let top, low, edge, shadow, flake, wire: Color
    let lights: [Color]

    init(dark: Bool) {
        top = Color(hex: dark ? 0xF4F8FC : 0xFFFFFF)
        low = Color(hex: dark ? 0xBFD1E1 : 0xC9DCEB)
        edge = Color(hex: dark ? 0x8FA7BC : 0x7E9CB6)
        shadow = dark ? .black.opacity(0.55) : Color(hex: 0x28465F).opacity(0.3)
        flake = Color(hex: dark ? 0xB4D2EC : 0x5F8DB8)
        wire = Color(hex: dark ? 0x8A939C : 0x6E7780)
        lights = (dark ? [0xFF7A6E, 0xFFD866, 0x7CC4FF, 0x8FE08F] as [UInt32] : [0xE5483D, 0xE8B020, 0x3C8FE0, 0x3FA34D]).map { Color(hex: $0) }
    }
}

// Each part is a view of its own, so that the UI tests find where it lies: placed by padding in
// the layout, which its frame on the screen follows.
private extension View {
    func seasonPart(_ id: String, at x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat) -> some View {
        frame(width: w, height: h)
            .accessibilityElement()
            .accessibilityLabel(SeasonDay.exposed ? id : "")
            .accessibilityIdentifier(id)
            .accessibilityHidden(!SeasonDay.exposed)
            .padding(.leading, max(0, x)).padding(.top, max(0, y))
    }
}

// Laid over the card with its padding: `pad` above and below the card, 14 at its sides. `above`
// is the room under the top bar, `below` the gap under the card down to what comes next.
struct SeasonLook: View {
    let season: Season
    let dark: Bool
    let pad: CGFloat
    let above: CGFloat
    let below: CGFloat

    var body: some View {
        // For the UI tests only: the alternate icons of the build.
        if SeasonDay.exposed {
            Color.clear.frame(width: 1, height: 1)
                .accessibilityElement()
                .accessibilityLabel(SeasonDay.alternateIcons.joined(separator: ","))
                .accessibilityIdentifier("season.icons")
        }
        if season != Season.none {
            GeometryReader { g in
                let c = SeasonColors(dark: dark)
                let w = g.size.width - 28
                let up = min(max(above, 3), 12)
                let cardBottom = g.size.height - pad
                ZStack(alignment: .topLeading) {
                    let pins = season == .garland ? seasonGarlandPins(w) : nil
                    // Down to the drips, or to the lumps that hold the garland, and the half of the outline.
                    let deep = (pins != nil ? seasonPinned : 8) + 0.75
                    let drift = seasonDrift(w, up, pins: pins)
                    ZStack {
                        drift.offsetBy(dx: 0, dy: 1).fill(c.shadow)
                        drift.fill(LinearGradient(colors: [c.top, c.low], startPoint: .top, endPoint: .bottom))
                        drift.stroke(c.edge, lineWidth: 1.5)
                    }
                    .seasonPart("season.drift", at: 14, pad - up, w, up + deep)
                    if let pins, let x0 = pins.first, let x1 = pins.last {
                        // A quarter larger where the top padding of the card is 22.
                        let k: CGFloat = pad >= 8 ? 1.25 : 1
                        garland(pins.map { $0 - x0 }, k, c).seasonPart("season.garland", at: 14 + x0, pad + deep, x1 - x0, 0.5 + 7.9 * k)
                    }
                    // Three snowflakes in the right part of the gap under the card, in its middle, 4pt at least.
                    let s = min(10, below - 4)
                    if s >= 4 {
                        let flakes: [(CGFloat, CGFloat)] = [(0.68, s), (0.79, max(4, s - 2)), (0.9, max(4, s - 1))]
                        ForEach(flakes.indices, id: \.self) { i in
                            let f = flakes[i]
                            seasonFlake(f.1).stroke(c.flake, style: StrokeStyle(lineWidth: 1.3, lineCap: .round))
                                .seasonPart("season.flake", at: 14 + w * f.0 - f.1 / 2, cardBottom + below / 2 - f.1 / 2, f.1, f.1)
                        }
                    }
                }
                .frame(width: g.size.width, height: g.size.height, alignment: .topLeading)
            }
            .allowsHitTesting(false)
        }
    }

    // The wire hangs from the lumps of the drift, its top on their outline; the lights hang below
    // it over the top padding of the card: their bottom is 0.5 + 7.9k under the wire's top, their
    // glow 0.9k lower, past the box of the part.
    private func garland(_ pins: [CGFloat], _ k: CGFloat, _ c: SeasonColors) -> some View {
        let y = { (v: CGFloat) in 0.5 + v * k }
        return Canvas { ctx, _ in
            var wire = Path()
            wire.move(to: CGPoint(x: pins[0], y: 0.5))
            for i in 0..<(pins.count - 1) {
                wire.addQuadCurve(to: CGPoint(x: pins[i + 1], y: 0.5), control: CGPoint(x: (pins[i] + pins[i + 1]) / 2, y: y(3.5)))
            }
            ctx.stroke(wire, with: .color(c.wire), lineWidth: 1)
            for i in 0..<(pins.count - 1) {
                let mx = (pins[i] + pins[i + 1]) / 2
                let color = c.lights[i % 4]
                ctx.fill(Path(CGRect(x: mx - 1.4 * k, y: y(1.2), width: 2.8 * k, height: 1.8 * k)), with: .color(c.wire))
                ctx.fill(Path(ellipseIn: CGRect(x: mx - 3.3 * k, y: y(5.2) - 3.6 * k, width: 6.6 * k, height: 7.2 * k)), with: .color(color.opacity(0.35)))
                ctx.fill(Path(ellipseIn: CGRect(x: mx - 2.3 * k, y: y(5.2) - 2.7 * k, width: 4.6 * k, height: 5.4 * k)), with: .color(color))
            }
        }
        .frame(width: pins[pins.count - 1], height: y(8.8))
        .frame(width: pins[pins.count - 1], height: y(7.9), alignment: .top)
    }
}

// Where the surfaces of the card screen lie that snow may lie on, and what lies over them, in
// the space of the card screen ("season").
struct SeasonHosts: PreferenceKey {
    static let defaultValue: [String: CGRect] = [:]
    static func reduce(value: inout [String: CGRect], nextValue: () -> [String: CGRect]) {
        value.merge(nextValue()) { $1 }
    }
}

extension View {
    // Marks a surface for the snow of the season.
    func seasonHost(_ id: String) -> some View {
        background(GeometryReader { g in Color.clear.preference(key: SeasonHosts.self, value: [id: g.frame(in: .named("season"))]) })
    }
}

// The piles of snow on the top edges of the chip of the words and of the answers: on the
// straight part of each edge (the ends of both are round), within the room over it (to the top
// of the top bar, or 3pt short of the card or the notice over the answers), left of the
// snowflakes. Laid over the whole card screen; each pile's bottom lies on its edge.
struct SeasonCaps: View {
    let season: Season
    let dark: Bool
    let hosts: [String: CGRect]

    // On what, from where and how far along the straight part of its top edge, how high at
    // most, and the seed that makes each pile unlike the others.
    private static let caps: [(on: String, from: CGFloat, len: CGFloat, most: CGFloat, seed: Int64)] = [
        ("deck", 0.06, 0.62, 8, 3),
        ("marks", 0, 0.45, 9, 13),
    ]

    var body: some View {
        if season != Season.none {
            let c = SeasonColors(dark: dark)
            ZStack(alignment: .topLeading) {
                ForEach(Self.caps.indices, id: \.self) { i in
                    if let p = place(Self.caps[i]) {
                        let shape = seasonCap(p.width, p.height, seed: Self.caps[i].seed)
                        ZStack {
                            shape.fill.fill(LinearGradient(colors: [c.top, c.low], startPoint: .top, endPoint: .bottom))
                            shape.edge.stroke(c.edge, style: StrokeStyle(lineWidth: 1.3, lineCap: .round))
                        }
                        .seasonPart("season.cap", at: p.minX, p.minY, p.width, p.height)
                    }
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .allowsHitTesting(false)
        }
    }

    private func place(_ cap: (on: String, from: CGFloat, len: CGFloat, most: CGFloat, seed: Int64)) -> CGRect? {
        guard let b = hosts[cap.on] else { return nil }
        let rad = b.height / 2
        let straight = b.width - 2 * rad
        let x0 = b.minX + rad + cap.from * straight
        var x1 = x0 + cap.len * straight
        let card = hosts["card"]
        if cap.on == "marks", let card { x1 = min(x1, card.minX + card.width * 0.68 - 13) }
        let over: CGFloat?
        if cap.on == "marks" {
            over = [card, hosts["notice"]].compactMap { $0 }.filter { $0.maxY <= b.minY + 0.5 }.map(\.maxY).max()
        } else {
            over = hosts["bar"]?.minY
        }
        guard let over else { return nil }
        let h = min(cap.most, b.minY - over - (cap.on == "marks" ? 3 : 1))
        guard x1 - x0 >= 8, h >= 2.5 else { return nil }
        return CGRect(x: x0, y: b.minY - h, width: x1 - x0, height: h)
    }
}
