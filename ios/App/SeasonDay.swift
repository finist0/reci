import ReciCore
import SwiftUI
import UIKit

// The day of the season (ReciCore Season.swift) and the icon it puts up.
enum SeasonDay {
    // UI tests run on a summer day, whatever the day: none meets the winter unless it asks for a
    // day with "-uitest-today YYYY-MM-DD".
    static var today: Date {
        let args = ProcessInfo.processInfo.arguments
        if let i = args.firstIndex(of: "-uitest-today"), i + 1 < args.count, let d = Season.day(args[i + 1]) { return d }
        if args.contains(where: { $0.hasPrefix("-uitest") }) { return Season.day("2026-07-01")! }
        return Date()
    }

    // The UI tests leave the icon as it is, as its alert would stand over the screen, unless one
    // asks for the switch with "-uitest-icon".
    static var switchesIcon: Bool {
        let args = ProcessInfo.processInfo.arguments
        return !args.contains(where: { $0.hasPrefix("-uitest") }) || args.contains("-uitest-icon")
    }

    // The alternate icons of the built app, as its Info.plist lists them: what the UI tests check
    // the build against.
    static var alternateIcons: [String] {
        let icons = Bundle.main.object(forInfoDictionaryKey: "CFBundleIcons") as? [String: Any]
        let names = (icons?["CFBundleAlternateIcons"] as? [String: Any])?.keys
        return names.map { $0.sorted() } ?? []
    }

    @MainActor private static var switching = false

    // Puts up the icon of the season, if the phone shows another. The system says so in an alert
    // of its own; an icon it refused is asked for again the next time the app comes up.
    @MainActor static func showIcon(_ season: Season) {
        let app = UIApplication.shared
        guard switchesIcon, app.supportsAlternateIcons, !switching,
              let change = season.iconChange(from: app.alternateIconName) else { return }
        switching = true
        app.setAlternateIconName(change.isEmpty ? nil : change) { _ in
            Task { @MainActor in switching = false }
        }
    }
}

// For the UI tests only: the alternate icons of the build, for them to check against the names the
// app asks for.
struct SeasonIcons: View {
    var body: some View {
        if ProcessInfo.processInfo.arguments.contains(where: { $0.hasPrefix("-uitest") }) {
            Color.clear.frame(width: 1, height: 1)
                .accessibilityElement()
                .accessibilityLabel(SeasonDay.alternateIcons.joined(separator: ","))
                .accessibilityIdentifier("season.icons")
        }
    }
}
