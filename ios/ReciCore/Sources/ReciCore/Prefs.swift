import Foundation

// The answer to the card on screen with the progress it was given on.
public struct PendingAnswer: Codable, Equatable {
    public var key: String
    public var state: Int
    public var learned: Bool
    public var before: Progress
}

// Settings under the names of the web version, so progress files move between the versions.
// The fields in Store.perLanguage belong to the language learned: each one keeps its own.
public struct Prefs: Codable, Equatable {
    // The deck in use (Decks); the store picks one on a first start and switches it.
    public var deckId = Decks.first
    // The interface language: "ru", "sr" or "en"; the store sets it on a first start, and "" is
    // only what an empty prefs.json reads as.
    public var uiLang = ""
    public var latinFirst = false
    public var showBothScripts = true
    public var autoSpeak = false
    // 0: learning, 1: translation only, 2: word only (translation hidden until tapped).
    public var cardMode = 0
    public var activeSize = 20
    public var cardCount = 0
    public var useMarks = true
    public var reviewKnown = true
    // 0: full accentuation (ку̏ћа), 1: stressed syllable only (ку́ћа), 2: none.
    public var accentMode = 1
    // With full accentuation a tap on the headword explains the marks.
    public var accentKey = true
    // The palette of Themes.swift, all that the versions before Авто and Своя read; themeMode
    // and Своя тема tell the one on screen (Prefs.palette).
    public var theme = 2
    public var themeMode: String? = nil
    public var customDark = false
    public var customBg: String? = nil
    public var customCard: String? = nil
    public var customAccent: String? = nil
    public var customWord: String? = nil
    public var wordSize = 42
    public var order = 0
    public var shuffleSeed = 1
    public var currentKey: String? = nil
    public var categories = ["L3", "L4", "X:phrase", "X:compare", "X:note"]
    public var todayDate = 0
    public var todayCount = 0
    public var hintDone = false
    public var newKnownCount = 0
    // How often the hint on where the starred cards are was shown, and when first (ms since 1970).
    public var favHints = 0
    public var favHintAt: Double = 0
    // iPhone only: how the card reaches the lock screen, 0: widgets, 1: wallpaper via Shortcuts.
    public var lockMode = 0
    // The showing counted last, "<key>#<card number>".
    public var lastShown = ""
    public var pendingAnswer: PendingAnswer? = nil
    // The search as left last time: the letters a phone keyboard lacks pulled out or hidden, the
    // language of the query ("" for either; nil until chosen), the types of cards left out (names
    // parted by commas), whether the text of the cards is searched too. searchByMeaning is the
    // choice of an older version, read while searchDir is nil (SearchCore.effectiveDir).
    public var searchKeys = true
    public var searchDir: String? = nil
    public var searchOff = ""
    public var searchInText = false
    public var searchByMeaning = false

    public init() {}

    public var deck: Deck { Decks.deck(deckId) }

    static let keys = CodingKeys.allCases.map(\.stringValue)

    enum CodingKeys: String, CodingKey, CaseIterable {
        case deckId = "deck"
        case uiLang, latinFirst, showBothScripts, autoSpeak, cardMode, activeSize, cardCount, useMarks, reviewKnown, accentMode, accentKey
        case theme, wordSize, order, shuffleSeed, currentKey, categories, todayDate, todayCount, hintDone, newKnownCount
        case favHints, favHintAt, lockMode, lastShown, pendingAnswer
        case themeMode, customDark, customBg, customCard, customAccent, customWord
        case searchKeys, searchByMeaning, searchDir, searchOff, searchInText
    }

