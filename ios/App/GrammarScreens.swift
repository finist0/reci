import ReciCore
import SwiftUI

// A text of the reference as Grammar.segments splits it: the language learned ({...}) in the
// word color, an ending after "|" in the accent color, the deck's own language plain; **x** is
// bold. keep shows the stress marks whatever the setting (the topic on them).
func grammarText(_ s: String, prefs: Prefs, palette p: Palette, keep: Bool = false) -> AttributedString {
    var out = AttributedString()
    for seg in prefs.refSegments(s, keep: keep) {
        var a = AttributedString(seg.text)
        switch seg.kind {
        case .p:
            if seg.bold { a.font = .ui(16, .bold) }
        case .t:
            a.foregroundColor = p.word
            a.font = .serif(16, seg.bold ? .bold : .semibold)
        case .e:
            a.foregroundColor = p.accent
            a.font = .serif(16, seg.bold ? .bold : .semibold)
        }
        out += a
    }
    return out
}

// A text of the reference with what the search looked for marked (Shown.found), as on a card:
// its words of the language learned, in { } in the source, are in that language, the rest in
// the deck's own. head: a title, marked by any number of letters.
@MainActor
func grammarMarked(_ a: AttributedString, _ s: String, _ model: AppModel, _ sh: Shown, keep: Bool, head: Bool = false) -> AttributedString {
    guard let q = sh.found, !q.isEmpty else { return a }
    let d = model.deck
    let segs = model.prefs.refSegments(s, keep: keep)
    let shown = segs.map(\.text).joined()
    let braced = segs.map { $0.kind == .p ? $0.text : "{" + $0.text + "}" }.joined()
    var out = a
    markSpans(&out, shown, SearchCore.marks(braced, q, [d.native, d.target], head: head, dir: sh.dir(model), learn: model.searched.target), model.palette.highlight)
    return out
}

// A line of the reference in one language, lang, with what the search looked for marked.
@MainActor
func lineMarked(_ a: AttributedString, lang: String, _ model: AppModel, _ sh: Shown) -> AttributedString {
    guard let q = sh.found, !q.isEmpty else { return a }
    let d = model.deck
    let text = String(a.characters)
    var out = a
    markSpans(&out, text, SearchCore.marks(text, q, [lang, lang == d.target ? d.native : d.target], dir: sh.dir(model), learn: model.searched.target), model.palette.highlight)
    return out
}

