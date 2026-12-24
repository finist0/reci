import ReciCore
import SwiftUI
import UIKit

// The search over two decks and its marks, as on Android (data/OtherDecks.kt, ui/Shown.kt) and
// the web (repo.js holdDeck, ui.js markFound).

// The cards of decks other than the current one, loaded only while something holds them. The
// search holds the deck searched along with the current one (SearchCore.pairedDeck) while it, or
// a card of that deck, is on the navigation stack, so that a second deck is not kept for good; a
// tap on a word of the user's language on a card holds the deck of that language
// (Lemmas.otherDeck) the same way. Its reference is not loaded: a card of it opens no topic.
@MainActor
final class OtherDecks: ObservableObject {
    static let shared = OtherDecks()

    final class Held {
        let deck: Deck
        let words: [Word]
        let byKey: [String: Word]
        // The search index of its cards, made once, off the main thread, by the search.
        var index: SearchCore.Index?
        // The lookup of the words of its cards (Lemmas.prepare), made once, off the main thread,
        // by a tap on a word of the user's language on a card of the current deck.
        var lemmas: Lemmas.Prepared?
        // Its imported cards by their headwords, made once, off the main thread, by the first of
        // them shown.
        var imported: ImportedIndex?

        init(deck: Deck, words: [Word]) {
            self.deck = deck
            self.words = words
            var m: [String: Word] = [:]
            for w in words where m[w.key] == nil { m[w.key] = w }
            byKey = m
        }

        // The card for a word mentioned elsewhere, as Repo.wordByCyr.
        lazy var byCyr: [String: Word] = {
            var m: [String: Word] = [:]
            for w in words where (w.level > 0 || w.pos == "phrase") && m[w.cyr] == nil { m[w.cyr] = w }
            return m
        }()

        // The comparisons that discuss a word, as Repo.comparesFor.
        lazy var compares: [String: [Word]] = {
            var m: [String: [Word]] = [:]
            for c in words where c.pos == "compare" {
                for r in c.related { m[r.word, default: []].append(c) }
            }
            return m
        }()
    }

    private final class Entry {
        var holders: Set<String> = []
        var held: Held?
    }

    private var entries: [String: Entry] = [:]
    // Cards of decks held, read alone (peek) until the whole deck is in, by deck id.
    private var alone: [String: Held] = [:]
    // How long the last read of cards alone took, for the timing test; -1 before any.
    static var peekMs = -1
    // UI tests: "-uitest-decks-wait" keeps the cards of a deck held from coming in, so that a test
    // sees what shows of it before them: the cards read alone.
    static let decksWait = ProcessInfo.processInfo.arguments.contains("-uitest-decks-wait")
    // UI tests: "-uitest-decks-on-touch" lets them in, once they are read, only as the next touch
    // after the test asked for it begins (TouchLog.arm): a deck that comes in under a finger.
    static let decksOnTouch = ProcessInfo.processInfo.arguments.contains("-uitest-decks-on-touch")
    // Bumped when the cards of a deck or their search index come in or go, so that the screens are
    // drawn again.
    @Published private(set) var version = 0

    // Holds the cards of deck id for holder, and loads them unless they are held already: its
    // cards as shipped, with the patch kept for that deck, and those imported for its pair into the
    // library in dir. A load that ends after the last holder let go is dropped.
    func hold(_ id: String, _ holder: String, dir: URL, patch: @escaping (Deck) -> DictPatch?) {
        guard let d = Decks.all.first(where: { $0.id == id }) else { return }
        if let e = entries[id] {
            e.holders.insert(holder)
            return
        }
        let e = Entry()
        e.holders.insert(holder)
        entries[id] = e
        version += 1
        if Self.decksWait { return }
        let kept = patch(d)
        Task {
            let words = await Task.detached(priority: .userInitiated) { Dict.load(deck: d, patch: kept).words + Repo.importedCards(dir, d) }.value
            #if DEBUG
            if Self.decksOnTouch {
                TouchLog.note("deck \(id) is read")
                await TouchLog.armedTouch()
                TouchLog.note("deck \(id) came in")
            }
            #endif
            guard self.entries[id] === e else { return }
            e.held = Held(deck: d, words: words)
            self.version += 1
        }
    }

