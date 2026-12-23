import Foundation
import XCTest
@testable import ReciCore

// The readers stream notes; these tests look at them as a list.
extension AnkiSource {
    init(notes: [AnkiNote], types: [String: AnkiType], html: Bool, readingFields: [String: Set<String>] = [:]) {
        var summary = AnkiSummary()
        notes.forEach { summary.add($0) }
        self.init(types: types, html: html, readingFields: readingFields, summary: summary) { each in try notes.forEach(each) }
    }

    var notes: [AnkiNote] {
        var list = [AnkiNote]()
        try? scan { list.append($0) }
        return list
    }
}

// A preview converts its notes again for every pass; these tests look at its
// cards as a list, or build a preview of given cards.
extension AnkiPreview {
    var cards: [AnkiCard] {
        get {
            var list = [AnkiCard]()
            try? forEachCard { list.append($0) }
            return list
        }
        set {
            count = newValue.count
            counts = Dictionary(grouping: newValue, by: \.notetypeId).mapValues(\.count)
            first = Dictionary(grouping: newValue, by: \.notetypeId).mapValues { Array($0.prefix(3)) }
            replay = { each in try newValue.forEach { try each($0, nil) } }
        }
    }
}

final class AnkiReaderTests: XCTestCase {
    private let root = Fixtures.root.appendingPathComponent("tests/anki")
    private struct Expected: Decodable {
        struct Card: Decodable {
            var word: String, meaning: String
            var example: String?
            var sections: [String]
        }
        var packages: [String], cardsByGuid: [String: Card], skipped: [String: Int]
        var text: [String: [[String]]], errors: [String: String]
    }

    private func read(_ name: String) throws -> AnkiSource {
        try AnkiReader.read(Data(contentsOf: root.appendingPathComponent(name)), name: name, scratch: FileManager.default.temporaryDirectory)
    }

    func testMixedVocabularySkipsOnlyOversizedNotes() throws {
        let result = try AnkiText.map(read("mixed-vocabulary.apkg"))
        XCTAssertEqual(result.oversized,2)
        XCTAssertEqual(result.cards.count,3)
        let mesa = try XCTUnwrap(result.cards.first { $0.word == "mesa" })
        XCTAssertEqual(mesa.meaning,"桌子")
        XCTAssertEqual(mesa.example,"Una [mesa].")
        XCTAssertEqual(mesa.exampleTranslation,"一张桌子。")
        XCTAssertEqual(result.cards.first { $0.word == "table" }?.meaning,"桌子")
        let doc = try ImportDocument(file:root.appendingPathComponent("mixed-vocabulary.apkg"))
        XCTAssertEqual(doc.commonName(in:Set(doc.sections.keys)),"Curso")
    }

    func testSlicedInput() throws {
        let text = Data("x#separator:tab\ncat\tanimal".utf8).dropFirst()
        XCTAssertEqual(try AnkiText.read(text).notes.first?.fields, ["cat", "animal"])

        let meta = Data([0xff, 0x08, 0x03]).dropFirst()
        XCTAssertEqual(try AnkiReader.integer(meta, field: 1), 3)

        var package = Data([0xff])
        package.append(try Data(contentsOf: root.appendingPathComponent("modern.apkg")))
        let source = try AnkiReader.read(package.dropFirst(), name: "modern.apkg",
                                         scratch: FileManager.default.temporaryDirectory)
        XCTAssertTrue(source.notes.contains { $0.guid == "recija" })
    }

