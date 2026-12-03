import ReciCore
import SwiftUI

struct DetailScreen: View {
    @EnvironmentObject var model: AppModel
    let key: String
    @State private var answered: Int?
    @State private var learned = false
    @State private var started = false
    @State private var reporting = false

    var body: some View {
        let p = model.palette
        VStack(spacing: 0) {
            Header(title: "")
            if let w = model.repo.word(key) {
                CardText(w: w, top: 24, onReport: { reporting = true }, star: false) { WordBody(w: w) }
                    .background(RoundedRectangle(cornerRadius: 28).fill(p.card))
                    .clipShape(RoundedRectangle(cornerRadius: 28))
                    .padding(.horizontal, 14)
                if learned {
                    LearnedToast(check: model.repo.isDue(model.repo.shownProgress(w))).padding(.top, 10)
                } else if let t = model.sentToast {
                    SentToast(text: t).padding(.top, 10)
                }
                MarksRow(answered: answered, article: w.isArticle) { a, l in
                    if model.repo.answer(w, a, learned: l) { model.countAnswer(w, a, learned: l) }
                    answered = a
                    learned = l
                    model.changed()
                }
                .padding(.horizontal, 14).padding(.vertical, 12)
                .onAppear {
                    if !started {
                        started = true
                        answered = model.repo.answerOf(w)
                    }
                }
            }
            Spacer(minLength: 0)
        }
        .background(p.bg.ignoresSafeArea())
        .sheet(isPresented: $reporting) {
            if let w = model.repo.word(key) { ReportSheet(w: w).environmentObject(model) }
        }
    }
}

struct CategoriesScreen: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject var router: Router
    @State private var sel: Set<String> = []
    @State private var order = 0
    @State private var loaded = false

    var body: some View {
        let p = model.palette
        let counts = model.repo.counts()
        let count = { (id: String) in counts[id]?.all ?? 0 }
        let withKnown = sel.contains("M:known")
        let total = model.repo.words.filter { w in
            sel.contains { model.repo.inCategory(w, $0) } && (withKnown || model.repo.progress(w).state != Mark.known)
        }.count
        VStack(spacing: 0) {
            Header(title: t("Что учим"))
            ScrollView {
                VStack(spacing: 0) {
                    Group {
                        GroupTitle(text: t("Уровни"))
                        Panel {
                            ForEach(Array(Labels.levels.enumerated()), id: \.offset) { i, item in
                                if i > 0 { Line() }
                                levelRow(item.0, item.1, known: counts["L\(item.0)"]?.known ?? 0, all: count("L\(item.0)"))
                            }
                        }
                    }
                    Group {
                        GroupTitle(text: t("Разделы"))
                        Text(t("Долгое нажатие на раздел, тему или отметку открывает список слов"))
                            .font(.ui(12)).foregroundStyle(p.secondary).padding(.horizontal, 26).padding(.bottom, 8)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        chips(Labels.sections.filter { count($0.0) > 0 }.map { ($0.0, "\($0.1) · \(count($0.0))") })
                    }
                    Group {
                        GroupTitle(text: t("Мои отметки"))
                        chips(Labels.lists.map { ($0.0, "\($0.1) · \(count($0.0))") })
                    }
                    Group {
                        GroupTitle(text: t("Темы"))
                        chips(Labels.topics.filter { count("T:" + $0.0) > 0 }.map { ("T:" + $0.0, "\($0.1) · \(count("T:" + $0.0))") })
                    }
                    Group {
                        GroupTitle(text: t("Порядок"))
                        FlowLayout(spacing: 8) {
                            ForEach(Array(Labels.orders.enumerated()), id: \.offset) { i, name in
                                chip(name, on: order == i).onTapGesture { order = i }
                            }
                        }
                        .padding(.horizontal, 14)
                    }
                    Spacer(minLength: 16)
                }
            }
            Button {
                guard !sel.isEmpty else { return }
                model.repo.setCategories(Array(sel).sorted(), order: order)
                model.syncShowing()
                model.changed()
                dismiss()
            } label: {
                Text(t("Учить %d %s", total, plural(total, "карточку", "карточки", "карточек")))
                    .font(.ui(17, .semibold)).foregroundStyle(.white)
                    .frame(maxWidth: .infinity).frame(height: 54)
                    .background(Capsule().fill(sel.isEmpty ? p.faint : p.accent))
            }
            .accessibilityIdentifier("learn")
            .padding(14)
        }
        .background(p.bg.ignoresSafeArea())
        .onAppear {
            if !loaded {
                loaded = true
                sel = Set(model.prefs.categories)
                order = model.prefs.order
            }
        }
    }

    private func toggle(_ id: String) {
        if sel.contains(id) { sel.remove(id) } else { sel.insert(id) }
    }

    private func levelRow(_ level: Int, _ name: String, known: Int, all: Int) -> some View {
        let p = model.palette
        let id = "L\(level)"
        let on = sel.contains(id)
        return HStack(spacing: 14) {
            Text(name.components(separatedBy: " ")[0]).font(.serif(17, .bold)).foregroundStyle(on ? .white : p.accent)
                .frame(width: 44, height: 44).background(RoundedRectangle(cornerRadius: 12).fill(on ? p.accent : p.highlight))
            VStack(alignment: .leading, spacing: 6) {
                Text(name.components(separatedBy: "· ").last ?? name).font(.ui(16, .medium)).foregroundStyle(p.text)
                ProgressView(value: all > 0 ? Double(known) / Double(all) : 0).tint(p.known)
                Text(t("знаю %d из %d", known, all)).font(.ui(12)).foregroundStyle(p.secondary)
            }
            Button { router.go(.list(id)) } label: {
                Image(systemName: "chevron.right").foregroundStyle(p.secondary).frame(width: 32, height: 32)
            }
            .accessibilityLabel(t("Список слов"))
            Image(systemName: on ? "checkmark.circle.fill" : "circle").foregroundStyle(on ? p.accent : p.faint)
        }
        .padding(.horizontal, 16).padding(.vertical, 12)
        .contentShape(Rectangle())
        .onTapGesture { toggle(id) }
        .accessibilityIdentifier(id)
    }

    private func chips(_ items: [(String, String)]) -> some View {
        FlowLayout(spacing: 8) {
            ForEach(items, id: \.0) { id, title in
                chip(title, on: sel.contains(id))
                    .gesture(
                        LongPressGesture(minimumDuration: 0.5).onEnded { _ in router.go(.list(id)) }
                            .exclusively(before: TapGesture().onEnded { toggle(id) })
                    )
                    .accessibilityIdentifier(id)
            }
        }
        .padding(.horizontal, 14)
    }

    private func chip(_ title: String, on: Bool) -> some View {
        let p = model.palette
        return Text(title).font(.ui(14, .medium)).foregroundStyle(on ? .white : p.text)
            .padding(.horizontal, 14).padding(.vertical, 8)
            .background(Capsule().fill(on ? p.accent : p.card))
            .overlay(Capsule().stroke(on ? p.accent : p.divider))
            .contentShape(Capsule())
            .accessibilityAddTraits(.isButton)
    }
}

