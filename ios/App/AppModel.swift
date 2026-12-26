import Foundation
import ReciCore
import SwiftUI
import UIKit
import WidgetKit

// One showing of a card. Answering moves the word to its next stage, but the card on screen keeps
// the layout it was shown with; a later answer replaces the earlier one.
struct Showing {
    let id: String
    let key: String
    var recall: Bool
    var stage: String?
    var answered: Int?
    var revealed: Bool
    var covered: Bool
    let fresh: Bool
    var mode: Int
    // Counted as shown: not while the card tour shows its own card over it.
    var counted = false
    // The way it is answered, nil until the screen tells what it has room for, and the word as it is
    // built from tiles or drawn through a field.
    var way: AnswerWays.Way? = nil
    var tiles: LetterTiles.State? = nil
    var snake: SnakeBoard? = nil
    // What the way was chosen by: the setting, and whether the letters are Latin.
    struct Asked: Equatable {
        let ways: String
        let latin: Bool
    }
    var asked: Asked? = nil
    // The turns before this showing took its own, if it took one.
    var turnsBefore: AnswerWays.Turns? = nil
    // What was typed or built for the word, once it is checked.
    var verdict: TypedAnswer.Verdict? = nil
}

// The repository and the settings for the views. Every change bumps `version`, which redraws
// the screens.
@MainActor
final class AppModel: ObservableObject {
    // A deck that teaches Serbian also has the tables of forms of its words.
    private(set) var repo: Repo {
        didSet { Dict.giveForms(repo); observeLibraryWrites() }
    }
    @Published private(set) var version = 0
    @Published private(set) var showing: Showing?
    @Published var learnedToast = false
    // The long press passed a due check rather than learned a word.
    @Published var checkToast = false
    @Published var libraryWriteFailed = false
    @Published var sentToast: String?
    private var toastShown = 0
    let speech = Speech()
    let drillDecks = DrillDecks()
    // The voice of a card of another deck only looked at (Shown.speak).
    let lookSpeech = Speech()
    let telemetry: Telemetry
    let dict: DictUpdate
    // The notes on examples; nil in UI tests that bring none.
    let notes = Dict.notes()
    // Goes up when the index of the notes changes, for the examples on screen to look again.
    @Published var notesRead = 0
    let crash: CrashReport
    // The report of the last crash while the user has not answered whether to send it.
    @Published private(set) var crashOffer: String?
    private var crashWatcher: CrashWatcher?
    #if DEBUG
    // UI tests: the model made anew in place (UITestRestart) gives its crash watcher up, and the
    // log tells when the old one is freed.
    func crashWatcherForUITest() -> CrashWatcher? { crashWatcher }
    deinit { NSLog("UI-EVENT a model freed") }
    #endif
    // The news of an update, shown once over the main screen until closed.
    @Published var news: [WhatsNew.Entry] = []
    // What a first start shows over the cards (Intro), kept between starts in introState.
    @Published private(set) var intro: Intro.Show = .none
    // News, a crash report or a tour came up while the app is in front: the offer waits until
    // the app comes to the front again with them closed.
    private var held = false

