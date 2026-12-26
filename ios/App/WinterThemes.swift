import ReciCore
import SwiftUI

// The winter themes in the settings, each as the card screen in small, one after another with the
// edge of the next in sight. A tap on a screen or on its button chooses the theme.
// change: the button «Изменить» of the chosen theme.
struct WinterThemesRow<Change: View>: View {
    let chosen: WinterTheme?
    let width: CGFloat
    let blur: Int
    let dim: Int
    let palette: Palette
    let choose: (WinterTheme) -> Void
    let change: Change
    @Environment(\.dynamicTypeSize) private var textSize
    @Environment(\.accessibilityReduceMotion) private var still

    init(chosen: WinterTheme?, width: CGFloat, blur: Int, dim: Int, palette: Palette,
         choose: @escaping (WinterTheme) -> Void, @ViewBuilder change: () -> Change) {
        self.chosen = chosen
        self.width = width
        self.blur = blur
        self.dim = dim
        self.palette = palette
        self.choose = choose
        self.change = change()
    }

    var body: some View {
        ScrollViewReader { row in
            ScrollView(.horizontal, showsIndicators: false) {
                // Not lazy: there are six, and a test finds a screen that is out of sight.
                HStack(alignment: .top, spacing: 14) {
                    ForEach(WinterTheme.allCases, id: \.self) { theme in page(theme) }
                }
                .scrollTargetLayout()
            }
            .contentMargins(.horizontal, 18, for: .scrollContent)
            .scrollTargetBehavior(.viewAligned)
            .accessibilityIdentifier("winterRow")
            // Not scrollPosition(id:): a row just made stays at its start whatever the first value.
            .onAppear {
                guard let chosen else { return }
                row.scrollTo(chosen, anchor: .leading)
                // On iOS 26 a row that comes with its page is not laid out yet and drops the first one.
                DispatchQueue.main.async { row.scrollTo(chosen, anchor: .leading) }
            }
            .onChange(of: chosen) { _, now in
                if let now { withAnimation(still ? nil : .default) { row.scrollTo(now, anchor: .leading) } }
            }
        }
    }

    private func page(_ theme: WinterTheme) -> some View {
        let on = theme == chosen, name = t(theme.title)
        let all = WinterTheme.allCases
        let shape = RoundedRectangle(cornerRadius: 20)
        return VStack(alignment: .leading, spacing: 0) {
            Button { choose(theme) } label: {
                SmallCardScreen(theme: theme, width: width, blur: blur, dim: dim)
                    .clipShape(shape)
                    .overlay(shape.strokeBorder(on ? palette.link : palette.divider, lineWidth: on ? 3 : 1))
                    .contentShape(shape)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(name)
            .accessibilityValue("\((all.firstIndex(of: theme) ?? 0) + 1) / \(all.count)")
            .accessibilityIdentifier("theme-\(theme.rawValue)")
            .accessibilityAddTraits(on ? .isSelected : [])
            let line = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(alignment: .leading, spacing: 4)) : AnyLayout(HStackLayout(spacing: 10))
            line {
                HStack(spacing: 4) {
                    if on { Image(systemName: "checkmark").foregroundStyle(palette.link) }
                    Text(name).foregroundStyle(palette.text)
                }
                .font(.body)
                .frame(maxWidth: .infinity, alignment: .leading)
                // The screen above has told the name.
                .accessibilityHidden(true)
                if on {
                    change
                } else {
                    ThemeButton(title: t("Выбрать"), palette: palette) { choose(theme) }
                        .accessibilityLabel("\(t("Выбрать")), \(name)")
                        .layoutPriority(1)
                }
            }
            .padding(.top, 8)
            .frame(minHeight: SmallCardScreen.caption)
        }
        .frame(width: width)
    }
}

struct ThemeButton: View {
    let title: String
    let palette: Palette
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title).font(.body.weight(.semibold)).lineLimit(1).minimumScaleFactor(0.6)
                .foregroundStyle(palette.buttonLabel)
                .padding(.horizontal, 18).padding(.vertical, 8)
                .frame(minHeight: 44)
                .background(Capsule().fill(palette.buttonFill))
                .contentShape(Capsule())
        }
        .buttonStyle(.plain)
    }
}

