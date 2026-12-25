import SwiftUI
import UIKit

// A choice: a field with the value in it that unfolds into the list of its entries, as on the web
// (web/v225/menu.js) and on Android (ChoiceMenu.kt). Open, a box of its own lies over the field at
// the same place: its first line is the value as it stood, the others come under it, and the box
// grows down only. The menus of the system hang beside their value and have colours of their own.
//
// A field stands in a screen with .choiceHost(), which draws the box over all of it.

// Where a view stands on the screen: UIKit tells it at once, also after a scroll made here.
final class Spot {
    weak var view: UIView?
}

private struct SpotReader: UIViewRepresentable {
    let spot: Spot
    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.isUserInteractionEnabled = false
        spot.view = view
        return view
    }
    func updateUIView(_ view: UIView, context: Context) { spot.view = view }
}

private let edge: CGFloat = 8
private let unfolding = 0.15
private let leadWidth: CGFloat = 19 * uiScale
private let lineStart: CGFloat = 14, lineEnd: CGFloat = 10, lineGap: CGFloat = 8
private let arrowWidth: CGFloat = 16 * uiScale
private let corner: CGFloat = 10

// How a long list is searched: a line under the first one, over the entries that scroll. Entries are
// told by their place in the options.
struct ChoiceSearch {
    let label: String
    // What stands in place of the entries when none is found.
    let none: String
    // The entry that stays under the list whatever is typed.
    var kept: Int?
    // Of each entry, for its identifier.
    let names: [String]
    // The entries a text finds, the best first.
    let find: (String) -> [Int]
}

// The choice open in a screen, if any.
@MainActor final class OpenChoice: ObservableObject {
    struct Choice {
        let options: [String]
        let widths: [String]
        // A field of the import may have none.
        var selected: Int?
        let empty: String
        var text: String { selected.map { options[$0] } ?? empty }
        let search: ChoiceSearch?
        let lead: String?
        let fill: Bool
        let font: Font
        let textSize: DynamicTypeSize
        let palette: Palette
        let field: Spot
        let pick: (Int) -> Void
    }
    // The first line in the screen, the height of the entries under it and the room they have.
    struct Place: Equatable {
        var line: CGRect = .zero
        var rest: CGFloat = 0
        var room: CGFloat = 0
    }

    @Published private(set) var choice: Choice?
    @Published private(set) var place = Place()
    @Published private(set) var unfolded = false
    let screen = Spot()
    private var page: UIScrollView?
    // The inset the page had before it was made longer.
    private var inset: CGFloat?
    private var moves: NSKeyValueObservation?
    // The place of the keyboard on the screen of the device, followed while a list to search is open.
    private var keyboard: CGRect?
    private var keyboardMoves = [NSObjectProtocol]()

    func open(_ new: Choice) {
        drop()
        guard let field = new.field.view, let screen = screen.view, let window = field.window else { return }
        window.endEditing(true)
        // A chip stands above its page, in a row that scrolls sideways.
        if new.lead != nil, let row = field.nearest({ _ in true }) {
            row.scrollRectToVisible(row.convert(field.bounds, from: field), animated: false)
        }
        let bounds = screen.convert(field.bounds, from: field)
        var width = bounds.width
        if new.lead != nil {
            width = min(size(ChoiceLine(new, up: true).fixedSize(), new).width, screen.bounds.width - edge - bounds.minX)
        }
        place = Place(line: CGRect(x: 0, y: 0, width: width, height: bounds.height), rest: height(new, width))
        choice = new
        if new.search != nil { followKeyboard() }
        if new.lead == nil { makeRoom(field, screen) }
        settle()
        moves = page?.observe(\.contentOffset) { [weak self] _, _ in
            MainActor.assumeIsolated { self?.settle() }
        }
        // Drawn folded first, or there is nothing to unfold from.
        DispatchQueue.main.async { [self] in
            guard choice != nil else { return }
            settle()
            if UIAccessibility.isReduceMotionEnabled { unfolded = true }
            else { withAnimation(.easeOut(duration: unfolding)) { unfolded = true } }
        }
    }

