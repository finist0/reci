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
    var hintCounted = false
    var hint = false
    var mode: Int
    // The hint at a first meeting (Tutorial) this showing brought, until closed, or the invitation
    // to the tour: one thing at a time.
    var tutorialHint: String?
    var invite = false
}

// The repository and the settings for the views. Every change bumps `version`, which redraws
// the screens.
@MainActor
final class AppModel: ObservableObject {
    // A deck that teaches Serbian also has the table of forms of its nouns.
    private(set) var repo: Repo {
        didSet { repo.forms = repo.prefs.deck.target == "sr" ? Dict.forms : nil }
    }
    @Published private(set) var version = 0
    @Published private(set) var showing: Showing?
    @Published var learnedToast = false
    // The long press passed a due check rather than learned a word.
    @Published var checkToast = false
    // The hint on where the starred cards are; the list opens from it too.
    @Published var favHint = false
    @Published var sentToast: String?
    private var toastShown = 0
    let speech = Speech()
    let telemetry: Telemetry
    let dict: DictUpdate
    let crash: CrashReport
    // The report of the last crash while the user has not answered whether to send it.
    @Published private(set) var crashOffer: String?
    private var crashWatcher: CrashWatcher?
    // The news of an update, shown once over the main screen until closed.
    @Published var news: [WhatsNew.Entry] = []
    // What a first start shows over the cards (Intro), kept between starts in introState.
    @Published private(set) var intro: Intro.Show = .none
    // News or a crash report came up while the app is in front: the offer waits until the app
    // comes to the front again with them closed.
    private var held = false
    // The in-app tutorial (Tutorial), kept on this device only: a progress file does not bring
    // its hints back. Without a state nothing is shown.
    @Published var tutorial: Tutorial.State? {
        didSet { Self.saveTutorial(tutorial) }
    }

