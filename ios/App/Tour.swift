import Combine
import ReciCore
import SwiftUI
import UIKit

// The tours over the real screens (Tours, TourRun.swift and TourLayout.swift in ReciCore): the
// screen dimmed, a white ring in a soft halo around each target, a thin white arrow to it from
// its tip, and the main tip with the buttons. The tips take the card, text and link colours of
// the theme. The screen under it takes no touch and is hidden from VoiceOver; the escape gesture
// skips the tour. The counterpart of ui/Tour.kt and web/js/tour.js.

// The tours of the app: their state, kept on this device only, the one on screen, and where the
// targets of the screens are.
@MainActor
final class TourEngine: ObservableObject {
    static let shared = TourEngine()

    static let content: Tours.Content = {
        guard let url = Bundle.main.url(forResource: "tours", withExtension: "json"),
              let data = try? Data(contentsOf: url) else { return Tours.Content() }
        return Tours.parse(data)
    }()

    private static let key = "tours"

    @Published private(set) var machine: Tours.Machine

    var running: Tours.Run? { machine.running }
    var state: Tours.State? { machine.state }

    // The card tour waits or runs: the lock screen offer, the strip on the statistics and the
    // count of the card wait for it.
    var holdsCard: Bool { Tours.holdsOffer(state, off: false) || running?.id == Tours.card }

    // Where the targets are: not published, as frames come during layout; the overlay reads them
    // when a step settles and when `moved` says they moved.
    let anchors = TourAnchors()
    // A target to scroll into view: the scroll views with it do.
    let bring = PassthroughSubject<String, Never>()
    @Published private(set) var moved = 0
    private var movePending = false
    // Each start draws its tour afresh: a tour started again with the same step must not find
    // the layer of the run before it, settled on targets that were not there.
    @Published private(set) var serial = 0
    // The start whose layer came on screen, and the one whose main tip did.
    private var layerShown = -1
    private var stepShown = -1
    // How many times the layer of this start was drawn afresh for a tip that did not come.
    private var redraws = 0

    private init() {
        machine = Tours.Machine(state: Self.load())
    }

    // Kept on this device, not in the progress file. The first start of a version with the tours
    // begins them: the card tour comes on the card. UI tests see no tour unless they ask for it
    // with "-uitest-tours"; with "-uitest-reset" they start afresh, and "-uitest-tours-done a,b"
    // marks those tours done.
    private static func load() -> Tours.State? {
        let args = ProcessInfo.processInfo.arguments
        let d = UserDefaults.standard
        // The state of the tour and the hints of 2.8.
        d.removeObject(forKey: "tutorial")
        if args.contains(where: { $0.hasPrefix("-uitest") }) && !args.contains("-uitest-tours") {
            d.removeObject(forKey: key)
            return nil
        }
        var s = args.contains("-uitest-reset") ? nil : Tours.State.from(d.data(forKey: key))
        if s == nil { s = Tours.State(done: []) }
        if let i = args.firstIndex(of: "-uitest-tours-done"), i + 1 < args.count {
            s?.done.formUnion(args[i + 1].split(separator: ",").map(String.init))
        }
        save(s)
        return s
    }

    private static func save(_ s: Tours.State?) {
        if let s { UserDefaults.standard.set(s.json(), forKey: key) }
    }

    // UI tests with the tours: what the tours did, read from the value of the overlay. Never in
    // a release build.
    #if DEBUG
    static let tracing = ProcessInfo.processInfo.arguments.contains("-uitest-tours")
    #else
    static let tracing = false
    #endif
    private static let born = Date()
    private(set) var trace: [String] = []

    func note(_ s: String) {
        guard Self.tracing else { return }
        trace.append(String(format: "%.1f ", Date().timeIntervalSince(Self.born)) + s)
        if trace.count > 150 { trace.removeFirst(trace.count - 150) }
    }

    private func update(_ what: String = #function, _ f: (inout Tours.Machine) -> Void) {
        var m = machine
        f(&m)
        guard m != machine else { return }
        note("\(what) -> \(m.running.map { "\($0.id)@\($0.depth)/\($0.step)" } ?? "none")")
        if m.state != machine.state { Self.save(m.state) }
        let begun = m.running != nil && (m.running?.id != machine.running?.id || m.running?.depth != machine.running?.depth)
        if begun {
            serial += 1
            redraws = 0
        }
        machine = m
        if begun { watch(serial, tries: 3) }
    }

