import ReciCore
import SwiftUI
import UIKit

// A tap on any word of an example or a note opens its card, as on Android (LinkedText in
// WordBody.kt) and the web: the words of the language learned are looked up by their forms
// (Lemmas), off the main thread. A word of several cards offers them under it; a speaker before
// an example says it.

// The lookups of the words of the decks. A deck's word index, which the build writes, is read
// once per source, off the main thread, in one pass (WordIndex.Finder): the one the app carries, or the one that came with the
// patch kept for the deck. A patch that came without one leaves the lookup made of the cards of
// the deck in use, once: a deck has thousands.
@MainActor
enum LemmaCache {
    // The repo itself, not its address: a freed one's address may be taken by the next.
    static var last: (repo: Repo, prepared: Lemmas.Prepared)?
    private static var indexes: [String: (from: String, read: Task<WordIndex.Finder?, Never>)] = [:]
    // How long the last read of the index of each deck took, for the timing test.
    static var readMs: [String: Int] = [:]
    private static var readingAhead = false

    // The word index of deck d, whose patch kept is `kept`; nil for a patch without one.
    static func index(_ d: Deck, kept: DictUpdate.Kept?, priority: TaskPriority = .userInitiated) async -> WordIndex.Finder? {
        guard !d.words.isEmpty else { return nil }
        let from: String
        if let kept {
            guard let id = kept.indexId else { return nil }
            from = "patch " + id
        } else {
            from = "built-in"
        }
        if let e = indexes[d.id], e.from == from { return await e.read.value }
        let read = Task.detached(priority: priority) { () -> (WordIndex.Finder?, Int) in
            let t0 = Date()
            let text: String? = kept != nil ? kept?.readIndex()
                : Bundle.main.url(forResource: "index-" + d.target, withExtension: "txt").flatMap { try? String(contentsOf: $0, encoding: .utf8) }
            let f: WordIndex.Finder? = text.flatMap { WordIndex.finder($0, deck: d) }
            return (f, Int(Date().timeIntervalSince(t0) * 1000))
        }
        let task = Task<WordIndex.Finder?, Never> { @MainActor in
            let (f, ms) = await read.value
            if f != nil { readMs[d.id] = ms }
            return f
        }
        indexes[d.id] = (from, task)
        return await task.value
    }

    // The index whose forms SearchCore.index of deck d, whose cards are words, finds imported
    // cards by: that of our deck that teaches Serbian, d itself, else the first one listed, as a
    // deck of imported cards has no index. nil when no imported card needs it, or there is none.
    static func searchForms(_ d: Deck, _ words: [Word], dict: DictUpdate) async -> WordIndex.Finder? {
        guard SearchCore.serbian(d.target), words.contains(where: \.imported),
              let from = d.target == "sr" && !d.words.isEmpty ? Optional(d) : Decks.all.first(where: { $0.target == "sr" }) else { return nil }
        return await index(from, kept: dict.kept(from))
    }


    // Reads the index of the deck a word of the user's language opens a card of
    // (Lemmas.otherDeck) once the first card has its links, at a low priority, so that a first
    // tap finds it read and the first card is not held up by it. Once per start.
    static func readAhead(_ d: Deck, dict: DictUpdate) {
        guard !readingAhead, let other = Lemmas.otherDeck(d, Decks.all) else { return }
        readingAhead = true
        let kept = dict.kept(other)
        Task { _ = await index(other, kept: kept, priority: .utility) }
    }
}

// The texts of a card whose words may open cards: its examples, in the language learned, and its
// meanings, the translations of its examples, its notes and the translations of the words it
// lists (RelatedList), in the user's. The words a comparison lists are panels of their own, which
// open them.
func linkTexts(_ w: Word) -> [(text: String, own: Bool)] {
    // In steps with their types: as one expression it took the compiler of Xcode 16 too long.
    let examples: [String] = w.examples.map(\.text)
    let translations: [String] = w.examples.map(\.tr)
    let glosses: [String] = w.pos == "compare" ? [] : w.related.map(\.tr)
    var users: [String] = w.meanings
    users += translations
    users.append(w.note)
    users += w.tips
    users += glosses
    let own: [(text: String, own: Bool)] = examples.map { (text: $0, own: true) }
    let theirs: [(text: String, own: Bool)] = users.filter { !$0.trimmingCharacters(in: .whitespaces).isEmpty }.map { (text: $0, own: false) }
    return own + theirs
}

// The words of a card of deck d that may open cards: those of the language of d. A word card's own
// headword in its examples is none of them; the words of a phrase in its examples are its parts.
// note: the words of a note on an example instead (ExampleNoteText).
func linkWords(_ w: Word, _ d: Deck, note: String? = nil) -> Set<String> {
    let heads = w.isArticle || w.pos == "phrase"
    let texts: [(text: String, own: Bool)] = note.map { [(text: $0, own: false)] } ?? linkTexts(w)
    return Set(texts.flatMap { text, own in
        Lemmas.pieces(text, own: own, target: d.target, native: d.native).filter { $0.learned && (heads || !$0.head) }.map(\.text)
    })
}

