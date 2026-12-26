import ReciCore
import SwiftUI

struct CardScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @ObservedObject private var engine = TourEngine.shared
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @Environment(\.scenePhase) private var phase
    @State private var reporting: Word?
    @StateObject private var moves = TileMoves()

    var body: some View {
        let p = model.palette
        let winter = model.prefs.winterTheme
        // The card tour shows its own card, as a new word, and leaves the user's where it was:
        // not counted, not answered.
        let demo = engine.running?.id == Tours.card ? model.tourDemo : nil
        let shown = demo ?? model.showing.flatMap { model.repo.word($0.key) }
        let typing = demo == nil && model.asksTyping
        let building = demo == nil && model.asksLetters
        let verdict = demo == nil && model.showing?.revealed == true ? model.showing?.verdict : nil
        // On a short screen the bars around the card get tighter, so the card keeps room for its text.
        GeometryReader { screen in
            let short = screen.size.height < 700
            VStack(spacing: 0) {
                TopBar(word:demo == nil ? shown : nil)
                ZStack(alignment: .topTrailing) {
                    p.surface(RoundedRectangle(cornerRadius: 28), large: true).shadow(color: .black.opacity(0.08), radius: 4, y: 2)
                    if let demo {
                        CardText(w: demo, top: short ? 16 : 22, onReport: {}) {
                            VStack(alignment: .leading, spacing: 6) {
                                StageLabel(text: t("Новое слово"))
                                WordBody(w: demo)
                            }
                        }
                        .id("tour:demo")
                    } else if let s = model.showing, let w = model.repo.word(s.key) {
                        CardText(w: w, top: short ? 16 : 22, onReport: { reporting = w }) {
                            VStack(alignment: .leading, spacing: 6) {
                                if let stage = s.stage { StageLabel(text: stage) }
                                if let verdict { VerdictBox(verdict: verdict, slips: s.tiles?.slips ?? s.snake?.state.slips ?? 0) }
                                WordBody(w: w, covered: s.covered, hideWord: s.recall && !s.revealed, typing: typing, building: building,
                                         onUncover: { model.uncover() }, onReveal: { model.reveal() })
                            }
                        }
                        .id(s.id)
                        if model.learnedToast {
                            LearnedToast(check: model.checkToast).frame(maxHeight: .infinity, alignment: .bottom).frame(maxWidth: .infinity).padding(.bottom, 14)
                        } else if let t = model.sentToast {
                            SentToast(text: t).frame(maxHeight: .infinity, alignment: .bottom).frame(maxWidth: .infinity).padding(.bottom, 14)
                        }
                    } else if model.repo.exhausted {
                        Empty().frame(maxWidth: .infinity, maxHeight: .infinity)
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 28))
                .padding(.horizontal, 14).padding(.vertical, short ? 5 : 8)
                .overlay { SeasonIcons() }
                // The strip on the statistics moves the card: it waits until the card tour is over.
                if model.showing != nil && model.telemetry.state.enabled && !model.telemetry.state.noticeClosed && !engine.holdsCard && engine.running == nil { StatsNotice() }
                if building, let s = model.showing, let w = shown {
                    if let board = s.snake {
                        // The card keeps room for the word so far and the translation, more of it for
                        // larger letters, and the field stays clear of the swipe back.
                        let card = 235 + 110 * CGFloat(FontSize.scale(model.prefs.wordSize))
                        SnakeField(board: board, room: CGSize(width: screen.size.width - 52, height: screen.size.height - card))
                            .padding(.vertical, 2).id(s.id)
                    } else if let tiles = s.tiles {
                        TileRows(state: tiles, lang: w.importedLearned ?? model.deck.target).id(s.id)
                    }
                }
                // Once the word is checked, the buttons are there whatever the setting: a near
                // miss is graded by them.
                if (model.prefs.useMarks || verdict != nil) && !typing && !building, let w = shown {
                    let answered = demo == nil ? model.showing?.answered : nil
                    let check = demo == nil && model.repo.isDue(model.repo.shownProgress(w))
                    if short {
                        OneRow(answered: answered, article: w.isArticle, check: check)
                    } else {
                        MarksRow(answered: answered, article: w.isArticle, check: check) { a, learned in
                            if demo == nil { model.answer(a, learned: learned) }
                        }
                            .padding(.horizontal, 14).padding(.vertical, 4)
                        BottomNav()
                    }
                } else {
                    BottomNav()
                }
            }
            // The frosted glass of the winter themes draws the picture of the screen, which fills
            // the screen to its edges, behind each surface: it needs where that picture lies.
            .overlay { FlyingTile() }
            .environmentObject(moves)
            .coordinateSpace(name: WinterBackdrop.space)
            .onChange(of: LetterRoom(screen, wordSize: model.prefs.wordSize), initial: true) { _, room in model.makeRoom(room) }
            .environment(\.winterBackdrop, winter.map { theme -> WinterBackdrop in
                let inset = screen.safeAreaInsets
                return WinterBackdrop(
                    theme: theme,
                    frame: CGRect(x: -inset.leading, y: -inset.top, width: screen.size.width + inset.leading + inset.trailing,
                                  height: screen.size.height + inset.top + inset.bottom),
                    radius: CGFloat(Glass.radius(model.prefs.glassBlur)), dim: model.prefs.glassDim)
            })
        }
        .background {
            ZStack {
                p.bg
                if let winter { WinterArtwork(theme: winter, cardBackground: true) }
            }
            .ignoresSafeArea()
        }
        .onAppear { model.syncShowing() }
        // The card under the card tour counts once the tour is over.
        .onChange(of: engine.holdsCard) { _, now in if !now { model.syncShowing() } }
        // A tour starts when its time comes, on the card with nothing over it.
        .task(id: due) {
            if let due, engine.running == nil {
                engine.note("due \(due) phase=\(phase)")
                engine.start(due, depth: 0)
            }
        }
        .sheet(item: $reporting) { w in ReportSheet(w: w).environmentObject(model) }
    }

    // The tour that comes now (Tours.due): the card tour first, the one of an article when an
    // article is on the card after it.
    private var due: String? {
        guard let state = engine.state, engine.running == nil else { return nil }
        let current = model.showing.flatMap { model.repo.word($0.key) }
        var scene = Tours.Scene()
        scene.choosing = model.intro == .pair || model.switching
        scene.crash = model.crashOffer != nil
        scene.news = !model.news.isEmpty
        scene.onCard = router.path.isEmpty && reporting == nil && model.intro != .offer
        // Not while the app is still coming up: a tour put on screen at the launch may never lay
        // out its tips (iOS 26).
        scene.ready = phase == .active
        scene.article = current?.isArticle == true
        var shown: Set<String> = []
        if !state.done.contains(Tours.card), !engine.machine.missed.contains(Tours.card),
           !Tours.steps(TourEngine.content.tour(Tours.card), model.tourHas(model.tourDemo ?? current, reader: voiceOver)).isEmpty {
            shown.insert(Tours.card)
        }
        if let current, current.isArticle, !state.done.contains(Tours.article), !engine.machine.missed.contains(Tours.article),
           !Tours.steps(TourEngine.content.tour(Tours.article), model.tourHas(current, reader: voiceOver)).isEmpty {
            shown.insert(Tours.article)
        }
        scene.shown = shown
        return Tours.due(state, off: false, scene)
    }
}

