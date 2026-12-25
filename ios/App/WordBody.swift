import ReciCore
import SwiftUI
import UIKit

enum Route: Hashable {
    // A card by its key; deck: that of a card of another deck the search found, only looked at;
    // found: what the search that opened it looked for, marked on it.
    case detail(String, deck: String? = nil, found: String? = nil)
    case topic(String, found: String? = nil)
    // The table of forms of a word, by its key.
    case forms(String)
    case grammar
    case categories
    case search
    case settings
    case settingsPage(SettingsPage)
    // The lock screen setup opened directly from the offer on the card.
    case lockSetup
    case schools
    case list(String)
    // Settings → How to use: every trick that is easy to miss.
    case help
    // Settings → Поделиться: the tiles, then the QR code of one of them.
    case shareApp
    case shareQr(String)
    // A private deck in two columns, by the id of its family.
    case columns(String)
    case drills(String)
    case drill(SchoolExercises.Kind, String)
}

// The screen's name in the statistics of opened screens; none for the help, which the
// statistics do not count, and for the screens of a word list, which the server does not know.
extension Route {
    var statName: String? {
        switch self {
        case .detail: "detail"
        case .topic: "topic"
        case .forms: "forms"
        case .grammar: "grammar"
        case .categories: "categories"
        case .search: "search"
        case .settings, .lockSetup: "settings"
        case .schools: "schools"
        case .list: "list"
        case .help, .settingsPage, .columns, .drills, .drill: nil
        case .shareApp: "shareapp"
        case .shareQr: "qr"
        }
    }
}

@MainActor
final class Router: ObservableObject {
    // A tour of a screen no longer at the top goes (Tours.Machine.depthChanged).
    @Published var path: [Route] = [] {
        didSet { if path.count != oldValue.count { TourEngine.shared.depthChanged(path.count) } }
    }
    var onGo: ((Route) -> Void)?
    // Whether the word of the key has the table of a noun, set by the app.
    var nounTable: ((String) -> Bool)?

    // The tour of the screen opened comes the first time (Tours.opened). The tour of the forms
    // tells a tap on a case, which only the table of a noun has: on an adjective or a verb it
    // would wait for a target that never comes and end as missed.
    func go(_ r: Route) {
        onGo?(r)
        path.append(r)
        var tour = r.tour
        if case .forms(let key) = r, nounTable?(key) != true { tour = nil }
        TourEngine.shared.open(tour, depth: path.count)
    }

    // Grammar topics, comparison cards ("cmp:"), word cards ("w:") and the forms of a word ("forms:")
    // share one link format.
    func openRef(_ id: String?) {
        guard let id else { return go(.grammar) }
        if id.hasPrefix("w:") {
            go(.detail(String(id.dropFirst(2))))
        } else if id.hasPrefix("forms:") {
            go(.forms(String(id.dropFirst(6))))
        } else if id.hasPrefix("cmp:") {
            go(.detail(id))
        } else {
            go(.topic(id))
        }
    }
}

// "[x]" marks the headword inside an example sentence.
func highlighted(_ text: String, _ accent: Color, size: CGFloat = 17) -> AttributedString {
    var out = AttributedString()
    for part in Word.markedParts(text) {
        var a = AttributedString(part.text)
        if part.marked {
            a.foregroundColor = accent
            a.font = .serif(size, .semibold)
        }
        out += a
    }
    return out
}

func plain(_ text: String) -> String { Translit.strip(Word.plainExample(text)) }

struct SectionLabel: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.cardScale) private var k
    let text: String
    var body: some View {
        Text(text.uppercased()).font(.ui(12 * k, .semibold)).tracking(k).foregroundStyle(model.palette.secondary)
            .padding(.bottom, 6)
    }
}

struct WordBody: View {
    let w: Word
    var covered = false
    var hideWord = false
    // The hidden word is asked for by a field, in place of the button that shows it.
    var typing = false
    // Or put together from tiles (BuiltWord).
    var building = false
    var onUncover: () -> Void = {}
    var onReveal: () -> Void = {}