    // Folds the box, with the entry picked in its first line, if any; it counts once folded.
    func close(_ picked: Int? = nil) {
        guard let now = choice, unfolded else { return }
        if now.search != nil { screen.view?.window?.endEditing(true) }
        if let picked { choice?.selected = picked }
        let done = { [weak self] in
            self?.drop()
            if let picked, picked != now.selected { now.pick(picked) }
        }
        if UIAccessibility.isReduceMotionEnabled { done() }
        else { withAnimation(.easeOut(duration: unfolding)) { unfolded = false } completion: { done() } }
    }

    func drop() {
        guard choice != nil else { return }
        moves = nil
        for token in keyboardMoves { NotificationCenter.default.removeObserver(token) }
        keyboardMoves = []
        keyboard = nil
        if let page, let inset {
            page.contentInset.bottom = inset
            // UIKit leaves a page past its end where it is.
            let end = page.contentSize.height + page.adjustedContentInset.bottom - page.bounds.height
            page.contentOffset.y = min(page.contentOffset.y, max(end, -page.adjustedContentInset.top))
        }
        inset = nil
        page = nil
        unfolded = false
        choice = nil
    }

    // The screen has another size: turned, it lays the field out anew, and the box folds. The
    // keyboard of a search may only move or shorten a sheet.
    func resized(_ old: CGSize, _ new: CGSize) {
        if choice?.search != nil, old.width == new.width { refit() } else { drop() }
    }

    private func followKeyboard() {
        keyboardMoves = [UIResponder.keyboardWillChangeFrameNotification, UIResponder.keyboardDidChangeFrameNotification].map { name in
            NotificationCenter.default.addObserver(forName: name, object: nil, queue: .main) { [weak self] note in
                let frame = note.userInfo?[UIResponder.keyboardFrameEndUserInfoKey] as? CGRect
                MainActor.assumeIsolated {
                    self?.keyboard = frame
                    self?.refit()
                }
            }
        }
    }

    private func refit() {
        guard unfolded, let field = choice?.field.view, let screen = screen.view else { return }
        makeRoom(field, screen)
        settle()
    }

    // The height of all under the first line. The entries of a list to search are too many to lay out:
    // it is as high as a few of them.
    private func height(_ c: Choice, _ width: CGFloat) -> CGFloat {
        guard c.search != nil else { return size(ChoiceRows(choice: c) { _ in }.frame(width: width), c, width: width).height }
        let row = size(ChoiceEntry(choice: c, i: 0) { _ in }.frame(width: width), c, width: width).height
        return row * CGFloat(min(c.options.count, 9) + 1)
    }

    private func size<V: View>(_ view: V, _ c: Choice, width: CGFloat = .greatestFiniteMagnitude) -> CGSize {
        UIHostingController(rootView: view.dynamicTypeSize(c.textSize))
            .sizeThatFits(in: CGSize(width: width, height: .greatestFiniteMagnitude))
    }

    // The lowest a box may reach in the screen.
    private func bottom(_ screen: UIView) -> CGFloat {
        guard let window = screen.window else { return screen.bounds.maxY - edge }
        var safe = window.bounds.inset(by: window.safeAreaInsets)
        // One that floats covers no edge of the window, and one of a hardware keyboard is below it.
        if let keyboard = keyboard.map({ window.convert($0, from: window.screen.coordinateSpace) }),
           keyboard.maxY >= window.bounds.maxY - 1, keyboard.minY < safe.maxY {
            safe.size.height = max(0, keyboard.minY - safe.minY)
        }
        return min(screen.bounds.maxY, screen.convert(safe, from: window).maxY) - edge
    }

    // The box only grows down, so the page goes up for it, past its end if need be: no further than
    // to its own top. What does not fit even so scrolls in the box.
    private func makeRoom(_ field: UIView, _ screen: UIView) {
        guard let page = field.nearest({ $0.contentSize.width <= $0.bounds.width + 1 }) else { return }
        self.page = page
        let line = screen.convert(field.bounds, from: field)
        let top = screen.convert(page.bounds, from: page).minY + page.adjustedContentInset.top + edge
        let up = min(line.maxY + place.rest - bottom(screen), line.minY - top)
        guard up > 0 else { return }
        let left = page.contentSize.height + page.adjustedContentInset.bottom - page.bounds.height - page.contentOffset.y
        if up > left {
            if inset == nil { inset = page.contentInset.bottom }
            page.contentInset.bottom += up - left
        }
        page.contentOffset.y += up
        page.layoutIfNeeded()
    }