// The stage of the word on the card: new, learning, a check.
struct StageLabel: View {
    @EnvironmentObject var model: AppModel
    let text: String
    var body: some View {
        Text(text).font(.ui(12, .semibold)).foregroundStyle(model.palette.accent)
            .tourAnchor("card.stage")
            .accessibilityIdentifier("stage")
    }
}

// The scrolling text of a card. The star, the flag and the school button scroll with it; the
// flag and the school button come after the text, in the bottom corner of a short card and at
// the end of a long one. Text cut by the card edge fades out instead of ending mid-line.
struct CardText<Content: View>: View {
    @EnvironmentObject var model: AppModel
    let w: Word
    let top: CGFloat
    let onReport: () -> Void
    // A card of another deck, only looked at, has none: its stars belong to that deck.
    var star = true
    @ViewBuilder let content: () -> Content
    @State private var more = false

    var body: some View {
        let p = model.palette
        GeometryReader { box in
            ScrollView {
                VStack(spacing: 0) {
                    content()
                        .textSelection(.enabled)
                        .padding(.horizontal, 24).padding(.top, top)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .overlay(alignment: .topTrailing) {
                            if star { Star(w: w).tourAnchor("card.star").padding(10) }
                        }
                    Spacer(minLength: 4)
                    HStack(spacing: 0) {
                        Spacer()
                        SchoolsButton()
                        FlagButton(action: onReport).tourAnchor("card.flag")
                    }
                    .padding(8)
                }
                .frame(minHeight: box.size.height)
                // The frames on the screen, read as the tour reads its targets: sent up as a
                // preference, the end of the text may never reach the card. Only a flip of more
                // redraws the card, not each step of a scroll.
                .background(GeometryReader { text in
                    let over = text.frame(in: .global).maxY > box.frame(in: .global).maxY + 1
                    Color.clear
                        .onAppear { more = over }
                        .onChange(of: over) { _, now in more = now }
                })
            }
            .tourScroll()
            .overlay(alignment: .bottom) {
                if more {
                    LinearGradient(colors: [p.card.opacity(0), p.card], startPoint: .top, endPoint: .bottom)
                        .frame(height: 16).allowsHitTesting(false)
                }
            }
            .overlay(alignment: .topLeading) {
                // UI tests: "end" while more text lies below, "" when none; the label names the
                // card, for a test to tell it from the card under it. Gated as the marks are.
                if FoundMarks.traced {
                    Color.clear.frame(width: 1, height: 1)
                        .accessibilityElement()
                        .accessibilityLabel("fade:card \(w.key)")
                        .accessibilityValue(more ? "end" : "")
                        .accessibilityIdentifier("fade:card")
                        .allowsHitTesting(false)
                }
            }
        }
    }
}