    func testPackagesAndText() throws {
        let expected = try JSONDecoder().decode(Expected.self, from: Data(contentsOf: root.appendingPathComponent("expected.json")))
        for name in expected.packages {
            let source = try read(name)
            let type = try XCTUnwrap(source.types.values.first { $0.name == "Vocabulary" })
            XCTAssertEqual(source.notes.first { $0.guid == "recija" }?.fields, ["<b>ねこ</b>", "кошка", "ねこがいます。", ""])
            XCTAssertEqual(source.readingFields[type.id], Set(["Front"]))
            XCTAssertEqual(source.hints[type.id]?["Front"], "ja")
            XCTAssertEqual(type.fields, ["Front", "Back", "Example", "Comment"])
            let preview = try AnkiText.map(source, mappings: [type.id: AnkiMapping(example: 2)])
            XCTAssertEqual(preview.mediaReferences, expected.skipped["mediaReferences"])
            XCTAssertEqual(preview.emptyRequired, expected.skipped["emptyRequired"])
            XCTAssertEqual(preview.cloze, expected.skipped["cloze"])
            XCTAssertEqual(preview.emptyAfterMedia, expected.skipped["emptyAfterMedia"])
            XCTAssertEqual(preview.cards.count, expected.cardsByGuid.count)
            for card in preview.cards {
                let row = try XCTUnwrap(expected.cardsByGuid[card.guid ?? ""])
                XCTAssertEqual(card.word, row.word)
                XCTAssertEqual(card.meaning, row.meaning)
                XCTAssertEqual(card.example, row.example)
                XCTAssertEqual(card.sections.map(\.name), row.sections)
            }
        }
        for (name, fields) in expected.text { XCTAssertEqual(try read(name).notes.map(\.fields), fields) }
        XCTAssertTrue(try read("anki-notes.txt").html)
        XCTAssertEqual(try read("anki-notes.txt").notes.first { $0.guid == "recija" }?.fields, ["<b>ねこ</b>", "кошка", "ねこがいます。", "", ""])
        for (name, code) in expected.errors {
            XCTAssertThrowsError(try read(name)) { XCTAssertEqual(($0 as? AnkiError)?.code, code) }
        }
    }

    func testStableIdsOverridesAndBudgets() throws {
        let source = try read("stable-ids.apkg"), id = "9007199254740993"
        let n = try XCTUnwrap(source.notes.first { $0.guid == "recija" })
        XCTAssertEqual(n.noteId, id)
        XCTAssertEqual(n.notetypeId, id)
        XCTAssertEqual(n.sections, [AnkiSection(id: id, name: "Original")])
        XCTAssertEqual(source.types.values.filter { $0.name == "Vocabulary" }.count, 2)
        XCTAssertEqual(source.notes.first { $0.guid == "reciar" }?.fields.first, "bad\u{FFFD}")
        XCTAssertEqual(source.notes.first { $0.guid == "reciar" }?.sections.first?.name, "Reader::Arabic")
        XCTAssertEqual(try read("interior.apkg").notes.first { $0.guid == "reciar" }?.fields.first, "COLLATE unicase")
        let scratch = FileManager.default.temporaryDirectory
        let data = try Data(contentsOf: root.appendingPathComponent("override.txt"))
        let text = try AnkiReader.read(data, name: "override.txt", scratch: scratch, separator: 59, html: true)
        XCTAssertEqual(try AnkiText.map(text).cards.first?.word, "cat")
        XCTAssertEqual(text.notes.first?.fields.count, 2)
        XCTAssertTrue(try AnkiText.map(text, mappings: ["Text": nil]).cards.isEmpty)
        XCTAssertThrowsError(try AnkiText.map(text, mappings: ["Text": AnkiMapping(word: -1, meaning: 0)])) {
            XCTAssertEqual(($0 as? AnkiError)?.code, "invalidMapping")
        }
        XCTAssertNil(try read("empty-guid.tsv").notes.first?.guid)
        let modern = try Data(contentsOf: root.appendingPathComponent("modern.apkg"))
        for limits in [AnkiLimits(cards: 0), AnkiLimits(cleanBytes: 2)] {
            XCTAssertThrowsError(try AnkiText.map(text, limits: limits)) { XCTAssertEqual(($0 as? AnkiError)?.code, "limit") }
        }
        for limits in [AnkiLimits(input: 12), AnkiLimits(collection: 4096), AnkiLimits(notes: 1)] {
            XCTAssertThrowsError(try AnkiReader.read(modern, name: "modern.apkg", scratch: scratch, limits: limits)) {
                XCTAssertEqual(($0 as? AnkiError)?.code, "limit")
            }
        }
    }

