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

    // The size of the tile of a theme in the settings, which shows a corner of its picture.
    static let tileWidth: CGFloat = 42
    static let tileHeight: CGFloat = 66

    // The file of a theme in the app bundle; nil where the bundle lacks it.
    static func url(_ theme: WinterTheme) -> URL? {
        Bundle.main.url(forResource: theme.rawValue, withExtension: "webp", subdirectory: "winter")
    }

    // Decoded once: the card is drawn again at every word and at every change of the screen.
    private static let cache = NSCache<NSString, UIImage>()

    // The decoded picture, from the cache: what the frosted glass draws once more under the card.
    static func image(_ theme: WinterTheme, preview: Bool) -> UIImage? {
        let key = "\(theme.rawValue)\(preview ? "#preview" : "")" as NSString
        if let hit = cache.object(forKey: key) { return hit }
        guard let url = url(theme) else { return nil }
        let image = preview ? thumbnail(url, theme) : UIImage(contentsOfFile: url.path)
        if let image { cache.setObject(image, forKey: key) }
        return image
    }

    // The picture of a tile: the corner of the picture it shows, decoded large enough that the
    // corner is still sharp on the tile.
    private static func thumbnail(_ url: URL, _ theme: WinterTheme) -> UIImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceThumbnailMaxPixelSize: 600,
        ]
        guard let source = CGImageSourceCreateWithURL(url as CFURL, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: tileCorner(image, theme))
    }

    // The corner of the picture a tile shows, in the proportions of the tile: tileShare of its
    // width at the right, at the top or, for a theme of the bottom, at the bottom.
    private static func tileCorner(_ image: CGImage, _ theme: WinterTheme) -> CGImage {
        let w = Int((Double(image.width) * WinterTheme.tileShare).rounded(.down))
        let h = min(image.height, Int((CGFloat(w) * tileHeight / tileWidth).rounded(.down)))
        let rect = CGRect(x: image.width - w, y: theme.tileBottom ? image.height - h : 0, width: w, height: h)
        return image.cropping(to: rect) ?? image
    }
}

// Where the picture of the screen lies, so that a surface can draw the part of it behind itself:
// the frame of the picture in the coordinate space "winterScreen", and the blur radius in points
// (Glass.radius of the setting "Матовость стекла"). Nil outside a screen with a winter picture.
struct WinterBackdrop: Equatable {
    var theme: WinterTheme
    var frame: CGRect
    var radius: CGFloat
    // "Затемнение карточки" (Glass.dimmed): how dark the tint of the surfaces is.
    var dim: Int = Glass.defaultDim

    static let space = "winterScreen"
}

private struct WinterBackdropKey: EnvironmentKey {
    static let defaultValue: WinterBackdrop? = nil
}

extension EnvironmentValues {
    var winterBackdrop: WinterBackdrop? {
        get { self[WinterBackdropKey.self] }
        set { self[WinterBackdropKey.self] = newValue }
    }
}

// The picture of the screen once more, blurred, in the shape of a surface. It is laid out as the
// picture of the screen is (scaledToFill in the frame of the backdrop) and moved so that the part
// behind the surface shows, so the surface looks as if frosted. The image is the cached one.
// Only a margin of two radii round the surface is drawn and blurred, not the whole screen.
private struct GlassLayer<S: Shape>: View {
    let shape: S
    @Environment(\.winterBackdrop) private var backdrop

    var body: some View {
        if let b = backdrop, b.radius > 0, let image = WinterArtwork.image(b.theme, preview: false) {
            GeometryReader { g in
                let mine = g.frame(in: .named(WinterBackdrop.space))
                let margin = b.radius * 2
                Color.clear.frame(width: g.size.width + 2 * margin, height: g.size.height + 2 * margin)
                    .overlay(alignment: .topLeading) {
                        Image(uiImage: image).resizable().scaledToFill()
                            .frame(width: b.frame.width, height: b.frame.height)
                            .clipped()
                            .offset(x: b.frame.minX - mine.minX + margin, y: b.frame.minY - mine.minY + margin)
                    }
                    .clipped()
                    // opaque: the edge of the picture is not faded into the picture under it.
                    .blur(radius: b.radius, opaque: true)
                    .frame(width: g.size.width, height: g.size.height)
                    .clipShape(shape)
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }
}

// The card and the pills of the winter themes: the blurred picture, a dark veil, and the tint
// gradient over them. The veil keeps the text at least as readable as the system material did,
// also with no blur at all. The opacity of the veil and of every stop of the gradient follows the
// setting "Затемнение карточки" (Glass.dimmed), which leaves them as they are at its default.
private struct WinterSurface<S: Shape>: View {
    let shape: S
    // The colour and the opacity of each stop of the tint.
    let stops: [(UInt32, Double)]
    @Environment(\.winterBackdrop) private var backdrop

    var body: some View {
        let dim = backdrop?.dim ?? Glass.defaultDim
        let colors = stops.map { Color(hex: $0.0).opacity(Glass.dimmed($0.1, dim)) }
        shape.fill(Color(hex: 0x061122).opacity(Glass.dimmed(0.2, dim)))
            .background { GlassLayer(shape: shape) }
            .overlay(shape.fill(LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing)))
            .overlay(shape.stroke(Color(hex: 0x96CFF6).opacity(0.25)))
    }
}

extension Palette {
    @ViewBuilder func surface<S: Shape>(_ shape: S, large: Bool = false, next: Bool = false, normal: Color? = nil) -> some View {
        if winter {
            let stops: [(UInt32, Double)] = next ? [(0x2876AC, 0.80), (0x174776, 0.90)] :
                large ? [(0x122C44, 0.68), (0x09192C, 0.88), (0x0D2237, 0.84)] :
                [(0x14304B, 0.75), (0x0B1B2E, 0.86)]
            WinterSurface(shape: shape, stops: stops)
        } else {
            shape.fill(normal ?? card)
        }
    }
}
