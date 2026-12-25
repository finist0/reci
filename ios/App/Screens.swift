import Combine
import ReciCore
import SwiftUI
import UIKit

struct DetailScreen: View {
    @EnvironmentObject var model: AppModel
    @ObservedObject private var others = OtherDecks.shared
    let key: String
    // A card of another deck the search found: only looked at.
    var deck: String?
    // What the search that opened the card looked for, marked on it.
    var found: String?
    @State private var answered: Int?
    @State private var learned = false
    @State private var started = false
    @State private var reporting = false

    var body: some View {
        if let deck {
            look(deck)
        } else {
            own.environment(\.shown, Shown(found: found)).marksForTests()
        }
    }

    // A card of another deck: no answers, no star, no progress; its header names its direction.
    // Until its cards are in, the header alone.
    private func look(_ id: String) -> some View {
        let p = model.palette
        // Read alone until its deck is in, then from the deck.
        let held = others.shown(id)
        let d = held?.deck ?? Decks.deck(id)
        let w = held?.byKey[key]
        return VStack(spacing: 0) {
            Header(title: "\(d.target) → \(d.native)", styled: arrowed("\(d.target) → \(d.native)", size: 24, weight: .semibold), sans: true)
            if let w {
                CardText(w: w, top: 24, onReport: { reporting = true }, star: false) { WordBody(w: w) }
                    .background(RoundedRectangle(cornerRadius: 28).fill(p.card))
                    .clipShape(RoundedRectangle(cornerRadius: 28))
                    .padding(.horizontal, 14).padding(.bottom, 14)
            }
            Spacer(minLength: 0)
        }
        .environment(\.shown, Shown(other: held, found: found))
        .marksForTests()
        .background(p.bg.ignoresSafeArea())
        // Until its deck is in: the card read alone, if no tap read it, then the cards its rows
        // name, found in the word index, so that they link at once.
        .task(id: key) {
            guard others.loading(id), let d = Decks.all.first(where: { $0.id == id }) else { return }
            let stored: (Deck) -> DictPatch? = { [dict = model.dict] in dict.stored($0) }
            guard await others.peek(id, [key], patch: stored) != nil, others.loading(id) else { return }
            let index = await LemmaCache.index(d, kept: model.dict.kept(d))
            await others.peekNamed(id, key, index: index, patch: stored)
        }
        .sheet(isPresented: $reporting) {
            if let w { ReportSheet(w: w, deck: d.id).environmentObject(model) }
        }
    }

