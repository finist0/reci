import Foundation

// The mail a user can write us after a failed import, as web/v216/import-mail.js makes it.
public enum ImportMail {
    public static let address = "reci.serbian.app@gmail.com"
    // Chrome on Windows drops an external link longer than 2048 characters without a word.
    private static let limit = 2000
    private static let linkLimit = 900, nameLimit = 360, fieldLimit = 120, types = 10, fields = 20

    public struct Report {
        let name: String?, size: Int?, link: String?, step: String, error: String, app: String, system: String, facts: AnkiFacts

        public init(name: String?, size: Int?, link: String?, step: String, error: String, app: String, system: String, facts: AnkiFacts) {
            self.name = name; self.size = size; self.link = link; self.step = step; self.error = error
            self.app = app; self.system = system; self.facts = facts
        }
    }

    // What the user mends without us, or what the deck has no part in.
    private static let ordinary: Set<String> = ["busy", "staleRevision", "invalidURL", "invalidLanguage", "quota"]
    // A deck whose fields give no pair fails at the preview; at saving the same code means an empty name.
    public static func offered(_ step: String, _ error: String) -> Bool {
        error == "invalidMapping" ? step == "preview" : !ordinary.contains(error)
    }

    // The characters encodeURIComponent leaves as they are.
    private static let plain = CharacterSet(charactersIn: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_.!~*'()")
    private static func encode(_ text: String) -> String {
        text.replacingOccurrences(of: "\n", with: "\r\n").addingPercentEncoding(withAllowedCharacters: plain)!
    }
    private static func line(_ text: String) -> String {
        text.replacingOccurrences(of: "[\\u0000-\\u001f\\u007f-\\u009f\\u2028\\u2029]+", with: " ", options: .regularExpression)
    }
    // Cuts by the length after encoding, between characters.
    private static func cut(_ text: String, _ max: Int) -> String {
        var used = 0
        var out = String.UnicodeScalarView()
        for c in text.unicodeScalars {
            used += encode(String(c)).utf8.count
            if used > max { return String(out) + "…" }
            out.append(c)
        }
        return text
    }
    // A link too long for the draft loses its query; one still too long is left for the user to paste.
    private static func shownLink(_ link: String) -> String? {
        let plain = line(link).replacingOccurrences(of: "^(\\w+://)[^/?#]*@", with: "$1", options: .regularExpression)
        return [plain, String(plain.prefix { $0 != "?" && $0 != "#" })].first { encode($0).utf8.count <= linkLimit }
    }

    public static func draft(_ r: Report) -> String {
        let name = line(r.name ?? "").components(separatedBy: CharacterSet(charactersIn: "/\\")).last ?? ""
        let file = [cut(name, nameLimit), r.size.map { "\(($0 + 1023) / 1024) KB" } ?? ""].filter { !$0.isEmpty }.joined(separator: ", ")
        let link = r.link.flatMap(shownLink)
        let facts = r.facts
        var rows = [
            t("Файл: %s", file),
            link.map { t("Ссылка на колоду: %s", $0) } ?? t("Вставьте ссылку на колоду, если она есть:"),
            "",
            t("Диагностика:"),
            "step: " + r.step,
            "error: " + r.error,
            "app: " + r.app,
            "system: " + r.system,
        ]
        if let format = facts.format { rows.append("format: " + format + (facts.schema.map { ", schema \($0)" } ?? "")) }
        if let notes = facts.notes { rows.append("notes read: \(notes)") }
        if let columns = facts.columns { rows.append("columns: \(columns)") }
        if let all = facts.types {
            rows.append("note types: \(all.count)")
            for names in all.prefix(types) {
                let shown = names.prefix(fields).map { cut(line($0), fieldLimit) }.joined(separator: ", ")
                rows.append("fields (\(names.count)): " + shown + (names.count > fields ? ", …" : ""))
            }
        }
        return rows.joined(separator: "\n")
    }

    public static func mailto(_ text: String) -> URL {
        let start = "mailto:" + address + "?subject=" + encode(t("Не удалось импортировать колоду")) + "&body="
        return URL(string: start + encode(cut(text, limit - start.utf8.count - encode("…").utf8.count)))!
    }
}
