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
    // Where a card hides the word, a field to type it instead of the button that shows it.
    public var typeAnswer = false
    // There, tiles with letters to put the word together; typeAnswer wins over it.
    public var letterTiles = false
    // Or a field of letters to draw it through; it wins over letterTiles.
    public var letterSnake = false
    public var reviewKnown = true
    // 0: full accentuation (ку̏ћа), 1: stressed syllable only (ку́ћа), 2: none.
    public var accentMode = 1
    // With full accentuation a tap on the headword explains the marks.
    public var accentKey = true
    // The palette of Themes.swift, all that the versions before Авто read; themeMode tells the
    // one on screen (Prefs.palette). The colours of Своя тема up to 2.14 (customDark, customBg,
    // customCard, customAccent, customWord) are gone: a file that has them loads, and they are
    // left out.
    public var theme = 2
    public var themeMode: String? = nil
    public var wordSize = FontSize.defaultSize
    public var order = 0
    public var shuffleSeed = 1
    public var currentKey: String? = nil
    public var categories = ["L3", "L4", "X:phrase", "X:compare", "X:note"]
    public var todayDate = 0
    public var todayCount = 0
    // iPhone only: how the card reaches the lock screen, 0: widgets, 1: wallpaper via Shortcuts.
    public var lockMode = 0
    // The showing counted last, "<key>#<card number>".
    public var lastShown = ""
    public var pendingAnswer: PendingAnswer? = nil
    // The search as left last time: the letters a phone keyboard lacks pulled out or hidden, the
    // language of the query ("" for either; nil until chosen), the types of cards left out (names
    // parted by commas), whether the text of the cards is searched too. searchByMeaning is the
    // choice of an older version, read while searchDir is nil (SearchCore.effectiveDir).
    // searchIme: whether the keyboard comes up with the search, false once the user put it away
    // there, true once they called it again. searchPair: the deck of the pair of languages
    // searched, nil for the one learned.
    public var searchKeys = true
    public var searchIme = true
    public var searchPair: String? = nil
    public var searchDir: String? = nil
    public var searchOff = ""
    public var searchInText = false
    public var searchByMeaning = false
    // "Матовость стекла" (Glass.swift): how much the picture of a winter theme is blurred under
    // the card and the pills; 0..100, kept as it was read and clamped where it is used.
    public var glassBlur = Glass.defaultBlur
    // "Затемнение карточки" (Glass.swift): how dark the tint of the card and the pills is; 0..100.
    public var glassDim = Glass.defaultDim

    public init() {}

    public var deck: Deck { Decks.deck(deckId) }

    static let keys = CodingKeys.allCases.map(\.stringValue)

    enum CodingKeys: String, CodingKey, CaseIterable {
        case deckId = "deck"
        case uiLang, latinFirst, showBothScripts, autoSpeak, cardMode, activeSize, cardCount, useMarks, typeAnswer, letterTiles, letterSnake, reviewKnown, accentMode, accentKey
        case theme, wordSize, order, shuffleSeed, currentKey, categories, todayDate, todayCount
        case lockMode, lastShown, pendingAnswer
        case themeMode
        case searchKeys, searchIme, searchPair, searchByMeaning, searchDir, searchOff, searchInText
        case glassBlur, glassDim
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
        typeAnswer = try c.decodeIfPresent(Bool.self, forKey: .typeAnswer) ?? d.typeAnswer
        letterTiles = try c.decodeIfPresent(Bool.self, forKey: .letterTiles) ?? d.letterTiles
        letterSnake = try c.decodeIfPresent(Bool.self, forKey: .letterSnake) ?? d.letterSnake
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
        lockMode = try c.decodeIfPresent(Int.self, forKey: .lockMode) ?? d.lockMode
        lastShown = try c.decodeIfPresent(String.self, forKey: .lastShown) ?? d.lastShown
        pendingAnswer = try c.decodeIfPresent(PendingAnswer.self, forKey: .pendingAnswer)
        themeMode = try c.decodeIfPresent(String.self, forKey: .themeMode)
        searchKeys = try c.decodeIfPresent(Bool.self, forKey: .searchKeys) ?? d.searchKeys
        searchIme = try c.decodeIfPresent(Bool.self, forKey: .searchIme) ?? d.searchIme
        searchByMeaning = try c.decodeIfPresent(Bool.self, forKey: .searchByMeaning) ?? d.searchByMeaning
        searchPair = try c.decodeIfPresent(String.self, forKey: .searchPair)
        searchDir = try c.decodeIfPresent(String.self, forKey: .searchDir)
        searchOff = try c.decodeIfPresent(String.self, forKey: .searchOff) ?? d.searchOff
        searchInText = try c.decodeIfPresent(Bool.self, forKey: .searchInText) ?? d.searchInText
        glassBlur = try c.decodeIfPresent(Int.self, forKey: .glassBlur) ?? d.glassBlur
        glassDim = try c.decodeIfPresent(Int.self, forKey: .glassDim) ?? d.glassDim
    }
}