extension AppModel {
    // The cards the words of a card open, by Lemmas.lookupKey; a word card's own headword in its
    // examples opens none, nor the card itself. The words of a phrase in its examples are its
    // parts, and open theirs.
    func wordLinks(_ w: Word, note: String? = nil) async -> [String: [String]] {
        let d = deck
        let asked = linkWords(w, d, note: note)
        if asked.isEmpty { return [:] }
        Timing.card()
        defer {
            Timing.links()
            LemmaCache.readAhead(d, dict: dict)
        }
        return await lookUp(asked, self: w.key)
    }

    // The cards each of the words opens in the deck learned, by Lemmas.lookupKey; a word of the
    // card key opens none.
    func lookUp(_ asked: Set<String>, self key: String = "") async -> [String: [String]] {
        let repo = self.repo
        let d = deck
        if let look = await LemmaCache.index(d, kept: dict.kept(d)) { return look.resolve(asked, self: key) }
        let cached = LemmaCache.last.flatMap { $0.repo === repo ? $0.prepared : nil }
        let (words, forms) = (repo.words, repo.forms)
        let (prepared, found) = await Task.detached(priority: .userInitiated) { () -> (Lemmas.Prepared, [String: [String]]) in
            let p = cached ?? Lemmas.prepare(words, target: d.target, data: d.target == "sr" ? forms : nil)
            return (p, Lemmas.resolve(p, asked, self: key))
        }.value
        if cached == nil && self.repo === repo { LemmaCache.last = (repo, prepared) }
        return found
    }

    // The cards of the imported decks by their headwords (ImportedIndex), made off the main thread
    // once per dictionary; for a card of another deck, only looked at (h), those of that deck.
    func importedIndex(_ h: OtherDecks.Held?) async -> ImportedIndex {
        if let h {
            if let made = h.imported { return made }
            let (words, lang) = (h.words, h.deck.target)
            let index = await Task.detached(priority: .userInitiated) { ImportedIndex(words, lang: lang) }.value
            h.imported = index
            return index
        }
        let repo = self.repo
        if let last = ImportedLinks.last, last.repo === repo { return last.index }
        let (words, lang) = (repo.words, deck.target)
        let index = await Task.detached(priority: .userInitiated) { ImportedIndex(words, lang: lang) }.value
        if self.repo === repo { ImportedLinks.last = (repo, index) }
        return index
    }

    // The cards the words of a card of another deck, only looked at (h), open in that deck: found
    // in its index; without one, in its cards once the whole deck is in, not in the few read alone
    // before it. nil until then.
    func wordLinks(_ w: Word, of h: OtherDecks.Held, note: String? = nil) async -> [String: [String]]? {
        let d = h.deck
        let asked = linkWords(w, d, note: note)
        if asked.isEmpty { return [:] }
        if let look = await LemmaCache.index(d, kept: dict.kept(d)) { return look.resolve(asked, self: w.key) }
        guard OtherDecks.shared.held(d.id) === h else { return nil }
        let p = await OtherDecks.shared.lemmas(h, forms: repo.forms)
        let key = w.key
        return await Task.detached(priority: .userInitiated) { Lemmas.resolve(p, asked, self: key) }.value
    }
}

// A text of a card as the settings show it: in the language learned (own, an example) or in the
// user's (a note), the words of the other language in their own script, with the stress marks
// the setting wants.
@MainActor
func shownPiece(_ p: Lemmas.Piece, own: Bool, _ prefs: Prefs) -> String {
    let m = prefs.marked(p.text)
    return p.other == own ? prefs.native(m) : prefs.primary(m)
}