    func release(_ id: String, _ holder: String) {
        guard let e = entries[id] else { return }
        e.holders.remove(holder)
        if e.holders.isEmpty {
            entries[id] = nil
            alone[id] = nil
            version += 1
        }
    }

    // Lets go a moment later: a tap that opens a card of the deck lets go once the screen of
    // that card holds it, so that its cards are not loaded again.
    func releaseSoon(_ id: String, _ holder: String) {
        Task {
            try? await Task.sleep(for: .seconds(1))
            self.release(id, holder)
        }
    }

    // The cards of a deck held and loaded, else nil.
    func held(_ id: String) -> Held? { entries[id]?.held }

    // The cards of a deck held, or those of it read alone until it is in.
    func shown(_ id: String) -> Held? { held(id) ?? alone[id] }

    // Some cards of deck id by key, for the screen of a card a tap opened and the cards a tap
    // offers, before the whole deck is in: read alone from its file (DeckFiles.cards) with the
    // patch of that deck on top, and kept with the others read alone while the deck is held,
    // which is enough to show them. The whole deck once it is in; nil if none is found.
    func peek(_ id: String, _ keys: [String], patch: @escaping (Deck) -> DictPatch?) async -> Held? {
        if let h = held(id) { return h }
        guard let d = Decks.all.first(where: { $0.id == id }) else { return nil }
        let want: [String] = keys.filter { alone[id]?.byKey[$0] == nil }
        if !want.isEmpty {
            let kept = patch(d)
            let (words, ms) = await Task.detached(priority: .userInitiated) { () -> ([Word], Int) in
                let t0 = Date()
                let words = Dict.cards(deck: d, keys: want, patch: kept)
                return (words, Int(Date().timeIntervalSince(t0) * 1000))
            }.value
            Self.peekMs = ms
            if let h = held(id) { return h }
            let had: [Word] = alone[id]?.words ?? []
            let new: [Word] = words.filter { w in !had.contains { $0.key == w.key } }
            if !new.isEmpty && entries[id] != nil {
                alone[id] = Held(deck: d, words: had + new)
                version += 1
            }
        }
        let h: Held? = held(id) ?? alone[id]
        return keys.contains { h?.byKey[$0] != nil } ? h : nil
    }

    // The cards the rows of the card key name, its synonyms, antonyms and words under «Ещё по
    // теме», found by their headwords in the word index of deck id (index) and read alone too
    // (DeckFiles.withNamed): kept with the others read alone while the deck is held, so that the
    // rows link at once, not once the deck is in, and a link opens its card at once. Nothing
    // without an index, or once the deck is in.
    func peekNamed(_ id: String, _ key: String, index: WordIndex.Finder?, patch: @escaping (Deck) -> DictPatch?) async {
        guard held(id) == nil, let finder = index, let h = alone[id], h.byKey[key] != nil else { return }
        let d = h.deck
        let had = h.words
        let kept = patch(d)
        let words = await Task.detached(priority: .userInitiated) { () -> [Word]? in
            DeckFiles.withNamed(had, key: key, headed: { finder.headed($0) }) { Dict.cards(deck: d, keys: $0, patch: kept) }
        }.value
        guard let words, held(id) == nil, entries[id] != nil else { return }
        // Cards read alone meanwhile, as those a tap offers, stay.
        let mine = Set(words.map(\.key))
        let others: [Word] = (alone[id]?.words ?? []).filter { !mine.contains($0.key) }
        alone[id] = Held(deck: d, words: others + words)
        version += 1
    }

    // Whether the cards of a deck held are still on their way.
    func loading(_ id: String) -> Bool { entries[id].map { $0.held == nil } ?? false }

    // The cards of a deck held, once they are in; nil if their load failed, the deck was let go or
    // the task waiting was cancelled: a cancelled sleep returns at once, and the wait would spin.
    func loaded(_ id: String) async -> Held? {
        while loading(id) {
            if Task.isCancelled { return nil }
            try? await Task.sleep(for: .milliseconds(50))
        }
        return held(id)
    }

