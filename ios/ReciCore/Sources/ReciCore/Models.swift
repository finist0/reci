import Foundation

// A key of an object keyed by language code.
struct LangKey: CodingKey {
    let stringValue: String
    init(_ s: String) { stringValue = s }
    init?(stringValue: String) { self.stringValue = stringValue }
    var intValue: Int? { nil }
    init?(intValue: Int) { nil }
}

// In the cards an example is {"sr": ..., "ru": ...}: the deck the cards are read for (Deck.userInfoKey)
// says which language is learned. text has the headword in brackets; tr is its translation.
public struct Example: Codable, Hashable {
    public var text: String
    public var tr: String

    public init(text: String, tr: String) {
        (self.text, self.tr) = (text, tr)
    }

    public init(from decoder: Decoder) throws {
        let d = Deck.of(decoder.userInfo)
        let c = try decoder.container(keyedBy: LangKey.self)
        text = try c.decodeIfPresent(String.self, forKey: LangKey(d.target)) ?? ""
        tr = try c.decodeIfPresent(String.self, forKey: LangKey(d.native)) ?? ""
    }

    public func encode(to encoder: Encoder) throws {
        let d = Deck.of(encoder.userInfo)
        var c = encoder.container(keyedBy: LangKey.self)
        try c.encode(text, forKey: LangKey(d.target))
        try c.encode(tr, forKey: LangKey(d.native))
    }
}

// word is bare, as cards are looked up by; acc is the same word with stress marks, or empty.
public struct Related: Codable, Hashable {
    public var word: String
    public var tr: String
    public var acc: String

    public init(word: String, tr: String, acc: String = "") {
        (self.word, self.tr, self.acc) = (word, tr, acc)
    }

    public init(from decoder: Decoder) throws {
        let d = Deck.of(decoder.userInfo)
        let c = try decoder.container(keyedBy: LangKey.self)
        word = try c.decodeIfPresent(String.self, forKey: LangKey(d.target)) ?? ""
        tr = try c.decodeIfPresent(String.self, forKey: LangKey(d.native)) ?? ""
        acc = try c.decodeIfPresent(String.self, forKey: LangKey("acc")) ?? ""
    }

    public func encode(to encoder: Encoder) throws {
        let d = Deck.of(encoder.userInfo)
        var c = encoder.container(keyedBy: LangKey.self)
        try c.encode(word, forKey: LangKey(d.target))
        try c.encode(tr, forKey: LangKey(d.native))
        if !acc.isEmpty { try c.encode(acc, forKey: LangKey("acc")) }
    }
}

// A sense of an imported card. A dictionary entry labels the first sense of a part of speech with
// it and can add a note, shown under the sense.
public struct Sense: Hashable {
    public var text: String
    public var label = ""
    public var note = ""

    public init(text: String, label: String = "", note: String = "") {
        (self.text, self.label, self.note) = (text, label, note)
    }
}

// One card of a deck's dictionary (words.json for the first deck): a word, a phrase, a comparison ("compare") or a note ("note").
public struct Word: Codable, Hashable, Identifiable {
    public var importedLearned: String? = nil
    public var importedTranslation: String? = nil
    public var importedSections = [String]()
    // The meanings of an imported card with the labels and notes of a dictionary entry, and the
    // formatting of its deck (AnkiMarkup), as its card shows them.
    public var senses = [Sense]()
    // The note of an imported card with its formatting; note is its plain text.
    public var richNote = ""
    // The imported deck of the card, whose cards its links and the words of its examples open.
    public var importedFamily: String? = nil
    public var imported: Bool { importedLearned != nil }
    public var key: String
    public var cyr: String
    public var acc: String
    public var pos: String
    public var gram: String
    public var ruGram: String
    public var ruNoun: String
    public var forms: String
    public var meanings: [String]
    public var level: Int
    public var topic: String
    public var rank: Int
    public var examples: [Example]
    public var syn: [String]
    public var ant: [String]
    public var related: [Related]
    public var note: String
    public var tips: [String]
    // The synonyms and antonyms with stress marks, when the dictionary has them.
    public var synAcc: [String]
    public var antAcc: [String]
    // The meanings shown while the word is hidden: those that quote it have "…" for the quote.
    // Empty when no meaning does.
    public var recall: [String]
    // A noun that names a living being: its forms depend on it (видим брата, видим град).
    public var anim: Bool
    // Keys of cards merged into this one, whose progress it takes over (Renamed).
    public var was: [String]
    // The words of forms with stress marks, when the dictionary has them (Translit.withForms).
    public var formsAcc: [String]

