import Foundation
import XCTest
@testable import ReciCore

final class AnkiZstdTests: XCTestCase {
    func testBoundedFrames() throws {
        struct Frame: Decodable {
            var file: String
            var input: String?, sha256: String?, error: String?
        }
        let root = Fixtures.root.appendingPathComponent("tests/anki/zstd")
        func fixture(_ name: String) throws -> Data { try Data(contentsOf: root.appendingPathComponent(name)) }
        let frames = try JSONDecoder().decode([Frame].self, from: fixture("expected.json"))
        for frame in frames {
            let data = try fixture(frame.file)
            if let error = frame.error {
                XCTAssertThrowsError(try AnkiZstd.decode(data, limit: 128 * 1024 * 1024)) {
                    XCTAssertEqual(($0 as? AnkiError)?.code, error, frame.file)
                }
            } else {
                let decoded = try AnkiZstd.decode(data, limit: 128 * 1024 * 1024)
                XCTAssertEqual(decoded, try fixture(XCTUnwrap(frame.input)), frame.file)
                XCTAssertEqual(SHA256.hex(decoded), frame.sha256, frame.file)
            }
        }
    }
}
