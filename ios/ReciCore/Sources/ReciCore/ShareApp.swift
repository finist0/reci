import Foundation
#if canImport(CoreImage)
import CoreGraphics
import CoreImage
#endif

// Where a friend gets the app, for "Поделиться приложением" (data/ShareApp.kt on Android): the
// tiles in the order of their grid, row by row. tests/share-app.json holds the same links, which
// the Android app and the web version keep too.
public enum ShareApp {
    // about: what the link opens, under its QR code.
    public struct Target: Identifiable, Hashable {
        public let id: String
        public let title: String
        public let summary: String
        public let about: String
        public let url: String
    }

    // Production, which anyone can open: a link to the testing track would not work for a friend.
    public static let play = "https://play.google.com/store/apps/details?id=org.kostja.reci"
    public static let appStore = "https://apps.apple.com/app/id6831608708"
    // Each GitHub release carries the APK under this name, so the link always gets the latest one.
    public static let apk = "https://github.com/finist0/reci/releases/latest/download/reci-release.apk"
    public static let web = "https://finist0.github.io/reci/web/"

    public static var targets: [Target] {
        [
            Target(id: "play", title: "Google Play", summary: "Android", about: t("Страница приложения в Google Play, для Android"), url: play),
            Target(id: "appstore", title: "App Store", summary: t("iPhone и iPad"), about: t("Страница приложения в App Store, для iPhone и iPad"), url: appStore),
            Target(id: "apk", title: t("APK-файл"), summary: t("Android без Google Play"), about: t("Файл для установки на Android без Google Play"), url: apk),
            Target(id: "web", title: t("Веб-версия"), summary: t("В браузере"), about: t("Приложение в браузере, на телефоне или компьютере"), url: web),
        ]
    }

    public static func target(_ id: String) -> Target? { targets.first { $0.id == id } }

    // The text with all the links, for the share icon over the tiles.
    public static func text(_ deck: Deck) -> String {
        deck.shareText + "\nAndroid: \(play)\niPhone: \(appStore)\n" + t("Компьютер:") + " \(web)"
    }
}

#if canImport(CoreImage)
// QR codes of CoreImage's own encoder at error correction level M, as on Android and the web.
public enum Qr {
    // The white modules around the code that the standard asks for.
    public static let quiet = 4

    // The modules of the code of the text, row by row, true for dark, without the quiet zone.
    public static func matrix(_ text: String) -> [[Bool]]? {
        guard let filter = CIFilter(name: "CIQRCodeGenerator") else { return nil }
        filter.setValue(Data(text.utf8), forKey: "inputMessage")
        filter.setValue("M", forKey: "inputCorrectionLevel")
        guard let output = filter.outputImage,
              let image = CIContext(options: [.workingColorSpace: NSNull(), .outputColorSpace: NSNull()])
                  .createCGImage(output, from: output.extent),
              let pixels = gray(image)
        else { return nil }
        // The generator puts a margin of its own around the code: the code is what lies between
        // its outermost dark modules, the corners of the finder patterns.
        let w = image.width, h = image.height
        let dark = { (x: Int, y: Int) in pixels[y * w + x] < 128 }
        var top = h, left = w, bottom = -1, right = -1
        for y in 0..<h {
            for x in 0..<w where dark(x, y) {
                top = min(top, y)
                bottom = max(bottom, y)
                left = min(left, x)
                right = max(right, x)
            }
        }
        let size = right - left + 1
        guard size >= 21, bottom - top + 1 == size, (size - 17) % 4 == 0 else { return nil }
        let m = (0..<size).map { y in (0..<size).map { x in dark(left + x, top + y) } }
        // Read the right way up: the finder patterns top left, top right and bottom left.
        if finders(m) { return m }
        let flipped = Array(m.reversed())
        return finders(flipped) ? flipped : nil
    }

    // The code with the quiet zone around, `scale` pixels a module, black on white: one pixel a
    // module shown scaled up without smoothing stays sharp.
    public static func image(_ m: [[Bool]], scale: Int = 1) -> CGImage? {
        let side = (m.count + 2 * quiet) * scale
        var bytes = [UInt8](repeating: 255, count: side * side)
        for (y, row) in m.enumerated() {
            for (x, isDark) in row.enumerated() where isDark {
                for dy in 0..<scale {
                    let start = ((y + quiet) * scale + dy) * side + (x + quiet) * scale
                    for i in start..<start + scale { bytes[i] = 0 }
                }
            }
        }
        guard let provider = CGDataProvider(data: Data(bytes) as CFData) else { return nil }
        return CGImage(width: side, height: side, bitsPerComponent: 8, bitsPerPixel: 8, bytesPerRow: side,
                       space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGBitmapInfo(rawValue: CGImageAlphaInfo.none.rawValue),
                       provider: provider, decode: nil, shouldInterpolate: false, intent: .defaultIntent)
    }

    // The grey levels of the image, row by row from the top.
    private static func gray(_ image: CGImage) -> [UInt8]? {
        let w = image.width, h = image.height
        var bytes = [UInt8](repeating: 255, count: w * h)
        let drawn: Bool = bytes.withUnsafeMutableBytes { buf in
            guard let ctx = CGContext(data: buf.baseAddress, width: w, height: h, bitsPerComponent: 8, bytesPerRow: w,
                                      space: CGColorSpaceCreateDeviceGray(), bitmapInfo: CGImageAlphaInfo.none.rawValue)
            else { return false }
            ctx.interpolationQuality = .none
            ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
            return true
        }
        return drawn ? bytes : nil
    }

    // Whether the three finder patterns stand at the top left, the top right and the bottom left.
    static func finders(_ m: [[Bool]]) -> Bool {
        let n = m.count
        func finder(_ fx: Int, _ fy: Int) -> Bool {
            for dy in 0..<7 {
                for dx in 0..<7 where m[fy + dy][fx + dx] != (max(abs(dx - 3), abs(dy - 3)) != 2) {
                    return false
                }
            }
            return true
        }
        return finder(0, 0) && finder(n - 7, 0) && finder(0, n - 7) && !finder(n - 7, n - 7)
    }
}
#endif
