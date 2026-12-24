import ReciCore
import SwiftUI

// The "?" at an example that has a note (ExampleNotes) and the note under the example, opened by
// a tap in its place on the card. ExampleRow holds what is open.

// The note open on an example. It carries the card and the sentence it was asked for: the views of
// a card are taken over by the next one, and an answer that comes late must not show there.
struct OpenedNote: Equatable {
    let id: String
    var text: String?
    var failed = false

    static func id(_ deck: Deck, _ key: String, _ sentence: String) -> String { "\(deck.id)\n\(key)\n\(sentence)" }
}

// The size of the speaker before the example, in the other corner of its target.
struct ExampleNoteButton: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.cardScale) private var k
    let open: Bool
    let toggle: () -> Void

    var body: some View {
        let p = model.palette
        let circle: CGFloat = 30 * k, target: CGFloat = 40 * k
        Button(action: toggle) {
            Text(verbatim: "?").font(.ui(16 * k, .bold)).foregroundStyle(open ? p.buttonLabel : p.accent)
                .frame(width: circle, height: circle).background(Circle().fill(open ? p.buttonFill : p.highlight))
                .frame(width: target, height: target, alignment: .topTrailing)
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityLabel(t("Пояснение к примеру"))
        .accessibilityAddTraits(open ? .isSelected : [])
        .accessibilityIdentifier("example-note-button")
    }
}

// The text of the note once it is in, or that it did not come, with a retry.
struct ExampleNoteText: View {
    @EnvironmentObject var model: AppModel
    @Environment(\.shown) private var sh
    @Environment(\.cardScale) private var k
    let w: Word
    let note: OpenedNote
    let retry: () -> Void
    // The cards the words of the note open; nil while they are looked up.
    @State private var links: [String: [String]]?

    var body: some View {
        let p = model.palette
        VStack(alignment: .leading, spacing: 4) {
            if let text = note.text {
                LinkedText(text: text, own: false, links: links, size: 14)
            } else if note.failed {
                Text(t("Не удалось загрузить пояснение")).font(.ui(14 * k)).foregroundStyle(p.text)
                Button(action: retry) {
                    Text(t("Повторить")).font(.ui(14 * k, .semibold)).foregroundStyle(p.accent)
                        .padding(.vertical, 6).contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("example-note-retry")
            } else {
                Text(verbatim: "…").font(.ui(14 * k)).foregroundStyle(p.text)
            }
        }
        .padding(.horizontal, 12).padding(.vertical, 10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 10).fill(p.panel))
        .padding(.top, 8)
        .accessibilityElement(children: .contain)
        .accessibilityIdentifier("example-note")
        .task(id: note) {
            links = nil
            guard let text = note.text else { return }
            let found: [String: [String]]?
            if let o = sh.other {
                found = await model.wordLinks(w, of: o, note: text)
            } else {
                found = await model.wordLinks(w, note: text)
            }
            if !Task.isCancelled { links = found }
        }
    }
}

extension Dict {
    // The notes on examples, kept beside the dictionary patches. UI tests never reach the site,
    // and have no notes unless "-uitest-notes" gives them a stand-in (TestNotes).
    @MainActor
    static func notes() -> ExampleNotesStore? {
        let args = ProcessInfo.processInfo.arguments
        if let i = args.firstIndex(of: "-uitest-notes"), i + 1 < args.count {
            let site = TestNotes(args[i + 1])
            // A directory of its own for each start: no note is kept from one test to the next.
            let dir = FileManager.default.temporaryDirectory.appendingPathComponent("notes-\(UUID().uuidString)")
            return ExampleNotesStore(dir: dir) { await site.get($0) }
        }
        if args.contains(where: { $0.hasPrefix("-uitest") }) { return nil }
        return ExampleNotesStore(dir: dir.deletingLastPathComponent().appendingPathComponent("notes", isDirectory: true)) { url in
            guard let u = URL(string: url) else { return nil }
            return await Task.detached { await Dict.download(u) }.value
        }
    }
}

// UI tests: "-uitest-notes <how>" stands for the site with a note on the first example of «велики».
// "whole": the note is there. "broken": the first request for it fails. "anew": the site publishes
// another text once the index has been read. "gone": it drops the note then. "late": the note
// comes after five seconds.
@MainActor
private final class TestNotes {
    private static let key = "велики", sentence = "Имају [вѐлику] кућу."
    private let how: String
    private var indexes = 0, shards = 0

    init(_ how: String) { self.how = how }

    private func shard(_ text: String) -> Data {
        let notes: [String: Any] = [Self.key: [["sr": Self.sentence, "note": text]]]
        // Sorted keys: the hash the index names is that of the shard asked for later.
        return (try? JSONSerialization.data(withJSONObject: ["format": 1, "notes": notes] as [String: Any], options: .sortedKeys)) ?? Data()
    }

    private func index(_ shard: Data, ids: [String]) -> Data? {
        let shards = [ExampleNotes.shard(Self.key): SHA256.hex(shard)]
        return try? JSONSerialization.data(withJSONObject: ["format": 1, "shards": shards, "ids": ids] as [String: Any])
    }

    func get(_ url: String) async -> Data? {
        let first = shard("«{Кућа}» женского рода."), second = shard("Другое пояснение.")
        let id = ExampleNotes.id(key: Self.key, sentence: Self.sentence)
        if url.hasSuffix("/sr-ru/index.json") {
            indexes += 1
            if indexes > 1 && how == "gone" { return index(second, ids: []) }
            return index(indexes > 1 && how == "anew" ? second : first, ids: [id])
        }
        guard url.hasSuffix("/sr-ru/\(ExampleNotes.shard(Self.key)).json") else { return nil }
        shards += 1
        switch how {
        case "broken" where shards == 1: return nil
        case "anew", "gone": return second
        case "late":
            try? await Task.sleep(nanoseconds: 5_000_000_000)
            return first
        default: return first
        }
    }
}
