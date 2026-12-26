import ReciCore
import SwiftUI

// The word drawn through a field of letters, LetterSnake: «Змейкой из букв» of a card and «Змейка
// из букв» of the exercises.

// How long the whole line is seen before the card opens, and a wrong letter red.
private let greenTime = 0.8
private let missedTime = 0.6

// A field on the screen. lang: the language of the letters; letter: how one is shown; waits:
// whether the whole line is seen before `over`, what follows it.
@MainActor
final class SnakeBoard: ObservableObject {
    @Published private(set) var state: LetterSnake.State
    // The line under the finger.
    @Published private var stroke: LetterSnake.Line?
    // The cells the last stroke lost, till they were seen.
    @Published private(set) var missed: Set<Int> = []
    private var misses = 0
    let lang: String
    let letter: (String) -> String
    private let waits: Bool
    private let over: @MainActor (LetterSnake.State) -> Void

    init(_ state: LetterSnake.State, lang: String, letter: @escaping (String) -> String = { $0 }, waits: Bool = true, over: @escaping @MainActor (LetterSnake.State) -> Void) {
        self.state = state
        self.lang = lang
        self.letter = letter
        self.waits = waits
        self.over = over
    }

    var trail: [Int] { stroke?.trail ?? state.trail }
    var text: String { LetterSnake.built(state, trail) }

    func name(_ cell: Int) -> String {
        let name = switch state.cells[cell] {
        case " ": t("Пробел")
        case "-": t("Дефис")
        default: tileName(letter(state.cells[cell]), lang)
        }
        return name + (cell == state.first ? ", " + t("Начало слова") : "")
            + (state.tried.contains(cell) ? ": " + t("не подходит") : "")
    }

    // The finger down at a place counted in cells, on its way and lifted. The last letter ends the
    // line without a lift; a finger the system took away gave no answer.
    func press(_ x: Double, _ y: Double) {
        guard !state.done else { return }
        stroke = LetterSnake.press(state, x, y)
        ended()
    }

    func follow(_ x: Double, _ y: Double) {
        guard let stroke else { return }
        let next = LetterSnake.follow(state, stroke, x, y)
        self.stroke = next
        if next.trail != stroke.trail { ended() }
    }

    func lift() {
        if let stroke { lift(LetterSnake.lifted(stroke)) }
    }

    func cancel() { stroke = nil }

    // A tap of VoiceOver.
    func pressCell(_ cell: Int) {
        if !state.done { lift(LetterSnake.lifted(LetterSnake.pressCell(state, cell))) }
    }

    private func ended() {
        if let stroke, LetterSnake.complete(state, stroke.trail) { lift(stroke.trail) }
    }

    private func lift(_ cells: [Int]) {
        let (after, how) = LetterSnake.lift(state, cells)
        stroke = nil
        guard how != .elsewhere else { return say(name(state.first)) }
        state = after
        guard how == .right else {
            misses += 1
            let miss = misses
            missed = Set(cells).subtracting(after.trail)
            Task { @MainActor in
                try? await Task.sleep(nanoseconds: UInt64(missedTime * 1e9))
                if misses == miss { missed = [] }
            }
            return say(t("Не подходит"))
        }
        guard after.done else { return say(letter(LetterSnake.built(after))) }
        guard waits else { return over(after) }
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: UInt64(landedTime(greenTime) * 1e9))
            over(after)
        }
    }

    private func say(_ text: String) { UIAccessibility.post(notification: .announcement, argument: text) }
}

// The word so far, where the hidden word stands.
struct DrawnWord: View {
    @EnvironmentObject var model: AppModel
    @ObservedObject var board: SnakeBoard

    var body: some View {
        let k = model.prefs.tileScale
        BuiltLine(text: board.text, done: board.state.done) {
            if board.trail.isEmpty {
                Text(t("Проведите по буквам")).font(.ui(15 * k)).foregroundStyle(model.palette.secondary).padding(.bottom, 8 * k)
            } else {
                Slot()
            }
        }
    }
}

struct SnakeField: View {
    @EnvironmentObject var model: AppModel
    @ObservedObject var board: SnakeBoard
    // The room for the field.
    let room: CGSize

    var body: some View {
        let s = board.state, line = board.trail
        let color = s.done ? model.palette.known : model.palette.buttonFill
        // Five rows of four and more have smaller cells, so that the card above keeps its lines.
        let side = max(40, min(s.columns > 3 && s.rows > 4 ? 62 : 70, room.width / CGFloat(s.columns), room.height / CGFloat(s.rows)))
        VStack(spacing: 0) {
            ForEach(0..<s.rows, id: \.self) { row in
                HStack(spacing: 0) {
                    ForEach(row * s.columns..<(row + 1) * s.columns, id: \.self) { i in
                        SnakeCell(board: board, cell: i, side: side, color: color, on: line.contains(i), tried: s.tried.contains(i), missed: board.missed.contains(i))
                    }
                }
            }
        }
        // The finger is followed by the pad behind the cells.
        .allowsHitTesting(false)
        .background {
            Path { way in
                way.addLines(line.map { CGPoint(x: (CGFloat($0 % s.columns) + 0.5) * side, y: (CGFloat($0 / s.columns) + 0.5) * side) })
            }
            .stroke(color, style: StrokeStyle(lineWidth: side / 2, lineCap: .round, lineJoin: .round))
            .allowsHitTesting(false).accessibilityHidden(true)
        }
        .background { FingerPad(board: board).accessibilityHidden(true) }
        .accessibilityElement(children: .contain)
        .accessibilityLabel(t("Проведите по буквам слова"))
        .accessibilityIdentifier("letterSnake")
    }
}