    private var own: some View {
        let p = model.palette
        return VStack(spacing: 0) {
            Header(title: "")
            if let w = model.repo.word(key) {
                CardText(w: w, top: 24, onReport: { reporting = true }) { WordBody(w: w) }
                    .background(RoundedRectangle(cornerRadius: 28).fill(p.card))
                    .clipShape(RoundedRectangle(cornerRadius: 28))
                    .padding(.horizontal, 14)
                if learned {
                    LearnedToast(check: model.repo.isDue(model.repo.shownProgress(w))).padding(.top, 10)
                } else if let t = model.sentToast {
                    SentToast(text: t).padding(.top, 10)
                }
                MarksRow(answered: answered, article: w.isArticle, check: model.repo.isDue(model.repo.shownProgress(w))) { a, l in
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
    @State private var expandedFamilies: Set<String> = []
    @State private var editingPair = ""

    var body: some View {
        categories.onReceive(NotificationCenter.default.publisher(for:.importedDecksChanged)) { _ in
            let valid = Set(model.repo.importedSections.map { $0.0 })
            sel = sel.filter { !$0.hasPrefix("S:") || valid.contains($0) }
            if editingPair != model.deck.id || sel.isEmpty {
                sel = Set(model.repo.categories)
                order = model.prefs.order
            }
            editingPair = model.deck.id
        }
    }

    private var families: [LibrarySection] {
        var seen = Set<String>()
        return model.repo.deckSections.filter { seen.insert($0.family).inserted }
    }

    @ViewBuilder private var categories: some View {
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
                    Button(t("Мои колоды")) { DeckImportEntrance.show() }
                        .accessibilityIdentifier("myDecks")
                    if !model.deck.words.isEmpty {
                        GroupTitle(text: t("Уровни"))
                        Panel {
                            ForEach(Array(Labels.levels.enumerated()), id: \.offset) { i, item in
                                if i > 0 { Line() }
                                levelRow(item.0, item.1, known: counts["L\(item.0)"]?.known ?? 0, all: count("L\(item.0)"), first: i == 0)
                            }
                        }
                    }
                    Group {
                        GroupTitle(text: t("Разделы"))
                        Text(t("Удерживайте раздел, тему или отметку — откроется список слов"))
                            .font(.ui(12)).foregroundStyle(p.secondary).padding(.horizontal, 26).padding(.bottom, 8)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        chips(Labels.sections.filter { count($0.0) > 0 }.map { ($0.0, "\($0.1) · \(count($0.0))") }, first: "cats.section")
                    }
                    ForEach(families,id:\.id) { first in
                        familyRows(first)
                    }
                    Group {
                        GroupTitle(text: t("Мои отметки"))
                        chips(Labels.lists.map { ($0.0, "\($0.1) · \(count($0.0))") }, whole: "cats.marks")
                    }
                    if !model.deck.words.isEmpty {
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
            .tourScroll()
            Button {
                guard !sel.isEmpty else { return }
                model.repo.setCategories(Array(sel).sorted(), order: order)
                model.syncShowing()
                model.changed()
                dismiss()
            } label: {
                Text(t("Учить %d %s", total, plural(total, "карточку", "карточки", "карточек")))
                    .font(.ui(17, .semibold)).foregroundStyle(sel.isEmpty ? .white : p.buttonLabel)
                    .frame(maxWidth: .infinity).frame(height: 54)
                    .background(Capsule().fill(sel.isEmpty ? p.faint : p.buttonFill))
            }
            .accessibilityIdentifier("learn")
            .tourAnchor("cats.learn")
            .padding(14)
        }
        .background(p.bg.ignoresSafeArea())
        .onAppear {
            if !loaded {
                loaded = true
                editingPair = model.deck.id
                sel = Set(model.repo.categories)
                order = model.prefs.order
            }
        }
    }

    private func toggle(_ id: String) {
        if sel.contains(id) { sel.remove(id) } else { sel.insert(id) }
    }

    // The first row carries the targets of the tour: its list and its tick.
    private func levelRow(_ level: Int, _ name: String, known: Int, all: Int, first: Bool) -> some View {
        let p = model.palette
        let id = "L\(level)"
        let on = sel.contains(id)
        return HStack(spacing: 14) {
            // The level with its name and progress is one button for VoiceOver, which says
            // whether the level is chosen; the arrow to its list stays a button of its own, and
            // the tick says nothing more.
            HStack(spacing: 14) {
                Text(name.components(separatedBy: " ")[0]).font(.serif(17, .bold)).foregroundStyle(on ? p.buttonLabel : p.accent)
                    .frame(width: 44, height: 44).background(RoundedRectangle(cornerRadius: 12).fill(on ? p.buttonFill : p.highlight))
                VStack(alignment: .leading, spacing: 6) {
                    Text(name.components(separatedBy: "· ").last ?? name).font(.ui(16, .medium)).foregroundStyle(p.text)
                    ProgressView(value: all > 0 ? Double(known) / Double(all) : 0).tint(p.known)
                    Text(t("знаю %d из %d", known, all)).font(.ui(12)).foregroundStyle(p.secondary)
                }
            }
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
            .accessibilityAction { toggle(id) }
            .accessibilityIdentifier(id)
            Button { router.go(.list(id)) } label: {
                Image(systemName: "chevron.right").foregroundStyle(p.secondary).frame(width: 32, height: 32)
            }
            .accessibilityLabel(t("Список слов"))
            .tourAnchor(first ? "cats.levelList" : nil)
            Image(systemName: on ? "checkmark.circle.fill" : "circle").foregroundStyle(on ? p.accent : p.faint)
                .accessibilityHidden(true)
                .tourAnchor(first ? "cats.levelCheck" : nil)
        }
        .padding(.horizontal, 16).padding(.vertical, 12)
        .contentShape(Rectangle())
        .onTapGesture { toggle(id) }
    }

    // `first`: the target of the tour on the first chip; `whole`: on all of them.
    private func familyRows(_ first: LibrarySection) -> some View {
        let rows = model.repo.sections(of: first.family)
        let ids = Set(rows.map(\.id))
        let all = ids.isSubset(of:sel)
        let total = model.repo.words(of: first.family).count
        return VStack(alignment:.leading) {
            HStack {
                Button { if all { sel.subtract(ids) } else { sel.formUnion(ids) } } label: {
                    chip("\(first.familyName) · \(total)",on:all)
                }
                Button {
                    if expandedFamilies.contains(first.family) { expandedFamilies.remove(first.family) }
                    else { expandedFamilies.insert(first.family) }
                } label: { Image(systemName:expandedFamilies.contains(first.family) ? "chevron.down" : "chevron.right")
                    .foregroundStyle(model.palette.text).frame(width:48,height:48).contentShape(Rectangle()) }
                .accessibilityLabel(t("Разделы")).accessibilityIdentifier("expandFamily")
            }
            if expandedFamilies.contains(first.family) {
                ForEach(rows,id:\.id) { row in
                    let path = row.name.components(separatedBy:"::")
                    let title = (path.count > 1 ? Array(path.dropFirst()) : path).joined(separator:" › ")
                    Toggle(title.replacingOccurrences(of:"_",with:" ").split(whereSeparator: \.isWhitespace).joined(separator:" "),
                           isOn:Binding(get:{ sel.contains(row.id) },set:{ on in
                               if on { sel.insert(row.id) } else { sel.remove(row.id) }
                           })).foregroundStyle(model.palette.text).accessibilityIdentifier(row.id)
                        .contextMenu { Button(t("Список слов")) { router.go(.list(row.id)) } }
                        .accessibilityAction(named:t("Список слов")) { router.go(.list(row.id)) }
                }.padding(.leading,22)
            }
        }.padding(.horizontal,14)
    }

    private func chips(_ items: [(String, String)], first: String? = nil, whole: String? = nil) -> some View {
        FlowLayout(spacing: 8) {
            ForEach(Array(items.enumerated()), id: \.offset) { i, item in
                let id = item.0, title = item.1
                chip(title, on: sel.contains(id))
                    .gesture(
                        LongPressGesture(minimumDuration: 0.5).onEnded { _ in router.go(.list(id)) }
                            .exclusively(before: TapGesture().onEnded { toggle(id) })
                    )
                    .accessibilityAction(named: t("Список слов")) { router.go(.list(id)) }
                    .accessibilityIdentifier(id)
                    .tourAnchor(i == 0 && !id.hasPrefix("S:") ? first : nil)
            }
        }
        .tourAnchor(whole)
        .padding(.horizontal, 14)
    }

    private func chip(_ title: String, on: Bool) -> some View {
        let p = model.palette
        return Text(title).font(.ui(14, .medium)).foregroundStyle(on ? p.buttonLabel : p.text)
            .padding(.horizontal, 14).padding(.vertical, 8)
            .background(Capsule().fill(on ? p.buttonFill : p.card))
            .overlay(Capsule().stroke(on ? p.buttonFill : p.divider))
            .contentShape(Capsule())
            // VoiceOver says which are chosen, as the chips of the settings do.
            .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
    }
}

// The search index of the deck learned, made once for its cards and its reference, off the main
// thread: a deck has tens of thousands of headwords.
@MainActor
private enum SearchCache {
    // The repo itself, not its address: a freed one's address may be taken by the next.
    static var last: (repo: Repo, index: SearchCore.Index)?
    static var ijekavian: Ijekavian?
}

// The rows a section shows before "More", and how many more each press shows.
private let sectionRows = 50
private let moreRows = 100

private let typeNames = ["words": "Слова и выражения", "compare": "Похожие слова", "articles": "Статьи"]

// A row of the results.
private struct FoundRow: Identifiable {
    let section: String
    let hit: String
    var id: String { "\(section)|\(hit)" }
}

// Tells ListPlace which row a cell of the list shows.
private struct RowMark: UIViewRepresentable {
    let id: String
    let place: ListPlace

    func makeUIView(context: Context) -> ListPlace.Mark {
        let mark = ListPlace.Mark()
        mark.isUserInteractionEnabled = false
        place.marks.add(mark)
        return mark
    }

    func updateUIView(_ mark: ListPlace.Mark, context: Context) { mark.id = id }
}

// The place in the results. Hits of another deck come in between the others, and the list does not
// promise to keep the row in view: the first whole one is put back where it was. SwiftUI tells neither
// the row nor its place, so both are read from the UIKit list under it, before the change and not
// while SwiftUI draws it: that could lay the list out in the middle.
@MainActor
private final class ListPlace {
    final class Mark: UIView { var id = "" }

    let marks = NSHashTable<Mark>.weakObjects()
    private var seen: (tops: [String: CGFloat], edge: CGFloat, scrolled: Bool)?
    private var kept: (id: String, top: CGFloat, asked: String)?
    // Which run of passes puts the row back: a newer row or run ends the one before it.
    private var run = 0
    private var decks: AnyCancellable?
    private var opened: (asked: String, section: String, rows: Int)?

    // The list and its rows on the screen, each with its distance from the top of the list.
    private func rows() -> (list: UICollectionView, tops: [String: CGFloat])? {
        var list: UICollectionView?
        var tops: [String: CGFloat] = [:]
        for mark in marks.allObjects {
            var view: UIView? = mark
            var cell: UICollectionViewCell?
            while let v = view, !(v is UICollectionView) {
                if let c = v as? UICollectionViewCell { cell = c }
                view = v.superview
            }
            // A cell put away for a later row keeps the mark of the last one.
            guard let found = view as? UICollectionView, let cell, found.visibleCells.contains(cell) else { continue }
            list = found
            tops[mark.id] = cell.frame.minY - found.contentOffset.y
        }
        return list.map { ($0, tops) }
    }

    // Looks before anything of the decks changes: their cards or an index coming in.
    func watch(_ others: OtherDecks) {
        decks = others.objectWillChange.sink { [weak self] _ in MainActor.assumeIsolated { self?.look() } }
    }

    func look() {
        seen = nil
        guard let (list, tops) = rows() else { return }
        let edge = list.adjustedContentInset.top
        seen = (tops, edge, list.contentOffset.y + edge > 1)
    }

    // The row to stay as other hits replace those shown for the same search: the first whole one in
    // view, or the nearest after it that is among the new ones; none when the list is at its top.
    func hold(_ shown: [SearchCore.Section], _ found: [SearchCore.Section], asked: String) {
        kept = nil
        run += 1
        let ids = { (s: SearchCore.Section) in s.hits.map { FoundRow(section: s.id, hit: $0).id } }
        let shown = shown.flatMap(ids), now = Set(found.flatMap(ids))
        guard let seen else { return }
        self.seen = nil
        guard seen.scrolled, let first = seen.tops.filter({ $0.value >= seen.edge - 1 }).min(by: { $0.value < $1.value }),
              let at = shown.firstIndex(of: first.key), let id = shown[at...].first(where: { now.contains($0) }) else { return }
        kept = (id, seen.tops[id] ?? first.value, asked)
        for s in found {
            if let at = ids(s).firstIndex(of: id) { opened = (asked, s.id, at + 1) }
        }
    }

    // The rows a section shows at least: that row is not under "More", if so many came in above it.
    func least(_ section: String, asked: String) -> Int {
        guard let opened, opened.asked == asked, opened.section == section else { return 0 }
        return opened.rows
    }

    // The best hits of another search.
    func toTop() {
        kept = nil
        guard let (list, _) = rows() else { return }
        list.contentOffset.y = -list.adjustedContentInset.top
    }

    // In passes, KeepPlace. A row held for another search is dropped: after a card the same hits are
    // found again, and nothing asks for it.
    func restore(_ proxy: ScrollViewProxy, asked: String) {
        run += 1
        pass(proxy, asked: asked, run: run, keep: KeepPlace(), moving: rows().map { Self.moves($0.list) } ?? false)
    }

    // moving: the list has been on the move since its rows changed, which is no new scroll of the learner's.
    private func pass(_ proxy: ScrollViewProxy, asked: String, run: Int, keep: KeepPlace, moving: Bool) {
        guard run == self.run else { return }
        guard let kept, kept.asked == asked else {
            self.kept = nil
            return
        }
        var keep = keep
        let now = rows(), top = now?.tops[kept.id]
        let moves = now.map { Self.moves($0.list) } ?? false
        let step = keep.next(seen: top != nil, scrolling: !moving && moves)
        switch step {
        case .stop:
            self.kept = nil
            return
        case .place:
            if let list = now?.list, let top {
                let inset = list.adjustedContentInset
                let end = max(-inset.top, list.contentSize.height + inset.bottom - list.bounds.height)
                let y = min(end, max(-inset.top, list.contentOffset.y + top - kept.top))
                if abs(y - list.contentOffset.y) > 0.5 { list.contentOffset.y = y }
            }
        case .scroll:
            proxy.scrollTo(kept.id, anchor: .top)
        }
        now?.list.layoutIfNeeded()
        // The list makes the row in its own time: the next look is a frame later.
        Task { @MainActor [keep] in
            if step == .scroll { try? await Task.sleep(nanoseconds: 16_000_000) }
            pass(proxy, asked: asked, run: run, keep: keep, moving: moving && moves)
        }
    }

    private static func moves(_ list: UICollectionView) -> Bool { list.isDragging || list.isDecelerating }
}

struct SearchScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @ObservedObject private var others = OtherDecks.shared
    @State private var q = ""
    @FocusState private var focused: Bool
    @ObservedObject private var engine = TourEngine.shared
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    // The index of the deck learned; that of another deck is of its cards only and stays with
    // them (OtherDecks.index), which ReciApp holds.
    @State private var index: SearchCore.Index?
    // The Ijekavian spellings, read by the first search and kept.
    @State private var ijekavian = SearchCache.ijekavian
    // The hits with the text, for the query and settings they were found for, and what of these
    // the user asked for.
    @State private var texts: (key: String, asked: String, sections: [SearchCore.Section])?
    @State private var more: [String: Int] = [:]
    // The headword hits of the last query and settings: SwiftUI recomputes the body often, and a
    // search goes through every card.
    @State private var heads = HeadsMemo()
    // The language of the keyboard on screen ("sr-Latn", "ru-RU"), nil when unknown, and the
    // alphabet of the letters shown last (SearchCore.keyAlphabet).
    @State private var layout: String?
    @State private var alphabet = ""

    final class HeadsMemo {
        var key = ""
        var asked = ""
        var sections: [SearchCore.Section] = []
    }

    // Holds the row in view as later hits come in.
    @State private var place = ListPlace()

    private var dir: String {
        SearchCore.effectiveDir(model.prefs.searchDir, model.prefs.searchByMeaning, model.searched.target, model.searched.native)
    }

    private var settings: SearchCore.Settings {
        SearchCore.Settings(learn: model.searched.target, dir: dir, off: Set(SearchCore.offTypes(model.prefs.searchOff)), ijekavian: ijekavian)
    }

    private var typed: String { q.trimmingCharacters(in: .whitespaces) }

    // The decks the direction looks in, that of the pair searched first; those of them not
    // learned, with their cards, once they are in.
    private var decks: [Deck] { SearchCore.searchedDecks(model.searched, dir, Decks.all) }
    private var held: [OtherDecks.Held] { decks.filter { $0.id != model.deck.id }.compactMap { others.held($0.id) } }

    private func indexOf(_ d: Deck) -> SearchCore.Index? { d.id == model.deck.id ? index : others.held(d.id)?.index }

    // Whether the cards of a deck are still loading or being indexed.
    private func onItsWay(_ d: Deck) -> Bool {
        indexOf(d) == nil && (d.id == model.deck.id || others.loading(d.id) || others.held(d.id) != nil)
    }

    // The pair searched first; the deck searched along once its cards are indexed.
    private var indexes: [SearchCore.Index] {
        let decks = self.decks
        return decks.first.map(onItsWay) == false ? decks.compactMap(indexOf) : []
    }

    // What the user asked for, without what only comes in: an index, the Ijekavian spellings.
    private var asked: String {
        "\(model.searched.id)|\(typed)|\(dir)|\(model.prefs.searchOff)|\(model.prefs.searchInText)"
    }

    private var textKey: String {
        let ids = indexes.map { String(ObjectIdentifier($0).hashValue) }.joined(separator: ",")
        return "\(asked)|\(ids)|\(ijekavian != nil)"
    }

    // The headwords and, with «Перевод», the translations are searched at once; the text, after
    // a pause and off the main thread, its hits replacing these when they come. Those found before
    // another deck came in stay until those with it are found: the headwords alone would shorten
    // the list for a while, and it would lose its place.
    private var sections: [SearchCore.Section] {
        let indexes = self.indexes
        if !indexes.isEmpty, let texts, texts.asked == asked { return texts.sections }
        guard !indexes.isEmpty, !typed.isEmpty else { return [] }
        let key = textKey
        if heads.key != key {
            var first = settings
            first.inText = model.prefs.searchInText
            first.skipText = true
            let found = SearchCore.run(indexes, first, typed)
            if heads.asked == asked { place.hold(heads.sections, found, asked: asked) }
            (heads.key, heads.asked, heads.sections) = (key, asked, found)
        }
        return heads.sections
    }

    // Nothing is told while the text is still being searched, nor while a deck is loading or
    // being indexed: its hits may be all there is.
    private var pending: Bool {
        if typed.isEmpty { return false }
        return decks.contains(where: onItsWay) || model.prefs.searchInText && !indexes.isEmpty && texts?.key != textKey
    }

    var body: some View { ScrollViewReader { proxy in screen(proxy) } }

    @ViewBuilder
    private func screen(_ proxy: ScrollViewProxy) -> some View {
        let p = model.palette
        let d = model.searched
        let dir = self.dir
        let off = SearchCore.offTypes(model.prefs.searchOff)
        let inText = model.prefs.searchInText
        // The letters a keyboard lacks are of no use for a query in the native language.
        let rows = dir == d.native ? [] : d.searchLetters(latinFirst: model.prefs.latinFirst)
        let sections = self.sections
        let many = Set(sections.map(\.lang)).count > 1
        VStack(spacing: 0) {
            Header(title: t("Поиск"))
            TextField(dir == d.target ? d.wordHint : dir == d.native ? d.meaningHint : "\(d.wordHint) / \(d.meaningHint)", text: $q)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
                .focused($focused)
                .accessibilityIdentifier("searchField")
                .searchField($q) { focused = true }
                .modifier(KeyboardMemory(focused: focused))
                .padding(.horizontal, 14)
            // The 44pt target of the icon takes 4pt of the paddings on each side, so its circle
            // keeps 14pt from the edge and the chips keep their place. The row keeps its height
            // without the icon too, so what is below does not move on ru → sr.
            let inset: CGFloat = rows.isEmpty ? 0 : 4
            HStack(spacing: 10 - inset) {
                SideScroll(id: "dirs") {
                    // The tour rings the chips, not the empty end of the row on a wide screen.
                    HStack(spacing: 8) {
                        dirChip("", "\(d.target) ⇄ \(d.native)", t("Оба направления"))
                        dirChip(d.target, "\(d.target) → \(d.native)", "\(Decks.name(d.target)) → \(Decks.name(d.native))")
                        dirChip(d.native, "\(d.native) → \(d.target)", "\(Decks.name(d.native)) → \(Decks.name(d.target))")
                    }
                    .tourAnchor("search.dir", label: "\(d.target) ⇄ \(d.native)")
                }
                .accessibilityElement(children: .contain)
                .accessibilityLabel(t("Направление поиска"))
                if !rows.isEmpty { keysToggle.tourAnchor("search.keys") }
            }
            .frame(minHeight: 44)
            .padding(.vertical, 6).padding(.leading, 14).padding(.trailing, 14 - inset)
            SideScroll(id: "types") {
                HStack(spacing: 8) {
                    pairMenu
                    HStack(spacing: 8) {
                        ForEach(SearchCore.types, id: \.self) { type in
                            toggleChip(t(typeNames[type] ?? type), nil, on: !off.contains(type), id: "kind:\(type)") {
                                var now = Set(off)
                                if now.contains(type) { now.remove(type) } else { now.insert(type) }
                                model.set { $0.searchOff = SearchCore.types.filter { now.contains($0) }.joined(separator: ",") }
                            }
                        }
                        toggleChip(t("Перевод"), t("Перевод: искать и в переводах, примерах и тексте статей"), on: inText, id: "inText") {
                            model.set { $0.searchInText.toggle() }
                        }
                    }
                    .tourAnchor("search.types")
                }
                .padding(.horizontal, 14)
            }
            .padding(.bottom, 8)
            List {
                ForEach(sections, id: \.id) { s in
                    let type = t(typeNames[s.type] ?? s.type)
                    let shown = max(sectionRows + (more[s.id] ?? 0), place.least(s.id, asked: asked))
                    Section {
                        // A card can be in two sections, one per language: the row names its section too.
                        ForEach(s.hits.prefix(shown).map { FoundRow(section: s.id, hit: $0) }) { row in
                            hitRow(row.hit).background(RowMark(id: row.id, place: place)).listRowBackground(p.card)
                        }
                        if s.total > shown {
                            Button(t("Ещё %d", s.total - shown)) { more[s.id] = shown - sectionRows + moreRows }
                                .foregroundStyle(p.accent)
                                .listRowBackground(p.card)
                                .accessibilityIdentifier("more:\(s.id)")
                        }
                    } header: {
                        Text(verbatim: "\(many ? "\(Decks.name(s.lang)) · \(type)" : type) · \(s.total)")
                            .accessibilityAddTraits(.isHeader)
                            // The rows below have a fixed size: a larger heading would push them under the keyboard.
                            .dynamicTypeSize(...DynamicTypeSize.xxxLarge)
                            .accessibilityIdentifier("section:\(s.id)")
                    }
                }
            }
            .scrollContentBackground(.hidden)
            .contentMargins(.top, 0, for: .scrollContent)
            // The letters slide in from the right over the results and stay at the top while the
            // results scroll under them. At the top of the list the results start below them, so
            // none is covered for good; the room they leave grows and shrinks as they slide. One
            // row: the alphabet of the last letter typed; in an empty field that of the keyboard. A
            // single row is not one of two alphabets to choose from: it stays.
            .safeAreaInset(edge: .top, spacing: 0) {
                if !rows.isEmpty && model.prefs.searchKeys {
                    let shown = SearchCore.keyAlphabet(layout, q, last: alphabet)
                    keys(rows.filter { rows.count == 1 || shown.isEmpty || rowAlphabet[$0.alphabet] == shown })
                        .transition(.move(edge: .trailing))
                        .onChange(of: shown, initial: true) { _, now in alphabet = now }
                        // VoiceOver reaches the letters before the results they lie over.
                        .accessibilitySortPriority(1)
                }
            }
            .accessibilityElement(children: .contain)
        }
        // UI tests: the sections of the hits, whether the list has made their rows or not, in the
        // value of an element "searchSections" ("sr:words|ru:words"), and how many hits in its
        // label. Over the whole screen, as the marks: one over the list made the tests take the
        // list for the scroll view of the screen.
        .overlay(alignment: .topLeading) {
            #if DEBUG
            if FoundMarks.traced {
                Color.clear.frame(width: 1, height: 1)
                    .accessibilityElement()
                    .accessibilityLabel("\(sections.reduce(0) { $0 + $1.total })")
                    .accessibilityValue(sections.map(\.id).joined(separator: "|"))
                    .accessibilityIdentifier("searchSections")
            }
            #endif
        }
        .background(p.bg.ignoresSafeArea())
        .choiceHost()
        // The keyboard would cover the tips of the tour: it comes when the tour is over.
        .onAppear {
            place.watch(others)
            if engine.running == nil && model.prefs.searchIme { focused = true }
        }
        .onChange(of: engine.running == nil) { _, over in
            if over && router.path.last == .search && model.prefs.searchIme { focused = true }
        }
        // The language of the keyboard: read again at each change of the text and of the keyboard.
        .onChange(of: q, initial: true) { _, _ in layout = KeyboardLanguage.current() }
        .onReceive(NotificationCenter.default.publisher(for: UITextInputMode.currentInputModeDidChangeNotification)) { _ in
            layout = KeyboardLanguage.current()
        }
        // The index of the deck learned, made once and off the main thread.
        .task(id: ObjectIdentifier(model.repo)) {
            let repo = model.repo
            if let last = SearchCache.last, last.repo === repo {
                index = last.index
                return
            }
            let (deck, words, topics) = (model.deck, repo.words, repo.topics)
            let finder = await LemmaCache.searchForms(deck, words, dict: model.dict)
            let built = await Task.detached(priority: .userInitiated) { SearchCore.index(deck, words, topics, forms: { finder?.forms($0) ?? [] }, stemmer: Stem.of(deck.target)) }.value
            // A newer dictionary came meanwhile: its own index is on the way.
            if Task.isCancelled { return }
            SearchCache.last = (repo, built)
            place.look()
            index = built
        }
        .task {
            guard ijekavian == nil else { return }
            let read = await Task.detached(priority: .userInitiated) {
                Bundle.main.url(forResource: "ijekavian", withExtension: "txt").flatMap { try? String(contentsOf: $0, encoding: .utf8) }.map { Ijekavian($0) }
            }.value
            place.look()
            ijekavian = read
            SearchCache.ijekavian = read
        }
        // The indexes of the decks not learned, once their cards are in; made once for them.
        .task(id: held.map { ObjectIdentifier($0) }) { for h in held { _ = await others.index(h, dict: model.dict) } }
        .onChange(of: asked) {
            more = [:]
            DispatchQueue.main.async { place.toTop() }
        }
        // The text: after a pause, off the main thread; a newer query or setting cancels it.
        .task(id: textKey) {
            let indexes = self.indexes
            guard model.prefs.searchInText, !typed.isEmpty, !indexes.isEmpty else { return }
            try? await Task.sleep(nanoseconds: 150_000_000)
            if Task.isCancelled { return }
            let (key, asked, query, settings) = (textKey, self.asked, typed, self.settings)
            var full = settings
            full.inText = true
            // A detached task does not inherit the cancellation of this one: it is passed on.
            let search = Task.detached(priority: .userInitiated) { SearchCore.run(indexes, full, query) { Task.isCancelled } }
            let found = await withTaskCancellationHandler { await search.value } onCancel: { search.cancel() }
            if Task.isCancelled { return }
            // After a card the same hits are found again: no row moves, and none is to be put back.
            if texts?.key != key {
                let shown = sections
                place.look()
                place.hold(shown, found, asked: asked)
            }
            texts = (key, asked, found)
        }
        // Once the list has the new rows.
        .onChange(of: [textKey, texts?.key]) { DispatchQueue.main.async { place.restore(proxy, asked: asked) } }
        // How many were found, told to VoiceOver once typing has paused, not at each letter: each
        // query or setting puts it off, the same count too.
        .task(id: "\(textKey)|\(liveText(sections))") {
            let text = liveText(sections)
            guard !text.isEmpty else { return }
            try? await Task.sleep(nanoseconds: 800_000_000)
            if !Task.isCancelled { AccessibilityNotification.Announcement(text).post() }
        }
    }

    private func liveText(_ sections: [SearchCore.Section]) -> String {
        if typed.isEmpty || pending { return "" }
        let n = sections.reduce(0) { $0 + $1.total }
        return n == 0 ? t("Ничего не найдено") : t("Найдено: %d", n)
    }

    // A choice of direction: one of three, for VoiceOver too. Its arrow stands at the middle of
    // the small letters.
    private func dirChip(_ value: String, _ text: String, _ label: String) -> some View {
        let p = model.palette
        let on = dir == value
        return Button { model.set { $0.searchDir = value } } label: {
            Text(arrowed(text, size: 14, weight: .medium)).font(.ui(14, .medium)).foregroundStyle(on ? p.buttonLabel : p.text)
                .padding(.horizontal, 14).padding(.vertical, 8)
                .background(Capsule().fill(on ? p.buttonFill : p.card))
                .overlay(Capsule().stroke(on ? p.buttonFill : p.divider))
        }
        .accessibilityLabel(label)
        .accessibilityAddTraits(on ? .isSelected : [])
        .accessibilityIdentifier("dir:\(value)")
    }

    // The pair of languages searched: a choice of all, the deck learned when none is picked. In the
    // accent colour while another pair is searched than the one learned.
    private var pairMenu: some View {
        let learned = model.deck
        let on = model.searched.id != learned.id
        let pairs = Decks.searchPairs(learned)
        return ChoiceField(options: pairs.map(pairName), selected: pairs.firstIndex { $0.id == model.searched.id } ?? 0, lead: "globe", on: on) { i in
            // The deck learned is no choice of a pair: the search follows it again.
            model.set { $0.searchPair = pairs[i].id == learned.id ? nil : pairs[i].id }
        }
        .accessibilityLabel(t("Словарь поиска"))
        .accessibilityValue(pairName(model.searched))
        .accessibilityIdentifier("searchPair")
    }

    private func pairName(_ d: Deck) -> String { "\(Decks.name(d.target)) → \(Decks.name(d.native))" }

    // A type of cards, or the text, looked in or not: a switch for VoiceOver. On and off by its
    // colours alone, the text as the types: a tick would make it grow.
    private func toggleChip(_ text: String, _ label: String?, on: Bool, id: String, _ action: @escaping () -> Void) -> some View {
        let p = model.palette
        return Button(action: action) {
            Text(text).font(.ui(14, .medium))
                .foregroundStyle(on ? p.buttonLabel : p.text)
                .padding(.horizontal, 14).padding(.vertical, 8)
                .background(Capsule().fill(on ? p.buttonFill : p.card))
                .overlay(Capsule().stroke(on ? p.buttonFill : p.divider))
        }
        .accessibilityLabel(label ?? text)
        .accessibilityValue(on ? t("Включено") : t("Выключено"))
        .accessibilityAddTraits(.isToggle)
        .accessibilityIdentifier(id)
    }

    // A hit, "deck:key": a word with its translations, a comparison or a note by its title, a
    // section of the reference with its group. A hit of the deck searched along has its direction
    // beside it and opens its card only to look at, in its own languages. What is typed is marked
    // in it as on the card it opens (Shown.marked): in the language and the direction searched, a
    // headword or a title by any number of letters.
    @ViewBuilder
    private func hitRow(_ hit: String) -> some View {
        let p = model.palette
        let colon = hit.firstIndex(of: ":") ?? hit.startIndex
        let deck = String(hit[..<colon]), key = String(hit[hit.index(after: colon)...])
        let foreign = deck != model.deck.id
        let held = foreign ? others.held(deck) : nil
        let sh = Shown(other: held, found: typed)
        let prefs = sh.prefs(model)
        let w = foreign ? held?.byKey[key] : model.repo.word(key)
        if !foreign, key.hasPrefix("topic:"), let tp = model.repo.topic(String(key.dropFirst(6))) {
            let title = grammarMarked(AttributedString(model.prefs.refTitle(tp.title)), tp.title, model, sh, keep: false, head: true)
            Button { router.go(.topic(tp.id, found: typed)) } label: {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.ui(17, .semibold)).foregroundStyle(p.word)
                    Text(model.prefs.refTitle(tp.group)).font(.ui(14)).foregroundStyle(p.secondary)
                }
                .multilineTextAlignment(.leading)
            }
            .traceRowMarks([("hit", title)])
        } else if let w {
            if w.pos == "compare" || w.pos == "note" {
                let title: AttributedString = hitTitle(w, sh, prefs)
                Button { router.go(.detail(w.key, deck: foreign ? deck : nil, found: typed)) } label: {
                    HStack {
                        Text(title).font(.serif(18, .semibold)).foregroundStyle(p.word)
                            .multilineTextAlignment(.leading)
                            .accessibilityIdentifier("hitWord")
                        if let held { deckTag(held.deck) }
                    }
                }
                .traceRowMarks([("hit", title)])
            } else {
                let head = sh.primary(model, w.cyr, head: true)
                let meanings = sh.native(model, w.meanings.joined(separator: " · "))
                Button { router.go(.detail(w.key, deck: foreign ? deck : nil, found: typed)) } label: {
                    VStack(alignment: .leading, spacing: 2) {
                        HStack {
                            Text(head).font(.serif(18, .semibold)).foregroundStyle(p.word)
                                .accessibilityIdentifier("hitWord")
                            if let held { deckTag(held.deck) }
                            Spacer()
                            Text(Labels.levelShort(w.level)).font(.ui(12)).foregroundStyle(p.secondary)
                        }
                        Text(meanings).font(.ui(14)).foregroundStyle(p.secondary)
                    }
                    .multilineTextAlignment(.leading)
                }
                .traceRowMarks([("hit", head), ("hitmeaning", meanings)])
            }
        }
    }

    // The title of a hit of a comparison or a note: a note by its title, a comparison by its meaning
    // in the user's language, else by its words. Out of hitRow: a view builder takes no assignments.
    private func hitTitle(_ w: Word, _ sh: Shown, _ prefs: Prefs) -> AttributedString {
        let meaning = w.meanings.first ?? ""
        if w.pos == "note" { return sh.native(model, w.cyr, head: true) }
        if prefs.native(meaning).isEmpty { return sh.primary(model, w.cyr, head: true) }
        return sh.native(model, meaning, head: true)
    }

    // The direction of the deck of a hit of the deck searched along.
    private func deckTag(_ d: Deck) -> some View {
        let p = model.palette
        return Text(arrowed("\(d.target) → \(d.native)", size: 11, weight: .medium)).font(.ui(11, .medium)).foregroundStyle(p.secondary)
            .padding(.horizontal, 6).padding(.vertical, 1)
            .overlay(Capsule().stroke(p.divider))
            .accessibilityIdentifier("hitDeck")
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
            Image(systemName: "keyboard").font(.system(size: 17)).foregroundStyle(open ? p.buttonLabel : p.secondary)
                .frame(width: 36, height: 36)
                .background(Circle().fill(open ? p.buttonFill : p.card))
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .accessibilityLabel(open ? t("Скрыть буквы") : t("Показать буквы"))
        .accessibilityValue(open ? t("Развёрнуто") : t("Свёрнуто"))
        .accessibilityIdentifier("keysToggle")
    }

    // The rows stand on a card of their own with a shadow; its colours are mixed from those of
    // the theme.
    private func keys(_ rows: [(alphabet: String, letters: [String])]) -> some View {
        let p = model.palette
        return VStack(spacing: 0) {
            // SwiftUI gives no cursor position, so a letter goes at the end, where the typing is.
            // A Cyrillic row is as wide as a phone, or wider: it scrolls.
            ForEach(rows, id: \.alphabet) { row in
                SideScroll(id: "letters:\(row.alphabet)") {
                    HStack(spacing: 6) {
                        Text(row.alphabet).font(.ui(12)).foregroundStyle(p.secondary).frame(width: 64, alignment: .leading)
                        ForEach(row.letters, id: \.self) { letter in
                            // A keyboard put away stays away: the letters can be typed without it.
                            Button { q += letter; if model.prefs.searchIme { focused = true } } label: {
                                Text(letter).font(.ui(18)).foregroundStyle(p.text).frame(width: 40, height: 40)
                                    .background(RoundedRectangle(cornerRadius: 10).fill(p.keysKey))
                            }
                            .accessibilityIdentifier("letter:\(letter)")
                        }
                    }
                    .padding(.horizontal, 10)
                }
                .padding(.vertical, 3)
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("letters:\(row.alphabet)")
            }
        }
        .padding(.top, 5).padding(.bottom, 3)
        .background(RoundedRectangle(cornerRadius: 16).fill(p.keysCard).shadow(color: .black.opacity(0.14), radius: 3, y: 2))
        .padding(.horizontal, 14).padding(.top, 2).padding(.bottom, 10)
        .frame(maxWidth: .infinity)
        // The ground hides the results scrolled under the letters, and keeps a tap beside them
        // from reaching one.
        .background(p.bg)
        .overlay(alignment: .bottom) { Rectangle().fill(p.divider).frame(height: 0.5) }
        .contentShape(Rectangle())
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("searchKeys")
    }

}

// Remembers whether the user put the keyboard away in the search (Prefs.searchIme): with Return,
// the only key of an iPhone that does. It stays away the next time too, until the field or the
// icon of the letters is tapped. Scrolled away, it was in the way of the results only.
private struct KeyboardMemory: ViewModifier {
    @EnvironmentObject var model: AppModel
    let focused: Bool
    // Whether the keyboard covers the screen: of a keyboard of keys only a thin bar may come.
    @State private var up = false

