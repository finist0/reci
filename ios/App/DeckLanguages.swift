import SwiftUI
import ReciCore

// The languages of a deck in the menus of «Мои колоды»: those met most, those of one's own decks and
// then all the others the system has a name for, by that name.
struct DeckLanguages: Sendable {
    // The choice of a language the list lacks, which a person then names.
    static let other = "other"
    static let common = ["sr","ru","en","es","zh","de","fr","it","ja"]
    static let sides: [(side: DeckSide, title: String)] = [(.learn,"Учу"),(.from,"Перевод на")]
    // Codes for no one language.
    private static let special: Set<String> = ["und","mul","mis","zxx"]

    let tags: [String]
    let names: [String:String]
    // Where a language stands among the tags, however it is spelt.
    private let places: [String:Int]
    private let search: LanguageSearch

    // Naming hundreds of languages takes a while: only those first until the whole list is made.
    init(own: [String], locale: Locale, whole: Bool) {
        var known = Set<String>(), tags = [String](), names = [String:String]()
        func name(_ tag: String) -> String { locale.localizedString(forIdentifier:tag) ?? tag }
        for tag in Self.common + own where known.insert(DeckImporter.languageIdentity(tag)).inserted {
            tags.append(tag); names[tag] = name(tag)
        }
        if whole {
            let codes = Locale.isoLanguageCodes + Locale.availableIdentifiers.map { String($0.prefix { $0 != "_" && $0 != "-" }) }
            var rest = [(tag: String, name: String)](), seen = Set<String>()
            for tag in codes.map(DeckImporter.languageIdentity) where !tag.isEmpty && !Self.special.contains(tag) && known.insert(tag).inserted {
                let named = name(tag)
                if named.lowercased() != tag.lowercased(), seen.insert(named).inserted { rest.append((tag:tag,name:named)) }
            }
            rest.sort { $0.name.compare($1.name,locale:locale) == .orderedAscending }
            for item in rest { tags.append(item.tag); names[item.tag] = item.name }
        }
        self.tags = tags
        self.names = names
        places = Dictionary(tags.enumerated().map { (DeckImporter.languageIdentity($1),$0) },uniquingKeysWith:{ first, _ in first })
        search = LanguageSearch(tags.map { (tag:$0,name:names[$0] ?? $0) },ownNames:LanguageSearch.ownNames(tags),
                                serbian:locale.identifier.hasPrefix("sr"))
    }

    // The tags of the menu of a side, the one chosen among them, and its place.
    func entries(_ chosen: String, other: Bool) -> (tags: [String], at: Int?) {
        var all = other ? tags + [Self.other] : tags
        guard !chosen.isEmpty else { return (all,nil) }
        if chosen == Self.other { return (all,all.firstIndex(of:chosen)) }
        // The one of the deck may be spelt otherwise than in the list.
        if let i = places[DeckImporter.languageIdentity(chosen)] { all[i] = chosen; return (all,i) }
        all.insert(chosen,at:0)
        return (all,0)
    }

    func find(_ text: String, in entries: [String]) -> [Int] {
        let at = Dictionary(entries.enumerated().map { (DeckImporter.languageIdentity($1),$0) },uniquingKeysWith:{ first, _ in first })
        return search.find(text).compactMap { at[DeckImporter.languageIdentity($0)] }
    }
}

// The two languages of a deck in one row, one under the other with the largest texts. An empty one is
// not chosen yet; `other` adds the entry for a language the list lacks.
struct LanguageRow: View {
    @EnvironmentObject private var model: AppModel
    @Environment(\.dynamicTypeSize) private var textSize
    let languages: DeckLanguages
    let pair: LanguagePair
    var other = false
    // The identifiers of the two fields.
    let ids: (String,String)
    let pick: (DeckSide,String) -> Void

    var body: some View {
        let layout = textSize.isAccessibilitySize ? AnyLayout(VStackLayout(spacing:10)) : AnyLayout(HStackLayout(alignment:.top,spacing:8))
        layout {
            menu(.learn,ids.0)
            menu(.from,ids.1)
        }
    }

    private func menu(_ side: DeckSide, _ id: String) -> some View {
        let entries = languages.entries(side.of(pair),other:other), tags = entries.tags
        let title = DeckLanguages.sides.first { $0.side == side }?.title ?? ""
        let search = ChoiceSearch(label:t("Найти язык"),none:t("Ничего не найдено"),kept:other ? tags.count - 1 : nil,names:tags) {
            languages.find($0,in:tags)
        }
        return MenuColumn(title:t(title),options:tags.map(name),selected:entries.at,font:.body,id:id,empty:t("Выберите язык"),search:search) {
            pick(side,tags[$0])
        }
    }
    private func name(_ tag: String) -> String {
        tag == DeckLanguages.other ? t("Языка нет в списке") : languages.names[tag] ?? model.locale.localizedString(forIdentifier:tag) ?? tag
    }
}
