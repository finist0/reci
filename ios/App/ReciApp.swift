import ReciCore
import SwiftUI
import UIKit

@main
struct ReciApp: App {
    @StateObject private var parts = AppParts.shared
    @Environment(\.scenePhase) private var phase

    init() {
        // The day of the theme of a phone that never picked one: the UI tests give theirs.
        Season.today = { SeasonDay.today }
        Timing.start = ProcessInfo.processInfo.systemUptime
        TouchLog.start()
        #if DEBUG
        UITestRestart.listen()
        #endif
        GlassCopy.evictInBackgroundForUITest()
    }

    var body: some Scene {
        WindowGroup {
            ZStack {
                // Left out for a moment while a UI test has the app made anew (AppParts.makeAnew).
                if !parts.gone {
                    AppRoot(model: parts.model, router: parts.router)
                        .id(parts.generation)
                        .onAppear { parts.roots += 1 }
                        .onDisappear { parts.roots -= 1 }
                }
            }
            // On the root of each window, of which the app has one: with more, each would bring
            // the model up as it comes up.
            .onChange(of: phase) { _, now in
                if now == .active { parts.cameUp() }
                if now == .background { parts.model.leftScreen() }
            }
        }
    }
}

// The model and the way through the screens, one for all the windows of the app. A UI test may
// have them made anew in place of a new start (UITestRestart).
@MainActor
final class AppParts: ObservableObject {
    static let shared = AppParts()
    @Published private(set) var model = AppModel()
    @Published private(set) var router = Router()
    // Bumped when they are made anew: the screens are made anew with them.
    @Published private(set) var generation = 0
    // Set while they are made anew, so that the screens of the old ones go first.
    @Published private(set) var gone = false
    // The roots of the screens on screen.
    var roots = 0

    func cameUp() {
        model.reload()
        // The icon of the season goes up as the app comes up, as the system lets an app
        // change its icon only in the foreground.
        SeasonDay.showIcon(model.season)
    }

    #if DEBUG
    private static var retired: [AnyObject] = []

    // Whether the old model was still at work after five seconds the last time: the files it
    // writes then may land in the new install. The state the tests compare tells it.
    private(set) static var unsettled = false

    // The work the model has under way, which writes to the files, is let finish first: a deck
    // switch, a check for a dictionary update with the patch it brings in, the statistics, a
    // message and the check of the offer (AppModel.inFlight), and the messages the queue still
    // holds. Then the old screens go, and what they write as they go lands in the old install;
    // then a new model reads the files and the arguments as at a start. The app is in front
    // already, so it comes up as it does at a start.
    func makeAnew(then done: @escaping @MainActor () -> Void) {
        let old = model
        Task { @MainActor in
            for _ in 0..<50 where old.inFlight > 0 { try? await Task.sleep(nanoseconds: 100_000_000) }
            Self.unsettled = old.inFlight > 0
            if Self.unsettled { TouchLog.note("made anew while the old model was at work") }
            await old.telemetry.flush()
            // MetricKit drops a subscriber later, on a queue of its own: the crash watcher of the
            // old model, freed with it, crashed the app there. It stays, with nothing to tell.
            if let w = old.crashWatcherForUITest() { Self.retired.append(w) }
            // The old screens leave before the wipe: their onDisappear (a draft of a slider
            // flushed through the old model) must not write into the new install.
            gone = true
            for _ in 0..<20 where roots > 0 { try? await Task.sleep(nanoseconds: 50_000_000) }
            done()
            router = Router()
            model = AppModel()
            generation += 1
            gone = false
            if UIApplication.shared.applicationState == .active { cameUp() }
        }
    }
    #endif
}

// The screens of a window.
struct AppRoot: View {
    @ObservedObject var model: AppModel
    @ObservedObject var router: Router
    @State private var openLockSetup = false
    @State private var openedAtStart = false

    var body: some View {
        content.modifier(DeckImportEntrance(model: model, router: router)).alert(t("Не удалось сохранить изменения в колоде"), isPresented: $model.libraryWriteFailed) {
            Button(t("Понятно")) { model.libraryWriteFailed = false }
        }
    }

    private var content: some View {
        Group {
            Group {
                if let i = CommandLine.arguments.firstIndex(of: "-uitest-lockpreview"), i + 1 < CommandLine.arguments.count {
                    LockPreview(wallpaper: CommandLine.arguments[i + 1] == "wallpaper")
                        .environmentObject(model)
                        .onAppear { model.syncShowing() }
                } else if model.intro == .pair {
                    PairScreen()
                        .environmentObject(model)
                        .modifier(FollowSystemScheme(model: model))
                } else {
                    main
                }
            }
            // Text copied from the app leaves its stress marks behind: pasted elsewhere they only get
            // in the way. The system copies a selected text itself, so its copy is rewritten after.
            .onReceive(NotificationCenter.default.publisher(for: UIPasteboard.changedNotification)) { _ in
                if let text = UIPasteboard.general.string, Translit.copied(text) != text {
                    UIPasteboard.general.string = Translit.copied(text)
                }
            }
        }
        .environment(\.locale, model.locale)
    }