    var body: some View {
        WordFields(w:w,covered:covered,hideWord:hideWord,typing:typing,building:building,onUncover:onUncover,onReveal:onReveal)
    }
}

private struct WordFields: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.shown) private var sh
    let w: Word
    var covered = false
    var hideWord = false
    var typing = false
    var building = false
    var onUncover: () -> Void = {}
    var onReveal: () -> Void = {}
    @State private var legend = false
    // The width of the line of the headword, for it to shrink to (FontSize.head); 0 until laid out.
    @State private var headRoom: CGFloat = 0
    // The cards the words of its texts open, with the card and the deck they were looked up for.
    @State private var linked: (w: Word, deck: String, links: [String: [String]]?)?

    // nil until they are looked up. Those of the same card, its texts included, and the same deck
    // stay while they are looked up anew: on a card only looked at its deck comes in under it, and
    // a tap in the moment without links would be lost.
    private var links: [String: [String]]? {
        linked.flatMap { $0.w == w && $0.deck == sh.deck(model).id ? $0.links : nil }
    }

    private var withLegend: Bool { sh.deck(model).target == "sr" && prefs.accentMode == 0 && prefs.accentKey && !w.acc.isEmpty }

    // The whole text of the card follows the font size of the settings (CardScale.swift).
    private var k: CGFloat { CGFloat(FontSize.scale(prefs.wordSize)) }

    var body: some View {
        Group {
            if w.imported {
                VStack(alignment: .leading, spacing: 8) {
                    if hideWord && typing { TypingField() }
                    else if hideWord && building { BuiltWord() }
                    else if hideWord { Button(t("Показать слово"), action: onReveal) }
                    else {
                        let phrase = w.cyr.hasSuffix("?") || w.cyr.split(whereSeparator: \.isWhitespace).count >= 6
                        let size = CGFloat(prefs.wordSize) * (phrase ? CGFloat(FontSize.phrase) : 1)
                        let fit = CGFloat(FontSize.head(Double(size),widest:Double(Self.widest(w.cyr,size)),room:Double(headRoom)))
                        Text(verbatim:w.cyr).font(.serif(fit,.semibold)).lineSpacing(fit * 0.15)
                            .fixedSize(horizontal:false,vertical:true).frame(maxWidth:.infinity,alignment:.leading)
                            .background(GeometryReader { g in
                                Color.clear.onAppear { headRoom = g.size.width }.onChange(of:g.size.width) { _,width in headRoom = width }
                            }).padding(.trailing,40).accessibilityIdentifier("headword")
                        // Only a voice of the device says the word, else there is no speaker (Speech).
                        if model.speech.imported(w) != nil { wordSpeaker { model.speech.speakImported(w) } }
                    }
                    if covered && !hideWord { Button(t("Показать перевод"), action: onUncover) }
                    else { Meanings(w:w,hidden:hideWord,links:nil).padding(.top,12) }
                    if !hideWord && !covered {
                        Details(w:w,links:nil)
                    }
                }
            } else if w.isArticle {
                ArticleBody(w: w, links: links)
            } else if hideWord {
                RecallBody(w: w, typing: typing, building: building, onReveal: onReveal)
            } else {
                wordView
            }
        }
        .environment(\.cardScale, k)
        // Looked up again for another card, a newer dictionary or another deck. A card of another
        // deck is looked up in that deck, again once its whole deck is in.
        .task(id: "\(w.key)|\(ObjectIdentifier(model.repo).hashValue)|\(model.deck.id)|\(sh.other.map { "\(ObjectIdentifier($0).hashValue)" } ?? "")") {
            guard !w.imported else { return }
            let deck = sh.deck(model).id
            let found: [String: [String]]?
            if let o = sh.other {
                found = await model.wordLinks(w, of: o)
            } else {
                found = await model.wordLinks(w)
            }
            if !Task.isCancelled { linked = (w, deck, found) }
        }
    }

    private var p: Palette { model.palette }
    private var prefs: Prefs { sh.prefs(model) }

    // The width of the widest word of a headword in its font at size; 0 where the font is missing.
    private static func widest(_ text: String, _ size: CGFloat) -> CGFloat {
        guard let font = UIFont.serif(size, .semibold) else { return 0 }
        return max((text as NSString).size(withAttributes:[.font:font]).width / 3,text.split(whereSeparator: \.isWhitespace).map { (String($0) as NSString).size(withAttributes: [.font: font]).width }.max() ?? 0)
    }

    // The speaker under the headword, which says it; it grows with the text.
    private func wordSpeaker(_ say: @escaping () -> Void) -> some View {
        Button(action: say) {
            Image(systemName: "speaker.wave.2.fill").modifier(CardSymbol()).foregroundStyle(p.accent)
                .frame(width: 38 * k, height: 38 * k)
                .background(Circle().fill(p.highlight))
        }
        .accessibilityLabel(t("Произнести"))
        .accessibilityIdentifier("word-speaker")
    }

    private var wordView: some View {
        // Phrases are several words long and would wrap badly at the headword size.
        let size = CGFloat(w.pos == "phrase" ? Double(prefs.wordSize) * FontSize.phrase : Double(prefs.wordSize))
        return VStack(alignment: .leading, spacing: 0) {
            if let sec = prefs.secondary(w.cyr) {
                Text(sec).font(.ui(15 * k)).foregroundStyle(p.secondary).padding(.trailing, 40)
            }
            // As Prefs.headword: a note's title is in the user's language.
            let head = w.pos == "note" ? sh.native(model, w.cyr, head: true)
                : sh.primary(model, w.acc.isEmpty ? w.cyr : Translit.showAccents(w.acc, prefs.accentMode), head: true)
            // Smaller where the widest word of the headword would not fit its line, rather than
            // broken inside (FontSize.head). The line is measured on an empty row of no height.
            let fit = CGFloat(FontSize.head(Double(size), widest: Double(Self.widest(String(head.characters), size)), room: Double(headRoom)))
            Color.clear.frame(maxWidth: .infinity).frame(height: 0)
                .background(GeometryReader { g in
                    Color.clear.onAppear { headRoom = g.size.width - 40 }.onChange(of: g.size.width) { _, w in headRoom = w - 40 }
                })
                .accessibilityHidden(true)
            Text(head).fixedSize(horizontal:false,vertical:true).lineSpacing(fit * 0.15).font(.serif(fit, .semibold)).foregroundStyle(p.word)
                .traceMarks("headword", head)
                .tourAnchor("card.headword")
                .padding(.trailing, 40)
                .accessibilityIdentifier("headword")
                // With full accentuation the marks need a key: a tap on the word opens the article on
                // them, or a short key in the decks without the reference.
                .onTapGesture {
                    guard withLegend else { return }
                    if !sh.looking && model.repo.topic("stress") != nil { router.go(.topic("stress")) } else { legend = true }
                }
                .alert(t("Знаки ударения"), isPresented: $legend) {
                    Button(t("Понятно"), role: .cancel) {}
                } message: {
                    Text(Translit.legend.map { "\($0.mark)  \(t($0.name))" }.joined(separator: "\n"))
                }
            // The speaker keeps to the top of the grammar beside it, right under the word: with a
            // large font the grammar and the forms take several lines, and in their middle it was
            // far from the word it says. It grows with the text.
            HStack(alignment: .top, spacing: 12) {
                wordSpeaker { sh.speak(model, w.cyr) }
                VStack(alignment: .leading, spacing: 2) {
                    GramLine(w: w, links: true)
                    if !w.forms.isEmpty { Text(prefs.primary(prefs.marked(Translit.withForms(w.forms, w.formsAcc)))).font(.ui(14 * k)).foregroundStyle(p.secondary) }
                }
                .accessibilityElement(children: .contain)
                .accessibilityIdentifier("word-grammar")
            }
            .padding(.top, 10)
            GrammarLinks(w: w)
            ZStack {
                // Under the button that covers it, VoiceOver would read it or open its cards.
                Meanings(w: w, links: links).accessibilityHidden(covered)
                if covered {
                    Button(action: onUncover) {
                        Text(t("Показать перевод")).font(.ui(15 * k, .semibold)).foregroundStyle(p.accent)
                            .frame(maxWidth: .infinity, maxHeight: .infinity)
                            .background(RoundedRectangle(cornerRadius: 14).fill(p.highlight))
                    }
                }
            }
            .padding(.top, 18)
            Details(w: w, links: links)
        }
    }
}