    init(studyStore: Store? = nil) {
        let crash = CrashReport(dir: FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("crash", isDirectory: true))
        self.crash = crash
        // UI tests start from a fresh install.
        if ProcessInfo.processInfo.arguments.contains("-uitest-reset") {
            try? FileManager.default.removeItem(at: LockDeck.dir)
            LockDeck.wallpaperDrawn = nil
            try? FileManager.default.removeItem(at: Dict.dir)
            try? FileManager.default.removeItem(at: DeckJob.inbox(base: DeckImportSession.intakeDirectory))
            try? FileManager.default.removeItem(at: ListDrafts(base: DeckImportSession.intakeDirectory).dir)
            UserDefaults.standard.removeObject(forKey: Self.newsSeen)
            for k in Self.introKeys + [Self.turnsKey] { UserDefaults.standard.removeObject(forKey: k) }
            crash.clear()
        }
        // UI tests cannot crash the app on purpose; "-uitest-crash" stands for a crash at the last start.
        if ProcessInfo.processInfo.arguments.contains("-uitest-crash") {
            crash.keep("2026-11-02T10:00:00Z, build 14\nexception type 1\nsignal 11")
        }
        LockDeck.loadTables()
        dict = Dict.updater()
        // Loading the shipped tables also clears the process-wide private pairs.
        studyStore?.reload()
        let store = studyStore ?? Store(dir: LockDeck.dir)
        let deck = store.prefs.deck
        let (words, topics) = Dict.load(deck: deck, patch: dict.stored(deck))
        repo = Repo(store: store, words: words, topics: topics)
        Dict.giveForms(repo)
        LockDeck.writeDeck(words, deck: deck)
        LockDeck.writeCards(repo)
        telemetry = Telemetry(file: Self.telemetryFile(), post: Self.transport())
        crashOffer = crash.pending
        Self.beginIntro(fresh: UserDefaults.standard.string(forKey: Self.newsSeen) == nil && repo.store.progress.isEmpty)
        news = Self.checkNews(fresh: repo.store.progress.isEmpty)
        if !introState.pairAsked { intro = .pair }
        observeLibraryWrites()
        checkIntro()
        // UI tests: "-uitest-favs N" stars the last N words of the dictionary of a fresh install.
        let args = ProcessInfo.processInfo.arguments
        // UI tests: "-uitest-wordsize N" sets "Размер шрифта" to N, as the slider of the settings would.
        if let i = args.firstIndex(of: "-uitest-wordsize"), i + 1 < args.count, let n = Int(args[i + 1]) {
            var p = repo.prefs
            p.wordSize = n
            repo.prefs = p
        }
        // UI tests: "-uitest-ways tiles,snake" asks for the words by these ways of answering in turn,
        // "-uitest-tiles" and "-uitest-snake" by that one alone.
        let ways = args.firstIndex(of: "-uitest-ways").flatMap { $0 + 1 < args.count ? args[$0 + 1] : nil }
            ?? (args.contains("-uitest-tiles") ? "tiles" : args.contains("-uitest-snake") ? "snake" : nil)
        if let ways {
            var p = repo.prefs
            p.cardMode = 1
            p.answerWays = ways
            repo.prefs = p
        }
        // UI tests: "-uitest-cover" shows the word first, its translation covered.
        if args.contains("-uitest-cover") {
            var p = repo.prefs
            p.cardMode = 2
            repo.prefs = p
        }
        // UI tests: "-uitest-current KEY" puts that word on the card screen as the card of the
        // moment, as if the cards had come to it.
        if let i = args.firstIndex(of: "-uitest-current"), i + 1 < args.count, repo.word(args[i + 1]) != nil {
            var p = repo.prefs
            p.currentKey = args[i + 1]
            p.pendingAnswer = nil
            repo.prefs = p
        }
        if args.contains("-uitest-reset"), let i = args.firstIndex(of: "-uitest-favs"), i + 1 < args.count,
           let n = Int(args[i + 1]) {
            for w in repo.words.filter({ !$0.isArticle }).suffix(n) where !repo.starred(w) { repo.toggleFav(w) }
        }
        crashWatcher = CrashWatcher { [weak self] text in
            Task { @MainActor in
                guard let self else { return }
                self.crash.keep(text)
                self.crashOffer = self.crash.pending
                // The report comes after the offer was checked: it waits for the next start.
                self.held = true
                if self.intro == .offer { self.intro = .none }
            }
        }
        speech.deck = deck
    }

    private static let newsSeen = "whatsNewSeen"

    // The news after the version seen last; the running version counts as seen from now on.
    private static func checkNews(fresh: Bool) -> [WhatsNew.Entry] {
        var version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""
        var seen = UserDefaults.standard.string(forKey: newsSeen)
        var fresh = fresh
        // UI tests: "-uitest-whatsnew" stands for an update from before the window to a version past all the news.
        if ProcessInfo.processInfo.arguments.contains("-uitest-whatsnew") {
            (version, seen, fresh) = ("999", WhatsNew.before, false)
        }
        guard !version.isEmpty, let url = Bundle.main.url(forResource: "whatsnew", withExtension: "json"),
              let data = try? Data(contentsOf: url) else { return [] }
        UserDefaults.standard.set(version, forKey: newsSeen)
        return WhatsNew.pick(WhatsNew.parse(data, platform: "ios"), version: version, seen: seen, fresh: fresh)
    }

    private static let introKeys = ["introPairAsked", "lockOfferLeft", "lockOfferAt"]

    // The help, from tutorial.json.
    static let helpContent: Tutorial.Content = {
        guard let url = Bundle.main.url(forResource: "tutorial", withExtension: "json"),
              let data = try? Data(contentsOf: url) else { return Tutorial.Content() }
        return Tutorial.parse(data)
    }()

    // Where the app is, for the help: this deck, these settings, a starred card, VoiceOver.
    func helpContext(reader: Bool) -> Tutorial.Context {
        var has: Set<String> = ["lock"]
        if repo.hasReference { has.insert("reference") }
        if repo.words.contains(where: { $0.pos == "phrase" }) { has.insert("phrases") }
        if Lemmas.otherDeck(deck, Decks.all) != nil { has.insert("otherDeck") }
        if ["sr", "ru"].contains(deck.target) { has.insert("forms") }
        if prefs.useMarks { has.insert("marks") }
        if prefs.reviewKnown { has.insert("review") }
        if repo.words.contains(where: { repo.starred($0) }) { has.insert("favs") }
        return Tutorial.Context(platform: "ios", target: deck.target, has: has, reader: reader)
    }