struct SearchScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @State private var q = ""
    @FocusState private var focused: Bool
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        let p = model.palette
        let byMeaning = model.prefs.searchByMeaning
        let rows = model.deck.searchLetters(latinFirst: model.prefs.latinFirst)
        VStack(spacing: 0) {
            Header(title: t("Поиск"))
            TextField(byMeaning ? model.deck.meaningHint : model.deck.wordHint, text: $q)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
                .focused($focused)
                .accessibilityIdentifier("searchField")
                .searchField($q) { focused = true }
                .padding(.horizontal, 14)
            // The 44pt target of the icon takes 4pt of the paddings on each side, so its circle
            // keeps 14pt from the edge and the picker keeps its place.
            let inset: CGFloat = rows.isEmpty ? 0 : 4
            HStack(spacing: 10 - inset) {
                Picker("", selection: Binding(get: { byMeaning }, set: { v in model.set { $0.searchByMeaning = v } })) {
                    Text(model.deck.wordChip).tag(false)
                    Text(t("Перевод")).tag(true)
                }
                .pickerStyle(.segmented)
                // While searching by translation an empty place of the icon's size keeps the
                // picker's width; the icon itself goes, so nothing is left to find or to focus.
                if !rows.isEmpty {
                    if byMeaning {
                        Color.clear.frame(width: 44, height: 44)
                    } else {
                        keysToggle
                    }
                }
            }
            .padding(.vertical, 14 - inset).padding(.leading, 14).padding(.trailing, 14 - inset)
            // The letters slide in from the right, and the results make room below them. They
            // fade as they go, so the list rising over them does not cover them half gone.
            if !rows.isEmpty && !byMeaning && model.prefs.searchKeys {
                keys(rows).transition(.move(edge: .trailing).combined(with: .opacity))
            }
            List(results(), id: \.key) { w in
                Button { router.go(.detail(w.key)) } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        HStack {
                            Text(model.prefs.primary(w.cyr)).font(.serif(18, .semibold)).foregroundStyle(p.word)
                            Spacer()
                            Text(Labels.levelShort(w.level)).font(.ui(12)).foregroundStyle(p.secondary)
                        }
                        Text(model.prefs.native(w.meanings.joined(separator: " · "))).font(.ui(14)).foregroundStyle(p.secondary)
                    }
                    .multilineTextAlignment(.leading)
                }
                .listRowBackground(p.card)
            }
            .scrollContentBackground(.hidden)
            .contentMargins(.top, 0, for: .scrollContent)
        }
        .background(p.bg.ignoresSafeArea())
        .onAppear { focused = true }
    }

    private var keysToggle: some View {
        let p = model.palette
        let open = model.prefs.searchKeys
        return Button {
            // With Reduce Motion on, the letters go and come back at once.
            withAnimation(reduceMotion ? nil : .easeOut(duration: 0.2)) { model.set { $0.searchKeys.toggle() } }
            focused = true
        } label: {
            // A 44pt target around the 36pt circle.
            Image(systemName: "keyboard").font(.system(size: 17)).foregroundStyle(open ? .white : p.secondary)
                .frame(width: 36, height: 36)
                .background(Circle().fill(open ? p.accent : p.card))
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .accessibilityLabel(open ? t("Скрыть буквы") : t("Показать буквы"))
        .accessibilityValue(open ? t("Развёрнуто") : t("Свёрнуто"))
        .accessibilityIdentifier("keysToggle")
    }

    private func keys(_ rows: [(alphabet: String, letters: [String])]) -> some View {
        let p = model.palette
        return VStack(spacing: 0) {
            // SwiftUI gives no cursor position, so a letter goes at the end, where the typing is.
            // The Cyrillic row takes 368pt: it scrolls on a phone with Display Zoom.
            ForEach(rows, id: \.alphabet) { row in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        Text(row.alphabet).font(.ui(12)).foregroundStyle(p.secondary).frame(width: 64, alignment: .leading)
                        ForEach(row.letters, id: \.self) { letter in
                            Button { q += letter; focused = true } label: {
                                Text(letter).font(.ui(18)).foregroundStyle(p.text).frame(width: 40, height: 40)
                                    .background(RoundedRectangle(cornerRadius: 10).fill(p.card))
                            }
                            .accessibilityIdentifier("letter:\(letter)")
                        }
                    }
                    .padding(.horizontal, 14)
                }
                .padding(.bottom, 6)
            }
        }
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("searchKeys")
    }

    private func results() -> [Word] {
        Array(model.repo.words.filter { Search.matches($0, q, byMeaning: model.prefs.searchByMeaning) }.prefix(200))
    }
}

