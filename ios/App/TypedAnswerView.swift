import ReciCore
import SwiftUI

// «С клавиатуры» on the card: what TypedAnswer checks, as the card shows it.

// The field that stands where the word is hidden. An empty answer is «Не помню».
struct TypingField: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.cardScale) private var k
    @State private var text = ""
    @FocusState private var focused: Bool

    var body: some View {
        let p = model.palette
        VStack(alignment: .leading, spacing: 10) {
            TextField(t("Напишите слово"), text: $text)
                .textInputAutocapitalization(.never).autocorrectionDisabled()
                .submitLabel(.done)
                .focused($focused)
                .onSubmit { check(text) }
                .font(.serif(22 * k, .semibold)).foregroundStyle(p.text)
                .padding(.horizontal, 14).padding(.vertical, 10)
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(p.accent))
                .accessibilityIdentifier("typedWord")
            HStack(spacing: 14) {
                Button { check(text) } label: {
                    Text(t("Проверить")).font(.ui(16 * k, .semibold)).foregroundStyle(p.accent)
                        .padding(.horizontal, 20).padding(.vertical, 10)
                        .background(Capsule().fill(p.highlight))
                }
                .accessibilityIdentifier("checkTyped")
                Button { check("") } label: {
                    Text(t("Не помню")).font(.ui(15 * k)).foregroundStyle(p.accent).padding(.vertical, 10)
                }
                .accessibilityIdentifier("giveUp")
            }
            .buttonStyle(.plain)
        }
        .padding(.trailing, 40).padding(.bottom, 8)
        .onAppear { if model.takeTurn() { focused = true } }
    }

    private func check(_ typed: String) {
        model.checkTyped(typed)
        if let v = model.showing?.verdict, let said = verdictText(v) { UIAccessibility.post(notification: .announcement, argument: said) }
    }
}

// slips: the wrong tiles taken, none where the word was typed.
func verdictText(_ v: TypedAnswer.Verdict, slips: Int = 0) -> String? {
    if slips > 0 { return slips == 1 ? t("Почти: одна ошибка") : t("Ошибок: %d", slips) }
    switch v.kind {
    case .empty: return nil
    case .right: return t("Верно")
    case .loose: return t("Верно, но пишется так:")
    case .wrong: return t("Неверно")
    case .near:
        switch v.hint {
        case .se: return t("Почти: посмотрите на возвратную частицу")
        case .article: return t("Почти: посмотрите на артикль")
        case .marks: return t("Почти: посмотрите на буквы")
        case .part: return t("Почти: это одно из слов карточки")
        case .synonym: return t("Тоже верно, но на этой карточке другое слово")
        default: return t("Почти: похоже на опечатку")
        }
    }
}

// Above the word once it is checked: the verdict, and what was typed against the word.
struct VerdictBox: View {
    @EnvironmentObject var model: AppModel
    let verdict: TypedAnswer.Verdict
    var slips = 0

    var body: some View {
        if let title = verdictText(verdict, slips: slips) {
            let p = model.palette
            let k = CGFloat(FontSize.scale(model.prefs.wordSize))
            VStack(alignment: .leading, spacing: 4) {
                Text(title).font(.ui(16 * k, .semibold))
                    .foregroundStyle(verdict.kind == .wrong ? markDontKnow : verdict.kind == .near ? p.accent : p.known)
                    .accessibilityIdentifier("verdict")
                if verdict.kind != .right && !verdict.diff.isEmpty {
                    verdict.diff.reduce(Text(verbatim: "")) { $0 + run($1, 22 * k) }
                        .font(.serif(22 * k, .semibold)).foregroundStyle(p.text)
                        .fixedSize(horizontal: false, vertical: true)
                        .accessibilityLabel(verdict.diff.map(\.text).joined())
                        .accessibilityIdentifier("compared")
                }
                if verdict.kind == .near {
                    Text(t("Оцените сами: «Знаю» или «Не знаю»")).font(.ui(13 * k)).foregroundStyle(p.secondary)
                }
            }
            .padding(.trailing, 40).padding(.bottom, 8)
        }
    }

    private func run(_ r: TypedAnswer.Run, _ size: CGFloat) -> Text {
        // A space alone would not be seen.
        let text = r.kind != .equal && r.text == " " ? OpenBox.inText(size) : Text(verbatim: r.text)
        switch r.kind {
        case .equal: return text
        case .marked: return text.underline()
        case .extra: return text.strikethrough().foregroundColor(markDontKnow)
        case .missing: return text.underline().foregroundColor(model.palette.secondary)
        }
    }
}