    // Once per install, before the first news mark the app as seen: a phone without them is a new
    // user, one with them an update from a version without the intro. UI tests start on the cards
    // unless they ask for the intro with "-uitest-intro".
    private static func beginIntro(fresh: Bool) {
        let args = ProcessInfo.processInfo.arguments
        if args.contains(where: { $0.hasPrefix("-uitest") }) && !args.contains("-uitest-intro") {
            save(Intro.State(pairAsked: true, offerLeft: 0, offerAt: .distantPast))
        } else if UserDefaults.standard.object(forKey: "lockOfferLeft") == nil {
            save(Intro.begin(fresh: fresh))
        }
    }

    private static func save(_ s: Intro.State) {
        UserDefaults.standard.set(s.pairAsked, forKey: "introPairAsked")
        UserDefaults.standard.set(s.offerLeft, forKey: "lockOfferLeft")
        UserDefaults.standard.set(s.offerAt.timeIntervalSince1970, forKey: "lockOfferAt")
    }

    private var introState: Intro.State {
        get {
            let d = UserDefaults.standard
            return Intro.State(pairAsked: d.object(forKey: "introPairAsked") as? Bool ?? true, offerLeft: d.integer(forKey: "lockOfferLeft"),
                               offerAt: Date(timeIntervalSince1970: d.double(forKey: "lockOfferAt")))
        }
        set { Self.save(newValue) }
    }

    // The news, a crash report, the card tour waiting or any tour on screen hold the offer: a
    // return to the app in the middle of the tour of a screen must not put the offer under it.
    private var busy: Bool { !news.isEmpty || crashOffer != nil || TourEngine.shared.holdsCard || TourEngine.shared.running != nil }

    // The card works once iOS shows the card widget or Card Wallpaper has drawn it.
    func checkIntro() {
        guard intro == .none, introState.offerLeft > 0 else { return }
        held = held || busy
        inFlight += 1
        Task { @MainActor in
            defer { inFlight -= 1 }
            TouchLog.note("intro asks the widgets")
            let works = await Stats.widgets()?.lock.contains("card") == true || LockDeck.wallpaperDrawn != nil
            guard intro == .none else { return }
            let (show, s) = Intro.next(introState, now: Date(), works: works, news: held)
            introState = s
            intro = show
            TouchLog.note("intro shows \(show)")
        }
    }

    func leftScreen() {
        TouchLog.note("left for the background")
        held = busy
    }

    // The choice stays on screen until the cards of the pair chosen are in, so that no card of
    // the guess shows and counts meanwhile.
    func choosePair(_ id: String) {
        // The card tour comes now; the lock screen offer, on the next start.
        let finish: @MainActor () -> Void = { [weak self] in
            guard let self else { return }
            self.introState = Intro.chosen(self.introState)
            self.held = true
            self.intro = .none
            self.checkIntro()
        }
        if id == deck.id { finish() } else { switchDeck(id, then: finish) }
    }

    func postponeLockOffer() {
        introState = Intro.postponed(introState, now: Date())
        intro = .none
    }

    func setUpLock(mode: Int) {
        introState = Intro.done(introState)
        intro = .none
        set { $0.lockMode = mode }
    }

    func answerCrash(send: Bool) {
        TouchLog.note("crash report answered")
        if send, let text = crashOffer { sendFeedback(kind: "crash", text: text, card: nil, email: "") }
        crash.clear()
        crashOffer = nil
    }

    // Where the app runs, sent with every message and crash report so that a card can be seen as
    // the user saw it. No words, answers or progress.
    func environment() -> [String: String] {
        var e = Env.of(repo.telemetryPrefs)
        let size = UIScreen.main.bounds.size
        e["device"] = Self.deviceModel
        e["idiom"] = UIDevice.current.userInterfaceIdiom == .pad ? "pad" : "phone"
        e["screen"] = "\(Int(size.width))x\(Int(size.height)) pt"
        e["scale"] = "\(UIScreen.main.scale)"
        e["font"] = UIApplication.shared.preferredContentSizeCategory.rawValue
        e["dark"] = "\(UITraitCollection.current.userInterfaceStyle == .dark)"
        e["locale"] = Locale.current.identifier(.bcp47)
        if !repo.telemetryPrefs.deckId.isEmpty { e["dict"] = dict.describe(deck) }
        return e.mapValues { String($0.prefix(120)) }
    }

    private static var deviceModel: String {
        if let sim = ProcessInfo.processInfo.environment["SIMULATOR_MODEL_IDENTIFIER"] { return sim + " simulator" }
        var u = utsname()
        uname(&u)
        return withUnsafeBytes(of: &u.machine) { String(decoding: $0.prefix { $0 != 0 }, as: UTF8.self) }
    }

