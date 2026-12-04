import ReciCore
import SwiftUI

// The tour of the hidden tricks: a step to a screen, with what is hidden and the one live part of
// the card it is about. The parts are the app's own components, but their taps and holds change
// only this screen: never the progress, the favourites or the settings, and they open no other
// screen. The steps and their texts come from tutorial.json. The counterpart of TourScreen.kt.
struct TourScreen: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @AccessibilityFocusState private var titleFocused: Bool
    @State private var step: Int
    @State private var feedback: String?
    private let from: String?

    init(from id: String?) {
        from = id
        _step = State(initialValue: 0)
    }

    var body: some View {
        let p = model.palette
        let ctx = model.tutorialContext(reader: voiceOver)
        let steps = Tutorial.steps(AppModel.tutorialContent, ctx)
        VStack(spacing: 0) {
            if steps.isEmpty {
                Header(title: t("Тур по скрытым приёмам"))
            } else {
                let i = min(max(step, 0), steps.count - 1)
                let s = steps[i]
                let last = i == steps.count - 1
                HStack {
                    Text(t("Шаг %d из %d", i + 1, steps.count)).font(.ui(13)).foregroundStyle(p.secondary)
                    Spacer()
                    Button { dismiss() } label: {
                        Image(systemName: "xmark").font(.ui(16, .semibold)).foregroundStyle(p.text)
                            .frame(width: 44, height: 44).background(Circle().fill(p.card))
                    }
                    .accessibilityLabel(t("Закрыть"))
                    .accessibilityIdentifier("tour:close")
                }
                .padding(.leading, 26).padding(.trailing, 14).padding(.top, 8)
                ScrollView {
                    VStack(alignment: .leading, spacing: 0) {
                        Text(t(s.title)).font(.serif(24, .semibold)).foregroundStyle(p.word)
                            .padding(.horizontal, 26).padding(.top, 8).padding(.bottom, 10)
                            .accessibilityAddTraits(.isHeader)
                            .accessibilityFocused($titleFocused)
                            .accessibilityIdentifier("tour:\(s.id)")
                        ForEach(Array(s.lines.compactMap { Tutorial.visible($0, ctx) }.enumerated()), id: \.offset) { _, line in
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                Text("•").foregroundStyle(p.accent)
                                Text(t(line)).font(.ui(16)).foregroundStyle(p.text).fixedSize(horizontal: false, vertical: true)
                            }
                            .padding(.horizontal, 26).padding(.vertical, 4)
                        }
                        TourDemo(id: s.id) { text in
                            feedback = text
                            AccessibilityNotification.Announcement(text).post()
                        }
                        .id(i)
                        .padding(.horizontal, 12).padding(.vertical, 16)
                        .frame(maxWidth: .infinity)
                        .background(RoundedRectangle(cornerRadius: 20).fill(p.card))
                        .padding(.horizontal, 14).padding(.top, 18).padding(.bottom, 10)
                        // Without it the demo's id would replace the ids of the buttons in it.
                        .accessibilityElement(children: .contain)
                        .accessibilityIdentifier("tour:demo")
                        if let feedback {
                            Text(feedback).font(.ui(14)).foregroundStyle(p.accent)
                                .padding(.horizontal, 26).padding(.bottom, 16)
                                .accessibilityIdentifier("tour:feedback")
                        }
                    }
                }
                HStack(spacing: 10) {
                    if i > 0 {
                        Button { go(i - 1) } label: {
                            Image(systemName: "chevron.left").font(.ui(20, .semibold)).foregroundStyle(p.text)
                                .frame(width: 54, height: 54).background(Circle().fill(p.card))
                        }
                        .accessibilityLabel(t("Назад"))
                    }
                    Button { if last { dismiss() } else { go(i + 1) } } label: {
                        Text(last ? t("Готово") : t("Дальше")).font(.ui(17, .semibold)).foregroundStyle(.white)
                            .frame(maxWidth: .infinity).frame(height: 54)
                            .background(Capsule().fill(p.accent))
                    }
                    .accessibilityIdentifier("tour:next")
                }
                .padding(.horizontal, 14).padding(.top, 6).padding(.bottom, 12)
            }
        }
        .background(p.bg.ignoresSafeArea())
        .onAppear {
            if let from, let i = steps.firstIndex(where: { $0.id == from }) { step = i }
        }
    }

    private func go(_ i: Int) {
        step = i
        feedback = nil
        titleFocused = true
    }
}

// The live part of a step. `tell` says what the gesture would do on a real card.
private struct TourDemo: View {
    @EnvironmentObject var model: AppModel
    let id: String
    let tell: (String) -> Void
    @State private var answered: Int?
    @State private var fav = false
    @State private var sel: Set<String> = ["L1"]
    @State private var dir = ""
    @State private var off: Set<String> = []
    @State private var inText = false
    // Links inside the word go to a router of their own, which no screen follows.
    @StateObject private var nowhere = Router()