    func start(_ id: String, depth: Int) { update { $0.start(id, depth: depth) } }
    func open(_ id: String?, depth: Int) { update { $0.open(id, depth: depth) } }
    func depthChanged(_ depth: Int) { update { $0.depthChanged(depth) } }
    func wideTable() { update { $0.wideTable() } }
    func next(parts: Int, steps: Int, more: Bool = false, shown: [String] = []) {
        update { $0.next(parts: parts, steps: steps, more: more, shown: shown) }
    }
    func cover(_ ids: [String]) { update { $0.cover(ids) } }
    func end() { update { $0.end() } }
    func skip() { update { $0.skip() } }
    func close() { update { $0.close() } }
    func miss() { update { $0.miss() } }
    func showAgain() { update { $0.showAgain() } }

    // The layer of a start came on screen.
    func layerAppeared() { layerShown = serial }

    // The main tip of a step came on screen.
    func stepAppeared() {
        stepShown = serial
        note("tip #\(serial)")
    }

    // A step settled on its targets, and its main tip is due. On iOS 26 the layer of a tour
    // started with the launch of the app may appear and settle, yet not draw again: the screen
    // stays dim with no tip. Such a layer is drawn afresh, twice at most, as one that never came.
    func stepSettled() {
        let n = serial
        let run = running
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { [self] in
            guard serial == n, running != nil, running == run, layerShown == n, stepShown != n, redraws < 2 else { return }
            note("no step #\(n), again")
            redraws += 1
            serial += 1
            watch(serial, tries: 2)
        }
    }

    // A tour whose layer never came on screen is drawn again: a layer put in at the launch of the
    // app may not appear (iOS 26), and dims the screen with no tip.
    private func watch(_ n: Int, tries: Int) {
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { [self] in
            guard serial == n, running != nil, layerShown != n, tries > 0 else { return }
            note("no layer #\(n), again")
            serial += 1
            watch(serial, tries: tries - 1)
        }
    }

    // A target came, moved or went. A step on screen redraws once for all the moves of a frame.
    func placed(_ id: String) {
        guard running != nil, !movePending else { return }
        movePending = true
        DispatchQueue.main.async {
            self.movePending = false
            self.moved += 1
        }
    }
}

// The targets on screen: where each is in the coordinates of the window, the scroll view that
// shows a part of it, and the label it shows, for the texts that name it.
@MainActor
final class TourAnchors {
    struct Entry {
        var rect: CGRect
        var clip: UUID?
        var token: UUID
    }

    // A target may be marked on two screens of the stack at once (the headword of the card and of
    // a card opened from it): the one marked last is the one on top, and when it goes the one
    // under it is there again.
    private var stacks: [String: [Entry]] = [:]
    private(set) var clips: [UUID: CGRect] = [:]
    private(set) var labels: [String: String] = [:]
    // Targets still being worked out (the word of an example waits for the cards the words
    // open): a step waits for them longer than for the others.
    var pending: Set<String> = []

    func entry(_ id: String) -> Entry? { stacks[id]?.last }

    func place(_ id: String, _ rect: CGRect, clip: UUID?, token: UUID, label: String?) {
        var list = stacks[id] ?? []
        if let i = list.firstIndex(where: { $0.token == token }) {
            list[i].rect = rect
            list[i].clip = clip
        } else {
            list.append(Entry(rect: rect, clip: clip, token: token))
            TourEngine.shared.note("+\(id) \(token.uuidString.prefix(4)) \(Int(rect.minX)),\(Int(rect.minY)),\(Int(rect.width))x\(Int(rect.height)) n=\(list.count)")
        }
        stacks[id] = list
        if let label { labels[id] = label }
        TourEngine.shared.placed(id)
    }

    // A view that marked the target went.
    func remove(_ id: String, token: UUID) {
        guard let list = stacks[id], list.contains(where: { $0.token == token }) else { return }
        let left = list.filter { $0.token != token }
        TourEngine.shared.note("-\(id) \(token.uuidString.prefix(4)) n=\(left.count)")
        stacks[id] = left.isEmpty ? nil : left
        TourEngine.shared.placed(id)
    }

    func clip(_ key: UUID, _ rect: CGRect?) { clips[key] = rect }

    // The whole frame of a target and the part of it on screen, nil for none.
    func seen(_ id: String, within screen: CGRect) -> (whole: CGRect, shown: CGRect?)? {
        guard let e = entry(id) else { return nil }
        var shown = e.rect.intersection(screen)
        if let c = e.clip, let r = clips[c] { shown = shown.intersection(r) }
        return (e.rect, shown.isNull || shown.width < 1 || shown.height < 1 ? nil : shown)
    }
}

private struct TourClipKey: EnvironmentKey {
    static let defaultValue: UUID? = nil
}