    public var id: String { key }

    // What a card shows for the meanings while it hides the word.
    public var hiddenMeanings: [String] { recall.isEmpty ? meanings : recall }

    enum CodingKeys: String, CodingKey {
        case key, cyr, acc, pos, gram, ruGram, ruNoun, forms, meanings, level, topic, rank, examples, syn, ant, related, note, tips
        case synAcc, antAcc, recall, anim, was, formsAcc
    }

    // A meaning keeps the structure of a dictionary entry in its lines, marked by a control character
    // no deck editor types: a line that starts with it names the part of speech of the senses below,
    // and a sense line that has it inside ends with a note, shown under the sense. A meaning without it
    // is split into senses at line breaks, semicolons and sense numbers. Numbers count only in a list that
    // starts with "1." or "1)" on a line of its own: "Pos. 2)" or a year inside a rule or sentence is text.
    static let senseMark = "\u{1}"
    // Takes each run of semicolons and spaces once, whole, with the sense number after it when there
    // is one: a pattern that looks for the number from each place of a run takes minutes over a field
    // of 64 KB of spaces, and a deck saved with one is read at every start.
    private static let senseNumber = try! NSRegularExpression(pattern: #"^\d{1,2}[.)]\s+|([;\s]+)(\d{1,2}[.)]\s+)?"#)
    private static let senseBreak = try! NSRegularExpression(pattern: #"[;\n]+"#)

    private static func breakCuts(_ text: String) -> [NSRange] {
        senseBreak.matches(in: text, range: NSRange(location: 0, length: text.utf16.count)).map(\.range)
    }

    // Where a numbered list is cut: at a sense number with the semicolons and spaces before it and
    // the spaces after it, and at the breaks of the other runs of semicolons and spaces.
    private static func numberedCuts(_ text: String) -> [NSRange] {
        senseNumber.matches(in: text, range: NSRange(location: 0, length: text.utf16.count)).flatMap { m -> [NSRange] in
            let run = m.range(at: 1)
            if run.location == NSNotFound || m.range(at: 2).location != NSNotFound { return [m.range] }
            return senseBreak.matches(in: text, range: run).map(\.range)
        }
    }

    static func importedSenses(_ text: String) -> [Sense] {
        guard text.contains(senseMark) else {
            let numbered = AnkiMarkup.plain(text).range(of: #"(?:^|\n)[ \t]*1[.)]\s"#, options: .regularExpression) != nil
            let senses = AnkiMarkup.splitRich(text, numbered ? numberedCuts : breakCuts)
                .map { AnkiMarkup.keepShown($0, AnkiMarkup.plain($0).trimmingCharacters(in: .whitespacesAndNewlines)) }
                .filter { !AnkiMarkup.plain($0).isEmpty }
            return (senses.isEmpty ? [text] : senses).map { Sense(text: $0) }
        }
        var label = "", senses = [Sense]()
        for line in text.components(separatedBy: "\n") {
            if let at = line.range(of: senseMark) {
                if at.lowerBound == line.startIndex { label = String(line[at.upperBound...]); continue }
                senses.append(Sense(text: String(line[..<at.lowerBound]), label: label, note: String(line[at.upperBound...])))
            } else { senses.append(Sense(text: line, label: label)) }
            label = ""
        }
        return senses
    }

    // The senses on one line, as a preview of the deck shows them.
    static func senseLine(_ text: String) -> String { importedSenses(text).map { AnkiMarkup.plain($0.text) }.joined(separator: "; ") }

    // A reader keeps several examples as parallel lines of the example and its translation.
    static func importedExamples(_ text: String, _ tr: String) -> [Example] {
        if text.isEmpty && tr.isEmpty { return [] }
        let texts = text.components(separatedBy: "\n"), trs = tr.components(separatedBy: "\n")
        return texts.count > 1 && texts.count == trs.count ? zip(texts, trs).map { Example(text: $0, tr: $1) } : [Example(text: text, tr: tr)]
    }

    // "[x]" marks the headword inside an example sentence, as parts of the text, marked or not. A
    // backslash keeps the next character as it is: an imported example escapes its own brackets so.
    public static func markedParts(_ text: String) -> [(text: String, marked: Bool)] {
        let s = Array(text.unicodeScalars)
        var close = -1, at = 0
        while at < s.count {
            if s[at] == "\\" { at += 1 } else if s[at] == "]" { close = at }
            at += 1
        }
        var parts = [(text: String, marked: Bool)](), part = String.UnicodeScalarView(), marked = false, i = 0
        while i < s.count {
            let c = s[i]
            if c == "\\" && i + 1 < s.count {
                i += 1
                part.append(s[i])
            } else if (!marked && c == "[" && close > i) || (marked && c == "]") {
                if !part.isEmpty || marked { parts.append((text: String(part), marked: marked)) }
                part = String.UnicodeScalarView()
                marked.toggle()
            } else { part.append(c) }
            i += 1
        }
        if !part.isEmpty { parts.append((text: String(part), marked: false)) }
        return parts
    }

    public static func plainExample(_ text: String) -> String { markedParts(text).map { $0.text }.joined() }

    init(card: LibraryCard, pair: LanguagePair) {
        key = card.id
        cyr = card.word
        senses = Self.importedSenses(card.meaning)
        // Search, the lists, the widgets and the lock screen read the plain text; only the card shows the marks.
        meanings = senses.map { AnkiMarkup.plain($0.text) }
        examples = Self.importedExamples(card.example, card.gloss)
        note = AnkiMarkup.plain(card.note)
        richNote = card.note
        importedFamily = card.family
        importedLearned = pair.learned
        importedTranslation = card.translation
        importedSections = card.sections
        pos = "imported"
        level = -1
        rank = 0
        (acc, gram, ruGram, ruNoun, forms, topic) = ("", "", "", "", "", "")
        (syn, ant, synAcc, antAcc, tips, recall, was, formsAcc) = ([], [], [], [], [], [], [], [])
        related = []
        anim = false
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        key = try c.decode(String.self, forKey: .key)
        cyr = try c.decode(String.self, forKey: .cyr)
        acc = try c.decodeIfPresent(String.self, forKey: .acc) ?? ""
        pos = try c.decodeIfPresent(String.self, forKey: .pos) ?? ""
        gram = try c.decodeIfPresent(String.self, forKey: .gram) ?? ""
        ruGram = try c.decodeIfPresent(String.self, forKey: .ruGram) ?? ""
        ruNoun = try c.decodeIfPresent(String.self, forKey: .ruNoun) ?? ""
        forms = try c.decodeIfPresent(String.self, forKey: .forms) ?? ""
        meanings = try c.decodeIfPresent([String].self, forKey: .meanings) ?? []
        level = try c.decodeIfPresent(Int.self, forKey: .level) ?? 1
        topic = try c.decodeIfPresent(String.self, forKey: .topic) ?? "basic"
        rank = try c.decodeIfPresent(Int.self, forKey: .rank) ?? 0
        examples = try c.decodeIfPresent([Example].self, forKey: .examples) ?? []
        syn = try c.decodeIfPresent([String].self, forKey: .syn) ?? []
        ant = try c.decodeIfPresent([String].self, forKey: .ant) ?? []
        related = try c.decodeIfPresent([Related].self, forKey: .related) ?? []
        note = try c.decodeIfPresent(String.self, forKey: .note) ?? ""
        tips = try c.decodeIfPresent([String].self, forKey: .tips) ?? []
        synAcc = try c.decodeIfPresent([String].self, forKey: .synAcc) ?? []
        antAcc = try c.decodeIfPresent([String].self, forKey: .antAcc) ?? []
        recall = try c.decodeIfPresent([String].self, forKey: .recall) ?? []
        anim = try c.decodeIfPresent(Bool.self, forKey: .anim) ?? false
        was = try c.decodeIfPresent([String].self, forKey: .was) ?? []
        formsAcc = try c.decodeIfPresent([String].self, forKey: .formsAcc) ?? []
    }

    // The widgets have little memory, so they read a short copy of the dictionary: only the
    // fields the learning rules and a lock screen card need, with the first example only.
    private struct Short: Encodable {
        let key, cyr, acc, pos, gram, topic: String
        let level: Int
        let meanings: [String]
        // Left out when empty, as for most cards: the widget's memory is short.
        let recall: [String]?
        let examples: [Example]
    }

    public static func shortDeck(_ words: [Word], deck: Deck) throws -> Data {
        let short = words.map { Short(key: $0.key, cyr: $0.cyr, acc: $0.acc, pos: $0.pos, gram: $0.gram, topic: $0.topic,
                                      level: $0.level, meanings: Array($0.meanings.prefix(3)), recall: $0.recall.isEmpty ? nil : Array($0.recall.prefix(3)),
                                      examples: Array($0.examples.prefix(1))) }
        let enc = JSONEncoder()
        enc.userInfo[Deck.userInfoKey] = deck
        return try enc.encode(short)
    }

    // The cards of a deck's dictionary file.
    public static func decode(_ data: Data, deck: Deck) throws -> [Word] {
        let dec = JSONDecoder()
        dec.userInfo[Deck.userInfoKey] = deck
        return try dec.decode([Word].self, from: data)
    }

    public var isArticle: Bool { pos == "compare" || pos == "note" }
}

// Answer marks, numbered as in the Android enum so that progress files mean the same everywhere.
public enum Mark {
    public static let new = 0
    public static let dontKnow = 1
    public static let unsure = 2
    public static let known = 3
}

public struct Progress: Codable, Equatable {
    public var state = Mark.new
    public var fav = false
    public var seen = 0
    public var last = 0
    public var due = 0
    public var step = 0
    public var phase = 0
    public var streak = 0
    // The card number from which a word answered «Не знаю» is shown again; 0 when none.
    public var showAt = 0
    // The schedule of a learned word (Schedule): its interval in days, its ease in percent and
    // its failed checks. 0 in a record saved before there were schedules.
    public var ivl = 0
    public var ease = 0
    public var lapses = 0
    // The decks of one language learned share a record, but each translation keeps its own star.
    // A record without one for a translation, as 2.15 saved them all, has the star of fav there.
    public var favs: [String: Bool] = [:]
    // When the word was learned first (Schedule.firstLearned); 0: unknown or not learned.
    public var learnedAt = 0

    public init() {}

    public func starred(in native: String) -> Bool { favs[native] ?? fav }
    public func withStar(_ native: String, _ on: Bool) -> Progress {
        var p = self
        p.favs[native] = on
        return p
    }

    enum CodingKeys: String, CodingKey { case state, fav, seen, last, due, step, phase, streak, showAt, ivl, ease, lapses, favs, learnedAt }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        state = try c.decodeIfPresent(Int.self, forKey: .state) ?? 0
        fav = try c.decodeIfPresent(Bool.self, forKey: .fav) ?? false
        seen = try c.decodeIfPresent(Int.self, forKey: .seen) ?? 0
        last = try c.decodeIfPresent(Int.self, forKey: .last) ?? 0
        due = try c.decodeIfPresent(Int.self, forKey: .due) ?? 0
        step = try c.decodeIfPresent(Int.self, forKey: .step) ?? 0
        phase = try c.decodeIfPresent(Int.self, forKey: .phase) ?? 0
        streak = try c.decodeIfPresent(Int.self, forKey: .streak) ?? 0
        showAt = try c.decodeIfPresent(Int.self, forKey: .showAt) ?? 0
        // The schedule reads 0 as unknown: a broken value of a progress file counts as 0 rather
        // than refuse the whole file.
        ivl = max(0, (try? c.decodeIfPresent(Int.self, forKey: .ivl)) ?? 0)
        ease = max(0, (try? c.decodeIfPresent(Int.self, forKey: .ease)) ?? 0)
        lapses = max(0, (try? c.decodeIfPresent(Int.self, forKey: .lapses)) ?? 0)
        learnedAt = max(0, (try? c.decodeIfPresent(Int.self, forKey: .learnedAt)) ?? 0)
        favs = try c.decodeIfPresent([String: Bool].self, forKey: .favs) ?? [:]
    }

    // The schedule fields are left out at 0, as the web version and the Android app save them.
    public func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(state, forKey: .state)
        try c.encode(fav, forKey: .fav)
        try c.encode(seen, forKey: .seen)
        try c.encode(last, forKey: .last)
        try c.encode(due, forKey: .due)
        try c.encode(step, forKey: .step)
        try c.encode(phase, forKey: .phase)
        try c.encode(streak, forKey: .streak)
        try c.encode(showAt, forKey: .showAt)
        if ivl != 0 { try c.encode(ivl, forKey: .ivl) }
        if ease != 0 { try c.encode(ease, forKey: .ease) }
        if lapses != 0 { try c.encode(lapses, forKey: .lapses) }
        if learnedAt != 0 { try c.encode(learnedAt, forKey: .learnedAt) }
        if !favs.isEmpty { try c.encode(favs, forKey: .favs) }
    }
}

// A block of a topic of the reference. An example ("ex") is keyed by language code, as the
// examples of the cards are: the deck picks its two lines (Grammar.exLines).
public struct GrammarBlock: Codable, Hashable {
    public var type: String
    public var text: String?
    public var items: [String]?
    public var head: [String]?
    public var rows: [[String]]?
    public var sr: String?
    public var ru: String?
    public var en: String?