    func testFieldMapping() throws {
        struct Sample: Decodable { var input: String, html: Bool, expected: String }
        struct Mapped: Decodable {
            var raw: String, filtered: Bool
            var word: String?
        }
        struct RoleCase: Decodable { var fields: [String], rows: [[String]], word: Int, meaning: Int, example: Int?, exampleTranslation: Int?, note: Int? }
        struct German: Decodable { var senseCases: [[String]]; var roleCases: [RoleCase] }
        struct Cases: Decodable { var roleCases: [RoleCase]; var fields: [String], mapping: [String: Int], clean: [Sample], mappingCases: [Mapped] }
        let cases = try JSONDecoder().decode(Cases.self, from: Data(contentsOf: root.appendingPathComponent("mapping.json")))
        let german = try JSONDecoder().decode(German.self,from:Data(contentsOf:root.appendingPathComponent("german-review.json")))
        for senses in german.senseCases { XCTAssertEqual(Word.importedSenses(senses[0]).map(\.text),Array(senses.dropFirst())) }
        let m = AnkiText.suggest(cases.fields)
        XCTAssertEqual(m.word, cases.mapping["word"])
        XCTAssertEqual(m.meaning, cases.mapping["meaning"])
        XCTAssertEqual(m.example, cases.mapping["example"])
        XCTAssertEqual(m.exampleTranslation, cases.mapping["exampleTranslation"])
        XCTAssertEqual(m.note, cases.mapping["note"])
        for row in cases.roleCases + german.roleCases {
            let actual = AnkiText.suggest(row.fields,sample:row.rows[0],rows:row.rows)
            XCTAssertEqual(actual.word,row.word)
            XCTAssertEqual(actual.meaning,row.meaning)
            XCTAssertEqual(actual.example,row.example)
            XCTAssertEqual(actual.exampleTranslation,row.exampleTranslation)
            XCTAssertEqual(actual.note,row.note)
        }
        for row in cases.clean { XCTAssertEqual(try AnkiText.clean(row.input, html: row.html), row.expected) }
        for row in cases.mappingCases {
            let type = AnkiType(id: "A", name: "A", fields: ["word", "meaning"])
            let note = AnkiNote(notetypeId: type.id, fields: [row.raw, "meaning"], sections: [])
            let source = AnkiSource(notes: [note], types: [type.id: type], html: true,
                                    readingFields: [type.id: row.filtered ? ["word"] : []])
            var counts: [[Int]] = []
            let preview = try AnkiText.map(source, progress: { counts.append([$0,$1]) })
            XCTAssertEqual(counts,[[1,1]])
            XCTAssertEqual(preview.cards.first?.word, row.word)
            XCTAssertEqual(preview.cloze, row.word == nil ? 1 : 0)
        }
        XCTAssertThrowsError(try AnkiText.clean(String(repeating: "語", count: 22000), html: false))
    }

    func testAPossibleGuessAmongCloseLanguagesOfOneScriptGivesWayToTheCourse() throws {
        struct Want: Decodable { var tag: String, confidence: String }
        struct Case: Decodable {
            var name: String, words: [String], meanings: [String], course: [String]
            var title: String?, learnedHint: String?, translationHint: String?
            var learned: Want, translation: Want
        }
        let profiles = try JSONDecoder().decode([String: String].self, from: Data(contentsOf: Fixtures.assets.appendingPathComponent("anki-languages.json")))
        let detector = AnkiLanguages(profiles)
        for row in try JSONDecoder().decode([Case].self, from: Data(contentsOf: root.appendingPathComponent("course-languages.json"))) {
            var sample = AnkiLanguages.Sample()
            let sections = row.title.map { [AnkiSection(id: "s", name: $0)] } ?? []
            for (word, meaning) in zip(row.words, row.meanings) {
                sample.add(AnkiCard(noteId: nil, notetypeId: "T", guid: nil, sections: sections, word: word, meaning: meaning,
                                    example: nil, exampleTranslation: nil, note: nil))
            }
            let pair = try detector.pair(sample, learnedHint: row.learnedHint ?? "", translationHint: row.translationHint ?? "", course: row.course)
            let got: [String?] = [pair.learned.tag, pair.learned.confidence, pair.translation.tag, pair.translation.confidence]
            let want: [String?] = [row.learned.tag, row.learned.confidence, row.translation.tag, row.translation.confidence]
            XCTAssertEqual(got, want, row.name)
        }
    }