extension EnvironmentValues {
    // The scroll view the targets in it are seen through.
    var tourClip: UUID? {
        get { self[TourClipKey.self] }
        set { self[TourClipKey.self] = newValue }
    }
}

// Marks a target of the tours, which a tour may scroll into view.
private struct TourAnchor: ViewModifier {
    let id: String
    let label: String?

    func body(content: Content) -> some View {
        content
            .id("tour:" + id)
            // The same view may mark another target (the know mark of an article hides it): each
            // target gets a probe of its own, which takes away only what it put.
            .background(TourProbe(id: id, label: label).id(id))
    }
}

// Where a target is, kept in TourAnchors while the probe is on screen.
private struct TourProbe: View {
    let id: String
    let label: String?
    @Environment(\.tourClip) private var clip
    @State private var token = UUID()

    var body: some View {
        GeometryReader { g in
            let f = g.frame(in: .global)
            Color.clear
                .onAppear { TourEngine.shared.anchors.place(id, f, clip: clip, token: token, label: label) }
                .onChange(of: f) { _, now in TourEngine.shared.anchors.place(id, now, clip: clip, token: token, label: label) }
                .onChange(of: label) { _, now in TourEngine.shared.anchors.place(id, f, clip: clip, token: token, label: now) }
                .onChange(of: clip) { _, now in TourEngine.shared.anchors.place(id, f, clip: now, token: token, label: label) }
                .onDisappear { TourEngine.shared.anchors.remove(id, token: token) }
        }
    }
}

// A scroll view with targets in it: it brings one into view when a tour asks, and the part of a
// target it shows is the part on screen.
private struct TourScroll: ViewModifier {
    @State private var key = UUID()

    func body(content: Content) -> some View {
        ScrollViewReader { proxy in
            content
                .environment(\.tourClip, key)
                .background(GeometryReader { g in
                    let f = g.frame(in: .global)
                    Color.clear
                        .onAppear { TourEngine.shared.anchors.clip(key, f) }
                        .onChange(of: f) { _, now in TourEngine.shared.anchors.clip(key, now) }
                        .onDisappear { TourEngine.shared.anchors.clip(key, nil) }
                })
                .onReceive(TourEngine.shared.bring) { id in proxy.scrollTo("tour:" + id) }
        }
    }
}

extension View {
    // Marks a target of the tours; nil marks none. `label`: what the target says, for a tip that
    // names it.
    @ViewBuilder
    func tourAnchor(_ id: String?, label: String? = nil) -> some View {
        if let id { modifier(TourAnchor(id: id, label: label)) } else { self }
    }

    // On a scroll view with targets of the tours.
    func tourScroll() -> some View { modifier(TourScroll()) }
}

// MARK: What the tours have here

extension AppModel {
    // The card the card tour shows: one with links of each kind the deck has, shown as a new
    // word; the card of the user stays where it was.
    var tourDemo: Word? {
        guard let k = TourEngine.content.demo[deck.id] else { return nil }
        return repo.word(k) ?? repo.wordByCyr(k)
    }

    // The card a tour speaks of: the demo card in the card tour, else the one on screen.
    var tourWord: Word? {
        let current = showing.flatMap { repo.word($0.key) }
        return TourEngine.shared.running?.id == Tours.card ? tourDemo ?? current : current
    }

    // What the deck, the settings and the card have, for the needs of the tips.
    func tourHas(_ w: Word?, reader: Bool) -> Set<String> {
        var s = Tours.Settings()
        let d = deck
        s.reference = repo.hasReference
        s.phrases = repo.words.contains { $0.pos == "phrase" }
        s.marks = prefs.useMarks
        s.review = prefs.reviewKnown
        s.reader = reader
        s.target = d.target
        s.accentMode = prefs.accentMode
        s.accentKey = prefs.accentKey
        let pair = searched
        let dir = SearchCore.effectiveDir(prefs.searchDir, prefs.searchByMeaning, pair.target, pair.native)
        s.letters = !pair.searchLetters(latinFirst: prefs.latinFirst).isEmpty && dir != pair.native
        s.listDone = TourEngine.shared.state?.done.contains(Tours.list) == true
        s.otherDeck = Lemmas.otherDeck(d, Decks.all) != nil
        var c: Tours.CardHas?
        if let w {
            var h = Tours.CardHas()
            h.topic = repo.inlineLinkFor(w) != nil || !repo.linksFor(w).isEmpty
            h.compare = !repo.comparesFor(w).isEmpty
            h.forms = repo.formsOf(w) != nil
            h.examples = !w.examples.isEmpty
            h.accents = !w.acc.isEmpty
            c = h
        }
        return Tours.has(s, card: c)
    }

