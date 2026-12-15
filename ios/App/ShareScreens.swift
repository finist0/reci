import ReciCore
import SwiftUI

// Plain symbols, not the stores' logos.
private let shareIcons = ["play": "candybarphone", "appstore": "iphone", "apk": "arrow.down.circle", "web": "globe"]

// The round share icon at the right end of the header, like the one of the way back.
private struct ShareIcon: View {
    @EnvironmentObject var model: AppModel

    var body: some View {
        Image(systemName: "square.and.arrow.up").font(.ui(18, .semibold)).foregroundStyle(model.palette.text)
            .frame(width: 44, height: 44).background(Circle().fill(model.palette.card))
    }
}

// Settings → Помочь автору → Поделиться с другом: four tiles, one for each place to get the app,
// each opening its link as a QR code for a friend nearby (ui/ShareApp.kt on Android). The share
// icon in the corner sends the text with all the links, as the row did before the tiles.
struct ShareAppScreen: View {
    @EnvironmentObject var model: AppModel
    @EnvironmentObject var router: Router

    var body: some View {
        VStack(spacing: 0) {
            Header(title: t("Поделиться приложением"), wrap: true, trailing: AnyView(shareAll))
            ScrollView {
                VStack(spacing: 16) {
                    Text(t("Покажите QR-код другу: камера его телефона откроет ссылку."))
                        .font(.ui(15)).foregroundStyle(model.palette.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(.horizontal, 12)
                    grid
                }
                .frame(maxWidth: 520)
                .padding(.horizontal, 14).padding(.top, 8).padding(.bottom, 24)
                .frame(maxWidth: .infinity)
            }
        }
        .background(model.palette.bg.ignoresSafeArea())
    }

    private var shareAll: some View {
        ShareLink(item: ShareApp.text(model.deck)) { ShareIcon() }
            .simultaneousGesture(TapGesture().onEnded { model.telemetry.count("opened", "share") })
            .accessibilityLabel(t("Поделиться"))
            .accessibilityIdentifier("shareAll")
    }

    // Google Play top left, App Store top right, the APK bottom left, the web app bottom right.
    private var grid: some View {
        let targets = ShareApp.targets
        return Grid(horizontalSpacing: 12, verticalSpacing: 12) {
            GridRow {
                tile(targets[0])
                tile(targets[1])
            }
            GridRow {
                tile(targets[2])
                tile(targets[3])
            }
        }
    }

    private func tile(_ x: ShareApp.Target) -> some View {
        Button { router.go(.shareQr(x.id)) } label: { ShareTile(target: x) }
            .buttonStyle(.plain)
            .accessibilityIdentifier("share:\(x.id)")
    }
}

private struct ShareTile: View {
    @EnvironmentObject var model: AppModel
    let target: ShareApp.Target

    var body: some View {
        let p = model.palette
        VStack(spacing: 2) {
            Image(systemName: shareIcons[target.id] ?? "link").font(.system(size: 34 * uiScale)).foregroundStyle(p.accent)
                .frame(height: 44 * uiScale).padding(.bottom, 8)
                .accessibilityHidden(true)
            Text(target.title).font(.ui(17, .semibold)).foregroundStyle(p.text)
            Text(target.summary).font(.ui(13)).foregroundStyle(p.secondary)
        }
        .multilineTextAlignment(.center)
        .padding(.horizontal, 10).padding(.vertical, 18)
        .frame(maxWidth: .infinity, minHeight: 140, maxHeight: .infinity)
        .background(RoundedRectangle(cornerRadius: 20).fill(p.card))
        .contentShape(RoundedRectangle(cornerRadius: 20))
    }
}

// The link of one tile as a QR code, the link itself and what it opens under it, and the share
// icon in the corner for the link alone.
struct ShareQrScreen: View {
    @EnvironmentObject var model: AppModel
    let id: String

    var body: some View {
        // A route of a tile there is no more shows the first one.
        let target = ShareApp.target(id) ?? ShareApp.targets[0]
        VStack(spacing: 0) {
            Header(title: target.title, wrap: true, trailing: AnyView(shareLink(target.url)))
            // As large as the screen allows, also on a phone turned sideways or an iPad, with room
            // for the lines under it.
            GeometryReader { geo in
                let side = max(160, min(geo.size.width - 48, geo.size.height - 140, 420 * uiScale))
                ScrollView {
                    QrPage(target: target, side: side)
                }
            }
        }
        .background(model.palette.bg.ignoresSafeArea())
    }

    private func shareLink(_ url: String) -> some View {
        ShareLink(item: URL(string: url)!) { ShareIcon() }
            .simultaneousGesture(TapGesture().onEnded { model.telemetry.count("opened", "share") })
            .accessibilityLabel(t("Поделиться"))
            .accessibilityIdentifier("shareLink")
    }
}

private struct QrPage: View {
    @EnvironmentObject var model: AppModel
    let target: ShareApp.Target
    let side: CGFloat

    var body: some View {
        VStack(spacing: 0) {
            QrCodeView(text: target.url, side: side)
            Text(target.url).font(.ui(14)).foregroundStyle(model.palette.text)
                .textSelection(.enabled)
                .padding(.top, 16)
                .accessibilityIdentifier("shareUrl")
            Text(target.about).font(.ui(15)).foregroundStyle(model.palette.secondary)
                .padding(.top, 8)
                .accessibilityIdentifier("shareAbout")
        }
        .multilineTextAlignment(.center)
        .padding(.horizontal, 24).padding(.vertical, 12)
        .frame(maxWidth: .infinity)
    }
}

// CoreImage's code at level M (ReciCore's Qr), black on white with the quiet zone of four
// modules around, in a dark theme too: that is what scanners read. One pixel a module, scaled up
// without smoothing to a whole number of screen pixels a module, so the edges stay sharp.
struct QrCodeView: View {
    @Environment(\.displayScale) private var displayScale
    let text: String
    let side: CGFloat
    private let image: CGImage?

    init(text: String, side: CGFloat) {
        self.text = text
        self.side = side
        image = Qr.matrix(text).flatMap { Qr.image($0) }
    }

    var body: some View {
        let n = CGFloat(image?.width ?? 1)
        let shown = max(n, (side * displayScale / n).rounded(.down) * n) / displayScale
        ZStack {
            if let image {
                Image(decorative: image, scale: 1).resizable().interpolation(.none)
            }
        }
        .frame(width: shown, height: shown)
        .background(Color.white)
        .clipShape(RoundedRectangle(cornerRadius: 12))
        .accessibilityElement()
        .accessibilityLabel(t("QR-код: %s", text))
        .accessibilityAddTraits(.isImage)
        .accessibilityIdentifier("qr")
    }
}