private struct SnakeCell: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.accessibilityReduceMotion) private var still
    let board: SnakeBoard
    let cell: Int
    let side: CGFloat
    let color: Color
    let on: Bool
    let tried: Bool
    let missed: Bool
    @State private var shakes: CGFloat = 0

    var body: some View {
        let p = model.palette, k = model.prefs.tileScale, shape = RoundedRectangle(cornerRadius: 14)
        let text = board.letter(board.state.cells[cell])
        // Never wider than the cell of the smallest screen.
        let size = text.count > 2 ? min(17 * k, side * 0.3) : min(22 * k, side * 0.42)
        Group {
            if text == " " {
                OpenBox().stroke(lineWidth: OpenBox.line).frame(width: size * 0.9, height: size * 0.4)
            } else {
                Text(verbatim: text).font(.serif(size, .semibold)).lineLimit(1).fixedSize()
            }
        }
            .foregroundStyle(on ? (board.state.done ? p.markLabel : p.buttonLabel) : missed ? .white : tried ? markDontKnow : p.word)
            .frame(width: side - 6, height: side - 6)
            .background {
                if on || missed {
                    shape.fill(on ? color : markDontKnow)
                } else {
                    p.surface(shape).shadow(color: .black.opacity(0.08), radius: 2, y: 1)
                }
            }
            .overlay {
                if on {
                    shape.strokeBorder(board.state.done ? p.finishedEdge : p.chosenEdge, lineWidth: 1.5)
                } else if cell == board.state.first {
                    shape.strokeBorder(p.buttonFill, lineWidth: 3)
                }
            }
            .modifier(Shake(animatableData: shakes))
            .opacity(tried && !on && !missed ? 0.5 : 1)
            .padding(3)
            .onChange(of: missed) { _, now in
                if now && !still { withAnimation(.linear(duration: 0.4)) { shakes += 1 } }
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(board.name(cell))
            .accessibilityAddTraits(on ? [.isButton, .isSelected] : .isButton)
            .accessibilityAction { board.pressCell(cell) }
            .accessibilityIdentifier("cell:\(cell)")
    }
}

// A space has to be seen as one: a box without its top.
struct OpenBox: Shape {
    static let line: CGFloat = 2

    func path(in rect: CGRect) -> Path {
        let r = rect.insetBy(dx: Self.line / 2, dy: Self.line / 2)
        return Path { way in
            way.addLines([CGPoint(x: r.minX, y: rect.minY), CGPoint(x: r.minX, y: r.maxY), CGPoint(x: r.maxX, y: r.maxY), CGPoint(x: r.maxX, y: rect.minY)])
        }
    }

    // The same among the letters of a text, in the colour of the text.
    static func inText(_ size: CGFloat) -> Text {
        let frame = CGRect(x: 0, y: 0, width: size * 0.9, height: size * 0.4)
        let image = UIGraphicsImageRenderer(size: frame.size).image { _ in
            let way = UIBezierPath(cgPath: OpenBox().path(in: frame).cgPath)
            way.lineWidth = line
            way.stroke()
        }
        return Text(Image(uiImage: image).renderingMode(.template))
    }
}

// Follows one finger from the moment it is down. A press that begins at once keeps the scrolling
// screen of an exercise from taking the drag, which a gesture of SwiftUI does not.
private struct FingerPad: UIViewRepresentable {
    let board: SnakeBoard

    func makeCoordinator() -> Finger { Finger(board) }

    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        let press = UILongPressGestureRecognizer(target: context.coordinator, action: #selector(Finger.moved))
        press.minimumPressDuration = 0
        view.addGestureRecognizer(press)
        return view
    }

    func updateUIView(_ view: UIView, context: Context) { context.coordinator.board = board }

    @MainActor
    final class Finger: NSObject {
        var board: SnakeBoard
        init(_ board: SnakeBoard) { self.board = board }

        @objc func moved(_ press: UILongPressGestureRecognizer) {
            guard let view = press.view, view.bounds.width > 0, view.bounds.height > 0 else { return }
            let at = press.location(in: view), s = board.state
            let x = at.x / view.bounds.width * CGFloat(s.columns), y = at.y / view.bounds.height * CGFloat(s.rows)
            switch press.state {
            case .began: board.press(Double(x), Double(y))
            case .changed: board.follow(Double(x), Double(y))
            case .ended:
                board.follow(Double(x), Double(y))
                board.lift()
            default: board.cancel()
            }
        }
    }
}