    // Looks for a patch of the deck in use now and then; a new one is built off the main actor and
    // swapped in, while the cards keep coming from the dictionary in use. Each deck has its own
    // check, so one still running for the deck left does not hold up that of the new one.
    func checkDictionary() {
        let d = deck
        guard !d.words.isEmpty else { return }
        inFlight += 1
        Task { @MainActor in
            defer { inFlight -= 1 }
            let result = await dict.check(d) { Dict.baseId(d) }
            guard result != .none else { return }
            let kept = dict.kept(d)
            let (words, topics) = await Task.detached { Dict.load(deck: d, patch: kept?.read()) }.value
            // A switch under way loads the cards of its deck with the patch it found at its start:
            // once it is done, the new patch goes on top if that deck is this one.
            while switching { try? await Task.sleep(nanoseconds: 100_000_000) }
            guard deck.id == d.id else { return }
            await Task.detached { LockDeck.writeDeck(words, deck: d) }.value
            guard deck.id == d.id, !switching else { return }
            let fresh = Repo(store: repo.store, words: words, topics: topics)
            fresh.takePlace(of: repo)
            repo = fresh
            TouchLog.note("patch in for \(d.id)")
            syncShowing()
            changed()
            WidgetCenter.shared.reloadTimelines(ofKind: "card")
        }
    }

    // The file moves from the app's own directory, where versions up to 1.7 kept it, to the App
    // Group, where the widgets find it.
    private static func telemetryFile() -> URL {
        let old = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("telemetry/telemetry.json")
        let file = Stats.file
        if ProcessInfo.processInfo.arguments.contains("-uitest-reset") {
            try? FileManager.default.removeItem(at: old)
            try? FileManager.default.removeItem(at: file)
        }
        if old.path != file.path && FileManager.default.fileExists(atPath: old.path) {
            try? FileManager.default.removeItem(at: file)
            try? FileManager.default.moveItem(at: old, to: file)
        }
        return file
    }

    // UI tests never reach the real server: "-uitest" or "-uitest-reset" answer every request at
    // once, "-uitest-offline" as if there was no network.
    private static func transport() -> @MainActor (String, Data) async -> Int {
        let args = ProcessInfo.processInfo.arguments
        if args.contains("-uitest-offline") { return { _, _ in -1 } }
        if args.contains("-uitest") || args.contains("-uitest-reset") { return { _, _ in 204 } }
        return Stats.post
    }

    // UI tests on a slow simulator wait out the closing sheet and keyboard before they look,
    // and a toast of three seconds is gone by then.
    private static let toastTime: UInt64 =
        ProcessInfo.processInfo.arguments.contains { $0.hasPrefix("-uitest") } ? 15_000_000_000 : 3_000_000_000

    // The same for the toast of a word learned at once: after the long press a slow simulator
    // waits for the app to go idle and then takes a second or more to look.
    private static let learnedToastTime: UInt64 =
        ProcessInfo.processInfo.arguments.contains { $0.hasPrefix("-uitest") } ? 15_000_000_000 : 2_500_000_000

    private var appVersion: String { Stats.appVersion }
    private var osName: String { Stats.osName }

    // Sends the ping and the waiting messages when it is time; cheap to call on every start.
    func sendStats() {
        let learned = Stats.learned(repo)
        // The widgets may have sent today's ping meanwhile; the settings show it.
        telemetry.reload()
        inFlight += 1
        Task { @MainActor in
            defer { inFlight -= 1 }
            await Stats.send(telemetry, prefs: repo.telemetryPrefs, learned: learned)
            await telemetry.flush()
            version += 1
            TouchLog.note("stats sent, version \(version)")
        }
    }

    func noticeShown() {
        telemetry.markNoticeShown()
        sendStats()
    }

    func closeNotice() {
        telemetry.closeNotice()
        changed()
    }

    func setStatsEnabled(_ on: Bool) {
        telemetry.setEnabled(on)
        changed()
    }

    func countAnswer(_ w: Word, _ a: Int, learned: Bool) {
        let what = w.isArticle ? (a == Mark.known ? "hide" : "later") : learned ? "long" : a == Mark.known ? "know" : "dontknow"
        telemetry.count("answers", what)
    }

    func sendFeedback(kind: String, text: String, card: CardInfo?, email: String, image: Picture? = nil) {
        inFlight += 1
        Task { @MainActor in
            let sent = await telemetry.sendFeedback(kind: kind, text: text, card: card, email: email, app: appVersion, os: osName,
                                                    env: environment(), image: image)
            // The toast after it writes nothing.
            inFlight -= 1
            sentToast = sent ? t("Спасибо! Сообщение отправлено") : t("Сообщение уйдёт, когда появится интернет")
            toastShown += 1
            let shown = toastShown
            changed()
            try? await Task.sleep(nanoseconds: Self.toastTime)
            // A later toast keeps its own three seconds.
            if shown == toastShown { sentToast = nil }
        }
    }