    var body: some View {
        let p = model.palette
        switch id {
        case "hold":
            MarksRow(answered: answered, article: false) { a, learned in
                answered = a
                if learned { tell(t("Так слово сразу стало бы выученным. Здесь прогресс не меняется.")) }
            }
        case "back":
            HStack(spacing: 10) {
                Button { tell(t("Так возвращается прошлая карточка.")) } label: {
                    Image(systemName: "chevron.left").font(.ui(20, .semibold)).foregroundStyle(p.text)
                        .frame(width: 54, height: 54).background(Circle().fill(p.panel))
                }
                .accessibilityLabel(t("Предыдущее слово"))
                .accessibilityIdentifier("tour:prev")
                MarksRow(answered: answered ?? Mark.dontKnow, article: false) { a, _ in answered = a }
            }
        case "links":
            if let w = model.demoWord {
                WordBody(w: w).environmentObject(nowhere)
                    .onAppear {
                        nowhere.onGo = { r in
                            switch r {
                            case .forms: tell(t("Так открывается таблица форм."))
                            case .detail: tell(t("Так открывается карточка слова."))
                            default: tell(t("Так открывается статья справочника."))
                            }
                        }
                    }
            }
        case "star":
            StarIcon(fav: fav).frame(width: 44, height: 44)
                .contentShape(Rectangle())
                .gesture(
                    LongPressGesture(minimumDuration: 0.5).onEnded { _ in tell(t("Так открывается список избранного.")) }
                        .exclusively(before: TapGesture().onEnded { fav.toggle() })
                )
                .accessibilityElement()
                .accessibilityLabel(t("Избранное"))
                .accessibilityAddTraits(.isButton)
                .accessibilityAddTraits(fav ? .isSelected : [])
                .accessibilityAction { fav.toggle() }
                .accessibilityAction(named: t("Список избранного")) { tell(t("Так открывается список избранного.")) }
                .accessibilityIdentifier("tour:demoStar")
        case "learn":
            let level = Labels.levels[0], topic = Labels.topics[0], mark = Labels.lists[0]
            FlowLayout(spacing: 8) {
                chip(level.1, id: "L\(level.0)")
                chip(topic.1, id: "T:\(topic.0)")
                chip(mark.1, id: mark.0)
            }
        case "search":
            let d = model.deck
            VStack(alignment: .leading, spacing: 10) {
                FlowLayout(spacing: 8) {
                    toggle("\(d.target) ⇄ \(d.native)", on: dir == "", id: "dir:") { dir = "" }
                    toggle("\(d.target) → \(d.native)", on: dir == d.target, id: "dir:\(d.target)") { dir = d.target }
                    toggle("\(d.native) → \(d.target)", on: dir == d.native, id: "dir:\(d.native)") { dir = d.native }
                }
                FlowLayout(spacing: 8) {
                    ForEach([("words", "Слова и выражения"), ("compare", "Похожие слова"), ("articles", "Статьи")], id: \.0) { type, name in
                        toggle(t(name), on: !off.contains(type), id: "kind:\(type)") {
                            if off.contains(type) { off.remove(type) } else { off.insert(type) }
                        }
                    }
                    toggle(t("Перевод"), on: inText, id: "inText") { inText.toggle() }
                }
            }
        default:
            EmptyView()
        }
    }

    private func chip(_ title: String, id: String) -> some View {
        let p = model.palette
        let on = sel.contains(id)
        return Text(title).font(.ui(14, .medium)).foregroundStyle(on ? .white : p.text)
            .padding(.horizontal, 14).padding(.vertical, 8)
            .background(Capsule().fill(on ? p.accent : p.panel))
            .overlay(Capsule().stroke(on ? p.accent : p.divider))
            .contentShape(Capsule())
            .gesture(
                LongPressGesture(minimumDuration: 0.5).onEnded { _ in tell(t("Так открывается список слов.")) }
                    .exclusively(before: TapGesture().onEnded { if on { sel.remove(id) } else { sel.insert(id) } })
            )
            .accessibilityAddTraits(.isButton)
            .accessibilityAddTraits(on ? .isSelected : [])
            .accessibilityAction(named: t("Список слов")) { tell(t("Так открывается список слов.")) }
            .accessibilityIdentifier("tour:\(id)")
    }

    private func toggle(_ title: String, on: Bool, id: String, _ action: @escaping () -> Void) -> some View {
        let p = model.palette
        return Button(action: action) {
            Text(title).font(.ui(14, .medium)).foregroundStyle(on ? .white : p.text)
                .padding(.horizontal, 14).padding(.vertical, 8)
                .background(Capsule().fill(on ? p.accent : p.panel))
                .overlay(Capsule().stroke(on ? p.accent : p.divider))
        }
        .accessibilityAddTraits(on ? .isSelected : [])
        .accessibilityIdentifier("tour:\(id)")
    }
}