struct GrammarScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @State private var chosen: Int?
    @State private var q = ""
    @FocusState private var focused: Bool
    // The phrases have ticks: a second tap on one takes back a slip of the first only until the
    // reference is opened again, not on the way back from a card opened from it.
    @State private var started = false

    // A deck without a reference has the comparisons and the notes only; a patch may bring one.
    private var withGrammar: Bool { model.repo.hasReference }
    private var tab: Int {
        // A tab chosen in another deck may have no place in this one (no phrases in the Russian decks).
        guard let chosen, chosen == 0 ? withGrammar : chosen < 3 || model.repo.words.contains(where: { $0.pos == "phrase" }) else {
            return withGrammar ? 0 : 1
        }
        return chosen
    }

    var body: some View {
        let p = model.palette
        let n = { (pos: String) in model.repo.words.filter { $0.pos == pos }.count }
        VStack(spacing: 0) {
            Header(title: t("Справочник"))
            // Chips that scroll, as on Android: four segments with their counts do not fit a
            // narrow iPhone.
            SideScroll(id: "refTabs") {
                HStack(spacing: 8) {
                    if withGrammar { tabChip(t("Грамматика"), 0) }
                    tabChip(t("Похожие") + " · \(n("compare"))", 1)
                    tabChip(t("Заметки") + " · \(n("note"))", 2)
                    // The Russian decks have no phrases: no empty tab for them.
                    if n("phrase") > 0 { tabChip(t("Выражения") + " · \(n("phrase"))", 3) }
                }
                .tourAnchor("ref.tabs")
                .padding(.horizontal, 14)
            }
            .padding(.bottom, 10)
            if tab > 0 {
                TextField(t("найти по слову или названию"), text: $q).textInputAutocapitalization(.never).autocorrectionDisabled()
                    .focused($focused)
                    .searchField($q) { focused = true }.padding(.horizontal, 14)
            }
            ScrollView {
                // Lazy: the phrases tab lists thousands of cards.
                LazyVStack(alignment: .leading, spacing: 8) {
                    if tab == 0 {
                        ForEach(groups(), id: \.0) { group, topics in
                            GroupTitle(text: model.prefs.refTitle(group))
                            ForEach(topics) { topic in
                                tile(model.prefs.refTitle(topic.title)) { router.go(.topic(topic.id)) }
                                    .accessibilityIdentifier("topic:" + topic.id)
                            }
                        }
                    } else {
                        ForEach(articles()) { w in
                            let state = model.repo.progress(w).state
                            switch w.pos {
                            case "compare":
                                tile(w.meanings.first.map { model.prefs.native($0) } ?? w.cyr) { router.go(.detail(w.key)) }
                            // Of the reference cards only a phrase is learnt: it has a tick, while a
                            // comparison or a note has no mark, as for it «learnt» means «Не показывать».
                            case "phrase":
                                tile(model.prefs.primary(w.cyr), model.prefs.native(w.meanings.first ?? ""),
                                     state: state == Mark.known ? Mark.new : state, tick: w) { router.go(.detail(w.key)) }
                            default:
                                tile(model.prefs.native(w.cyr)) { router.go(.detail(w.key)) }
                            }
                        }
                    }
                }
                .padding(.bottom, 20)
            }
        }
        .background(p.bg.ignoresSafeArea())
        .onAppear {
            if !started {
                started = true
                model.repo.listOpened()
            }
        }
    }

    private func tabChip(_ title: String, _ index: Int) -> some View {
        let p = model.palette, on = tab == index
        return Button { chosen = index; q = "" } label: {
            Text(title).font(.ui(14, .medium)).foregroundStyle(on ? .white : p.text)
                .padding(.horizontal, 14).padding(.vertical, 8)
                .background(Capsule().fill(on ? p.buttonFill : p.card))
                .overlay(Capsule().stroke(on ? p.buttonFill : p.divider))
        }
        .accessibilityIdentifier("tab:\(index)")
        .accessibilityAddTraits(on ? .isSelected : [])
    }

    // A group's topics are not contiguous in the file, so group them before listing.
    private func groups() -> [(String, [GrammarTopic])] {
        var order: [String] = []
        var by: [String: [GrammarTopic]] = [:]
        for t in model.repo.topics {
            if by[t.group] == nil { order.append(t.group) }
            by[t.group, default: []].append(t)
        }
        return order.map { ($0, by[$0]!) }
    }

    private func articles() -> [Word] {
        let q = q.trimmingCharacters(in: .whitespaces).lowercased()
        let pos = ["compare", "note", "phrase"][tab - 1]
        return model.repo.words.filter { $0.pos == pos }.filter { w in
            let cyr = Translit.plain(w.cyr).lowercased()
            return q.isEmpty || cyr.contains(q) || Translit.toLatin(cyr).contains(q)
                || w.meanings.contains { Translit.plain($0).lowercased().contains(q) } || w.related.contains { $0.word.contains(q) }
        }
    }

    // A phrase has its tick beside the button of its tile, inside its card.
    @ViewBuilder
    private func tile(_ title: String, _ subtitle: String = "", state: Int = Mark.new, tick: Word? = nil,
                      _ action: @escaping () -> Void) -> some View {
        if let tick {
            HStack(spacing: 0) {
                Button(action: action) { tileLabel(title, subtitle, state: state, trailing: 4) }
                RowTick(w: tick, title: title) {}.padding(.trailing, 6)
            }
            .background(RoundedRectangle(cornerRadius: 16).fill(model.palette.card))
            .padding(.horizontal, 14)
        } else {
            Button(action: action) {
                tileLabel(title, subtitle, state: state)
                    .background(RoundedRectangle(cornerRadius: 16).fill(model.palette.card))
            }
            .padding(.horizontal, 14)
        }
    }

    private func tileLabel(_ title: String, _ subtitle: String, state: Int, trailing: CGFloat = 16) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(.ui(16)).foregroundStyle(model.palette.text)
                if !subtitle.isEmpty { Text(subtitle).font(.ui(14)).foregroundStyle(model.palette.secondary) }
            }
            .multilineTextAlignment(.leading)
            .frame(maxWidth: .infinity, alignment: .leading)
            StateMark(state: state)
        }
            .padding(.leading, 16).padding(.vertical, 16).padding(.trailing, trailing)
    }
}

