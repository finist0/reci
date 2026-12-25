import Foundation

// The search in the menus of languages of My decks, as web/v225/languages.js and LanguageSearch of
// the Android app; tests/languages.json holds the cases.
public struct LanguageSearch: Sendable {
    // The tag, its name and the language's own name as they are compared, and the code.
    private let keys: [(tag: String, names: [String], code: String)]
    private let serbian: Bool

    // names: the tags with their names in the language of the interface, `serbian` where that is
    // Serbian. ownNames: what the languages call themselves.
    public init(_ names: [(tag: String, name: String)], ownNames: [String: String], serbian: Bool) {
        self.serbian = serbian
        keys = names.map { n in
            (tag: n.tag, names: [n.name, ownNames[n.tag] ?? ""].map { Self.key($0, serbian) }, code: n.tag.lowercased())
        }
    }

    // What each language the system speaks calls itself. It names the others in another language.
    public static func ownNames(_ tags: [String]) -> [String: String] {
        let spoken = Set(Locale.availableIdentifiers.map { String($0.prefix { $0 != "_" && $0 != "-" }) })
        return tags.reduce(into: [:]) { names, tag in
            guard spoken.contains(String(tag.prefix { $0 != "-" })) else { return }
            names[tag] = Locale(identifier: tag).localizedString(forIdentifier: tag)
        }
    }

    // Marks over letters do not count, and with the interface in Serbian neither does its script.
    private static func key(_ text: String, _ serbian: Bool) -> String {
        let bare = (serbian ? Translit.toLatin(text) : text).decomposedStringWithCanonicalMapping.unicodeScalars.filter { c in
            switch c.properties.generalCategory {
            case .nonspacingMark, .spacingMark, .enclosingMark: return false
            default: return true
            }
        }
        return String(String.UnicodeScalarView(bare)).lowercased()
    }

    // The tags a text finds, the best first: the code itself, then the names that start with the
    // text, then the rest. All of them for a blank text.
    public func find(_ text: String) -> [String] {
        let wanted = Self.key(text.trimmingCharacters(in: SchoolList.blank), serbian)
        guard !wanted.isEmpty else { return keys.map(\.tag) }
        // Literally: a letter typed halfway, as one of Korean is, finds the name too.
        func starts(_ name: String) -> Bool { name.range(of: wanted, options: [.literal, .anchored]) != nil }
        func holds(_ name: String) -> Bool { name.range(of: wanted, options: .literal) != nil }
        var ranks = [[String]](repeating: [], count: 3)
        for k in keys {
            if k.code == wanted { ranks[0].append(k.tag) }
            else if k.names.contains(where: starts) { ranks[1].append(k.tag) }
            else if k.names.contains(where: holds) || starts(k.code) { ranks[2].append(k.tag) }
        }
        return ranks.flatMap { $0 }
    }
}