// A text of a card whose words of the language learned open their cards. The words are not
// marked: a tap on one with a card opens it, or offers the cards to choose from under it where it
// has several; a tap on any other does nothing. A word of the user's language on a card of the
// current deck opens its card in the deck of that language (Lemmas.otherDeck) the same way, for a
// look (ForeignWord). On a card only looked at, the words of its deck's language open cards of
// that deck, and those of the other language cards of the deck learned, if it teaches that
// language. A hold offers «Скопировать» (copy), the text
// without stress marks. heads: the words in [ ] may open cards too; on a word card they are its
// own headword and are shown in the accent colour. With VoiceOver the text is one element with
// an action for each card it opens; without it each word that opens cards is a button.
struct LinkedText: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.shown) private var sh
    // On a card the text follows the font size of the settings (CardScale.swift).
    @Environment(\.cardScale) private var k
    let text: String
    let own: Bool
    let links: [String: [String]]?
    var heads = true
    var serif = false
    var size: CGFloat = 17
    // Under the text, read with it and copied with it: the translation of an example, as the
    // card has it. It is a text of the user's language: its words open cards as those of a note do.
    var under: String?
    // The word of the text the tour points at.
    var anchor: String?
    // Before the text on its first line, and no part of its words: the word of a related row and
    // the dash before its translation (RelatedList). leadCopied: what a copy takes of it.
    var lead: AnyView?
    var leadCopied = ""
    // Where the marks of the search are, for the UI tests.
    var place: String?

    // A run of the text a line does not break inside: up to and with the spaces after it. other:
    // the piece is in the other language of the deck than the text.
    private struct Chunk {
        var pieces: [(text: String, keys: [String]?, head: Bool, raw: String, other: Bool, foreign: String?)]
    }

    // The deck a word of the other language of the card opens a card of: from a card of the deck
    // learned, the deck that teaches the user's language, for a look; from a card only looked at,
    // the deck learned, if it teaches the language of that word.
    private var otherDeck: String? {
        let d = sh.deck(model)
        if sh.looking { return model.deck.target == d.native ? model.deck.id : nil }
        return Lemmas.otherDeck(d, Decks.all)?.id
    }

    private func chunks(_ text: String, own: Bool) -> [Chunk] {
        let d = sh.deck(model)
        let prefs = sh.prefs(model)
        var out: [Chunk] = []
        var cur = Chunk(pieces: [])
        // The run has had its spaces: what is not a space starts the next one.
        var spaced = false
        let away = otherDeck != nil
        func add(_ text: String, _ keys: [String]?, _ head: Bool, _ raw: String, _ other: Bool, _ foreign: String?) {
            if spaced {
                out.append(cur)
                cur = Chunk(pieces: [])
                spaced = false
            }
            cur.pieces.append((text, keys, head, raw, other, foreign))
        }
        for piece in Lemmas.pieces(text, own: own, target: d.target, native: d.native) {
            let s = shownPiece(piece, own: own, prefs)
            let head = own && piece.head
            let keys = piece.learned && (heads || !piece.head) ? links?[Lemmas.lookupKey(piece.text, target: d.target)] : nil
            if piece.word {
                add(s, keys, head, piece.text, piece.other, keys == nil && away && piece.foreign ? piece.text : nil)
                continue
            }
            // Between the words: the spaces end a run, a mark after them goes with the next word.
            var part = ""
            for ch in s {
                let space = ch.isWhitespace && ch != "\u{00A0}"
                if !space && spaced && !part.isEmpty {
                    cur.pieces.append((part, nil, head, part, piece.other, nil))
                    part = ""
                }
                if !space && spaced {
                    out.append(cur)
                    cur = Chunk(pieces: [])
                    spaced = false
                }
                part.append(ch)
                if space { spaced = true }
            }
            if !part.isEmpty { cur.pieces.append((part, nil, head, part, piece.other, nil)) }
        }
        if !cur.pieces.isEmpty { out.append(cur) }
        return out
    }

    private var font: Font { serif ? .serif(size * k) : .ui(size * k) }
    private var headFont: Font { serif ? .serif(size * k, .semibold) : .ui(size * k, .semibold) }
    private var underFont: Font { .ui(14 * k) }
    private var underHeadFont: Font { .ui(14 * k, .semibold) }

    // The whole text as it is copied: without the marks of [ ] and with its translation.
    private var copied: String {
        let d = sh.deck(model)
        let prefs: Prefs = sh.prefs(model)
        func shown(_ s: String, _ own: Bool) -> String {
            let parts: [String] = Lemmas.pieces(s, own: own, target: d.target, native: d.native).map { shownPiece($0, own: own, prefs) }
            return parts.joined()
        }
        let text: String = leadCopied + shown(self.text, own)
        guard let under else { return text }
        return text + "\n" + shown(under, false)
    }

    // Where what the search looked for is in the text, by its pieces: the spans of each in its
    // own UTF-16 offsets; and the whole text with them marked, for the UI tests.
    private func marks(_ all: [Chunk], own: Bool) -> (pieces: [[Range<Int>]], whole: AttributedString)? {
        guard let q = sh.found, !q.isEmpty else { return nil }
        let d = sh.deck(model)
        let pieces = all.flatMap(\.pieces)
        let shown = pieces.map(\.text).joined()
        let braced = pieces.map { $0.other ? "{" + $0.text + "}" : $0.text }.joined()
        let lang = own ? d.target : d.native
        let spans = SearchCore.marks(braced, q, [lang, lang == d.target ? d.native : d.target], dir: sh.dir(model), learn: model.searched.target)
        var at = 0
        var out: [[Range<Int>]] = []
        for piece in pieces {
            let len = piece.text.utf16.count
            out.append(spans.compactMap { r in
                let lo = max(r.lowerBound, at), hi = min(r.upperBound, at + len)
                return lo < hi ? (lo - at)..<(hi - at) : nil
            })
            at += len
        }
        var whole = AttributedString(shown)
        markSpans(&whole, shown, spans, model.palette.highlight)
        return (out, whole)
    }

    var body: some View {
        let all = chunks(text, own: own)
        let target = anchored(all)
        let found = marks(all, own: own)
        let below = under.map { chunks($0, own: false) }
        let belowFound = below.flatMap { marks($0, own: false) }
        let pieces = (all + (below ?? [])).flatMap(\.pieces)
        let keys: [String] = pieces.flatMap { $0.keys ?? [] }
        let foreign: [AwayWord] = pieces.compactMap { p in p.foreign.map { AwayWord(word: $0, shown: p.text) } }
        VStack(alignment: .leading, spacing: 2) {
            flow(all, found, font: font, headFont: headFont, color: model.palette.text, lead: lead, target: target)
            if let below {
                flow(below, belowFound, font: underFont, headFont: underHeadFont, color: model.palette.secondary, lead: nil, target: nil)
                    .traceMarks("translation", belowFound?.whole ?? AttributedString())
            }
        }
        .traceMarks(place ?? (own ? "example" : "note"), found?.whole ?? AttributedString())
        .frame(maxWidth: .infinity, alignment: .leading)
        .contentShape(Rectangle())
        .textSelection(.disabled)
        .copyable(copied)
        .modifier(ReaderActions(text: Translit.copied(copied), cards: once(keys), foreign: foreign, away: otherDeck))
    }

    // The runs of a text laid out as a paragraph, each word that opens cards a word of its own.
    private func flow(_ all: [Chunk], _ found: (pieces: [[Range<Int>]], whole: AttributedString)?, font: Font, headFont: Font, color: Color,
                      lead: AnyView?, target: (Int, Int)?) -> some View {
        let p = model.palette
        // The first piece of each run, in the pieces of the whole text.
        let starts = all.reduce(into: [0]) { $0.append($0.last! + $1.pieces.count) }
        return WordFlow {
            if let lead { lead }
            ForEach(Array(all.enumerated()), id: \.offset) { c, chunk in
                HStack(alignment: .firstTextBaseline, spacing: 0) {
                    ForEach(Array(chunk.pieces.enumerated()), id: \.offset) { i, piece in
                        let shown: AttributedString = {
                            var a = AttributedString(piece.text)
                            if let found { markSpans(&a, piece.text, found.pieces[starts[c] + i], p.highlight) }
                            return a
                        }()
                        let text: Text = Text(shown).font(piece.head ? headFont : font).foregroundColor(piece.head ? p.accent : color)
                        if let keys = piece.keys {
                            LinkedWord(text: text, keys: keys)
                                .tourAnchor(target?.0 == c && target?.1 == i ? "card.word" : nil)
                        } else if let word = piece.foreign, let deck = otherDeck {
                            ForeignWord(text: text, word: word, deck: deck)
                        } else {
                            PlainPiece(text: text)
                        }
                    }
                }
                .fixedSize()
            }
        }
    }

    // The first word that opens cards and is the word the tour points at: its run and its place.
    private func anchored(_ all: [Chunk]) -> (Int, Int)? {
        guard let anchor else { return nil }
        for (c, chunk) in all.enumerated() {
            if let i = chunk.pieces.firstIndex(where: { $0.keys != nil && $0.raw == anchor }) { return (c, i) }
        }
        return nil
    }
}