    // The box over the field, wherever a scroll or the rows of a form being laid out put it.
    private func settle() {
        guard let field = choice?.field.view, let screen = screen.view else { return }
        var now = place
        now.line.origin = screen.convert(field.bounds, from: field).origin
        now.room = bottom(screen) - now.line.maxY
        if now != place { place = now }
    }
}

private extension UIView {
    // The scroll view it stands in, the innermost of those asked for.
    func nearest(_ fits: (UIScrollView) -> Bool) -> UIScrollView? {
        var up = superview
        while let view = up {
            if let scroll = view as? UIScrollView, fits(scroll) { return scroll }
            up = view.superview
        }
        return nil
    }
}

// The line of a field, and the first line of its box: the same view, so that both look alike. As
// wide as the longest of [widths], which stand unseen under the value.
private struct ChoiceLine: View {
    let palette: Palette
    let lead: String?
    let text: String?
    let widths: [String]
    let font: Font
    var up = false
    var tint: Color?
    // As wide as all the room it has.
    var fill = false

    var body: some View {
        HStack(spacing: lineGap) {
            if let lead {
                Image(systemName: lead).font(.system(size: 15 * uiScale, weight: .medium)).frame(width: leadWidth)
                    .foregroundStyle(tint ?? palette.secondary)
            }
            if let text {
                ZStack(alignment: .leading) {
                    VStack(alignment: .leading, spacing: 0) {
                        // Each of no height: a row of a form grows by all that stands above its first baseline.
                        ForEach(widths.indices, id: \.self) { Text(widths[$0]).lineLimit(1).frame(height: 0) }
                    }
                    .hidden()
                    Text(arrowed(text, size: 16, weight: .semibold)).foregroundStyle(palette.link)
                        .fixedSize(horizontal: false, vertical: true)
                }
                .font(font.weight(.semibold))
                .frame(maxWidth: fill ? .infinity : nil, alignment: .leading)
            }
            Image(systemName: "chevron.down").font(.system(size: 13 * uiScale, weight: .semibold))
                .rotationEffect(.degrees(up ? 180 : 0)).frame(width: arrowWidth)
                .foregroundStyle(tint ?? palette.secondary)
        }
        .padding(.leading, lineStart).padding(.trailing, lineEnd).padding(.vertical, 6)
        .frame(minHeight: lead == nil ? 44 : 33)
        .contentShape(Rectangle())
    }
}

private extension ChoiceLine {
    init(_ c: OpenChoice.Choice, up: Bool) {
        self.init(palette: c.palette, lead: c.lead, text: c.text, widths: c.widths, font: c.font, up: up, fill: c.fill)
    }
}

// An entry under the first line.
private struct ChoiceEntry: View {
    let choice: OpenChoice.Choice
    let i: Int
    let pick: (Int) -> Void

    var body: some View {
        Button { pick(i) } label: {
            Text(arrowed(choice.options[i], size: 16, weight: .regular)).font(choice.font).foregroundStyle(choice.palette.text)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, minHeight: 32, alignment: .leading)
                // Under the text of the first line, and no wider than it.
                .padding(.leading, lineStart + (choice.lead == nil ? 0 : leadWidth + lineGap))
                .padding(.trailing, lineEnd + arrowWidth + lineGap).padding(.vertical, 6)
                .contentShape(Rectangle())
        }
        .buttonStyle(EntryStyle(palette: choice.palette))
        .accessibilityIdentifier("choice:" + (choice.search?.names[i] ?? String(i)))
    }
}

// The entries in their usual order.
private struct ChoiceRows: View {
    let choice: OpenChoice.Choice
    let pick: (Int) -> Void

    var body: some View {
        VStack(spacing: 0) {
            ForEach(choice.options.indices.filter { $0 != choice.selected }, id: \.self) { ChoiceEntry(choice: choice, i: $0, pick: pick) }
        }
    }
}

// A long list with the line it is searched by. The line waits for a tap: the keyboard would come over
// the entries.
private struct SearchedRows: View {
    let choice: OpenChoice.Choice
    let search: ChoiceSearch
    let pick: (Int) -> Void
    @State private var query = ""
    // What the query finds, nil for a blank one.
    @State private var found: [Int]?

