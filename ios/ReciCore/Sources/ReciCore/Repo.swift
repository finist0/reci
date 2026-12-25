import Foundation

// The dictionary and the learning rules, ported from web/js/repo.js and data/Repo.kt; keep the
// three in step. tests/learning-scenarios.json checks all of them.
public final class Repo {
    public static let intro = 1
    public static let recall = 2
    public static let learned = 3
    private static let introStreak = 1
    private static let recallStreak = 3
    // A word answered «Не знаю» comes back this many cards later, while it is still fresh.
    private static let retryAfter = 5

    public let store: Store
    public private(set) var words: [Word] = []
    public private(set) var topics: [GrammarTopic] = []
    private var byKey: [String: Word] = [:]

    // Tests move time forward to make checks due.
    public var now: () -> Int = { Int(Date().timeIntervalSince1970 * 1000) }

    public private(set) var deckSections = [LibrarySection]()
    public private(set) var importedSections = [(String,String)]()
    private var importedProgress = [String:Progress]()
    public var telemetryPrefs: Prefs {
        var copy = prefs
        copy.categories = categories.filter { !$0.hasPrefix("S:") }
        if store.deck.words.isEmpty || (!categories.isEmpty && copy.categories.isEmpty) {
            copy.deckId = ""
            copy.categories = []
        }
        return copy
    }
    public func categoryName(_ id: String) -> String {
        importedSections.first { $0.0 == id }?.1 ?? Labels.category(id)
    }
    // The sections of a private deck of the pair, and its cards.
    public func sections(of family: String) -> [LibrarySection] { deckSections.filter { $0.family == family } }
    public func words(of family: String) -> [Word] {
        let ids = Set(sections(of: family).map(\.id))
        return words.filter { !ids.isDisjoint(with: $0.importedSections) }
    }
    private let studyGeneration: String?
    private var libraryRevision: Int?
    private let attachLibrary: Bool
    private let shippedWords: [Word]
    private var pairCategories: [String]?
    public var categories: [String] { pairCategories ?? prefs.categories }
    private var selectionWriteFailed = false
    public var onLibraryWriteError: (() -> Void)? {
        didSet {
            if selectionWriteFailed, let onLibraryWriteError {
                selectionWriteFailed = false
                onLibraryWriteError()
            }
        }
    }
    private func selectionFailure() {
        if let onLibraryWriteError { onLibraryWriteError() } else { selectionWriteFailed = true }
    }

    private func attachImports() throws {
        let deck = store.deck
        guard let library = store.library else { return }
        libraryRevision = try library.revision()
        deckSections = try library.sections(deck.target,deck.native)
        importedSections = deckSections.map { ($0.id, $0.familyName == $0.name ? $0.name : $0.familyName + " · " + $0.name) }
        let initial = deck.words.isEmpty ? importedSections.map { $0.0 } : prefs.categories
        var saved = try library.selection(deck.target, deck.native)
        // The shared course stands in for a selection never made or left without its decks.
        var shared = saved == nil
        if saved == nil, try !library.pairs().isEmpty {
            do { saved = try store.studyWrite(studyGeneration) { try library.initializeSelection(deck.target,deck.native,initial) } }
            catch { saved = initial; selectionFailure() }
        }
        let available = Set(importedSections.map { $0.0 })
        pairCategories = saved.map { ids in
            let valid = ids.filter { !$0.hasPrefix("S:") || available.contains($0) }
            if !ids.isEmpty && valid.isEmpty {
                shared = true
                return initial
            }
            return valid
        }
        if !deck.words.isEmpty, var ids = pairCategories {
            let edited = store.legacyCourseEdited
            // With the shared course comes what the favourites replaced in it.
            if shared || edited { store.keepFavBefore(deck.native,store.favBefore("")) }
            if edited {
                ids = prefs.categories + ids.filter { $0.hasPrefix("S:") }
                do { try store.studyWrite(studyGeneration) { try library.select(deck.target,deck.native,ids) }; pairCategories = ids }
                catch { selectionFailure() }
            }
            if pairCategories == ids { store.publishCourse(ids) }
        }
        for r in try library.cards(deck.target) where r.translation == deck.native {
            let state = r.progress
            let w = Word(card: r, pair: deck.pair)
            importedProgress[w.key] = state
            words.append(w)
        }
    }

    // The cards imported for the pair of a deck not learned, without their progress; a library of
    // its own, as they are read on another thread. None if there is no library or it cannot be read.
    public static func importedCards(_ dir: URL, _ deck: Deck) -> [Word] {
        guard let cards = try? ImportLibrary(dir: dir, create: false).cards(deck.target) else { return [] }
        return cards.filter { $0.translation == deck.native }.map { Word(card: $0, pair: deck.pair) }
    }

    public init(store: Store, words: [Word], topics: [GrammarTopic] = [], includeImports: Bool = true, selection: [String]? = nil) {
        self.attachLibrary = includeImports
        self.pairCategories = selection
        self.shippedWords = words
        self.studyGeneration = store.backupGeneration
        self.store = store
        self.words = words
        self.topics = topics
        if attachLibrary { try? attachImports() }
        byKey = Dictionary(self.words.map { ($0.key, $0) }, uniquingKeysWith: { a, _ in a })
        adoptRenamed()
        if attachLibrary { reconcileCursor() }
        restorePending()
    }