    // What a list of words under a tour has.
    func tourListHas(_ category: String) -> Set<String> {
        Tours.listHas(category, articles: repo.words.filter { repo.inCategory($0, category) }.map(\.isArticle))
    }
}

extension Route {
    // The tour of the screen, if it has one: not the settings that show the steps of the lock
    // screen.
    var tour: String? {
        switch self {
        case .categories: Tours.of(route: "categories")
        case .list(let id): Tours.of(route: "list:" + id)
        case .search: Tours.of(route: "search")
        case .grammar: Tours.of(route: "grammar")
        case .topic: Tours.of(route: "topic")
        case .forms: Tours.of(route: "forms")
        case .settings: Tours.of(route: "settings")
        default: nil
        }
    }

    // The screen the help shows a tour on: for the tour of a list, the list of the first level,
    // which always has words with ticks.
    static func showing(_ tour: String) -> Route? {
        switch tour {
        case Tours.categories: .categories
        case Tours.list: Labels.levels.first.map { Route.list("L\($0.0)") }
        case Tours.favourites: .list("M:fav")
        case Tours.search: .search
        case Tours.reference: .grammar
        case Tours.settings: .settings
        default: nil
        }
    }
}

// MARK: The texts of the tips

// The tips are measured as they are drawn: the system font, its bold parts semibold.
@MainActor
enum TipText {
    static let size: CGFloat = 15 * uiScale
    static let padH: CGFloat = 14
    static let padV: CGFloat = 10
    static let between: CGFloat = 8
    static let corner: CGFloat = 16

    private static let regular = UIFont.systemFont(ofSize: size)
    private static let bold = UIFont.systemFont(ofSize: size, weight: .semibold)

    static func attributed(_ s: String) -> NSAttributedString {
        let out = NSMutableAttributedString()
        for part in Tours.bold(s) {
            out.append(NSAttributedString(string: part.text, attributes: [.font: part.bold ? bold : regular]))
        }
        return out
    }

    static func styled(_ s: String, accent: Color, text: Color) -> AttributedString {
        var out = AttributedString()
        for part in Tours.bold(s) {
            var a = AttributedString(part.text)
            a.font = .system(size: size, weight: part.bold ? .semibold : .regular)
            a.foregroundColor = part.bold ? accent : text
            out += a
        }
        return out
    }

    static func measure(_ s: String, width: CGFloat) -> CGSize {
        let r = attributed(s).boundingRect(with: CGSize(width: max(1, width), height: .greatestFiniteMagnitude),
                                           options: [.usesLineFragmentOrigin, .usesFontLeading], context: nil)
        return CGSize(width: ceil(r.width) + 1, height: ceil(r.height) + 1)
    }

    // The widest piece of the text a line may not break inside.
    static func widest(_ s: String) -> CGFloat {
        let plain = s.replacingOccurrences(of: "**", with: "")
        return Tours.unbreakable(plain).map { ceil(($0 as NSString).size(withAttributes: [.font: bold]).width) }.max() ?? 0
    }

    static var buttons: CGFloat { max(44, ceil(UIFont.systemFont(ofSize: size, weight: .semibold).lineHeight) + 20) }
}

// MARK: The overlay

// UI tests: the trace of the tours as it is now, read again each second. The value of the layer
// is only as fresh as its last drawing, which may be long ago when a step never comes.
#if DEBUG
struct TourTraceLive: View {
    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { _ in
            Color.clear.frame(width: 1, height: 1)
                .allowsHitTesting(false)
                .accessibilityElement()
                .accessibilityIdentifier("tour.live")
                .accessibilityValue(TourEngine.shared.trace.joined(separator: " | "))
        }
    }
}
#endif

// The tour on screen, over the whole window, when its screen is at the top.
struct TourOverlay: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router
    @ObservedObject private var engine = TourEngine.shared
    @Environment(\.accessibilityVoiceOverEnabled) private var voiceOver

    var body: some View {
        if let run = engine.running, run.depth == router.path.count, model.intro != .pair {
            GeometryReader { geo in
                TourLayer(run: run, steps: steps(run), geo: geo, reader: voiceOver)
            }
            .ignoresSafeArea()
            .id(engine.serial)
        } else {
            #if DEBUG
            if TourEngine.tracing {
                // UI tests: what the tours did when none is on screen.
                Color.clear.frame(width: 1, height: 1)
                    .allowsHitTesting(false)
                    .accessibilityElement()
                    .accessibilityIdentifier("tour.trace")
                    .accessibilityValue((engine.trace + ["running=\(engine.running.map { "\($0.id)@\($0.depth)" } ?? "none") path=\(router.path.count) intro=\(model.intro)"]).joined(separator: " | "))
            }
            #endif
        }
    }

    private func steps(_ run: Tours.Run) -> [Tours.Step] {
        var has = model.tourHas(run.id == Tours.card || run.id == Tours.article ? model.tourWord : nil, reader: voiceOver)
        if case .list(let id)? = router.path.last { has.formUnion(model.tourListHas(id)) }
        return Tours.steps(TourEngine.content.tour(run.id), has)
    }
}

