import CSnowball

// The Snowball stemmers (BSD, licenses/snowball-3.2.1.txt) of the languages an imported deck is
// searched by stems in: SearchCore.index. The same languages as Android Stem.kt and
// web/v225/search.js STEMMERS; tests/search-imported.json "stems" keeps the three in step.
public enum Stem {
    private static let names = ["da": "danish", "de": "german", "en": "english", "es": "spanish", "fr": "french",
                                "it": "italian", "nl": "dutch", "no": "norwegian", "nb": "norwegian", "nn": "norwegian",
                                "pt": "portuguese", "ru": "russian", "sv": "swedish", "tr": "turkish"]

    // A stemmer of libstemmer, freed with the last search that holds it.
    private final class Stemmer {
        let s: OpaquePointer

        init(_ name: String) { s = sb_stemmer_new(name, "UTF_8") }

        deinit { sb_stemmer_delete(s) }

        func stem(_ word: String) -> String {
            let bytes = Array(word.utf8)
            let out = sb_stemmer_stem(s, bytes, Int32(bytes.count))!
            return String(decoding: UnsafeBufferPointer(start: out, count: Int(sb_stemmer_length(s))), as: UTF8.self)
        }
    }

    // What makes a stemmer of the language of tag, by its primary subtag; nil for a language
    // without one. A stemmer keeps the word it works on: one for each search, as two may run at
    // once.
    public static func of(_ tag: String) -> (() -> (String) -> String)? {
        guard let name = names[String(tag.prefix { $0 != "-" })] else { return nil }
        return {
            let s = Stemmer(name)
            return { s.stem($0) }
        }
    }
}
