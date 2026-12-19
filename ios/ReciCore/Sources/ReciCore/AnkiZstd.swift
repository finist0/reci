import Foundation
import CAnki

enum AnkiZstd {
    static func decode(_ data: Data, limit: Int) throws -> Data {
        var pointer: UnsafeMutablePointer<UInt8>?
        var size = 0
        let result = data.withUnsafeBytes { (p: UnsafeRawBufferPointer) in
            anki_zstd(p.bindMemory(to: UInt8.self).baseAddress, p.count, limit, &pointer, &size)
        }
        guard result == 1, let pointer else { throw AnkiError(result < 0 ? "limit" : "invalidCollection") }
        return Data(bytesNoCopy: pointer, count: size, deallocator: .free)
    }
}