struct ListScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    let id: String
    @State private var q = ""
    @FocusState private var focused: Bool
    // The words starred when the list opened keep their rows until it is opened again, whatever
    // unstars them meanwhile, so a slip of the finger is undone in place.
    @State private var opened: Set<String>?

    var body: some View {
        let p = model.palette
        let favs = id == "M:fav"
        let all = model.repo.words.filter { model.repo.inCategory($0, id) || opened?.contains($0.key) == true }
        let count = favs ? all.filter { model.repo.progress($0).fav }.count : all.count
        let query = q.trimmingCharacters(in: .whitespaces).lowercased()
        let shown = query.isEmpty ? all : all.filter { w in
            let cyr = Translit.plain(w.cyr).lowercased()
            return cyr.contains(query) || Translit.toLatin(cyr).contains(query)
                || w.meanings.contains { Translit.plain($0).lowercased().contains(query) }
        }
        VStack(spacing: 0) {
            Header(title: "\(Labels.category(id)) · \(count)")
            TextField(t("найти в списке"), text: $q).textInputAutocapitalization(.never).autocorrectionDisabled()
                .focused($focused)
                .searchField($q) { focused = true }.padding(.horizontal, 14)
            List(shown, id: \.key) { w in
                Group {
                    if favs {
                        // A tap in a row of a List fires every button of the row unless each one
                        // keeps to its own frame.
                        HStack(spacing: 4) {
                            Button { router.go(.detail(w.key)) } label: { row(w).contentShape(Rectangle()) }
                                .buttonStyle(.borderless)
                            // A word starred since the list opened keeps its row too.
                            RowStar(w: w, title: title(w)) { opened?.insert(w.key) }
                        }
                    } else {
                        Button { router.go(.detail(w.key)) } label: { row(w) }
                    }
                }
                .listRowBackground(p.card)
            }
            .scrollContentBackground(.hidden)
            // The starred cards are a list of one's own: it is learnt on its own straight from the list.
            if favs && count > 0 {
                Button {
                    model.repo.setCategories(["M:fav"], order: model.prefs.order)
                    model.syncShowing()
                    model.changed()
                    router.path.removeAll()
                } label: {
                    Text(t("Учить только их"))
                        .font(.ui(17, .semibold)).foregroundStyle(.white)
                        .frame(maxWidth: .infinity).frame(height: 54)
                        .background(Capsule().fill(p.accent))
                }
                .accessibilityIdentifier("learnFav")
                .padding(14)
            }
        }
        .background(p.bg.ignoresSafeArea())
        .onAppear {
            if favs && opened == nil { opened = Set(all.map(\.key)) }
        }
    }

    private func title(_ w: Word) -> String {
        w.pos == "compare" ? (w.meanings.first.map { model.prefs.native($0) } ?? w.cyr) : model.prefs.headword(w)
    }

    private func row(_ w: Word) -> some View {
        let p = model.palette
        return HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title(w))
                    .font(.serif(18, .semibold)).foregroundStyle(p.word)
                if !w.isArticle {
                    Text(model.prefs.native(w.meanings.joined(separator: " · "))).font(.ui(14)).foregroundStyle(p.secondary)
                }
            }
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            StateMark(state: model.repo.progress(w).state)
        }
    }
}