// The card screen as a winter theme draws it, its glass included: laid out at the width of a phone and
// shrunk whole. Its text keeps its size at any text size of the system, which would leave no room for
// the rest.
struct SmallCardScreen: View {
    let theme: WinterTheme
    let width: CGFloat
    let blur: Int
    let dim: Int
    @State private var ready = false

    // The height of a screen, in widths.
    static let shape: CGFloat = 1.75
    // The height of the name and the button under it.
    static let caption: CGFloat = 58
    private static let full = CGSize(width: 360, height: 360 * shape)
    private static let palette = Palette(WinterTheme.palette)

    // The width of a screen in a page of this size: the screen is seen whole, and so is the edge of
    // the next one.
    static func width(in page: CGSize) -> CGFloat {
        max(200, min(page.width * 0.74, 300, (page.height - 90) / shape))
    }

    var body: some View {
        let full = Self.full
        content
            .frame(width: full.width, height: full.height)
            // Of its own, so that a row that scrolls does not draw the glass again.
            .coordinateSpace(name: WinterBackdrop.space)
            .environment(\.winterBackdrop, backdrop)
            .background {
                ZStack {
                    Self.palette.bg
                    if ready { WinterArtwork(theme: theme, small: true) }
                }
            }
            .scaleEffect(width / full.width, anchor: .topLeading)
            .frame(width: width, height: width * Self.shape, alignment: .topLeading)
            .accessibilityHidden(true)
            .task { ready = await WinterArtwork.loadSmall(theme) }
    }

    private var backdrop: WinterBackdrop? {
        guard ready else { return nil }
        return WinterBackdrop(theme: theme, frame: CGRect(origin: .zero, size: Self.full), radius: CGFloat(Glass.radius(blur)), dim: dim, small: true)
    }

    private var content: some View {
        let p = Self.palette
        return VStack(spacing: 12) {
            HStack {
                pill {
                    Text(verbatim: "A1").font(.ui(16, .semibold)).foregroundStyle(p.word)
                    icon("chevron.down", p.secondary)
                }
                Spacer()
                pill { ForEach(["magnifyingglass", "book", "gearshape"], id: \.self) { icon($0, p.text) } }
            }
            VStack(alignment: .leading, spacing: 0) {
                Text(t("Новое слово")).font(.ui(14)).foregroundStyle(p.secondary)
                Text(verbatim: "пријатељи").font(.serif(40)).foregroundStyle(p.word).padding(.top, 6)
                Text(t("друзья")).font(.ui(22)).foregroundStyle(p.text).padding(.top, 10)
            }
            .padding(22)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .overlay(alignment: .topTrailing) { icon("star", p.faint).padding(22) }
            .background(p.surface(RoundedRectangle(cornerRadius: 26), large: true))
            HStack(spacing: 0) {
                mark(t("Не знаю"), markDontKnow)
                mark(t("Знаю"), p.known)
            }
            .background(p.surface(Capsule()))
            HStack(spacing: 10) {
                icon("chevron.left", p.text).frame(width: 48, height: 48).background(p.surface(Circle()))
                HStack {
                    Text(t("Дальше")).font(.ui(17, .semibold))
                    Image(systemName: "arrow.right")
                }
                .foregroundStyle(p.buttonLabel)
                .frame(maxWidth: .infinity).frame(height: 48)
                .background(p.surface(Capsule(), next: true))
            }
        }
        .lineLimit(1).minimumScaleFactor(0.7)
        .padding(14)
    }

    private func pill<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        HStack(spacing: 14) { content() }
            .padding(.horizontal, 13).frame(height: 48)
            .background(Self.palette.surface(Capsule()))
    }

    private func icon(_ name: String, _ color: Color) -> some View {
        Image(systemName: name).font(.ui(19)).foregroundStyle(color)
    }

    private func mark(_ title: String, _ color: Color) -> some View {
        HStack(spacing: 7) {
            Circle().fill(color).frame(width: 8, height: 8)
            Text(title).font(.ui(14, .semibold)).foregroundStyle(Self.palette.text)
        }
        .frame(maxWidth: .infinity).padding(.vertical, 14)
    }
}
