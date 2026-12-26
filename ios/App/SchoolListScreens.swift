import ReciCore
import SwiftUI

// A private deck in two columns, the word and its translations. Either column can be hidden; a
// tap on a row shows its hidden half or hides it again, a hold opens the card.
struct ColumnsScreen: View {
    private enum Side: String, CaseIterable {
        case none = "Оба столбика", word = "Скрыть слова", meaning = "Скрыть переводы"
    }

    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    let family: String
    // Read once: a deck may have thousands of cards, and every tap draws the screen again.
    @State private var rows: [SchoolList.ColumnRow] = []
    @State private var order: [Int] = []
    @State private var hidden = Side.none
    @State private var shown: Set<String> = []

    var body: some View {
        VStack(spacing: 0) {
            Header(title: model.repo.sections(of: family).first?.familyName ?? "")
            FlowLayout(spacing: 8) {
                ForEach(Side.allCases, id: \.self) { side in
                    chip(t(side.rawValue), on: hidden == side) {
                        hidden = side
                        shown = []
                    }
                    .accessibilityAddTraits(hidden == side ? .isSelected : [])
                }
                chip(t("Перемешать"), on: false) {
                    order = SchoolList.shuffled(order)
                    shown = []
                }
                chip(t("Задания"), on: false) { router.go(.drills(family)) }
            }
            .padding(.horizontal, 14).padding(.bottom, 8)
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(order, id: \.self) { row(rows[$0]) }
                }
                .padding(.bottom, 16)
            }
        }
        .background(model.palette.bg.ignoresSafeArea())
        .onAppear {
            guard rows.isEmpty else { return }
            rows = SchoolList.columnRows(model.repo.words(of: family))
            order = Array(rows.indices)
        }
    }

    private func chip(_ title: String, on: Bool, action: @escaping () -> Void) -> some View {
        let p = model.palette
        return Button(action: action) {
            Text(title).font(.ui(14, .medium)).foregroundStyle(on ? p.buttonLabel : p.text)
                .padding(.horizontal, 14).padding(.vertical, 8)
                .background(Capsule().fill(on ? p.buttonFill : p.card))
                .overlay(Capsule().stroke(on ? p.buttonFill : p.divider))
        }
        .buttonStyle(.plain)
    }

    private func row(_ r: SchoolList.ColumnRow) -> some View {
        let p = model.palette
        let word = model.prefs.primary(r.word), meaning = model.prefs.native(r.meanings.joined(separator: "; "))
        let open = shown.contains(r.key)
        let noWord = hidden == .word && !open, noMeaning = hidden == .meaning && !open
        return HStack(alignment: .firstTextBaseline, spacing: 12) {
            half(word, hidden: noWord).font(.serif(18, .semibold)).foregroundStyle(p.word)
            half(meaning, hidden: noMeaning).font(.ui(15)).foregroundStyle(p.secondary)
        }
        .padding(.vertical, 11)
        .overlay(alignment: .bottom) { Divider().overlay(p.divider) }
        .padding(.horizontal, 26)
        .contentShape(Rectangle())
        // The tap goes first: a hold alone would keep a drag on a row from scrolling.
        .onTapGesture { toggle(r) }
        .onLongPressGesture(minimumDuration: 0.5) { openCard(r) }
        // A hidden half is not read out.
        .accessibilityElement()
        .accessibilityLabel(noWord ? meaning : noMeaning ? word : word + " — " + meaning)
        .accessibilityAddTraits(.isButton)
        .accessibilityAction { toggle(r) }
        .accessibilityAction(named: t("Карточка")) { openCard(r) }
        .accessibilityIdentifier("columnRow")
    }

    // The hidden text keeps its place, so the rows do not move under the finger.
    private func half(_ text: String, hidden: Bool) -> some View {
        Text(verbatim: text).opacity(hidden ? 0 : 1)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background { if hidden { RoundedRectangle(cornerRadius: 6).fill(model.palette.divider) } }
    }

    private func toggle(_ r: SchoolList.ColumnRow) {
        guard hidden != .none else { return }
        if shown.remove(r.key) == nil { shown.insert(r.key) }
    }

    private func openCard(_ r: SchoolList.ColumnRow) {
        let lang = model.deck.target
        router.go(.detail(SchoolList.cardKey(r, SchoolList.dictionaryIndex(model.repo.words, lang), lang)))
    }
}