// The cards the words of a text open, each once, in their order.
func once(_ keys: [String]) -> [String] {
    var out: [String] = []
    for k in keys where !out.contains(k) { out.append(k) }
    return out
}

// A piece of a text that opens nothing. It takes a tap itself, which does nothing: as a Text with
// no gesture, «твог» of an example on an iPad Pro 13 let the tap on it open the card of «твоей»,
// the word of the translation under it.
private struct PlainPiece: View {
    let text: Text

    var body: some View {
        text.contentShape(Rectangle()).onTapGesture {}
    }
}

extension AppModel {
    // Some cards of deck d, read alone from its file, for the names of the actions of VoiceOver.
    // Its patch, which may be large, is read off the main actor too.
    func cardsAlone(_ d: Deck, _ keys: [String]) async -> OtherDecks.Held? {
        guard !keys.isEmpty else { return nil }
        let kept = dict.kept(d)
        let words = await Task.detached(priority: .userInitiated) { Dict.cards(deck: d, keys: keys, patch: kept?.read()) }.value
        return words.isEmpty ? nil : OtherDecks.Held(deck: d, words: words)
    }

    // The cards the words open in deck d, by Lemmas.lookupKey, from its word index: the deck itself
    // is not loaded. None for a deck whose patch came without an index: there only a tap finds them.
    func cardsOf(_ words: [String], in d: Deck) async -> [String: [String]] {
        if words.isEmpty { return [:] }
        if d.id == deck.id { return await lookUp(Set(words)) }
        guard let look = await LemmaCache.index(d, kept: dict.kept(d)) else { return [:] }
        return look.resolve(words)
    }
}

// A word of the other language in a text: as the text has it, and as the card shows it.
struct AwayWord: Equatable {
    let word: String
    let shown: String
}

// With VoiceOver: the text is one element, the cards its words open and the copy in its actions,
// then its words of the other language (foreign) that have a card in the deck away. Those are named
// as the text has them, as on Android: which have a card the word index of that deck tells, and no
// card of it is read before one is asked for.
struct ReaderActions: ViewModifier {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @Environment(\.shown) private var sh
    // Tests set running, as no VoiceOver is on their simulators, and are told the actions of each
    // text by offered.
    @MainActor static var running = false
    @MainActor static var offered: ((String, [Action]) -> Void)?

    struct Action {
        let title: String
        let run: @MainActor () -> Void
    }

    var on = true
    let text: String
    let cards: [String]
    var foreign: [AwayWord] = []
    var away: String?
    // On a card only looked at before its deck is in, the cards the words open: the few cards read
    // for the card itself have none of them.
    @State private var read: OtherDecks.Held?
    // The cards of the words of the other language, by Lemmas.lookupKey.
    @State private var known: [String: [String]] = [:]
    // The cards a word of several offers, and that word.
    @State private var choice: [Word] = []
    @State private var chosen = ""
    @State private var choosing = false

    private var awayDeck: Deck? { away.flatMap { id in Decks.all.first { $0.id == id } } }

    private func card(_ k: String) -> Word? {
        sh.word(model, k) ?? (read?.deck.id == sh.other?.deck.id ? read?.byKey[k] : nil)
    }