    private var main: some View {
        NavigationStack(path: $router.path) {
            CardScreen()
                .toolbar(.hidden, for: .navigationBar)
                .alert(newsTitle, isPresented: Binding(get: { !model.news.isEmpty }, set: { if !$0 { model.news = [] } })) {
                    Button(t("Понятно")) { model.news = [] }
                } message: {
                    Text(newsText)
                }
                .navigationDestination(for: Route.self) { route in
                    Group {
                        switch route {
                        case .detail(let key, let deck, let found): DetailScreen(key: key, deck: deck, found: found)
                        case .topic(let id, let found): TopicScreen(id: id, found: found)
                        case .forms(let key): FormsScreen(key: key)
                        case .grammar: GrammarScreen()
                        case .categories: CategoriesScreen()
                        case .search: SearchScreen()
                        case .settings: SettingsScreen()
                        case .settingsPage(let page): SettingsScreen(page: page)
                        case .lockSetup: SettingsScreen(lockGuide: true)
                        case .schools: SchoolsScreen()
                        case .list(let id): ListScreen(id: id)
                        case .help: HelpScreen()
                        case .shareApp: ShareAppScreen()
                        case .shareQr(let id): ShareQrScreen(id: id)
                        case .columns(let id): ColumnsScreen(family: id)
                        case .drills(let id): DrillsScreen(family: id)
                        case .drill(let kind, let id): DrillScreen(kind: kind, family: id)
                        }
                    }
                    .toolbar(.hidden, for: .navigationBar)
                }
        }
        .modifier(UnderTour())
        // On an iPad the phone layout stays a column of reading width in the middle: stretched to
        // the full width, lines grow too long and the buttons drift apart.
        .frame(maxWidth: 680 * uiScale)
        .frame(maxWidth: .infinity)
        .background(model.palette.bg.ignoresSafeArea())
        // A tour dims the whole window, the margins of an iPad too.
        .overlay { TourOverlay() }
        .overlay(alignment: .bottomTrailing) {
            if TimingProbe.on { TimingProbe() }
        }
        .overlay(alignment: .topLeading) {
            #if DEBUG
            if TourEngine.tracing { TourTraceLive() }
            #endif
        }
        .modifier(LargerOnPad())
        .environmentObject(model)
        .environmentObject(router)
        .onAppear {
            router.onGo = { [weak model] r in
                if let name = r.statName { model?.telemetry.count("opened", name) }
            }
            router.nounTable = { [weak model] key in
                guard let repo = model?.repo, let w = repo.word(key) else { return false }
                return repo.formsOf(w) != nil
            }
            // UI tests: "-uitest-open <link>" opens a link of the reference at the start, as a
            // screen kept from before a switch of decks would be.
            let args = CommandLine.arguments
            if !openedAtStart, let i = args.firstIndex(of: "-uitest-open"), i + 1 < args.count {
                openedAtStart = true
                router.openRef(args[i + 1])
            }
        }
        // The settings open once the offer is gone: a push under a cover that is going away,
        // with the look of a way over it, may be lost.
        .fullScreenCover(isPresented: Binding(get: { model.intro == .offer }, set: { _ in }), onDismiss: {
            if openLockSetup {
                openLockSetup = false
                router.go(.lockSetup)
            }
        }) {
            LockOfferScreen(onLater: { model.postponeLockOffer() }) { mode in
                openLockSetup = true
                model.setUpLock(mode: mode)
            }
            .environmentObject(model)
        }
        .modifier(FollowSystemScheme(model: model))
        // The decks not learned are held while something on the stack needs them, and let go once
        // the user leaves it.
        .onChange(of: heldDecks, initial: true) { old, now in
            for id in now { OtherDecks.shared.hold(id, "search", dir: model.repo.store.dir) { [dict = model.dict] in dict.stored($0) } }
            for id in old.subtracting(now) { OtherDecks.shared.release(id, "search") }
        }
        .alert(t("Приложение закрылось с ошибкой"), isPresented: .constant(model.crashOffer != nil)) {
            Button(t("Не отправлять"), role: .cancel) { model.answerCrash(send: false) }
            Button(t("Отправить")) { model.answerCrash(send: true) }
        } message: {
            Text(t("В прошлый раз приложение неожиданно закрылось. Отправить разработчику отчёт, чтобы он мог ") +
                 t("это исправить? В отчёте место в коде, где случилась ошибка, модель телефона, версия iOS ") +
                 t("и настройки приложения. Слова и прогресс не отправляются."))
        }
    }
}

extension AppRoot {
    // The decks other than the one learned that the search looks in while it is on the stack, in
    // any direction, so that a change of it loads none again; and the deck of each card only looked
    // at: one the search found or a tap on a word of the user's language opened (Lemmas.otherDeck).
    private var heldDecks: Set<String> {
        var ids: Set<String> = []
        for r in router.path {
            if r == .search { ids.formUnion(SearchCore.searchedDecks(model.searched, "", Decks.all).map(\.id)) }
            if case .detail(_, let deck?, _) = r { ids.insert(deck) }
        }
        ids.remove(model.deck.id)
        return ids
    }