    // A widget's repository: the short copy of the shipped cards and the imported cards the app
    // named for it (WidgetCards), with their progress from the library.
    convenience init(store: Store, words: [Word], imported: [LibraryCard], selection: [String]) {
        self.init(store: store, words: words, includeImports: false, selection: selection)
        for card in imported where card.translation == store.deck.native {
            let w = Word(card: card, pair: store.deck.pair)
            importedProgress[w.key] = card.progress
            self.words.append(w)
            byKey[w.key] = byKey[w.key] ?? w
        }
    }

    // The imported cards the next answers on the lock screen can reach: the card on screen, the
    // words being learned, the checks due first and the next new words. Only the new words are
    // cut short, because the widget tops the words being learned up from them; nil without a
    // library or when even the rest would not fit.
    public func widgetCards() -> Data? {
        guard attachLibrary, store.library != nil, let revision = libraryRevision else { return nil }
        var keys = Set<String>(), due = [(key: String, due: Int)](), fresh = 0, more = false
        if let key = prefs.currentKey, byKey[key]?.imported == true { keys.insert(key) }
        for w in queue() where w.imported {
            let p = progressOf(w.key)
            switch p?.phase ?? 0 {
            case Repo.intro, Repo.recall: keys.insert(w.key)
            case Repo.learned: if let p, p.due >= 1 { due.append((key: w.key, due: p.due)) }
            default:
                if p?.state == Mark.known { continue }
                if fresh < WidgetCards.fresh { keys.insert(w.key); fresh += 1 } else { more = true }
            }
        }
        due.sort { $0.due < $1.due }
        if due.count > WidgetCards.due { more = true }
        for d in due.prefix(WidgetCards.due) { keys.insert(d.key) }
        guard keys.count <= WidgetCards.limit else { return nil }
        let cards = words.filter { $0.imported && keys.contains($0.key) }.map(\.key)
        return try? WidgetCards(deck: store.deck.id, revision: revision, selection: categories, cards: cards, more: more).encoded()
    }

    private func reconcileCursor() {
        guard let key = prefs.currentKey, key.hasPrefix("I:") else { return }
        if let w = byKey[key], categories.contains(where: { inCategory(w,$0) }) { return }
        var p = prefs
        p.currentKey = nil
        p.pendingAnswer = nil
        prefs = p
    }

    // The progress of cards merged into others goes over to the cards that took their keys.
    func adoptRenamed() {
        guard words.contains(where: { !$0.was.isEmpty }) else { return }
        let m = Renamed.moves(words.map { ($0.key, $0.was) }, store.progress)
        guard !m.drop.isEmpty else { return }
        store.replaceProgress(m.applied(to: store.progress))
        // A changed answer would bring back the record the card had before the move.
        moved.formUnion(m.drop.union(m.put.keys))
        answers = answers.filter { !moved.contains($0.key) }
        ticked = ticked.filter { !moved.contains($0.key) }
        if let a = prefs.pendingAnswer, moved.contains(a.key) { prefs.pendingAnswer = nil }
    }

    // Keys whose progress adoptRenamed moved or replaced; takePlace leaves their answers behind.
    private var moved: Set<String> = []

    public var prefs: Prefs {
        get { store.prefs }
        set { store.prefs = newValue; store.savePrefs() }
    }

    public func word(_ key: String) -> Word? { byKey[key] }
    public func topic(_ id: String) -> GrammarTopic? { topics.first { $0.id == id } }

    private lazy var byCyr: [String: Word] = {
        var m: [String: Word] = [:]
        for w in words where (w.level > 0 || w.pos == "phrase") && m[w.cyr] == nil { m[w.cyr] = w }
        return m
    }()

    // The card for a word mentioned elsewhere (a synonym, an antonym), if the dictionary has one.
    public func wordByCyr(_ cyr: String) -> Word? { byCyr[cyr] }

    private lazy var compareIndex: [String: [Word]] = {
        var m: [String: [Word]] = [:]
        for c in words where c.pos == "compare" {
            for r in c.related { m[r.word, default: []].append(c) }
        }
        return m
    }()

    // Comparison cards that discuss this word, for the links under its grammar line.
    public func comparesFor(_ w: Word) -> [Word] {
        if w.pos == "compare" { return [] }
        return Array((compareIndex[w.cyr] ?? []).prefix(2))
    }

    // Whether the deck has a reference: its own or one a dictionary patch brought. The cards and
    // the reference come in together, so there is no state in between to wait for.
    public var hasReference: Bool { !topics.isEmpty }

    // The word lists of the noun forms, set for a deck that teaches Serbian and nil for the others.
    public var forms: Forms.Data?

    // The forms of a noun, or nil where it has no table (data/Forms.kt).
    public func formsOf(_ w: Word) -> Forms.Paradigm? {
        forms.flatMap { Forms.noun(pos: w.pos, cyr: w.cyr, gram: w.gram, forms: w.forms, anim: w.anim, data: $0) }
    }

    // The rows of the table of forms of a noun with one.
    public func formsTable(_ p: Forms.Paradigm) -> [Forms.TableRow] { forms.map { Forms.table(p, $0) } ?? [] }