// The pill of a search field, with a button that empties it at its end while it has text. The
// button takes no focus and the field asks for it again, so the keyboard stays up. A 44pt target
// around the circled cross, over the end padding of the field; the text stops short of it.
struct SearchField: ViewModifier {
    @EnvironmentObject var model: AppModel
    @Binding var text: String
    let refocus: () -> Void

    func body(content: Content) -> some View {
        let p = model.palette
        content
            .padding(.trailing, text.isEmpty ? 0 : 32)
            .padding(12).background(RoundedRectangle(cornerRadius: 14).fill(p.card))
            .overlay(alignment: .trailing) {
                if !text.isEmpty {
                    Button {
                        text = ""
                        refocus()
                    } label: {
                        Image(systemName: "xmark.circle.fill").font(.system(size: 17)).foregroundStyle(p.secondary)
                            .frame(width: 44, height: 44)
                            .contentShape(Rectangle())
                    }
                    .buttonStyle(.borderless)
                    .accessibilityLabel(t("Очистить"))
                    .accessibilityIdentifier("clearSearch")
                }
            }
    }
}

extension View {
    func searchField(_ text: Binding<String>, refocus: @escaping () -> Void) -> some View {
        modifier(SearchField(text: text, refocus: refocus))
    }
}

// The star of a row in the list of starred cards. Unlike the card's star it shows no hint on
// where the starred cards are: they are on screen.
struct RowStar: View {
    @EnvironmentObject var model: AppModel
    let w: Word
    let title: String
    let onTap: () -> Void
    var body: some View {
        let fav = model.repo.progress(w).fav
        Button {
            onTap()
            model.toggleFav(w, hint: false)
        } label: {
            StarIcon(fav: fav).frame(width: 44, height: 44).contentShape(Rectangle())
        }
        .buttonStyle(.borderless)
        // VoiceOver comes to the stars one after another: each names its word.
        .accessibilityLabel(t("Избранное: %s", title))
        .accessibilityAddTraits(fav ? .isSelected : [])
        .accessibilityIdentifier("rowStar")
    }
}

// How far a word in a list has got: a tick when it is learnt, a dot of the answer otherwise.
struct StateMark: View {
    @EnvironmentObject var model: AppModel
    let state: Int
    var body: some View {
        switch state {
        case Mark.new: EmptyView()
        case Mark.known:
            Image(systemName: "checkmark").font(.system(size: 14, weight: .bold)).foregroundStyle(model.palette.known)
                .accessibilityLabel(t("Выучено"))
        default:
            Circle().fill(state == Mark.unsure ? markUnsure : markDontKnow).frame(width: 9, height: 9)
        }
    }
}
