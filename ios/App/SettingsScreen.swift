import ReciCore
import SwiftUI
import UniformTypeIdentifiers

struct ProgressFile: FileDocument {
    static var readableContentTypes: [UTType] { [.json] }
    var data: Data

    init(data: Data) { self.data = data }

    init(configuration: ReadConfiguration) throws {
        data = configuration.file.regularFileContents ?? Data()
    }

    func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper { FileWrapper(regularFileWithContents: data) }
}

// The glass slider the finger holds and its last step, which the setting takes when the finger
// lets go. An object, not a @State of its own: a @State read in an update of the views gives
// what it held at the last drawing.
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
        flush("another held")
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

struct SettingsScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.scenePhase) private var phase
    var lockGuide = false
    // The guide scrolls to the lock screen section once, not on the way back from a screen
    // opened from the settings.
    @State private var guided = false
    @State private var exportFile: ProgressFile?
    @State private var exporting = false
    @State private var importing = false
    @State private var message: String?
    // The glass slider under the finger and its value, shown by the slider and the preview at once
    // and set when the finger lets go. Setting it at every step redraws the whole app.
    @State private var glassDraft: (id: String, value: Int)?
    @State private var glassHold = GlassHold()
    @State private var confirmReset = false
    @State private var confirmArticles: String?
    @State private var writing = false
    @State private var whatSent = false
    @State private var helping = false
    // The screen of sharing the app opens once the sheet of helping the author is gone: a push
    // under a sheet that is going away may be lost.
    @State private var sharing = false

    private var helpSheet: some View {
        HelpSheet {
            sharing = true
            helping = false
        }
        .environmentObject(model)
    }

    private func helpClosed() {
        guard sharing else { return }
        sharing = false
        router.go(.shareApp)
    }

    private let sizes = [10, 15, 20, 30]
    // The values of Prefs.uiLang in the order of the interface language choice.

    var body: some View {
        let p = model.palette
        let prefs = model.prefs
        let deck = model.deck
        VStack(spacing: 0) {
            Header(title: t("Настройки"))
            ScrollViewReader { scroll in
                ScrollView {
                    VStack(spacing: 0) {
                        progressCard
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
                                menuChoice(t("Учу"), targets.map(Decks.name), targets.firstIndex(of: deck.target) ?? 0) { i in
                                    model.switchDeck(Decks.pick(targets[i], deck.native).id)
                                }
                                Line()
                                menuChoice(t("Перевод на"), natives.map(Decks.name), natives.firstIndex(of: deck.native) ?? 0) { i in
                                    model.switchDeck(Decks.pick(deck.target, natives[i]).id)
                                }
                                Line()
                                menuChoice(t("Язык интерфейса"), Decks.uiLangs.map(Decks.uiName),
                                           Decks.uiLangs.firstIndex(of: prefs.uiLang) ?? 0) { i in model.set { $0.uiLang = Decks.uiLangs[i] } }
                            }
                        }
                        Group {
                            GroupTitle(text: t("Учёба"))
                            Panel {
                                navRow(t("Что учим"), studySummary) { router.go(.categories) }
                                Line()
                                choice(t("Карточки"), [t("Обучение"), t("Перевод"), t("Слово")], prefs.cardMode) { i in model.set { $0.cardMode = i } }
                                Text(modeText).font(.ui(13)).foregroundStyle(p.secondary).padding(.horizontal, 18).padding(.bottom, 12)
                                Line()
                                choice(t("Слов в работе одновременно"), sizes.map(String.init), max(0, sizes.firstIndex(of: prefs.activeSize) ?? 0)) { i in
                                    model.set { $0.activeSize = sizes[i] }
                                }
                                .tourAnchor("settings.activeSize")
                                Line()
                                toggle(t("Кнопки «Не знаю / Знаю»"), nil, prefs.useMarks) { v in model.set { $0.useMarks = v } }
                                Line()
                                toggle(t("Проверять выученные слова"), t("Через неделю, потом всё реже, до раза в год; забытые слова\u{00A0}— чаще"), prefs.reviewKnown) { v in
                                    model.set { $0.reviewKnown = v }
                                }
                                if deck.target == "sr" {
                                    Line()
                                    navRow(t("Куда пойти учиться?"), t("Школы сербского языка")) { router.go(.schools) }
                                }
                            }
                        }
                        Group {
                            GroupTitle(text: t("Экран блокировки")).id("lock")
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
                                    .tourAnchor("settings.lock")
                                LockSetup(mode: prefs.lockMode).padding(.horizontal, 18).padding(.bottom, 14)
                            }
                            .overlay(RoundedRectangle(cornerRadius: 20).stroke(lockGuide ? p.accent : .clear, lineWidth: 2).padding(.horizontal, 14))
                        }
                        Group {
                            GroupTitle(text: t("Оформление"))
                            Panel {
                                themes
                                Line()
                                winterThemes
                                Line()
                                if model.prefs.winterTheme != nil {
                                    glassBlur
                                    Line()
                                }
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
                                Line()
                                toggle(t("Сезонное оформление"), t("Зимой значок приложения зимний, а если вы не выбирали тему — еловая ветка"), prefs.seasonal) { v in
                                    model.set { $0.seasonal = v }
                                    SeasonDay.showIcon(model.season)
                                }
                                Line()
                                fontSize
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
                        Group {
                            GroupTitle(text: t("Данные"))
                            Panel {
                                navRow(t("Сохранить прогресс в файл"), t("Чтобы перенести его на другое устройство")) {
                                    if let data = try? Backup.export(model.repo) {
                                        exportFile = ProgressFile(data: data)
                                        exporting = true
                                    }
                                }
                                Line()
                                navRow(t("Загрузить прогресс из файла"), t("Заменит прогресс на этом устройстве")) { importing = true }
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
                                if let message {
                                    Text(message).font(.ui(14)).foregroundStyle(p.secondary).padding(.horizontal, 18).padding(.bottom, 12)
                                        .accessibilityIdentifier("dataMessage")
                                }
                            }
                        }
                        Group {
                            GroupTitle(text: t("Обратная связь"))
                            Panel {
                                let waiting = model.telemetry.state.queue.count
                                navRow(t("Написать разработчику"), waiting > 0 ? t("Ждут отправки: %d", waiting) : t("Идея, ошибка или вопрос")) { writing = true }
                                Line()
                                toggle(t("Анонимная статистика"), t("Раз в день: сколько карточек показано и ответов дано, сколько слов выучено, разделы и настройки"),
                                       model.telemetry.state.enabled) { v in model.setStatsEnabled(v) }
                                Line()
                                navRow(t("Что отправляется"), model.telemetry.state.last.map { t("Последний раз: %s", $0.day) } ?? t("Ещё ничего не отправлялось"),
                                       id: "whatIsSent") {
                                    whatSent = true
                                }
                                Line()
                                navRow(t("Помочь автору"), t("Поделиться, поставить звезду"), id: "helpTheAuthor") { helping = true }
                            }
                            if let toast = model.sentToast { SentToast(text: toast).padding(.top, 10) }
                        }
                        Group {
                            GroupTitle(text: t("О приложении"))
                            Panel { about }
                        }
                        Spacer(minLength: 28)
                    }
                }
                .tourScroll()
                .onAppear {
                    guard lockGuide, !guided else { return }
                    guided = true
                    // After the push animation, so that the scroll is not lost.
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { withAnimation { scroll.scrollTo("lock", anchor: .top) } }
                }
            }
        }
        .background(p.bg.ignoresSafeArea())
        .onDisappear { glassHold.flush("left") }
        .onChange(of: phase) { _, now in
            if now != .active { glassHold.flush("app not active") }
        }
        .sheet(isPresented: $writing) { WriteSheet().environmentObject(model) }
        .sheet(isPresented: $whatSent) { WhatSentSheet().environmentObject(model) }
        .sheet(isPresented: $helping, onDismiss: helpClosed) { helpSheet }
        .fileExporter(isPresented: $exporting, document: exportFile, contentType: .json, defaultFilename: "reci-progress-\(today()).json") { _ in }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.json, .data, .plainText]) { result in
            guard case .success(let url) = result else { return }
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            do {
                let n = try Backup.import(Data(contentsOf: url), into: model.repo)
                message = t("Загружен прогресс по %d %s.", n, plural(n, "слову", "словам", "словам"))
            } catch {
                message = t("Это не файл с прогрессом.")
            }
            model.syncShowing()
            model.changed()
        }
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

    private var studySummary: String {
        let cats = model.prefs.categories
        let what: String = cats.count == 1 ? Labels.category(cats[0]) : t("Разделов: %d", cats.count)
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

    private func today() -> String {
        let f = DateFormatter()
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: Date())
    }

    private var progressCard: some View {
        let p = model.palette
        let all = model.repo.words.count
        let known = model.repo.words.filter { model.repo.progress($0).state == Mark.known }.count
        let dontKnow = model.repo.words.filter { [Mark.dontKnow, Mark.unsure].contains(model.repo.progress($0).state) }.count
        return VStack(alignment: .leading, spacing: 8) {
            HStack(alignment: .lastTextBaseline) {
                Text("\(known)").font(.serif(40, .semibold)).foregroundStyle(p.word).accessibilityIdentifier("knownCount")
                Text(t("из %d слов знаю", all)).font(.ui(15)).foregroundStyle(p.secondary)
            }
            ProgressView(value: all > 0 ? Double(known) / Double(all) : 0).tint(p.known)
            HStack(spacing: 16) {
                Label("\(dontKnow) " + t("не знаю"), systemImage: "circle.fill").labelStyle(DotLabel(color: markDontKnow))
                Label("\(model.repo.todayCount) " + t("сегодня"), systemImage: "circle.fill").labelStyle(DotLabel(color: p.accent))
            }
            .font(.ui(13)).foregroundStyle(p.secondary)
        }
        .padding(18)
        .background(RoundedRectangle(cornerRadius: 20).fill(p.card))
        .padding(.horizontal, 14).padding(.top, 8)
    }

    // Авто first, showing its two palettes side by side, the palettes, then Своя, which opens its
    // editor.
    private var themes: some View {
        let p = model.palette
        let mode = model.prefs.currentThemeMode
        let custom = model.prefs.customTheme
        let own = custom.map { Palette($0.palette) } ?? p
        return VStack(alignment: .leading, spacing: 10) {
            Text(t("Тема")).font(.ui(16)).foregroundStyle(p.text).padding(.horizontal, 18)
            SideScroll(id: "themes") {
                HStack(spacing: 12) {
                    themeButton(t("Авто"), mode == "auto", [palettes[2].bg, palettes[7].bg], [palettes[2].accent, palettes[7].accent], id: "auto") {
                        model.set { $0.pickTheme("auto", 2) }
                    }
                    ForEach(palettes.indices, id: \.self) { i in
                        let pal = palettes[i]
                        themeButton(pal.name, model.prefs.winterTheme == nil && mode != "auto" && (mode != "custom" || custom == nil) && model.prefs.theme == i, [pal.bg], [pal.accent],
                                    id: pal.name) {
                            model.set { $0.pickTheme("palette", i) }
                        }
                    }
                    themeButton(t("Своя"), mode == "custom" && custom != nil, [own.bg], [own.accent], id: "custom") { router.go(.theme) }
                }
                .padding(.horizontal, 14)
            }
        }
        .padding(.vertical, 12)
    }

    private var winterThemes: some View {
        let p = model.palette
        return VStack(alignment: .leading, spacing: 10) {
            Text(t("Зимняя ночь")).font(.ui(16)).foregroundStyle(p.text).padding(.horizontal, 18)
            SideScroll(id: "winterThemes") {
                // At the top: a title of two lines makes its tile taller than the others.
                HStack(alignment: .top, spacing: 12) {
                    ForEach(WinterTheme.allCases, id: \.rawValue) { theme in
                        let on = model.prefs.winterTheme == theme
                        let shape = RoundedRectangle(cornerRadius: 8)
                        Button {
                            model.set { $0.pickTheme(theme.rawValue, WinterTheme.fallback) }
                        } label: {
                            // The tile shows a corner of the picture (WinterArtwork); a title of
                            // two words takes two lines, so the tiles stand close.
                            VStack(spacing: 4) {
                                WinterArtwork(theme: theme, preview: true).frame(width: WinterArtwork.tileWidth, height: WinterArtwork.tileHeight)
                                    .background(Color(hex: WinterTheme.palette.bg)).clipShape(shape)
                                    .overlay(shape.stroke(on ? p.accent : p.divider, lineWidth: on ? 2 : 1))
                                Text(twoLines(t(theme.title))).font(.ui(12)).foregroundStyle(on ? p.accent : p.secondary)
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
                Text(name).font(.ui(12)).foregroundStyle(on ? p.accent : p.secondary)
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
                Text(title).font(.ui(16)).foregroundStyle(p.text)
                Spacer()
                Text("\(value)%").font(.ui(16)).foregroundStyle(p.secondary)
            }
            // VoiceOver moves the slider with no drag: then the value is set at once.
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
                .padding(36)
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
        .accessibilityHidden(true)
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
                .frame(maxWidth: .infinity, alignment: .leading)
            Text(t("Не знаю")).font(.ui(14)).foregroundStyle(p.word).lineLimit(1)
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
        }
        .font(.ui(14)).foregroundStyle(p.secondary)
        .padding(18).frame(maxWidth: .infinity, alignment: .leading)
    }

    // UI tests find a row by its title, or by an id that stays the same in every interface language.
    private func navRow(_ title: String, _ summary: String?, id: String? = nil, action: @escaping () -> Void) -> some View {
        let p = model.palette
        return Button(action: action) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.ui(16)).foregroundStyle(p.text)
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
    }

    // A menu rather than segments: a list of languages does not fit across a phone.
    private func menuChoice(_ title: String, _ options: [String], _ selected: Int, _ onSelect: @escaping (Int) -> Void) -> some View {
        let p = model.palette
        return HStack {
            Text(title).font(.ui(16)).foregroundStyle(p.text)
            Spacer()
            Picker(title, selection: Binding(get: { selected }, set: { i in
                TouchLog.note("picked \(title) \(i)")
                onSelect(i)
            })) {
                ForEach(options.indices, id: \.self) { i in Text(options[i]).tag(i) }
            }
            .pickerStyle(.menu)
            .tint(p.accent)
            .accessibilityIdentifier(title)
        }
        .padding(.leading, 18).padding(.trailing, 8).padding(.vertical, 6)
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
    }
}

struct Halves: View {
    let colors: [Color]
    var body: some View {
        HStack(spacing: 0) { ForEach(colors.indices, id: \.self) { colors[$0] } }
    }
}

// Своя тема: the base and four colours from its swatches, seen at once on a sample card, and
// applied only by the button, so that trying colours leaves the app as it was.
struct ThemeEditor: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @State private var custom: CustomTheme?

    var body: some View {
        let p = model.palette
        let start = p.winter ? themePalettes[WinterTheme.fallback] : model.prefs.palette(systemDark: model.systemDark)
        let c = custom ?? model.prefs.customTheme ?? CustomTheme(start)
        let sw = c.offers(kept: model.prefs.customTheme)
        VStack(spacing: 0) {
            Header(title: t("Своя тема"))
            ScrollView {
                VStack(spacing: 0) {
                    preview(c)
                    ForEach(c.warnings, id: \.self) { w in
                        Text(w == "word" ? t("Слово плохо читается на карточке") : t("Акцент плохо виден на карточке"))
                            .font(.ui(14)).foregroundStyle(p.titleRed)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 26).padding(.vertical, 4)
                            .accessibilityIdentifier("warning-\(w)")
                    }
                    Panel {
                        VStack(alignment: .leading, spacing: 8) {
                            Text(t("Основа")).font(.ui(16)).foregroundStyle(p.text)
                            Picker(t("Основа"), selection: Binding(get: { c.dark }, set: { dark in
                                if dark != c.dark { custom = CustomTheme(themePalettes[dark ? 7 : 2]) }
                            })) {
                                Text(t("Светлая")).tag(false)
                                Text(t("Тёмная")).tag(true)
                            }
                            .pickerStyle(.segmented)
                            .accessibilityIdentifier("base")
                        }
                        .padding(.horizontal, 18).padding(.vertical, 12)
                        Line()
                        swatches(t("Фон"), "bg", sw[0], c.bg) { var n = c; n.bg = $0; custom = n }
                        Line()
                        swatches(t("Карточка"), "card", sw[1], c.card) { var n = c; n.card = $0; custom = n }
                        Line()
                        swatches(t("Акцент"), "accent", sw[2], c.accent) { var n = c; n.accent = $0; custom = n }
                        Line()
                        swatches(t("Слово"), "word", sw[3], c.word) { var n = c; n.word = $0; custom = n }
                    }
                    .padding(.top, 8).padding(.bottom, 16)
                }
            }
            PrimaryButton(title: t("Применить")) {
                model.set { $0.saveCustomTheme(c) }
                dismiss()
            }
            .padding(.horizontal, 14).padding(.vertical, 10)
            .accessibilityIdentifier("apply")
        }
        .background(p.bg.ignoresSafeArea())
    }

    // A card in the colours being picked, with each kind of text that has to read on them.
    private func preview(_ c: CustomTheme) -> some View {
        let pal = Palette(c.palette)
        return VStack(alignment: .trailing, spacing: 12) {
            VStack(alignment: .leading, spacing: 6) {
                Text(model.deck.sample).font(.serif(34, .semibold)).foregroundStyle(pal.word)
                Text(t("Так будет выглядеть карточка.")).font(.ui(16)).foregroundStyle(pal.text)
                Text(t("Ссылка на другое слово") + " ›").font(.ui(15)).foregroundStyle(pal.link)
                    .padding(.horizontal, 10).padding(.vertical, 5)
                    .background(RoundedRectangle(cornerRadius: 10).fill(pal.highlight))
                    .padding(.top, 6)
            }
            .padding(18).frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 16).fill(pal.card))
            Text(t("Дальше")).font(.ui(15, .semibold)).foregroundStyle(.white)
                .padding(.horizontal, 22).padding(.vertical, 9)
                .background(Capsule().fill(pal.accent))
        }
        .padding(14)
        .background(RoundedRectangle(cornerRadius: 20).fill(pal.bg))
        .overlay(RoundedRectangle(cornerRadius: 20).stroke(model.palette.divider))
        .padding(.horizontal, 14).padding(.vertical, 8)
        .accessibilityIdentifier("preview")
    }

    // The swatches of one colour; each is identified "swatch-<role>-#RRGGBB" for the UI tests.
    private func swatches(_ title: String, _ role: String, _ colors: [UInt32], _ value: UInt32, _ pick: @escaping (UInt32) -> Void) -> some View {
        let p = model.palette
        return VStack(alignment: .leading, spacing: 10) {
            Text(title).font(.ui(16)).foregroundStyle(p.text)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 34 * uiScale), spacing: 8)], alignment: .leading, spacing: 8) {
                ForEach(colors, id: \.self) { rgb in
                    let on = rgb == value
                    Button { pick(rgb) } label: {
                        Circle().fill(Color(hex: rgb)).frame(width: 34 * uiScale, height: 34 * uiScale)
                            .overlay(Circle().stroke(on ? p.accent : p.divider, lineWidth: on ? 3 : 1))
                    }
                    .accessibilityIdentifier("swatch-\(role)-" + String(format: "#%06X", rgb))
                    .accessibilityAddTraits(on ? .isSelected : [])
                }
            }
        }
        .padding(.horizontal, 18).padding(.vertical, 12)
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