struct TopicScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    let id: String
    // What the search that opened the topic looked for, marked in it.
    var found: String?

    private var sh: Shown { Shown(found: found) }
    // The first table wider than the screen, by its block: the tour of an article points at it.
    @State private var wideAt: Int?

    var body: some View {
        let p = model.palette
        let topics = model.repo.topics
        // A topic the reference of the deck lacks, as after a switch to another deck, opens the
        // index rather than an empty screen.
        if let topic = model.repo.topic(id) {
            VStack(spacing: 0) {
                let title = grammarMarked(AttributedString(model.prefs.refTitle(topic.title)), topic.title, model, sh, keep: false, head: true)
                Header(title: model.prefs.refTitle(topic.title), styled: title)
                    .traceMarks("title", title)
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        ForEach(Array(topic.blocks.enumerated()), id: \.offset) { i, b in block(b, at: i) }
                        if let i = topics.firstIndex(where: { $0.id == id }), i + 1 < topics.count {
                            let next = topics[i + 1]
                            Button { router.go(.topic(next.id)) } label: {
                                Text(t("Дальше: %s ›", model.prefs.refTitle(next.title))).font(.ui(16, .semibold)).foregroundStyle(p.accent)
                                    .multilineTextAlignment(.leading)
                            }
                            .padding(.top, 12)
                        }
                    }
                    .padding(.horizontal, 20).padding(.bottom, 24)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .tourScroll()
            }
            .background(p.bg.ignoresSafeArea())
            .environment(\.shown, sh)
            .marksForTests()
            .onChange(of: wideAt) { _, now in if now != nil { TourEngine.shared.wideTable() } }
        } else {
            GrammarScreen()
        }
    }

    @ViewBuilder
    private func block(_ b: GrammarBlock, at i: Int) -> some View {
        let p = model.palette
        let keep = Grammar.keeps(id)
        let text = { (s: String) in
            let a = grammarMarked(grammarText(s, prefs: model.prefs, palette: p, keep: keep), s, model, sh, keep: keep)
            return Text(a).foregroundStyle(p.text).traceMarks("text", a)
        }
        // The language learned first, highlighted and read out in its own voice; the deck's own
        // language under it.
        let ex = b.type == "ex" ? model.prefs.refEx(b, keep: keep) : (first: "", second: "")
        switch b.type {
        case "p":
            text(b.text ?? "").font(.ui(16))
        case "tip":
            text(b.text ?? "").font(.ui(15)).padding(14).frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 14).fill(p.highlight.opacity(0.6)))
        case "list":
            VStack(alignment: .leading, spacing: 6) {
                ForEach(Array((b.items ?? []).enumerated()), id: \.offset) { _, it in
                    HStack(alignment: .top, spacing: 6) { Text("•").foregroundStyle(p.accent); text(it).font(.ui(16)) }
                }
            }
        case "ex":
            // The speaker says the example in the language learned, as on a card; a hold on the
            // example copies it.
            HStack(alignment: .top, spacing: 0) {
                let say = model.prefs.refSay(b)
                if !say.isEmpty { ExampleSpeaker(text: say) }
                VStack(alignment: .leading, spacing: 2) {
                    let first = lineMarked(highlighted(ex.first, p.accent), lang: model.deck.target, model, sh)
                    let second = lineMarked(AttributedString(ex.second), lang: model.deck.native, model, sh)
                    Text(first).font(.serif(17)).foregroundStyle(p.text).traceMarks("example", first)
                    Text(second).font(.ui(14)).foregroundStyle(p.secondary).traceMarks("translation", second)
                }
                .padding(.top, 3)
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                .contentShape(Rectangle())
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("example")
                .copyable(plain(ex.first) + "\n" + ex.second)
            }
        case "table":
            TableBlock(b: b, keep: keep, wide: wideAt == i) { if wideAt == nil || i < wideAt! { wideAt = i } }
        default:
            EmptyView()
        }
    }
}

