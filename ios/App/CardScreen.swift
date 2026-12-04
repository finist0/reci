import ReciCore
import SwiftUI

struct CardScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @State private var reporting: Word?

    var body: some View {
        let p = model.palette
        // On a short screen the bars around the card get tighter, so the card keeps room for its text.
        GeometryReader { screen in
            let short = screen.size.height < 700
            VStack(spacing: 0) {
                TopBar()
                ZStack(alignment: .topTrailing) {
                    RoundedRectangle(cornerRadius: 28).fill(p.card).shadow(color: .black.opacity(0.08), radius: 4, y: 2)
                    if let s = model.showing, let w = model.repo.word(s.key) {
                        CardText(w: w, top: short ? 16 : 22, onReport: { reporting = w }) {
                            VStack(alignment: .leading, spacing: 6) {
                                if let stage = s.stage {
                                    Text(stage).font(.ui(12, .semibold)).foregroundStyle(p.accent)
                                        .accessibilityIdentifier("stage")
                                }
                                WordBody(w: w, covered: s.covered, hideWord: s.recall && !s.revealed,
                                         onUncover: { model.uncover() }, onReveal: { model.reveal() })
                            }
                        }
                        .id(s.id)
                        if model.learnedToast {
                            LearnedToast(check: model.checkToast).frame(maxHeight: .infinity, alignment: .bottom).frame(maxWidth: .infinity).padding(.bottom, 14)
                        } else if model.favHint {
                            FavHint().frame(maxHeight: .infinity, alignment: .bottom).frame(maxWidth: .infinity).padding(.bottom, 14)
                        } else if let t = model.sentToast {
                            SentToast(text: t).frame(maxHeight: .infinity, alignment: .bottom).frame(maxWidth: .infinity).padding(.bottom, 14)
                        } else if let id = s.tutorialHint {
                            // The toasts of an answer cover the hint for a while; it stays until closed or the card changes.
                            TutorialHint(id: id) { model.closeTutorialHint(id) }
                                .frame(maxHeight: .infinity, alignment: .bottom).frame(maxWidth: .infinity).padding(.bottom, 14)
                        }
                    } else if model.repo.exhausted {
                        Empty().frame(maxWidth: .infinity, maxHeight: .infinity)
                    }
                }
                .clipShape(RoundedRectangle(cornerRadius: 28))
                .padding(.horizontal, 14).padding(.vertical, short ? 5 : 8)
                if model.showing != nil && !model.telemetry.state.noticeClosed { StatsNotice() }
                // The invitation stays without the answer buttons too.
                if let s = model.showing, s.invite { TourInvite() }
                if model.prefs.useMarks, let s = model.showing, let w = model.repo.word(s.key) {
                    if s.hint { LongPressHint() }
                    if short {
                        OneRow(answered: s.answered, article: w.isArticle, check: model.repo.isDue(model.repo.shownProgress(w)))
                    } else {
                        MarksRow(answered: s.answered, article: w.isArticle, check: model.repo.isDue(model.repo.shownProgress(w))) { a, learned in
                            model.answer(a, learned: learned)
                        }
                            .padding(.horizontal, 14).padding(.vertical, 4)
                        BottomNav()
                    }
                } else {
                    BottomNav()
                }
            }
        }
        .background(p.bg.ignoresSafeArea())
        .onAppear { model.syncShowing() }
        .sheet(item: $reporting) { w in ReportSheet(w: w).environmentObject(model) }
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
    // The word screen has no star, as on Android and the web: a hold on it would open a second
    // list of starred cards over the first.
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
                            if star { Star(w: w).padding(10) }
                        }
                    Spacer(minLength: 4)
                    HStack(spacing: 0) {
                        Spacer()
                        SchoolsButton()
                        FlagButton(action: onReport)
                    }
                    .padding(8)
                }
                .frame(minHeight: box.size.height)
                .background(GeometryReader { text in
                    Color.clear.preference(key: TextBottom.self, value: text.frame(in: .named("cardText")).maxY)
                })
            }
            .coordinateSpace(.named("cardText"))
            .onPreferenceChange(TextBottom.self) { more = $0 > box.size.height + 1 }
            .overlay(alignment: .bottom) {
                if more {
                    LinearGradient(colors: [p.card.opacity(0), p.card], startPoint: .top, endPoint: .bottom)
                        .frame(height: 16).allowsHitTesting(false)
                }
            }
        }
    }
}

