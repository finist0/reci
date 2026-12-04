import ReciCore
import SwiftUI

// Settings → How to use: every trick that is easy to miss, from tutorial.json. Lines about another
// platform, another language learned or something this deck or these settings lack are left out;
// with VoiceOver a line about a hold names the action instead. "Show" opens the screen the line
// speaks of. The counterpart of HelpScreen.kt.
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
                    ForEach(Array(AppModel.tutorialContent.help.enumerated()), id: \.offset) { _, section in
                        let lines = section.items.compactMap { item in Tutorial.visible(item, ctx).map { (item, $0) } }
                        if !lines.isEmpty {
                            GroupTitle(text: t(section.title))
                            Panel {
                                ForEach(Array(lines.enumerated()), id: \.offset) { i, line in
                                    if i > 0 { Line() }
                                    row(t(line.1), show: line.0.show)
                                }
                            }
                        }
                    }
                }
                .padding(.bottom, 24)
            }
        }
        .background(p.bg.ignoresSafeArea())
    }

    private func row(_ text: String, show target: String?) -> some View {
        let p = model.palette
        return HStack(spacing: 8) {
            Text(text).font(.ui(15)).foregroundStyle(p.text).fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading)
            if let target {
                // VoiceOver reads the line with the button: a row of bare "Show" buttons says nothing.
                Button(t("Показать")) { open(target) }
                    .font(.ui(14, .semibold)).foregroundStyle(p.accent)
                    .accessibilityLabel("\(t("Показать")): \(text)")
                    .accessibilityIdentifier("show:\(target)")
            }
        }
        .padding(.leading, 18).padding(.trailing, 14).padding(.vertical, 11)
    }

    private func open(_ target: String) {
        if target.hasPrefix("tour:") {
            model.tourTaken()
            return router.go(.tour(String(target.dropFirst(5))))
        }
        switch target {
        case "screen:categories": router.go(.categories)
        case "screen:search": router.go(.search)
        case "screen:reference": router.go(.grammar)
        default: break
        }
    }
}
