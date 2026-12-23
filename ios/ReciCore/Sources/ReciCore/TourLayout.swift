import Foundation

// Where the tips of a step of a tour go, on any screen and with any font size: the main tip with
// the buttons, a tip for each target with an arrow to the ring around it. No tip covers another
// tip, a ring or an arrow, and no arrow crosses another or runs over a tip or a ring.
//
// A pure function in points, with the sizes of the texts asked through `tip` and `main`, so that
// the unit test runs it on tests/tour-layout.json, the fixture TourLayout.kt and
// web/js/tour-layout.js run too. What does not fit on one screen is split: targets go to further
// screens of the step, and a target whose tip fits nowhere has its text told in the main tip,
// with the arrow from there.
public enum TourLayout {
    // From the edges of the safe area.
    public static let margin = 16.0
    // The ring around a target, outside it.
    public static let ring = 6.0
    // Between a tip and the ring of its target: room for the arrow.
    public static let gap = 24.0
    // Between any two things placed.
    public static let space = 8.0
    // The main tip on a wide screen keeps a reading width.
    public static let mainMax = 480.0
    // A tip beside its target takes at most this share of the width.
    public static let side = 0.6
    public static let minArrow = 16.0
    // The largest corner radius of a ring as drawn: an arrow ends on the straight part of its edge.
    public static let corner = 22.0
    // How far the middle of a finished arrow leaves the straight line: a share of its length, at
    // most a few points.
    static let bend = 0.06
    static let bulge = 5.0
    static let step = 8.0
    static let segments = 12
    // The widths of a tip under or over its target, as shares of the inner width.
    static let widths = [0.8, 0.6, 1.0]
    // The places tried for each tip, and the arrows an attempt may try in all.
    static let tries = 4
    static let budgetMax = 20000
    static let eps = 0.5

    public struct Pt: Equatable {
        public var x: Double
        public var y: Double
        public init(_ x: Double, _ y: Double) {
            self.x = x
            self.y = y
        }
    }

    public struct Size: Equatable {
        public var w: Double
        public var h: Double
        public init(_ w: Double, _ h: Double) {
            self.w = w
            self.h = h
        }
    }

    public struct Box: Equatable, Hashable {
        public var l: Double
        public var t: Double
        public var r: Double
        public var b: Double
        public init(_ l: Double, _ t: Double, _ r: Double, _ b: Double) {
            self.l = l
            self.t = t
            self.r = r
            self.b = b
        }

        public var w: Double { r - l }
        public var h: Double { b - t }
        public var cx: Double { (l + r) / 2 }
        public var cy: Double { (t + b) / 2 }
        public func grow(_ d: Double) -> Box { Box(l - d, t - d, r + d, b + d) }
        public func meets(_ o: Box, _ gap: Double = 0) -> Bool { l < o.r + gap && o.l < r + gap && t < o.b + gap && o.t < b + gap }
        public func within(_ o: Box) -> Bool { l >= o.l - eps && t >= o.t - eps && r <= o.r + eps && b <= o.b + eps }
    }

    // A quadratic curve from a tip to the ring of its target.
    public struct Arrow: Equatable {
        public var from: Pt
        public var via: Pt
        public var to: Pt

        public func at(_ s: Double) -> Pt {
            let u = 1 - s
            return Pt(u * u * from.x + 2 * u * s * via.x + s * s * to.x, u * u * from.y + 2 * u * s * via.y + s * s * to.y)
        }

        public var points: [Pt] { (0...segments).map { at(Double($0) / Double(segments)) } }

        public var length: Double {
            let p = points
            return zip(p, p.dropFirst()).reduce(0) { $0 + hypot($1.1.x - $1.0.x, $1.1.y - $1.0.y) }
        }
    }

    // The screen and its safe area: what the bars and the cutouts leave.
    public struct Area: Equatable {
        public var w: Double
        public var h: Double
        public var top: Double
        public var bottom: Double
        public var left: Double
        public var right: Double
        public init(w: Double, h: Double, top: Double = 0, bottom: Double = 0, left: Double = 0, right: Double = 0) {
            self.w = w
            self.h = h
            self.top = top
            self.bottom = bottom
            self.left = left
            self.right = right
        }

        public var safe: Box { Box(left, top, w - right, h - bottom) }
    }