private struct TourLayer: View {
    @EnvironmentObject var model: AppModel
    @ObservedObject private var engine = TourEngine.shared
    let run: Tours.Run
    let steps: [Tours.Step]
    let geo: GeometryProxy
    let reader: Bool
    // The targets of the turn in view, and those that never came, once the turn settled.
    @State private var settled: (key: String, inView: [String], gone: [String])?
    @State private var memo = Memo()
    @State private var traced = 0
    @AccessibilityFocusState private var focused: Bool

    private var traceValue: String {
        guard TourEngine.tracing else { return "" }
        memo.bodies += 1
        let now = "key=\(settleKey) s=\(settled?.key ?? "nil") placed=\(memo.placements.count) #\(traced) b=\(memo.bodies) serial=\(engine.serial)"
        return (engine.trace + [now]).joined(separator: " | ")
    }

    private func mark(_ s: String) {
        guard TourEngine.tracing else { return }
        engine.note(s)
        traced += 1
    }

    final class Memo {
        var key = ""
        var placements: [TourLayout.Placement] = []
        // UI tests: how many times the layer was drawn.
        var bodies = 0
    }

    private var stepAt: Int { min(run.step, max(0, steps.count - 1)) }
    private var step: Tours.Step? { run.skipped || steps.isEmpty ? nil : steps[stepAt] }
    private var onCard: Bool { run.id == Tours.card || run.id == Tours.article }
    // After a skip the card points at the gear; another screen has none, and says the way in
    // words alone.
    private var ids: [String] { step?.tips.map(\.anchor) ?? (onCard ? ["card.settings"] : []) }
    private var screen: CGRect { geo.frame(in: .global) }
    private var settleKey: String { "\(run.id)|\(stepAt)|\(run.group)|\(run.skipped)|\(Int(screen.width))x\(Int(screen.height))" }

    var body: some View {
        let s = settled?.key == settleKey ? settled : nil
        ZStack(alignment: .topLeading) {
            if steps.isEmpty && !run.skipped {
                // Nothing of it is left here: it goes, not done, and comes when there is something.
                Color.clear.onAppear { engine.close() }
            } else if let s, let step, s.inView.isEmpty, (step.main ?? "").trimmingCharacters(in: .whitespaces).isEmpty {
                // None of the targets of the step came, and it has no text of its own: on to the
                // next step, or the tour goes, not done, if it showed nothing at all (miss).
                Color.clear.onAppear { skipEmpty(more: more(s)) }
            } else {
                content(s)
            }
        }
        .frame(width: geo.size.width, height: geo.size.height)
        .contentShape(Rectangle())
        // Every touch stops here; after a skip, one tap closes the tip.
        .onTapGesture { if run.skipped { engine.close() } }
        .accessibilityElement(children: .contain)
        // VoiceOver reads the tips only; UI tests still see the screen under them.
        .accessibilityAddTraits(reader ? .isModal : [])
        .accessibilityAction(.escape) { if run.skipped { engine.close() } else { engine.skip() } }
        .accessibilityIdentifier("tour")
        .accessibilityValue(traceValue)
        .task(id: settleKey) { await settle() }
        .onAppear {
            engine.layerAppeared()
            mark("layer \(run.id) steps=\(steps.count) serial=\(engine.serial)")
            UIAccessibility.post(notification: .screenChanged, argument: nil)
        }
        .onDisappear { mark("layer gone") }
    }

