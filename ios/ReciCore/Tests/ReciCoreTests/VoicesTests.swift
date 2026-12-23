import Foundation
import XCTest
@testable import ReciCore

// The voice of an imported deck and what it says, against tests/speech-voices.json, which
// VoicesTest.kt and web/tests/voices.test.mjs check too.
final class VoicesTests: XCTestCase {
    private let fixture = Fixtures.json("tests/speech-voices.json") as! [String: Any]

    func testOnlyAnOnDeviceVoiceOfTheLanguageOfTheDeckIsPicked() {
        for c in fixture["pick"] as! [[String: Any]] {
            let voices = (c["voices"] as! [[Any]]).map { SystemVoice(name: $0[0] as! String, tag: $0[1] as! String, local: $0[2] as! Bool) }
            let picked = Voices.pick(c["tag"] as! String, voices)
            let why = c["why"] as! String
            if let name = c["voice"] as? String {
                XCTAssertEqual(picked?.voice.name, name, why)
                XCTAssertEqual(picked?.latin, c["latin"] as? Bool, why)
            } else {
                XCTAssertNil(picked?.voice.name, why)
            }
        }
    }

    func testOnlyTheHeadwordTextIsSaid() {
        for c in fixture["spoken"] as! [[String]] {
            XCTAssertEqual(Voices.spokenHeadword(c[0]), c[1], c[0].debugDescription)
        }
    }
}