    private var newsTitle: String {
        model.news.count == 1 ? t("Что нового в версии %s", model.news[0].version) : t("Что нового")
    }

    private var newsText: String {
        model.news.map { e in
            (model.news.count == 1 ? [] : [t("Версия %s", e.version)]) + e.items.map { "• \(t($0))" }
        }.map { $0.joined(separator: "\n") }.joined(separator: "\n\n")
    }
}

// The screen under a tour of it: VoiceOver reads the tips only. A UI test still finds what is
// under the tips, which takes no touch.
private struct UnderTour: ViewModifier {
    @EnvironmentObject var router: Router
    @ObservedObject private var engine = TourEngine.shared
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver

    func body(content: Content) -> some View {
        content.accessibilityHidden(voiceOver && engine.running?.depth == router.path.count)
    }
}

// Observe the system style on the scene. Apply the selected style one level
// below it so sheets and controls inherit it and Auto can still see changes.
private struct SystemAppearance: UIViewRepresentable {
    let model: AppModel
    let style: UIUserInterfaceStyle

    final class Probe: UIView {
        weak var model: AppModel?
        weak var scene: UIWindowScene?
        var registration: (any UITraitChangeRegistration)?

        func applyWindowStyle(_ style: UIUserInterfaceStyle) {
            guard let window, window.overrideUserInterfaceStyle != style else { return }
            window.overrideUserInterfaceStyle = style
        }

        override func didMoveToWindow() {
            super.didMoveToWindow()
            if let model { applyWindowStyle(model.windowStyle) }
            if let window { TapShield.cover(window) }
            guard scene !== window?.windowScene else { return }
            if let registration { scene?.unregisterForTraitChanges(registration) }
            scene = window?.windowScene
            guard let scene else { return }
            registration = scene.registerForTraitChanges([UITraitUserInterfaceStyle.self]) {
                [weak self] (scene: UIWindowScene, _: UITraitCollection) in self?.refresh()
            }
            refresh()
        }

        func refresh() {
            DispatchQueue.main.async { [weak self] in
                guard let self, let scene = self.scene, let model = self.model else { return }
                let dark = scene.traitCollection.userInterfaceStyle == .dark
                if model.systemDark != dark { model.systemDark = dark }
            }
        }
    }

    func makeUIView(context: Context) -> Probe {
        let probe = Probe()
        probe.model = model
        return probe
    }

    func updateUIView(_ probe: Probe, context: Context) {
        probe.model = model
        probe.applyWindowStyle(style)
    }
}

struct FollowSystemScheme: ViewModifier {
    @ObservedObject var model: AppModel

    func body(content: Content) -> some View {
        content.background(SystemAppearance(model: model, style: model.windowStyle).allowsHitTesting(false))
    }
}

// The header of the inner screens, with a back button.
struct Header: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    let title: String
    // A title with marks or arrows of its own: the direction of a deck in the system font.
    var styled: AttributedString?
    var sans = false
    // A title that may wrap takes a second line, and shrinks where even two lines are too narrow
    // for it, rather than lose its end.
    var wrap = false
    // At the right end: a round button like the one of the way back.
    var trailing: AnyView?
    // A screen with views of its own goes one of them back; without this the screen closes.
    var back: (() -> Void)?
    var id = "back"

    var body: some View {
        HStack(spacing: 12) {
            Button { if let back { back() } else { dismiss() } } label: {
                Image(systemName: "arrow.left").font(.ui(18, .semibold)).foregroundStyle(model.palette.text)
                    .frame(width: 44, height: 44).background(Circle().fill(model.palette.card))
            }
            .accessibilityLabel(t("Назад"))
            .accessibilityIdentifier(id)
            titleText
            Spacer()
            if let trailing { trailing }
        }
        .padding(.horizontal, 14).padding(.vertical, 8)
    }

    @ViewBuilder private var titleText: some View {
        let text = Text(styled ?? AttributedString(title)).font(sans ? .ui(24, .semibold) : .serif(24, .semibold))
            .foregroundStyle(model.palette.word)
        if wrap {
            text.lineLimit(2).minimumScaleFactor(0.5).accessibilityIdentifier("headerTitle")
        } else {
            text.lineLimit(1)
        }
    }
}

struct GroupTitle: View {
    @EnvironmentObject var model: AppModel
    let text: String
    var body: some View {
        Text(text.uppercased()).font(.ui(12, .semibold)).tracking(1).foregroundStyle(model.palette.accent)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 26).padding(.top, 22).padding(.bottom, 8)
    }
}

struct Panel<Content: View>: View {
    @EnvironmentObject var model: AppModel
    // A target of the tours: the panel, without the margins around it.
    var anchor: String? = nil
    @ViewBuilder let content: Content
    var body: some View {
        VStack(alignment: .leading, spacing: 0) { content }
            .background(RoundedRectangle(cornerRadius: 20).fill(model.palette.card))
            .tourAnchor(anchor)
            .padding(.horizontal, 14)
    }
}

struct Line: View {
    @EnvironmentObject var model: AppModel
    var body: some View { Divider().overlay(model.palette.divider).padding(.leading, 18) }
}