struct GramLine: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.shown) private var sh
    @Environment(\.cardScale) private var k
    let w: Word
    // With links, the line also carries the topic that belongs on it (Repo.inlineLinkFor) and the
    // way to the forms of a word with a table.
    var links = false

    // The name of the way to the table of forms, by the part of speech.
    static let formsLink = ["noun": "склонение", "adj": "формы", "verb": "спряжение", "pron": "склонение", "num": "склонение"]

    var body: some View {
        let text = Text(line()).font(.ui(14 * k)).foregroundStyle(model.palette.secondary)
        // A card of another deck has no reference and no table of forms.
        let inline = links && !sh.looking ? model.repo.inlineLinkFor(w) : nil
        let forms = links && !sh.looking && model.repo.hasTable(w)
        if inline != nil || forms {
            // On a narrow screen or with a large font the chips go under the part of speech.
            ViewThatFits(in: .horizontal) {
                HStack(spacing: 8) {
                    text
                    chips(inline, forms)
                }
                VStack(alignment: .leading, spacing: 6) {
                    text
                    HStack(spacing: 8) { chips(inline, forms) }
                }
            }
        } else {
            text
        }
    }

    @ViewBuilder
    private func chips(_ inline: String?, _ forms: Bool) -> some View {
        if let inline { TopicLink(id: inline).tourAnchor("card.topic") }
        if forms {
            LinkChip(title: t(Self.formsLink[w.pos] ?? "склонение") + " ›") { router.go(.forms(w.key)) }
                .tourAnchor("card.forms")
                .accessibilityIdentifier("forms-link")
        }
    }

    private func line() -> AttributedString {
        let prefs = sh.prefs(model)
        var out = AttributedString(Labels.pos(w.pos))
        guard !w.gram.isEmpty else { return out }
        var g = AttributedString("  " + prefs.native(w.gram))
        g.font = .ui(14 * k, .semibold)
        // The gender of the translation is a hint for those who read the translations only.
        guard let hint = Labels.genderHint(w, prefs) else {
            g.foregroundColor = w.pos == "noun" ? model.palette.accent : model.palette.text
            return out + g
        }
        // A different gender than in the translation; the strong mark when the translation looks alike.
        g.foregroundColor = w.ruNoun.isEmpty ? markUnsure : markDontKnow
        out += g
        out += AttributedString(hint)
        return out
    }
}