    // One screen of a step: its targets (indices of the anchors), the ring, the tip and the arrow
    // of each, and the main tip. A target told in the main tip has no tip of its own, and its
    // arrow starts at the main tip. `scroll`: the main tip is shorter than its text, which scrolls.
    public struct Placement: Equatable {
        public var targets: [Int]
        public var rings: [Box]
        public var tips: [Box?]
        public var arrows: [Arrow]
        public var main: Box
        public var merged: [Int] = []
        public var scroll = false
    }

    // The screens of a step. `tip(i, maxWidth)`: the size of the tip of anchor i, at most that
    // wide; `main(maxWidth, merged)`: the size of the main tip with the texts of the targets
    // merged into it. `lone`: the step has no text of its own, so its only tip is best told in
    // the main tip.
    public static func place(_ area: Area, _ anchors: [Box], tip: @escaping (Int, Double) -> Size,
                             main: @escaping (Double, [Int]) -> Size, lone: Bool = false) -> [Placement] {
        let p = Planner(area: area, anchors: anchors, tip: tip, main: main)
        return screens(p, anchors, lone: lone).map(p.tidy)
    }

    static func screens(_ p: Planner, _ anchors: [Box], lone: Bool) -> [Placement] {
        let order = anchors.indices.sorted { a, b in anchors[a].t != anchors[b].t ? anchors[a].t < anchors[b].t : anchors[a].l < anchors[b].l }
        if lone && order.count == 1 { return [p.merged(order[0])] }
        if let one = p.attempt(order) { return [one] }
        // One target told in the main tip, the lowest first: the main tip sits low.
        for i in order.reversed() { if let one = p.attempt(order, merge: i) { return [one] } }
        // Split: as many targets on a screen as fit, in their order.
        var out: [Placement] = []
        var group: [Int] = []
        var last: Placement?
        for i in order {
            if let more = p.attempt(group + [i]) {
                group.append(i)
                last = more
                continue
            }
            if let last { out.append(last) }
            if let single = p.attempt([i]) {
                group = [i]
                last = single
            } else {
                out.append(p.merged(i))
                group = []
                last = nil
            }
        }
        if let last { out.append(last) }
        return out
    }

    final class Planner {
        let area: Area
        let anchors: [Box]
        let tip: (Int, Double) -> Size
        let main: (Double, [Int]) -> Size
        let inner: Box
        let mainWidth: Double
        // How many arrows an attempt may try before it gives up: a screen too small for the step
        // is split without a long search.
        var budget = 0

        init(area: Area, anchors: [Box], tip: @escaping (Int, Double) -> Size, main: @escaping (Double, [Int]) -> Size) {
            self.area = area
            self.anchors = anchors
            self.tip = tip
            self.main = main
            let s = area.safe
            inner = Box(s.l + margin, s.t + margin, s.r - margin, s.b - margin)
            mainWidth = min(inner.w, mainMax)
        }

        // The ring around a target, narrower where another target is near: two rings never meet.
        func ringOf(_ i: Int) -> Box {
            let a = anchors[i]
            let near = anchors.indices.filter { $0 != i }.map { j -> Double in
                let o = anchors[j]
                return max(max(o.l - a.r, a.l - o.r), max(o.t - a.b, a.t - o.b))
            }.min() ?? Double.greatestFiniteMagnitude
            return a.grow(min(max(near / 2 - 1, -4), ring))
        }

