import ReciCore
import SwiftUI

// {сербский текст} is shown in the chosen script and in the word color, the part after "|" inside
// braces is an ending and gets the accent color; **x** is bold.
func grammarText(_ s: String, prefs: Prefs, palette p: Palette) -> AttributedString {
    var out = AttributedString()
    var bold = false
    var i = s.startIndex
    func piece(_ text: String, _ color: Color? = nil, serif: Bool = false) -> AttributedString {
        var a = AttributedString(text)
        if let color { a.foregroundColor = color }
        if serif { a.font = .serif(16, bold ? .bold : .semibold) } else if bold { a.font = .ui(16, .bold) }
        return a
    }
    while i < s.endIndex {
        if s[i...].hasPrefix("**") {
            bold.toggle()
            i = s.index(i, offsetBy: 2)
        } else if s[i] == "{" {
            let start = s.index(after: i)
            let end = s[start...].firstIndex(of: "}") ?? s.endIndex
            let parts = s[start..<end].split(separator: "|", maxSplits: 1, omittingEmptySubsequences: false).map(String.init)
            out += piece(prefs.primary(parts[0]), p.word, serif: true)
            if parts.count > 1 && !parts[1].isEmpty { out += piece(prefs.primary(parts[1]), p.accent, serif: true) }
            i = end < s.endIndex ? s.index(after: end) : end
        } else {
            var j = i
            while j < s.endIndex && s[j] != "{" && !s[j...].hasPrefix("**") { j = s.index(after: j) }
            out += piece(String(s[i..<j]))
            i = j
        }
    }
    return out
}

struct GrammarScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @State private var chosen: Int?
    @State private var q = ""
    @FocusState private var focused: Bool

    // A deck without a reference has the comparisons and the notes only.
    private var withGrammar: Bool { !model.deck.grammar.isEmpty }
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
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    if withGrammar { tabChip(t("Грамматика"), 0) }
                    tabChip(t("Похожие") + " · \(n("compare"))", 1)
                    tabChip(t("Заметки") + " · \(n("note"))", 2)
                    // The Russian decks have no phrases: no empty tab for them.
                    if n("phrase") > 0 { tabChip(t("Выражения") + " · \(n("phrase"))", 3) }
                }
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
                            GroupTitle(text: group)
                            ForEach(topics) { topic in tile(topic.title) { router.go(.topic(topic.id)) } }
                        }
                    } else {
                        ForEach(articles()) { w in
                            let state = model.repo.progress(w).state
                            switch w.pos {
                            case "compare":
                                tile(w.meanings.first.map { model.prefs.native($0) } ?? w.cyr, state: state) { router.go(.detail(w.key)) }
                            case "phrase":
                                tile(model.prefs.primary(w.cyr), model.prefs.native(w.meanings.first ?? ""), state: state) { router.go(.detail(w.key)) }
                            default:
                                tile(model.prefs.native(w.cyr), state: state) { router.go(.detail(w.key)) }
                            }
                        }
                    }
                }
                .padding(.bottom, 20)
            }
        }
        .background(p.bg.ignoresSafeArea())
    }

    private func tabChip(_ title: String, _ index: Int) -> some View {
        let p = model.palette, on = tab == index
        return Button { chosen = index; q = "" } label: {
            Text(title).font(.ui(14, .medium)).foregroundStyle(on ? .white : p.text)
                .padding(.horizontal, 14).padding(.vertical, 8)
                .background(Capsule().fill(on ? p.accent : p.card))
                .overlay(Capsule().stroke(on ? p.accent : p.divider))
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

    private func tile(_ title: String, _ subtitle: String = "", state: Int = Mark.new, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 10) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.ui(16)).foregroundStyle(model.palette.text)
                    if !subtitle.isEmpty { Text(subtitle).font(.ui(14)).foregroundStyle(model.palette.secondary) }
                }
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
                StateMark(state: state)
            }
                .padding(16)
                .background(RoundedRectangle(cornerRadius: 16).fill(model.palette.card))
        }
        .padding(.horizontal, 14)
    }
}

struct TopicScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    let id: String

    var body: some View {
        let p = model.palette
        let topics = model.repo.topics
        VStack(spacing: 0) {
            if let topic = model.repo.topic(id) {
                Header(title: topic.title)
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        ForEach(Array(topic.blocks.enumerated()), id: \.offset) { _, b in block(b) }
                        if let i = topics.firstIndex(where: { $0.id == id }), i + 1 < topics.count {
                            let next = topics[i + 1]
                            Button { router.go(.topic(next.id)) } label: {
                                Text(t("Дальше: %s ›", next.title)).font(.ui(16, .semibold)).foregroundStyle(p.accent)
                                    .multilineTextAlignment(.leading)
                            }
                            .padding(.top, 12)
                        }
                    }
                    .padding(.horizontal, 20).padding(.bottom, 24)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            } else {
                Header(title: "")
                Spacer()
            }
        }
        .background(p.bg.ignoresSafeArea())
    }

    @ViewBuilder
    private func block(_ b: GrammarBlock) -> some View {
        let p = model.palette
        let text = { (s: String) in Text(grammarText(s, prefs: model.prefs, palette: p)).foregroundStyle(p.text) }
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
            Button { model.speech.speak(plain(b.sr ?? "")) } label: {
                VStack(alignment: .leading, spacing: 2) {
                    Text(highlighted(model.prefs.primary(b.sr ?? ""), p.accent)).font(.serif(17)).foregroundStyle(p.text)
                    Text(b.ru ?? "").font(.ui(14)).foregroundStyle(p.secondary)
                }
                .multilineTextAlignment(.leading)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
        case "table":
            ScrollView(.horizontal, showsIndicators: false) {
                Grid(alignment: .leading, horizontalSpacing: 14, verticalSpacing: 8) {
                    GridRow {
                        ForEach(Array((b.head ?? []).enumerated()), id: \.offset) { _, h in
                            text(h).font(.ui(13, .semibold)).fixedSize()
                        }
                    }
                    ForEach(Array((b.rows ?? []).enumerated()), id: \.offset) { _, row in
                        GridRow {
                            ForEach(Array(row.enumerated()), id: \.offset) { _, c in text(c).font(.ui(15)).fixedSize() }
                        }
                    }
                }
                .padding(12)
            }
            .background(RoundedRectangle(cornerRadius: 14).fill(p.card))
        default:
            EmptyView()
        }
    }
}