struct Meanings: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.shown) private var sh
    @Environment(\.cardScale) private var k
    let w: Word
    // While the word is hidden: the meanings that would give it away have "…" (Word.recall), and
    // their words open nothing, as a card of them would give it away too. Otherwise their words
    // open cards as those of a note do.
    var hidden = false
    var links: [String: [String]]?
    var body: some View {
        let p = model.palette
        let meaning: Font = .serif(19 * k)
        VStack(alignment: .leading, spacing: 8) {
            if w.imported {
                ForEach(Array(w.senses.enumerated()), id: \.offset) { i, sense in
                    if !sense.label.isEmpty { SectionLabel(text: sense.label) }
                    HStack(alignment: .top, spacing: 10) {
                        if w.senses.count > 1 { badge(i + 1) }
                        // While the word is hidden its links open nothing, as on the cards of the app.
                        ImportedText(w: w, text: sense.text, font: meaning, opens: !hidden)
                    }
                    // The note of a dictionary entry stays hidden with the word.
                    if !hidden && !sense.note.isEmpty {
                        ImportedText(w: w, text: sense.note, font: .ui(14 * k), color: p.secondary).padding(.leading, 22 * k + 10)
                    }
                }
            } else {
                ForEach(Array((hidden ? w.hiddenMeanings : w.meanings).enumerated()), id: \.offset) { i, m in
                    HStack(alignment: .top, spacing: 10) {
                        badge(i + 1)
                        if hidden {
                            let shown = sh.native(model, m)
                            Text(shown).font(meaning).foregroundStyle(p.text).traceMarks("meaning", shown)
                        } else {
                            LinkedText(text: m, own: false, links: links, serif: true, size: 19, place: "meaning")
                        }
                    }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    // The circle of the number grows with the text.
    private func badge(_ n: Int) -> some View {
        Text("\(n)").font(.ui(12 * k, .bold)).foregroundStyle(model.palette.accent)
            .frame(width: 22 * k, height: 22 * k).background(Circle().fill(model.palette.highlight))
    }
}

struct GrammarLinks: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.shown) private var sh
    let w: Word
    var body: some View {
        let prefs = sh.prefs(model)
        let compares = sh.comparesFor(model, w), links = sh.looking ? [] : model.repo.linksFor(w)
        // The first chip of a topic is the target of the tour, unless the line above has one.
        let chipAbove = !sh.looking && model.repo.inlineLinkFor(w) != nil
        if !compares.isEmpty || !links.isEmpty {
            // The chips wrap onto the next line, as on Android: the tour points at the first ones.
            FlowLayout(spacing: 8) {
                ForEach(Array(compares.enumerated()), id: \.offset) { i, c in
                    LinkChip(title: "≈ " + (c.meanings.first.map { prefs.native($0) } ?? prefs.primary(c.cyr))) {
                        router.go(.detail(c.key, deck: sh.other?.deck.id))
                    }
                        .tourAnchor(i == 0 ? "card.compare" : nil)
                }
                ForEach(Array(links.enumerated()), id: \.offset) { i, id in
                    TopicLink(id: id).tourAnchor(i == 0 && !chipAbove ? "card.topic" : nil)
                }
            }
            .padding(.top, 10)
        }
    }
}

// A link to a topic of the grammar reference. Its callers offer only the topics the reference has,
// but on a switch to another deck the card on screen may be drawn once more with the new deck's
// reference, which may lack the topic.
struct TopicLink: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.shown) private var sh
    let id: String
    var body: some View {
        if !sh.looking, let topic = model.repo.topic(id) {
            LinkChip(title: "§ " + model.prefs.refTitle(topic.title)) { router.go(.topic(id)) }
        }
    }
}