    // The lookup of the words of a deck held, made off the main thread on the first call; forms:
    // the forms of nouns, for a deck that teaches Serbian.
    func lemmas(_ h: Held, forms: Forms.Data?) async -> Lemmas.Prepared {
        if let p = h.lemmas { return p }
        let (deck, words) = (h.deck, h.words)
        let p = await Task.detached(priority: .userInitiated) { Lemmas.prepare(words, target: deck.target, data: deck.target == "sr" ? forms : nil) }.value
        h.lemmas = p
        return p
    }

    // The search index of a deck held, made off the main thread on the first call.
    func index(_ h: Held, dict: DictUpdate) async -> SearchCore.Index {
        if let ix = h.index { return ix }
        let (deck, words) = (h.deck, h.words)
        let finder = await LemmaCache.searchForms(deck, words, dict: dict)
        let ix = await Task.detached(priority: .userInitiated) {
            SearchCore.index(deck, words, forms: { finder?.forms($0) ?? [] }, stemmer: Stem.of(deck.target))
        }.value
        h.index = ix
        version += 1
        return ix
    }
}

// The deck of the cards a screen shows, and what the search that opened it looked for. A card of
// another deck (other) is only looked at: its texts, the cards its words link to and its voice go
// by that deck; it has no answers, no star, no reference and no table of forms. found: the query
// marked on a card or a topic opened from the search.
struct Shown {
    var other: OtherDecks.Held?
    var found: String?

    var looking: Bool { other != nil }

    @MainActor func deck(_ m: AppModel) -> Deck { other?.deck ?? m.deck }

    // The settings with the deck of the card: its languages and scripts.
    @MainActor func prefs(_ m: AppModel) -> Prefs {
        guard let d = other?.deck else { return m.prefs }
        var p = m.prefs
        p.deckId = d.id
        return p
    }

    @MainActor func word(_ m: AppModel, _ key: String) -> Word? {
        if let o = other { return o.byKey[key] }
        return m.repo.word(key)
    }

    @MainActor func wordByCyr(_ m: AppModel, _ cyr: String) -> Word? {
        if let o = other { return o.byCyr[cyr] }
        return m.repo.wordByCyr(cyr)
    }

    @MainActor func comparesFor(_ m: AppModel, _ w: Word) -> [Word] {
        guard let o = other else { return m.repo.comparesFor(w) }
        return w.pos == "compare" ? [] : Array((o.compares[w.cyr] ?? []).prefix(2))
    }

    // A word said aloud in the voice of the deck of the card: another deck's in a voice of its
    // own, which leaves that of the deck learned as it was.
    @MainActor func speak(_ m: AppModel, _ text: String) {
        guard let o = other else { return m.speech.speak(text) }
        m.lookSpeech.deck = o.deck
        m.lookSpeech.speak(text)
    }

    // The direction the search looked in, "" for both: the one chosen for the pair searched,
    // which a card of the deck searched along goes by too.
    @MainActor func dir(_ m: AppModel) -> String {
        SearchCore.effectiveDir(m.prefs.searchDir, m.prefs.searchByMeaning, m.searched.target, m.searched.native)
    }

    // A text shown in the language own of the deck of the card, with what was searched marked:
    // folded as the search folds, at the start of a word, in the language and the direction the
    // search looked in (SearchCore.marks); a headword or a title (head) by any number of letters.
    // braced: the text with its parts in the other language of the deck in { }, when it has any.
    @MainActor func marked(_ m: AppModel, _ shown: String, own: String, head: Bool = false, braced: String? = nil) -> AttributedString {
        var a = AttributedString(shown)
        guard let q = found, !q.isEmpty else { return a }
        let d = deck(m)
        let langs = [own, own == d.target ? d.native : d.target]
        markSpans(&a, shown, SearchCore.marks(braced ?? shown, q, langs, head: head, dir: dir(m), learn: m.searched.target), m.palette.highlight)
        return a
    }