        // A row of targets over the middle of the screen, as the buttons of a top bar: the tips in
        // a column under them, the leftmost target's at the top, each tip short of the next
        // target, so that the arrows of the targets further right pass beside the tips above.
        func stack(_ targets: [Int]) -> Placement? {
            if targets.count < 2 { return nil }
            let rings = targets.map(ringOf)
            let mid = (inner.t + inner.b) / 2
            if rings.contains(where: { $0.b > mid }) || rings.map(\.t).max()! >= rings.map(\.b).min()! { return nil }
            let order = targets.indices.sorted { rings[$0].cx < rings[$1].cx }
            let ms = main(mainWidth, [])
            var tips = [Box?](repeating: nil, count: targets.count)
            var arrows = [Arrow?](repeating: nil, count: targets.count)
            var y = rings.map(\.b).max()! + gap
            for (k, n) in order.enumerated() {
                let ring = rings[n]
                let cap = k + 1 < order.count ? rings[order[k + 1]].l - space - inner.l : inner.w
                if cap < 120 { return nil }
                let s = tip(targets[n], max(min(cap, inner.w * widths[0]), min(cap, 160)))
                let b = Box(inner.l, y, inner.l + s.w, y + s.h)
                let placed = tips.compactMap { $0 }
                var others = rings.enumerated().filter { $0.offset != n }.map(\.element)
                others += placed
                guard let a = arrowsFor(b, ring).first(where: { clear($0, b, ring, others, arrows.compactMap { $0 }) }) else { return nil }
                tips[n] = b
                arrows[n] = a
                y = b.b + space
            }
            guard let mainBox = slide(ms, inner.b - ms.h, y + space, -step).first else { return nil }
            if arrows.contains(where: { TourLayout.crosses($0!, mainBox) }) { return nil }
            // A tip placed later may still lie across the arrow of one above it, as when the row
            // is far from the edge the tips start at: then the stack is no way.
            let p = Placement(targets: targets, rings: rings, tips: tips, arrows: arrows.map { $0! }, main: mainBox)
            return problems(area, p).isEmpty ? p : nil
        }

        // All the targets on one screen; `merge`, one of them, told in the main tip.
        func attempt(_ targets: [Int], merge: Int? = nil) -> Placement? {
            if merge == nil, let s = stack(targets) { return s }
            let rings = targets.map(ringOf)
            let m = merge.flatMap { targets.firstIndex(of: $0) } ?? -1
            let ms = main(mainWidth, merge.map { [$0] } ?? [])
            budget = budgetMax
            var mainArrow: Arrow?
            var mainBox: Box?
            for b in slide(ms, inner.b - ms.h, inner.t, -step) {
                if rings.enumerated().contains(where: { $0.element.meets(b, $0.offset == m ? gap - eps : space) }) { continue }
                if m < 0 {
                    mainBox = b
                    break
                }
                let others = rings.enumerated().filter { $0.offset != m }.map(\.element)
                mainArrow = arrowsFor(b, rings[m]).first { clear($0, b, rings[m], others, []) }
                if mainArrow != nil {
                    mainBox = b
                    break
                }
            }
            guard let mainBox else { return nil }
            var tips = [Box?](repeating: nil, count: targets.count)
            var arrows = [Arrow?](repeating: nil, count: targets.count)
            if m >= 0 { arrows[m] = mainArrow }
            // Each tip in its first places that fit, nearest first; a later tip that fits nowhere
            // moves an earlier one to its next place.
            func next(_ n: Int) -> Bool {
                if n == targets.count { return true }
                if n == m { return next(n + 1) }
                let ring = rings[n]
                let others = rings.enumerated().filter { $0.offset != n }.map(\.element)
                var tried = 0
                for family in families(targets[n], ring) {
                    if budget <= 0 { return false }
                    let placed = tips.compactMap { $0 }
                    let drawn = arrows.compactMap { $0 }
                    var hit: (Box, Arrow)?
                    for b in family {
                        if let a = fit(b, ring, rings, others, mainBox, placed, drawn) {
                            hit = (b, a)
                            break
                        }
                    }
                    guard let hit else { continue }
                    tips[n] = hit.0
                    arrows[n] = hit.1
                    if next(n + 1) { return true }
                    tips[n] = nil
                    arrows[n] = nil
                    tried += 1
                    if tried == tries { break }
                }
                return false
            }
            if !next(0) { return nil }
            return Placement(targets: targets, rings: rings, tips: tips, arrows: arrows.map { $0! }, main: mainBox, merged: merge.map { [$0] } ?? [])
        }

        // The arrow of a tip at b, if the tip fits there among what is placed.
        func fit(_ b: Box, _ ring: Box, _ rings: [Box], _ others: [Box], _ mainBox: Box, _ tips: [Box], _ arrows: [Arrow]) -> Arrow? {
            if rings.contains(where: { $0.meets(b, $0 == ring ? gap - eps : space) }) { return nil }
            if b.meets(mainBox, space) || tips.contains(where: { $0.meets(b, space) }) { return nil }
            if arrows.contains(where: { TourLayout.crosses($0, b.grow(space / 2)) }) { return nil }
            for a in arrowsFor(b, ring) {
                let left = budget > 0
                budget -= 1
                if !left { return nil }
                if clear(a, b, ring, others + tips + [mainBox], arrows) { return a }
            }
            return nil
        }