    // The line of an example in a language; nil for a language it has no field for.
    public func line(_ lang: String) -> String? {
        switch lang {
        case "sr": return sr
        case "ru": return ru
        case "en": return en
        default: return nil
        }
    }
}

public struct GrammarTopic: Codable, Hashable, Identifiable {
    public var id: String
    public var group: String
    public var title: String
    public var blocks: [GrammarBlock]
}

// Russian names, which t() turns into the user's language when they are read.
public enum Labels {
    private static func translated<K>(_ list: KeyValuePairs<K, String>) -> [(K, String)] { list.map { ($0.key, t($0.value)) } }

    // The strong and the weak mark by the language of the translations.
    private static let genderHints = ["ru": ("  ≠ рус. «%s» %s", "  · в рус. %s"), "sr": ("  ≠ серб. «%s» %s", "  · в серб. %s")]

    // The gender of the translation after the gender of a noun, for a reader of the translations:
    // the strong mark names a translation that looks alike. Nil where the genders agree.
    public static func genderHint(_ w: Word, _ prefs: Prefs) -> String? {
        guard !w.ruGram.isEmpty, let hint = genderHints[prefs.deck.native] else { return nil }
        let gram = prefs.native(w.ruGram)
        return w.ruNoun.isEmpty ? t(hint.1, gram) : t(hint.0, prefs.native(w.ruNoun), gram)
    }

