import Foundation

// The word of a card as a snake in a small field of letters, without the screen: the letters lie in
// neighbouring cells, across or down, and the learner draws a line through them. How the field is
// filled, what the line takes as the finger moves, and what a lift of the finger means. The words
// and their wrong letters are those of LetterTiles, the way through the field that of the exercise
// «Змейка из букв» (SchoolExercises). The port of web/v226/letter-snake.js; tests/letter-snake.json
// holds the cases of all ports.
public enum LetterSnake {
    // A field with the line found so far, a right beginning of the word. word: the state of the
    // word, its mistakes with it; laid: where the word lies; first: the marked cell, where alone the
    // line may start.
    public struct State {
        var word: LetterTiles.State
        public let columns: Int
        public let rows: Int
        public let cells: [String]
        let laid: [Int]
        public let first: Int
        public internal(set) var trail = [Int]()

        public var done: Bool { word.done }
        public var slips: Int { word.slips }
        public var begun: Bool { word.begun }
        // The cells that were a mistake where the word stands now.
        public var tried: Set<Int> { word.tried }
    }

    // What a lift of the finger was.
    public enum Lift: String { case right, wrong, again, elsewhere }

    // A line as the finger draws it; x, y: where the finger is, counted in cells from the corner of
    // the field; near: how near it came to the cells since the last one taken; again: the finger
    // went down on the last cell of the line and took no other.
    public struct Line {
        public internal(set) var trail: [Int]
        var x: Double
        var y: Double
        var near = [Int: Double]()
        var again: Bool
    }

    // --- The field ---

    // The letters of the word one by one, where they have room, else a word in pieces of two or
    // three. Nil for a phrase without that room, and for a word too long in pieces too.
    private static func pieces(_ s: inout LetterTiles.State, _ rows: Int, _ longest: Int, _ phrase: Bool) -> [Int]? {
        let word = s.card.word, most = SchoolExercises.longestWord(rows)
        s.card.single = word.units.count <= most
        if s.card.single { return LetterTiles.split(word) { 1 } }
        if phrase { return nil }
        for _ in 0..<8 {
            let ends = LetterTiles.split(word) { min(LetterTiles.oneOf(&s, [2, 2, 3]), longest) }
            if ends.count <= most { return ends }
        }
        let ends = LetterTiles.split(word) { longest }
        return ends.count <= most ? ends : nil
    }

    private static func around(_ cell: Int, _ columns: Int, _ size: Int) -> [Int] {
        [cell - columns, cell + 1, cell + columns, cell - 1].filter { (0..<size).contains($0) && SchoolExercises.neighbours($0, cell, columns) }
    }

    // The letters of the other cells: mostly a slip for the letter that comes next beside them. None
    // goes on with the word where it stands, so they never lead a line of right letters away. The
    // first letter may be there again: the line starts at the marked cell only. None is a space or a
    // hyphen, and beside the letter before one none is the letter after it: a line that forgets the
    // space finds nothing to go on with.
    private static func fill(_ s: inout LetterTiles.State, _ columns: Int, _ given: [String?], _ laid: [Int]) -> [String]? {
        let card = s.card, ends = card.ends, units = card.word.units
        var cells = given
        for cell in cells.indices where cells[cell] == nil {
            let beside = around(cell, columns, cells.count).compactMap { laid.firstIndex(of: $0) }
            let places = beside.map { ends[$0] }.flatMap { at -> [Int] in at < units.count && LetterTiles.isGap(units[at]) ? [at, at + 1] : [at] }
            let now = cells
            func ok(_ text: String) -> Bool {
                let same = LetterTiles.same(text)
                if LetterTiles.rude(text) || now.filter({ $0.map(LetterTiles.same) == same }).count >= 2 { return false }
                return places.allSatisfy { $0 == units.count || !LetterTiles.fits(card, $0, text) && !LetterTiles.elsewhere(card, $0, text) }
            }
            let next = beside.map { $0 + 1 }.filter { $0 < ends.count }
            var i = next.isEmpty ? LetterTiles.below(&s, ends.count) : LetterTiles.oneOf(&s, next)
            if LetterTiles.isGap(units[ends[i] - 1]) { i += 1 }
            let piece = (i > 0 ? ends[i - 1] : 0)..<ends[i]
            let slip = LetterTiles.below(&s, 4) != 0 ? LetterTiles.lookalike(&s, piece, ok) : nil
            guard let text = slip ?? LetterTiles.filler(&s, piece.count, ok) else { return nil }
            cells[cell] = text
        }
        return cells.compactMap { $0 }
    }

    // The rest of the word after a right beginning of it, as the cells of a line through the field,
    // or nil where the line leads nowhere: a letter the word has twice can take it to the wrong
    // place. dead is told of each beginning tried that leads nowhere.
    private static func onward(_ s: State, _ trail: [Int], _ at: Int, _ dead: ([Int]) -> Void = { _ in }) -> [Int]? {
        let card = s.word.card
        if at == card.word.units.count { return trail }
        var way: [Int]?
        for c in trail.last.map({ around($0, s.columns, s.cells.count) }) ?? [s.first] {
            if trail.contains(c) || !LetterTiles.fits(card, at, s.cells[c]) { continue }
            way = onward(s, trail + [c], after(card, at, s.cells[c]), dead) ?? way
        }
        if way == nil { dead(trail) }
        return way
    }