        // The last way: the text of the target in the main tip, which fits in the band away from
        // the target and scrolls when it is longer.
        func merged(_ i: Int) -> Placement {
            let ring = ringOf(i)
            let ms = main(mainWidth, [i])
            let above = Box(inner.l, inner.t, inner.r, ring.t - gap)
            let below = Box(inner.l, ring.b + gap, inner.r, inner.b)
            // Nearest the bottom first, as the main tip of any other step.
            for b in slide(ms, inner.b - ms.h, inner.t, -step) where !b.meets(ring, gap - eps) {
                if let a = arrowsFor(b, ring).first(where: { clear($0, b, ring, [], []) }) {
                    return Placement(targets: [i], rings: [ring], tips: [nil], arrows: [a], main: b, merged: [i])
                }
            }
            let band = above.h >= below.h ? above : below
            let h = min(ms.h, max(band.h, 48))
            let y = band == above ? band.b - h : band.t
            let x = inner.cx - ms.w / 2
            let b = Box(x, y, x + ms.w, y + h)
            let a = arrowsFor(b, ring).first { clear($0, b, ring, [], []) } ?? straight(b, ring)
            return Placement(targets: [i], rings: [ring], tips: [nil], arrows: [a], main: b, merged: [i], scroll: ms.h > h + eps)
        }

        // Boxes of a size centred across the inner area, from y0 to y1 by dy.
        func slide(_ s: Size, _ y0: Double, _ y1: Double, _ dy: Double) -> [Box] {
            let x = inner.cx - s.w / 2
            var out: [Box] = []
            var y = y0
            while dy < 0 ? y >= y1 - eps : y <= y1 + eps {
                out.append(Box(x, y, x + s.w, y + s.h))
                y += dy
            }
            return out
        }

        // The places for the tip of anchor i, in families that differ in more than a few points:
        // under or over the target, whichever side has more room first, then beside it, then the
        // other way; in each, a few widths and alignments, and the places nearest the target first.
        func families(_ i: Int, _ ring: Box) -> [[Box]] {
            var out: [[Box]] = []
            let upper = ring.cy < (inner.t + inner.b) / 2
            for (k, down) in [upper, !upper].enumerated() {
                if k == 1 { for left in [true, false] { out.append(beside(i, ring, left)) } }
                var sizes: [Size] = []
                for f in widths {
                    let s = tip(i, inner.w * f)
                    if !sizes.contains(s) { sizes.append(s) }
                }
                for s in sizes {
                    var xs: [Double] = []
                    for x in [ring.cx - s.w / 2, inner.l, inner.r - s.w] {
                        let c = min(max(x, inner.l), max(inner.l, inner.r - s.w))
                        if !xs.contains(c) { xs.append(c) }
                    }
                    for x in xs {
                        var family: [Box] = []
                        if down {
                            var y = ring.b + gap
                            while y + s.h <= inner.b + eps {
                                family.append(Box(x, y, x + s.w, y + s.h))
                                y += step
                            }
                        } else {
                            var y = ring.t - gap - s.h
                            while y >= inner.t - eps {
                                family.append(Box(x, y, x + s.w, y + s.h))
                                y -= step
                            }
                        }
                        out.append(family)
                    }
                }
            }
            return out
        }

        func beside(_ i: Int, _ ring: Box, _ left: Bool) -> [Box] {
            let room = left ? ring.l - gap - inner.l : inner.r - ring.r - gap
            let maxW = min(room, inner.w * side)
            if maxW < 96 { return [] }
            let s = tip(i, maxW)
            if s.h > inner.h { return [] }
            let x = left ? ring.l - gap - s.w : ring.r + gap
            let y0 = min(max(ring.cy - s.h / 2, inner.t), inner.b - s.h)
            var out = [Box(x, y0, x + s.w, y0 + s.h)]
            var d = step
            while y0 - d >= inner.t - eps || y0 + d + s.h <= inner.b + eps {
                if y0 + d + s.h <= inner.b + eps { out.append(Box(x, y0 + d, x + s.w, y0 + d + s.h)) }
                if y0 - d >= inner.t - eps { out.append(Box(x, y0 - d, x + s.w, y0 - d + s.h)) }
                d += step
            }
            return out
        }