struct TopBar: View {
    let word: Word?
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router

    var body: some View {
        let p = model.palette
        HStack {
            DeckChip(word:word).tourAnchor("card.deck").layoutPriority(1)
            Spacer()
            HStack {
                ForEach([("magnifyingglass", t("Поиск"), Route.search, "card.search"), ("book", t("Грамматика"), Route.grammar, "card.reference"),
                         ("gearshape", t("Настройки"), Route.settings, "card.settings")],
                        id: \.1) { item in
                    Button { router.go(item.2) } label: {
                        Image(systemName: item.0).font(.ui(19)).foregroundStyle(p.text).frame(width: 40, height: 40)
                    }
                    .accessibilityLabel(item.1)
                    .accessibilityIdentifier(item.2.statName ?? "")
                    .tourAnchor(item.3)
                }
            }
            .background {
                if p.winter { p.surface(Capsule()) }
            }
        }
        .padding(.horizontal, 14).padding(.top, 4)
    }
}

struct DeckChip: View {
    let word: Word?
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router

    var body: some View {
        let p = model.palette
        let cats = model.repo.categories
        let first = Decks.sectionOnCard(cats,memberships:word?.importedSections ?? [])
        let title = first.map { $0.hasPrefix("L") ? model.repo.categoryName($0).components(separatedBy: " ")[0] : model.repo.categoryName($0) } ?? "—"
        let more = cats.count > 1 ? " +\(cats.count - 1)" : ""
        let (known, total) = counts(cats)
        Button { router.go(.categories) } label: {
            // Short of room, the chip drops the count, then the "+N" and the arrow, and only then
            // cuts the title.
            ViewThatFits(in: .horizontal) {
                chip(title + more, count: "\(known)/\(total)", arrow: true)
                chip(title + more, count: nil, arrow: true)
                chip(title, count: nil, arrow: true)
                chip(title, count: nil, arrow: false)
            }
            .padding(.horizontal, 14).padding(.vertical, 8)
            .background(p.surface(Capsule()))
        }
        .accessibilityIdentifier("deckChip")
    }

    private func chip(_ title: String, count: String?, arrow: Bool) -> some View {
        let p = model.palette
        return HStack(spacing: 6) {
            Text(title).font(.ui(15, .semibold)).foregroundStyle(p.text).lineLimit(1)
            if let count { Text(count).font(.ui(13)).foregroundStyle(p.secondary).accessibilityIdentifier("deckCount") }
            if arrow { Image(systemName: "chevron.down").font(.ui(12)).foregroundStyle(p.secondary) }
        }
    }