    // The word lists of the adjective and the verb forms, set with forms.
    public var adjForms: Forms.AdjData?
    public var verbForms: Forms.VerbData?
    // The tables of pronouns and numerals stored whole, set with forms.
    public var storedForms: Forms.StoredData?
    // The keys of the Russian words with a table of forms, set for a deck that teaches Russian and
    // nil for the others. The tables, large, come later (RussianTables), and a card needs only these.
    public var russianKeys: Set<String>?

    // The forms of an adjective or a verb, or nil where it has no table (data/Forms.kt). An
    // ordinal numeral (трећи) is declined as an adjective.
    public func adjFormsOf(_ w: Word) -> Forms.Adjective? {
        adjForms.flatMap { Forms.adjective(pos: w.pos == "num" ? "adj" : w.pos, cyr: w.cyr, forms: w.forms, data: $0) }
    }

    // The table stored whole of a Serbian pronoun or numeral, or nil.
    public func storedOf(_ w: Word) -> Forms.StoredTable? {
        storedForms.flatMap { Forms.pronounTable(pos: w.pos, cyr: w.cyr, data: $0) }
    }

    public func verbFormsOf(_ w: Word) -> Forms.Verb? {
        verbForms.flatMap { Forms.verb(pos: w.pos, cyr: w.cyr, gram: w.gram, forms: w.forms, data: $0) }
    }

    public func adjTable(_ a: Forms.Adjective) -> Forms.AdjTable? { adjForms.map { Forms.adjTable(a, data: $0) } }

    // The sections of the table of a verb, by its card.
    public func verbTable(_ v: Forms.Verb, _ w: Word) -> [Forms.VerbSection] {
        var inf = Translit.strip(w.cyr)
        if inf.hasSuffix(" се") { inf.removeLast(3) }
        return verbForms.map { Forms.verbTable(v, data: $0, inf: inf) } ?? []
    }

    // Whether the word has a table of forms, and so a way to it from its card.
    public func hasTable(_ w: Word) -> Bool {
        if let russianKeys { return russianKeys.contains(w.key) }
        return formsOf(w) != nil || adjFormsOf(w) != nil || verbFormsOf(w) != nil || storedOf(w) != nil
    }

    // The topics of the reference a card links to, by the rules of the language learned; table,
    // whether they are those of a card with a table of forms (by default, whether it has one).
    private func links(_ w: Word, table: Bool? = nil) -> Grammar.Links {
        Grammar.links(target: prefs.deck.target, key: w.key, cyr: w.cyr, pos: w.pos, gram: w.gram,
                      table: table ?? hasTable(w), has: { self.topic($0) != nil })
    }

    // The topic shown on the grammar line itself, next to the part of speech.
    public func inlineLinkFor(_ w: Word) -> String? { links(w).inline }

    // The topics under the table of forms of a noun: its declension, the cases and the prepositions.
    public func formsLinksFor(_ w: Word) -> [String] { links(w).formsLinks }

    // The topics under a stored table (a pronoun, a numeral, a Russian word): those its card would
    // link without one.
    public func storedLinksFor(_ w: Word) -> [String] { links(w, table: false).links }

    // Topics worth opening from a word card, most specific first. A noun, an adjective or бити with
    // a table of forms links them from there.
    public func linksFor(_ w: Word) -> [String] { links(w).links }

    // MARK: Progress and answers

    public func progress(_ w: Word) -> Progress { progressOf(w.key) ?? Progress() }
    // Whether a card links to another card: a synonym, an antonym or a related word with a card of
    // its own, which the card shows in the link colour.
    public func linksOut(_ w: Word) -> Bool {
        (w.syn + w.ant + w.related.map(\.word)).contains { wordByCyr($0).map { $0.key != w.key } ?? false }
    }

    // How many words have been shown at least once, in the app or on the lock screen.
    public var seenWords: Int { store.progress.values.reduce(0) { $1.seen > 0 ? $0 + 1 : $0 } }
    private func progressOf(_ key: String) -> Progress? { importedProgress[key] ?? store.progress[key] }

    @discardableResult private func update(_ w: Word, _ f: (Progress) -> Progress) -> Bool {
        put(w, f(progress(w)))
    }

    private func put(_ w: Word, _ value: Progress) -> Bool {
        if w.imported {
            guard let library = store.library, let merged = try? store.studyWrite(studyGeneration, { try library.update(w.key, before: progress(w), after: value) }) else { onLibraryWriteError?(); return false }
            importedProgress[w.key] = merged
            queueKey = ""
        } else {
            do { try store.studyWrite(studyGeneration) { store.put(w.key,value) } }
            catch { onLibraryWriteError?(); return false }
        }
        return true
    }

    private func learnedNow(_ p: Progress, long: Bool) -> Progress {
        var p = p
        p.phase = Repo.learned; p.streak = 0; p.state = Mark.known
        return Schedule.learned(p, now: now(), long: long)
    }

    public func isDue(_ p: Progress?) -> Bool {
        guard let p else { return false }
        return p.phase == Repo.learned && prefs.reviewKnown && p.due >= 1 && p.due <= now()
    }

    // Whether the card should hide the Serbian side so the user recalls it.
    public func asksRecall(_ w: Word) -> Bool {
        if w.isArticle { return false }
        if prefs.cardMode == 1 { return true }
        if prefs.cardMode == 2 { return false }
        let p = shownProgress(w)
        return p.phase == Repo.recall || isDue(p)
    }