    // How many letters of the word stand once a piece that fits is taken.
    private static func after(_ card: LetterTiles.Card, _ at: Int, _ text: String) -> Int {
        card.line.starts.firstIndex(of: card.line.starts[at] + text.utf16.count)!
    }

    private static func misleads(_ s: State) -> Bool {
        var found = false
        _ = onward(s, [], 0) { _ in found = true }
        return found
    }

    // Whether a line through the field can spell the text.
    private static func spells(_ s: State, _ text: String) -> Bool {
        let cells = s.cells.map { Array($0.utf16) }
        func from(_ cell: Int, _ rest: ArraySlice<UInt16>, _ way: [Int]) -> Bool {
            let here = cells[cell]
            if here.starts(with: rest) { return true }
            return rest.starts(with: here) && around(cell, s.columns, cells.count).contains { !way.contains($0) && from($0, rest.dropFirst(here.count), way + [$0]) }
        }
        return cells.indices.contains { from($0, Array(text.utf16)[...], [$0]) }
    }

    // A phrase with more signs than this is too long whatever stands in brackets, and its variants
    // take long to make.
    private static let longestText = 100

    // The word of a card laid in a field, or nil where the tiles do better: fewer than four
    // letters, as the first is given, a word too long, or no letters to take the wrong ones from.
    // The arguments are those of LetterTiles.start, but for rows, the most rows there is place for,
    // longest, the most letters in a cell, and phrase. A space and a hyphen have cells of their own;
    // a phrase is laid letter by letter or not at all.
    public static func start(
        _ answer: String, lang: String, seed: Int32, meanings: [String] = [], native: String = "", latin: Bool = false,
        others: [String] = [], pool: [String] = [], rows: Int = 5, longest: Int = 3,
        phrase: Bool = false
    ) -> State? {
        if phrase && answer.utf16.count > longestText { return nil }
        guard let card = LetterTiles.cardOf(
            answer, lang: lang, meanings: meanings, native: native, latin: latin, others: others, pool: pool, least: 14, phrase: phrase, gaps: true),
              card.word.units.filter({ !LetterTiles.isGap($0) }).count >= 4 else { return nil }
        var word = LetterTiles.State(card: card, seed: seed, tiles: [])
        guard let ends = pieces(&word, rows, longest, phrase), let (columns, high) = SchoolExercises.fieldFor(ends.count, rows) else { return nil }
        word.card.ends = ends
        var s: State?
        for _ in 0..<8 {
            let laid = SchoolExercises.trail(ends.count, columns, high) { LetterTiles.below(&word, $0) }
            var given = [String?](repeating: nil, count: columns * high)
            for (k, cell) in laid.enumerated() { given[cell] = card.word.units[(k > 0 ? ends[k - 1] : 0)..<ends[k]].joined() }
            guard let cells = fill(&word, columns, given, laid) else { return nil }
            let field = State(word: word, columns: columns, rows: high, cells: cells, laid: laid, first: laid[0])
            if !misleads(field) && !LetterTiles.rudePieces.contains(where: { spells(field, $0) }) { return field }
            s = field
        }
        return s
    }

    // The field of a question of the exercise «Змейка из букв»: made there, drawn as that of a card.
    public static func fromField(_ q: SchoolExercises.Snake, lang: String) -> State {
        let word = LetterTiles.Letters(units: q.letters, shown: q.letters, before: q.letters.map { _ in "" })
        let card = LetterTiles.Card(
            lang: TypedAnswer.primary(lang), latin: false, word: word, alphabet: q.letters, known: Set(q.letters), pool: [], rules: [], marks: [:],
            also: [], sisters: [], line: LetterTiles.Line(word))
        return State(word: LetterTiles.State(card: card, seed: 0, tiles: []), columns: q.columns, rows: q.rows, cells: q.cells, laid: q.path, first: q.start)
    }

    // --- The line ---

    // How near the middle of a cell the line has to come, in cells: a finger that cuts a corner does
    // not take the cell it only touches.
    private static let hit = 0.36

    private static func cellAt(_ s: State, _ x: Double, _ y: Double) -> Int? {
        x < 0 || y < 0 || x >= Double(s.columns) || y >= Double(s.rows) ? nil : Int(y) * s.columns + Int(x)
    }

    // A finger down at x, y, counted in cells from the corner of the field: the line goes on from its
    // last cell or into the next one, is cut at a cell it has, or starts anew. Nil beside the field.
    public static func press(_ s: State, _ x: Double, _ y: Double) -> Line? { cellAt(s, x, y).map { pressCell(s, $0, x, y) } }