// Where the bottom of a card's text is, in the coordinates of its scroll view.
private struct TextBottom: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = nextValue() }
}

struct TopBar: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router

    var body: some View {
        let p = model.palette
        HStack {
            DeckChip().layoutPriority(1)
            Spacer()
            ForEach([("magnifyingglass", t("Поиск"), Route.search), ("book", t("Грамматика"), Route.grammar), ("gearshape", t("Настройки"), Route.settings)],
                    id: \.1) { item in
                Button { router.go(item.2) } label: {
                    Image(systemName: item.0).font(.ui(19)).foregroundStyle(p.text).frame(width: 40, height: 40)
                }
                .accessibilityLabel(item.1)
                .accessibilityIdentifier(item.2.statName ?? "")
            }
        }
        .padding(.horizontal, 14).padding(.top, 4)
    }
}

struct DeckChip: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router

    var body: some View {
        let p = model.palette
        let cats = model.prefs.categories
        let first = cats.sorted().first
        let title = first.map { $0.hasPrefix("L") ? Labels.category($0).components(separatedBy: " ")[0] : Labels.category($0) } ?? "—"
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
            .background(Capsule().fill(p.card))
        }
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
        StarIcon(fav: model.repo.progress(w).fav).frame(width: 40, height: 40)
            .contentShape(Rectangle())
            .gesture(
                LongPressGesture(minimumDuration: 0.5).onEnded { _ in router.go(.list("M:fav")) }
                    .exclusively(before: TapGesture().onEnded { model.toggleFav(w) })
            )
            .accessibilityElement()
            .accessibilityLabel(t("Избранное"))
            .accessibilityAddTraits(.isButton)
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

struct FavHint: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    var body: some View {
        Button {
            model.favHint = false
            router.go(.list("M:fav"))
        } label: {
            Label(t("Добавлено в избранное. Весь список — удерживайте звёздочку"), systemImage: "star.fill")
                .font(.ui(14, .semibold)).foregroundStyle(.white).multilineTextAlignment(.leading)
                .padding(.horizontal, 16).padding(.vertical, 9)
                .background(RoundedRectangle(cornerRadius: 16).fill(markUnsure))
        }
        .padding(.horizontal, 12)
        .accessibilityIdentifier("favHint")
        .onAppear { AccessibilityNotification.Announcement(t("Добавлено в избранное. Весь список — удерживайте звёздочку")).post() }
    }
}

struct LearnedToast: View {
    @EnvironmentObject var model: AppModel
    // A due check passed rather than a word learned.
    let check: Bool
    var body: some View {
        Label(check ? t("Проверка пройдена") : t("Слово отмечено выученным"), systemImage: "checkmark")
            .font(.ui(14, .semibold)).foregroundStyle(.white)
            .padding(.horizontal, 16).padding(.vertical, 9)
            .background(Capsule().fill(model.palette.known))
            .accessibilityIdentifier("learnedToast")
            .onAppear { AccessibilityNotification.Announcement(check ? t("Проверка пройдена") : t("Слово отмечено выученным")).post() }
    }
}

// The invitation to the tour (Tutorial), over the answer buttons until answered or the card changes.
struct TourInvite: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router

    private var text: String { t(AppModel.tutorialContent.invite?.text ?? "") }

    var body: some View {
        let p = model.palette
        HStack(spacing: 4) {
            Text(text).font(.ui(14)).foregroundStyle(p.text).fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
            Button(t("Позже")) { model.tourLater() }
                .font(.ui(14, .semibold)).foregroundStyle(p.secondary).padding(.horizontal, 6)
                .accessibilityIdentifier("tourInvite:later")
            Button(t("Показать")) {
                model.tourTaken()
                router.go(.tour(nil))
            }
            .font(.ui(14, .semibold)).foregroundStyle(p.accent).padding(.horizontal, 6)
            .accessibilityIdentifier("tourInvite:show")
        }
        .padding(.leading, 12).padding(.trailing, 6).padding(.vertical, 8)
        .background(RoundedRectangle(cornerRadius: 14).fill(p.highlight))
        .padding(.horizontal, 14)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("tourInvite")
        .onAppear { AccessibilityNotification.Announcement(text).post() }
    }
}