    private struct Answer {
        var before: Progress
        var state: Int
        var learned: Bool
    }

    // Answers to recently shown cards with the progress they were given on, so an answer can
    // be changed, also after going back to the card.
    private var answers: [String: Answer] = [:]

    // What a word had before its first tick or untick in the list open now: its progress, the
    // answer its card gave it and whether that answer was the one kept over a restart.
    private struct Ticked {
        var before: Progress
        var answer: Answer?
        var pending: Bool
    }

    private var ticked: [String: Ticked] = [:]

    public func answerOf(_ w: Word) -> Int? { answers[w.key]?.state }

    // The progress the card was shown with, before it was answered.
    public func shownProgress(_ w: Word) -> Progress { answers[w.key]?.before ?? progress(w) }

    // Mark.known or Mark.dontKnow; learned skips the stages for a word the user already knows, and
    // on a learned word passes its check. A new answer to the same card replaces the previous
    // one. False when it repeats the last one.
    @discardableResult
    public func answer(_ w: Word, _ a: Int, learned: Bool = false) -> Bool {
        recordAnswer(w,a,learned:learned) == .saved
    }

    public enum AnswerResult { case saved, repeated, rejected }

    public func recordAnswer(_ w: Word, _ a: Int, learned: Bool) -> AnswerResult {
        let old = answers[w.key]
        if let old, old.state == a, old.learned == learned { return .repeated }
        // An answer is meant: a tick after it starts from it, not from before it.
        let cur = progress(w)
        let before = old?.before ?? cur
        var p = cur
        p.state = before.state; p.phase = before.phase; p.streak = before.streak; p.step = before.step
        p.due = before.due; p.showAt = before.showAt; p.ivl = before.ivl; p.ease = before.ease; p.lapses = before.lapses
        p.learnedAt = before.learnedAt
        let next = learned ? (p.phase == Repo.learned ? Schedule.passed(p, now: now()) : learnedNow(p, long: true)) : advance(w, p, a)
        // The records as they are before the answer. Written with it below.
        let day = StudyDays.numbering(.current), today = day(now())
        let told: StudyJournal.Before = store.studyJournal() == nil ? toldBefore(today, day) : (days: [], begun: false)
        guard put(w, next) else { return .rejected }
        ticked[w.key] = nil
        store.keepStudyDay(today) { told }
        answers[w.key] = Answer(before: before, state: a, learned: learned)
        prefs.pendingAnswer = PendingAnswer(key: w.key, state: a, learned: learned, before: before)
        return .saved
    }

    // What the saved progress tells before the first answer in a language. A widget holds only some of
    // the imported cards, so theirs is asked of the library; one that cannot be read tells no days, but
    // counts as study before.
    private func toldBefore(_ today: Int, _ day: @escaping (Int) -> Int) -> StudyJournal.Before {
        let days = StudyDays.told(records(of: words.filter { !$0.imported }), day)
        let begun = { (p: Progress) in StudyDays.begun(p, on: today, day) }
        let shipped = store.progress.values.contains(where: begun) || store.studiedElsewhere(begun)
        guard let library = store.library else { return (days, shipped) }
        guard let own = try? library.studyDays(store.deck.target, day) else { return (days, true) }
        return (days.union(own), shipped || (try? library.studied(begun)) ?? true)
    }

    // The answer to the card on screen outlives the process and reaches the widgets, so that a
    // changed answer replaces the first one instead of adding to it.
    private func restorePending() {
        if let a = prefs.pendingAnswer, a.key == prefs.currentKey {
            answers[a.key] = Answer(before: a.before, state: a.state, learned: a.learned)
        }
    }

    // Takes up what the other process (the app or a widget) wrote meanwhile. A card it moved on
    // from goes into the history, so going back still reaches it.
    public func reloadFromStore() {
        let old = prefs.currentKey
        store.reload()
        if attachLibrary, let library = store.library, (try? library.revision()) != libraryRevision {
            words = shippedWords
            pairCategories = nil
            importedProgress.removeAll()
            try? attachImports()
            byKey = Dictionary(words.map { ($0.key, $0) }, uniquingKeysWith: { a, _ in a })
            reconcileCursor()
            exhausted = false
            shuffledList = []
            queueKey = ""
            answers.removeAll()
        } else if attachLibrary, let library = store.library, let fresh = try? library.progress(store.deck.target, store.deck.native) {
            // The lock screen widget answers imported cards too.
            importedProgress = fresh
            queueKey = ""
        }
        if prefs.currentKey != old {
            if let old {
                history.append(old)
                if history.count > 100 { history.removeFirst() }
            }
            forward.removeAll()
            answers.removeAll()
            revisit = false
            exhausted = false
        }
        // Widgets can change answers while the app is away.
        ticked.removeAll()
        restorePending()
    }

