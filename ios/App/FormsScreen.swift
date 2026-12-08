import ReciCore
import SwiftUI

// The forms of a noun (ui/FormsScreen.kt, formsScreen in web/js/ui.js): its cases in both numbers
// with нов in agreement, the question of each case and the word that typically governs it, the
// forms after the numbers, and the topics of the reference that explain them.
struct FormsScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    let key: String
    // The case whose popup is open, and the width of the table, which sets the size of the forms.
    @State private var open: String?
    @State private var tableWidth: CGFloat = 0

    static let caseNames = ["nom": "именительный", "gen": "родительный", "dat": "дательный", "acc": "винительный",
                            "voc": "звательный", "ins": "творительный", "loc": "местный"]
    // The table names a case short; a tap on the name opens its full name, its question in
    // Serbian and in the user's language and the article on the cases. VoiceOver reads the full
    // name.
    static let caseShort = ["nom": "им.", "gen": "род.", "dat": "дат.", "acc": "вин.", "voc": "зв.", "ins": "твор.", "loc": "местн."]
    static let caseTitles = ["nom": "Именительный падеж", "gen": "Родительный падеж", "dat": "Дательный падеж",
                             "acc": "Винительный падеж", "voc": "Звательный падеж", "ins": "Творительный падеж", "loc": "Местный падеж"]
    // The question of the table in Russian, which ui.json gives in the other languages; the
    // vocative asks none and says what it is for.
    static let caseQuestions = ["ко? шта?": "кто? что?", "кога? чега?": "кого? чего?", "коме? чему?": "кому? чему?",
                                "кога? шта?": "кого? что?", "чиме?": "чем?", "с ким?": "с кем?", "о коме? о чему?": "о ком? о чём?"]
    static let caseTopic = "cases"
    private static let caseColumn: CGFloat = 56
    private static let cellPad: CGFloat = 5
    private static let formPoints: CGFloat = 17
    private static let formMinPoints: CGFloat = 12

    var body: some View {
        let p = model.palette
        let prefs = model.prefs
        VStack(spacing: 0) {
            if let w = model.repo.word(key), let forms = model.repo.formsOf(w) {
                Header(title: prefs.primary(w.cyr))
                ScrollView {
                    VStack(alignment: .leading, spacing: 14) {
                        VStack(alignment: .leading, spacing: 4) {
                            GramLine(w: w)
                            if forms.irregular {
                                Text(t("особое склонение") + special(forms)).font(.ui(14)).foregroundStyle(p.secondary)
                                    .accessibilityIdentifier("forms-irregular")
                            }
                        }
                        table(forms)
                        if let c = forms.count {
                            SectionLabel(text: t("Счёт"))
                            VStack(alignment: .leading, spacing: 4) {
                                countRow("1", c.one)
                                if c.collective {
                                    countRow("2 / 3 / 4", "двојица / тројица / четворица " + c.few)
                                } else {
                                    countRow("2–4", c.few)
                                }
                                countRow("5+", c.many)
                            }
                        }
                        let links = model.repo.formsLinksFor(w)
                        if !links.isEmpty {
                            VStack(alignment: .leading, spacing: 8) {
                                ForEach(links, id: \.self) { id in TopicLink(id: id) }
                            }
                        }
                    }
                    .padding(.horizontal, 16).padding(.bottom, 24)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
                .tourScroll()
            } else {
                Header(title: "")
                Spacer()
            }
        }
        .background(p.bg.ignoresSafeArea())
    }

    // The questions line of a case: the Serbian one, then the user's, once where they are the same
    // (a Serbian interface).
    static func questions(_ q: String, primary: (String) -> String) -> String {
        if q.isEmpty { return t("обращение") }
        guard let own = caseQuestions[q].map({ t($0) }), own != q else { return primary(q) }
        return primary(q) + " — " + own
    }

    // The size of the forms: a form longer than its column, such as градовима on a small phone,
    // makes the forms of the table smaller, all alike, down to formMinPoints; one too long even
    // then breaks where it must.
    private func formSize(_ rows: [Forms.TableRow], numbers: Int) -> CGFloat {
        guard tableWidth > 0, numbers > 0, let font = UIFont.serif(Self.formPoints, .semibold) else { return Self.formPoints }
        let room = (tableWidth - 16 - Self.caseColumn) / CGFloat(numbers) - 2 * Self.cellPad
        let widest = rows.flatMap { [$0.sg, $0.pl].compactMap { $0 } }
            .flatMap { model.prefs.primary($0.noun).components(separatedBy: " / ") }
            .map { ($0 as NSString).size(withAttributes: [.font: font]).width }.max() ?? 0
        if widest <= room { return Self.formPoints }
        return max(Self.formMinPoints, (Self.formPoints * room / widest * 2).rounded(.down) / 2)
    }

    // A row per case: the short name of the case, a button of its own, then the phrases of the
    // numbers the noun has as one accessibility element, which the UI tests read whole. The row
    // of the case open is yellow: the colour of «не уверен» mixed into the card, so that the
    // words keep their contrast in a dark theme too.
    private func table(_ forms: Forms.Paradigm) -> some View {
        let p = model.palette
        let rows = model.repo.formsTable(forms)
        let numbers = [forms.sg, forms.pl].compactMap { $0 }.count
        let size = formSize(rows, numbers: numbers)
        return VStack(alignment: .leading, spacing: 4) {
            HStack(alignment: .firstTextBaseline, spacing: 0) {
                Color.clear.frame(width: Self.caseColumn, height: 1)
                if forms.sg != nil {
                    Text(t("ед. ч.")).font(.ui(13, .semibold)).foregroundStyle(p.secondary)
                        .padding(.horizontal, Self.cellPad).frame(maxWidth: .infinity, alignment: .leading)
                }
                if forms.pl != nil {
                    Text(forms.pluralCollective ? t("мн. ч.") + " (" + t("собир.") + ")" : t("мн. ч."))
                        .font(.ui(13, .semibold)).foregroundStyle(p.secondary)
                        .padding(.horizontal, Self.cellPad).frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            ForEach(Array(rows.enumerated()), id: \.element.caseName) { i, r in
                HStack(alignment: .center, spacing: 0) {
                    // The target of the tour marks the name with its popover, not inside it: on
                    // iOS 26 a probe under the popover's source never appeared.
                    caseName(r).tourAnchor(i == 0 ? "forms.case" : nil)
                    HStack(alignment: .bottom, spacing: 0) {
                        if forms.sg != nil { phrase(r.sg, size) }
                        if forms.pl != nil { phrase(r.pl, size) }
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityAddTraits(open == r.caseName ? .isSelected : [])
                    .accessibilityIdentifier("forms-" + r.caseName)
                }
                .background(RoundedRectangle(cornerRadius: 8).fill(open == r.caseName ? blend(p.card, markUnsure, 0.3) : .clear))
            }
        }
        .padding(8)
        .background(RoundedRectangle(cornerRadius: 14).fill(p.card))
        .background(GeometryReader { g in
            Color.clear
                .onAppear { tableWidth = g.size.width }
                .onChange(of: g.size.width) { _, w in tableWidth = w }
        })
    }

    // The short name of a case and the popup it opens: a tap outside the popup closes it.
    private func caseName(_ r: Forms.TableRow) -> some View {
        let c = r.caseName
        return Button { open = open == c ? nil : c } label: {
            Text(t(Self.caseShort[c] ?? c)).font(.ui(13, .semibold)).underline(true, pattern: .dot)
                .foregroundStyle(model.palette.secondary).lineLimit(1).fixedSize()
                .padding(.horizontal, Self.cellPad)
                .frame(width: Self.caseColumn, alignment: .leading).frame(minHeight: 44)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(t(Self.caseNames[c] ?? c))
        .accessibilityIdentifier("forms-case-" + c)
        .popover(isPresented: Binding(get: { open == c }, set: { if !$0 && open == c { open = nil } }), arrowEdge: .top) {
            popup(r).presentationCompactAdaptation(.popover)
        }
    }

    private func popup(_ r: Forms.TableRow) -> some View {
        let p = model.palette
        return VStack(alignment: .leading, spacing: 4) {
            Text(t(Self.caseTitles[r.caseName] ?? r.caseName)).font(.ui(15, .semibold)).foregroundStyle(p.text)
                .accessibilityAddTraits(.isHeader)
            Text(Self.questions(r.question, primary: model.prefs.primary)).font(.ui(14)).foregroundStyle(p.secondary)
                .fixedSize(horizontal: false, vertical: true)
            if let topic = model.repo.topic(Self.caseTopic) {
                LinkChip(title: "§ " + model.prefs.refTitle(topic.title)) {
                    open = nil
                    DispatchQueue.main.async { router.go(.topic(Self.caseTopic)) }
                }
                .padding(.top, 4)
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 10)
        .frame(maxWidth: 280, alignment: .leading)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("forms-popup")
    }

    // The hint words small above, the noun under them; VoiceOver reads them as one phrase, the
    // hint words first: без нове куће.
    private func phrase(_ x: Forms.Phrase?, _ size: CGFloat) -> some View {
        let p = model.palette, prefs = model.prefs
        let ctx = x.map { [$0.before, $0.adj].filter { !$0.isEmpty }.map(prefs.primary).joined(separator: " ") } ?? ""
        let noun = x.map { prefs.primary($0.noun) } ?? ""
        return VStack(alignment: .leading, spacing: 0) {
            if !ctx.isEmpty { Text(ctx).font(.serif(12)).foregroundStyle(p.secondary) }
            if !noun.isEmpty { Text(noun).font(.serif(size, .semibold)).foregroundStyle(p.text).fixedSize(horizontal: false, vertical: true) }
        }
        .padding(.horizontal, Self.cellPad).padding(.vertical, 4)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel([ctx, noun].filter { !$0.isEmpty }.joined(separator: " "))
    }

    // A colour t of the way from a to b.
    private func blend(_ a: Color, _ b: Color, _ t: CGFloat) -> Color {
        var (r1, g1, b1, a1, r2, g2, b2, a2): (CGFloat, CGFloat, CGFloat, CGFloat, CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0, 0, 0, 0, 0)
        UIColor(a).getRed(&r1, green: &g1, blue: &b1, alpha: &a1)
        UIColor(b).getRed(&r2, green: &g2, blue: &b2, alpha: &a2)
        return Color(red: r1 + (r2 - r1) * t, green: g1 + (g2 - g1) * t, blue: b1 + (b2 - b1) * t)
    }

    // What makes an irregular word irregular: its special cell, as ": мн. ч. браћа".
    private func special(_ forms: Forms.Paradigm) -> String {
        guard let parts = forms.special?.split(separator: ".").map(String.init) else { return "" }
        let cell = (parts[1] == "sg" ? forms.sg : forms.pl)![parts[0]]!
        let label = parts[0] == "nom" && parts[1] == "pl" ? t("мн. ч.")
            : t(Self.caseNames[parts[0]] ?? parts[0]) + (parts[1] == "pl" ? " " + t("мн. ч.") : "")
        return ": " + label + " " + model.prefs.primary(cell.joined(separator: " / "))
    }

    private func countRow(_ n: String, _ form: String) -> some View {
        HStack(spacing: 10) {
            Text(n).font(.ui(14, .semibold)).foregroundStyle(model.palette.secondary).frame(minWidth: 40, alignment: .leading)
            Text(model.prefs.primary(form)).font(.serif(16)).foregroundStyle(model.palette.text)
        }
    }
}