    // A text of a card in the language learned (an example, a word) or in the user's (a
    // translation, a note), from the card's text with its parts in { }: shown as the settings
    // show it, with what was searched marked.
    @MainActor func primary(_ m: AppModel, _ raw: String, head: Bool = false) -> AttributedString {
        let p = prefs(m)
        let braced = found == nil ? nil : Translit.mixed(raw, { p.primary($0) }, { "{" + p.native($0) + "}" })
        return marked(m, p.primary(raw), own: deck(m).target, head: head, braced: braced)
    }

    @MainActor func native(_ m: AppModel, _ raw: String, head: Bool = false) -> AttributedString {
        let p = prefs(m)
        let braced = found == nil ? nil : Translit.mixed(raw, { p.native($0) }, { "{" + p.primary($0) + "}" })
        return marked(m, p.native(raw), own: deck(m).native, head: head, braced: braced)
    }
}

// Marks the spans of a text a (UTF-16 offsets in text, as SearchCore.marks gives them) with the
// highlight colour behind them.
func markSpans(_ a: inout AttributedString, _ text: String, _ spans: [Range<Int>], _ color: Color) {
    for r in spans {
        let lo = String.Index(utf16Offset: r.lowerBound, in: text), hi = String.Index(utf16Offset: r.upperBound, in: text)
        guard let from = AttributedString.Index(lo, within: a), let to = AttributedString.Index(hi, within: a) else { continue }
        a[from..<to].swiftUI.backgroundColor = color
    }
}

private struct ShownKey: EnvironmentKey {
    static let defaultValue = Shown()
}

extension EnvironmentValues {
    var shown: Shown {
        get { self[ShownKey.self] }
        set { self[ShownKey.self] = newValue }
    }
}

// UI tests: the stretches of text marked on a screen, each with the place it is in, read from
// the value of an element "marks" ("headword:к|meaning:дом"). Without "-uitest…" there is none,
// and a release build has none at all.
struct FoundMarks: PreferenceKey {
    static var defaultValue: [String] = []
    static func reduce(value: inout [String], nextValue: () -> [String]) { value += nextValue() }

    #if DEBUG
    static let traced = ProcessInfo.processInfo.arguments.contains { $0.hasPrefix("-uitest") }
    #else
    static let traced = false
    #endif
}

extension View {
    // Tells the UI tests what is marked in a, a text shown in the place named where.
    func traceMarks(_ place: String, _ a: AttributedString) -> some View {
        #if DEBUG
        let found = FoundMarks.traced ? a.runs.filter { $0.swiftUI.backgroundColor != nil }.map { "\(place):" + String(a[$0.range].characters) } : []
        return transformPreference(FoundMarks.self) { $0 += found }
        #else
        return self
        #endif
    }

    // UI tests: the marks of a row of the search hits, in its accessibility value, as the marks
    // element has them ("hit:дом|hitmeaning:дом"): the rows of a list pass no preference out.
    func traceRowMarks(_ marks: [(place: String, text: AttributedString)]) -> some View {
        #if DEBUG
        var found: [String] = []
        if FoundMarks.traced {
            for m in marks {
                for run in m.text.runs where run.swiftUI.backgroundColor != nil {
                    let text: String = String(m.text[run.range].characters)
                    found.append(m.place + ":" + text)
                }
            }
        }
        return accessibilityValue(found.joined(separator: "|"))
        #else
        return self
        #endif
    }

    // The element the UI tests read the marks of the screen from.
    func marksForTests() -> some View {
        #if DEBUG
        return overlayPreferenceValue(FoundMarks.self) { marks in
            if FoundMarks.traced {
                Color.clear.frame(width: 1, height: 1)
                    .accessibilityElement()
                    .accessibilityLabel("marks")
                    .accessibilityValue(marks.joined(separator: "|"))
                    .accessibilityIdentifier("marks")
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            }
        }
        #else
        return self
        #endif
    }
}

#if DEBUG
// UI tests: no deck held, as at a new start (UITestRestart).
extension OtherDecks {
    func restartForUITest() {
        entries = [:]
        alone = [:]
        Self.peekMs = -1
        version += 1
    }

    var stateForUITest: String { "\(entries.count)/\(alone.count)" }
}
#endif