    // The deck is held before its card opens, so that the card, once there, is read alone at once.
    private func open(_ key: String, _ d: Deck) {
        guard d.id != model.deck.id else { return router.go(.detail(key)) }
        let mine = "reader:" + UUID().uuidString
        OtherDecks.shared.hold(d.id, mine, dir: model.repo.store.dir) { [dict = model.dict] in dict.stored($0) }
        router.go(.detail(key, deck: d.id))
        OtherDecks.shared.releaseSoon(d.id, mine)
    }

    // The cards of a word of several, to choose from. They are read alone; the user may have left
    // the card or opened another word meanwhile.
    private func offer(_ keys: [String], _ word: String, _ d: Deck) {
        wordTaps += 1
        let tap = wordTaps, at = router.path
        Task {
            var found: [Word] = keys.compactMap { model.repo.word($0) }
            if d.id != model.deck.id {
                let alone = await model.cardsAlone(d, keys)
                found = alone?.words ?? []
            }
            guard wordTaps == tap, router.path == at, !found.isEmpty else { return }
            choice = found
            chosen = word
            choosing = true
        }
    }

    private var actions: [Action] {
        var out: [Action] = []
        for k in cards {
            guard let w = card(k) else { continue }
            out.append(Action(title: t("Открыть карточку: %s", sh.prefs(model).headword(w))) { router.go(.detail(k, deck: sh.other?.deck.id)) })
        }
        out.append(Action(title: t("Скопировать")) { UIPasteboard.general.string = text })
        guard let d = awayDeck else { return out }
        var had: Set<String> = []
        for f in foreign {
            let key = Lemmas.lookupKey(f.word, target: d.target)
            guard let keys = known[key], let first = keys.first, had.insert(key).inserted else { continue }
            out.append(Action(title: t("Открыть карточку: %s", f.shown)) {
                if keys.count == 1 { open(first, d) } else { offer(keys, f.shown, d) }
            })
        }
        return out
    }

    // A card to choose, in one line: its headword, its part of speech and its first meaning.
    private func line(_ w: Word, _ prefs: Prefs) -> String {
        [prefs.headword(w), Labels.pos(w.pos), prefs.native(w.meanings.first ?? "")].filter { !$0.isEmpty }.joined(separator: " · ")
    }

    func body(content: Content) -> some View {
        if on && (voiceOver || Self.running) {
            let missing: [String] = sh.other == nil ? [] : cards.filter { sh.word(model, $0) == nil }
            let actions = self.actions
            let _ = Self.offered?(text, actions)
            content
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(text)
                .accessibilityActions {
                    ForEach(Array(actions.enumerated()), id: \.offset) { _, a in Button(a.title) { a.run() } }
                }
                .confirmationDialog(chosen, isPresented: $choosing, titleVisibility: .visible) {
                    if let d = awayDeck {
                        ForEach(choice, id: \.key) { w in
                            Button(line(w, awayPrefs(d))) { open(w.key, d) }
                        }
                    }
                }
                .task(id: [sh.other?.deck.id ?? ""] + missing) {
                    guard let d = sh.other?.deck, !missing.isEmpty else { return }
                    let alone = await model.cardsAlone(d, missing)
                    if !Task.isCancelled { read = alone }
                }
                .task(id: [away ?? ""] + foreign.map(\.word)) {
                    known = [:]
                    guard let d = awayDeck else { return }
                    let found = await model.cardsOf(foreign.map(\.word), in: d)
                    if !Task.isCancelled { known = found }
                }
        } else {
            content
        }
    }

    // The settings with the languages and scripts of deck d.
    private func awayPrefs(_ d: Deck) -> Prefs {
        var p = model.prefs
        p.deckId = d.id
        return p
    }
}

// Where the cards a word of several offers stand, by where the word was tapped: under it in the
// upper half of the screen, over it in the lower half. The popup does not scroll: under a word
// low on the screen it had too little room, and the screen cut its cards. The arrow edge is the
// edge of the popup: .top puts it under the word.
@MainActor
private func choiceEdge(_ tap: CGPoint) -> Edge {
    tap.y < UIScreen.main.bounds.height / 2 ? .top : .bottom
}

// The taps on words so far: a tap whose cards take a while to read opens nothing once another
// word was tapped.
@MainActor private var wordTaps = 0