    func body(content: Content) -> some View {
        content
            .onSubmit { if up { model.set { $0.searchIme = false } } }
            .onChange(of: focused) { _, now in if now && !model.prefs.searchIme { model.set { $0.searchIme = true } } }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardDidChangeFrameNotification)) { n in
                guard let frame = n.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect else { return }
                up = UIScreen.main.bounds.intersection(frame).height > 120
            }
    }
}

private let rowAlphabet = ["ћирилица": "cyr", "latinica": "lat"]

// The language of the keyboard on screen, as its tag ("sr-Latn", "ru-RU"), nil when unknown: that
// of the text field being typed in.
@MainActor
enum KeyboardLanguage {
    static func current() -> String? {
        // UI tests: "-uitest-keyboard <tag>" stands for the keyboard; else none is known, as the
        // simulator's says nothing of the phone's.
        let args = ProcessInfo.processInfo.arguments
        if let i = args.firstIndex(of: "-uitest-keyboard") { return i + 1 < args.count ? args[i + 1] : nil }
        if args.contains(where: { $0.hasPrefix("-uitest") }) { return nil }
        FirstResponder.found = nil
        UIApplication.shared.sendAction(#selector(UIResponder.reciFindFirstResponder(_:)), to: nil, from: nil, for: nil)
        return FirstResponder.found?.textInputMode?.primaryLanguage
    }
}

@MainActor
private enum FirstResponder {
    static weak var found: UIResponder?
}

extension UIResponder {
    @objc func reciFindFirstResponder(_ sender: Any?) {
        FirstResponder.found = self
    }
}

struct ListScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    let id: String
    @State private var q = ""
    @FocusState private var focused: Bool
    // The words in a list of marks (starred, «Знаю», «Не знаю») when it opened keep their rows
    // until it is opened again, whatever unstars or unticks them meanwhile, so a slip of the
    // finger is undone in place.
    @State private var opened: Set<String>?
    // A second tap on a tick takes back a slip of the first one only until the list is opened
    // again, not on the way back from a card opened from it.
    @State private var started = false
    // The cards «Очистить» asks about: they are cleared, whatever is starred meanwhile.
    @State private var clearing: Set<String>?
    @State private var asking = false