    // Known words out of all words in the chosen sections, the marked ones included.
    private func counts(_ cats: [String]) -> (Int, Int) {
        var k = 0, t = 0
        for w in model.repo.words where cats.contains(where: { model.repo.inCategory(w, $0) }) {
            t += 1
            if model.repo.progress(w).state == Mark.known { k += 1 }
        }
        return (k, t)
    }
}

// A tap stars the card; a hold on any star, starred or not, opens the list of starred cards.
struct Star: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    let w: Word
    var body: some View {
        StarIcon(fav: model.repo.starred(w)).frame(width: 40, height: 40)
            .contentShape(Rectangle())
            .gesture(
                LongPressGesture(minimumDuration: 0.5).onEnded { _ in router.go(.list("M:fav")) }
                    .exclusively(before: TapGesture().onEnded { model.toggleFav(w) })
            )
            .accessibilityElement()
            .accessibilityLabel(t("Избранное"))
            // VoiceOver says whether the card is starred, as of a starred row of a list.
            .accessibilityAddTraits(model.repo.starred(w) ? [.isButton, .isSelected] : .isButton)
            .accessibilityAction { model.toggleFav(w) }
            .accessibilityAction(named: t("Список избранного")) { router.go(.list("M:fav")) }
            .accessibilityIdentifier("favStar")
    }
}

// The star of a card and of a row in the list of starred cards.
struct StarIcon: View {
    @EnvironmentObject var model: AppModel
    let fav: Bool
    var body: some View {
        Image(systemName: fav ? "star.fill" : "star").font(.ui(20))
            .foregroundStyle(fav ? markUnsure : model.palette.faint)
    }
}

struct LearnedToast: View {
    @EnvironmentObject var model: AppModel
    // A due check passed rather than a word learned.
    let check: Bool
    var body: some View {
        Label(check ? t("Проверка пройдена") : t("Слово отмечено выученным"), systemImage: "checkmark")
            .font(.ui(14, .semibold)).foregroundStyle(model.palette.markLabel)
            .padding(.horizontal, 16).padding(.vertical, 9)
            .background(Capsule().fill(model.palette.known))
            .accessibilityIdentifier("learnedToast")
            .onAppear { AccessibilityNotification.Announcement(check ? t("Проверка пройдена") : t("Слово отмечено выученным")).post() }
    }
}

// Long-press on «Знаю» marks a word the user already knows as learned at once. Articles are
// read, not learned, so their buttons only say whether to show them again.
struct MarksRow: View {
    @EnvironmentObject var model: AppModel
    let answered: Int?
    let article: Bool
    // Lower buttons, for the one row of a short screen.
    var compact = false
    // A check of a learned word, where the hold of «Знаю» passes the check.
    var check = false
    let onAnswer: (Int, Bool) -> Void

    var body: some View {
        // Short of room, article buttons take short labels, and then the buttons drop their dots.
        ViewThatFits(in: .horizontal) {
            row(brief: false, dots: true)
            if article { row(brief: true, dots: true) }
            row(brief: article, dots: false)
        }
        // Built afresh between a word and an article: the know mark of an article is another
        // target of the tours, which a row kept from the word did not always mark.
        .id(article)
        .padding(4)
        .background(model.palette.surface(Capsule(), normal: model.palette.panel))
    }

    private func row(brief: Bool, dots: Bool) -> some View {
        let p = model.palette
        return HStack(spacing: 4) {
            mark(article ? t("Перечитать позже") : t("Не знаю"), brief: brief ? t("Позже") : nil, dot: dots,
                 id: "markDontKnow", on: answered == Mark.dontKnow, color: article ? p.secondary : markDontKnow, label: article ? p.markLabel : .white)
                .onTapGesture { onAnswer(Mark.dontKnow, false) }
            mark(article ? t("Не показывать") : t("Знаю"), brief: brief ? t("Скрыть") : nil, dot: dots,
                 id: "markKnow", on: answered == Mark.known, color: p.known, label: p.markLabel)
                .tourAnchor(article ? "card.hide" : "card.know", label: brief ? t("Скрыть") : article ? t("Не показывать") : t("Знаю"))
                .gesture(
                    LongPressGesture(minimumDuration: 0.5)
                        .onEnded { _ in if !article { onAnswer(Mark.known, true) } }
                        .exclusively(before: TapGesture().onEnded { onAnswer(Mark.known, false) })
                )
                // VoiceOver offers the hold as a named action.
                .accessibilityActions {
                    if !article {
                        Button(check ? t("Проверка пройдена") : t("Отметить выученным")) { onAnswer(Mark.known, true) }
                    }
                }
        }
    }