    init() {
        let crash = CrashReport(dir: FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("crash", isDirectory: true))
        self.crash = crash
        // UI tests start from a fresh install.
        if ProcessInfo.processInfo.arguments.contains("-uitest-reset") {
            try? FileManager.default.removeItem(at: LockDeck.dir)
            LockDeck.wallpaperDrawn = nil
            try? FileManager.default.removeItem(at: Dict.dir)
            UserDefaults.standard.removeObject(forKey: Self.newsSeen)
            for k in Self.introKeys { UserDefaults.standard.removeObject(forKey: k) }
            crash.clear()
        }
        // UI tests cannot crash the app on purpose; "-uitest-crash" stands for a crash at the last start.
        if ProcessInfo.processInfo.arguments.contains("-uitest-crash") {
            crash.keep("2026-11-02T10:00:00Z, build 14\nexception type 1\nsignal 11")
        }
        LockDeck.loadTables()
        dict = Dict.updater()
        let store = Store(dir: LockDeck.dir)
        let deck = store.prefs.deck
        let (words, topics) = Dict.load(deck: deck, patch: dict.stored(deck))
        repo = Repo(store: store, words: words, topics: topics)
        repo.forms = deck.target == "sr" ? Dict.forms : nil
        LockDeck.writeDeck(words, deck: deck)
        telemetry = Telemetry(file: Self.telemetryFile(), post: Self.transport())
        crashOffer = crash.pending
        Self.beginIntro(fresh: UserDefaults.standard.string(forKey: Self.newsSeen) == nil && repo.store.progress.isEmpty)
        news = Self.checkNews(fresh: repo.store.progress.isEmpty)
        tutorial = Self.beginTutorial(seen: repo.seenWords)
        if !introState.pairAsked { intro = .pair }
        checkIntro()
        // UI tests: "-uitest-favs N" stars the last N words of the dictionary of a fresh install
        // without the card's star, so the hint on where the starred cards are is still to come.
        let args = ProcessInfo.processInfo.arguments
        if args.contains("-uitest-reset"), let i = args.firstIndex(of: "-uitest-favs"), i + 1 < args.count,
           let n = Int(args[i + 1]) {
            for w in repo.words.filter({ !$0.isArticle }).suffix(n) where !repo.progress(w).fav { repo.toggleFav(w) }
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

    private static let introKeys = ["introPairAsked", "lockOfferLeft", "lockOfferAt", tutorialKey]

    static let tutorialContent: Tutorial.Content = {
        guard let url = Bundle.main.url(forResource: "tutorial", withExtension: "json"),
              let data = try? Data(contentsOf: url) else { return Tutorial.Content() }
        return Tutorial.parse(data)
    }()

    private static let tutorialKey = "tutorial"

    // Once per install, on the first start of a version with the tutorial; whether the user knows
    // the app is decided by the words shown. UI tests see no tutorial unless they ask for it with
    // "-uitest-tutorial".
    private static func beginTutorial(seen: Int) -> Tutorial.State? {
        let args = ProcessInfo.processInfo.arguments
        let d = UserDefaults.standard
        if args.contains(where: { $0.hasPrefix("-uitest") }) && !args.contains("-uitest-tutorial") {
            d.removeObject(forKey: tutorialKey)
            return nil
        }
        var s = d.data(forKey: tutorialKey).flatMap { try? JSONDecoder().decode(Tutorial.State.self, from: $0) }
        if d.object(forKey: tutorialKey) == nil { s = Tutorial.begin(day: Tutorial.today()) }
        s = Tutorial.settle(s, seen: seen, tutorialContent)
        // UI tests: "-uitest-tutorial-done a,b" spends the hints named, so that the one a test
        // waits for is the first of the day; "-uitest-tutorial-invite" makes the start a day
        // earlier, so that the invitation comes on the first card.
        if let i = args.firstIndex(of: "-uitest-tutorial-done"), i + 1 < args.count {
            for id in args[i + 1].split(separator: ",") { s = Tutorial.closed(s, String(id)) }
        }
        if args.contains("-uitest-tutorial-invite") { s?.start -= 1 }
        saveTutorial(s)
        return s
    }

    private static func saveTutorial(_ s: Tutorial.State?) {
        if let s, let data = try? JSONEncoder().encode(s) {
            UserDefaults.standard.set(data, forKey: tutorialKey)
        }
    }

    // Where the app is: this deck, these settings, VoiceOver on or off.
    func tutorialContext(reader: Bool) -> Tutorial.Context {
        var has: Set<String> = ["lock"]
        if repo.hasReference { has.insert("reference") }
        if deck.target == "sr" { has.insert("forms") }
        if prefs.useMarks { has.insert("marks") }
        if prefs.reviewKnown { has.insert("review") }
        return Tutorial.Context(platform: "ios", target: deck.target, has: has, reader: reader)
    }

    // Settings → How to use → Show the hints again: the hints of the tutorial and the two older
    // ones, on the hold of «Знаю» and on where the starred cards are, come again from the start.
    func showHintsAgain() {
        set {
            $0.hintDone = false
            $0.newKnownCount = 0
            $0.favHints = 0
            $0.favHintAt = 0
        }
        tutorial = Tutorial.resetHints(tutorial)
    }

    // A progress file was loaded in place of the progress.
    func tutorialImported() {
        let after = Tutorial.imported(tutorial, seen: repo.seenWords, Self.tutorialContent)
        if after != tutorial { tutorial = after }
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

    // The card works once iOS shows the card widget or Card Wallpaper has drawn it.
    func checkIntro() {
        guard intro == .none, introState.offerLeft > 0 else { return }
        held = held || !news.isEmpty || crashOffer != nil
        Task { @MainActor in
            let works = await Stats.widgets()?.lock.contains("card") == true || LockDeck.wallpaperDrawn != nil
            guard intro == .none else { return }
            let (show, s) = Intro.next(introState, now: Date(), works: works, news: held)
            introState = s
            intro = show
        }
    }

    func leftScreen() {
        held = !news.isEmpty || crashOffer != nil
        tutorialHeld = held
    }

    // The news of an update or a crash report came up while the app is in front: no hint until it
    // comes to the front again with them closed, as with the lock screen offer.
    private var tutorialHeld = false

    // The hint the card on screen meets first, if any: an article, a check of a learned word, a
    // link to another card.
    private func meets(_ w: Word) -> String? {
        if w.isArticle { return "article" }
        if prefs.useMarks && repo.isDue(repo.shownProgress(w)) { return "check" }
        if repo.linksOut(w) { return "links" }
        return nil
    }

    // Whether the hint comes up at this meeting. `busy`: another hint or window is on screen.
    func askHint(_ id: String, busy: Bool) -> Bool {
        // Of a hint on what this deck or these settings lack, hint() would spend the day's hint
        // on nothing.
        guard tutorialHintText(id, reader: false) != nil else { return false }
        tutorialHeld = tutorialHeld || !news.isEmpty || crashOffer != nil
        let (show, after) = Tutorial.hint(tutorial, id, day: Tutorial.today(), card: prefs.cardCount,
                                          news: tutorialHeld, busy: busy || intro != .none, Self.tutorialContent)
        if after != tutorial { tutorial = after }
        return show
    }

    // The invitation to the tour on the card screen. `busy`: a hint or another window is on screen.
    func inviteNow(busy: Bool) -> Bool {
        tutorialHeld = tutorialHeld || !news.isEmpty || crashOffer != nil
        let day = Tutorial.today()
        guard Tutorial.invite(tutorial, day: day, seen: repo.seenWords, news: tutorialHeld,
                              busy: busy || intro != .none, Self.tutorialContent) else { return false }
        tutorial = Tutorial.invited(tutorial, day: day, Self.tutorialContent)
        return true
    }

    func tourLater() {
        tutorial = Tutorial.later(tutorial, day: Tutorial.today(), Self.tutorialContent)
        showing?.invite = false
    }

    // The tour opened, from the invitation or the help: no more invitations.
    func tourTaken() {
        tutorial = Tutorial.toured(tutorial)
        showing?.invite = false
    }

    // The word of the tour's step on links: one with links of each kind the deck has.
    var demoWord: Word? {
        guard let key = Self.tutorialContent.demo[deck.target] else { return nil }
        return repo.wordByCyr(key) ?? repo.word(key)
    }

    // The text of the hint `id` here, or nil where it does not apply; see Tutorial.visible.
    func tutorialHintText(_ id: String, reader: Bool) -> String? {
        Self.tutorialContent.hints.first { $0.id == id }.flatMap { Tutorial.visible($0, tutorialContext(reader: reader)) }
    }

    func closeTutorialHint(_ id: String) {
        tutorial = Tutorial.closed(tutorial, id)
        if showing?.tutorialHint == id { showing?.tutorialHint = nil }
    }

    // The choice stays on screen until the cards of the pair chosen are in, so that no card of
    // the guess shows and counts meanwhile.
    func choosePair(_ id: String) {
        let finish: @MainActor () -> Void = { [weak self] in
            guard let self else { return }
            self.introState = Intro.chosen(self.introState)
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
        if send, let text = crashOffer { sendFeedback(kind: "crash", text: text, card: nil, email: "") }
        crash.clear()
        crashOffer = nil
    }

    // Where the app runs, sent with every message and crash report so that a card can be seen as
    // the user saw it. No words, answers or progress.
    func environment() -> [String: String] {
        var e = Env.of(prefs)
        let size = UIScreen.main.bounds.size
        e["device"] = Self.deviceModel
        e["idiom"] = UIDevice.current.userInterfaceIdiom == .pad ? "pad" : "phone"
        e["screen"] = "\(Int(size.width))x\(Int(size.height)) pt"
        e["scale"] = "\(UIScreen.main.scale)"
        e["font"] = UIApplication.shared.preferredContentSizeCategory.rawValue
        e["dark"] = "\(UITraitCollection.current.userInterfaceStyle == .dark)"
        e["locale"] = Locale.current.identifier(.bcp47)
        e["dict"] = dict.describe(deck)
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
        Task { @MainActor in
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

    private var appVersion: String { Stats.appVersion }
    private var osName: String { Stats.osName }

    // Sends the ping and the waiting messages when it is time; cheap to call on every start.
    func sendStats() {
        let learned = Stats.learned(repo)
        // The widgets may have sent today's ping meanwhile; the settings show it.
        telemetry.reload()
        Task { @MainActor in
            await Stats.send(telemetry, prefs: prefs, learned: learned)
            await telemetry.flush()
            version += 1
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
        Task { @MainActor in
            let sent = await telemetry.sendFeedback(kind: kind, text: text, card: card, email: email, app: appVersion, os: osName,
                                                    env: environment(), image: image)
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

    // Another deck: its cards, its progress and its place in the cards, the interface in its
    // native language unless another one is chosen, and the voice of the language it teaches.
    // The cards load off the main actor; the old ones stay until the new ones are in.
    func switchDeck(_ id: String, then done: (@MainActor () -> Void)? = nil) {
        guard id != deck.id, !switching else { return }
        let d = Decks.deck(id)
        let kept = dict.kept(d)
        switching = true
        Task { @MainActor in
            let (words, topics) = await Task.detached { Dict.load(deck: d, patch: kept?.read()) }.value
            await Task.detached { LockDeck.writeDeck(words, deck: d) }.value
            repo.store.switchDeck(d.id)
            repo = Repo(store: repo.store, words: words, topics: topics)
            speech.deck = d
            showing = nil
            switching = false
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

    // Авто forces no scheme, so that the views see the system's; the others force their own.
    var colorScheme: ColorScheme? { prefs.currentThemeMode == "auto" ? nil : (palette.dark ? .dark : .light) }

    func changed() {
        version += 1
        // Reloads asked for while the app is in front do not count against the widgets' budget.
        if UIApplication.shared.applicationState == .active { WidgetCenter.shared.reloadTimelines(ofKind: "card") }
    }

    func set(_ f: (inout Prefs) -> Void) {
        var p = repo.prefs
        f(&p)
        repo.prefs = p
        syncShowing()
        changed()
    }

    // The widgets may have answered cards while the app was in the background.
    func reload() {
        repo.reloadFromStore()
        syncShowing()
        changed()
        sendStats()
        checkDictionary()
        checkIntro()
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
            if repo.markShown(w) { telemetry.count("cards") }
            if inviteNow(busy: favHint) {
                showing?.invite = true
            } else if let id = meets(w), askHint(id, busy: favHint) {
                showing?.tutorialHint = id
            }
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
    }

    func step(_ delta: Int) {
        repo.step(delta)
        syncShowing()
        // Speech has to start from the tap; a word to recall would be given away.
        if delta > 0, prefs.autoSpeak, let w = repo.current(), !w.isArticle, !repo.asksRecall(w) {
            speech.speak(w.cyr)
        }
        changed()
    }

    func reveal() {
        showing?.revealed = true
        changed()
    }

    func uncover() {
        showing?.covered = false
        changed()
    }

    func closeHint() {
        showing?.hint = false
        set { $0.hintDone = true }
    }

    func answer(_ a: Int, learned: Bool) {
        guard var s = showing, let w = repo.word(s.key) else { return }
        let check = repo.isDue(repo.shownProgress(w))
        if repo.answer(w, a, learned: learned) { countAnswer(w, a, learned: learned) }
        s.answered = a
        s.revealed = true
        if learned {
            s.hint = false
            showing = s
            set { $0.hintDone = true }
            checkToast = check
            learnedToast = true
            Task { @MainActor in
                try? await Task.sleep(nanoseconds: 2_500_000_000)
                self.learnedToast = false
            }
            step(1)
            return
        }
        if a == Mark.known && s.fresh && !s.hintCounted {
            s.hintCounted = true
            var p = repo.prefs
            s.hint = p.hintAfterNewKnown()
            repo.prefs = p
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

    func toggleFav(_ w: Word, hint: Bool = true) {
        repo.toggleFav(w)
        var p = repo.prefs
        if hint && repo.progress(w).fav && p.favHintNow(Date()) {
            repo.prefs = p
            favHint = true
            Task { @MainActor in
                try? await Task.sleep(nanoseconds: 5_000_000_000)
                self.favHint = false
            }
        }
        changed()
    }
}