    public static var levels: [(Int, String)] { translated(levelsRu) }
    public static var topics: [(String, String)] { translated(topicsRu) }
    public static var sections: [(String, String)] { translated(sectionsRu) }
    public static var lists: [(String, String)] { translated(listsRu) }
    public static var orders: [String] { ordersRu.map { t($0.value) } }

    private static let levelsRu: KeyValuePairs<Int, String> = [
        1: "A1 · Начальный", 2: "A2 · Элементарный", 3: "B1 · Средний", 4: "B2 · Выше среднего", 5: "C1 · Продвинутый",
    ]

    private static let topicsRu: KeyValuePairs<String, String> = [
        "basic": "Базовые слова", "people": "Люди", "family": "Семья", "body": "Тело", "health": "Здоровье",
        "home": "Дом", "food": "Еда и напитки", "clothes": "Одежда", "city": "Город", "transport": "Транспорт",
        "travel": "Путешествия", "nature": "Природа", "weather": "Погода", "animals": "Животные", "time": "Время",
        "numbers": "Числа и количество", "colors": "Цвета и формы", "work": "Работа", "education": "Учёба",
        "money": "Деньги и покупки", "communication": "Общение", "emotions": "Чувства", "character": "Характер",
        "leisure": "Отдых и спорт", "culture": "Культура", "tech": "Техника", "society": "Общество",
        "actions": "Действия", "qualities": "Качества", "abstract": "Абстрактные понятия",
    ]