// A word that opens a card, or offers its cards to choose from, under it or over it: one of the
// deck of the card.
private struct LinkedWord: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.shown) private var sh
    let text: Text
    let keys: [String]
    @State private var choosing = false
    @State private var edge = Edge.top
    // On a card only looked at before its deck is in, the cards offered read alone: the few
    // cards read for the card itself have none of them.
    @State private var read: OtherDecks.Held?

    var body: some View {
        // Taken here: read only inside the popover, a change of it would not draw this word anew,
        // and the popover would open with the few cards of before, none of them to choose.
        let held = read ?? sh.other
        text
            .contentShape(Rectangle())
            .onTapGesture(coordinateSpace: .global) { at in
                TouchLog.note("tap on the word of \(keys.joined(separator: ", "))")
                edge = choiceEdge(at)
                wordTaps += 1
                if keys.count == 1 {
                    router.go(.detail(keys[0], deck: sh.other?.deck.id))
                } else if let o = sh.other, keys.contains(where: { o.byKey[$0] == nil }) {
                    // Kept here, not with the cards of the deck read alone: those changed would
                    // draw the card anew, this word with it, and the choice would be lost.
                    let d = o.deck, want = keys, kept = model.dict.stored(o.deck), from = router.path, tap = wordTaps
                    Task {
                        let words = await Task.detached(priority: .userInitiated) { Dict.cards(deck: d, keys: want, patch: kept) }.value
                        // The user may have left the card or tapped another word meanwhile.
                        guard wordTaps == tap, router.path == from, !words.isEmpty else { return }
                        read = OtherDecks.Held(deck: d, words: words)
                        choosing = true
                    }
                } else {
                    read = nil
                    choosing = true
                }
            }
            .accessibilityAddTraits(.isButton)
            .accessibilityIdentifier("word")
            .popover(isPresented: $choosing, attachmentAnchor: .rect(.bounds), arrowEdge: edge) {
                CardChoice(keys: keys, held: held) { k in
                    choosing = false
                    router.go(.detail(k, deck: sh.other?.deck.id))
                }
                .environmentObject(model)
                .presentationCompactAdaptation(.popover)
            }
    }
}

// A word of the user's language: a tap holds the deck of that language and loads it unless it is
// held already, looks the word up in it as a word of the language learned is looked up in the
// deck learned (Lemmas), and opens its card there for a look, or offers its cards to choose
// from. A word without a card does nothing: which have one is not known before the tap. The card
// opened holds the deck while it is on the stack. On a card only looked at, deck is the deck
// learned: the word is looked up there, and its card opens as any of that deck.
private struct ForeignWord: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    let text: Text
    let word: String
    let deck: String
    @State private var keys: [String] = []
    @State private var held: OtherDecks.Held?
    @State private var choosing = false
    @State private var edge = Edge.top
    // The tap under way, and what holds the deck for it: each tap its own, so that one let go
    // does not let go the deck another still needs.
    @State private var opening: Task<Void, Never>?
    @State private var holder = ""

    var body: some View {
        text
            .contentShape(Rectangle())
            .onTapGesture(coordinateSpace: .global) { at in
                TouchLog.note("tap on «\(word)» of \(deck)")
                edge = choiceEdge(at)
                opening?.cancel()
                wordTaps += 1
                let tap = wordTaps
                opening = Task { await open(tap) }
            }
            .accessibilityIdentifier("foreign-word")
            .popover(isPresented: $choosing, attachmentAnchor: .rect(.bounds), arrowEdge: edge) {
                CardChoice(keys: keys, held: held) { k in
                    choosing = false
                    router.go(.detail(k, deck: deck == model.deck.id ? nil : deck))
                }
                .environmentObject(model)
                .presentationCompactAdaptation(.popover)
            }
            .onChange(of: choosing) { _, now in
                if !now { letGo() }
            }
            // A tap still under way when the user leaves gives up, and a choice left open lets
            // its deck go: nothing opens over the screen the user went to.
            .onDisappear {
                opening?.cancel()
                opening = nil
                choosing = false
                letGo()
            }
    }

    private func letGo() {
        guard held != nil else { return }
        held = nil
        OtherDecks.shared.releaseSoon(deck, holder)
    }

    // Looked up in the word index of the deck, which needs none of its cards: a word of none opens
    // nothing, and the deck is not loaded. Else the cards found are read alone and shown at once,
    // while the deck is held and loaded unless held already. Without an index the word is looked
    // up in the cards once they are in.
    private func open(_ tap: Int) async {
        Timing.tapped()
        guard let d = Decks.all.first(where: { $0.id == deck }) else { return }
        let others = OtherDecks.shared
        let at = router.path
        // The index and the deck take a while on the first tap: the user may have gone on.
        let still = { !Task.isCancelled && wordTaps == tap && router.path == at }
        let key = Lemmas.lookupKey(word, target: d.target)
        if deck == model.deck.id {
            let found = await model.lookUp([word])[key] ?? []
            guard still() else { return }
            if found.count > 1 {
                keys = found
                choosing = true
            } else if let k = found.first {
                router.go(.detail(k))
            }
            Timing.opened()
            return
        }
        let look = await LemmaCache.index(d, kept: model.dict.kept(d))
        let known = look.map { $0.resolve([word])[key] ?? [] }
        guard still(), known?.isEmpty != true else { return }
        let mine = "tap:" + UUID().uuidString
        var kept = false
        let stored: (Deck) -> DictPatch? = { [dict = model.dict] in dict.stored($0) }
        others.hold(deck, mine, dir: model.repo.store.dir, patch: stored)
        defer { if !kept { others.releaseSoon(deck, mine) } }
        // The cards found are read alone, and the deck comes after them; without an index, the
        // deck first.
        var shown: OtherDecks.Held?
        if let known { shown = await others.peek(deck, known, patch: stored) } else { shown = await others.loaded(deck) }
        guard let h = shown, still() else { return }
        var found = known ?? []
        if known == nil { found = Lemmas.resolve(await others.lemmas(h, forms: model.repo.forms), [word])[key] ?? [] }
        guard still() else { return }
        if found.count > 1 {
            letGo()
            keys = found
            held = h
            holder = mine
            kept = true
            choosing = true
            Timing.opened()
            return
        }
        if let k = found.first {
            router.go(.detail(k, deck: deck))
            Timing.opened()
        }
    }
}