    func testDetector() throws {
        struct Example: Decodable {
            var language: String, values: [String], confidence: String
            var tag: String?, hint: String?, title: String?
        }
        let profiles = try JSONDecoder().decode([String: String].self, from: Data(contentsOf: Fixtures.assets.appendingPathComponent("anki-languages.json")))
        let detector = AnkiLanguages(profiles)
        for file in ["languages.json", "held-out.json", "reviewer-vocabulary.json"] {
            let cases = try JSONDecoder().decode([Example].self, from: Data(contentsOf: root.appendingPathComponent(file)))
            for row in cases {
                let guess = try detector.guess(row.values, hint: row.hint ?? "", title: row.title ?? "")
                if guess.confidence == "likely" { XCTAssertEqual(guess.tag, row.language, row.values.joined(separator: " ")) }
                XCTAssertEqual(guess.tag, row.tag, row.values.joined(separator: " "))
                XCTAssertEqual(guess.confidence, row.confidence)
            }
        }
        // The review's guess: one pass feeds the sample and the field hints.
        func guess(_ source: AnkiSource, mapping: AnkiMapping? = nil, section: String? = nil) throws -> (learned: AnkiLanguages.Guess, translation: AnkiLanguages.Guess) {
            let m = try mapping ?? AnkiText.suggestType(source, XCTUnwrap(source.types["Text"]))
            var sample = AnkiLanguages.Sample(), hints = AnkiLanguages.Hints(source, ["Text": m])
            _ = try AnkiText.map(source, mappings: ["Text": m], select: { n in
                (section.map { id in n.sections.contains { $0.id == id } } ?? true) ? n : nil
            }, each: { n, card in
                if let card { sample.add(card) }
                hints.add(n)
            })
            return try detector.pair(sample, learnedHint: hints.learned, translationHint: hints.translation)
        }
        let source = try AnkiText.read(Data(contentsOf: root.appendingPathComponent("pair.tsv")), header: true)
        XCTAssertThrowsError(try AnkiLanguages([:]).guess(source.notes.map { $0.fields[0] })) {
            XCTAssertEqual($0 as? AnkiError, AnkiError("invalidMapping"))
        }
        let serbian = try read("serbian-dictionary.tsv")
        let learned = try guess(serbian).learned
        XCTAssertEqual(learned.tag,"sr")
        XCTAssertEqual(learned.confidence,"possible")
        var bilingual = try read("column-hints.tsv")
        let section = try XCTUnwrap(bilingual.notes.first?.sections.first?.id)
        for fields in [Set<String>(), Set(["Front"])] {
            bilingual.readingFields = ["Text": fields]
            let pair = try guess(bilingual, section: section)
            XCTAssertEqual(pair.learned.tag, "zh")
            XCTAssertEqual(pair.learned.confidence, "possible")
            XCTAssertEqual(pair.translation.tag, "ru")
            XCTAssertEqual(pair.translation.confidence, "possible")
        }
        bilingual.hints = ["Text": ["Front": "ja"]]
        let hinted = try guess(bilingual)
        XCTAssertEqual(hinted.learned.tag, "ja")
        XCTAssertEqual(hinted.learned.confidence, "possible")
        for (word, want) in [(1, ["en", "fr"]), (0, ["fr", "en"])] {
            let pair = try guess(source, mapping: AnkiMapping(word: word, meaning: 1 - word))
            XCTAssertEqual([pair.learned.tag, pair.translation.tag], want)
        }
    }

