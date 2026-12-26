import ReciCore
import SwiftUI

// «Буквами на экране» on the card: the word is put together from the tiles of LetterTiles. With what
// it shares with the snake of LetterSnakeView.swift.

// How long a tile that has come lets no tap through, and how long a taken one flies.
private let freshTime = 0.3
let flyTime = 0.4

// How long the whole word is seen before its card opens. "-uitest-held" keeps it till a button is
// pressed: a UI test takes longer than that to press one.
func landedTime(_ seconds: Double) -> Double {
    ProcessInfo.processInfo.arguments.contains("-uitest-held") ? 60 : seconds
}

// What the screen has room for: how many tiles and the most letters on one, rows of the snake and
// the most letters in its cell. Large letters and a small screen take fewer and shorter ones, not
// smaller buttons. A screen is small by its whole height, as on the web, with the bars and a keyboard.
struct LetterRoom: Equatable {
    let tiles: Int
    let longest: Int
    let rows: Int
    let longestInCell: Int

    static let mostRows = 5

    init(_ screen: GeometryProxy, wordSize: Int) {
        let scale = FontSize.scale(wordSize)
        let small = scale > 1.25 || screen.size.height + screen.safeAreaInsets.top + screen.safeAreaInsets.bottom < 700
        tiles = small ? 6 : screen.size.width < 480 ? 9 : 8
        longest = scale > 1.25 ? 2 : scale > 1.1 ? 3 : 4
        rows = small ? 4 : Self.mostRows
        longestInCell = scale > 1.1 ? 2 : 3
    }
}

// Where the tiles and the next letter of the word are on the screen, for the flight of a tile
// taken, the tiles in the air, and those that came with the last tap. The next letter is taken
// without a wait for the ones that fly.
@MainActor
final class TileMoves: ObservableObject {
    struct Flight: Identifiable {
        let id = UUID()
        let text: String
        let from: CGRect
        let to: CGPoint
    }

    @Published var flights: [Flight] = []
    // The frame of each place of the rows.
    var places: [Int: CGRect] = [:]
    var slot: CGRect?
    var arrived: Set<Int> = []
}

private extension View {
    // Tells where the view is among the parts of the card screen.
    func placed(_ tell: @escaping (CGRect) -> Void) -> some View {
        background(GeometryReader { g in
            let frame = g.frame(in: .named(WinterBackdrop.space))
            Color.clear.onAppear { tell(frame) }.onChange(of: frame) { _, now in tell(now) }
        })
    }
}

extension Prefs {
    var tileScale: CGFloat { min(CGFloat(FontSize.scale(wordSize)), 1.35) }
}

// The word so far, where the hidden word stands.
struct BuiltWord: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var moves: TileMoves

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let board = model.showing?.snake {
                DrawnWord(board: board)
            } else {
                let state = model.showing?.tiles
                BuiltLine(text: state.map(LetterTiles.built) ?? "", done: state?.done == true) { Slot().placed { moves.slot = $0 } }
            }
            Button { model.giveUp() } label: {
                Text(t("Не помню")).font(.ui(15 * model.prefs.tileScale)).foregroundStyle(model.palette.accent).padding(.vertical, 10)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("giveUp")
        }
        .padding(.trailing, 40)
    }
}

// The letters so far, and what stands after them while there are more to come.
struct BuiltLine<Next: View>: View {
    @EnvironmentObject var model: AppModel
    let text: String
    let done: Bool
    @ViewBuilder let next: Next

    var body: some View {
        let k = model.prefs.tileScale
        HStack(alignment: .bottom, spacing: 2) {
            Text(verbatim: text).font(.serif(28 * k, .semibold)).foregroundStyle(model.palette.word)
                .fixedSize(horizontal: false, vertical: true)
                .accessibilityIdentifier("built")
            if !done { next }
        }
        .frame(minHeight: 38 * k, alignment: .bottom)
    }
}

// The place of the next letter.
struct Slot: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        let k = model.prefs.tileScale
        model.palette.accent.frame(width: 31 * k, height: 2).padding(.bottom, 8 * k).accessibilityHidden(true)
    }
}

// The tiles, at the bottom of the screen in place of the answer buttons.
struct TileRows: View {
    @EnvironmentObject var model: AppModel
    let state: LetterTiles.State
    let lang: String

    var body: some View {
        let columns = state.tiles.count == 8 ? 4 : 3
        VStack(spacing: 8) {
            ForEach(Array(stride(from: 0, to: state.tiles.count, by: columns)), id: \.self) { first in
                HStack(spacing: 8) {
                    ForEach(first..<min(first + columns, state.tiles.count), id: \.self) { place in
                        TileButton(place: place, tile: state.tiles[place], tried: state.tiles[place].map { state.tried.contains($0.id) } ?? false,
                                   columns: columns, lang: lang)
                    }
                }
            }
        }
        .padding(.horizontal, 14).padding(.vertical, 4)
        .accessibilityElement(children: .contain)
        .accessibilityLabel(t("Соберите слово из букв"))
        .accessibilityIdentifier("letterTiles")
    }
}