// The cards a word of several opens: each with its headword, its part of speech and its first
// meaning, the most frequent first. held: the deck of the cards when it is not the current one.
private struct CardChoice: View {
    @EnvironmentObject var model: AppModel
    let keys: [String]
    var held: OtherDecks.Held?
    let onPick: (String) -> Void

    var body: some View {
        let p = model.palette
        let sh = Shown(other: held)
        let prefs = sh.prefs(model)
        VStack(alignment: .leading, spacing: 0) {
            ForEach(keys, id: \.self) { k in
                if let c = sh.word(model, k) {
                    Button { onPick(k) } label: {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(prefs.headword(c)).font(.ui(16, .semibold)).foregroundStyle(p.word)
                            let about = [Labels.pos(c.pos), prefs.native(c.meanings.first ?? "")].filter { !$0.isEmpty }
                            Text(about.joined(separator: " · ")).font(.ui(13)).foregroundStyle(p.secondary)
                        }
                        .multilineTextAlignment(.leading)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 16).padding(.vertical, 10)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("choice:\(k)")
                }
            }
        }
        .frame(minWidth: 220, maxWidth: 320)
        .padding(.vertical, 6)
        .background(p.card)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("card-choice")
    }
}

// The speaker before an example, which says it: a tap on the example itself opens the cards of
// its words. The examples of the reference have it too.
struct ExampleSpeaker: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.shown) private var sh
    @Environment(\.cardScale) private var k
    let text: String

    var body: some View {
        let p = model.palette
        // A target of 40pt, the circle of 30pt in its corner, 10pt before the text; on a card they
        // grow with its text.
        let circle: CGFloat = 30 * k, target: CGFloat = 40 * k
        let icon: Font = .ui(13 * k)
        Button { sh.speak(model, text) } label: {
            Image(systemName: "speaker.wave.2.fill").font(icon).foregroundStyle(p.accent)
                .frame(width: circle, height: circle).background(Circle().fill(p.highlight))
                .frame(width: target, height: target, alignment: .topLeading)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(t("Произнести пример"))
        .accessibilityIdentifier("example-speaker")
    }
}

// An example of a card: the speaker, the text whose words open their cards, its translation, and
// the note on it, if it has one (ExampleNote.swift).
struct ExampleRow: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.shown) private var sh
    let w: Word
    let e: Example
    let links: [String: [String]]?
    @Environment(\.cardScale) private var k
    var heads = true
    var anchor: String?
    @State private var note: OpenedNote?

    private var noteId: String { OpenedNote.id(sh.deck(model), w.key, e.text) }
    private var opened: OpenedNote? { note?.id == noteId ? note : nil }

    private func loadNote() {
        guard let notes = model.notes else { return }
        let id = noteId, d = sh.deck(model), key = w.key, sentence = e.text
        note = OpenedNote(id: id)
        Task { @MainActor in
            let text = await notes.note(d, key: key, sentence: sentence)
            let gone = !notes.has(d, key: key, sentence: sentence)
            // The site has other notes now, and none on this example: its "?" goes.
            if gone { model.notesRead += 1 }
            guard note?.id == id else { return }
            note = gone ? nil : OpenedNote(id: id, text: text, failed: text == nil)
            if !gone {
                // As the note shows: its words of the other language in their own script.
                let prefs = sh.prefs(model)
                let said = text.map { prefs.native(prefs.marked($0)) } ?? t("Не удалось загрузить пояснение")
                AccessibilityNotification.Announcement(said).post()
            }
        }
    }

    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            // The words of an imported example open the cards of its deck.
            if w.imported {
                VStack(alignment:.leading,spacing:4) {
                    ImportedText(w: w, text: e.text, font: .serif(17*k), example: true)
                    Text(verbatim:e.tr).font(.ui(14*k)).foregroundStyle(model.palette.secondary)
                }
            } else {
                ExampleSpeaker(text: plain(e.text))
                VStack(alignment: .leading, spacing: 0) {
                    LinkedText(text: e.text, own: true, links: links, heads: heads, serif: true, size: 17, under: e.tr, anchor: anchor)
                        .padding(.top, 3)
                    if let opened { ExampleNoteText(w: w, note: opened, retry: loadNote) }
                }
                if model.notes?.has(sh.deck(model), key: w.key, sentence: e.text) == true {
                    ExampleNoteButton(open: opened != nil) {
                        if opened != nil { note = nil } else { loadNote() }
                    }
                }
            }
        }
        .task(id: "\(sh.deck(model).id)\n\(w.key)") {
            if !w.imported, let notes = model.notes, await notes.check(sh.deck(model)) { model.notesRead += 1 }
        }
    }
}

@MainActor
enum ImportedLinks {
    // The repo itself, not its address: a freed one's address may be taken by the next.
    static var last: (repo: Repo, index: ImportedIndex)?
}

