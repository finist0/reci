import ReciCore
import SwiftUI
import UniformTypeIdentifiers


// The glass slider the finger holds and its last step, which the setting takes when the finger
// lets go. An object, which keeps the rest timer below.
//
// The newest iOS reports the slider held again as the finger lets go, with no release after it,
// and may then report one more step: kept as a draft, that step stayed on the slider while the
// setting kept the step before. So a step is set too once the slider has rested a moment, held
// or not.
//
// The rest timer goes with the screen: so the screen sets the step it shows as it goes away or the
// app leaves the front, which may come before iOS reports the slider let go.
@MainActor
final class GlassHold {
    private(set) var id: String?
    private var value: Int?
    private var set: ((Int) -> Void)?
    private var rest: Task<Void, Never>?

    nonisolated init() {}

    func hold(_ id: String, set: @escaping (Int) -> Void) {
        // The newest iOS holds the same slider again as the finger lets go.
        flush(self.id == id ? "held again" : "another held")
        self.id = id
        self.set = set
        TouchLog.note("glass \(id) held")
    }

    func step(_ v: Int) {
        value = v
        rest?.cancel()
        rest = Task { @MainActor [weak self] in
            try? await Task.sleep(nanoseconds: 500_000_000)
            if !Task.isCancelled { self?.flush("rested") }
        }
    }

    func release(_ id: String) {
        guard self.id == id else { return }
        flush("let go")
        self.id = nil
        set = nil
    }

    func flush(_ why: String) {
        rest?.cancel()
        rest = nil
        guard let v = value, let set, let id else { return }
        value = nil
        TouchLog.note("glass \(id) \(why) at \(v)")
        set(v)
    }
}

enum SettingsPage: String, Hashable {
    case root = "Настройки"
    case progress = "Мой прогресс"
    case learning = "Карточки и обучение"
    case themes = "Тема"
    case lock = "Экран блокировки и разрешения"
    case data = "Данные и прогресс"
    case feedback = "Обратная связь"
    case about = "О приложении"
}

extension View {
    func layoutRow(_ name: String) -> some View {
        VStack(spacing: 0) { self }
            .accessibilityElement(children: .contain)
            .accessibilityIdentifier("row:" + name)
    }
}