    private func advance(_ w: Word, _ p: Progress, _ a: Int) -> Progress {
        let n = prefs.cardCount
        var p = p
        // «Не показывать» hides an article for good; «Перечитать позже» leaves it in the round.
        if w.isArticle {
            if a == Mark.known {
                p.state = Mark.known; p.phase = Repo.learned; p.streak = 0; p.step = 0; p.due = 0
            } else {
                p.state = Mark.new; p.phase = 0; p.streak = 0; p.due = 0
            }
            return p
        }
        // A forgotten learned word skips the introduction and is asked again a full round later.
        if p.phase == Repo.learned {
            if a == Mark.known { return Schedule.passed(p, now: now()) }
            p.phase = Repo.recall; p.streak = 0; p.state = a; p.showAt = n + prefs.activeSize
            return Schedule.failed(p)
        }
        if p.phase == Repo.recall {
            if a == Mark.known {
                if p.streak + 1 >= Repo.recallStreak { return learnedNow(p, long: false) }
                p.streak += 1; p.state = Mark.new
                return p
            }
            // A word once known is asked again, not shown: the count of «Знаю» starts over.
            if a == Mark.unsure { p.streak = 0; p.state = a; return p }
            p = Schedule.missed(p)
            p.streak = 0; p.state = Mark.dontKnow; p.showAt = n + Repo.retryAfter
            return p
        }
        if a == Mark.known {
            if p.streak + 1 >= Repo.introStreak {
                p.phase = Repo.recall; p.streak = 0; p.state = Mark.new
            } else {
                p.phase = Repo.intro; p.streak += 1; p.state = Mark.new
            }
            return p
        }
        p.phase = Repo.intro; p.streak = 0; p.state = a; p.showAt = n + Repo.retryAfter
        return p
    }

    // An imported card belongs to one pair and keeps the plain star.
    public func toggleFav(_ w: Word) {
        let native = store.deck.native
        update(w) { p in
            if w.imported { var p = p; p.fav.toggle(); return p }
            return p.withStar(native, !p.starred(in: native))
        }
        if categories.contains("M:fav") { queueKey = "" }
    }

    // The star off the cards with these keys, for the pair learned only; the progress stays. The own
    // decks go first: when their library refuses the write, every star stays.
    @discardableResult public func clearFavs(_ keys: Set<String>) -> Bool {
        let native = store.deck.native, cards = words.filter { keys.contains($0.key) }
        let own = cards.filter(\.imported).map(\.key)
        let shared = cards.filter { !$0.imported }.map { ($0.key, progress($0).withStar(native, false)) }
        do {
            if !own.isEmpty {
                try store.studyWrite(studyGeneration) {
                    guard let library = store.library else { throw AnkiError("staleRevision") }
                    try library.clearStars(own)
                }
                for key in own { importedProgress[key]?.fav = false }
            }
            if !shared.isEmpty {
                try store.studyWrite(studyGeneration) { store.put(Dictionary(shared, uniquingKeysWith: { $1 })) }
            }
        } catch { onLibraryWriteError?(); return false }
        queueKey = ""
        return true
    }

    public func starred(_ w: Word) -> Bool { progress(w).starred(in: store.deck.native) }

    // A list with ticks opened: a tap there takes back only what was tapped since.
    public func listOpened() { ticked.removeAll() }

    // The tick of a word in a list. Ticked, the word is learned as by a long press on «Знаю».
    // Unticked, it is not known after all but no longer new either: it is recalled from the
    // translation again, from no «Знаю» on, and learned anew it gets the first check of a new
    // word. Articles have no tick: for them «learned» means «Не показывать». An answer the
    // card gave the word before is forgotten, so that changing it on the card does not bring
    // back the progress the tick replaced. False when nothing changes.
    //
    // A tap that brings the tick back to where it was when the list opened takes a slip back
    // instead: the word gets its progress and its card's answer from before the first tap, so
    // a new word is new again and a learned one keeps the interval of its checks. The star and
    // the showings are left as they are now: the tick never changes them.
    @discardableResult
    public func setLearned(_ w: Word, _ on: Bool) -> Bool {
        var p = progress(w)
        if w.isArticle || (p.state == Mark.known) == on { return false }
        let first = ticked[w.key] ?? Ticked(before: p, answer: answers[w.key], pending: prefs.pendingAnswer?.key == w.key)

        func invalidateAnswer() {
            ticked[w.key] = first
            answers[w.key] = nil
            if prefs.pendingAnswer?.key == w.key { prefs.pendingAnswer = nil }
        }
        // A widget can open the shipped progress file as soon as it is replaced.
        if !w.imported { invalidateAnswer() }
        if (first.before.state == Mark.known) == on {
            let b = first.before
            p.state = b.state; p.phase = b.phase; p.streak = b.streak; p.step = b.step; p.due = b.due; p.showAt = b.showAt
            p.ivl = b.ivl; p.ease = b.ease; p.lapses = b.lapses; p.learnedAt = b.learnedAt
            guard put(w, p) else { return false }
            if w.imported { invalidateAnswer() }
            answers[w.key] = first.answer
            // Unless another answer was kept since.
            if first.pending, let a = first.answer, prefs.pendingAnswer == nil {
                prefs.pendingAnswer = PendingAnswer(key: w.key, state: a.state, learned: a.learned, before: a.before)
            }
            return true
        }
        if !on {
            p.state = Mark.new; p.phase = Repo.recall; p.streak = 0; p.step = 0; p.due = 0; p.ivl = 0; p.showAt = 0; p.learnedAt = 0
        } else if p.phase == Repo.learned {
            p.state = Mark.known
            p = Schedule.passed(p, now: now())
        } else {
            p = learnedNow(p, long: true)
        }
        guard put(w, p) else { return false }
        if w.imported { invalidateAnswer() }
        return true
    }