    var body: some View {
        let p = model.palette
        let favs = id == "M:fav"
        let marks = id.hasPrefix("M:")
        let all = model.repo.words.filter { model.repo.inCategory($0, id) || opened?.contains($0.key) == true }
        let count = all.filter { model.repo.inCategory($0, id) }.count
        let query = q.trimmingCharacters(in: .whitespaces).lowercased()
        let shown = query.isEmpty ? all : all.filter { w in
            let cyr = Translit.plain(w.cyr).lowercased()
            return cyr.contains(query) || Translit.toLatin(cyr).contains(query)
                || w.meanings.contains { Translit.plain($0).lowercased().contains(query) }
        }
        // The targets of the tour: the tick of the first word, the star of the first row.
        let tickKey = shown.first { !$0.isArticle }?.key
        let starKey = shown.first?.key
        let starred = favs ? Set(shown.filter { model.repo.starred($0) }.map(\.key)) : []
        VStack(spacing: 0) {
            Header(title: "\(model.repo.categoryName(id)) · \(count)")
            TextField(t("найти в списке"), text: $q).textInputAutocapitalization(.never).autocorrectionDisabled()
                .focused($focused)
                .searchField($q) { focused = true }.padding(.horizontal, 14)
            List {
                ForEach(shown, id: \.key) { w in
                    Group {
                        // An article has no tick: for it «learnt» means «Не показывать».
                        if favs || !w.isArticle {
                            // A tap in a row of a List fires every button of the row unless each one
                            // keeps to its own frame.
                            HStack(spacing: 4) {
                                Button { router.go(.detail(w.key)) } label: { row(w).contentShape(Rectangle()) }
                                    .buttonStyle(.borderless)
                                // A word ticked or unticked since the list opened keeps its row too.
                                if !w.isArticle {
                                    RowTick(w: w, title: title(w)) { if marks { opened?.insert(w.key) } }
                                        .tourAnchor(w.key == tickKey ? "list.tick" : nil)
                                }
                                // A word starred since the list opened keeps its row too.
                                if favs {
                                    RowStar(w: w, title: title(w)) { opened?.insert(w.key) }
                                        .tourAnchor(w.key == starKey ? "fav.star" : nil)
                                }
                            }
                        } else {
                            Button { router.go(.detail(w.key)) } label: { row(w) }
                        }
                    }
                    .listRowBackground(p.card)
                }
                // After the last card, apart from it and quieter than the button under the list.
                if !starred.isEmpty {
                    Button {
                        clearing = starred
                        asking = true
                    } label: {
                        Text(t("Очистить")).font(.ui(16)).foregroundStyle(p.accent).frame(maxWidth: .infinity, minHeight: 48).contentShape(Rectangle())
                    }
                    .buttonStyle(.borderless)
                    .accessibilityIdentifier("clearFav")
                    .listRowBackground(Color.clear)
                    .listRowSeparator(.hidden)
                }
            }
            .scrollContentBackground(.hidden)
            // The starred cards are a list of one's own: it is learnt on its own straight from the list.
            // While the favourites alone are learned, the button is the way back to the sections
            // before them, even with no favourite left. Chosen by hand they replaced nothing that
            // was kept.
            if favs {
                if !model.repo.favSaved.isEmpty {
                    learnButton(t("Вернуть прежние слова")) { toCard { model.repo.learnFavSaved() } }
                } else if count > 0 && model.repo.learnsFavOnly {
                    learnButton(t("Выбрать слова")) { router.go(.categories) }
                } else if count > 0 {
                    learnButton(t("Учить только их")) { toCard { model.repo.learnFavOnly() } }
                }
            }
        }
        .background(p.bg.ignoresSafeArea())
        .onAppear {
            if marks && opened == nil { opened = Set(all.map(\.key)) }
            if !started {
                started = true
                model.repo.listOpened()
            }
        }
        .alert(question, isPresented: $asking, presenting: clearing) { keys in
            Button(t("Отмена"), role: .cancel) {}
            Button(t("Очистить"), role: .destructive) { clear(keys) }
        } message: { _ in Text(t("Прогресс останется.")) }
    }

