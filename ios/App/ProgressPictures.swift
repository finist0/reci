import ReciCore
import SwiftUI

// The pictures of «Мой прогресс»: the bars of the words learned and the days with cards, the
// counterpart of web/v223/progress-view.js. Each is one picture to VoiceOver, told in words.

// The names of days and months in the language of the interface.
@MainActor
enum DayNames {
    private static var formats: [String: DateFormatter] = [:]

    // template: the fields wanted; the language gives their order.
    static func named(_ day: Int, _ template: String, _ locale: Locale) -> String {
        let key = locale.identifier + template
        if let f = formats[key] { return f.string(from: StudyDays.date(day)) }
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = locale
        f.timeZone = TimeZone(secondsFromGMT: 0)
        f.setLocalizedDateFormatFromTemplate(template)
        formats[key] = f
        return f.string(from: StudyDays.date(day))
    }

    static func short(_ day: Int, _ template: String, _ locale: Locale) -> String {
        String(named(day, template, locale).replacingOccurrences(of: ".", with: "").prefix(3))
    }

    static func number(_ day: Int) -> Int { utc.component(.day, from: StudyDays.date(day)) }

    // The first day of the month that is `back` months before that of the day.
    static func month(_ day: Int, back: Int) -> Int {
        let first = utc.date(from: utc.dateComponents([.year, .month], from: StudyDays.date(day)))!
        return Int(utc.date(byAdding: .month, value: -back, to: first)!.timeIntervalSince1970) / 86400
    }

    private static let utc: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(secondsFromGMT: 0)!
        return c
    }()
}

// The bars of a period, the last one today or this month. A number stands over each bar where
// there is room, in the 30 days over the highest only.
struct LearnedBars: View {
    @EnvironmentObject var model: AppModel
    let counts: [Int]
    let months: Bool
    let today: Int

    private func start(_ i: Int) -> Int {
        let back = counts.count - 1 - i
        return months ? DayNames.month(today, back: back) : today - back
    }

    private func label(_ i: Int, dense: Bool) -> String {
        if months { return DayNames.short(start(i), "LLL", model.locale) }
        if !dense { return DayNames.short(start(i), "EEE", model.locale) }
        return (counts.count - 1 - i) % 7 == 0 ? "\(DayNames.number(start(i)))" : ""
    }

    private var told: String {
        var out: [String] = []
        for i in counts.indices where counts[i] > 0 {
            out.append("\(DayNames.named(start(i), months ? "LLLLy" : "dMMMM", model.locale)): \(counts[i])")
        }
        return out.isEmpty ? t("За это время слов нет") : out.joined(separator: "; ")
    }

    var body: some View {
        let dense = counts.count > 12
        let top = max(counts.max() ?? 0, 1)
        let highest = counts.lastIndex(of: top)
        HStack(alignment: .bottom, spacing: dense ? 2 : 6) {
            ForEach(counts.indices, id: \.self) { i in
                bar(i, top: top, dense: dense, numbered: counts[i] > 0 && (!dense || i == highest))
                    .frame(maxWidth: .infinity)
            }
        }
        .frame(height: 138 * uiScale, alignment: .bottom)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(told)
        .accessibilityAddTraits(.isImage)
        .accessibilityIdentifier("learnedBars")
    }

    private func bar(_ i: Int, top: Int, dense: Bool, numbered: Bool) -> some View {
        let p = model.palette
        let none = counts[i] == 0
        let height: CGFloat = none ? 1 : max(3, 102 * uiScale * CGFloat(counts[i]) / CGFloat(top))
        let radius: CGFloat = none ? 0 : 4
        return VStack(spacing: 0) {
            UnevenRoundedRectangle(topLeadingRadius: radius, topTrailingRadius: radius)
                .fill(none ? p.faint : p.known)
                .frame(maxWidth: 28 * uiScale)
                .frame(height: height)
                // Over the bar and no part of its width: a number may be wider.
                .overlay(alignment: .top) {
                    if numbered {
                        Text("\(counts[i])").font(.ui(12)).foregroundStyle(p.text).fixedSize().offset(y: -17 * uiScale)
                    }
                }
            Color.clear.frame(height: 18 * uiScale).overlay {
                Text(label(i, dense: dense)).font(.ui(11)).foregroundStyle(p.secondary).fixedSize()
            }
        }
    }
}

// Five weeks from Monday to Sunday. A day without a mark is not told as missed: nothing says so.
struct DayWeeks: View {
    @EnvironmentObject var model: AppModel
    let weeks: [StudyDays.Day]
    let today: Int

    private var told: String {
        let on = weeks.filter(\.on).map { DayNames.named($0.number, "dMMMM", model.locale) }
        return on.isEmpty ? t("За пять недель дней с карточками нет") : on.joined(separator: ", ")
    }

    var body: some View {
        let p = model.palette
        VStack(spacing: 6) {
            HStack(spacing: 0) {
                ForEach(0..<7, id: \.self) { i in
                    Text(DayNames.short(weeks[i].number, "EEE", model.locale)).font(.ui(11)).foregroundStyle(p.secondary)
                        .fixedSize().frame(maxWidth: .infinity)
                }
            }
            ForEach(0..<weeks.count / 7, id: \.self) { row in
                HStack(spacing: 0) {
                    ForEach(0..<7, id: \.self) { i in cell(weeks[row * 7 + i]).frame(maxWidth: .infinity) }
                }
            }
        }
        .frame(maxWidth: 340 * uiScale)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(told)
        .accessibilityAddTraits(.isImage)
        .accessibilityIdentifier("dayWeeks")
    }

    private func cell(_ d: StudyDays.Day) -> some View {
        let p = model.palette
        return Text("\(DayNames.number(d.number))")
            .font(.ui(13, d.on ? .semibold : .regular)).foregroundStyle(d.on ? p.markLabel : p.secondary)
            .fixedSize()
            .frame(width: 30 * uiScale, height: 30 * uiScale)
            .background(Circle().fill(d.on ? p.known : Color.clear))
            .overlay {
                if d.number == today { Circle().stroke(p.text, lineWidth: 1).padding(-2.5) }
            }
            .opacity(d.number > today ? 0.45 : 1)
    }
}