    private func mark(_ title: String, brief: String?, dot: Bool, id: String, on: Bool, color: Color, label: Color) -> some View {
        HStack(spacing: 8) {
            if dot { Circle().fill(on ? label : color).frame(width: 8, height: 8) }
            Text(brief ?? title).font(.ui(16, .semibold)).foregroundStyle(on ? label : model.palette.text).lineLimit(1)
        }
        .frame(maxWidth: .infinity).padding(.vertical, compact ? 8 : 12)
        .background(Capsule().fill(on ? color : .clear))
        .contentShape(Capsule())
        .accessibilityElement(children: .combine)
        .accessibilityLabel(title)
        .accessibilityAddTraits(.isButton)
        .accessibilityAddTraits(on ? .isSelected : [])
        .accessibilityIdentifier(id)
    }
}

struct BottomNav: View {
    @EnvironmentObject var model: AppModel
    var body: some View {
        let p = model.palette
        HStack(spacing: 10) {
            Button { model.step(-1) } label: {
                Image(systemName: "chevron.left").font(.ui(20, .semibold)).foregroundStyle(p.text)
                    .frame(width: 54, height: 54).background(p.surface(Circle()))
            }
            .accessibilityLabel(t("Предыдущее слово"))
            Button { model.step(1) } label: {
                HStack {
                    Text(t("Дальше")).font(.ui(17, .semibold))
                    Image(systemName: "arrow.right")
                }
                .foregroundStyle(p.buttonLabel).frame(maxWidth: .infinity).frame(height: 54)
                .background(p.surface(Capsule(), next: true, normal: p.buttonFill))
            }
            .accessibilityIdentifier("next")
        }
        .padding(.horizontal, 14).padding(.top, 6).padding(.bottom, 12)
    }
}

// A short screen puts "back", the answers and a round "next" in one row.
struct OneRow: View {
    @EnvironmentObject var model: AppModel
    let answered: Int?
    let article: Bool
    let check: Bool

    var body: some View {
        let p = model.palette
        HStack(spacing: 8) {
            Button { model.step(-1) } label: {
                Image(systemName: "chevron.left").font(.ui(18, .semibold)).foregroundStyle(p.text)
                    .frame(width: 46, height: 46).background(p.surface(Circle()))
            }
            .accessibilityLabel(t("Предыдущее слово"))
            MarksRow(answered: answered, article: article, compact: true, check: check) { a, learned in model.answer(a, learned: learned) }
            Button { model.step(1) } label: {
                Image(systemName: "arrow.right").font(.ui(18, .semibold)).foregroundStyle(p.buttonLabel)
                    .frame(width: 46, height: 46).background(p.surface(Circle(), next: true, normal: p.buttonFill))
            }
            .accessibilityLabel(t("Дальше"))
            .accessibilityIdentifier("next")
        }
        .padding(.horizontal, 14).padding(.top, 4).padding(.bottom, 8)
    }
}

struct Empty: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    var body: some View {
        let p = model.palette
        VStack(spacing: 10) {
            Text(t("Здесь пока пусто")).font(.serif(22, .semibold)).foregroundStyle(p.word)
            Text(t("В выбранных разделах не осталось слов")).foregroundStyle(p.secondary)
            if !model.repo.favSaved.isEmpty {
                Button {
                    model.repo.learnFavSaved()
                    model.syncShowing()
                    model.changed()
                } label: { Text(t("Вернуть прежние слова")).foregroundStyle(p.buttonLabel) }
                .buttonStyle(.borderedProminent).tint(p.buttonFill)
                .accessibilityIdentifier("favBack")
            }
            Button { router.go(.categories) } label: { Text(t("Выбрать слова")).foregroundStyle(p.buttonLabel) }
                .buttonStyle(.borderedProminent).tint(p.buttonFill)
        }
    }
}