    private var question: String {
        let n = clearing?.count ?? 0
        return t("Убрать из избранного %d %s?", n, plural(n, "карточку", "карточки", "карточек"))
    }

    // The rows go at once: a slip was asked about.
    private func clear(_ keys: Set<String>) {
        guard model.clearFavs(keys) else { return }
        let left = Set(model.repo.words.filter { model.repo.starred($0) }.map(\.key))
        opened = left
        UIAccessibility.post(notification: .announcement, argument: "\(model.repo.categoryName(id)) · \(left.count)")
    }

    private func toCard(_ choose: () -> Bool) {
        guard choose() else { return }
        model.syncShowing()
        model.changed()
        router.path.removeAll()
    }

    private func learnButton(_ text: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(text)
                .font(.ui(17, .semibold)).foregroundStyle(model.palette.buttonLabel)
                .frame(maxWidth: .infinity).frame(height: 54)
                .background(Capsule().fill(model.palette.buttonFill))
        }
        .accessibilityIdentifier("learnFav")
        .tourAnchor("fav.learn")
        .padding(14)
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
                    Text(verbatim: w.imported ? w.meanings.joined(separator: " · ") : model.prefs.native(w.meanings.joined(separator: " · "))).font(.ui(14)).foregroundStyle(p.secondary)
                }
            }
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            // A word has its tick beside the row; the dot of «Не знаю» stays before it. An article
            // has no mark: for it «learnt» means «Не показывать».
            let state = model.repo.progress(w).state
            if !w.isArticle && state != Mark.known { StateMark(state: state) }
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