struct SettingsScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.scenePhase) private var phase
    var lockGuide = false
    var page: SettingsPage = .root
    @State private var previewTheme = 0
    // The period of «Выучено по дням», of StudyDays.periods.
    @State private var period = 1
    @State private var editingTheme = false
    @State private var message: String?
    // The glass slider under the finger and its value, shown by the slider and the preview at once
    // and set when the finger lets go or the slider rests (GlassHold). Setting it at every step
    // redraws the whole app.
    @State private var glassDraft: (id: String, value: Int)?
    @State private var glassHold = GlassHold()
    @State private var confirmReset = false
    @State private var confirmArticles: String?
    @State private var writing = false
    @State private var whatSent = false
    @State private var helping = false
    // Exercise the SE column and inspect its decorative sample text in the geometry test.
    private static let compactSampleTest = CommandLine.arguments.contains("-uitest-sample-layout")
    private let sizes = [10, 15, 20, 30]

    var body: some View {
        let p = model.palette
        let current = lockGuide ? SettingsPage.lock : page
        VStack(spacing: 0) {
            Header(title: t(current.rawValue), wrap: current != .root)
            GeometryReader { geometry in
                ScrollView {
                    VStack(spacing: 0) {
                        switch current {
                        case .root: rootContent
                        case .progress: progressContent
                        case .learning: learningContent
                        case .lock: lockContent
                        case .data: dataContent
                        case .feedback: feedbackContent
                        case .about: aboutContent
                        case .themes: themePicker(height: geometry.size.height * 0.5)
                        }
                        Spacer(minLength: 28)
                    }
                }
                .tourScroll()
                .accessibilityIdentifier("settingsPage-\(current)")
            }
        }
        .frame(maxWidth: Self.compactSampleTest ? 375 : .infinity)
        .background(p.bg.ignoresSafeArea())
        .choiceHost()
        .onDisappear { glassHold.flush("left") }
        .onChange(of: phase) { _, now in
            if now != .active { glassHold.flush("app not active") }
        }
        .sheet(isPresented: $writing) { WriteSheet().environmentObject(model) }
        .sheet(isPresented: $whatSent) { WhatSentSheet().environmentObject(model) }
        .sheet(isPresented: $helping) { HelpSheet().environmentObject(model) }
        .alert(t("Сбросить прогресс?"), isPresented: $confirmReset) {
            Button(t("Отмена"), role: .cancel) {}
            Button(t("Сбросить"), role: .destructive) {
                model.repo.resetAll()
                model.repo.resetPosition()
                model.syncShowing()
                message = t("Прогресс сброшен.")
                model.changed()
            }
        } message: {
            Text(t("Все слова снова станут новыми, избранное очистится."))
        }
        .alert(articlesTitle,
               isPresented: Binding(get: { confirmArticles != nil }, set: { if !$0 { confirmArticles = nil } })) {
            Button(t("Отмена"), role: .cancel) { confirmArticles = nil }
            Button(t("Показывать")) {
                if let pos = confirmArticles { model.repo.showArticlesAgain(pos) }
                confirmArticles = nil
                model.changed()
            }
        } message: {
            Text(t("Скрытые кнопкой «Не показывать» станут новыми и снова будут приходить на карточках."))
        }
    }

    @ViewBuilder private var rootContent: some View {
        let deck = model.deck
        let prefs = model.prefs
        progressCard
        Panel { section(.progress) }.padding(.top, 6)
        // First, so that the help is found before the settings it explains.
        Panel(anchor: "settings.help") {
            navRow(t("Как пользоваться"), t("Все неочевидные приёмы"), id: "help") { router.go(.help) }
            Line()
            // The tours wait again; the card tour starts on the card.
            navRow(t("Показать туры заново"), nil, id: "settings:tours") {
                TourEngine.shared.showAgain()
                router.path.removeAll()
            }
        }
        .padding(.top, 14)
        Group {
            GroupTitle(text: t("Язык"))
            Panel {
                let targets = Decks.targets
                let natives = Decks.natives(deck.target)
                // The three fields are of one width.
                let widths = (targets + natives).map(Decks.name) + Decks.uiLangs.map(Decks.uiName)
                menuChoice(t("Учу"), targets.map(Decks.name), widths, targets.firstIndex(of: deck.target) ?? 0) { i in
                    model.switchDeck(model.repo.store.pickLearned(targets[i]).id)
                }
                Line()
                menuChoice(t("Перевод на"), natives.map(Decks.name), widths, natives.firstIndex(of: deck.native) ?? 0) { i in
                    model.switchDeck(Decks.pick(deck.target, natives[i]).id)
                }
                Line()
                menuChoice(t("Язык интерфейса"), Decks.uiLangs.map(Decks.uiName), widths,
                           Decks.uiLangs.firstIndex(of: prefs.uiLang) ?? 0) { i in model.set { $0.uiLang = Decks.uiLangs[i] } }
            }
        }
        Group {
            GroupTitle(text: t("Учёба"))
            Panel {
                navRow(t("Мои колоды"), nil, id: "myDecks") { DeckImportEntrance.show() }
                Line()
                navRow(t("Что учим"), studySummary) { router.go(.categories) }
                Line()
                section(.learning).tourAnchor("settings.activeSize")
            }
        }
        Panel { section(.lock).tourAnchor("settings.lock") }
        Group {
            GroupTitle(text: t("Оформление"))
            Panel {
                section(.themes, themeTitle(chosenTheme))
                Line()
                if deck.hasSerbian {
                    choice(t("Алфавит"), [t("Кириллица"), "Latinica"], prefs.latinFirst ? 1 : 0) { i in model.set { $0.latinFirst = i == 1 } }
                    Line()
                }
                if deck.target == "sr" {
                    toggle(t("Подпись другим алфавитом"), nil, prefs.showBothScripts) { v in model.set { $0.showBothScripts = v } }
                    Line()
                    choice(t("Ударения"), deck.accentSamples, prefs.accentMode) { i in model.set { $0.accentMode = i } }
                        .tourAnchor("settings.accents", label: deck.accentSamples.first)
                    if prefs.accentMode == 0 {
                        Line()
                        toggle(t("Пояснять ударения по тапу на слово"), nil, prefs.accentKey) { v in model.set { $0.accentKey = v } }
                            .tourAnchor("settings.accentKey")
                    }
                } else {
                    // One kind of mark only: "with" is mode 1, "without" is mode 2.
                    choice(t("Ударения"), deck.accentSamples, prefs.accentMode == 2 ? 1 : 0) { i in model.set { $0.accentMode = i + 1 } }
                }
            }
        }
        Group {
            GroupTitle(text: t("Звук"))
            Panel {
                toggle(t("Произносить слово сразу"), nil, prefs.autoSpeak) { v in model.set { $0.autoSpeak = v } }
                Line()
                navRow(t("Голос"), model.speech.voiceName.map { t("%s · нажмите, чтобы послушать", $0.prefix(1).uppercased() + String($0.dropFirst())) }
                    ?? deck.noVoice) { model.speech.speak(deck.voiceSample) }
            }
        }
        Panel {
            section(.data)
            Line()
            let waiting = model.telemetry.state.queue.count
            navRow(t("Написать разработчику"), waiting > 0 ? t("Ждут отправки: %d", waiting) : t("Идея, ошибка или вопрос")) { writing = true }
            Line()
            section(.feedback)
            Line()
            navRow(t("Поделиться"), nil) { router.go(.shareApp) }
            Line()
            section(.about)
        }
        if let toast = model.sentToast { SentToast(text: toast).padding(.top, 10) }
    }

    @ViewBuilder private var learningContent: some View {
        let p = model.palette
        let prefs = model.prefs
        Panel {
            choice(t("Карточки"), [t("Обучение"), t("Перевод"), t("Слово")], prefs.cardMode) { i in model.set { $0.cardMode = i } }
            Text(modeText).font(.ui(13)).foregroundStyle(p.secondary).padding(.horizontal, 18).padding(.bottom, 12)
            Line()
            answering
            Line()
            choice(t("Слов в работе одновременно"), sizes.map(String.init), max(0, sizes.firstIndex(of: prefs.activeSize) ?? 0)) { i in
                model.set { $0.activeSize = sizes[i] }
            }
            Line()
            toggle(t("Кнопки «Не знаю / Знаю»"), nil, prefs.useMarks) { v in model.set { $0.useMarks = v } }
            Line()
            toggle(t("Проверять выученные слова"), t("Через неделю, потом всё реже, до раза в год; забытые слова\u{00A0}— чаще"), prefs.reviewKnown) { v in
                model.set { $0.reviewKnown = v }
            }
            Line()
            fontSize.layoutRow("wordSize")
        }
    }

    @ViewBuilder private var lockContent: some View {
        let p = model.palette
        let prefs = model.prefs
        if lockGuide {
            Text(t("Сделайте шаги ниже — и карточка будет на экране блокировки."))
                .font(.ui(14)).foregroundStyle(p.text)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(14).background(RoundedRectangle(cornerRadius: 16).fill(p.highlight))
                .padding(.horizontal, 14).padding(.bottom, 8)
                .accessibilityIdentifier("lockGuide")
        }
        Panel {
            choice(t("Карточка на экране блокировки"), [t("Виджеты"), t("Обои")], prefs.lockMode) { i in model.set { $0.lockMode = i } }
            LockSetup(mode: prefs.lockMode).padding(.horizontal, 18).padding(.bottom, 14)
        }
        .overlay(RoundedRectangle(cornerRadius: 20).stroke(lockGuide ? p.accent : .clear, lineWidth: 2).padding(.horizontal, 14))
    }

    @ViewBuilder private var dataContent: some View {
        Panel {
            LibraryBackupActions().environmentObject(model)
            Line()
            ForEach([("compare", t("Снова показывать разборы")), ("note", t("Снова показывать заметки"))], id: \.0) { pos, title in
                let hidden = model.repo.hiddenArticles(pos)
                navRow(title, hidden > 0 ? t("Скрыто: %d", hidden) : t("Скрытых нет")) { if hidden > 0 { confirmArticles = pos } }
                Line()
            }
            Button { confirmReset = true } label: {
                Text(t("Сбросить прогресс")).font(.ui(16)).foregroundStyle(markDontKnow)
                    .frame(maxWidth: .infinity, alignment: .leading).padding(.horizontal, 18).padding(.vertical, 15)
            }
            .layoutRow(t("Сбросить прогресс"))
            if let message {
                Text(message).font(.ui(14)).foregroundStyle(model.palette.secondary).padding(.horizontal, 18).padding(.bottom, 12)
                    .accessibilityIdentifier("dataMessage")
            }
        }
    }

    @ViewBuilder private var feedbackContent: some View {
        Panel {
            toggle(t("Анонимная статистика"), t("Раз в день: сколько карточек показано и ответов дано, сколько слов выучено, разделы и настройки"),
                   model.telemetry.state.enabled) { v in model.setStatsEnabled(v) }
            Line()
            navRow(t("Что отправляется"), model.telemetry.state.last.map { t("Последний раз: %s", $0.day) } ?? t("Ещё ничего не отправлялось"),
                   id: "whatIsSent") {
                whatSent = true
            }
            Line()
            navRow(t("Помочь автору"), t("Поставить звезду на GitHub"), id: "helpTheAuthor") { helping = true }
        }
    }

    @ViewBuilder private var aboutContent: some View {
        Panel {
            about
            if model.deck.target == "sr" {
                Line()
                navRow(t("Куда пойти учиться?"), t("Школы сербского языка")) { router.go(.schools) }
            }
        }
    }

    private func section(_ target: SettingsPage, _ summary: String? = nil) -> some View {
        navRow(t(target.rawValue), summary, id: "section-\(target)") { router.go(.settingsPage(target)) }
    }

    private var chosenTheme: Int {
        if let winter = model.prefs.winterTheme, let i = WinterTheme.allCases.firstIndex(of: winter) {
            return 1 + palettes.count + i
        }
        return model.prefs.currentThemeMode == "auto" ? 0 : 1 + (palettes.indices.contains(model.prefs.theme) ? model.prefs.theme : 2)
    }

    private func themeTitle(_ index: Int) -> String {
        if index == 0 { return t("Авто") }
        if index <= palettes.count { return palettes[index - 1].name }
        return t(WinterTheme.allCases[index - palettes.count - 1].title)
    }

    private func pickTheme(_ mode: String, _ palette: Int) {
        model.set { $0.pickTheme(mode, palette) }
        previewTheme = chosenTheme
        editingTheme = false
    }

    private func themePicker(height: CGFloat) -> some View {
        let count = 1 + palettes.count + WinterTheme.allCases.count
        return Panel {
            TabView(selection: $previewTheme) {
                ForEach(0..<count, id: \.self) { index in
                    let winter = index > palettes.count ? WinterTheme.allCases[index - palettes.count - 1] : nil
                    let palette = winter != nil ? Palette(WinterTheme.palette) : palettes[index == 0 ? (model.systemDark ? 7 : 2) : index - 1]
                    GeometryReader { geometry in
                        let size = geometry.size
                        let artHeight = max(size.height, size.width * Self.artworkAspect)
                        let frame = CGRect(x: 0, y: (size.height - artHeight) * CGFloat(winter?.glassFocus ?? 0) / 100,
                                           width: size.width, height: artHeight)
                        let backdrop = winter.map {
                            WinterBackdrop(theme: $0, frame: frame,
                                          radius: CGFloat(Glass.radius(model.prefs.glassBlur)), dim: model.prefs.glassDim)
                        }
                        ZStack {
                            palette.bg
                            if let winter {
                                Color.clear.overlay(alignment: .topLeading) {
                                    WinterArtwork(theme: winter).frame(width: frame.width, height: frame.height)
                                        .offset(y: frame.minY)
                                }.clipped()
                            }
                            mockCard(palette).frame(height: height / 3).padding(.horizontal, 24)
                        }
                        .environment(\.winterBackdrop, backdrop)
                        .coordinateSpace(name: WinterBackdrop.space)
                    }.tag(index)
                }
            }
            .tabViewStyle(.page(indexDisplayMode: .automatic))
            .frame(height: height)
            .accessibilityIdentifier("themePager")
            .layoutRow("themePager")
            Button {
                if previewTheme > palettes.count {
                    pickTheme(WinterTheme.allCases[previewTheme - palettes.count - 1].rawValue, WinterTheme.fallback)
                } else if previewTheme == 0 {
                    pickTheme("auto", 2)
                } else {
                    pickTheme("palette", previewTheme - 1)
                }
            } label: {
                HStack {
                    Text(themeTitle(previewTheme)).font(.headline).foregroundStyle(model.palette.text)
                    Spacer()
                    Text(t(previewTheme == chosenTheme ? "Выбрано" : "Выбрать")).font(.body.weight(.semibold))
                }.padding(.horizontal, 18).padding(.vertical, 12)
            }
            .disabled(previewTheme == chosenTheme)
            .accessibilityValue("\(previewTheme + 1) / \(count)")
            .accessibilityIdentifier("chooseTheme")
            .layoutRow("chooseTheme")
            if previewTheme == chosenTheme && model.prefs.winterTheme != nil {
                navRow(t("Изменить"), nil, titleFont: .body) { editingTheme.toggle() }
                if editingTheme {
                    glassBlur.layoutRow("glassEditor")
                        .contentShape([.interaction, .accessibility], Rectangle())
                        .onDisappear { glassHold.flush("left editor") }
                }
            }
            themes.layoutRow("palettes")
            winterThemes.layoutRow("winterThemes")
        }
        .onChange(of: previewTheme) { _, page in
            if UIAccessibility.isVoiceOverRunning {
                UIAccessibility.post(notification: .pageScrolled, argument: "\(themeTitle(page)), \(page + 1) / \(count)")
            }
        }
        .onAppear { previewTheme = chosenTheme }
        .onChange(of: chosenTheme) { _, new in
            previewTheme = new
            editingTheme = false
        }
    }

    private var studySummary: String {
        let cats = model.repo.categories
        let what: String = cats.count == 1 ? model.repo.categoryName(cats[0]) : t("Разделов: %d", cats.count)
        return what + " · " + Labels.orders[model.prefs.order]
    }

    private var articlesTitle: String {
        let what: String = confirmArticles == "compare" ? t("разборы похожих слов") : t("заметки")
        return t("Снова показывать %s?", what)
    }

    private var modeText: String {
        switch model.prefs.cardMode {
        case 1: return t("Видно только перевод: вспомните слово и откройте его кнопкой или ответом.")
        case 2: return t("Видно только слово: перевод открывается по нажатию.")
        default:
            return t("Слово учится по шагам: сначала показано целиком, после «Знаю» ") +
                t("надо вспомнить его по переводу, после трёх «Знаю» подряд оно выучено. ") +
                t("«Не знаю» вернёт слово через пять карточек. Удерживайте «Знаю», если слово уже знакомо.")
        }
    }


    private static let weekdays = ["Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье"]
    // How many hard words the screen lists.
    private static let hardShown = 20

    // Rows of numbers in words, the counterpart of SettingsProgress in SettingsScreen.kt.
    @ViewBuilder private var progressContent: some View {
        let s = model.repo.progressStats()
        let days = model.repo.progressDays()
        let shown = s.hard.prefix(Self.hardShown).compactMap { hard in model.repo.word(hard.key).map { ($0, hard.lapses) } }
        Group {
            GroupTitle(text: Decks.name(model.deck.target))
            Panel {
                numberRow(t("Выучено"), "\(s.known)")
                Line()
                numberRow(t("Из них знаю прочно"), "\(s.strong)", t("Проверяются раз в три недели или реже"))
                Line()
                numberRow(t("В работе"), "\(s.working)")
                Line()
                numberRow(t("Ещё не начато"), "\(s.fresh)")
            }
            GroupTitle(text: t("Выучено по дням"))
            learnedPanel(days, dated: s.known - s.undated, undated: s.undated)
            GroupTitle(text: t("Дни с карточками"))
            daysPanel(days)
        }
        Group {
            GroupTitle(text: t("Проверки"))
            Panel {
                if let r = s.reviews {
                    numberRow(t("Ждут сейчас"), "\(r.now)")
                    ForEach(r.days.indices, id: \.self) { i in
                        Line()
                        if i == 0 {
                            numberRow(t("Ещё сегодня"), "\(r.days[i])")
                        } else if i == 1 {
                            numberRow(t("Завтра"), "\(r.days[i])")
                        } else {
                            numberRow(t(Self.weekdays[(s.weekday + i) % 7]), "\(r.days[i])", row: "day \(i)")
                        }
                    }
                    Line()
                    numberRow(t("Всего за 30 дней"), t("не меньше %d", r.month))
                    note(t("Считаются выученные слова выбранных разделов. Новые и забытые слова добавят проверок."))
                } else {
                    note(t("Проверка выученных слов выключена в «Карточки и обучение».")).padding(.top, 12)
                }
            }
        }
        Group {
            GroupTitle(text: t("Трудные слова"))
            Panel {
                ForEach(shown.indices, id: \.self) { i in
                    let (w, lapses) = shown[i]
                    if i > 0 { Line() }
                    navRow(model.prefs.primary(w.cyr), (w.meanings.prefix(1).map { model.prefs.native($0) } + [t("не вспомнили: %d", lapses)])
                        .joined(separator: " · "), id: "hard:" + w.key) { router.go(.detail(w.key)) }
                }
                if shown.isEmpty {
                    note(t("Здесь появятся слова, которые вы не вспомнили на проверке три раза или больше.")).padding(.top, 12)
                } else if s.hard.count > shown.count {
                    note(t("Показано %d из %d", shown.count, s.hard.count))
                }
            }
        }
    }

    // dated: the known words whose day is known.
    private func learnedPanel(_ days: StudyDays, dated: Int, undated: Int) -> some View {
        let p = model.palette
        let counts = days.learned[period]
        let total = counts.reduce(0, +)
        return Panel {
            VStack(alignment: .leading, spacing: 8) {
                Picker(t("За какое время"), selection: $period) {
                    Text(t("7 дней")).tag(0)
                    Text(t("30 дней")).tag(1)
                    Text(t("12 месяцев")).tag(2)
                }
                .pickerStyle(.segmented)
                .accessibilityIdentifier("period")
                HStack(alignment: .lastTextBaseline) {
                    Text("\(total)").font(.serif(40, .semibold)).foregroundStyle(p.word)
                    Text(t("выучено за это время")).font(.ui(15)).foregroundStyle(p.secondary)
                }
                .padding(.top, 6)
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("learnedTotal")
                LearnedBars(counts: counts, months: period == StudyDays.periods.count - 1, today: days.today)
            }
            .padding(.horizontal, 18).padding(.vertical, 12)
            .layoutRow("Выучено по дням")
            Line()
            numberRow(t("Раньше"), "\(dated - total)")
            if undated > 0 {
                Line()
                numberRow(t("Дата неизвестна"), "\(undated)", t("Выучены до того, как приложение стало запоминать день"))
            }
        }
    }

    private func daysPanel(_ days: StudyDays) -> some View {
        let today = days.weeks.contains { $0.on && $0.number == days.today }
        return Panel {
            if days.row > 0 {
                numberRow(t("Дней подряд"), days.rowAtLeast ? t("не меньше %d", days.row) : "\(days.row)", today ? nil : t("По вчерашний день"))
                Line()
            } else if let last = days.last {
                numberRow(t("Последний день с карточками"), DayNames.named(last, "dMMMM", model.locale))
                Line()
            }
            DayWeeks(weeks: days.weeks, today: days.today)
                .frame(maxWidth: .infinity)
                .padding(.horizontal, 18).padding(.vertical, 12)
                .layoutRow("Дни с карточками")
            if days.weeksAtLeast {
                note(t("Карточка помнит только последний показ, поэтому дней с карточками могло быть больше."))
            }
        }
    }

    // A number with its name, which VoiceOver reads together.
    private func numberRow(_ title: String, _ value: String, _ summary: String? = nil, row: String? = nil) -> some View {
        let p = model.palette
        return HStack {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.ui(16)).foregroundStyle(p.text)
                if let summary { Text(summary).font(.ui(13)).foregroundStyle(p.secondary) }
            }
            .multilineTextAlignment(.leading)
            Spacer()
            Text(value).font(.ui(16)).foregroundStyle(p.secondary)
        }
        .padding(.horizontal, 18).padding(.vertical, 13)
        .accessibilityElement(children: .combine)
        .layoutRow(row ?? title)
    }

    private func note(_ text: String) -> some View {
        Text(text).font(.ui(13)).foregroundStyle(model.palette.secondary)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 18).padding(.bottom, 12)
    }

    private var progressCard: some View {
        let p = model.palette
        let stats = model.repo.progressStats()
        let known = stats.known
        let all = known + stats.working + stats.fresh
        return VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .lastTextBaseline) {
                Text("\(known)").font(.serif(40, .semibold)).foregroundStyle(p.word).accessibilityIdentifier("knownCount")
                Text(t("из %d слов знаю", all)).font(.ui(15)).foregroundStyle(p.secondary)
            }
            ProgressView(value: all > 0 ? Double(known) / Double(all) : 0).tint(p.known)
            HStack(spacing: 16) {
                Label("\(stats.unknown) " + t("не знаю"), systemImage: "circle.fill").labelStyle(DotLabel(color: markDontKnow))
                Label("\(model.repo.todayCount) " + t("сегодня"), systemImage: "circle.fill").labelStyle(DotLabel(color: p.accent))
            }
            .font(.ui(13)).foregroundStyle(p.secondary)
        }
        .padding(18)
        .background(RoundedRectangle(cornerRadius: 20).fill(p.card))
        .padding(.horizontal, 14).padding(.top, 8)
    }

    // Авто first, showing its two palettes side by side, then the palettes.
    private var themes: some View {
        let mode = model.prefs.currentThemeMode
        return VStack(alignment: .leading, spacing: 10) {
            SideScroll(id: "themes") {
                HStack(spacing: 12) {
                    themeButton(t("Авто"), mode == "auto", [palettes[2].bg, palettes[7].bg], [palettes[2].accent, palettes[7].accent], id: "auto") {
                        previewTheme = 0
                    }
                    ForEach(palettes.indices, id: \.self) { i in
                        let pal = palettes[i]
                        themeButton(pal.name, model.prefs.winterTheme == nil && mode != "auto" && model.prefs.theme == i, [pal.bg], [pal.accent],
                                    id: pal.name) {
                            previewTheme = i + 1
                        }
                    }
                }
                .padding(.horizontal, 14)
            }
        }
        .padding(.vertical, 12)
    }

    private var winterThemes: some View {
        let p = model.palette
        return VStack(alignment: .leading, spacing: 10) {
            Text(t("Зимняя ночь")).font(.body).foregroundStyle(p.text).padding(.horizontal, 18)
            SideScroll(id: "winterThemes") {
                // At the top: a title of two lines makes its tile taller than the others.
                HStack(alignment: .top, spacing: 12) {
                    ForEach(WinterTheme.allCases, id: \.rawValue) { theme in
                        let on = model.prefs.winterTheme == theme
                        let shape = RoundedRectangle(cornerRadius: 8)
                        Button {
                            if let index = WinterTheme.allCases.firstIndex(of: theme) { previewTheme = 1 + palettes.count + index }
                        } label: {
                            // The tile shows a corner of the picture (WinterArtwork); a title of
                            // two words takes two lines, so the tiles stand close.
                            VStack(spacing: 4) {
                                WinterArtwork(theme: theme, preview: true).frame(width: WinterArtwork.tileWidth, height: WinterArtwork.tileHeight)
                                    .background(Color(hex: WinterTheme.palette.bg)).clipShape(shape)
                                    .overlay(shape.stroke(on ? p.accent : p.divider, lineWidth: on ? 2 : 1))
                                Text(twoLines(t(theme.title))).font(.caption).foregroundStyle(on ? p.accent : p.secondary)
                                    .fixedSize()
                                    .multilineTextAlignment(.center)
                            }
                        }
                        .accessibilityLabel(t(theme.title))
                        .accessibilityIdentifier("theme-\(theme.rawValue)")
                        .accessibilityAddTraits(on ? .isSelected : [])
                    }
                }
                .padding(.horizontal, 14)
            }
        }
        .padding(.vertical, 12)
    }

    // The first space of a title made a line break.
    private func twoLines(_ title: String) -> String {
        guard let space = title.range(of: " ") else { return title }
        return title.replacingCharacters(in: space, with: "\n")
    }

    private func themeButton(_ name: String, _ on: Bool, _ bg: [Color], _ accent: [Color], id: String, action: @escaping () -> Void) -> some View {
        let p = model.palette
        return Button(action: action) {
            VStack(spacing: 4) {
                Halves(colors: bg).frame(width: 52, height: 52).clipShape(Circle())
                    .overlay(Halves(colors: accent).frame(width: 26, height: 26).clipShape(Circle()))
                    .overlay(Circle().stroke(on ? p.accent : p.divider, lineWidth: on ? 3 : 1))
                Text(name).font(.caption).foregroundStyle(on ? p.accent : p.secondary).fixedSize()
            }
        }
        .accessibilityIdentifier("theme-\(id)")
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    // "Матовость стекла" and "Затемнение карточки": a small card over the picture of the chosen
    // theme, frosted and shaded by the two sliders at once and by the same surfaces as the real
    // card; the real card takes the values too.
    private var glassBlur: some View {
        let blur = glassDraft?.id == "glassBlur" ? glassDraft!.value : Glass.clamp(model.prefs.glassBlur)
        let dim = glassDraft?.id == "glassDim" ? glassDraft!.value : Glass.clampDim(model.prefs.glassDim)
        return VStack(alignment: .leading, spacing: 10) {
            if let theme = model.prefs.winterTheme { glassPreview(theme, blur, dim) }
            glassSlider(t("Матовость стекла"), blur, Double(Glass.min)...Double(Glass.max), id: "glassBlur") { v in
                model.set { $0.glassBlur = v }
            }
            glassSlider(t("Затемнение карточки"), dim, Double(Glass.minDim)...Double(Glass.maxDim), id: "glassDim") { v in
                model.set { $0.glassDim = v }
            }
        }
        .padding(.horizontal, 18).padding(.vertical, 12)
    }

    // A title with the value, and a smooth slider under it.
    private func glassSlider(_ title: String, _ value: Int, _ range: ClosedRange<Double>, id: String, set: @escaping (Int) -> Void) -> some View {
        let p = model.palette
        return VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(title).font(.body).foregroundStyle(p.text)
                Spacer()
                Text("\(value)%").font(.body).foregroundStyle(p.secondary)
            }
            // VoiceOver moves the slider with no drag: then the value is set at once. After a drag
            // the newest iOS may leave the slider held, and a step of VoiceOver is then a draft set
            // once the slider rests.
            Slider(value: Binding(get: { Double(value) }, set: { v in
                let v = Int(v.rounded())
                if glassHold.id == id {
                    glassDraft = (id, v)
                    glassHold.step(v)
                } else {
                    set(v)
                }
            }), in: range, step: 1) { editing in
                if editing {
                    glassHold.hold(id) { v in
                        glassDraft = nil
                        set(v)
                    }
                } else {
                    glassHold.release(id)
                }
            }
                .tint(p.accent)
                .accessibilityLabel(title)
                .accessibilityIdentifier(id)
        }
    }

    // The pictures are drawn for a phone screen of these proportions.
    private static let artworkAspect: CGFloat = 2340.0 / 1080.0
    private static let previewHeight: CGFloat = 150
    private static let previewZoom: CGFloat = 1.6

    // The preview shows the picture previewZoom times as wide as its box and in its own
    // proportions, its right side at the height where the theme draws its subject
    // (WinterTheme.glassFocus), so the mock card lies over something to blur. The frosted glass
    // of the card draws the same part of the picture: the backdrop is where the picture lies.
    private func glassPreview(_ theme: WinterTheme, _ value: Int, _ dim: Int) -> some View {
        let p = model.palette
        let radius = CGFloat(Glass.radius(value))
        let height = Self.previewHeight
        return GeometryReader { g in
            let w = g.size.width * Self.previewZoom
            let h = w * Self.artworkAspect
            let picture = CGRect(x: g.size.width - w, y: (height - h) * CGFloat(theme.glassFocus) / 100, width: w, height: h)
            mockCard(p)
                // Preserve room for the single-line word and capsule on compact screens.
                .padding(.horizontal, min(36, max(0, (g.size.width - 300) / 2)))
                .padding(.vertical, 36)
                .frame(width: g.size.width, height: height)
                .background(alignment: .topLeading) {
                    WinterArtwork(theme: theme)
                        .frame(width: picture.width, height: picture.height)
                        .offset(x: picture.minX, y: picture.minY)
                }
                .environment(\.winterBackdrop, WinterBackdrop(theme: theme, frame: picture, radius: radius, dim: dim))
                .coordinateSpace(name: WinterBackdrop.space)
        }
        .frame(height: height)
        .clipShape(RoundedRectangle(cornerRadius: 16))
        // One element for the tests, the size of the box: its value is the frosting and the
        // shading the preview shows, "50/50". An element made of the preview itself would span
        // the whole picture, which reaches far beyond the box.
        .accessibilityHidden(!Self.compactSampleTest)
        .overlay {
            Color.clear
                .accessibilityElement()
                .accessibilityIdentifier("glassPreview")
                .accessibilityValue("\(value)/\(dim)")
        }
    }

    // The mock card of the preview: a word and the button of a card on the glass of the card, the
    // word and the label of the button on one baseline.
    private func mockCard(_ p: Palette) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 12) {
            Text(verbatim: "пријатељи").font(.serif(24)).foregroundStyle(p.word).lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .accessibilityIdentifier("previewWord")
                .frame(maxWidth: .infinity, alignment: .leading)
            Text(t("Не знаю")).font(.ui(14)).foregroundStyle(p.word).lineLimit(1)
                .fixedSize(horizontal: true, vertical: false)
                .accessibilityIdentifier("previewAnswer")
                .padding(.horizontal, 12).padding(.vertical, 6)
                .background(Capsule().fill(p.bg.opacity(0.6)))
                .overlay(Capsule().stroke(p.secondary.opacity(0.5), lineWidth: 1))
        }
        .padding(.horizontal, 16)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(p.surface(RoundedRectangle(cornerRadius: 14), large: true))
    }

    private var fontSize: some View {
        let p = model.palette
        let range: ClosedRange<Double> = Double(FontSize.min)...Double(FontSize.max)
        return VStack(alignment: .leading) {
            HStack(alignment: .lastTextBaseline) {
                Text(t("Размер шрифта: %d", model.prefs.wordSize)).font(.ui(16)).foregroundStyle(p.text)
                Spacer()
                Text(model.deck.sample).font(.serif(CGFloat(model.prefs.wordSize) * 0.6)).foregroundStyle(p.word)
            }
            Slider(value: Binding(get: { Double(model.prefs.wordSize) }, set: { v in model.set { $0.wordSize = Int(v) } }), in: range, step: 1)
                .tint(p.accent)
                .accessibilityIdentifier("wordSize")
        }
        .padding(.horizontal, 18).padding(.vertical, 12)
    }

    private var about: some View {
        let p = model.palette
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""
        return VStack(alignment: .leading, spacing: 4) {
            (Text("НЕ").foregroundColor(p.titleRed) + Text("РОДНАЯ РЕЧЬ").foregroundColor(p.word)).font(.display(26)).padding(.bottom, 6)
            Text(t("Версия %s", version) + " · iPhone")
            Text(t("Автор: Константин Хоренко"))
            Link(t("Лицензии и источники"), destination: URL(string: Telemetry.licenses)!)
                .foregroundStyle(p.accent).padding(.top, 8)
                .layoutRow(t("Лицензии и источники"))
        }
        .font(.ui(14)).foregroundStyle(p.secondary)
        .padding(18).frame(maxWidth: .infinity, alignment: .leading)
    }

    // UI tests find a row by its title, or by an id that stays the same in every interface language.
    private func navRow(_ title: String, _ summary: String?, id: String? = nil, titleFont: Font = .ui(16), action: @escaping () -> Void) -> some View {
        let p = model.palette
        return Button(action: action) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(titleFont).foregroundStyle(p.text)
                    if let summary { Text(summary).font(.ui(13)).foregroundStyle(p.secondary) }
                }
                .multilineTextAlignment(.leading)
                Spacer()
                Image(systemName: "chevron.right").font(.ui(14)).foregroundStyle(p.faint)
            }
            .padding(.horizontal, 18).padding(.vertical, 13)
            .contentShape(Rectangle())
        }
        .accessibilityIdentifier(id ?? title)
        .layoutRow(title)
    }

    private func toggle(_ title: String, _ summary: String?, _ on: Bool, _ set: @escaping (Bool) -> Void) -> some View {
        let p = model.palette
        return Toggle(isOn: Binding(get: { on }, set: set)) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.ui(16)).foregroundStyle(p.text)
                if let summary { Text(summary).font(.ui(13)).foregroundStyle(p.secondary) }
            }
        }
        .tint(p.buttonFill)
        .padding(.horizontal, 18).padding(.vertical, 10)
        .accessibilityIdentifier(title)
        .layoutRow(title)
    }

    // A menu rather than segments: a list of languages does not fit across a phone.
    private func menuChoice(_ title: String, _ options: [String], _ widths: [String], _ selected: Int, _ onSelect: @escaping (Int) -> Void) -> some View {
        MenuChoice(title: title, options: options, widths: widths, selected: selected, onSelect: onSelect)
            .padding(.leading, 18).padding(.trailing, 12).padding(.vertical, 6)
            .layoutRow(title)
    }

    // «Как отвечать»: what asks for the hidden word, each on or off by itself. The names take two lines
    // on a phone, which a segmented control has no room for.
    private var answering: some View {
        let p = model.palette
        let title = t("Как отвечать")
        let plates: [(way: AnswerWays.Way, name: String, note: String)] = [
            (.buttons, t("Кнопками"), t("Вспомните слово и откройте его кнопкой.")),
            (.tiles, t("Буквами на экране"), t("Соберите слово из букв и слогов: среди них есть лишние.")),
            (.snake, t("Змейкой из букв"), t("Проведите по буквам слова: следующая всегда рядом, сбоку, сверху или снизу.")),
            (.typing, t("С клавиатуры"), t("Напишите слово в поле."))]
        let ways = AnswerWays.chosen(model.prefs.answerWays)
        let note = model.prefs.cardMode == 2 ? t("В режиме «Слово» вводить нечего")
            : ways.count > 1 ? t("Карточки берут эти способы по очереди. Если способ не подходит слову, оно берёт следующий.")
            : plates.first { $0.way == ways[0] }?.note ?? ""
        func plate(_ i: Int) -> some View {
            let (way, name, _) = plates[i], on = ways.contains(way)
            return Button { model.set { $0.answerWays = AnswerWays.tapped($0.answerWays, way) } } label: {
                HStack(spacing: 5) {
                    if on { Image(systemName: "checkmark").font(.system(size: 11, weight: .bold)).accessibilityHidden(true) }
                    Text(name).font(.ui(14, on ? .semibold : .regular)).multilineTextAlignment(.center)
                }
                .foregroundStyle(on ? p.accent : p.secondary)
                .padding(.horizontal, 6).padding(.vertical, 8)
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(RoundedRectangle(cornerRadius: 14).fill(on ? p.card : .clear))
                .contentShape(Rectangle())
            }
            .buttonStyle(TileStyle())
            // One way stays on.
            .disabled(on && ways.count == 1)
            .accessibilityLabel(name)
            .accessibilityAddTraits(on ? .isSelected : [])
        }
        return VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.ui(16)).foregroundStyle(p.text)
            Grid(horizontalSpacing: 3, verticalSpacing: 3) {
                GridRow { plate(0); plate(1) }
                GridRow { plate(2); plate(3) }
            }
            .fixedSize(horizontal: false, vertical: true)
            .padding(3).background(RoundedRectangle(cornerRadius: 17).fill(p.panel))
            Text(note).font(.ui(13)).foregroundStyle(p.secondary)
        }
        .padding(.horizontal, 18).padding(.vertical, 12)
        .layoutRow(title)
    }

    private func choice(_ title: String, _ options: [String], _ selected: Int, _ onSelect: @escaping (Int) -> Void) -> some View {
        let p = model.palette
        return VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.ui(16)).foregroundStyle(p.text)
            // The UI tests see the choice passed on next to the touches (TouchLog).
            Picker(title, selection: Binding(get: { selected }, set: { i in
                TouchLog.note("picked \(title) \(i)")
                onSelect(i)
            })) {
                ForEach(options.indices, id: \.self) { i in Text(options[i]).tag(i) }
            }
            .pickerStyle(.segmented)
            .accessibilityIdentifier(title)
        }
        .padding(.horizontal, 18).padding(.vertical, 12)
        .layoutRow(title)
    }
}

struct Halves: View {
    let colors: [Color]
    var body: some View {
        HStack(spacing: 0) { ForEach(colors.indices, id: \.self) { colors[$0] } }
    }
}

struct DotLabel: LabelStyle {
    let color: Color
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 6) {
            Circle().fill(color).frame(width: 8, height: 8)
            configuration.title
        }
    }
}