    func testExamplesMarkTheStudiedWordAsBuiltInCardsDoAndEscapeTheDecksOwnBrackets() throws {
        let cards = try AnkiText.map(read("example-marks.tsv")).cards
        let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: root.appendingPathComponent("example-marks.json"))) as? [String: Any])
        let want = try XCTUnwrap(fixture["cards"] as? [String: [String: Any]])
        XCTAssertEqual(cards.map(\.word).sorted(), want.keys.sorted())
        for card in cards {
            XCTAssertEqual(Word.importedExamples(card.example ?? "", card.exampleTranslation ?? "").map { [$0.text, $0.tr] },
                           want[card.word]?["examples"] as? [[String]], card.word)
        }
        func parts(_ text: String) -> [String] { Word.markedParts(text).map { ($0.marked ? "+" : "-") + $0.text } }
        // The escaped brackets show as they are; only the mark is highlighted.
        let reka = try XCTUnwrap((want["reka"]?["examples"] as? [[String]])?.first?.first)
        XCTAssertEqual(parts(reka), ["+Reka", #"- [1] teče \ brzo."#])
        XCTAssertEqual(Word.plainExample(reka), #"Reka [1] teče \ brzo."#)
        // Furigana in brackets stays text; the word before it is no whole word inside a Japanese line.
        let furigana = try XCTUnwrap((want["移行"]?["examples"] as? [[String]])?.last?.first)
        XCTAssertEqual(parts(furigana), ["-システムの移行[いこう]。"])
        // Built-in examples read as before: an unclosed bracket is text.
        XCTAssertEqual(parts("[Ja] sam [tu"), ["+Ja", "- sam [tu"])
        XCTAssertEqual(parts("a]b [c[d] e"), ["-a]b ", "+c[d", "- e"])
        // A text deck without HTML marks only its starred words; a translation keeps its marks as text.
        let text = try AnkiText.read(Data("molim\tplease\t<b>Hvala</b> *molim*\t*please*\n".utf8), html: false)
        let card = try XCTUnwrap(try AnkiText.map(text, mappings: ["Text": AnkiMapping(word: 0, meaning: 1, example: 2, exampleTranslation: 3)]).cards.first)
        XCTAssertEqual([card.example, card.exampleTranslation], ["<b>Hvala</b> [molim]", "*please*"])
        // Edge cases, as the web reader marks them.
        XCTAssertEqual(AnkiText.markExamples("\u{1D4B3} Molim \u{1D4B3} molim", "molim"), "\u{1D4B3} [Molim] \u{1D4B3} molim")
        XCTAssertEqual(AnkiText.markExamples("a\r\nmolim b\r", "molim"), "a\r\n[molim] b\r")
        XCTAssertEqual(AnkiText.markExamples(#"Vidi [x] i \ y"#, "[x]"), #"Vidi [\[x\]] i \\ y"#)
        XCTAssertEqual(AnkiText.markExamples("\u{3}kuća\u{2}", "kuća"), "[kuća]")
        XCTAssertEqual(AnkiText.markExamples("\u{2} \u{3} kuća \u{2}\u{2}a\u{3}b\u{3}", "kuća"), "  kuća [ab]")
        XCTAssertEqual(AnkiText.markExamples("e\u{301}kuća", "kuća"), "e\u{301}kuća")
        XCTAssertEqual(Array(AnkiText.markExamples("a\u{323}\u{301} b", "a\u{301}\u{323}").unicodeScalars), Array("a\u{323}\u{301} b".unicodeScalars))
    }

    func testAReportKeepsTheNoteAsTheDeckHoldsItWithoutControlCharactersItsStartAndEndWhenLong() {
        XCTAssertEqual(AnkiText.rawNote(["Front", "Back"], ["zar\u{1F}", "<b>surely</b>\n\u{1}x"]), "Front: zar\nBack: <b>surely</b>\nx")
        XCTAssertEqual(AnkiText.rawNote(["Front"], ["a", "b"]), "Front: a\n2: b")
        let long = AnkiText.rawNote(["Back"], ["<pre>gloss</pre>" + String(repeating: "w", count: 40000) + "<ol><li>*Zar* ne?</li></ol>"])
        XCTAssertEqual(long.utf16.count, AnkiText.rawLimit)
        XCTAssertTrue(long.hasPrefix("Back: <pre>gloss</pre>") && long.hasSuffix("<ol><li>*Zar* ne?</li></ol>") && long.contains("w\n\u{2026}\nw"))
        // No half of a surrogate pair at either cut: the text survives a trip through UTF-8 whole.
        let emoji = AnkiText.rawNote(["F"], [String(repeating: "x", count: 12284) + String(repeating: "\u{1F600}", count: 4000)])
        XCTAssertLessThanOrEqual(emoji.utf16.count, AnkiText.rawLimit)
        XCTAssertFalse(emoji.unicodeScalars.contains("\u{FFFD}"))
        XCTAssertTrue(emoji.hasPrefix("F: xxx") && emoji.hasSuffix("\u{1F600}"))
    }

    func testTheSavePassHandsEachCardItsNote() throws {
        let deck = try AnkiText.read(Data("#columns:Word\tMeaning\tNote\nvoda\twater\tx\u{7}y\n".utf8))
        let preview = try AnkiText.map(deck, mappings: ["Text": AnkiMapping(word: 0, meaning: 1, note: 2)])
        var notes = [AnkiNoteInfo?]()
        try preview.forEachCardWithNote { _, note in notes.append(note) }
        XCTAssertEqual(notes, [AnkiNoteInfo(type: "Text", fields: ["Word", "Meaning", nil, nil, "Note"], raw: "Word: voda\nMeaning: water\nNote: xy")])
    }

    func testADecksOwnU0001MarksNoStructureOfAMeaning() throws {
        let preview = try AnkiText.map(read("control-mark.tsv"))
        let want = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: root.appendingPathComponent("control-mark.json"))) as? [String: Any])
        XCTAssertEqual(Dictionary(uniqueKeysWithValues: preview.cards.map { ($0.word, $0.meaning) }), want["cards"] as? [String: String])
        XCTAssertEqual(preview.emptyRequired, want["emptyRequired"] as? Int)
    }

    func testAWiktionaryDictionaryExportKeepsGlossesAsSensesAndUsageLinesAsExamples() throws {
        // The second deck hides markup in comments and hidden elements; none of it may count. The
        // third marks its examples badly: no mark may spill into the next example.
        for name in ["serbian-wiktionary", "dictionary-hidden", "dictionary-marks"] {
            let cards = try AnkiText.map(read(name + ".tsv")).cards
            let fixture = try XCTUnwrap(JSONSerialization.jsonObject(with: Data(contentsOf: root.appendingPathComponent(name + ".json"))) as? [String: Any])
            let want = try XCTUnwrap(fixture["cards"] as? [String: [String: Any]])
            XCTAssertEqual(cards.map(\.word).sorted(), want.keys.sorted())
            for card in cards {
                let expected = try XCTUnwrap(want[card.word])
                XCTAssertEqual(card.meaning, expected["stored"] as? String, card.word)
                let senses = try XCTUnwrap(expected["meaning"] as? [[String: String]]).map {
                    Sense(text: $0["text"] ?? "", label: $0["label"] ?? "", note: $0["note"] ?? "")
                }
                XCTAssertEqual(Word.importedSenses(card.meaning), senses, card.word)
                XCTAssertEqual(Word.importedExamples(card.example ?? "", card.exampleTranslation ?? "").map { [$0.text, $0.tr] },
                               expected["examples"] as? [[String]], card.word)
            }
        }
        let cards = try AnkiText.map(read("serbian-wiktionary.tsv")).cards
        let vrel = try XCTUnwrap(cards.first { $0.word == "vrel" })
        XCTAssertEqual(Word.senseLine(vrel.meaning), "surely?, isn't that so; truly; lantern")
        // The translation guess reads the glosses, not the Serbian notes.
        var sample = AnkiLanguages.Sample()
        sample.add(vrel)
        XCTAssertEqual(sample.meanings, ["surely?, isn't that so\ntruly\nlantern"])
        // A library card becomes a word as the study screens get it, for a pair its text cannot tell.
        let word = Word(card: LibraryCard(id: "I:vrel", translation: "ru", word: vrel.word, meaning: vrel.meaning, example: "", gloss: "", note: "", progress: nil, sections: []),
                        pair: LanguagePair(learned: "sr", translation: "ru"))
        XCTAssertEqual(word.meanings, ["surely?, isn't that so", "truly", "lantern"])
        XCTAssertEqual(word.senses.map(\.label), ["", "adverb", "noun"])
        XCTAssertEqual(word.senses.map(\.note), ["", "истински, баш, врел", "фењер, врел"])
        XCTAssertEqual(word.hiddenMeanings, word.meanings)
        // Without the reader's marks a part of speech or a Cyrillic line is a sense like any other.
        let plainDeck = try XCTUnwrap(try AnkiText.map(read("serbian-dictionary.tsv")).cards.first)
        XCTAssertEqual(Word.importedSenses(plainDeck.meaning), ["water", "noun", "liquid", "вода"].map { Sense(text: $0) })
        XCTAssertEqual(Word.importedExamples("one\ntwo", "a single translation"), [Example(text: "one\ntwo", tr: "a single translation")])
        let code = "Loop: <pre>for <b>x</b> in items</pre> runs once per item"
        let plain = try XCTUnwrap(try AnkiText.map(AnkiText.read(Data("#html:true\nloop\t\(code)\n".utf8))).cards.first)
        XCTAssertEqual(plain.meaning, try AnkiText.clean(code, html: true))
        XCTAssertNil(plain.example)
        // A rule and bold code in <pre> make no dictionary export without an underlined headword.
        let ruled = "What prints?<hr><pre>for x in xs:\n    <b>print</b>(x)</pre>"
        let quiz = try XCTUnwrap(try AnkiText.map(AnkiText.read(Data("#html:true\nquiz\t\"\(ruled)\"\n".utf8))).cards.first)
        XCTAssertEqual(quiz.meaning, try AnkiText.clean(ruled, html: true))
        XCTAssertNil(quiz.example)
    }
}