    var prefs: Prefs { repo.prefs }
    var deck: Deck { repo.prefs.deck }

    // The deck of the pair of languages the search looks in: the one learned unless the user picked
    // another there, whose cards are only looked at.
    var searched: Deck { SearchCore.searchPair(prefs.searchPair, deck, Decks.all) }

    // Dates and system texts in the language of the interface.
    var locale: Locale {
        switch I18n.lang {
        case "sr": return Locale(identifier: prefs.latinFirst ? "sr_Latn_RS" : "sr_RS")
        case "en": return Locale(identifier: "en_US")
        default: return Locale(identifier: "ru_RU")
        }
    }

    // Set while the cards of another deck load.
    private(set) var switching = false

    // The tasks under way that write to the files: a deck switch, a check for a dictionary update
    // with the patch it brings in, the statistics, a message and the check of the lock screen
    // offer. A model made anew in a UI test waits for them (AppParts.makeAnew).
    private(set) var inFlight = 0

    // Another deck: its cards, its progress and its place in the cards, the interface in its
    // native language unless another one is chosen, and the voice of the language it teaches.
    // The cards load off the main actor; the old ones stay until the new ones are in.
    func switchDeck(_ id: String, prepare: ((Repo) -> Bool)? = nil, then done: (@MainActor () -> Void)? = nil) {
        guard id != deck.id, !switching else { return }
        let d = Decks.deck(id)
        let kept = dict.kept(d)
        switching = true
        inFlight += 1
        Task { @MainActor in
            defer { inFlight -= 1 }
            let (words, topics) = await Task.detached { Dict.load(deck: d, patch: kept?.read()) }.value
            await Task.detached { LockDeck.writeDeck(words, deck: d) }.value
            let rollback = prepare == nil ? nil : repo.store.switchForStudy(d)
            if prepare == nil { repo.store.switchDeck(d.id) }
            let destination = Repo(store: repo.store, words: words, topics: topics)
            if let prepare, !prepare(destination) {
                rollback?()
                switching = false
                return
            }
            repo = destination
            if !d.words.isEmpty { TouchLog.note("deck switched to \(d.id)") }
            speech.deck = d
            showing = nil
            switching = false
            if prepare != nil && intro == .pair { choosePair(d.id) }
            syncShowing()
            changed()
            WidgetCenter.shared.reloadTimelines(ofKind: "card")
            // The new deck looks for its own patch, by its own day.
            checkDictionary()
            done?()
        }
    }
    // Whether the system is dark, which Авто follows (FollowSystemScheme); before the first view
    // reads it, as UIKit tells.
    @Published var systemDark = UITraitCollection.current.userInterfaceStyle == .dark

    var palette: Palette { Palette(prefs.palette(systemDark: systemDark)) }

    // The season of the day (SeasonDay.swift).
    var season: Season { Season.of(SeasonDay.today) }

    var windowStyle: UIUserInterfaceStyle {
        prefs.currentThemeMode == "auto" ? .unspecified : (palette.dark ? .dark : .light)
    }

    private func observeLibraryWrites() {
        repo.onLibraryWriteError = { [weak self] in self?.libraryWriteFailed = true }
    }

    func changed() {
        version += 1
        TouchLog.note("changed to version \(version)")
        LockDeck.writeCards(repo)
        // Reloads asked for while the app is in front do not count against the widgets' budget.
        if UIApplication.shared.applicationState == .active { WidgetCenter.shared.reloadTimelines(ofKind: "card") }
    }

    func set(_ f: (inout Prefs) -> Void) {
        var p = repo.prefs
        let before = p
        f(&p)
        TouchLog.noteSet(before, p)
        // Nothing changed, as a slider let go on the step it rested at: no redraw of the app and
        // the widgets.
        guard p != before else { return }
        repo.prefs = p
        syncShowing()
        changed()
    }

    // The widgets may have answered cards while the app was in the background.
    func reload() {
        TouchLog.note("reload on return")
        speech.refresh()
        refreshStudyLibrary()
        sendStats()
        checkDictionary()
        checkIntro()
        TouchLog.note("reload done")
    }

    private func refreshStudyLibrary(show: Bool = true) {
        let previous = repo.store.deck
        repo.reloadFromStore()
        if repo.store.deck != previous {
            let deck = repo.store.deck
            let data = Dict.load(deck: deck, patch: dict.stored(deck))
            repo = Repo(store: repo.store, words: data.words, topics: data.topics)
            speech.deck = deck
        }
        if show { syncShowing(); changed() }
    }