    private func today() -> Int {
        let c = Calendar.current.dateComponents([.year, .month, .day], from: Date(timeIntervalSince1970: Double(now()) / 1000))
        return (c.year ?? 0) * 10000 + (c.month ?? 0) * 100 + (c.day ?? 0)
    }

    public var todayCount: Int { prefs.todayDate == today() ? prefs.todayCount : 0 }

    // The app and the widgets, or the app before and after a restart, show the same card, and a
    // showing must count once. True when it counted.
    @discardableResult
    public func markShown(_ w: Word) -> Bool {
        do { return try store.studyWrite(studyGeneration) { recordShowing(w) } }
        catch { onLibraryWriteError?(); return false }
    }

    private func recordShowing(_ w: Word) -> Bool {
        let showing = "\(w.key)#\(prefs.cardCount)"
        if revisit || prefs.lastShown == showing { return false }
        let t = now()
        guard update(w, { var p = $0; p.seen = Schedule.counter(p.seen, 1); p.last = t; p.showAt = 0; return p }) else { return false }
        var pr = prefs
        let d = today()
        pr.todayCount = pr.todayDate == d ? pr.todayCount + 1 : 1
        pr.todayDate = d
        pr.lastShown = showing
        prefs = pr
        return true
    }

    public func resetAll() {
        if Decks.privateTargets.contains(store.deck.target), let library = store.library {
            if (try? store.studyWrite(studyGeneration, { try library.clearProgress(store.deck.target) })) != nil {
                importedProgress.removeAll()
                queueKey = ""
            } else { onLibraryWriteError?(); return }
        }
        answers.removeAll()
        ticked.removeAll()
        store.dropStudyDays()
        prefs.pendingAnswer = nil
        store.replaceProgress([:])
    }

    // After a progress file was loaded: the old answers and position mean nothing any more.
    public func progressReplaced() {
        // A file saved before a card was merged into another one still has the old key.
        adoptRenamed()
        answers.removeAll()
        ticked.removeAll()
        resetPosition()
    }

    // MARK: Categories

    public func inCategory(_ w: Word, _ id: String) -> Bool {
        let p = progressOf(w.key)
        if w.imported && !id.hasPrefix("M:") { return w.importedSections.contains(id) }
        if id.hasPrefix("L") { return Int(id.dropFirst()) == w.level }
        if id.hasPrefix("T:") { return String(id.dropFirst(2)) == w.topic }
        if id.hasPrefix("X:") { return String(id.dropFirst(2)) == w.pos }
        // UNSURE is left over from the removed «Почти» answer.
        if id == "M:dontknow" { return p?.state == Mark.dontKnow || p?.state == Mark.unsure }
        if id == "M:known" { return p?.state == Mark.known }
        if id == "M:fav" { return p?.starred(in: store.deck.native) == true }
        return false
    }

    // Per category: all words and words marked known, in one pass.
    public func counts() -> [String: (all: Int, known: Int)] {
        var out: [String: (all: Int, known: Int)] = [:]
        func add(_ id: String, _ known: Bool) {
            var a = out[id] ?? (0, 0)
            a.all += 1
            if known { a.known += 1 }
            out[id] = a
        }
        for w in words {
            let known = progressOf(w.key)?.state == Mark.known
            if w.imported { for id in w.importedSections { add(id, known) } } else if w.level > 0 { add("L\(w.level)", known) } else { add("X:" + w.pos, known) }
            if !w.imported { add("T:" + w.topic, known) }
            for id in Labels.listIds where inCategory(w, id) { add(id, known) }
        }
        return out
    }

    // MARK: Order of cards

    // mulberry32, the generator of the web version, so the shuffled order is the same there.
    private static func rng(_ seed: Int) -> () -> Double {
        var a = UInt32(truncatingIfNeeded: seed)
        return {
            a = a &+ 0x6D2B_79F5
            var t = a
            t = (t ^ (t >> 15)) &* (t | 1)
            t ^= t &+ ((t ^ (t >> 7)) &* (t | 61))
            return Double(t ^ (t >> 14)) / 4_294_967_296
        }
    }

    private var shuffledList: [Word] = []
    private var shuffledSeed = 0

    // The whole dictionary is shuffled once per seed, so the order stays stable as words move on.
    private func shuffled(_ seed: Int) -> [Word] {
        if shuffledList.isEmpty || seed != shuffledSeed {
            let r = Repo.rng(seed)
            var list = words
            var i = list.count - 1
            while i > 0 {
                let j = Int(floor(r() * Double(i + 1)))
                list.swapAt(i, j)
                i -= 1
            }
            shuffledList = list
            shuffledSeed = seed
        }
        return shuffledList
    }

    // Words and phrases are learned; comparisons and notes are only read and checked.
    private func learnable(_ w: Word, _ cats: [String]) -> Bool {
        if w.isArticle { return false }
        if w.pos == "phrase" { return cats.contains("X:phrase") || cats.contains { $0.hasPrefix("M:") && inCategory(w, $0) } }
        return cats.contains { !$0.hasPrefix("X:") && inCategory(w, $0) }
    }

