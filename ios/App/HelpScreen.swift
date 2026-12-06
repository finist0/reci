import ReciCore
import SwiftUI

// Settings → How to use: each question a card of its own, its answer under it, the cards in
// sections, from tutorial.json. Tutorial.page leaves out what is of another platform, another
// language learned, or something this deck or these settings lack; with VoiceOver a line about a
// hold names the action instead. A section's link to its tour («Показать на экране ›») waits for
// the tours of this app; until then the 2.8 tour and its hints keep their buttons at the top.
// The counterpart of HelpScreen.kt.
struct HelpScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver
    @State private var reset = false

    var body: some View {
        let p = model.palette
        let ctx = model.tutorialContext(reader: voiceOver)
        VStack(spacing: 0) {
            Header(title: t("Как пользоваться"))
            ScrollView {
                VStack(spacing: 0) {
                    Panel {
                        Button {
                            model.tourTaken()
                            router.go(.tour(nil))
                        } label: {
                            Text(t("Пройти тур заново")).font(.ui(16, .medium)).foregroundStyle(p.accent)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.horizontal, 18).padding(.vertical, 14)
                                .contentShape(Rectangle())
                        }
                        .accessibilityIdentifier("help:tour")
                        Line()
                        Button {
                            model.showHintsAgain()
                            reset = true
                            AccessibilityNotification.Announcement(t("Подсказки снова будут показываться.")).post()
                        } label: {
                            Text(t("Снова показывать подсказки")).font(.ui(16, .medium)).foregroundStyle(p.accent)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.horizontal, 18).padding(.vertical, 14)
                                .contentShape(Rectangle())
                        }
                        .accessibilityIdentifier("help:hints")
                    }
                    .padding(.top, 6)
                    if reset {
                        Text(t("Подсказки снова будут показываться.")).font(.ui(13)).foregroundStyle(p.secondary)
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .padding(.horizontal, 26).padding(.top, 8)
                    }
                    ForEach(Array(Tutorial.page(AppModel.tutorialContent.help, ctx).enumerated()), id: \.offset) { _, section in
                        GroupTitle(text: t(section.title))
                            .accessibilityAddTraits(.isHeader)
                        VStack(spacing: 8) {
                            ForEach(Array(section.cards.enumerated()), id: \.offset) { _, card in
                                self.card(card)
                            }
                        }
                        .padding(.horizontal, 14)
                    }
                }
                .padding(.bottom, 24)
            }
        }
        .background(p.bg.ignoresSafeArea())
    }

    // A question in bold with the lines of its answer, read by VoiceOver as one.
    private func card(_ card: Tutorial.ShownCard) -> some View {
        let p = model.palette
        return VStack(alignment: .leading, spacing: 6) {
            Text(t(card.title)).font(.ui(16, .semibold)).foregroundStyle(p.text)
                .fixedSize(horizontal: false, vertical: true)
            ForEach(Array(card.lines.enumerated()), id: \.offset) { _, line in
                Text(t(line)).font(.ui(15)).foregroundStyle(p.text)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 18).padding(.vertical, 14)
        .background(RoundedRectangle(cornerRadius: 16).fill(p.card))
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("helpCard")
    }
}