    // The targets of the turn: a moment for them to come, the first of them scrolled into view,
    // then which are in view.
    private func settle() async {
        let key = settleKey
        let before = run.seen
        let left = ids.filter { !before.contains($0) }
        let a = engine.anchors
        mark("settle \(key) left=\(left)")
        for _ in 0..<200 where left.contains(where: { a.pending.contains($0) }) {
            try? await Task.sleep(nanoseconds: 50_000_000)
        }
        for _ in 0..<40 where left.contains(where: { a.entry($0) == nil }) {
            try? await Task.sleep(nanoseconds: 50_000_000)
        }
        mark("entries \(left.map { a.entry($0).map { "\(Int($0.rect.minX)),\(Int($0.rect.minY)),\(Int($0.rect.width))x\(Int($0.rect.height))" } ?? "nil" })")
        for id in left.reversed() where a.entry(id) != nil { engine.bring.send(id) }
        try? await Task.sleep(nanoseconds: 350_000_000)
        if Task.isCancelled { mark("cancelled \(key)"); return }
        var seen: [String: Tours.Seen] = [:]
        for id in left {
            guard let v = a.seen(id, within: screen) else { continue }
            seen[id] = Tours.Seen(whole: box(v.whole), shown: v.shown.map(box))
        }
        let r = Tours.settle(left, seen)
        mark("settled screen=\(Int(screen.minX)),\(Int(screen.minY)),\(Int(screen.width))x\(Int(screen.height)) in=\(r.inView) gone=\(r.gone)")
        settled = (key, r.inView, r.gone)
        engine.stepSettled()
        let covers = step?.tips.filter { r.inView.contains($0.anchor) }.flatMap(\.covers) ?? []
        if !covers.isEmpty { engine.cover(covers) }
    }

    private func box(_ r: CGRect) -> TourLayout.Box {
        TourLayout.Box(Double(r.minX - screen.minX), Double(r.minY - screen.minY), Double(r.maxX - screen.minX), Double(r.maxY - screen.minY))
    }

    // Targets left for another turn of this step.
    private func more(_ s: (key: String, inView: [String], gone: [String])) -> Bool {
        ids.contains { !run.seen.contains($0) && !s.inView.contains($0) && !s.gone.contains($0) }
    }

    private func skipEmpty(more: Bool) {
        if more {
            engine.next(parts: 1, steps: steps.count, more: true)
        } else if stepAt < steps.count - 1 {
            engine.next(parts: 1, steps: steps.count)
        } else if stepAt == 0 && run.group == 0 {
            engine.miss()
        } else {
            engine.end()
        }
    }

    // The tip of a target as the screen shows it: the text for VoiceOver where it has one, the
    // label of the target put in where the text names it.
    private func tipText(_ tip: Tours.Tip) -> String {
        let raw = reader && tip.reader != nil ? tip.reader! : tip.text
        return raw.contains("%s") ? t(raw, engine.anchors.labels[tip.anchor] ?? "") : t(raw)
    }

    @ViewBuilder
    private func content(_ s: (key: String, inView: [String], gone: [String])?) -> some View {
        let _ = engine.moved
        let accent = model.palette.link
        let found = s.map { s in ids.indices.filter { s.inView.contains(ids[$0]) && engine.anchors.seen(ids[$0], within: screen)?.shown != nil } } ?? []
        let boxes = found.map { box(engine.anchors.seen(ids[$0], within: screen)!.shown!) }
        let skipText = t(TourEngine.content.skip)
        let tips: [String] = step.map { st in found.map { tipText(st.tips[$0]) } } ?? (onCard ? [skipText] : [])
        let mainText: String? = step == nil && !onCard ? skipText : step?.main.flatMap { $0.trimmingCharacters(in: .whitespaces).isEmpty ? nil : t($0) }
        let insets = Self.insets(geo)
        let area = TourLayout.Area(w: Double(geo.size.width), h: Double(geo.size.height), top: Double(insets.top), bottom: Double(insets.bottom),
                                   left: Double(insets.left), right: Double(insets.right))
        let placements = s == nil ? [] : place(area, boxes, tips, mainText)
        let shown = placements.isEmpty ? nil : placements[min(run.part, placements.count - 1)]
        Scrim(shown: shown)
        if let shown {
            ForEach(Array(shown.targets.enumerated()), id: \.offset) { n, target in
                let id = ids[found[target]]
                let ring = shown.rings[n]
                // Where the UI tests find the ring; only for them, or Voice Control and Switch
                // Control would offer its id as the name of an element.
                Rectangle().fill(Color.white.opacity(0.001))
                    .frame(width: ring.w, height: ring.h)
                    .position(x: ring.cx, y: ring.cy)
                    .accessibilityElement()
                    .accessibilityLabel(id)
                    .accessibilityIdentifier("tour.frame:" + id)
                    .accessibilityHidden(reader || !TourEngine.tracing)
                if let tip = shown.tips[n] {
                    Text(TipText.styled(tips[target], accent: accent, text: model.palette.text))
                        .fixedSize(horizontal: false, vertical: true)
                        .padding(.horizontal, TipText.padH).padding(.vertical, TipText.padV)
                        .frame(width: tip.w, height: tip.h, alignment: .topLeading)
                        .background(RoundedRectangle(cornerRadius: TipText.corner).fill(model.palette.card).shadow(color: .black.opacity(0.25), radius: 9, y: 3))
                        .overlay(RoundedRectangle(cornerRadius: TipText.corner).strokeBorder(model.palette.tourEdge, lineWidth: 1))
                        .position(x: tip.cx, y: tip.cy)
                        // VoiceOver hears it with the main tip, which says the whole step.
                        .accessibilityElement(children: .ignore)
                        .accessibilityLabel(tips[target])
                        .accessibilityIdentifier("tour.tip:" + id)
                        .accessibilityHidden(reader)
                }
            }
            mainTip(shown, placements: placements, paragraphs: (mainText.map { [$0] } ?? []) + shown.merged.map { tips[$0] },
                    spoken: ((mainText.map { [$0] } ?? []) + shown.merged.map { tips[$0] }
                        + shown.tips.indices.filter { shown.tips[$0] != nil }.map { tips[shown.targets[$0]] }),
                    more: s.map(more) ?? false, inView: s?.inView ?? [], accent: accent)
        }
    }