// A table of an article. One wider than the screen scrolls sideways; it tells so once it keeps
// its width for a moment, as an article may be laid out twice as it opens. The tour of an
// article rings its head, the first wide table's only: a whole table can be taller than a small
// phone, with no room left for the tip.
private struct TableBlock: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.shown) private var sh
    let b: GrammarBlock
    let keep: Bool
    let wide: Bool
    let onWide: () -> Void
    @State private var shown: CGFloat = 0
    @State private var whole: CGFloat = 0
    @State private var head: CGFloat = 0

    // A few points to scroll hide no text, and bring no tour.
    private var hides: Bool { shown > 0 && whole - shown > 6 }

    private func marked(_ s: String) -> AttributedString {
        grammarMarked(grammarText(s, prefs: model.prefs, palette: model.palette, keep: keep), s, model, sh, keep: keep)
    }

    private func text(_ s: String) -> some View {
        let a = marked(s)
        return Text(a).foregroundColor(model.palette.text).traceMarks("cell", a)
    }

    var body: some View {
        let p = model.palette
        ScrollView(.horizontal, showsIndicators: false) {
            Grid(alignment: .leading, horizontalSpacing: 14, verticalSpacing: 8) {
                GridRow {
                    ForEach(Array((b.head ?? []).enumerated()), id: \.offset) { _, h in
                        text(h).font(.ui(13, .semibold)).fixedSize()
                            .background(GeometryReader { g in
                                Color.clear.preference(key: TableHead.self, value: g.frame(in: .named("table")).maxY)
                            })
                    }
                }
                ForEach(Array((b.rows ?? []).enumerated()), id: \.offset) { _, row in
                    GridRow {
                        ForEach(Array(row.enumerated()), id: \.offset) { _, c in text(c).font(.ui(15)).fixedSize() }
                    }
                }
            }
            .padding(12)
            .coordinateSpace(.named("table"))
            .background(GeometryReader { g in Color.clear.onAppear { whole = g.size.width }.onChange(of: g.size.width) { _, w in whole = w } })
        }
        .background(GeometryReader { g in Color.clear.onAppear { shown = g.size.width }.onChange(of: g.size.width) { _, w in shown = w } })
        .onPreferenceChange(TableHead.self) { head = $0 }
        .overlay(alignment: .top) {
            if wide && head > 0 {
                Color.clear.frame(height: head + 6).allowsHitTesting(false).tourAnchor("topic.table")
            }
        }
        .background(RoundedRectangle(cornerRadius: 14).fill(p.card))
        .task(id: hides) {
            guard hides else { return }
            try? await Task.sleep(nanoseconds: 500_000_000)
            if !Task.isCancelled && hides { onWide() }
        }
    }
}

// The bottom of the head of a table, in the coordinates of the table.
private struct TableHead: PreferenceKey {
    static var defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) { value = max(value, nextValue()) }
}
