import ReciCore
import SwiftUI

// The forms of a noun (ui/FormsScreen.kt, formsScreen in web/js/ui.js): its cases in both numbers
// with нов in agreement, the question of each case and the word that typically governs it, the
// forms after the numbers, and the topics of the reference that explain them.
struct FormsScreen: View {
    @EnvironmentObject var model: AppModel
    let key: String

    static let caseNames = ["nom": "именительный", "gen": "родительный", "dat": "дательный", "acc": "винительный",
                            "voc": "звательный", "ins": "творительный", "loc": "местный"]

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

    // A row per case, each one accessibility element, as the UI tests read it whole: the case with
    // its question, then the phrase of each number the noun has.
    private func table(_ forms: Forms.Paradigm) -> some View {
        let p = model.palette
        let prefs = model.prefs
        return VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .firstTextBaseline, spacing: 12) {
                Spacer().frame(maxWidth: .infinity)
                if forms.sg != nil { Text(t("ед. ч.")).font(.ui(13, .semibold)).foregroundStyle(p.secondary).frame(maxWidth: .infinity, alignment: .leading) }
                if forms.pl != nil {
                    Text(forms.pluralCollective ? t("мн. ч.") + " (" + t("собир.") + ")" : t("мн. ч."))
                        .font(.ui(13, .semibold)).foregroundStyle(p.secondary).frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            ForEach(model.repo.formsTable(forms), id: \.caseName) { r in
                HStack(alignment: .firstTextBaseline, spacing: 12) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(t(Self.caseNames[r.caseName] ?? r.caseName)).font(.ui(13, .semibold)).foregroundStyle(p.secondary)
                        if !r.question.isEmpty { Text(prefs.primary(r.question)).font(.ui(12)).foregroundStyle(p.secondary) }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    if forms.sg != nil { phrase(r.sg).frame(maxWidth: .infinity, alignment: .leading) }
                    if forms.pl != nil { phrase(r.pl).frame(maxWidth: .infinity, alignment: .leading) }
                }
                .accessibilityElement(children: .combine)
                .accessibilityIdentifier("forms-" + r.caseName)
            }
        }
        .padding(12)
        .background(RoundedRectangle(cornerRadius: 14).fill(p.card))
    }

    // The noun stands out; the word before it and нов are there to show the case and the agreement.
    private func phrase(_ x: Forms.Phrase?) -> Text {
        guard let x else { return Text("") }
        let prefs = model.prefs, p = model.palette
        var out = Text("")
        for s in [x.before, x.adj] where !s.isEmpty {
            out = out + Text(prefs.primary(s) + " ").font(.serif(16)).foregroundColor(p.secondary)
        }
        return out + Text(prefs.primary(x.noun)).font(.serif(16, .semibold)).foregroundColor(p.text)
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
