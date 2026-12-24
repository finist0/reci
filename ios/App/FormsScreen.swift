import ReciCore
import SwiftUI

// The table of forms of a word (ui/FormsScreen.kt, formsScreen in web/js/ui.js), by its part of
// speech: the cases of a noun in both numbers with нов in agreement, the question of each case and
// the word that typically governs it, the forms after the numbers; the cases, comparison and adverb
// of an adjective; the tenses and moods of a verb; each with the topics of the reference that
// explain them.
struct FormsScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    let key: String
    // The case whose popup is open, and the width of the table, which sets the size of the forms.
    @State private var open: String?
    @State private var tableWidth: CGFloat = 0
    // UI tests: the hint gaps of the phrases on screen (HintGaps).
    @State private var hintGaps: [CGFloat] = []

    static let caseNames = ["nom": "именительный", "gen": "родительный", "dat": "дательный", "acc": "винительный",
                            "voc": "звательный", "ins": "творительный", "loc": "местный", "prep": "предложный"]
    // The table names a case short; a tap on the name opens its full name, its question in
    // Serbian and in the user's language and the article on the cases. VoiceOver reads the full
    // name.
    static let caseShort = ["nom": "им.", "gen": "род.", "dat": "дат.", "acc": "вин.", "voc": "зв.", "ins": "твор.", "loc": "местн.",
                            "prep": "предл."]
    static let caseTitles = ["nom": "Именительный падеж", "gen": "Родительный падеж", "dat": "Дательный падеж",
                             "acc": "Винительный падеж", "voc": "Звательный падеж", "ins": "Творительный падеж", "loc": "Местный падеж"]
    // The question of the table in Russian, which ui.json gives in the other languages; the
    // vocative asks none and says what it is for.
    static let caseQuestions = ["ко? шта?": "кто? что?", "кога? чега?": "кого? чего?", "коме? чему?": "кому? чему?",
                                "кога? шта?": "кого? что?", "чиме?": "чем?", "с ким?": "с кем?", "о коме? о чему?": "о ком? о чём?"]
    static let caseTopic = "cases"
    fileprivate static let caseColumn: CGFloat = 56
    fileprivate static let cellPad: CGFloat = 5
    private static let formPoints: CGFloat = 17
    private static let formMinPoints: CGFloat = 12

    var body: some View {
        let p = model.palette
        let prefs = model.prefs
        let repo = model.repo
        VStack(spacing: 0) {
            if let w = repo.word(key), let a = repo.adjFormsOf(w) {
                Header(title: prefs.primary(w.cyr))
                ScrollView { AdjForms(w: w, a: a).padding(.horizontal, 20).padding(.bottom, 24).frame(maxWidth: 640, alignment: .leading) }
            } else if let w = repo.word(key), let v = repo.verbFormsOf(w) {
                Header(title: prefs.primary(w.cyr))
                ScrollView { VerbForms(w: w, v: v).padding(.horizontal, 20).padding(.bottom, 24).frame(maxWidth: 640, alignment: .leading) }
            } else if let w = repo.word(key), let tb = repo.storedOf(w) {
                Header(title: prefs.primary(w.cyr))
                ScrollView { StoredForms(w: w, tb: tb).padding(.horizontal, 20).padding(.bottom, 24).frame(maxWidth: 640, alignment: .leading) }
            } else if let w = repo.word(key), repo.russianKeys != nil, repo.hasTable(w) {
                Header(title: prefs.primary(w.cyr))
                ScrollView { RussianForms(w: w).padding(.horizontal, 20).padding(.bottom, 24).frame(maxWidth: 640, alignment: .leading) }
            } else if let w = repo.word(key), let forms = repo.formsOf(w) {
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
                        let links = repo.formsLinksFor(w)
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

    // The size of the forms of the table: a form longer than its column, such as градовима on a
    // small phone, makes them smaller (fittedPoints).
    private func formSize(_ rows: [Forms.TableRow], numbers: Int) -> CGFloat {
        guard tableWidth > 0, numbers > 0 else { return Self.formPoints }
        let room = (tableWidth - 16 - Self.caseColumn) / CGFloat(numbers) - 2 * Self.cellPad
        let forms = rows.flatMap { [$0.sg, $0.pl].compactMap { $0 } }
            .flatMap { model.prefs.primary($0.noun).components(separatedBy: " / ") }
        return Self.fittedPoints(forms.map { ($0, room) }, Self.formPoints, .semibold).size
    }

    // The size at which each of the forms fits its room: the full one, or less where one is too wide,
    // all alike, down to formMinPoints; one too long even then (fits is false) breaks where it must.
    fileprivate static func fittedPoints(_ forms: [(form: String, room: CGFloat)], _ full: CGFloat, _ weight: Font.Weight) -> (size: CGFloat, fits: Bool) {
        guard let font = UIFont.serif(full, weight) else { return (full, true) }
        // The width of the form that fills its room the most, as a part of that room.
        let fill = forms.map { ($0.form as NSString).size(withAttributes: [.font: font]).width / max($0.room, 1) }.max() ?? 0
        if fill <= 1 { return (full, true) }
        let size = (full / fill * 2).rounded(.down) / 2
        return (max(formMinPoints, size), size >= formMinPoints)
    }

    // A row per case: the short name of the case, a button of its own, then the phrases of the
    // numbers the noun has as one accessibility element, which the UI tests read whole. A line
    // over each row, the first one under the names of the numbers, lets the eye follow a case
    // across. The row of the case open is yellow: the colour of «не уверен» mixed into the card,
    // so that the words keep their contrast in a dark theme too.
    private func table(_ forms: Forms.Paradigm) -> some View {
        let p = model.palette
        let rows = model.repo.formsTable(forms)
        let numbers = [forms.sg, forms.pl].compactMap { $0 }.count
        let size = formSize(rows, numbers: numbers)
        return VStack(alignment: .leading, spacing: 0) {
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
            .padding(.bottom, 6)
            ForEach(Array(rows.enumerated()), id: \.element.caseName) { i, r in
                RowLine(id: "forms-line-" + r.caseName)
                HStack(alignment: .center, spacing: 0) {
                    // The target of the tour marks the name with its popover, not inside it: on
                    // iOS 26 a probe under the popover's source never appeared.
                    caseName(r).tourAnchor(i == 0 ? "forms.case" : nil)
                    HStack(alignment: .bottom, spacing: 0) {
                        if forms.sg != nil { Phrase(x: r.sg, size: size) }
                        if forms.pl != nil { Phrase(x: r.pl, size: size) }
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityAddTraits(open == r.caseName ? .isSelected : [])
                    .accessibilityIdentifier("forms-" + r.caseName)
                }
                .background(Rectangle().fill(open == r.caseName ? blend(p.card, markUnsure, 0.3) : .clear))
            }
        }
        .padding(8)
        .background(RoundedRectangle(cornerRadius: 14).fill(p.card))
        .onPreferenceChange(HintGaps.self) { hintGaps = $0 }
        .overlay(alignment: .topLeading) {
            // Gated as the marks are, and outside the rows, which read as one element each.
            if FoundMarks.traced {
                Color.clear.frame(width: 1, height: 1)
                    .accessibilityElement()
                    .accessibilityLabel("forms-hint-gaps")
                    .accessibilityValue(hintGaps.map { String(format: "%.3f", $0) }.joined(separator: " "))
                    .accessibilityIdentifier("forms-hint-gaps")
                    .allowsHitTesting(false)
            }
        }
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

// The line between the rows of a table: the secondary text faint over whatever is under it, so it
// reads alike on the tables of the light themes, the dark ones and the winter ones; the divider of
// the theme hardly shows on the tint of a table. VoiceOver skips it; the UI tests find it by its
// id, which it has only under "-uitest...".
private struct RowLine: View {
    @EnvironmentObject var model: AppModel
    let id: String

    var body: some View {
        let line = Rectangle().fill(model.palette.secondary.opacity(0.18)).frame(maxWidth: .infinity).frame(height: 1)
        if FoundMarks.traced {
            line.accessibilityElement().accessibilityIdentifier(id)
        } else {
            line.accessibilityHidden(true)
        }
    }
}

// UI tests: from the baseline of the hint words to that of the form, over the size of the form,
// for each phrase with hint words.
private struct HintGaps: PreferenceKey {
    static var defaultValue: [CGFloat] = []
    static func reduce(value: inout [CGFloat], nextValue: () -> [CGFloat]) { value += nextValue() }
}

// The hint words small above, the noun under them; VoiceOver reads them as one phrase, the hint
// words first: без нове куће. The natural lines of Literata are much taller than its letters, so
// the hint words would stand a good way above the form: the lines are drawn together until the
// baselines are as far apart as lines of 1.1 and 1.2 of the sizes would set them, each shared
// above and below its baseline as the font shares its height, as FormsScreen.kt and
// web/style.css set them.
private struct Phrase: View {
    @EnvironmentObject var model: AppModel
    let x: Forms.Phrase?
    let size: CGFloat
    // The frames of the hint words and of the form, for the UI tests.
    @State private var hint: CGRect = .zero
    @State private var form: CGRect = .zero

    var body: some View {
        let p = model.palette, prefs = model.prefs
        let ctx = x.map { [$0.before, $0.adj].filter { !$0.isEmpty }.map(prefs.primary).joined(separator: " ") } ?? ""
        let noun = x.map { prefs.primary($0.noun) } ?? ""
        let fonts = (UIFont.serif(12), UIFont.serif(size, .semibold))
        return VStack(alignment: .leading, spacing: spacing(fonts.0, fonts.1)) {
            if !ctx.isEmpty { Text(ctx).font(.serif(12)).foregroundStyle(p.secondary).background(frameOf($hint)) }
            if !noun.isEmpty {
                Text(noun).font(.serif(size, .semibold)).foregroundStyle(p.text).fixedSize(horizontal: false, vertical: true)
                    .background(frameOf($form))
            }
        }
        .padding(.horizontal, FormsScreen.cellPad).padding(.vertical, 6)
        .frame(maxWidth: .infinity, alignment: .leading)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel([ctx, noun].filter { !$0.isEmpty }.joined(separator: " "))
        .preference(key: HintGaps.self, value: gap(fonts.0, fonts.1, ctx.isEmpty || noun.isEmpty))
    }

    private func spacing(_ h: UIFont?, _ f: UIFont?) -> CGFloat {
        guard let h, let f else { return 0 }
        let share = f.ascender / (f.ascender - f.descender)
        let tight = (1 - share) * h.pointSize * 1.1 + share * f.pointSize * 1.2
        return tight - (-h.descender + h.leading + f.ascender)
    }

    private func gap(_ h: UIFont?, _ f: UIFont?, _ none: Bool) -> [CGFloat] {
        guard FoundMarks.traced, !none, let h, let f, hint != .zero, form != .zero else { return [] }
        return [((form.minY + f.ascender) - (hint.minY + h.ascender)) / f.pointSize]
    }

    @ViewBuilder private func frameOf(_ frame: Binding<CGRect>) -> some View {
        if FoundMarks.traced { SideFrame(frame: frame) }
    }
}

// A topic of the reference under a part of a table, where the deck's reference has it.
private struct TableLink: View {
    @EnvironmentObject var model: AppModel
    let id: String?
    var body: some View {
        if let id, model.repo.topic(id) != nil {
            TopicLink(id: id).accessibilityIdentifier("forms-topic-" + id)
        }
    }
}

private let genderNames = ["m": "м. р.", "n": "ср. р.", "f": "ж. р."]

// The forms of an adjective: its two aspects, the cases of each number with the forms that repeat
// shown once, the agreement with a noun of each gender, the comparison and the adverb, each part
// with the topic of the reference that explains it.
private struct AdjForms: View {
    @EnvironmentObject var model: AppModel
    let w: Word
    let a: Forms.Adjective

    var body: some View {
        let p = model.palette
        let prefs = model.prefs
        if let tb = model.repo.adjTable(a) {
            let thing = tb.agreeSg[0][1]
            VStack(alignment: .leading, spacing: 14) {
                GramLine(w: w)
                VStack(alignment: .leading, spacing: 4) {
                    if let short = a.short { aspect(short, "\(thing) је \(short)", t("краткая форма")).accessibilityIdentifier("forms-short") }
                    if let long = a.long { aspect(long, "\(long) \(thing)", t("полная форма")).accessibilityIdentifier("forms-long") }
                }
                number("sg", t("Единственное число"), tb.sg, (thing, tb.living))
                number("pl", t("Множественное число"), tb.pl, (thing, tb.living))
                VStack(alignment: .leading, spacing: 4) {
                    SectionLabel(text: t("Согласование"))
                    agree(tb.agreeSg).accessibilityIdentifier("forms-agree-sg")
                    agree(tb.agreePl).accessibilityIdentifier("forms-agree-pl")
                }
                TableLink(id: "adjectives")
                if let comp = a.comp, let sup = a.sup {
                    VStack(alignment: .leading, spacing: 4) {
                        SectionLabel(text: t("Степени сравнения"))
                        let line: String = comp.joined(separator: " / ") + " — " + sup.joined(separator: " / ")
                        Text(prefs.primary(line))
                            .font(.serif(16)).foregroundStyle(p.text).accessibilityIdentifier("forms-comp")
                    }
                }
                if let adverb = a.adverb {
                    VStack(alignment: .leading, spacing: 4) {
                        SectionLabel(text: t("Наречие"))
                        Text(prefs.primary(adverbLine(adverb, a.adverbComp)))
                            .font(.serif(16)).foregroundStyle(p.text).accessibilityIdentifier("forms-adverb")
                    }
                }
                if a.comp != nil || a.adverb != nil { TableLink(id: "comparison") }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
    }

    // The adverb and, where it is compared, its comparative and superlative: брзо — брже — најбрже.
    private func adverbLine(_ adverb: [String], _ comp: [String]?) -> String {
        var out: String = adverb.joined(separator: " / ")
        if let comp {
            out += " — " + comp.joined(separator: " / ")
            out += " — " + comp.map { "нај" + $0 }.joined(separator: " / ")
        }
        return out
    }

    // An aspect: its form, an example and its name (нов  град је нов  краткая форма).
    private func aspect(_ form: String, _ example: String, _ name: String) -> some View {
        let p = model.palette, prefs = model.prefs
        return (Text(prefs.primary(form)).font(.serif(16, .semibold)).foregroundColor(p.text)
            + Text("  " + prefs.primary(example)).font(.serif(16)).foregroundColor(p.secondary)
            + Text("  " + name).font(.ui(13)).foregroundColor(p.secondary))
    }

    private func agree(_ pairs: [[String]]) -> some View {
        let p = model.palette, prefs = model.prefs
        var out = Text("")
        for (i, pair) in pairs.enumerated() {
            if i > 0 { out = out + Text(" · ").foregroundColor(p.secondary) }
            out = out + Text(prefs.primary(pair[0])).font(.serif(16, .semibold)).foregroundColor(p.text)
                + Text(" " + prefs.primary(pair[1])).font(.serif(16)).foregroundColor(p.secondary)
        }
        return out
    }

    // One number: the names of the cases of a row on a line of their own, so the forms below them
    // have the width of the table; a cell spans the genders that share it, and the masculine
    // accusative has its form for a thing and for a living being (нови (град), новог (брата)). Each
    // row is one accessibility element, with a line over it.
    private func number(_ num: String, _ title: String, _ rows: [Forms.AdjRow], _ nouns: (String, String)) -> some View {
        let p = model.palette
        return VStack(alignment: .leading, spacing: 6) {
            SectionLabel(text: title)
            VStack(alignment: .leading, spacing: 8) {
                HStack(spacing: 4) {
                    ForEach(["m", "n", "f"], id: \.self) { g in
                        Text(t(genderNames[g]!)).font(.ui(13, .semibold)).foregroundStyle(p.secondary)
                            .padding(.horizontal, 6).frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                ForEach(rows, id: \.cases) { r in
                    // A line over each row, never between its names and its forms.
                    RowLine(id: "forms-\(num)-line-" + r.cases.joined(separator: "-"))
                    VStack(alignment: .leading, spacing: 4) {
                        Text(r.cases.map { t(FormsScreen.caseNames[$0] ?? $0) }.joined(separator: " · "))
                            .font(.ui(13, .semibold)).foregroundStyle(p.secondary)
                        // Three columns of the same width, which a zero-high row fixes: a cell of two
                        // genders spans two of them.
                        Grid(alignment: .topLeading, horizontalSpacing: 4, verticalSpacing: 0) {
                            GridRow { ForEach(0..<3, id: \.self) { _ in Color.clear.frame(maxWidth: .infinity, maxHeight: 0) } }
                            GridRow {
                                ForEach(r.cells, id: \.genders) { c in cell(c, nouns).gridCellColumns(c.genders.count) }
                            }
                        }
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("forms-\(num)-" + r.cases.joined(separator: "-"))
                }
            }
            .padding(10)
            .background(RoundedRectangle(cornerRadius: 14).fill(p.highlight.opacity(0.5)))
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func cell(_ c: Forms.AdjCell, _ nouns: (String, String)) -> some View {
        let p = model.palette, prefs = model.prefs
        let own: String = c.forms.joined(separator: " / ")
        var spoken: String = own
        var text = Text(prefs.primary(own)).foregroundColor(p.text)
        if let l = c.living {
            let living: String = l.joined(separator: " / ")
            spoken += " (\(nouns.0)), \(living) (\(nouns.1))"
            text = text + Text(" (\(prefs.primary(nouns.0)))").foregroundColor(p.secondary)
            text = text + Text("\n" + prefs.primary(living)).foregroundColor(p.text)
            text = text + Text(" (\(prefs.primary(nouns.1)))").foregroundColor(p.secondary)
        }
        let genders: String = c.genders.map { t(genderNames[$0]!) }.joined(separator: ", ")
        return text.font(.serif(16)).fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 6).padding(.vertical, 4)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(RoundedRectangle(cornerRadius: 8).fill(p.card))
            .accessibilityLabel(genders + ": " + prefs.primary(spoken))
    }
}

// The table of a Russian word, or a line that waits for it where it was opened before the tables
// are in. The header above is not part of it, so its button keeps a finger already on it.
private struct RussianForms: View {
    @EnvironmentObject var model: AppModel
    @ObservedObject var tables = RussianTables.shared
    let w: Word

    var body: some View {
        if let tb = tables.table(w) {
            StoredForms(w: w, tb: tb)
        } else {
            VStack(alignment: .leading, spacing: 14) {
                GramLine(w: w)
                Text(tables.pending ? t("Таблица загружается…") : t("Не удалось загрузить таблицу. Откройте её снова.")).font(.ui(15)).foregroundStyle(model.palette.secondary)
                    .accessibilityIdentifier("forms-wait")
                    .onTapGesture { if tables.held { tables.load(released: true) } }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .onAppear { tables.load() }
            .onDisappear { tables.broken = false }
        }
    }
}

// The forms of a word stored whole (a pronoun, a numeral): its sections, the remark under them
// and the topics its card would link (storedScreen in web/v221/ui.js). With the three genders the
// name of a case stands on a line of its own above its forms, as in an adjective's table; with one
// or two columns its short name stands before them, the full one for VoiceOver. Each row is one
// accessibility element, each cell read with the heads of its columns.
private struct StoredForms: View {
    @EnvironmentObject var model: AppModel
    let w: Word
    let tb: Forms.StoredTable
    @State private var width: CGFloat = 0

    var body: some View {
        let p = model.palette
        VStack(alignment: .leading, spacing: 14) {
            GramLine(w: w)
            ForEach(tb.sections, id: \.id) { s in section(s) }
            if let n = tb.note {
                (Text(remark(n.id) + " ").font(.ui(15)).foregroundColor(p.secondary)
                    + Text(model.prefs.primary(model.prefs.marked(n.example))).font(.serif(15)).foregroundColor(p.secondary))
                    .fixedSize(horizontal: false, vertical: true)
                    .accessibilityIdentifier("forms-stored-note")
            }
            ForEach(model.repo.storedLinksFor(w), id: \.self) { id in TableLink(id: id) }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(GeometryReader { g in
            Color.clear
                .onAppear { width = g.size.width }
                .onChange(of: g.size.width) { _, w in width = w }
        })
    }

    // The remark under a table, by the id its entry gives; the example in the language learned
    // follows it.
    private func remark(_ id: String) -> String {
        switch id {
        case "clitics": t("Краткие формы не ставят после предлога и в начале фразы:")
        case "negative": t("С предлогом отрицательное местоимение распадается:")
        case "prepositions": t("После предлога местоимение начинается с «н»:")
        case "living": t("О живых винительный падеж как родительный:")
        default: t("Падежные формы книжные; после предлога обычно говорят без них:")
        }
    }

    // The column of the persons of a Russian verb: "он / она / оно" on one line.
    private static let wordColumn: CGFloat = 108
    private static let sectionPad: CGFloat = 10
    private static let cellGap: CGFloat = 4
    private static let cellPad: CGFloat = 6
    private static let points: CGFloat = 16

    // The forms of a line of a cell as they stand in it, each but the last with its "/".
    private func pieces(_ l: Forms.StoredLine) -> [String] {
        let forms = model.prefs.primary(model.prefs.marked(l.text)).components(separatedBy: " / ")
        return forms.enumerated().map { $0.offset < forms.count - 1 ? $0.element + " /" : $0.element }
    }

    // The column of the name of a row; none where the name is empty or stands above the forms.
    private func nameColumn(_ s: Forms.StoredSection, _ r: Forms.StoredRow) -> CGFloat {
        s.head.count > 2 || r.label.isEmpty ? 0 : s.labels == "words" ? Self.wordColumn : FormsScreen.caseColumn
    }

    // The size of the forms of a section, as in the table of a noun.
    private func fitted(_ s: Forms.StoredSection) -> (size: CGFloat, fits: Bool) {
        guard width > 0 else { return (Self.points, true) }
        let columns = CGFloat(max(s.head.count, 1))
        var forms: [(form: String, room: CGFloat)] = []
        for r in s.rows {
            let column = (width - 2 * Self.sectionPad - nameColumn(s, r) - Self.cellGap * (columns - 1)) / columns
            for c in r.cells {
                let span = CGFloat(c.span)
                // A point to spare: the letters do not narrow quite as much as the size does.
                let room = column * span + Self.cellGap * (span - 1) - 2 * Self.cellPad - 1
                forms += c.lines.flatMap { pieces($0) }.map { (form: $0, room: room) }
            }
        }
        return FormsScreen.fittedPoints(forms, Self.points, .regular)
    }

    // The whole name of a row: that of a case, a UI string, a word of the language learned or none.
    private func fullName(_ label: String, _ labels: String) -> String {
        labels == "cases" ? t(FormsScreen.caseNames[label] ?? label) : labels == "ui" && !label.isEmpty ? t(label) : label
    }

    private func section(_ s: Forms.StoredSection) -> some View {
        let p = model.palette
        let wide = s.head.count > 2
        let columns = max(s.head.count, 1)
        let fit = fitted(s)
        return VStack(alignment: .leading, spacing: 6) {
            if let title = s.title { SectionLabel(text: t(title)) }
            VStack(alignment: .leading, spacing: 8) {
                if !s.head.isEmpty {
                    HStack(spacing: 0) {
                        if !wide { Color.clear.frame(width: FormsScreen.caseColumn, height: 1) }
                        HStack(spacing: Self.cellGap) {
                            ForEach(s.head, id: \.self) { h in
                                Text(t(h)).font(.ui(13, .semibold)).foregroundStyle(p.secondary)
                                    .padding(.horizontal, Self.cellPad).frame(maxWidth: .infinity, alignment: .leading)
                            }
                        }
                    }
                }
                ForEach(s.rows, id: \.label) { r in
                    let full = fullName(r.label, s.labels)
                    RowLine(id: "forms-stored-\(s.id)-line-" + r.label)
                    Group {
                        if wide {
                            VStack(alignment: .leading, spacing: 4) {
                                if !r.label.isEmpty { Text(full).font(.ui(13, .semibold)).foregroundStyle(p.secondary) }
                                cells(r, s.head, columns, fit)
                            }
                        } else {
                            HStack(alignment: .center, spacing: 0) {
                                if !r.label.isEmpty {
                                    Text(s.labels == "cases" ? t(FormsScreen.caseShort[r.label] ?? r.label) : full)
                                        .font(.ui(13, .semibold)).foregroundStyle(p.secondary)
                                        .frame(width: nameColumn(s, r), alignment: .leading)
                                        .accessibilityLabel(full)
                                }
                                cells(r, s.head, columns, fit)
                            }
                        }
                    }
                    .accessibilityElement(children: .combine)
                    .accessibilityIdentifier("forms-stored-\(s.id)-" + r.label)
                }
            }
            .padding(Self.sectionPad)
            .background(RoundedRectangle(cornerRadius: 14).fill(p.highlight.opacity(0.5)))
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // The cells of a row in columns of the same width, which a zero-high row fixes: a cell spans
    // the columns whose forms it shares.
    private func cells(_ r: Forms.StoredRow, _ head: [String], _ columns: Int, _ fit: (size: CGFloat, fits: Bool)) -> some View {
        let starts = r.cells.reduce(into: [0]) { $0.append($0.last! + $1.span) }
        return Grid(alignment: .topLeading, horizontalSpacing: Self.cellGap, verticalSpacing: 0) {
            GridRow { ForEach(0..<columns, id: \.self) { _ in Color.clear.frame(maxWidth: .infinity, maxHeight: 0) } }
            GridRow {
                ForEach(Array(r.cells.enumerated()), id: \.offset) { i, c in
                    cell(c, Array(head.dropFirst(starts[i]).prefix(c.span)), fit).gridCellColumns(c.span)
                }
            }
        }
    }

    // Two forms part only after their "/"; one of several words may part at its spaces only where it
    // fits no line whole.
    private func cell(_ c: Forms.StoredCell, _ heads: [String], _ fit: (size: CGFloat, fits: Bool)) -> some View {
        let p = model.palette, prefs = model.prefs
        let (gap, kept) = fit.fits ? (" ", "\u{A0}") : (" /", "\u{A0}/")
        var text = Text("")
        for (i, l) in c.lines.enumerated() {
            let forms: String = pieces(l).map { $0.replacingOccurrences(of: gap, with: kept) }.joined(separator: " ")
            text = text + Text((i > 0 ? "\n" : "") + forms).foregroundColor(p.text)
            if !l.note.isEmpty { text = text + Text(" " + prefs.primary(l.note)).foregroundColor(p.secondary) }
        }
        let spoken: String = c.lines.map { prefs.primary(prefs.marked($0.note.isEmpty ? $0.text : $0.text + " " + $0.note)) }.joined(separator: ", ")
        let names: String = heads.map { t($0) }.joined(separator: ", ")
        return text.font(.serif(fit.size)).fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, Self.cellPad).padding(.vertical, 4)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .background(RoundedRectangle(cornerRadius: 8).fill(p.card))
            .accessibilityLabel(names.isEmpty ? spoken : names + ": " + spoken)
    }
}

private let verbSections = [
    "present": "Настоящее время", "presPf": "Настоящее время сов. вида", "neg": "Отрицание", "perfect": "Прошедшее время",
    "future": "Будущее время", "conditional": "Условное наклонение", "imperative": "Повелительное наклонение",
    "adverb": "Деепричастие", "aorist": "Аорист (книжная форма)",
]

// The forms of a verb: its sections, each with the topic of the reference that explains it after
// the last section of that topic; the aorist, a bookish form, folded.
private struct VerbForms: View {
    @EnvironmentObject var model: AppModel
    let w: Word
    let v: Forms.Verb
    @State private var aorist = false
    // UI tests: where the forms of the left column start (VerbStarts).
    @State private var starts: [CGFloat] = []

    var body: some View {
        let p = model.palette
        let sections = model.repo.verbTable(v, w)
        let column = pronounColumn(sections)
        VStack(alignment: .leading, spacing: 14) {
            VStack(alignment: .leading, spacing: 4) {
                GramLine(w: w)
                if v.irregular {
                    Text(t("неправильный глагол")).font(.ui(14)).foregroundStyle(p.secondary).accessibilityIdentifier("forms-irregular")
                }
            }
            ForEach(Array(sections.enumerated()), id: \.element.id) { i, s in
                VStack(alignment: .leading, spacing: 6) {
                    if s.id == "aorist" {
                        Button { aorist.toggle() } label: {
                            Text(t(verbSections[s.id]!) + (aorist ? "  ⌄" : "  ›")).font(.ui(14, .semibold)).foregroundStyle(p.accent)
                                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                        }
                        .accessibilityValue(aorist ? t("развёрнуто") : t("свёрнуто"))
                        .accessibilityIdentifier("forms-aorist-toggle")
                        if aorist { rows(s, column) }
                    } else {
                        SectionLabel(text: t(verbSections[s.id]!))
                        rows(s, column)
                    }
                    if s.topic != (i + 1 < sections.count ? sections[i + 1].topic : nil) { TableLink(id: s.topic) }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .onPreferenceChange(VerbStarts.self) { starts = $0 }
        .overlay(alignment: .topLeading) {
            // Gated as the marks are, and outside the rows, which read as one element each.
            if FoundMarks.traced {
                Color.clear.frame(width: 1, height: 1)
                    .accessibilityElement()
                    .accessibilityLabel("forms-verb-starts")
                    .accessibilityValue(starts.map { String(format: "%.1f", $0) }.joined(separator: " "))
                    .accessibilityIdentifier("forms-verb-starts")
                    .allowsHitTesting(false)
            }
        }
    }

    // One column of pronouns for all the sections, as wide as the widest of them in the font of
    // the pronouns (.ui(13)), so the forms of every section start on one line; a point more, so
    // no rounding of the drawing cuts the widest one short.
    private func pronounColumn(_ sections: [Forms.VerbSection]) -> CGFloat {
        let font = UIFont.systemFont(ofSize: 13 * uiScale)
        let names = sections.flatMap { $0.rows.compactMap { $0 }.flatMap { VerbCell.pronouns($0, model.prefs) } }
        return ceil(names.map { ($0 as NSString).size(withAttributes: [.font: font]).width }.max() ?? 0) + 1
    }

    // A grid pairs a person of the singular with the same of the plural (ја радим | ми радимо), a
    // list has a row a person; a row the verb has no person in is left out. Each row is one
    // accessibility element, a line between the rows, and the note under them follows.
    private func rows(_ s: Forms.VerbSection, _ column: CGFloat) -> some View {
        let p = model.palette, prefs = model.prefs
        let pairs: [[Forms.VerbRow?]] = s.grid ? (0..<3).map { [s.rows[$0], s.rows[$0 + 3]] } : s.rows.map { [$0] }
        let first = pairs.firstIndex { $0.contains { $0 != nil } }
        return VStack(alignment: .leading, spacing: 4) {
            VStack(alignment: .leading, spacing: 6) {
                ForEach(Array(pairs.enumerated()), id: \.offset) { i, pair in
                    if pair.contains(where: { $0 != nil }) {
                        if i != first { RowLine(id: "forms-\(s.id)-line-\(i)") }
                        HStack(alignment: .top, spacing: 12) {
                            ForEach(Array(pair.enumerated()), id: \.offset) { k, r in
                                if let r {
                                    VerbCell(r: r, column: column, traced: k == 0).frame(maxWidth: .infinity, alignment: .leading)
                                } else {
                                    Color.clear.frame(maxWidth: .infinity, maxHeight: 1)
                                }
                            }
                        }
                        .accessibilityElement(children: .combine)
                        .accessibilityIdentifier("forms-\(s.id)-\(i)")
                    }
                }
            }
            .padding(.horizontal, 12).padding(.vertical, 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(RoundedRectangle(cornerRadius: 14).fill(p.highlight.opacity(0.5)))
            if let note = s.note {
                Text(prefs.primary(note)).font(.serif(15)).foregroundStyle(p.secondary).accessibilityIdentifier("forms-\(s.id)-note")
            }
        }
    }
}

// One person: its pronouns in a column of their own, as wide as the widest pronoun of the table,
// and its forms beside them, on the line of the pronoun. Where the forms are one for each pronoun
// (је радио / радила / радило after он / она / оно) each stands on the line of its pronoun, the
// auxiliary once before the first and its room kept, unseen, before the others; one form for
// three pronouns stands across their middle. VoiceOver reads the person as one line.
private struct VerbCell: View {
    @EnvironmentObject var model: AppModel
    let r: Forms.VerbRow
    let column: CGFloat
    // The cell of the left column: the UI tests see where its forms start.
    let traced: Bool

    // The pronouns of a row, one a line: он, она, оно stand one under the other.
    static func pronouns(_ r: Forms.VerbRow, _ prefs: Prefs) -> [String] {
        r.label.isEmpty ? [] : prefs.primary(r.label).components(separatedBy: " / ")
    }

    var body: some View {
        let p = model.palette
        let names = Self.pronouns(r, model.prefs)
        let text = model.prefs.primary(r.text)
        let parts = text.components(separatedBy: " / ")
        let gap: CGFloat = names.isEmpty ? 0 : 8
        let each = names.count > 1 && parts.count == names.count && !parts.dropFirst().contains { $0.contains(" ") }
        let lead = each ? Self.lead(parts[0]) : ""
        Group {
            if each {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(Array(names.enumerated()), id: \.offset) { i, n in
                        HStack(alignment: .firstTextBaseline, spacing: gap) {
                            pronoun(n, p)
                            (Text(lead).foregroundColor(i == 0 ? p.text : .clear)
                                + Text(i == 0 ? String(parts[0].dropFirst(lead.count)) : parts[i]).foregroundColor(p.text))
                                .font(.serif(16, .semibold))
                                .fixedSize(horizontal: false, vertical: true)
                                .background(start(i == 0))
                        }
                    }
                }
            } else if names.count > 1 {
                HStack(alignment: .center, spacing: gap) {
                    VStack(alignment: .leading, spacing: 0) {
                        ForEach(names, id: \.self) { pronoun($0, p) }
                    }
                    form(text, p).background(start(true))
                }
            } else {
                HStack(alignment: .firstTextBaseline, spacing: gap) {
                    if let n = names.first { pronoun(n, p) }
                    form(text, p).background(start(!names.isEmpty))
                }
            }
        }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(names.isEmpty ? text : names.joined(separator: " / ") + " " + text)
    }

    // The auxiliary (and се) before the last word of the first form, with its space: "је ".
    private static func lead(_ first: String) -> String {
        guard let space = first.lastIndex(of: " ") else { return "" }
        return String(first[...space])
    }

    private func pronoun(_ n: String, _ p: Palette) -> some View {
        Text(n).font(.ui(13)).foregroundStyle(p.secondary).lineLimit(1).frame(width: column, alignment: .leading)
    }

    private func form(_ text: String, _ p: Palette) -> some View {
        Text(text).font(.serif(16, .semibold)).foregroundStyle(p.text).fixedSize(horizontal: false, vertical: true)
    }

    // Where a form of a person with a pronoun starts, for the UI tests.
    @ViewBuilder private func start(_ on: Bool) -> some View {
        if FoundMarks.traced && traced && on {
            GeometryReader { g in Color.clear.preference(key: VerbStarts.self, value: [g.frame(in: .global).minX]) }
        }
    }
}

private struct VerbStarts: PreferenceKey {
    static var defaultValue: [CGFloat] = []
    static func reduce(value: inout [CGFloat], nextValue: () -> [CGFloat]) { value += nextValue() }
}