    func libraryRestored() {
        showing = nil
        let store = repo.store
        store.reload()
        let deck = store.deck, data = Dict.load(deck:deck,patch:dict.stored(deck))
        repo = Repo(store:store,words:data.words,topics:data.topics)
        speech.deck = deck
        LockDeck.writeDeck(data.words,deck:deck)
        syncShowing()
        changed()
        WidgetCenter.shared.reloadTimelines(ofKind:"card")
        NotificationCenter.default.post(name:.importedDecksChanged,object:nil)
    }

    func importedDecksChanged() {
        refreshStudyLibrary()
        NotificationCenter.default.post(name:.importedDecksChanged,object:nil)
    }

    func refreshBeforeImportedStudy() {
        refreshStudyLibrary(show:false)
        NotificationCenter.default.post(name:.importedDecksChanged,object:nil)
    }

    func studyImported(_ learned: String, _ translation: String, sections: [String], failed: @escaping () -> Void = {}, done: @escaping () -> Void) {
        guard !switching else { failed(); return }
        guard let next = Decks.available.first(where:{ $0.target == learned && $0.native == translation }) else {
            libraryWriteFailed = true
            failed()
            return
        }
        let prepare: (Repo) -> Bool = { destination in
            let available = Set(destination.importedSections.map { $0.0 })
            guard !sections.isEmpty, Set(sections).isSubset(of:available),
                  destination.setCategories(sections,order:destination.prefs.order) else {
                self.libraryWriteFailed = true
                failed()
                return false
            }
            return true
        }
        if deck.id == next.id {
            guard prepare(repo) else { return }
            if intro == .pair { choosePair(next.id) }
            syncShowing()
            changed()
            done()
        } else { switchDeck(next.id,prepare:prepare,then:done) }
    }

    // MARK: The card screen

    private func stageLabel(_ w: Word) -> String? {
        if w.isArticle { return nil }
        let p = repo.shownProgress(w)
        let what = prefs.cardMode == 2 ? t("перевод") : t("слово")
        if repo.isDue(p) { return t("Проверка: вспомните %s", what) }
        if p.phase == Repo.recall { return t("Вспомните %s · «Знаю» %d из 3", what, p.streak) }
        if p.phase == Repo.learned { return t("Выучено") }
        if p.state == Mark.dontKnow || p.state == Mark.unsure { return t("Ещё раз: запомните слово") }
        return t("Новое слово")
    }

    // Makes sure the card on screen is picked and counted as shown once.
    func syncShowing() {
        // Behind the choice of languages no card is on screen, so none may count as shown.
        guard intro != .pair else { return }
        if repo.current() == nil && !repo.exhausted { repo.step(1) }
        guard let w = repo.current() else {
            showing = nil
            return
        }
        let id = "\(w.key)#\(prefs.cardCount)"
        if showing?.id != id {
            let answered = repo.answerOf(w)
            let p = repo.shownProgress(w)
            showing = Showing(
                id: id, key: w.key, recall: repo.asksRecall(w), stage: stageLabel(w), answered: answered,
                revealed: answered != nil, covered: prefs.cardMode == 2 && !w.isArticle,
                fresh: !w.isArticle && p.phase <= Repo.intro && p.streak == 0, mode: prefs.cardMode
            )
        } else if var s = showing, s.mode != prefs.cardMode {
            // A card mode chosen in the settings applies to the card on screen as well.
            s.mode = prefs.cardMode
            s.recall = repo.asksRecall(w)
            s.revealed = s.answered != nil
            s.covered = prefs.cardMode == 2 && !w.isArticle
            showing = s
        }
        // A new interface language or card mode relabels the card on screen too.
        if var s = showing, s.key == w.key, s.stage != stageLabel(w) {
            s.stage = stageLabel(w)
            showing = s
        }
        askWay()
        // Counted once it is seen: the card tour shows its own card over it.
        if showing?.counted == false && !TourEngine.shared.holdsCard {
            if w.imported {
                if repo.markShown(w) {
                    showing?.counted = true
                    telemetry.count("cards")
                }
            } else {
                showing?.counted = true
                if repo.markShown(w) { telemetry.count("cards") }
            }
        }
    }

    // From a word put together and still green the answer is kept and the step made at once. After a
    // near miss the card opens and stays: the user is to say whether the word was known.
    func step(_ delta: Int) {
        if openBuilt() {
            TapShield.stepped()
            if showing?.answered == nil { return }
        }
        repo.step(delta)
        syncShowing()
        turnedTo = asksTyping ? showing?.id : nil
        // Speech has to start from the tap; a word to recall would be given away.
        if delta > 0, prefs.autoSpeak, let w = repo.current(), !w.isArticle, !repo.asksRecall(w) {
            if w.imported { speech.speakImported(w) } else { speech.speak(w.cyr) }
        }
        changed()
    }