    // In the alphabet of the language learned.
    public static func collate(_ a: String, _ b: String, _ lang: String = "sr") -> Bool {
        a.compare(b, locale: Locale(identifier: lang)) == .orderedAscending
    }

    private var queueKey = ""
    private var queueCache: [Word] = []

    // The pictures of «Мой прогресс», of the same cards as its numbers and the articles.
    public func progressDays(zone: TimeZone = .current) -> StudyDays {
        StudyDays(records(of: words), now: now(), zone: zone, journal: store.studyJournal())
    }

    private func records(of cards: [Word]) -> [(progress: Progress, article: Bool)] {
        cards.map { (progress: progress($0), article: $0.isArticle) }
    }

    // The numbers of «Мой прогресс», of the cards of the pair learned now.
    public func progressStats(zone: TimeZone = .current) -> StudyStats {
        let cats = categories
        let items = words.filter { !$0.isArticle }.map { StudyStats.Item(key: $0.key, progress: progress($0), chosen: learnable($0, cats)) }
        return StudyStats(items, now: now(), zone: zone, reviewKnown: prefs.reviewKnown)
    }

    // Everything learnable in the chosen order; every fifth item is a phrase when both are chosen.
    private func queue() -> [Word] {
        let cats = categories, order = prefs.order, seed = prefs.shuffleSeed
        let key = "\(cats)|\(order)|\(seed)|\(words.count)"
        if key == queueKey { return queueCache }
        let chosen = (order == 1 ? shuffled(seed) : words).filter { learnable($0, cats) }
        let phrases = shuffled(seed).filter { $0.pos == "phrase" && learnable($0, cats) }
        var plain = chosen.filter { $0.pos != "phrase" }
        if order == 2 {
            let lang = prefs.deck.target
            plain.sort { Repo.collate($0.cyr, $1.cyr, lang) }
        }
        var out: [Word] = []
        var ph = 0
        for (i, w) in plain.enumerated() {
            out.append(w)
            if i % 4 == 3 && ph < phrases.count { out.append(phrases[ph]); ph += 1 }
        }
        out.append(contentsOf: phrases[ph...])
        queueKey = key
        queueCache = out
        return out
    }

    private func phaseOf(_ w: Word) -> Int { progressOf(w.key)?.phase ?? 0 }
    private func lastOf(_ w: Word) -> Int { progressOf(w.key)?.last ?? 0 }
    private func showAtOf(_ w: Word) -> Int { progressOf(w.key)?.showAt ?? 0 }
    private func untouched(_ w: Word) -> Bool {
        guard let p = progressOf(w.key) else { return false }
        return p.phase == Repo.intro && p.state == Mark.new && p.showAt == 0
    }

    // The words being learned now; topped up from the queue when some were learned.
    private func activeSet() -> [Word] {
        let q = queue()
        let active = q.filter { phaseOf($0) == Repo.intro || phaseOf($0) == Repo.recall }
        let missing = prefs.activeSize - active.count
        if missing < 0 {
            // A smaller set takes effect at once: words that were only shown, never answered,
            // give way from the end of the queue.
            let drop = Set(active.filter(untouched).suffix(-missing).map(\.key))
            for w in active where drop.contains(w.key) { update(w) { var p = $0; p.phase = 0; return p } }
            return active.filter { !drop.contains($0.key) }
        }
        if missing == 0 { return active }
        var fresh: [Word] = []
        for w in q {
            if fresh.count >= missing { break }
            if phaseOf(w) == 0 && progressOf(w.key)?.state != Mark.known { fresh.append(w) }
        }
        for w in fresh { update(w) { var p = $0; p.phase = Repo.intro; p.streak = 0; return p } }
        return active + fresh
    }

    private func minBy(_ list: [Word], _ f: (Word) -> Int) -> Word? {
        var best: Word?
        var bestV = Int.max
        for x in list {
            let v = f(x)
            if v < bestV { best = x; bestV = v }
        }
        return best
    }

    // The article shown longest ago, a comparison and a note in turn while both are left.
    private func articleFor(_ exclude: String?) -> Word? {
        let cats = categories
        let pool = words.filter { $0.isArticle && cats.contains("X:" + $0.pos) && $0.key != exclude && phaseOf($0) != Repo.learned }
        var latest: Word?
        for w in words where w.isArticle && lastOf(w) > 0 && (latest == nil || lastOf(w) > lastOf(latest!)) { latest = w }
        let other = pool.filter { $0.pos != latest?.pos }
        return minBy(other.isEmpty ? pool : other, lastOf)
    }

    // Articles of one kind ("compare" or "note") hidden with «Не показывать».
    public func hiddenArticles(_ pos: String) -> Int { words.filter { $0.pos == pos && phaseOf($0) == Repo.learned }.count }

    public func showArticlesAgain(_ pos: String) {
        for w in words where w.pos == pos && phaseOf(w) == Repo.learned {
            update(w) { var p = $0; p.state = Mark.new; p.phase = 0; p.step = 0; p.due = 0; p.last = 0; return p }
        }
    }

    private func dueFor(_ exclude: String?) -> Word? {
        minBy(queue().filter { $0.key != exclude && isDue(progressOf($0.key)) }) { progressOf($0.key)!.due }
    }