    var body: some View {
        let p = choice.palette
        let seen = (found ?? Array(choice.options.indices)).filter { $0 != choice.selected && $0 != search.kept }
        VStack(spacing: 0) {
            HStack(spacing: lineGap) {
                Image(systemName: "magnifyingglass").font(choice.font).foregroundStyle(p.secondary).accessibilityHidden(true)
                TextField(search.label, text: $query, prompt: Text(search.label).foregroundStyle(p.secondary))
                    .font(choice.font).foregroundStyle(p.text)
                    .textInputAutocapitalization(.never).autocorrectionDisabled().submitLabel(.go)
                    // The best match may be the value chosen, not in the rows: then it stays chosen.
                    .onSubmit { if let first = found?.first(where: { $0 != search.kept }) { pick(first) } }
                    .accessibilityIdentifier("choice:search")
            }
            .padding(.leading, lineStart).padding(.trailing, lineEnd).frame(minHeight: 44)
            line
            // The value chosen is in the first line: found, it is not said to be missing.
            if found?.contains(where: { $0 != search.kept }) == false {
                Text(search.none).font(choice.font).foregroundStyle(p.secondary)
                    .padding(.horizontal, lineStart).padding(.vertical, 10)
                    .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                    .accessibilityIdentifier("choice:none")
            } else {
                ScrollView {
                    LazyVStack(spacing: 0) {
                        ForEach(seen, id: \.self) { ChoiceEntry(choice: choice, i: $0, pick: pick) }
                    }
                }
                // What is found begins at the top.
                .id(query)
            }
            if let kept = search.kept, kept != choice.selected {
                line
                ChoiceEntry(choice: choice, i: kept, pick: pick).layoutPriority(1)
            }
        }
        .onChange(of: query) {
            found = query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty ? nil : search.find(query)
            if found?.isEmpty == true { UIAccessibility.post(notification: .announcement, argument: search.none) }
        }
    }

    private var line: some View { Rectangle().fill(choice.palette.divider).frame(height: 1) }
}

private struct EntryStyle: ButtonStyle {
    let palette: Palette
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.background(configuration.isPressed ? palette.highlight : .clear)
    }
}

private struct ChoiceBox: View {
    @ObservedObject var open: OpenChoice
    let choice: OpenChoice.Choice
    @AccessibilityFocusState private var onHead: Bool

    var body: some View {
        let p = choice.palette, at = open.place
        let rest = min(at.rest, max(0, at.room))
        VStack(spacing: 0) {
            Button { open.close() } label: {
                ChoiceLine(choice, up: true).frame(width: at.line.width, height: at.line.height, alignment: .leading)
            }
            .buttonStyle(.plain)
            .accessibilityLabel(choice.text)
            .accessibilityAddTraits(.isSelected)
            .accessibilityIdentifier("choice:head")
            .accessibilityFocused($onHead)
            Group {
                if let search = choice.search { SearchedRows(choice: choice, search: search, pick: pick) }
                else if at.rest > rest { ScrollView { ChoiceRows(choice: choice, pick: pick) } }
                else { ChoiceRows(choice: choice, pick: pick) }
            }
            .frame(width: at.line.width, height: rest)
            .overlay(alignment: .top) { Rectangle().fill(p.divider).frame(height: 1) }
            .frame(height: open.unfolded ? rest : 0, alignment: .top)
            .clipped()
        }
        .background(p.card)
        .clipShape(RoundedRectangle(cornerRadius: corner))
        .overlay(RoundedRectangle(cornerRadius: corner).strokeBorder(p.faint).allowsHitTesting(false))
        .shadow(color: .black.opacity(open.unfolded ? 0.25 : 0), radius: 12, y: 6)
        .accessibilityElement(children: .contain)
        .accessibilityAddTraits(.isModal)
        .accessibilityIdentifier("choiceBox")
        .accessibilityAction(.escape) { open.close() }
        .offset(x: at.line.minX, y: at.line.minY)
        .onAppear { onHead = true }
    }

    private func pick(_ i: Int) {
        TouchLog.note("picked \(choice.options[i])")
        open.close(i)
    }
}

private struct ChoiceHost: ViewModifier {
    @StateObject private var open = OpenChoice()