// A hint at a first meeting (Tutorial), from tutorial.json: a strip with a close button, read out
// by VoiceOver when it appears.
struct TutorialHint: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    let id: String
    let onClose: () -> Void

    // None where the hint no longer applies, as after the answer buttons were turned off.
    private var text: String? {
        model.tutorialHintText(id, reader: voiceOver).map { t($0) }
    }

    var body: some View {
        let p = model.palette
        if let text {
            HStack {
                Text(text).font(.ui(14)).foregroundStyle(p.text).fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Button("✕", action: onClose).foregroundStyle(p.secondary).frame(width: 40, height: 40)
                    .accessibilityLabel(t("Закрыть"))
                    .accessibilityIdentifier("hintClose:\(id)")
            }
            .padding(.leading, 12).padding(.vertical, 4)
            .background(RoundedRectangle(cornerRadius: 14).fill(p.highlight).shadow(color: .black.opacity(0.08), radius: 3, y: 1))
            .padding(.horizontal, 12)
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("hint:\(id)")
            .onAppear { AccessibilityNotification.Announcement(text).post() }
        }
    }
}

struct LongPressHint: View {
    @EnvironmentObject var model: AppModel
    // With VoiceOver a hold is one of the actions of the button, not a gesture.
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver

    private var text: String {
        voiceOver ? t("Слово уже знакомо? В действиях «Знаю» выберите «Отметить выученным».")
            : t("Слово уже знакомо? Удерживайте «Знаю» — оно сразу станет выученным.")
    }

    var body: some View {
        let p = model.palette
        HStack {
            Text(text).font(.ui(14)).foregroundStyle(p.text)
            Button("✕") { model.closeHint() }.foregroundStyle(p.secondary).frame(width: 40, height: 40)
                .accessibilityLabel(t("Закрыть"))
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 14).fill(p.highlight))
        .padding(.horizontal, 14)
        .onAppear { AccessibilityNotification.Announcement(text).post() }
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
        .padding(4)
        .background(Capsule().fill(model.palette.panel))
    }

    private func row(brief: Bool, dots: Bool) -> some View {
        let p = model.palette
        return HStack(spacing: 4) {
            mark(article ? t("Перечитать позже") : t("Не знаю"), brief: brief ? t("Позже") : nil, dot: dots,
                 id: "markDontKnow", on: answered == Mark.dontKnow, color: article ? p.secondary : markDontKnow)
                .onTapGesture { onAnswer(Mark.dontKnow, false) }
            mark(article ? t("Не показывать") : t("Знаю"), brief: brief ? t("Скрыть") : nil, dot: dots,
                 id: "markKnow", on: answered == Mark.known, color: p.known)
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

    private func mark(_ title: String, brief: String?, dot: Bool, id: String, on: Bool, color: Color) -> some View {
        HStack(spacing: 8) {
            if dot { Circle().fill(on ? .white : color).frame(width: 8, height: 8) }
            Text(brief ?? title).font(.ui(16, .semibold)).foregroundStyle(on ? .white : model.palette.text).lineLimit(1)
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
                    .frame(width: 54, height: 54).background(Circle().fill(p.card))
            }
            .accessibilityLabel(t("Предыдущее слово"))
            Button { model.step(1) } label: {
                HStack {
                    Text(t("Дальше")).font(.ui(17, .semibold))
                    Image(systemName: "arrow.right")
                }
                .foregroundStyle(.white).frame(maxWidth: .infinity).frame(height: 54)
                .background(Capsule().fill(p.accent))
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
                    .frame(width: 46, height: 46).background(Circle().fill(p.card))
            }
            .accessibilityLabel(t("Предыдущее слово"))
            MarksRow(answered: answered, article: article, compact: true, check: check) { a, learned in model.answer(a, learned: learned) }
            Button { model.step(1) } label: {
                Image(systemName: "arrow.right").font(.ui(18, .semibold)).foregroundStyle(.white)
                    .frame(width: 46, height: 46).background(Circle().fill(p.accent))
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
            Button(t("Выбрать слова")) { router.go(.categories) }.buttonStyle(.borderedProminent).tint(p.accent)
        }
    }
}