    public init(from decoder: Decoder) throws {
        let d = Prefs()
        let c = try decoder.container(keyedBy: CodingKeys.self)
        deckId = try c.decodeIfPresent(String.self, forKey: .deckId) ?? d.deckId
        uiLang = try c.decodeIfPresent(String.self, forKey: .uiLang) ?? d.uiLang
        latinFirst = try c.decodeIfPresent(Bool.self, forKey: .latinFirst) ?? d.latinFirst
        showBothScripts = try c.decodeIfPresent(Bool.self, forKey: .showBothScripts) ?? d.showBothScripts
        autoSpeak = try c.decodeIfPresent(Bool.self, forKey: .autoSpeak) ?? d.autoSpeak
        cardMode = try c.decodeIfPresent(Int.self, forKey: .cardMode) ?? d.cardMode
        activeSize = try c.decodeIfPresent(Int.self, forKey: .activeSize) ?? d.activeSize
        cardCount = try c.decodeIfPresent(Int.self, forKey: .cardCount) ?? d.cardCount
        useMarks = try c.decodeIfPresent(Bool.self, forKey: .useMarks) ?? d.useMarks
        reviewKnown = try c.decodeIfPresent(Bool.self, forKey: .reviewKnown) ?? d.reviewKnown
        accentMode = try c.decodeIfPresent(Int.self, forKey: .accentMode) ?? d.accentMode
        accentKey = try c.decodeIfPresent(Bool.self, forKey: .accentKey) ?? d.accentKey
        theme = try c.decodeIfPresent(Int.self, forKey: .theme) ?? d.theme
        wordSize = try c.decodeIfPresent(Int.self, forKey: .wordSize) ?? d.wordSize
        order = try c.decodeIfPresent(Int.self, forKey: .order) ?? d.order
        shuffleSeed = try c.decodeIfPresent(Int.self, forKey: .shuffleSeed) ?? d.shuffleSeed
        currentKey = try c.decodeIfPresent(String.self, forKey: .currentKey)
        categories = try c.decodeIfPresent([String].self, forKey: .categories) ?? d.categories
        todayDate = try c.decodeIfPresent(Int.self, forKey: .todayDate) ?? d.todayDate
        todayCount = try c.decodeIfPresent(Int.self, forKey: .todayCount) ?? d.todayCount
        hintDone = try c.decodeIfPresent(Bool.self, forKey: .hintDone) ?? d.hintDone
        newKnownCount = try c.decodeIfPresent(Int.self, forKey: .newKnownCount) ?? d.newKnownCount
        favHints = try c.decodeIfPresent(Int.self, forKey: .favHints) ?? d.favHints
        favHintAt = try c.decodeIfPresent(Double.self, forKey: .favHintAt) ?? d.favHintAt
        lockMode = try c.decodeIfPresent(Int.self, forKey: .lockMode) ?? d.lockMode
        lastShown = try c.decodeIfPresent(String.self, forKey: .lastShown) ?? d.lastShown
        pendingAnswer = try c.decodeIfPresent(PendingAnswer.self, forKey: .pendingAnswer)
        themeMode = try c.decodeIfPresent(String.self, forKey: .themeMode)
        customDark = try c.decodeIfPresent(Bool.self, forKey: .customDark) ?? d.customDark
        customBg = try c.decodeIfPresent(String.self, forKey: .customBg)
        customCard = try c.decodeIfPresent(String.self, forKey: .customCard)
        customAccent = try c.decodeIfPresent(String.self, forKey: .customAccent)
        customWord = try c.decodeIfPresent(String.self, forKey: .customWord)
        searchKeys = try c.decodeIfPresent(Bool.self, forKey: .searchKeys) ?? d.searchKeys
        searchByMeaning = try c.decodeIfPresent(Bool.self, forKey: .searchByMeaning) ?? d.searchByMeaning
        searchDir = try c.decodeIfPresent(String.self, forKey: .searchDir)
        searchOff = try c.decodeIfPresent(String.self, forKey: .searchOff) ?? d.searchOff
        searchInText = try c.decodeIfPresent(Bool.self, forKey: .searchInText) ?? d.searchInText
    }

    // The long-press hint is shown on the 1st, 10th and 30th «Знаю» given to a new word, until
    // it is closed or the long press is used once.
    public mutating func hintAfterNewKnown() -> Bool {
        if hintDone { return false }
        newKnownCount += 1
        if newKnownCount >= 30 { hintDone = true }
        return newKnownCount == 1 || newKnownCount == 10 || newKnownCount == 30
    }

    public static let favHintGap: Double = 3 * 24 * 3600 * 1000

    // Where the starred cards are is told on the first star, and once more on a star three days
    // later at the earliest: by then the first hint may be forgotten. Never after that.
    public mutating func favHintNow(_ now: Date) -> Bool {
        let ms = now.timeIntervalSince1970 * 1000
        if favHints >= 2 || favHints == 1 && ms - favHintAt < Self.favHintGap { return false }
        if favHints == 0 { favHintAt = ms }
        favHints += 1
        return true
    }
}