struct LinkChip: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.cardScale) private var k
    let title: String
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(title).font(.ui(13 * k)).foregroundStyle(model.palette.accent)
                .multilineTextAlignment(.leading)
                .padding(.horizontal, 10).padding(.vertical, 5)
                .background(Capsule().stroke(model.palette.divider))
        }
    }
}

// A word in the language learned mentioned on a card (see MentionedWord in WordBody.kt): one with a
// card of its own reads as a link, in the link colour with a "›", and opens that card; any other
// only says itself aloud, and a speaker says so. cardOf tells which, for the label and the tap
// alike; a word's own card is no link from itself. acc is the word with stress marks, when the
// card gives it.
@MainActor
func cardOf(_ model: AppModel, _ sh: Shown, _ word: String, from: String) -> Word? {
    sh.wordByCyr(model, word).flatMap { $0.key == from ? nil : $0 }
}

// The word as shown, with what the search looked for marked, and its "›" when it opens a card.
@MainActor
func wordShown(_ model: AppModel, _ sh: Shown, _ word: String, acc: String, from: String) -> AttributedString {
    let text = sh.prefs(model).linked(word, acc: acc, sh.wordByCyr(model, word))
    return sh.marked(model, text + (cardOf(model, sh, word, from: from) != nil ? " ›" : " "), own: sh.deck(model).target)
}

