import SwiftUI

// "Размер шрифта" scales the text of a card by FontSize.scale: WordBody sets the factor, and the
// views of a card take their sizes times it, the frames of the speakers and circles beside the
// text too. The same views elsewhere (the reference, the forms) have the factor 1 and keep their
// sizes. The headword has the setting for its size already. The fonts of the app are of fixed
// sizes, so the factor is all a card's text follows.
private struct CardScaleKey: EnvironmentKey {
    static let defaultValue: CGFloat = 1
}

extension EnvironmentValues {
    var cardScale: CGFloat {
        get { self[CardScaleKey.self] }
        set { self[CardScaleKey.self] = newValue }
    }
}

// A symbol beside the text of a card without a size of its own grows with the text: at the
// factor 1 it keeps the font it has, else it is that of the body times the factor.
struct CardSymbol: ViewModifier {
    @Environment(\.cardScale) private var k
    @Environment(\.font) private var font
    @ScaledMetric(relativeTo: .body) private var bodySize: CGFloat = 17

    func body(content: Content) -> some View {
        let scaled: Font? = k == 1 ? font : Font.system(size: bodySize * k)
        return content.font(scaled)
    }
}