        // Arrows from a tip to the ring, the gentle bends first.
        func arrowsFor(_ b: Box, _ ring: Box) -> [Arrow] {
            var ends: [(Pt, Pt)] = []
            if b.t >= ring.b {
                ends = pairs(b.l, b.r, ring.l, ring.r, ring.cx).map { (Pt($0.0, b.t), Pt($0.1, ring.b)) }
                    + sideways(b, ring, b.t + min(18, b.h / 2), ring.b)
            } else if b.b <= ring.t {
                ends = pairs(b.l, b.r, ring.l, ring.r, ring.cx).map { (Pt($0.0, b.b), Pt($0.1, ring.t)) }
                    + sideways(b, ring, b.b - min(18, b.h / 2), ring.t)
            } else if b.r <= ring.l {
                ends = pairs(b.t, b.b, ring.t, ring.b, ring.cy).map { (Pt(b.r, $0.0), Pt(ring.l, $0.1)) }
            } else if b.l >= ring.r {
                ends = pairs(b.t, b.b, ring.t, ring.b, ring.cy).map { (Pt(b.l, $0.0), Pt(ring.r, $0.1)) }
            }
            var out: [Arrow] = []
            for (from, to) in ends {
                for k in [0.2, -0.2, 0] {
                    let mx = (from.x + to.x) / 2, my = (from.y + to.y) / 2
                    let dx = to.x - from.x, dy = to.y - from.y
                    out.append(Arrow(from: from, via: Pt(mx - dy * k, my + dx * k), to: to))
                }
            }
            return out
        }

        // From the side of a tip under or over a ring that lies beyond that side: past the tips
        // stacked above it, as in a column of tips under a row of buttons.
        func sideways(_ b: Box, _ ring: Box, _ y: Double, _ ry: Double) -> [(Pt, Pt)] {
            let ri = min(8, ring.w / 2)
            let x = min(max(ring.cx, ring.l + ri), ring.r - ri)
            if ring.cx > b.r { return [(Pt(b.r, y), Pt(x, ry))] }
            if ring.cx < b.l { return [(Pt(b.l, y), Pt(x, ry))] }
            return []
        }

        // Where an arrow leaves the edge [a0, a1] of a tip and meets the edge [r0, r1] of a ring,
        // along one axis: towards the middle of the ring, then near the ends of the tip's edge.
        func pairs(_ a0: Double, _ a1: Double, _ r0: Double, _ r1: Double, _ rc: Double) -> [(Double, Double)] {
            let inset = min(18, (a1 - a0) / 2)
            let ri = min(8, (r1 - r0) / 2)
            var starts: [Double] = []
            for s in [min(max(rc, a0 + inset), a1 - inset), a0 + inset, a1 - inset] where !starts.contains(s) { starts.append(s) }
            var out: [(Double, Double)] = []
            for f in starts {
                var ends: [Double] = []
                for e in [min(max(f, r0 + ri), r1 - ri), rc] where !ends.contains(e) { ends.append(e) }
                for e in ends { out.append((f, e)) }
            }
            return out
        }

        func straight(_ b: Box, _ ring: Box) -> Arrow {
            let from = Pt(min(max(ring.cx, b.l), b.r), b.b <= ring.t ? b.b : b.t)
            let to = Pt(ring.cx, b.b <= ring.t ? ring.t : ring.b)
            return Arrow(from: from, via: Pt((from.x + to.x) / 2, (from.y + to.y) / 2), to: to)
        }

        // A screen as it is drawn: a lone tip told in the main tip goes next to its target, under
        // it or else over it; each arrow goes nearly straight between the edges that face each
        // other, where it is clear. The search above keeps its bends for the ways only they find.
        func tidy(_ placed: Placement) -> Placement {
            var p = placed
            var docked = false
            if p.rings.count == 1 && p.tips[0] == nil {
                let ring = p.rings[0], m = p.main
                if let y = [ring.b + gap, ring.t - gap - m.h].first(where: { $0 >= inner.t - eps && $0 + m.h <= inner.b + eps }) {
                    p.main = Box(m.l, y, m.r, y + m.h)
                    docked = true
                }
            }
            for (n, ring) in p.rings.enumerated() {
                let own = p.tips[n] ?? p.main
                var others: [Box] = p.tips.enumerated().compactMap { $0.offset != n ? $0.element : nil }
                if p.tips[n] != nil { others.append(p.main) }
                others += p.rings.enumerated().filter { $0.offset != n }.map(\.element)
                let drawn = p.arrows.enumerated().filter { $0.offset != n }.map(\.element)
                if let a = direct(own, ring).first(where: { clear($0, own, ring, others, drawn) }) {
                    p.arrows[n] = a
                } else if docked {
                    // The arrow from where the main tip was does not reach it here.
                    return placed
                }
            }
            return p
        }