// A row that scrolls sideways and fades out at an edge with more of it beyond, or a chip cut off
// by the screen edge would not tell that the row scrolls. It masks the row rather than paint
// over it, so it fades into whatever the row stands on in any theme, and takes no taps, no room
// and no place with VoiceOver. The fade grows over the first sideFade points of the scroll, so it
// comes and goes with the row instead of popping up.
// UI tests: the edges faded, "start", "end", "start end" or "", read from the value of an
// element "fade:<id>". Without "-uitest…" there is none, and a release build has none at all.
struct SideScroll<Content: View>: View {
    let id: String
    var indicators = false
    @ViewBuilder let content: () -> Content
    // The frames on the screen of the content and of the row. Read as the tour reads its
    // targets, not through a preference: read that way, no row faded on any phone.
    @State private var inner: CGRect = .zero
    @State private var outer: CGRect = .zero

    var body: some View {
        let before = max(0, outer.minX - inner.minX)
        let after = max(0, inner.maxX - outer.maxX)
        let edges = [before > 0.5 ? "start" : nil, after > 0.5 ? "end" : nil].compactMap { $0 }.joined(separator: " ")
        ScrollView(.horizontal, showsIndicators: indicators) {
            content().background(SideFrame(frame: $inner))
        }
        .background(SideFrame(frame: $outer))
        .mask {
            HStack(spacing: 0) {
                LinearGradient(colors: [.clear, .black], startPoint: .leading, endPoint: .trailing).frame(width: min(sideFade, before))
                Color.black
                LinearGradient(colors: [.black, .clear], startPoint: .leading, endPoint: .trailing).frame(width: min(sideFade, after))
            }
        }
        .overlay(alignment: .topLeading) {
            // Gated as the marks are. The label carries both frames, for a failed test to show.
            if FoundMarks.traced {
                Color.clear.frame(width: 1, height: 1)
                    .accessibilityElement()
                    .accessibilityLabel("fade:\(id) content \(sideSpan(inner)) row \(sideSpan(outer))")
                    .accessibilityValue(edges)
                    .accessibilityIdentifier("fade:\(id)")
                    .allowsHitTesting(false)
            }
        }
    }
}