@MainActor
func wordLabel(_ model: AppModel, _ sh: Shown, _ word: String, acc: String, from: String) -> Text {
    let text = Text(wordShown(model, sh, word, acc: acc, from: from))
    if cardOf(model, sh, word, from: from) != nil { return text.foregroundColor(model.palette.link) }
    return text.foregroundColor(model.palette.word) + Text(Image(systemName: "speaker.wave.2")).foregroundColor(model.palette.secondary)
}

// What a tap on a word a card mentions does: opens its card, of the same deck, or says it.
@MainActor
func openWord(_ model: AppModel, _ sh: Shown, _ router: Router, _ word: String, from: String) {
    if let target = cardOf(model, sh, word, from: from) { router.go(.detail(target.key, deck: sh.other?.deck.id)) } else { sh.speak(model, word) }
}

struct WordChip: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.shown) private var sh
    @Environment(\.cardScale) private var k
    let word: String
    var acc: String = ""
    var from: String = ""
    var body: some View {
        Button {
            openWord(model, sh, router, word, from: from)
        } label: {
            wordLabel(model, sh, word, acc: acc, from: from).font(.ui(15 * k))
                .multilineTextAlignment(.leading)
                .padding(.horizontal, 12).padding(.vertical, 6)
                .background(Capsule().fill(model.palette.panel))
        }
        .copyable(sh.prefs(model).linked(word, acc: acc, sh.wordByCyr(model, word)))
        .traceMarks("word", wordShown(model, sh, word, acc: acc, from: from))
    }
}

extension View {
    // A button's text cannot be selected: a long press offers to copy it, and a tap keeps its action.
    func copyable(_ text: String) -> some View {
        contextMenu {
            Button { UIPasteboard.general.string = Translit.copied(text) } label: { Label(t("Скопировать"), systemImage: "doc.on.doc") }
                .accessibilityIdentifier("copy")
        }
    }
}

struct Details: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.shown) private var sh
    @ObservedObject private var engine = TourEngine.shared
    @Environment(\.cardScale) private var k
    let w: Word
    let links: [String: [String]]?

    // The card tour points at a word of an example that opens another card.
    private var touring: Bool { !w.imported && engine.running?.id == Tours.card }
    // The tip waits for the cards the words open, which are looked up a moment after the card shows.
    private var looking: Bool { touring && links == nil && !w.examples.isEmpty }

    var body: some View {
        let p = model.palette
        let d = sh.deck(model)
        let pick = touring ? links.flatMap { Tours.wordToOpen(w.examples.map(\.text), target: d.target, native: d.native, links: $0) } : nil
        VStack(alignment: .leading, spacing: 0) {
            if !w.examples.isEmpty {
                Divider().overlay(p.divider).padding(.vertical, 16)
                SectionLabel(text: t("Примеры"))
                // The headword in an example is this card's own: no link. The words of a phrase
                // are its parts, and open their cards.
                ForEach(Array(w.examples.enumerated()), id: \.offset) { i, e in
                    ExampleRow(w: w, e: e, links: links, heads: w.pos == "phrase", anchor: pick?.0 == i ? pick?.1 : nil).padding(.bottom, 10)
                }
            }
            if !w.syn.isEmpty || !w.ant.isEmpty {
                Divider().overlay(p.divider).padding(.vertical, 16)
                if !w.syn.isEmpty {
                    SectionLabel(text: t("Синонимы"))
                    Flow(items: Array(w.syn.indices)) { i in
                        WordChip(word: w.syn[i], acc: i < w.synAcc.count ? w.synAcc[i] : "", from: w.key)
                    }
                }
                if !w.ant.isEmpty {
                    SectionLabel(text: t("Антонимы")).padding(.top, 10)
                    Flow(items: Array(w.ant.indices)) { i in
                        WordChip(word: w.ant[i], acc: i < w.antAcc.count ? w.antAcc[i] : "", from: w.key)
                    }
                }
            }
            if !w.related.isEmpty {
                Divider().overlay(p.divider).padding(.vertical, 16)
                SectionLabel(text: t("Ещё по теме"))
                RelatedList(items: w.related, from: w.key, glosses: true, links: links)
            }
            let notes = ([w.note] + w.tips).filter { !$0.isEmpty }
            if !notes.isEmpty {
                VStack(alignment: .leading, spacing: 6) {
                    Text(t("Полезно знать")).font(.ui(13 * k, .semibold)).foregroundStyle(p.accent)
                    ForEach(notes, id: \.self) { tip in
                        HStack(alignment: .top, spacing: 6) {
                            Text("•").font(.ui(15 * k)).foregroundStyle(p.text)
                            if w.imported { ImportedText(w: w, text: AnkiMarkup.listed(w.richNote), font: .ui(15*k)) } else { LinkedText(text: tip, own: false, links: links, size: 15) }
                        }
                    }
                }
                .padding(14)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(RoundedRectangle(cornerRadius: 14).fill(p.highlight.opacity(0.6)))
                .padding(.top, 18)
            }
        }
        .onAppear { markLooking(looking) }
        .onChange(of: looking) { _, now in markLooking(now) }
        .onDisappear { markLooking(false) }
    }

    private func markLooking(_ on: Bool) {
        if on { engine.anchors.pending.insert("card.word") } else { engine.anchors.pending.remove("card.word") }
    }
}