// A private deck as the exercises read it, made off the main thread and kept for the screens of the
// exercises until the cards change or another deck is opened.
@MainActor
final class DrillDecks {
    private var repo: Repo?
    // The rows the deck was made from: an update of the deck changes them within the same repository.
    private var rows: [SchoolList.ColumnRow] = []
    private var pool: Task<SchoolExercises.Pool, Never>?
    private var made: Task<SchoolExercises.Deck, Never>?

    func deck(_ family: String, _ model: AppModel) async -> SchoolExercises.Deck {
        let lang = model.deck.target, translation = model.deck.native
        if repo !== model.repo {
            repo = model.repo
            let heads = model.repo.words.filter { !$0.imported && !$0.isArticle }.map { (word: $0.cyr, meanings: $0.meanings) }
            pool = Task.detached { SchoolExercises.Pool(heads, lang: lang, translation: translation) }
            made = nil
        }
        let rows = SchoolList.columnRows(model.repo.words(of: family))
        if let made, self.rows == rows { return await made.value }
        let task = Task.detached { [pool] in SchoolExercises.Deck(rows, lang: lang, pool: await pool!.value) }
        self.rows = rows
        made = task
        return await task.value
    }
}

private extension SchoolExercises.Kind {
    var title: String {
        switch self {
        case .meaning: t("Слово → перевод")
        case .word: t("Перевод → слово")
        case .spelling: t("Как пишется")
        case .snake: t("Змейка из букв")
        case .blank: t("Пропущенное слово")
        }
    }
}

// The exercises over a private deck, each with the number of its questions.
struct DrillsScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    let family: String
    @State private var deck: SchoolExercises.Deck?

    var body: some View {
        VStack(spacing: 0) {
            Header(title: t("Задания"))
            ScrollView {
                if let deck {
                    VStack(spacing: 0) {
                        ForEach(SchoolExercises.Kind.allCases, id: \.self) { row($0, deck.count($0)) }
                    }
                } else {
                    ProgressView().padding(.top, 40)
                }
            }
        }
        .background(model.palette.bg.ignoresSafeArea())
        .task { deck = await model.drillDecks.deck(family, model) }
    }

    private func row(_ kind: SchoolExercises.Kind, _ count: Int) -> some View {
        let p = model.palette
        return Button { router.go(.drill(kind, family)) } label: {
            VStack(alignment: .leading, spacing: 2) {
                Text(kind.title).font(.serif(18, .semibold)).foregroundStyle(count > 0 ? p.word : p.secondary)
                Text(count > 0 ? t("Вопросов: %d", count) : t("Не подходит для этого списка"))
                    .font(.ui(14)).foregroundStyle(p.secondary)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 26).padding(.vertical, 11)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .disabled(count == 0)
        .accessibilityIdentifier("drill:\(kind.rawValue)")
    }
}

// One exercise. The answers stay on this screen: the schedule of ordinary study does not change.
struct DrillScreen: View {
    @EnvironmentObject var model: AppModel
    let kind: SchoolExercises.Kind
    let family: String
    @State private var deck: SchoolExercises.Deck?
    @State private var run: SchoolExercises.Run?
    // The rows of a snake there is room for. A pass keeps those of its start: with others the numbers
    // of its seed would give other questions.
    @State private var rows = 5

    var body: some View {
        VStack(spacing: 0) {
            Header(title: kind.title, trailing: count)
            GeometryReader { screen in
                ScrollView {
                    VStack(spacing: 14) {
                        if let run {
                            if let question = run.question { ask(question, run, screen.size) } else { result(run) }
                        } else {
                            ProgressView()
                        }
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.horizontal, 26).padding(.top, 12).padding(.bottom, 24)
                }
            }
        }
        .background {
            GeometryReader { screen in
                Color.clear.onChange(of: LetterRoom(screen, wordSize: model.prefs.wordSize).rows, initial: true) { _, now in rows = now }
            }
        }
        .background(model.palette.bg.ignoresSafeArea())
        .task {
            guard run == nil else { return }
            deck = await model.drillDecks.deck(family, model)
            start()
        }
    }

    private var count: AnyView? {
        guard let run, run.question != nil else { return nil }
        return AnyView(Text(verbatim: "\(run.number + 1) / \(run.total)").font(.ui(14)).foregroundStyle(model.palette.secondary)
            .accessibilityIdentifier("drillCount"))
    }

