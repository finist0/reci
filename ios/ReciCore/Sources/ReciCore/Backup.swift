import Foundation

// Progress and settings as a file, in the format of the web version and the Android app.
public enum Backup {
    public enum Failure: Error { case notAProgressFile }

    static let portable = Set(Prefs.keys).subtracting(["deck","lockMode","todayDate","todayCount","currentKey","pendingAnswer","lastShown"])

    static func project(_ d: Deck, prefs saved: [String:Any], progress: [String:Any]) -> [String:Any] {
        var prefs = [String:Any]()
        for k in portable { prefs[k] = saved[Store.perLanguage.contains(k) ? d.scoped(k) : k] }
        if let categories = prefs["categories"] as? [String] { prefs["categories"] = categories.filter { !$0.hasPrefix("S:") } }
        var file: [String:Any] = ["app":"reci","format":1,"exported":ISO8601DateFormatter().string(from:Date()),"prefs":prefs,"progress":progress]
        Store.setStudyJournal(&file,d.target,Store.studyJournal(of:saved,d.target))
        return file
    }

    public static func export(_ repo: Repo, date: Date = Date()) throws -> Data {
        let prefs = try JSONSerialization.jsonObject(with: JSONEncoder().encode(repo.prefs))
        let progress = try JSONSerialization.jsonObject(with: JSONEncoder().encode(repo.store.progress))
        let iso = ISO8601DateFormatter()
        var file: [String: Any] = ["app": "reci", "format": 1, "exported": iso.string(from: date), "prefs": prefs, "progress": progress]
        Store.setStudyJournal(&file, repo.store.deck.target, repo.store.studyJournal())
        return try JSONSerialization.data(withJSONObject: file, options: [.sortedKeys])
    }

    // Replaces the progress and returns the number of words in the file.
    @discardableResult
    public static func `import`(_ data: Data, into repo: Repo) throws -> Int {
        guard let obj = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
              obj["app"] as? String == "reci", let progressObj = obj["progress"] as? [String: Any]
        else { throw Failure.notAProgressFile }
        let progress = try JSONDecoder().decode([String: Progress].self, from: JSONSerialization.data(withJSONObject: progressObj))
        if let prefsObj = obj["prefs"] as? [String: Any] {
            var prefs = try JSONDecoder().decode(Prefs.self, from: JSONSerialization.data(withJSONObject: AnswerWays.upgraded(prefsObj)))
            prefs.currentKey = nil
            prefs.lastShown = ""
            prefs.pendingAnswer = nil
            // How the card reaches the lock screen belongs to this phone, not to the file.
            prefs.lockMode = repo.prefs.lockMode
            // The progress goes to the deck in use.
            prefs.deckId = repo.prefs.deckId
            repo.store.dropFavBefore()
            repo.prefs = prefs
        }
        // progressReplaced below saves it with the position.
        repo.store.setStudyJournal(Store.studyJournal(of: obj, repo.store.deck.target))
        repo.store.replaceProgress(progress)
        repo.progressReplaced()
        return progress.count
    }
}