    private static let sectionsRu: KeyValuePairs<String, String> = ["X:phrase": "Выражения", "X:compare": "Похожие слова", "X:note": "Заметки"]
    private static let listsRu: KeyValuePairs<String, String> = ["M:dontknow": "Не знаю", "M:known": "Знаю", "M:fav": "Избранное"]
    private static let ordersRu: KeyValuePairs<Int, String> = [0: "По частоте", 1: "Вперемешку", 2: "По алфавиту"]

    // The ids of the marked lists, without translating their names.
    public static var listIds: [String] { listsRu.map(\.key) }

    public static func category(_ id: String) -> String {
        if id.hasPrefix("L") { return levelsRu.first { "L\($0.0)" == id }.map { t($0.1) } ?? id }
        if id.hasPrefix("T:") { return topicsRu.first { "T:" + $0.0 == id }.map { t($0.1) } ?? id }
        if id.hasPrefix("X:") { return sectionsRu.first { $0.0 == id }.map { t($0.1) } ?? id }
        return listsRu.first { $0.0 == id }.map { t($0.1) } ?? id
    }

    public static func levelShort(_ level: Int) -> String {
        (levelsRu.first { $0.0 == level }?.1 ?? "").components(separatedBy: " ").first ?? ""
    }

    private static let posNames = [
        "noun": "сущ.", "verb": "гл.", "adj": "прил.", "adv": "нар.", "pron": "мест.", "prep": "предл.",
        "conj": "союз", "num": "числ.", "part": "част.", "interj": "межд.", "phrase": "выражение",
        "compare": "похожие слова", "note": "заметка",
    ]

    public static func pos(_ code: String) -> String { posNames[code].map { t($0) } ?? code }
}