// The words a card lists, each with a dash and its translation. The word opens its card or says
// itself. With glosses, the translation is a text of the user's language whose words open cards
// as those of a note do (LinkedText), and a tap on it never opens the word. Without them (a
// comparison) or with VoiceOver, the whole row is one button that opens the word.
struct RelatedList: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.shown) private var sh
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @Environment(\.cardScale) private var k
    let items: [Related]
    var from = ""
    var glosses = false
    // The cards the words of the card open (Details), for the words of the translations.
    var links: [String: [String]]?
    var body: some View {
        let p = model.palette
        VStack(alignment: .leading, spacing: 8) {
            ForEach(Array(items.enumerated()), id: \.offset) { _, r in
                let tr = sh.native(model, r.tr)
                if glosses && !voiceOver {
                    let word = sh.prefs(model).linked(r.word, acc: r.acc, sh.wordByCyr(model, r.word))
                    LinkedText(text: r.tr, own: false, links: links, size: 16, lead: AnyView(
                        HStack(alignment: .firstTextBaseline, spacing: 0) {
                            Button {
                                openWord(model, sh, router, r.word, from: from)
                            } label: {
                                wordLabel(model, sh, r.word, acc: r.acc, from: from).fontWeight(.semibold).font(.ui(16 * k))
                            }
                            .traceMarks("word", wordShown(model, sh, r.word, acc: r.acc, from: from))
                            Text("  —  ").font(.ui(16 * k)).foregroundColor(p.faint)
                        }
                        .fixedSize()
                    ), leadCopied: word + " — ", place: "related")
                } else {
                    row(r, tr)
                }
            }
        }
    }

    private func row(_ r: Related, _ tr: AttributedString) -> some View {
        let p = model.palette
        return Button {
            openWord(model, sh, router, r.word, from: from)
        } label: {
            (wordLabel(model, sh, r.word, acc: r.acc, from: from).fontWeight(.semibold)
                + Text("  —  ").foregroundColor(p.faint) + Text(tr).foregroundColor(p.text))
                .font(.ui(16 * k))
                .frame(maxWidth: .infinity, alignment: .leading)
                .multilineTextAlignment(.leading)
        }
        .copyable(sh.prefs(model).linked(r.word, acc: r.acc, sh.wordByCyr(model, r.word)) + " — " + sh.prefs(model).native(r.tr))
        .traceMarks("word", wordShown(model, sh, r.word, acc: r.acc, from: from))
        .traceMarks("related", tr)
    }
}