    func reveal() {
        showing?.revealed = true
        changed()
    }

    // «С клавиатуры»: whether the card on screen waits for its word to be typed.
    var asksTyping: Bool { showing?.revealed == false && showing?.way == .typing }

    private func isTypeable(_ w: Word) -> Bool { TypedAnswer.typeable(w.cyr, pos: w.pos, lang: w.importedLearned ?? deck.target) }

    // «Буквами на экране» and «Змейкой из букв»: whether the card on screen waits for its word to be
    // put together.
    var asksLetters: Bool { showing?.revealed == false && (showing?.tiles != nil || showing?.snake != nil) }

    // What the card screen has room for, told by the screen, which may still be too low as the app
    // starts. A word begun keeps its letters.
    func makeRoom(_ room: LetterRoom) {
        if room != letterRoom, var s = showing, !s.revealed, !(s.tiles?.begun ?? s.snake?.state.begun ?? false) {
            // A phrase has no field on a low screen. The turn taken then is given back, for the way
            // to be chosen by the screen as it is.
            if let before = s.turnsBefore, let old = letterRoom, room.rows > old.rows { answerTurns = before }
            (s.asked, s.tiles, s.snake, s.turnsBefore) = (nil, nil, nil, nil)
            showing = s
        }
        letterRoom = room
        askWay()
    }

    private var letterRoom: LetterRoom?

    // The turns of the ways of answering. They are of this phone alone and in no progress file.
    private static let turnsKey = "answerTurns"
    private var answerTurns: AnswerWays.Turns {
        get { UserDefaults.standard.data(forKey: Self.turnsKey).flatMap { try? JSONDecoder().decode(AnswerWays.Turns.self, from: $0) } ?? AnswerWays.Turns() }
        set {
            let encoder = JSONEncoder()
            // UITestRestart compares what is kept by its bytes.
            encoder.outputFormatting = .sortedKeys
            UserDefaults.standard.set(try? encoder.encode(newValue), forKey: Self.turnsKey)
        }
    }

    // How the card on screen waits for its word. The way is kept with its showing, over a restart
    // too, and the letters follow from the showing, so both are the same then. The settings may turn
    // the way off meanwhile, or change the letters to the other script.
    private func askWay() {
        guard var s = showing, !s.revealed, let w = repo.word(s.key) else { return }
        guard s.recall else {
            guard s.asked != nil else { return }
            (s.way, s.asked, s.tiles, s.snake) = (nil, nil, nil, nil)
            showing = s
            return
        }
        let asked = Showing.Asked(ways: prefs.answerWays, latin: !w.imported && deck.target == "sr" && prefs.latinFirst)
        guard s.asked != asked else { return }
        let letters = AnswerWays.chosen(asked.ways).contains { $0 == .tiles || $0 == .snake }
        guard letterRoom != nil || !letters else { return }
        let turns = answerTurns, was = turns.wayOf(s.id), typeable = isTypeable(w), id = s.id
        let lang = w.importedLearned ?? deck.target, seed = LetterTiles.seedOf(id), native = w.importedTranslation ?? deck.native
        let others = letters ? TypedAnswer.synonyms(w, repo.words) : [], pool = letters ? poolOfTiles() : []
        // Each is made only when the turn comes to it. Those of this showing go on in the same script.
        var tiles = s.asked?.latin == asked.latin ? s.tiles : nil, snake = s.asked?.latin == asked.latin ? s.snake : nil
        // What no other way takes is a phrase here too: a card of an own deck does not say that it is
        // one.
        func field(_ rows: Int, _ longest: Int) -> LetterSnake.State? {
            LetterSnake.start(
                w.cyr, lang: lang, seed: seed, meanings: w.meanings, native: native, latin: asked.latin,
                others: others, pool: pool, rows: rows, longest: longest, phrase: !typeable)
        }
        func suits(_ way: AnswerWays.Way) -> Bool {
            switch way {
            case .buttons: return true
            case .typing: return typeable
            case .tiles:
                if tiles == nil, typeable, let room = letterRoom {
                    tiles = LetterTiles.start(
                        w.cyr, lang: lang, seed: seed, meanings: w.meanings, native: native, latin: asked.latin,
                        others: others, pool: pool, count: room.tiles, longest: room.longest)
                }
                return tiles != nil
            case .snake:
                // A window made lower since has no room for the field. The card keeps its way still,
                // and takes no other turn.
                if snake == nil, let room = letterRoom,
                   let made = field(room.rows, room.longestInCell) ?? (was == .snake ? field(LetterRoom.mostRows, room.longestInCell) : nil) {
                    snake = SnakeBoard(made, lang: lang) { [weak self] _ in self?.settle(id) }
                }
                return snake != nil
            }
        }
        let (after, way) = AnswerWays.turn(turns, id, asked.ways) { suits($0) }
        if after != turns {
            answerTurns = after
            s.turnsBefore = turns
        }
        s.way = way
        s.asked = asked
        s.tiles = way == .tiles ? tiles : nil
        s.snake = way == .snake ? snake : nil
        showing = s
    }