private let sideFade: CGFloat = 24

private func sideSpan(_ f: CGRect) -> String { "\(Int(f.minX.rounded()))..\(Int(f.maxX.rounded()))" }

// Keeps frame at the frame on the screen of the view it is the background of.
struct SideFrame: View {
    @Binding var frame: CGRect

    var body: some View {
        GeometryReader { g in
            let f = g.frame(in: .global)
            Color.clear
                .onAppear { frame = f }
                .onChange(of: f) { _, now in frame = now }
        }
    }
}

// The star of a row in the list of starred cards.
struct RowStar: View {
    @EnvironmentObject var model: AppModel
    let w: Word
    let title: String
    let onTap: () -> Void
    var body: some View {
        let fav = model.repo.starred(w)
        Button {
            onTap()
            model.toggleFav(w)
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

// The tick of a word in a list, green when it is learnt and grey otherwise: a tap learns the
// word, or sends a learnt one back to be recalled.
struct RowTick: View {
    @EnvironmentObject var model: AppModel
    let w: Word
    let title: String
    let onTap: () -> Void
    var body: some View {
        let on = model.repo.progress(w).state == Mark.known
        Button {
            onTap()
            model.setLearned(w, !on)
        } label: {
            Image(systemName: "checkmark").font(.system(size: 15, weight: .bold))
                .foregroundStyle(on ? model.palette.known : model.palette.faint)
                .frame(width: 44, height: 44).contentShape(Rectangle())
                // The button names the tick itself; the symbol under it is left out.
                .accessibilityHidden(true)
        }
        .buttonStyle(.borderless)
        // VoiceOver comes to the ticks one after another: each names its word.
        .accessibilityLabel(t("Выучено: %s", title))
        .accessibilityAddTraits(on ? .isSelected : [])
        .accessibilityIdentifier("rowTick")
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

#if DEBUG
// UI tests: no search index made yet, as at a new start (UITestRestart).
@MainActor
func restartSearchCacheForUITest() {
    SearchCache.last = nil
}
#endif