    func body(content: Content) -> some View {
        content.environmentObject(open)
            .overlay {
                GeometryReader { screen in
                    ZStack(alignment: .topLeading) {
                        SpotReader(spot: open.screen).allowsHitTesting(false)
                        if let choice = open.choice {
                            // A tap beside the box folds it and does nothing else.
                            Color.clear.contentShape(Rectangle()).onTapGesture { open.close() }.accessibilityHidden(true)
                            ChoiceBox(open: open, choice: choice)
                        }
                    }
                    .onChange(of: screen.size) { old, new in open.resized(old, new) }
                }
                .ignoresSafeArea()
            }
            .onDisappear { open.drop() }
    }
}

extension View {
    func choiceHost() -> some View { modifier(ChoiceHost()) }
}

// The field of a choice. With [lead], a drawing, it is a chip that shows its value only while open.
struct ChoiceField: View {
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var open: OpenChoice
    @Environment(\.dynamicTypeSize) private var textSize
    let options: [String]
    // The texts of all fields that are to be of one width with this one.
    var widths: [String]?
    let selected: Int?
    var lead: String?
    var on = false
    var fill = false
    var font: Font = .ui(16)
    // What stands in the field while nothing is chosen.
    var empty = "—"
    var search: ChoiceSearch?
    let onSelect: (Int) -> Void
    var value: String { selected.map { options[$0] } ?? empty }
    @State private var spot = Spot()
    @AccessibilityFocusState private var focused: Bool

    var body: some View {
        let p = model.palette
        Button(action: unfold) {
            ChoiceLine(palette: p, lead: lead, text: lead == nil ? value : nil, widths: lineWidths, font: font, tint: on ? p.buttonLabel : nil, fill: fill)
                .background(RoundedRectangle(cornerRadius: corner).fill(on ? p.buttonFill : p.card))
                .overlay(RoundedRectangle(cornerRadius: corner).strokeBorder(on ? p.buttonFill : p.faint))
                .background(SpotReader(spot: spot).allowsHitTesting(false))
        }
        .buttonStyle(.plain)
        .accessibilityFocused($focused)
        .onChange(of: open.choice?.field === spot) { was, _ in if was { focused = true } }
    }

    // A field as wide as its place needs no texts to be as wide as, and hundreds of them take a while.
    private var lineWidths: [String] { fill ? [] : widths ?? options }

    private func unfold() {
        open.open(.init(options: options, widths: lineWidths, selected: selected, empty: empty, search: search, lead: lead, fill: fill, font: font, textSize: textSize,
                        palette: model.palette, field: spot, pick: onSelect))
    }
}

// A row with the title of a choice and its field, which goes below a title too long for one line.
struct MenuChoice: View {
    @EnvironmentObject private var model: AppModel
    let title: String
    let options: [String]
    var widths: [String]?
    let selected: Int?
    var font: Font = .ui(16)
    var id: String?
    let onSelect: (Int) -> Void

    var body: some View {
        ViewThatFits(in: .horizontal) {
            HStack(spacing: 12) {
                name
                Spacer(minLength: 0)
                field
            }
            VStack(alignment: .leading, spacing: 4) {
                name.fixedSize(horizontal: false, vertical: true)
                field.frame(maxWidth: .infinity, alignment: .trailing)
            }
        }
    }

    // The field tells the title too.
    private var name: some View {
        Text(title).font(font).foregroundStyle(model.palette.text).accessibilityHidden(true)
    }

    private var field: some View {
        let field = ChoiceField(options: options, widths: widths, selected: selected, font: font, onSelect: onSelect)
        return field
            .accessibilityLabel("\(title), \(field.value)")
            .accessibilityIdentifier(id ?? title)
    }
}

// The title of a choice with its field under it, as wide as the place it is given: for choices that
// stand side by side.
struct MenuColumn: View {
    @EnvironmentObject private var model: AppModel
    let title: String
    let options: [String]
    let selected: Int?
    var font: Font = .ui(16)
    let id: String
    var empty = "—"
    var search: ChoiceSearch?
    let onSelect: (Int) -> Void

    var body: some View {
        let field = ChoiceField(options: options, selected: selected, fill: true, font: font, empty: empty, search: search, onSelect: onSelect)
        VStack(alignment: .leading, spacing: 4) {
            // The field tells the title too.
            Text(title).font(font).foregroundStyle(model.palette.text).accessibilityHidden(true)
            field.accessibilityLabel("\(title), \(field.value)").accessibilityIdentifier(id)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }
}
