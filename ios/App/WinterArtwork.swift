import CoreImage
import CoreImage.CIFilterBuiltins
import ImageIO
import ReciCore
import SwiftUI
import UIKit

struct WinterArtwork: View {
    let theme: WinterTheme
    // The picture of half the size, for a screen in small.
    var small = false
    var cardBackground = false

    // UI tests look for the picture of the card as an element of its own.
    private static let exposed = ProcessInfo.processInfo.arguments.contains { $0.hasPrefix("-uitest") }

    var body: some View {
        if let image = Self.image(theme, small: small) {
            // The picture fills the space and keeps its proportions; what does not fit is cut off.
            Color.clear.overlay {
                Image(uiImage: image).resizable().scaledToFill()
                    .accessibilityIdentifier("winterArtwork")
                    .accessibilityHidden(!cardBackground || !Self.exposed)
            }
            .clipped().allowsHitTesting(false)
        }
    }

    // The file of a theme in the app bundle; nil where the bundle lacks it.
    nonisolated private static func url(_ theme: WinterTheme) -> URL? {
        Bundle.main.url(forResource: theme.rawValue, withExtension: "webp", subdirectory: "winter")
    }

    // Decoded once: the card is drawn again at every word and at every change of the screen.
    private static let cache = NSCache<NSString, UIImage>()
    // All the small screens stand side by side: at full size their pictures would take four times the
    // memory. They are kept while the page of the themes is open.
    private static let smallCache = NSCache<NSString, UIImage>()

    // The decoded picture, from the cache: what the frosted glass draws once more under the card.
    static func image(_ theme: WinterTheme, small: Bool) -> UIImage? {
        let kept = small ? smallCache : cache, key = theme.rawValue as NSString
        if let hit = kept.object(forKey: key) { return hit }
        let image = small ? half(theme) : url(theme).flatMap { UIImage(contentsOfFile: $0.path) }
        if let image { kept.setObject(image, forKey: key) }
        return image
    }

    // Reads the picture of a small screen ahead, off the main thread. True once it is there.
    static func loadSmall(_ theme: WinterTheme) async -> Bool {
        let key = theme.rawValue as NSString
        if smallCache.object(forKey: key) != nil { return true }
        guard let image = await Reader.shared.half(theme), !Task.isCancelled else { return false }
        smallCache.setObject(image, forKey: key)
        return true
    }

    static func forgetSmall() { smallCache.removeAllObjects() }

    // One picture at a time: each is decoded at its full size first.
    private actor Reader {
        static let shared = Reader()
        func half(_ theme: WinterTheme) -> UIImage? { Task.isCancelled ? nil : WinterArtwork.half(theme) }
    }

    nonisolated private static func half(_ theme: WinterTheme) -> UIImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceThumbnailMaxPixelSize: 1170,
        ]
        guard let url = url(theme), let source = CGImageSourceCreateWithURL(url as CFURL, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary) else { return nil }
        return UIImage(cgImage: image)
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
    // A screen in small, whose picture is of half the size.
    var small = false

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

// The picture of a theme blurred once for every surface that shows it: by the radius of the blur
// on the screen in pixels of the picture, as the backdrop lays the picture out. Made off the main
// thread on the first ask and kept; asks while it is made wait for that one.
@MainActor
enum GlassCopy {
    // A copy for each step of the slider as it is dragged: a few are kept, a weak blur being a copy
    // as large as the picture.
    private static let cache: NSCache<NSString, UIImage> = {
        let c = NSCache<NSString, UIImage>()
        c.countLimit = 6
        return c
    }()
    // The copies of the small screens, kept while the page of the themes is open.
    private static let smallCache = NSCache<NSString, UIImage>()
    private static var making: [String: Task<UIImage?, Never>] = [:]
    nonisolated(unsafe) private static let context = CIContext()

    // UI tests: "-uitest-glass-evict" empties the cache as the app goes to the background. Memory
    // pressure empties it for sure and NSCache is reported to do so in the background by itself,
    // but a simulator need not: a test of what the surfaces show then cannot wait for it.
    static func evictInBackgroundForUITest() {
        #if DEBUG
        guard ProcessInfo.processInfo.arguments.contains("-uitest-glass-evict") else { return }
        NotificationCenter.default.addObserver(forName: UIScene.didEnterBackgroundNotification, object: nil, queue: .main) { _ in
            MainActor.assumeIsolated { GlassCopy.cache.removeAllObjects() }
        }
        #endif
    }

    // The radius in pixels of the picture for a blur of radius points over the frame of the backdrop
    // (scaledToFill), rounded: a step of a pixel is not seen. Nil before the backdrop has a frame:
    // the screen is laid out with no size first, and the radius would be infinite.
    static func pixels(_ b: WinterBackdrop, _ image: UIImage) -> Int? {
        let scale = max(b.frame.width / image.size.width, b.frame.height / image.size.height)
        guard scale > 0, scale.isFinite else { return nil }
        let r = (b.radius / scale).rounded()
        return r.isFinite ? max(1, Int(min(r, 10_000))) : nil
    }