// A place of the rows. The tiles come and go in it, so that VoiceOver stays where it is.
private struct TileButton: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var moves: TileMoves
    @Environment(\.accessibilityReduceMotion) private var still
    let place: Int
    let tile: LetterTiles.Tile?
    let tried: Bool
    let columns: Int
    let lang: String
    @State private var here: CGFloat = 1
    // One that has just come lets no tap through that was meant for the one before it.
    @State private var ready = true
    @State private var last = 0
    @State private var shakes: CGFloat = 0

    var body: some View {
        let k = model.prefs.tileScale
        Button { if let tile { tap(tile) } } label: { TileFace(text: tile?.text ?? "", k: k, tried: tried) }
            .buttonStyle(TileStyle())
            .frame(height: 56 * max(k, 1))
            .modifier(Shake(animatableData: shakes))
            .scaleEffect(0.85 + 0.15 * here)
            .opacity(tile == nil ? 0 : (tried ? 0.5 : 1) * here)
            .placed { moves.places[place] = $0 }
            .disabled(tile == nil || !ready)
            .accessibilityHidden(tile == nil)
            .accessibilityLabel(tile.map { tileName($0.text, lang) + (tried ? ": " + t("не подходит") : "") } ?? "")
            .accessibilityIdentifier(tile.map { "tile:\($0.id)" } ?? "")
            .onChange(of: tile?.id) { _, id in
                if let id, moves.arrived.contains(id) { arrive(id) }
            }
    }

    private func arrive(_ id: Int) {
        ready = false
        last = id
        if !still { here = 0 }
        Task { @MainActor in
            withAnimation(.easeOut(duration: freshTime)) { here = 1 }
            try? await Task.sleep(nanoseconds: UInt64(freshTime * 1e9))
            if last == id { ready = true }
        }
    }

    private func tap(_ tile: LetterTiles.Tile) {
        guard let before = model.showing?.tiles, let how = model.takeTile(tile.id, columns: columns), let after = model.showing?.tiles else { return }
        guard how == .right else {
            if !still { withAnimation(.linear(duration: freshTime)) { shakes += 1 } }
            UIAccessibility.post(notification: .announcement, argument: t("Не подходит"))
            return
        }
        moves.arrived = Set(after.tiles.compactMap { $0?.id }).subtracting(before.tiles.compactMap { $0?.id })
        if !still, let from = moves.places[place], let slot = moves.slot {
            moves.flights.append(TileMoves.Flight(text: tile.text, from: from, to: CGPoint(x: slot.midX, y: slot.minY - 12)))
        }
        UIAccessibility.post(notification: .announcement, argument: LetterTiles.built(after))
    }
}

private struct TileFace: View {
    @EnvironmentObject var model: AppModel
    let text: String
    let k: CGFloat
    var tried = false

    var body: some View {
        let p = model.palette
        Text(verbatim: text).font(.serif(22 * k, .semibold)).foregroundStyle(tried ? markDontKnow : p.word)
            .lineLimit(1).fixedSize()
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(p.surface(RoundedRectangle(cornerRadius: 14)).shadow(color: .black.opacity(0.08), radius: 2, y: 1))
            .contentShape(RoundedRectangle(cornerRadius: 14))
    }
}

// Not dimmed while it lets no tap through: a tile that has just come, the one way of answering on.
struct TileStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label.scaleEffect(configuration.isPressed ? 0.96 : 1)
    }
}

struct Shake: GeometryEffect {
    var animatableData: CGFloat
    func effectValue(size: CGSize) -> ProjectionTransform {
        ProjectionTransform(CGAffineTransform(translationX: -5 * sin(animatableData * .pi * 4), y: 0))
    }
}

// The tiles taken on their way to the word, over the card screen.
struct FlyingTile: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var moves: TileMoves

    var body: some View {
        ForEach(moves.flights) { Flying(flight: $0, k: model.prefs.tileScale) }
    }

    private struct Flying: View {
        @EnvironmentObject var moves: TileMoves
        let flight: TileMoves.Flight
        let k: CGFloat
        @State private var there = false

        var body: some View {
            TileFace(text: flight.text, k: k)
                .frame(width: flight.from.width, height: flight.from.height)
                .scaleEffect(there ? 0.8 : 1)
                .modifier(Fading(animatableData: there ? 1 : 0))
                .position(there ? flight.to : CGPoint(x: flight.from.midX, y: flight.from.midY))
                .allowsHitTesting(false).accessibilityHidden(true)
                .onAppear { withAnimation(.easeOut(duration: flyTime)) { there = true } }
                .task {
                    try? await Task.sleep(nanoseconds: UInt64(flyTime * 1e9))
                    moves.flights.removeAll { $0.id == flight.id }
                }
        }
    }
}

// A tile fades only at the word, to be seen on its way.
private struct Fading: ViewModifier, Animatable {
    var animatableData: CGFloat
    func body(content: Content) -> some View { content.opacity(1 - 0.7 * max(0, (animatableData - 0.8) / 0.2)) }
}

// The letters a voice may say alike are told apart.
func tileName(_ text: String, _ lang: String) -> String {
    let soft = ["ћ", "ђ", "љ", "њ", "ć", "đ", "lj", "nj"], hard = ["ч", "џ", "č", "dž"]
    let notes: [String]
    switch lang.lowercased().prefix(while: { $0 != "-" }) {
    case "sr":
        notes = soft.filter { text.contains($0) }.map { t("мягкое %s", $0) }
            + hard.filter { text.contains($0) }.map { t("твёрдое %s", $0) }
    case "ru":
        notes = (text.contains("ь") ? [t("мягкий знак")] : []) + (text.contains("ъ") ? [t("твёрдый знак")] : [])
    default: notes = []
    }
    return ([text] + notes).joined(separator: ", ")
}
