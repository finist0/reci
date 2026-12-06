import ReciCore
import SwiftUI

// Settings → How to use: each question a card of its own, its answer under it, the cards in
// sections, from tutorial.json. Tutorial.page leaves out what is of another platform, another
// language learned, or something this deck or these settings lack; with VoiceOver a line about a
// hold names the action instead. A section with a tour has «Показать на экране ›»: it opens the
// screen and starts its tour, done or not. "Show the tours again" makes the tours wait again and
// goes to the card, where the first of them starts. The counterpart of HelpScreen.kt.
struct HelpScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver

    var body: some View {
        let p = model.palette
        // A star added or taken away brings or drops the link to the tour of the favourites.
        let _ = model.version
        let ctx = model.helpContext(reader: voiceOver)
        VStack(spacing: 0) {
            Header(title: t("Как пользоваться"))
            ScrollView {
                VStack(spacing: 0) {
                    Panel {
                        Button {
                            TourEngine.shared.showAgain()
                            router.path.removeAll()
                        } label: {
                            Text(t("Показать туры заново")).font(.ui(16, .medium)).foregroundStyle(p.accent)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .padding(.horizontal, 18).padding(.vertical, 14)
                                .contentShape(Rectangle())
                        }
                        .accessibilityIdentifier("help:tours")
                    }
                    .padding(.top, 6)
                    ForEach(Array(Tutorial.page(AppModel.helpContent.help, ctx).enumerated()), id: \.offset) { _, section in
                        title(t(section.title), tour: section.show)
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

    // «Показать на экране ›» of a section: its screen with its tour, done or not, asked for. The
    // card is the one at the bottom of the stack.
    private func show(_ tour: String) {
        let engine = TourEngine.shared
        if tour == Tours.card {
            router.path.removeAll()
            engine.start(Tours.card, depth: 0)
        } else if let route = Route.showing(tour) {
            router.go(route)
            engine.start(tour, depth: router.path.count)
        }
    }

    // The name of a section over its cards, and the link to its tour at the other end of the line.
    private func title(_ text: String, tour: String?) -> some View {
        let p = model.palette
        return HStack(spacing: 8) {
            Text(text.uppercased()).font(.ui(12, .semibold)).tracking(1).foregroundStyle(p.accent)
                .frame(maxWidth: .infinity, alignment: .leading)
                .accessibilityAddTraits(.isHeader)
            if let tour {
                Button { show(tour) } label: {
                    Text(t("Показать на экране") + " ›").font(.ui(14, .semibold)).foregroundStyle(p.link)
                        .padding(.horizontal, 12)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                // VoiceOver reads the section with the link: a row of bare links says nothing.
                .accessibilityLabel(t("Показать на экране") + ": " + text)
                .accessibilityIdentifier("help.show:" + tour)
            }
        }
        .padding(.leading, 26).padding(.trailing, 12).padding(.top, 14).padding(.bottom, 4)
        .frame(minHeight: 44)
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