        func clear(_ a: Arrow, _ own: Box, _ ring: Box, _ boxes: [Box], _ arrows: [Arrow]) -> Bool {
            if a.length < minArrow { return false }
            let screen = Box(0, 0, area.w, area.h)
            if a.points.contains(where: { $0.x < screen.l || $0.x > screen.r || $0.y < screen.t || $0.y > screen.b }) { return false }
            return problem(a, own, ring, boxes.map { $0.grow(2) }, arrows) == nil
        }
    }

    // Arrows from a tip to the edge of the ring that faces it, past the rounded corners of the
    // ring: the shortest first, each bent a little to either side, then straight.
    static func direct(_ b: Box, _ ring: Box) -> [Arrow] {
        let inset = min(corner, ring.w / 2, ring.h / 2)
        func clamp(_ v: Double, _ lo: Double, _ hi: Double) -> Double { min(max(v, lo), hi) }
        // Along one axis: from the edge [a0, a1] of the tip, at the middle of the ring or near
        // either end, to the nearest point of the flat part of the ring's edge [r0, r1].
        func along(_ a0: Double, _ a1: Double, _ r0: Double, _ r1: Double, _ rc: Double) -> [(Double, Double)] {
            let end = min(16, (a1 - a0) / 2)
            var starts: [Double] = []
            for s in [clamp(rc, a0 + end, a1 - end), a0 + end, a1 - end] where !starts.contains(s) { starts.append(s) }
            return starts.map { ($0, clamp($0, r0 + inset, r1 - inset)) }
        }
        var ends: [(Pt, Pt)] = []
        if b.b <= ring.t || b.t >= ring.b {
            let over = b.b <= ring.t
            let y = over ? b.b : b.t, ry = over ? ring.t : ring.b
            for (f, t) in along(b.l, b.r, ring.l, ring.r, ring.cx) { ends.append((Pt(f, y), Pt(t, ry))) }
            // Past the tips stacked above it, from the side that the ring lies beyond.
            if ring.cx > b.r || ring.cx < b.l {
                let sy = over ? b.b - min(16, b.h / 2) : b.t + min(16, b.h / 2)
                ends.append((Pt(ring.cx > b.r ? b.r : b.l, sy), Pt(clamp(ring.cx, ring.l + inset, ring.r - inset), ry)))
            }
        }
        if b.r <= ring.l || b.l >= ring.r {
            let left = b.r <= ring.l
            let x = left ? b.r : b.l, rx = left ? ring.l : ring.r
            for (f, t) in along(b.t, b.b, ring.t, ring.b, ring.cy) { ends.append((Pt(x, f), Pt(rx, t))) }
        }
        func length(_ e: (Pt, Pt)) -> Double { hypot(e.1.x - e.0.x, e.1.y - e.0.y) }
        // In the order they come where two are as long, as the other ports' stable sorts.
        let order = ends.indices.sorted { (length(ends[$0]), $0) < (length(ends[$1]), $1) }
        var out: [Arrow] = []
        for (f, t) in order.map({ ends[$0] }) {
            let k = min(bend, bulge / length((f, t)))
            let mx = (f.x + t.x) / 2, my = (f.y + t.y) / 2, dx = t.x - f.x, dy = t.y - f.y
            for c in [2 * k, -2 * k, 0] { out.append(Arrow(from: f, via: Pt(mx - dy * c, my + dx * c), to: t)) }
        }
        return out
    }

