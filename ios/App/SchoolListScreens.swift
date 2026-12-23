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
            Text(title).font(.ui(14, .medium)).foregroundStyle(on ? .white : p.text)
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