// The translation side only: meanings and grammar, with a button that shows the word.
struct RecallBody: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.cardScale) private var k
    let w: Word
    let typing: Bool
    let building: Bool
    let onReveal: () -> Void
    var body: some View {
        let p = model.palette
        VStack(alignment: .leading, spacing: 12) {
            if typing { TypingField() } else if building { BuiltWord() } else { Text("· · ·").font(.serif(CGFloat(model.prefs.wordSize))).foregroundStyle(p.faint) }
            GramLine(w: w)
            Meanings(w: w, hidden: true)
            // The translations of the examples as a hint; the examples themselves would give the word away.
            if !w.examples.isEmpty {
                Divider().overlay(p.divider)
                SectionLabel(text: model.deck.howToSay)
                ForEach(Array(w.examples.enumerated()), id: \.offset) { _, e in
                    Text("«\(model.prefs.native(e.tr))»").font(.ui(16 * k)).foregroundStyle(p.text)
                }
            }
            if !typing && !building {
                Button(action: onReveal) {
                    Text(t("Показать слово")).font(.ui(16 * k, .semibold)).foregroundStyle(p.accent)
                        .frame(maxWidth: .infinity).padding(.vertical, 14)
                        .background(RoundedRectangle(cornerRadius: 14).fill(p.highlight))
                }
                .padding(.top, 8)
            }
        }
    }
}

// Comparisons ("compare") and short notes ("note") share the card but not the word layout.
struct ArticleBody: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.shown) private var sh
    @Environment(\.cardScale) private var k
    let w: Word
    let links: [String: [String]]?
    var body: some View {
        let p = model.palette
        let compare = w.pos == "compare"
        VStack(alignment: .leading, spacing: 12) {
            SectionLabel(text: compare ? t("Похожие слова") : t("Заметка"))
            let title = compare ? (w.meanings.first.map { sh.native(model, $0, head: true) } ?? sh.primary(model, w.cyr, head: true))
                : sh.native(model, w.cyr, head: true)
            Text(title)
                .font(.serif(26 * k, .semibold)).foregroundStyle(p.word)
                .traceMarks("title", title)
                .accessibilityIdentifier("articleTitle")
            if compare {
                RelatedList(items: w.related, from: w.key)
                if !w.note.isEmpty { LinkedText(text: w.note, own: false, links: links, size: 16) }
            } else {
                if !w.note.isEmpty { LinkedText(text: w.note, own: false, links: links, size: 16) }
                if !w.related.isEmpty {
                    SectionLabel(text: t("Слова"))
                    RelatedList(items: w.related, from: w.key, glosses: true, links: links)
                }
            }
            if !w.examples.isEmpty {
                Divider().overlay(p.divider)
                SectionLabel(text: t("Примеры"))
                // The words in [ ] are those the article compares: links to their cards.
                ForEach(Array(w.examples.enumerated()), id: \.offset) { _, e in
                    ExampleRow(w: w, e: e, links: links)
                }
            }
        }
    }
}

// Chips that wrap onto the next line.
struct Flow<Item: Hashable, Content: View>: View {
    let items: [Item]
    let content: (Item) -> Content
    var body: some View {
        FlowLayout(spacing: 8) {
            ForEach(items, id: \.self) { content($0) }
        }
    }
}

struct FlowLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? 300
        var x: CGFloat = 0, y: CGFloat = 0, row: CGFloat = 0
        for s in subviews {
            let size = s.sizeThatFits(ProposedViewSize(width: width, height: nil))
            if x > 0 && x + size.width > width {
                x = 0
                y += row + spacing
                row = 0
            }
            x += size.width + spacing
            row = max(row, size.height)
        }
        return CGSize(width: width, height: y + row)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, row: CGFloat = 0
        for s in subviews {
            let size = s.sizeThatFits(ProposedViewSize(width: bounds.width, height: nil))
            if x > bounds.minX && x + size.width > bounds.maxX {
                x = bounds.minX
                y += row + spacing
                row = 0
            }
            s.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            row = max(row, size.height)
        }
    }
}