    // Next card: a word whose return after «Не знаю» is due, every fifth an article, every fourth
    // a check of a learned word when one is due, otherwise the active word shown longest ago.
    private func pickNext(_ exclude: String?) -> Word? {
        let n = prefs.cardCount
        let active = activeSet()
        if let back = minBy(active.filter({ $0.key != exclude && showAtOf($0) >= 1 && showAtOf($0) <= n }), showAtOf) { return back }
        if n % 5 == 4, let a = articleFor(exclude) { return a }
        if n % 4 == 3, let d = dueFor(exclude) { return d }
        return minBy(active.filter { $0.key != exclude && showAtOf($0) <= n }, lastOf) ?? active.first ?? dueFor(exclude) ?? articleFor(exclude)
    }

    // MARK: Moving between cards

    private var history: [String] = []
    // Cards left by going back, shown again in the same order by going forward.
    private var forward: [String] = []
    // The card on screen was reached by going back or forward, so it was already counted.
    private var revisit = false
    // Set when nothing is left to show for the chosen sections.
    public private(set) var exhausted = false

    private static let onlyFav = ["M:fav"]

    // True while the favourites alone are learned.
    public var learnsFavOnly: Bool { categories == Repo.onlyFav }

    private var favSlot: String { pairCategories != nil ? store.deck.native : "" }

    // The sections «Учить только их» replaced, without those of decks deleted since; empty when
    // there is nothing to go back to.
    public var favSaved: [String] {
        guard learnsFavOnly else { return [] }
        let available = Set(importedSections.map { $0.0 })
        return store.favBefore(favSlot).filter { !$0.hasPrefix("S:") || available.contains($0) }
    }

    // «Учить только их»: the favourites become the whole selection, the one they replace is kept.
    @discardableResult public func learnFavOnly() -> Bool {
        setCategories(Repo.onlyFav, order: prefs.order, keepReplaced: true)
    }

    // The words being learned then come back too: only their sections were left out meanwhile. A
    // second tap finds nothing kept any more.
    @discardableResult public func learnFavSaved() -> Bool {
        let ids = favSaved
        return !ids.isEmpty && setCategories(ids, order: prefs.order)
    }

    // keepReplaced: the sections learned now can be brought back (learnFavSaved).
    @discardableResult public func setCategories(_ ids: [String], order: Int, keepReplaced: Bool = false) -> Bool {
        var p = prefs
        // What the favourites replaced stays only while they alone are learned: a new order of
        // them keeps it, other sections drop it.
        let before: [String] = ids != Repo.onlyFav ? [] : learnsFavOnly ? store.favBefore(favSlot) : keepReplaced ? categories : []
        if (pairCategories != nil || ids.contains(where:{ $0.hasPrefix("S:") })) {
            // On disk before the selection: stopped in between, the app keeps it without the
            // favourites alone being learned, and then it counts for nothing.
            if !before.isEmpty {
                store.keepFavBefore(store.deck.native,before)
                store.savePrefs()
            }
            guard let library = store.library, (try? store.studyWrite(studyGeneration, { try library.select(store.deck.target,store.deck.native,ids) })) != nil else { onLibraryWriteError?(); return false }
            store.keepFavBefore(store.deck.native,before)
            if !store.deck.words.isEmpty { store.publishCourse(ids); p.categories = prefs.categories }
            pairCategories = ids
        } else {
            store.keepFavBefore("",before)
            p.categories = ids
        }
        p.order = order
        prefs = p
        resetPosition()
        return true
    }

    public func resetPosition() {
        history.removeAll()
        forward.removeAll()
        answers.removeAll()
        ticked.removeAll()
        exhausted = false
        var p = prefs
        p.currentKey = nil
        p.shuffleSeed = Int.random(in: 0..<(1 << 31))
        p.pendingAnswer = nil
        prefs = p
    }

    public func current() -> Word? { prefs.currentKey.flatMap { word($0) } }

    public var canGoBack: Bool { !history.isEmpty }

    // Goes on from where another repository over an older dictionary was, without the cards this
    // one no longer has.
    public func takePlace(of old: Repo) {
        history = old.history.filter { byKey[$0] != nil }
        forward = old.forward.filter { byKey[$0] != nil }
        answers = old.answers.filter { byKey[$0.key] != nil && !moved.contains($0.key) }
        revisit = old.revisit
    }

    public func step(_ delta: Int) {
        let cur = prefs.currentKey
        if delta < 0 {
            guard let prev = history.popLast() else { return }
            if let cur { forward.append(cur) }
            revisit = true
            prefs.currentKey = prev
            return
        }
        if let cur {
            history.append(cur)
            if history.count > 100 { history.removeFirst() }
        }
        if let fwd = forward.popLast() {
            revisit = true
            prefs.currentKey = fwd
            return
        }
        revisit = false
        var p = prefs
        p.cardCount += 1
        store.prefs = p
        let next = pickNext(cur)
        exhausted = next == nil
        // A fresh showing of a card takes a fresh answer, also after a restart.
        if let next { answers[next.key] = nil }
        let keep = Set(history + [next?.key].compactMap { $0 })
        for k in answers.keys where !keep.contains(k) { answers[k] = nil }
        p = prefs
        if p.pendingAnswer?.key == next?.key { p.pendingAnswer = nil }
        p.currentKey = next?.key
        prefs = p
    }
}