    private static func insets(_ geo: GeometryProxy) -> UIEdgeInsets {
        let window = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first?.keyWindow?.safeAreaInsets ?? .zero
        let g = geo.safeAreaInsets
        return UIEdgeInsets(top: max(window.top, g.top), left: max(window.left, g.leading), bottom: max(window.bottom, g.bottom), right: max(window.right, g.trailing))
    }

    private func place(_ area: TourLayout.Area, _ boxes: [TourLayout.Box], _ tips: [String], _ mainText: String?) -> [TourLayout.Placement] {
        let key = "\(area)|\(boxes)|\(tips)|\(mainText ?? "")"
        if memo.key == key { return memo.placements }
        func size(_ text: String, _ maxW: Double, whole: Bool) -> TourLayout.Size {
            let inner = CGFloat(maxW) - 2 * TipText.padH
            // Too narrow for a word, which would break in the middle: no place for this tip.
            if whole && TipText.widest(text) > inner { return TourLayout.Size(maxW, 100_000) }
            let r = TipText.measure(text, width: inner)
            return TourLayout.Size(min(maxW, Double(r.width + 2 * TipText.padH)), Double(r.height + 2 * TipText.padV))
        }
        let paragraphs = { (merged: [Int]) in (mainText.map { [$0] } ?? []) + merged.map { tips[$0] } }
        let out = TourLayout.place(
            area, boxes,
            tip: { i, w in size(tips[i], w, whole: true) },
            main: { w, merged in
                let texts = paragraphs(merged).map { size($0, w, whole: false).h - 2 * Double(TipText.padV) }
                return TourLayout.Size(w, 2 * Double(TipText.padV) + texts.reduce(0, +) + Double(TipText.between) * Double(texts.count) + Double(TipText.buttons))
            },
            lone: mainText == nil && boxes.count == 1)
        memo.key = key
        memo.placements = out
        return out
    }

