import ImageIO
import ReciCore
import SwiftUI
import UIKit

struct WinterArtwork: View {
    let theme: WinterTheme
    var preview = false

    var body: some View {
        if let path = Bundle.main.url(forResource: theme.rawValue, withExtension: "png", subdirectory: "winter") {
            let image = preview ? Self.thumbnail(path) : UIImage(contentsOfFile: path.path)
            if let image {
                Image(uiImage: image).resizable().accessibilityHidden(true).allowsHitTesting(false)
            }
        }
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
    @ViewBuilder func surface<S: Shape>(_ shape: S, large: Bool = false, next: Bool = false, normal: Color? = nil) -> some View {
        if winter {
            let colors = next ? [Color(hex: 0x2876AC).opacity(0.80), Color(hex: 0x174776).opacity(0.90)] :
                large ? [Color(hex: 0x122C44).opacity(0.68), Color(hex: 0x09192C).opacity(0.88), Color(hex: 0x0D2237).opacity(0.84)] :
                [Color(hex: 0x14304B).opacity(0.75), Color(hex: 0x0B1B2E).opacity(0.86)]
            shape.fill(LinearGradient(colors: colors, startPoint: .topLeading, endPoint: .bottomTrailing))
                .overlay(shape.stroke(Color(hex: 0x96CFF6).opacity(0.25)))
        } else {
            shape.fill(normal ?? card)
        }
    }
}