// A text of an imported card with the formatting of its deck (AnkiMarkup): bold, italic and line
// breaks, and its links to the cards of the deck, in the link colour, which open them. A link to a
// word the deck has no card of is text. In an example a word opens the card of the deck it is the
// headword of, unmarked, as the words of the built-in examples do, and the studied word is
// highlighted. Nothing opens while opens is off. A link opens through an address of the text
// that names the card by its place in keys. VoiceOver opens the cards as in LinkedText; the text is
// told and copied as it is, for an accent may be a part of the word in its language.
struct ImportedText: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.shown) private var sh
    let w: Word
    let text: String
    let font: Font
    var color: Color?
    var example = false
    var opens = true
    @State private var index: ImportedIndex?
    private static let scheme = "reci-card:"

    var body: some View {
        let p = model.palette
        let (shown, keys) = content(index, accent: p.accent)
        Text(shown)
            .font(font)
            .foregroundStyle(color ?? p.text)
            .tint(example ? color ?? p.text : p.link)
            // The UI tests see the links by it: the text is one element with none of them in it.
            .accessibilityIdentifier(keys.isEmpty ? "" : "imported-links")
            .environment(\.openURL, OpenURLAction { url in
                if let n = Int(url.absoluteString.dropFirst(Self.scheme.count)), keys.indices.contains(n) { router.go(.detail(keys[n], deck: sh.other?.deck.id)) }
                return .handled
            })
            .task(id: opens ? sh.other.map { ObjectIdentifier($0) } ?? ObjectIdentifier(model.repo) : nil) {
                if opens { index = await model.importedIndex(sh.other) } else { index = nil }
            }
            .modifier(ReaderActions(on: opens, text: String(shown.characters), cards: once(keys)))
    }

    func content(_ index: ImportedIndex?, accent: Color) -> (AttributedString, [String]) {
        var out = AttributedString(), keys = [String]()
        func opening(_ s: String, _ key: String?) -> AttributedString {
            var a = AttributedString(s)
            if let key {
                a.link = URL(string: Self.scheme + String(keys.count))
                keys.append(key)
            }
            return a
        }
        if example {
            for part in Word.markedParts(text) {
                let u = part.text.unicodeScalars
                var shown = AttributedString(), at = u.startIndex
                for t in AnkiMarkup.words(part.text) {
                    guard let key = index?.open(w.importedFamily, t.word, except: w.key) else { continue }
                    shown += AttributedString(String(String.UnicodeScalarView(u[at..<t.range.lowerBound])))
                    shown += opening(t.word, key)
                    at = t.range.upperBound
                }
                shown += AttributedString(String(String.UnicodeScalarView(u[at...])))
                if part.marked {
                    shown.foregroundColor = accent
                    shown.font = font.weight(.semibold)
                }
                out += shown
            }
        } else {
            for (i, line) in text.components(separatedBy: "\n").enumerated() {
                if i > 0 { out += AttributedString("\n") }
                for r in AnkiMarkup.runs(line) {
                    var a = opening(r.text, r.link.flatMap { index?.open(w.importedFamily, $0, except: w.key) })
                    var intent: InlinePresentationIntent = []
                    if r.bold { intent.insert(.stronglyEmphasized) }
                    if r.italic { intent.insert(.emphasized) }
                    if !intent.isEmpty { a.inlinePresentationIntent = intent }
                    out += a
                }
            }
        }
        return (out, keys)
    }
}

// Runs of text laid out as the lines of a paragraph: each on the line while it fits, the next
// line under the tallest of the line before.
struct WordFlow: Layout {
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        let lines = self.lines(width, subviews)
        let w = lines.map { $0.width }.max() ?? 0
        return CGSize(width: width.isFinite ? width : w, height: lines.reduce(0) { $0 + $1.height })
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var y = bounds.minY
        for line in lines(bounds.width, subviews) {
            var x = bounds.minX
            for i in line.items {
                let size = subviews[i].sizeThatFits(.unspecified)
                let fit = min(size.width, bounds.width)
                subviews[i].place(at: CGPoint(x: x, y: y + line.baseline - (subviews[i].dimensions(in: .unspecified)[.firstTextBaseline])),
                                  proposal: ProposedViewSize(width: fit, height: size.height))
                x += fit
            }
            y += line.height
        }
    }

    private struct Line {
        var items: [Int] = []
        var width: CGFloat = 0
        var height: CGFloat = 0
        var baseline: CGFloat = 0
    }

    private func lines(_ width: CGFloat, _ subviews: Subviews) -> [Line] {
        var out: [Line] = []
        var cur = Line()
        var below: CGFloat = 0
        for (i, s) in subviews.enumerated() {
            let size = s.sizeThatFits(.unspecified)
            let base = s.dimensions(in: .unspecified)[.firstTextBaseline]
            if !cur.items.isEmpty && cur.width + size.width > width {
                cur.height = cur.baseline + below
                out.append(cur)
                cur = Line()
                below = 0
            }
            cur.items.append(i)
            cur.width += min(size.width, width)
            cur.baseline = max(cur.baseline, base)
            below = max(below, size.height - base)
        }
        if !cur.items.isEmpty {
            cur.height = cur.baseline + below
            out.append(cur)
        }
        return out
    }
}

#if DEBUG
// UI tests: nothing read yet, as at a new start (UITestRestart).
extension LemmaCache {
    static func restartForUITest() {
        last = nil
        indexes = [:]
        readMs = [:]
        readingAhead = false
    }
}
#endif