    // The copy if it is made already: a surface that appears draws it at once, with no frame of
    // the tint alone.
    static func cached(_ b: WinterBackdrop, pixels: Int) -> UIImage? {
        kept(b).object(forKey: key(b, pixels) as NSString)
    }

    private static func kept(_ b: WinterBackdrop) -> NSCache<NSString, UIImage> { b.small ? smallCache : cache }
    private static func key(_ b: WinterBackdrop, _ pixels: Int) -> String { "\(b.theme.rawValue)#\(pixels)\(b.small ? "#small" : "")" }

    static func forgetSmall() { smallCache.removeAllObjects() }

    static func image(_ b: WinterBackdrop, pixels: Int) async -> UIImage? {
        let id = key(b, pixels)
        if let hit = cached(b, pixels: pixels) { return hit }
        if let task = making[id] { return await task.value }
        guard let picture = WinterArtwork.image(b.theme, small: b.small) else { return nil }
        let task = Task.detached(priority: .userInitiated) { blur(picture, sigma: CGFloat(pixels)) }
        making[id] = task
        let made = await task.value
        making[id] = nil
        if let made { kept(b).setObject(made, forKey: id as NSString) }
        return made
    }

    // A blurred picture keeps no detail: it is made on a copy smaller by as much as leaves the
    // radius at a few pixels there, so a strong blur costs no more than a weak one.
    nonisolated private static func blur(_ picture: UIImage, sigma: CGFloat) -> UIImage? {
        guard let cg = picture.cgImage else { return nil }
        let shrink = max(1, sigma / 4)
        var input = CIImage(cgImage: cg)
        if shrink > 1 { input = input.transformed(by: CGAffineTransform(scaleX: 1 / shrink, y: 1 / shrink)) }
        let extent = input.extent
        let filter = CIFilter.gaussianBlur()
        // Clamped: the edge of the picture is not faded into nothing.
        filter.inputImage = input.clampedToExtent()
        filter.radius = Float(sigma / shrink)
        guard let out = filter.outputImage?.cropped(to: extent), let made = context.createCGImage(out, from: extent) else { return nil }
        return UIImage(cgImage: made)
    }
}

// The picture of the screen once more, blurred, in the shape of a surface. It is laid out as the
// picture of the screen is (scaledToFill in the frame of the backdrop) and moved so that the part
// behind the surface shows, so the surface looks as if frosted. All the surfaces draw the same
// copy of the picture, blurred once (GlassCopy), not each a blur of its own; until it is made,
// the surface is the tint alone.
private struct GlassLayer<S: Shape>: View {
    let shape: S
    @Environment(\.winterBackdrop) private var backdrop
    // The copy last made or found made, and of which theme: while the copy of a new step of the
    // slider is made, the surface keeps the one before, and it keeps its own once the cache lets
    // the copy go, in the background or under memory pressure.
    @State private var copy: (theme: WinterTheme, image: UIImage)?

    var body: some View {
        if let b = backdrop, b.radius > 0, let picture = WinterArtwork.image(b.theme, small: b.small),
           let pixels = GlassCopy.pixels(b, picture) {
            let shown = GlassCopy.cached(b, pixels: pixels) ?? copy.flatMap { $0.theme == b.theme ? $0.image : nil }
            GeometryReader { g in
                let mine = g.frame(in: .named(WinterBackdrop.space))
                if let shown {
                    Color.clear.frame(width: g.size.width, height: g.size.height)
                        .overlay(alignment: .topLeading) {
                            Image(uiImage: shown).resizable().scaledToFill()
                                .frame(width: b.frame.width, height: b.frame.height)
                                .clipped()
                                .offset(x: b.frame.minX - mine.minX, y: b.frame.minY - mine.minY)
                        }
                        .clipShape(shape)
                }
            }
            .task(id: "\(b.theme.rawValue)#\(pixels)") {
                if let hit = GlassCopy.cached(b, pixels: pixels) {
                    copy = (b.theme, hit)
                    return
                }
                // A drag of the slider asks for a copy at every step: only the step it rests on
                // is made, the others being left before their blur starts.
                try? await Task.sleep(for: .milliseconds(80))
                if Task.isCancelled { return }
                // A step left while its copy was made keeps the copy of the step it went to.
                if let made = await GlassCopy.image(b, pixels: pixels), !Task.isCancelled { copy = (b.theme, made) }
            }
            .allowsHitTesting(false)
            .accessibilityHidden(true)
        }
    }
}

// The card and the pills of the winter themes: the blurred picture and the tint gradient over it,
// as on Android and the web. The opacity of every stop of the gradient follows the setting
// "Затемнение карточки" (Glass.dimmed).
private struct WinterSurface<S: Shape>: View {
    let shape: S
    // The colour and the opacity of each stop of the tint.
    let stops: [(UInt32, Double)]
    @Environment(\.winterBackdrop) private var backdrop

    var body: some View {
        let dim = backdrop?.dim ?? Glass.defaultDim
        let colors = stops.map { Color(hex: $0.0).opacity(Glass.dimmed($0.1, dim)) }
        shape.fill(LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing))
            .background { GlassLayer(shape: shape) }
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