    // The same without a finger: a stroke of one cell.
    public static func pressCell(_ s: State, _ cell: Int, _ x: Double = 0, _ y: Double = 0) -> Line {
        let trail: [Int]
        if let at = s.trail.firstIndex(of: cell) {
            trail = Array(s.trail[...at])
        } else if let last = s.trail.last, SchoolExercises.neighbours(last, cell, s.columns) {
            trail = s.trail + [cell]
        } else {
            trail = [cell]
        }
        return Line(trail: trail, x: x, y: y, again: cell == s.trail.last)
    }

    // The line after one more cell: back over the one before the last takes the last off.
    private static func step(_ s: State, _ trail: [Int], _ cell: Int) -> [Int] {
        if trail.count > 1 && trail[trail.count - 2] == cell { return Array(trail.dropLast()) }
        return trail.contains(cell) || !SchoolExercises.neighbours(trail[trail.count - 1], cell, s.columns) ? trail : trail + [cell]
    }

    // The line after the finger moved straight to x, y.
    public static func follow(_ s: State, _ line: Line, _ x: Double, _ y: Double) -> Line {
        let count = max(1, Int((hypot(x - line.x, y - line.y) * 8).rounded(.up))), columns = s.columns
        var now = line
        for i in 1...count {
            let px = line.x + (x - line.x) * Double(i) / Double(count), py = line.y + (y - line.y) * Double(i) / Double(count)
            guard let cell = cellAt(s, px, py), let last = now.trail.last else { continue }
            let d = hypot(px - Double(cell % columns) - 0.5, py - Double(cell / columns) - 0.5)
            now.near[cell] = min(d, now.near[cell] ?? 1)
            if d > hit || cell == last { continue }
            var next = step(s, now.trail, cell)
            // A corner cut: of the two cells between, the one the finger came clearly nearer to.
            if next == now.trail && abs(cell % columns - last % columns) == 1 && abs(cell / columns - last / columns) == 1 {
                let between = around(last, columns, s.cells.count).filter { SchoolExercises.neighbours($0, cell, columns) }
                    .map { (cell: $0, near: now.near[$0] ?? 1) }.sorted { $0.near < $1.near }
                if between[1].near - between[0].near > 0.1 { next = step(s, step(s, now.trail, between[0].cell), cell) }
            }
            if next == now.trail { continue }
            now.trail = next
            now.again = false
            now.near = [:]
        }
        now.x = x
        now.y = y
        return now
    }

    // How far a line is the word: how many of its cells, and how many letters those are.
    private static func begins(_ s: State, _ trail: [Int]) -> (cells: Int, at: Int) {
        let card = s.word.card
        var cells = 0, at = 0
        if let start = trail.first, start != s.first { return (0, 0) }
        while cells < trail.count && at < card.word.units.count && LetterTiles.fits(card, at, s.cells[trail[cells]]) {
            at = after(card, at, s.cells[trail[cells]])
            cells += 1
        }
        return (cells, at)
    }

    // Whether the line is the whole word already, before the finger is lifted.
    public static func complete(_ s: State, _ trail: [Int]) -> Bool { begins(s, trail).at == s.word.card.word.units.count }

    // What the finger leaves of its line: lifted at once from the last cell, it takes that one off.
    public static func lifted(_ line: Line) -> [Int] { line.again ? Array(line.trail.dropLast()) : line.trail }

    // The finger lifted: the state after it and how. A right beginning of the word stays, and the
    // word goes on from there: .right. The first letter that is not is a mistake, .wrong, and goes
    // off with all after it; .again is one made before at the same place, or no mistake: another
    // right answer of the card, and any letter after a right beginning that leads nowhere, where
    // none could be right. A line that starts beside the marked cell takes nothing: .elsewhere.
    public static func lift(_ s: State, _ trail: [Int]) -> (State, Lift) {
        if let start = trail.first, start != s.first { return (s, .elsewhere) }
        let (cells, at) = begins(s, trail)
        var kept = s
        kept.trail = Array(trail.prefix(cells))
        if at != s.word.at { kept.word.tried = [] }
        kept.word.at = at
        if cells == trail.count { return (kept, .right) }
        let text = s.cells[trail[cells]], drawn = Array(LetterTiles.same(trail.map { s.cells[$0] }.joined()).utf16)
        if onward(s, kept.trail, at) == nil { return (kept, .again) }
        if s.word.card.also.contains(where: { $0.flat == drawn }) { return (s, .again) }
        kept.word.tried.insert(trail[cells])
        if s.word.misses.contains(where: { $0.at == at && $0.text == text }) { return (kept, .again) }
        // In the order of the word; those of one place as they were made.
        kept.word.misses.insert((at, text), at: s.word.misses.firstIndex { $0.at > at } ?? s.word.misses.count)
        return (kept, .wrong)
    }

    // The letters of a line, that of the state if none is given: the word as far as it is found,
    // then those drawn since.
    public static func built(_ s: State, _ line: [Int]? = nil) -> String {
        let trail = line ?? s.trail
        let known = trail.starts(with: s.trail)
        return (known ? LetterTiles.built(s.word) : s.word.card.word.before[0]) + trail.dropFirst(known ? s.trail.count : 0).map { s.cells[$0] }.joined()
    }

    public static func verdict(_ s: State) -> TypedAnswer.Verdict { LetterTiles.verdict(s.word) }
}
