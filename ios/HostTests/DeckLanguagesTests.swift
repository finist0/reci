import Foundation
import ReciCore
import XCTest
@testable import Reci

// The menus of languages with the names of this system, as DeckLanguagesTest.kt checks them on Android.
final class DeckLanguagesTests: XCTestCase {
    private let ru = Locale(identifier:"ru_RU")

    func testThoseMetMostAndOfOnesOwnDecksComeFirstAndNoneTwice() {
        let all = DeckLanguages(own:["sr","sr-Latn","iw","x-klingon"],locale:ru,whole:true).tags
        let first = DeckLanguages.common + ["sr-Latn","iw","x-klingon"]
        XCTAssertEqual(Array(all.prefix(first.count)),first)
        XCTAssertEqual(Set(all.map(DeckImporter.languageIdentity)).count,all.count)
        XCTAssertTrue(all.count > 100 && all.contains("pl") && all.contains("uk"),"many more by name")
        XCTAssertEqual(DeckLanguages(own:["pl"],locale:ru,whole:false).tags,DeckLanguages.common + ["pl"])
    }

    // Dutch before Hungarian, but венгерский before нидерландский.
    func testTheOthersGoByTheirNamesInTheLanguageOfTheInterface() {
        func order(_ id: String) -> [String] {
            DeckLanguages(own:[],locale:Locale(identifier:id),whole:true).tags.filter { $0 == "nl" || $0 == "hu" }
        }
        XCTAssertEqual(order("en_US"),["nl","hu"])
        XCTAssertEqual(order("ru_RU"),["hu","nl"])
    }

    func testARareLanguageHasANameAndIsFound() {
        let languages = DeckLanguages(own:[],locale:ru,whole:true), tags = languages.entries("",other:true).tags
        for (text,tag) in ["Чечен":"ce","башкир":"ba","церковнослав":"cu","древнегреч":"grc","ελλην":"el"] {
            XCTAssertEqual(languages.find(text,in:tags).first.map { tags[$0] },tag,text)
        }
        XCTAssertEqual(tags.last,DeckLanguages.other)
    }

    func testTheLanguageOfADeckStandsInItsPlaceHoweverItIsSpelt() {
        let languages = DeckLanguages(own:["he"],locale:ru,whole:true)
        let old = languages.entries("iw",other:false)
        XCTAssertEqual(old.at.map { old.tags[$0] },"iw")
        XCTAssertFalse(old.tags.contains("he"))
        XCTAssertEqual(old.tags.count,languages.tags.count)
        let own = languages.entries("x-klingon",other:false)
        XCTAssertEqual(own.at,0)
        XCTAssertEqual(own.tags.count,languages.tags.count + 1)
        XCTAssertNil(languages.entries("",other:true).at)
        let other = languages.entries(DeckLanguages.other,other:true)
        XCTAssertEqual(other.at,other.tags.count - 1)
    }
}
