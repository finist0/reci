import ImageIO
import ReciCore
import SwiftUI
import UIKit

struct WinterArtwork: View {
    let theme: WinterTheme
    var preview = false

    // UI tests look for the picture of the card as an element of its own.
    private static let exposed = ProcessInfo.processInfo.arguments.contains { $0.hasPrefix("-uitest") }

    var body: some View {
        if let image = Self.image(theme, preview: preview) {
            // The picture fills the space and keeps its proportions; what does not fit is cut off.
            Color.clear.overlay {
                Image(uiImage: image).resizable().scaledToFill()
                    .accessibilityHidden(preview || !Self.exposed)
                    .accessibilityIdentifier(preview ? "winterPreview" : "winterArtwork")
            }
            .clipped().allowsHitTesting(false)
        }
    }

    // The file of a theme in the app bundle; nil where the bundle lacks it.
    static func url(_ theme: WinterTheme) -> URL? {
        Bundle.main.url(forResource: theme.rawValue, withExtension: "webp", subdirectory: "winter")
    }

    // Decoded once: the card is drawn again at every word and at every change of the screen.
    private static let cache = NSCache<NSString, UIImage>()

    private static func image(_ theme: WinterTheme, preview: Bool) -> UIImage? {
        let key = "\(theme.rawValue)\(preview ? "#preview" : "")" as NSString
        if let hit = cache.object(forKey: key) { return hit }
        guard let url = url(theme) else { return nil }
        let image = preview ? thumbnail(url) : UIImage(contentsOfFile: url.path)
        if let image { cache.setObject(image, forKey: key) }
        return image
    }

    private static func thumbnail(_ url: URL) -> UIImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceThumbnailMaxPixelSize: 216,
        ]
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
    }
}

extension Palette {
    // Frosted glass: the picture blurred under the card and the pills. The system material blurs
    // what lies behind the view, the artwork of the screen, and the gradient over it is the tint.
    // The strength of the blur is the thickness of the material: the one place to change it.
    private static var glass: Material { .ultraThinMaterial }

    @ViewBuilder func surface<S: Shape>(_ shape: S, large: Bool = false, next: Bool = false, normal: Color? = nil) -> some View {
        if winter {
            let colors = next ? [Color(hex: 0x2876AC).opacity(0.80), Color(hex: 0x174776).opacity(0.90)] :
                large ? [Color(hex: 0x122C44).opacity(0.68), Color(hex: 0x09192C).opacity(0.88), Color(hex: 0x0D2237).opacity(0.84)] :
                [Color(hex: 0x14304B).opacity(0.75), Color(hex: 0x0B1B2E).opacity(0.86)]
            shape.fill(Self.glass).environment(\.colorScheme, .dark)
                .overlay(shape.fill(LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing)))
                .overlay(shape.stroke(Color(hex: 0x96CFF6).opacity(0.25)))
        } else {
            shape.fill(normal ?? card)
        }
    }
}