    private func start(only: Set<String>? = nil) {
        guard let deck else { return }
        run = SchoolExercises.Run(deck, kind, seed: .random(in: 0...UInt32.max), only: only, high: rows)
    }

    @ViewBuilder private func ask(_ q: SchoolExercises.Question, _ run: SchoolExercises.Run, _ size: CGSize) -> some View {
        let p = model.palette, learned = kind == .meaning || kind == .blank
        let prompt = kind == .blank && run.verdict != nil ? q.sentence : q.prompt
        Text(verbatim: learned ? model.prefs.primary(prompt) : model.prefs.native(prompt))
            .font(learned ? .serif(24, .semibold) : .ui(19)).foregroundStyle(learned ? p.word : p.text)
            .multilineTextAlignment(.center).accessibilityIdentifier("drillPrompt")
        if kind == .blank { hint(model.prefs.native(q.translation)).accessibilityIdentifier("drillTranslation") }
        if let snake = q.snake {
            hint(t("Найдите слово: начните с выделенной буквы и идите по соседним клеткам"))
            DrillSnake(snake: snake, lang: model.deck.target, prefs: model.prefs, room: CGSize(width: size.width - 52, height: size.height - 150)) {
                self.run?.drawn(ok: $0)
            }
            .id(run.number)
        } else {
            ForEach(q.options.indices, id: \.self) { option($0, q, run) }
        }
        if let ok = run.verdict {
            let word = q.snake.map { ": " + model.prefs.primary($0.letters.joined()) } ?? ""
            Text(verbatim: verdict(ok) + word).font(.ui(17, .semibold)).foregroundStyle(ok ? p.known : p.titleRed)
                .accessibilityIdentifier("drillVerdict")
                .onAppear { AccessibilityNotification.Announcement(verdict(ok) + word).post() }
            PrimaryButton(title: t("Дальше")) {
                self.run?.next()
                TapShield.stepped()
            }
        }
    }

    private func verdict(_ ok: Bool) -> String { ok ? t("Верно") : t("Ошибка") }

    private func hint(_ text: String) -> some View {
        Text(verbatim: text).font(.ui(14)).foregroundStyle(model.palette.secondary).multilineTextAlignment(.center)
    }

    private func option(_ i: Int, _ q: SchoolExercises.Question, _ run: SchoolExercises.Run) -> some View {
        let p = model.palette, text = q.options[i]
        let right = run.verdict != nil && i == q.answer, wrong = run.verdict == false && i == run.picked
        return Button { self.run?.pick(i) } label: {
            Text(verbatim: kind == .meaning ? model.prefs.native(text) : model.prefs.primary(text))
                .font(.ui(17)).foregroundStyle(right ? p.markLabel : wrong ? .white : p.text)
                .frame(maxWidth: .infinity, minHeight: 28, alignment: .leading)
                .padding(.horizontal, 14).padding(.vertical, 10)
                .background(RoundedRectangle(cornerRadius: 12).fill(right ? p.known : wrong ? markDontKnow : p.card))
                .overlay(RoundedRectangle(cornerRadius: 12).stroke(p.divider))
        }
        .buttonStyle(.plain)
        // The colours tell the right option and the wrong one only to the eye.
        .accessibilityValue(right ? verdict(true) : wrong ? verdict(false) : "")
        .accessibilityIdentifier("drillOption")
    }

    @ViewBuilder private func result(_ run: SchoolExercises.Run) -> some View {
        Text(t("Правильно: %d из %d", run.right, run.total)).font(.ui(19)).foregroundStyle(model.palette.text)
            .accessibilityIdentifier("drillResult")
        if !run.mistakes.isEmpty { PrimaryButton(title: t("Повторить ошибки")) { start(only: run.mistakes) } }
        PrimaryButton(title: t("Ещё раз")) { start() }
    }
}

// The field of a question «Змейка из букв», as that of a card. The verdict and the button come under
// it with the last letter, and the word stays green in it.
private struct DrillSnake: View {
    @StateObject private var board: SnakeBoard
    private let room: CGSize

    init(snake: SchoolExercises.Snake, lang: String, prefs: Prefs, room: CGSize, done: @escaping (Bool) -> Void) {
        _board = StateObject(wrappedValue: SnakeBoard(LetterSnake.fromField(snake, lang: lang), lang: lang, letter: { prefs.primary($0) }, waits: false) { done($0.slips == 0) })
        self.room = room
    }

    var body: some View { SnakeField(board: board, room: room) }
}