    // Some words of the deck, for the letters of a language without a table of its own.
    private var tilePool: (repo: Repo, words: [String])?

    private func poolOfTiles() -> [String] {
        if let kept = tilePool, kept.repo === repo { return kept.words }
        let all = repo.words.filter(isTypeable)
        let words = stride(from: 0, to: all.count, by: max(1, (all.count + 299) / 300)).map { all[$0].cyr }
        tilePool = (repo, words)
        return words
    }

    // A tap on a tile; nil for one that is gone. The last one lands before the card opens; with less
    // motion none flies.
    func takeTile(_ id: Int, columns: Int) -> LetterTiles.Tap? {
        guard let s = showing, !s.revealed, let tiles = s.tiles else { return nil }
        let (now, how) = LetterTiles.tap(tiles, id, columns: columns)
        guard let how, how != .again else { return how }
        showing?.tiles = now
        guard now.done else { return how }
        Task { @MainActor in
            if !UIAccessibility.isReduceMotionEnabled { try? await Task.sleep(nanoseconds: UInt64(landedTime(flyTime) * 1e9)) }
            settle(s.id)
        }
        return how
    }

    // The word of a showing is put together: the card opens, if it still waits.
    private func settle(_ id: String) {
        if showing?.id == id { _ = openBuilt() }
    }

    // Opens the card with its answer if its word is put together and still green before that, and
    // says whether it did.
    private func openBuilt() -> Bool {
        guard asksLetters, let s = showing else { return false }
        let v: TypedAnswer.Verdict, slips: Int
        if let tiles = s.tiles, tiles.done {
            v = LetterTiles.verdict(tiles)
            slips = tiles.slips
        } else if let field = s.snake?.state, field.done {
            v = LetterSnake.verdict(field)
            slips = field.slips
        } else {
            return false
        }
        judge(v)
        if let said = verdictText(v, slips: slips) { UIAccessibility.post(notification: .announcement, argument: said) }
        return true
    }

    // «Не помню» at the letters.
    func giveUp() {
        if openBuilt() { return }
        reveal()
        answer(Mark.dontKnow, learned: false)
    }

    // The word is shown and the verdict answers for the user; a near miss waits for the buttons.
    func checkTyped(_ typed: String) {
        guard let s = showing, let w = repo.word(s.key) else { return }
        let v = TypedAnswer.check(typed, w.cyr, lang: w.importedLearned ?? deck.target) { TypedAnswer.synonyms(w, repo.words) }
        judge(v)
    }

    private func judge(_ v: TypedAnswer.Verdict) {
        showing?.verdict = v
        reveal()
        if let knows = TypedAnswer.knows(v.kind) { answer(knows ? Mark.known : Mark.dontKnow, learned: false) }
    }

    // The card the user turned to last, until its field takes the focus. The card on screen at the
    // start or on the way back from another screen has none: a keyboard would jump up unasked.
    private var turnedTo: String?

    func takeTurn() -> Bool {
        defer { turnedTo = nil }
        return turnedTo != nil && turnedTo == showing?.id
    }

    func uncover() {
        showing?.covered = false
        changed()
    }

    func answer(_ a: Int, learned: Bool) {
        guard var s = showing, let w = repo.word(s.key) else { return }
        let check = repo.isDue(repo.shownProgress(w))
        let result = repo.recordAnswer(w,a,learned:learned)
        guard result != .rejected else { return }
        if result == .saved { countAnswer(w, a, learned: learned) }
        s.answered = a
        s.revealed = true
        if learned {
            showing = s
            checkToast = check
            learnedToast = true
            TouchLog.note("learned toast")
            Task { @MainActor in
                try? await Task.sleep(nanoseconds: Self.learnedToastTime)
                self.learnedToast = false
            }
            step(1)
            return
        }
        showing = s
        changed()
    }

    // The tick of a word in a list. The card on screen no longer has the answer it was given:
    // the tick replaced it. A second tap that takes a slip back gives the answer back too.
    func setLearned(_ w: Word, _ on: Bool) {
        if repo.setLearned(w, on) && showing?.key == w.key { showing?.answered = repo.answerOf(w) }
        changed()
    }

    func toggleFav(_ w: Word) {
        repo.toggleFav(w)
        changed()
    }

    func clearFavs(_ keys: Set<String>) -> Bool {
        guard repo.clearFavs(keys) else { return false }
        changed()
        return true
    }
}