    // What is wrong with an arrow from `own` to `ring` among the other boxes and arrows, if anything.
    static func problem(_ a: Arrow, _ own: Box, _ ring: Box, _ boxes: [Box], _ arrows: [Arrow]) -> String? {
        let p = a.points
        let segs = Array(zip(p, p.dropFirst()))
        for (k, s) in segs.enumerated() {
            if k > 0 && cuts(s.0, s.1, own) { return "runs over its own tip" }
            if k < segs.count - 1 && cuts(s.0, s.1, ring) { return "runs over its own ring" }
            if boxes.contains(where: { cuts(s.0, s.1, $0) }) { return "runs over a tip or a ring" }
        }
        for o in arrows {
            let q = o.points
            let others = Array(zip(q, q.dropFirst()))
            if segs.contains(where: { s in others.contains { t in intersect(s.0, s.1, t.0, t.1) } }) { return "crosses another arrow" }
        }
        return nil
    }

    static func crosses(_ a: Arrow, _ b: Box) -> Bool {
        let p = a.points
        return zip(p, p.dropFirst()).contains { cuts($0.0, $0.1, b) }
    }

    // Whether the segment p-q runs through the inside of the box (touching an edge does not count).
    public static func cuts(_ p: Pt, _ q: Pt, _ b: Box) -> Bool {
        let r = b.grow(-eps)
        if r.w <= 0 || r.h <= 0 { return false }
        var t0 = 0.0, t1 = 1.0
        let dx = q.x - p.x, dy = q.y - p.y
        for (pp, qq) in [(-dx, p.x - r.l), (dx, r.r - p.x), (-dy, p.y - r.t), (dy, r.b - p.y)] {
            if abs(pp) < 1e-6 {
                if qq < 0 { return false }
            } else {
                let t = qq / pp
                if pp < 0 {
                    if t > t1 { return false }
                    if t > t0 { t0 = t }
                } else {
                    if t < t0 { return false }
                    if t < t1 { t1 = t }
                }
            }
        }
        return t0 < t1
    }

    static func intersect(_ a: Pt, _ b: Pt, _ c: Pt, _ d: Pt) -> Bool {
        func cross(_ o: Pt, _ p: Pt, _ q: Pt) -> Double { (p.x - o.x) * (q.y - o.y) - (p.y - o.y) * (q.x - o.x) }
        let d1 = cross(c, d, a), d2 = cross(c, d, b), d3 = cross(a, b, c), d4 = cross(a, b, d)
        return (d1 > 0 && d2 < 0 || d1 < 0 && d2 > 0) && (d3 > 0 && d4 < 0 || d3 < 0 && d4 > 0)
    }

    // What breaks the rules in a placement, for the tests and for a check on a real screen: a tip
    // outside the safe area, two things over each other, an arrow over a tip, a ring or another
    // arrow, a target without an arrow.
    public static func problems(_ area: Area, _ p: Placement) -> [String] {
        var out: [String] = []
        let safe = area.safe
        let tips = p.tips.compactMap { $0 }
        if !p.main.within(safe) { out.append("main tip outside the safe area") }
        for (n, b) in p.tips.enumerated() { if let b, !b.within(safe) { out.append("tip \(p.targets[n]) outside the safe area") } }
        let boxes = tips + [p.main]
        for i in boxes.indices { for j in boxes.indices where j > i && boxes[i].meets(boxes[j]) { out.append("tips over each other") } }
        for b in boxes { for r in p.rings where b.meets(r) { out.append("a tip over a ring") } }
        if p.arrows.count != p.targets.count { out.append("a target without an arrow") }
        for (n, a) in p.arrows.enumerated() {
            let ownIndex = p.tips[n] != nil ? tips.firstIndex(of: p.tips[n]!) : nil
            let own = p.tips[n] ?? p.main
            let ring = p.rings[n]
            // The other tips and the main tip, by place in `boxes`, and the other rings.
            var others: [Box] = []
            for (k, b) in boxes.enumerated() {
                let isOwn = ownIndex.map { k == $0 } ?? (k == boxes.count - 1)
                if !isOwn { others.append(b) }
            }
            others += p.rings.enumerated().filter { $0.offset != n }.map(\.element)
            if let why = problem(a, own, ring, others, Array(p.arrows.dropFirst(n + 1))) { out.append("arrow to \(p.targets[n]): \(why)") }
            if a.length < minArrow { out.append("arrow to \(p.targets[n]) too short") }
        }
        return out
    }
}