    private func mainTip(_ shown: TourLayout.Placement, placements: [TourLayout.Placement], paragraphs: [String], spoken: [String],
                         more: Bool, inView: [String], accent: Color) -> some View {
        let last = run.skipped || (stepAt == steps.count - 1 && run.part >= placements.count - 1 && !more)
        let b = shown.main
        let texts = VStack(alignment: .leading, spacing: TipText.between) {
            ForEach(Array(paragraphs.enumerated()), id: \.offset) { _, p in
                Text(TipText.styled(p, accent: accent, text: model.palette.text)).fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        return VStack(alignment: .leading, spacing: TipText.between) {
            Group {
                if shown.scroll { ScrollView { texts } } else { texts }
            }
            .frame(maxHeight: .infinity, alignment: .top)
            // The whole step as VoiceOver says it: the main text, then the tips, those in the main
            // tip and those at their targets, in their order.
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(spoken.joined(separator: "\n"))
            .accessibilityIdentifier("tour.main")
            .accessibilityFocused($focused)
            // The main button comes first: on a small phone with large letters the count of the
            // steps goes, then "Skip" gets less room, never the button.
            ViewThatFits(in: .horizontal) {
                buttons(last: last, count: true, more: more, inView: inView, parts: placements.count)
                buttons(last: last, count: false, more: more, inView: inView, parts: placements.count)
            }
            .frame(height: TipText.buttons)
        }
        .padding(.horizontal, TipText.padH).padding(.vertical, TipText.padV)
        .frame(width: b.w, height: b.h, alignment: .topLeading)
        .background(RoundedRectangle(cornerRadius: TipText.corner).fill(model.palette.card).shadow(color: .black.opacity(0.3), radius: 12, y: 4))
        .overlay(RoundedRectangle(cornerRadius: TipText.corner).strokeBorder(model.palette.tourEdge, lineWidth: 1))
        .position(x: b.cx, y: b.cy)
        .id("\(run.id)|\(stepAt)|\(run.group)|\(run.part)|\(run.skipped)")
        .onAppear {
            focused = true
            engine.stepAppeared()
        }
    }

    private func buttons(last: Bool, count: Bool, more: Bool, inView: [String], parts: Int) -> some View {
        let font = Font.system(size: TipText.size, weight: .semibold)
        return HStack(spacing: 8) {
            // Every tour may be skipped, one of a single tip too: a skip tells how to see the tours
            // again.
            if !run.skipped {
                Button { engine.skip() } label: {
                    Text(t("Пропустить")).font(font).foregroundStyle(model.palette.secondary).lineLimit(1)
                }
                .accessibilityIdentifier("tour.skip")
            }
            Spacer(minLength: 0)
            if count && !run.skipped && steps.count > 1 {
                Text("\(stepAt + 1) / \(steps.count)").font(.system(size: 13 * uiScale)).foregroundStyle(model.palette.secondary).lineLimit(1)
                    .fixedSize()
                    .accessibilityIdentifier("tour.count")
                Spacer(minLength: 0)
            }
            Button {
                if run.skipped {
                    engine.close()
                } else if !last {
                    engine.next(parts: parts, steps: steps.count, more: more, shown: inView)
                } else {
                    engine.end()
                }
            } label: {
                Text(run.skipped ? t("Понятно") : last ? t("Готово") : t("Дальше")).font(font).foregroundStyle(model.palette.buttonLabel).lineLimit(1)
                    .fixedSize()
                    .padding(.horizontal, 18).padding(.vertical, 10)
                    .background(Capsule().fill(model.palette.buttonFill))
            }
            .accessibilityIdentifier("tour.next")
        }
    }
}

// The dimmed screen with a hole at each target, a white ring in a soft halo round it, and the
// arrows with open heads.
private struct Scrim: View {
    let shown: TourLayout.Placement?

    var body: some View {
        Canvas { ctx, size in
            var dim = Path(CGRect(origin: .zero, size: size))
            let rings = shown?.rings ?? []
            for b in rings { dim.addPath(Self.ring(b)) }
            ctx.fill(dim, with: .color(Color(hex: 0x0C110E).opacity(0.58)), style: FillStyle(eoFill: true))
            let line = StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round)
            for b in rings {
                ctx.stroke(Self.ring(b), with: .color(Color.white.opacity(0.28)), lineWidth: 7)
                ctx.stroke(Self.ring(b), with: .color(.white), style: line)
            }
            for a in shown?.arrows ?? [] {
                var path = Path()
                path.move(to: CGPoint(x: a.from.x, y: a.from.y))
                path.addQuadCurve(to: CGPoint(x: a.to.x, y: a.to.y), control: CGPoint(x: a.via.x, y: a.via.y))
                ctx.stroke(path, with: .color(.white), style: line)
                // The head points along the end of the curve.
                let dx = a.to.x - a.via.x, dy = a.to.y - a.via.y
                let len = (dx * dx + dy * dy).squareRoot()
                guard len > 0.01 else { continue }
                let ux = dx / len, uy = dy / len, back = 8.0, half = 5.0
                var head = Path()
                head.move(to: CGPoint(x: a.to.x - ux * back - uy * half, y: a.to.y - uy * back + ux * half))
                head.addLine(to: CGPoint(x: a.to.x, y: a.to.y))
                head.addLine(to: CGPoint(x: a.to.x - ux * back + uy * half, y: a.to.y - uy * back - ux * half))
                ctx.stroke(head, with: .color(.white), style: line)
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }

    private static func ring(_ b: TourLayout.Box) -> Path {
        let r = min(min(b.w, b.h) / 2, TourLayout.corner)
        return Path(roundedRect: CGRect(x: b.l, y: b.t, width: b.w, height: b.h), cornerRadius: r)
    }
}

#if DEBUG
// UI tests: the engine as a new start makes it (UITestRestart).
extension TourEngine {
    func restartForUITest() {
        machine = Tours.Machine(state: Self.load())
        serial = 0
        layerShown = -1
        stepShown = -1
        redraws = 0
        moved = 0
        movePending = false
        trace = []
    }

    var stateForUITest: String {
        "\(machine.running.map { "\($0.id)@\($0.depth)/\($0.step)" } ?? "none") \(machine.state.map { String(decoding: $0.json(), as: UTF8.self) } ?? "-")"
    }
}
#endif
