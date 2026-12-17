import Foundation

// The seasons and the icon of each. The counterpart of web/js/season.js and data/Season.kt of Android; the dates are
// checked against tests/seasons.json on all three.
public enum Season: String, CaseIterable, Sendable {
    case none = ""
    case snow
    case garland

    // The season of a day: none, snow from 1 December to the end of February, the garland on
    // top of the snow from 15 December to 15 January, both days counted. Spring, summer and
    // autumn come here later, under the same setting.
    public static func of(year: Int, month: Int, day: Int) -> Season {
        if (month == 12 && day >= 15) || (month == 1 && day <= 15) { return .garland }
        if month == 12 || month <= 2 { return .snow }
        return .none
    }

    // The season of a moment, by the calendar of the phone.
    public static func of(_ date: Date, calendar: Calendar = .current) -> Season {
        let d = calendar.dateComponents([.year, .month, .day], from: date)
        return of(year: d.year!, month: d.month!, day: d.day!)
    }

    // The day of the phone, as the theme a phone that never picked one takes it
    // (Prefs.currentThemeMode). The app gives its own (SeasonDay.today), which the UI tests set;
    // the unit tests set the day they need.
    public static var today: () -> Date = { Date() }

    // The season shown: none with «Сезонное оформление» off.
    public static func current(_ prefs: Prefs, on date: Date, calendar: Calendar = .current) -> Season {
        prefs.seasonal ? of(date, calendar: calendar) : .none
    }

    // The alternate icon of the season, by its name in the asset catalogue; nil for the usual one.
    public var iconName: String? {
        switch self {
        case .none: nil
        case .snow: "AppIconSnow"
        case .garland: "AppIconGarland"
        }
    }

    // The icon to set when the phone shows `shown` (UIApplication.alternateIconName): nil when it
    // is the one of the season already, else the name to set, "" standing for the usual icon.
    public func iconChange(from shown: String?) -> String? {
        shown == iconName ? nil : (iconName ?? "")
    }

    // A day given as "YYYY-MM-DD", as UI tests give it, at noon of the phone's calendar.
    public static func day(_ text: String, calendar: Calendar = .current) -> Date? {
        let p = text.split(separator: "-").compactMap { Int($0) }
        guard p.count == 3 else { return nil }
        return calendar.date(from: DateComponents(year: p[0], month: p[1], day: p[2], hour: 12))
    }
}
