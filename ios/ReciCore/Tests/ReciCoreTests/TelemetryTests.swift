import Foundation
import XCTest
@testable import ReciCore

// The daily statistics and the message queue, with the server faked. The fields are checked
// against tests/telemetry.json, the list the Android and web tests check too.
@MainActor
final class TelemetryTests: XCTestCase {
    private var posts: [(url: String, body: [String: Any])] = []
    private var reply: (String) -> Int = { _ in 204 }
    private var clock = DateComponents(calendar: Calendar.current, year: 2026, month: 11, day: 2, hour: 12).date!
    private var t: Telemetry!
    private let fields = Fixtures.json("tests/telemetry.json") as! [String: Any]

    // XCTest calls setUp off the main actor, where Telemetry lives.
    override func setUp() async throws {
        await fresh()
    }

    private func fresh() {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("reci-telemetry-\(UUID().uuidString)/telemetry.json")
        t = Telemetry(file: file) { [unowned self] url, body in
            posts.append((url, try! JSONSerialization.jsonObject(with: body) as! [String: Any]))
            return reply(url)
        }
        t.now = { [unowned self] in clock }
        t.markNoticeShown()
    }

    func testRestoredPrivateLabelsAreAbsentFromDiagnostics() async throws {
        var prefs = Prefs()
        prefs.uiLang = "private-sentinel"
        prefs.categories = ["L3","T:private-sentinel"]
        XCTAssertFalse(Env.of(prefs).values.contains("private-sentinel"))
        _ = await t.sendPing(app:"1.8",os:"iOS",locale:"en",prefs:prefs,learned:0)
        let ping = try XCTUnwrap(posts.last?.body)
        XCTAssertEqual(ping["cats"] as? [String],["L3"])
        XCTAssertEqual(ping["ui"] as? String,"")
    }

    private func names(_ path: String...) -> [String] {
        var o: Any = fields
        for k in path { o = (o as! [String: Any])[k]! }
        return o as! [String]
    }

    private func ping(learned: Int = 0, prefs: Prefs = Prefs()) async -> Bool {
        await t.sendPing(app: "0.12", os: "iOS 18.6", locale: "ru-RS", prefs: prefs, learned: learned)
    }

    func testADeadDeckOfTheCatalogueGoesWithTheNextPingOnceForEachFile() async throws {
        let file = "https://raw.githubusercontent.com/ana/deck/1/a.apkg"
        XCTAssertTrue(t.deadDeck("sr-en-words", "404", file: file))
        XCTAssertFalse(t.deadDeck("sr-en-words", "404", file: file))
        var sent = await ping()
        XCTAssertTrue(sent)
        let body = try XCTUnwrap(posts.last?.body)
        XCTAssertEqual(body["deaddecks"] as? [String: Int], ["sr-en-words:404": 1])
        XCTAssertEqual(Set(body.keys).subtracting(names("ping", "required") + names("ping", "optional")), [])
        clock += 24 * 60 * 60
        sent = await ping()
        XCTAssertTrue(sent)
        XCTAssertNil(posts.last?.body["deaddecks"])
        XCTAssertTrue(t.deadDeck("sr-en-words", "404", file: file.replacingOccurrences(of: "/1/", with: "/2/")), "a mended link that died too")
    }

    func testADeadDeckIsNotToldOfWithStatisticsOffNorBeyondWhatTheServerCounts() async {
        t.setEnabled(false)
        XCTAssertFalse(t.deadDeck("sr-en-words", "404", file: "a"))
        t.setEnabled(true)
        for i in 0..<20 { XCTAssertTrue(t.deadDeck("deck-\(i)", "sum", file: "file-\(i)")) }
        XCTAssertFalse(t.deadDeck("deck-20", "sum", file: "file-20"))
        XCTAssertEqual(t.state.counts.deaddecks.count, 20)
        let sent = await ping()
        XCTAssertTrue(sent)
        XCTAssertTrue(t.deadDeck("deck-20", "sum", file: "file-20"), "left out then, told of another time")
    }

    func testForgetSendsBothIdsThenStartsAfreshWithNewOnes() async {
        reply = { _ in -1 }
        await t.sendFeedback(kind: "app", text: "ещё не ушло", card: nil, email: "me@example.org", app: "1.4", os: "iOS 18.6")
        let (id, feedbackId) = (t.state.id, t.state.feedbackId)
        reply = { _ in 204 }
        let forgotten = await t.forget()
        XCTAssertTrue(forgotten)
        let last = posts.last!
        XCTAssertTrue(last.url.hasSuffix("/forget"))
        XCTAssertEqual(last.body.keys.sorted(), names("forget", "required").sorted())
        XCTAssertEqual(last.body["id"] as? String, id)
        XCTAssertEqual(last.body["feedbackId"] as? String, feedbackId)
        XCTAssertNotEqual(t.state.id, id)
        XCTAssertNotEqual(t.state.feedbackId, feedbackId)
        XCTAssertNotEqual(t.state.id, t.state.feedbackId)
        XCTAssertTrue(t.state.queue.isEmpty)
        XCTAssertEqual(t.state.email, "")
        let saved = try! JSONDecoder().decode(TelemetryState.self, from: Data(contentsOf: t.file))
        XCTAssertEqual(saved.id, t.state.id)
    }

    func testAFailedForgetKeepsTheIdsAndTheWaitingMessages() async {
        reply = { _ in -1 }
        await t.sendFeedback(kind: "app", text: "ещё не ушло", card: nil, email: "", app: "1.4", os: "iOS 18.6")
        let (id, feedbackId) = (t.state.id, t.state.feedbackId)
        var forgotten = await t.forget()
        XCTAssertFalse(forgotten)
        reply = { _ in 503 }
        forgotten = await t.forget()
        XCTAssertFalse(forgotten)
        XCTAssertEqual(t.state.id, id)
        XCTAssertEqual(t.state.feedbackId, feedbackId)
        XCTAssertEqual(t.state.queue.count, 1)
    }

    // The post of `suffix` waits until the returned closure is called.
    private func hold(_ suffix: String) -> () -> Void {
        var waiting: CheckedContinuation<Void, Never>?
        var released = false
        t.post = { [unowned self] url, body in
            posts.append((url, try! JSONSerialization.jsonObject(with: body) as! [String: Any]))
            if url.hasSuffix(suffix) && !released { await withCheckedContinuation { waiting = $0 } }
            return 204
        }
        return {
            released = true
            waiting?.resume()
        }
    }

    private func settle() async {
        for _ in 0..<100 { await Task.yield() }
    }

    func testAMessageSentWhileAForgetIsOnItsWayDoesNotGoOutUnderTheOldId() async {
        let release = hold("/forget")
        let forgetting = Task { await t.forget() }
        await settle()
        let sending = Task { await t.sendFeedback(kind: "app", text: "во время удаления", card: nil, email: "", app: "1.4", os: "iOS 18.6") }
        await settle()
        XCTAssertFalse(posts.contains { $0.url.hasSuffix("/feedback") })
        release()
        let forgotten = await forgetting.value
        _ = await sending.value
        XCTAssertTrue(forgotten)
        XCTAssertFalse(posts.contains { $0.url.hasSuffix("/feedback") })
        XCTAssertTrue(t.state.queue.isEmpty)
    }

    func testAPingThatComesBackAfterAForgetDoesNotBringBackTheOldId() async {
        let release = hold("/ping")
        let pinging = Task { await ping() }
        await settle()
        let forgotten = await t.forget()
        XCTAssertTrue(forgotten)
        release()
        _ = await pinging.value
        XCTAssertNil(t.state.last)
    }

    func testANewInstallHasTwoDifferentLowercaseIdsAndStatisticsOn() {
        XCTAssertNotNil(t.state.id.range(of: #"^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$"#, options: .regularExpression))
        XCTAssertNotEqual(t.state.id, t.state.feedbackId)
        XCTAssertTrue(t.state.enabled)
    }

    func testThePingCarriesOnlyTheFieldsTheServerAccepts() async {
        t.count("cards")
        t.count("answers", "know")
        t.count("opened", "search")
        var prefs = Prefs()
        prefs.lockMode = 1
        prefs.uiLang = "en"
        let sent = await ping(learned: 7, prefs: prefs)
        XCTAssertTrue(sent)
        let p = posts[0].body
        XCTAssertTrue(posts[0].url.hasSuffix("/ping"))
        let allowed = Set(names("ping", "required") + names("ping", "optional"))
        XCTAssertEqual(Set(p.keys).subtracting(allowed), [])
        for k in names("ping", "required") { XCTAssertNotNil(p[k], k) }
        XCTAssertEqual(Set((p["answers"] as! [String: Int]).keys).subtracting(names("answers")), [])
        XCTAssertTrue(names("platforms").contains(p["platform"] as! String))
        XCTAssertTrue(names("lock").contains(p["lock"] as! String))
        XCTAssertEqual(p["day"] as? String, "2026-11-02")
        XCTAssertEqual(p["platform"] as? String, "ios")
        XCTAssertEqual(p["lock"] as? String, "wallpaper")
        XCTAssertEqual(p["deck"] as? String, "sr-ru")
        XCTAssertEqual(p["ui"] as? String, "en")
        XCTAssertEqual(p["cards"] as? Int, 1)
        XCTAssertEqual(p["learned"] as? Int, 7)
        XCTAssertEqual(p["answers"] as? [String: Int], ["know": 1])
        XCTAssertEqual(p["opened"] as? [String: Int], ["search": 1])
    }

    func testAnEmptyDayCarriesNoSums() async {
        let sent = await ping()
        XCTAssertTrue(sent)
        XCTAssertNil(posts[0].body["cards"])
        XCTAssertNil(posts[0].body["answers"])
    }

    func testLockScreenAnswersGoApartFromTheAnswersInTheApp() async {
        t.count("answers", "know")
        t.count("lock", "know")
        t.count("lock", "know")
        t.count("lock", "dontknow")
        let widgets = Widgets(lock: ["dontknow", "card", "clock"], home: ["card"])
        let sent = await t.sendPing(app: "1.8", os: "iOS 18.6", locale: "ru-RS", prefs: Prefs(), learned: 0,
                                    widgets: { widgets }, wallpaper: "week")
        XCTAssertTrue(sent)
        let p = posts[0].body
        XCTAssertEqual(Set(p.keys).subtracting(names("ping", "required") + names("ping", "optional")), [])
        XCTAssertEqual(p["answers"] as? [String: Int], ["know": 1])
        XCTAssertEqual(p["lockans"] as? [String: Int], ["know": 2, "dontknow": 1])
        XCTAssertEqual(Set((p["lockans"] as! [String: Int]).keys).subtracting(names("answers")), [])
        let w = p["widgets"] as! [String: [String]]
        XCTAssertEqual(Set(w.keys), Set((fields["widgets"] as! [String: [String]])["places"]!))
        XCTAssertEqual(w["lock"], ["card", "dontknow"])
        XCTAssertEqual(w["home"], ["card"])
        XCTAssertEqual(Set(w.values.joined()).subtracting((fields["widgets"] as! [String: [String]])["kinds"]!), [])
        XCTAssertTrue(names("wallpaper").contains(p["wallpaper"] as! String))
        XCTAssertEqual(t.state.counts, Counts())
    }

    func testTheWallpaperIsToldOnlyRoughly() {
        let now = clock
        let ago = { (hours: Double) in Telemetry.wallpaper(drawn: now.addingTimeInterval(-hours * 3600), now: now) }
        XCTAssertEqual(Telemetry.wallpaper(drawn: nil, now: now), "never")
        XCTAssertEqual([ago(0), ago(47), ago(49), ago(24 * 7 - 1), ago(24 * 7 + 1), ago(24 * 400)],
                       ["48h", "48h", "week", "week", "older", "older"])
        XCTAssertEqual(Set(["never", ago(0), ago(49), ago(24 * 8)]), Set(names("wallpaper")))
    }

    func testWidgetsAreAskedOnlyWhenThePingGoes() async {
        var asked = 0
        let count = { () async -> Widgets? in
            asked += 1
            return nil
        }
        var sent = await t.sendPing(app: "1.8", os: "iOS 18.6", locale: "ru-RS", prefs: Prefs(), learned: 0, widgets: count)
        XCTAssertTrue(sent)
        sent = await t.sendPing(app: "1.8", os: "iOS 18.6", locale: "ru-RS", prefs: Prefs(), learned: 0, widgets: count)
        XCTAssertFalse(sent)
        XCTAssertEqual(asked, 1)
        XCTAssertNil(posts[0].body["widgets"])
    }

    func testLockScreenAnswersAreNotCountedWhileStatisticsAreOff() {
        t.setEnabled(false)
        t.count("lock", "know")
        XCTAssertEqual(t.state.counts, Counts())
    }

    // The widgets keep a Telemetry of their own on the app's file.
    private func widget() -> Telemetry {
        let w = Telemetry(file: t.file) { [unowned self] url, body in
            posts.append((url, try! JSONSerialization.jsonObject(with: body) as! [String: Any]))
            return reply(url)
        }
        w.now = { [unowned self] in clock }
        return w
    }

    func testTheAppAndTheWidgetsSendOnePingADayBetweenThem() async {
        let w = widget()
        XCTAssertEqual(w.state.id, t.state.id)
        w.count("lock", "know")
        t.count("answers", "dontknow")
        var sent = await w.sendPing(app: "1.8", os: "iOS 18.6", locale: "ru-RS", prefs: Prefs(), learned: 0)
        XCTAssertTrue(sent)
        XCTAssertEqual(posts[0].body["lockans"] as? [String: Int], ["know": 1])
        XCTAssertEqual(posts[0].body["answers"] as? [String: Int], ["dontknow": 1])
        sent = await ping()
        XCTAssertFalse(sent)
        XCTAssertEqual(posts.count, 1)
        // The app shows the packet the widget sent.
        t.reload()
        XCTAssertEqual(t.state.last?.lockans, ["know": 1])

        clock += 24 * 3600
        sent = await ping()
        XCTAssertTrue(sent)
        sent = await w.sendPing(app: "1.8", os: "iOS 18.6", locale: "ru-RS", prefs: Prefs(), learned: 0)
        XCTAssertFalse(sent)
        XCTAssertEqual(posts.count, 2)
        XCTAssertNil(posts[1].body["lockans"])
    }

    func testAWidgetDoesNotSendWhileTheAppsPingIsOnItsWay() async {
        let w = widget()
        let release = hold("/ping")
        let pinging = Task { await ping() }
        await settle()
        w.count("lock", "dontknow")
        let sent = await w.sendPing(app: "1.8", os: "iOS 18.6", locale: "ru-RS", prefs: Prefs(), learned: 0)
        XCTAssertFalse(sent)
        release()
        _ = await pinging.value
        XCTAssertEqual(posts.filter { $0.url.hasSuffix("/ping") }.count, 1)
        // What the widget counted meanwhile waits for the next ping.
        XCTAssertEqual(t.state.counts.lock, ["dontknow": 1])
        XCTAssertEqual(t.state.sentDay, "2026-11-02")
    }

    func testAWidgetTurningStatisticsOffIsSeenByTheApp() {
        let w = widget()
        t.count("cards")
        w.setEnabled(false)
        t.count("cards")
        XCTAssertFalse(t.state.enabled)
        XCTAssertEqual(t.state.counts, Counts())
    }

    func testAFileOfAnOlderVersionKeepsItsId() throws {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("reci-telemetry-\(UUID().uuidString)/telemetry.json")
        try FileManager.default.createDirectory(at: file.deletingLastPathComponent(), withIntermediateDirectories: true)
        let old = #"{"id":"0f8fad5b-d9cb-469f-a165-70867728950e","noticeShown":true,"counts":{"cards":3,"answers":{"know":1},"opened":{}}}"#
        try Data(old.utf8).write(to: file)
        let o = Telemetry(file: file) { _, _ in 204 }
        XCTAssertEqual(o.state.id, "0f8fad5b-d9cb-469f-a165-70867728950e")
        XCTAssertEqual(o.state.counts, Counts(cards: 3, answers: ["know": 1], opened: [:]))
    }

    func testOnePingADayAndTheSumsStartAgainAfterIt() async {
        t.count("cards")
        var sent = await ping()
        XCTAssertTrue(sent)
        XCTAssertEqual(t.state.counts, Counts())
        t.count("cards")
        clock += 2 * 3600
        sent = await ping()
        XCTAssertFalse(sent)
        clock += 24 * 3600
        sent = await ping()
        XCTAssertTrue(sent)
        XCTAssertEqual(posts.count, 2)
        XCTAssertEqual(posts[1].body["day"] as? String, "2026-11-03")
        XCTAssertEqual(posts[1].body["cards"] as? Int, 1)
    }

    func testNothingIsSentOrCollectedWhileStatisticsAreOff() async {
        t.setEnabled(false)
        t.count("cards")
        var sent = await ping()
        XCTAssertFalse(sent)
        XCTAssertTrue(posts.isEmpty)
        t.setEnabled(true)
        sent = await ping()
        XCTAssertTrue(sent)
        XCTAssertNil(posts[0].body["cards"])
    }

    func testNothingIsSentBeforeTheNoticeWasShown() async {
        let file = FileManager.default.temporaryDirectory.appendingPathComponent("reci-telemetry-\(UUID().uuidString)/telemetry.json")
        t = Telemetry(file: file) { [unowned self] url, body in
            posts.append((url, [:]))
            return reply(url)
        }
        var sent = await ping()
        XCTAssertFalse(sent)
        t.markNoticeShown()
        sent = await ping()
        XCTAssertTrue(sent)
    }

    func testAFailedPingKeepsTheSumsAndWaitsAnHour() async {
        reply = { _ in -1 }
        t.count("cards")
        var sent = await ping()
        XCTAssertFalse(sent)
        XCTAssertEqual(t.state.counts.cards, 1)
        reply = { _ in 204 }
        clock += 1800
        sent = await ping()
        XCTAssertFalse(sent)
        clock += 1800
        sent = await ping()
        XCTAssertTrue(sent)
        XCTAssertEqual(posts[1].body["cards"] as? Int, 1)
    }

    func testAPingOverTheDailyLimitIsTriedAgainLater() async {
        reply = { _ in 503 }
        t.count("cards")
        let sent = await ping()
        XCTAssertFalse(sent)
        XCTAssertEqual(t.state.sentDay, "")
        XCTAssertEqual(t.state.counts.cards, 1)
    }

    func testCountsMadeWhileAPingIsOnItsWayAreKept() async {
        t.count("cards")
        reply = { [unowned self] _ in
            t.count("cards")
            t.count("answers", "know")
            return 204
        }
        let sent = await ping()
        XCTAssertTrue(sent)
        XCTAssertEqual(posts[0].body["cards"] as? Int, 1)
        XCTAssertEqual(t.state.counts, Counts(cards: 1, answers: ["know": 1], opened: [:]))
    }

    func testOverlappingPingsSendOnce() async {
        async let a = ping()
        async let b = ping()
        let both = await [a, b]
        XCTAssertEqual(both.filter { $0 }.count, 1)
        XCTAssertEqual(posts.count, 1)
    }

    func testARejectedPingIsNotSentAgainThatDay() async {
        reply = { _ in 400 }
        t.count("cards")
        let sent = await ping()
        XCTAssertFalse(sent)
        XCTAssertEqual(t.state.sentDay, "2026-11-02")
        XCTAssertEqual(t.state.counts, Counts())
        XCTAssertNil(t.state.last)
    }

    func testAnImportedCardSendsOnlyThePartsLeftInWithoutControlCharacters() async {
        let card = CardInfo(key: "t:\u{1}" + String(repeating: "k", count: 200), word: "a" + String(repeating: "\u{1F600}", count: 70),
                            problem: "parse", deck: " D\u{7}eck ", source: "", type: "Basic", raw: nil)
        XCTAssertEqual(card.word, "a" + String(repeating: "\u{1F600}", count: 59))
        let went = await t.sendFeedback(kind: "card", text: "", card: card, email: "", app: "0.12", os: "iOS 18.6")
        XCTAssertTrue(went)
        let sent = posts.last { $0.url.hasSuffix("/feedback") }!.body["card"] as! [String: Any]
        XCTAssertEqual(Set(sent.keys).subtracting(names("feedback", "card")), [])
        XCTAssertTrue(names("feedback", "problems", "imported").contains(sent["problem"] as! String))
        XCTAssertNil(sent["latin"])
        XCTAssertEqual(sent["key"] as? String, "t:" + String(repeating: "k", count: 117))
        let imported = sent["imported"] as! [String: String]
        XCTAssertEqual(Set(imported.keys).subtracting(names("feedback", "imported")), [])
        XCTAssertEqual(imported, ["deck": "Deck", "type": "Basic"])
    }

    func testTheStateSurvivesARestart() async {
        t.count("cards")
        let again = Telemetry(file: t.file) { _, _ in 204 }
        XCTAssertEqual(again.state.id, t.state.id)
        XCTAssertEqual(again.state.counts.cards, 1)
    }

    func testAMessageGoesOutWithItsOwnIdAndOnlyTheAcceptedFields() async {
        let card = CardInfo(key: "бити", word: "бити", problem: "stress", latin: false, stress: 1, deck: "ru-sr")
        let sent = await t.sendFeedback(kind: "card", text: "", card: card, email: "me@example.org", app: "0.12", os: "iOS 18.6")
        XCTAssertTrue(sent)
        let m = posts[0].body
        XCTAssertTrue(posts[0].url.hasSuffix("/feedback"))
        XCTAssertEqual(Set(m.keys).subtracting(names("feedback", "required") + names("feedback", "optional")), [])
        XCTAssertEqual(Set((m["card"] as! [String: Any]).keys).subtracting(names("feedback", "card")), [])
        XCTAssertTrue(names("feedback", "problems", "word").contains(card.problem))
        XCTAssertEqual((m["card"] as! [String: Any])["deck"] as? String, "ru-sr")
        XCTAssertEqual(m["id"] as? String, t.state.feedbackId)
        XCTAssertNotEqual(m["id"] as? String, t.state.id)
        XCTAssertNil(m["text"])
        XCTAssertEqual(m["email"] as? String, "me@example.org")
        XCTAssertEqual(t.state.email, "me@example.org")
        XCTAssertTrue(t.state.queue.isEmpty)
    }

    func testAMessageCarriesItsPictureAsTheServerTakesIt() async throws {
        let jpeg = Data([0xff, 0xd8, 0xff, 0xe0, 1, 2, 3])
        let sent = await t.sendFeedback(kind: "app", text: "смотрите на снимок", card: nil, email: "", app: "1.4", os: "iOS 18.6",
                                        image: Picture(jpeg: jpeg))
        XCTAssertTrue(sent)
        let m = posts[0].body
        XCTAssertEqual(Set(m.keys).subtracting(names("feedback", "required") + names("feedback", "optional")), [])
        let image = try XCTUnwrap(m["image"] as? [String: Any])
        XCTAssertEqual(Set(image.keys), ["type", "data"])
        XCTAssertTrue(names("feedback", "image", "types").contains(image["type"] as! String))
        XCTAssertEqual(Data(base64Encoded: image["data"] as! String), jpeg)
    }

    private func feedbackPosts() -> [[String: Any]] { posts.filter { $0.url.hasSuffix("/feedback") }.map(\.body) }

    func testAWaitingPictureIsKeptApartFromTheCountsAndGoesOutLater() async throws {
        reply = { _ in -1 }
        let picture = Picture(jpeg: Data([0xff, 0xd8, 0xff, 1]))
        let sent = await t.sendFeedback(kind: "app", text: "без сети", card: nil, email: "", app: "1.4", os: "iOS 18.6", image: picture)
        XCTAssertFalse(sent)
        let stored = try String(contentsOf: t.file, encoding: .utf8)
        XCTAssertFalse(stored.contains(picture.data), "the picture is not saved with the counts")
        reply = { _ in 204 }
        posts = []
        await t.flush()
        let m = try XCTUnwrap(feedbackPosts().first)
        XCTAssertEqual((m["image"] as? [String: Any])?["data"] as? String, picture.data)
        XCTAssertNil(m["picture"], "the local name of the picture does not leave")
    }

    func testOneWaitingPictureAtMostTheOlderMessageGoesWithoutIt() async {
        reply = { _ in -1 }
        await t.sendFeedback(kind: "app", text: "первое", card: nil, email: "", app: "1.4", os: "iOS 18.6", image: Picture(jpeg: Data([0xff, 0xd8, 0xff, 1])))
        await t.sendFeedback(kind: "app", text: "второе", card: nil, email: "", app: "1.4", os: "iOS 18.6", image: Picture(jpeg: Data([0xff, 0xd8, 0xff, 2])))
        reply = { _ in 204 }
        posts = []
        await t.flush()
        let sent = feedbackPosts()
        XCTAssertEqual(sent.map { $0["text"] as? String }, ["первое", "второе"])
        XCTAssertNil(sent[0]["image"])
        XCTAssertNotNil(sent[1]["image"])
    }

    private func sentTexts() -> [String] { feedbackPosts().map { "\($0["text"] as! String)\($0["image"] == nil ? "" : " +")" } }

    func testAPictureThatDoesNotGetThroughHoldsNoMessageUpAndGoesAloneAtLast() async {
        // The server answers in time to a message without a picture only.
        reply = { [unowned self] _ in posts.last!.body["image"] == nil ? 204 : Telemetry.timedOut }
        let first = await t.sendFeedback(kind: "app", text: "с картинкой", card: nil, email: "", app: "1.4", os: "iOS 18.6",
                                         image: Picture(jpeg: Data([0xff, 0xd8, 0xff, 1])))
        let second = await t.sendFeedback(kind: "app", text: "без картинки", card: nil, email: "", app: "1.4", os: "iOS 18.6", image: nil)
        XCTAssertEqual([first, second], [false, true])
        XCTAssertEqual(sentTexts(), ["с картинкой +", "с картинкой +", "без картинки"])
        XCTAssertEqual(t.state.queue.count, 1)
        reply = { [unowned self] _ in posts.last!.body["image"] == nil ? 204 : 503 }
        posts = []
        await t.flush()
        XCTAssertEqual(sentTexts(), ["с картинкой +", "с картинкой"])
        XCTAssertTrue(t.state.queue.isEmpty)
    }

    func testTheServersLimitOnMessagesCostsAPictureNoTry() async {
        reply = { _ in 429 }
        await t.sendFeedback(kind: "app", text: "с картинкой", card: nil, email: "", app: "1.4", os: "iOS 18.6",
                             image: Picture(jpeg: Data([0xff, 0xd8, 0xff, 1])))
        for _ in 0..<5 { await t.flush() }
        reply = { _ in 204 }
        posts = []
        await t.flush()
        XCTAssertEqual(sentTexts(), ["с картинкой +"])
    }

    func testAPictureWaitsOutAnyTimeWithoutNetwork() async {
        reply = { _ in Telemetry.noNetwork }
        await t.sendFeedback(kind: "app", text: "с картинкой", card: nil, email: "", app: "1.4", os: "iOS 18.6",
                             image: Picture(jpeg: Data([0xff, 0xd8, 0xff, 1])))
        for _ in 0..<5 { await t.flush() }
        reply = { _ in 204 }
        posts = []
        await t.flush()
        XCTAssertEqual(sentTexts(), ["с картинкой +"])
    }

    func testAServerFromBeforePicturesGetsTheTextAlone() async {
        var tries = 0
        reply = { url in
            guard url.hasSuffix("/feedback") else { return 204 }
            tries += 1
            return tries == 1 ? 413 : 204
        }
        let sent = await t.sendFeedback(kind: "app", text: "не тот перевод", card: nil, email: "", app: "1.4", os: "iOS 18.6",
                                        image: Picture(jpeg: Data([0xff, 0xd8, 0xff, 1])))
        XCTAssertTrue(sent)
        let m = feedbackPosts()
        XCTAssertEqual(m.count, 2)
        XCTAssertNotNil(m[0]["image"])
        XCTAssertNil(m[1]["image"])
        XCTAssertEqual(m[1]["text"] as? String, "не тот перевод")
    }

    func testThePictureLimitOfTheAppIsWithinTheServers() {
        let spec = fields["feedback"] as! [String: Any]
        XCTAssertLessThanOrEqual(Picture.maxBytes, (spec["image"] as! [String: Any])["maxBytes"] as! Int)
    }

    func testAMessageWithoutAPictureSendsNoImageField() async {
        _ = await t.sendFeedback(kind: "app", text: "без снимка", card: nil, email: "", app: "1.4", os: "iOS 18.6")
        XCTAssertNil(posts[0].body["image"])
    }

    func testAPictureIsScaledToItsLongerSideKeepingItsShape() {
        XCTAssertTrue(Picture.fit(1440, 2133) == (1080, 1600))
        XCTAssertTrue(Picture.fit(3200, 1800) == (1600, 900))
        XCTAssertTrue(Picture.fit(800, 600) == (800, 600))
        XCTAssertTrue(Picture.fit(40000, 10) == (1600, 1))
    }

    // The statistics count each winter theme of tests/winter-themes.json as statBase plus its place.
    func testEachWinterThemeIsCountedOnItsOwn() async throws {
        let winter = Fixtures.json("tests/winter-themes.json") as! [String: Any]
        let modes = winter["modes"] as! [String]
        let base = winter["statBase"] as! Int
        XCTAssertEqual(WinterTheme.statBase, base)
        for (i, mode) in modes.enumerated() {
            var prefs = Prefs()
            prefs.pickTheme(mode, WinterTheme.fallback)
            XCTAssertEqual(prefs.statTheme, base + i, mode)
            XCTAssertEqual(Env.of(prefs)["theme"], "\(base + i)", mode)
            // A ping goes once a day.
            fresh()
            posts.removeAll()
            let sent = await ping(prefs: prefs)
            XCTAssertTrue(sent)
            XCTAssertEqual(posts[0].body["theme"] as? Int, base + i, mode)
        }
        var prefs = Prefs()
        for palette in [0, 5, 7] {
            prefs.pickTheme("palette", palette)
            XCTAssertEqual(prefs.statTheme, palette)
        }
        prefs.pickTheme("auto", 2)
        XCTAssertEqual(prefs.statTheme, 2)
        prefs.pickTheme("winter-future", WinterTheme.fallback)
        XCTAssertEqual(prefs.statTheme, WinterTheme.fallback)
    }

    func testAMessageTellsWhereTheAppRunsWithinTheServerLimits() async throws {
        var prefs = Prefs()
        prefs.latinFirst = true
        prefs.uiLang = "sr"
        let env = Env.of(prefs).merging(["device": "iPhone15,2", "screen": "393x852 pt"]) { a, _ in a }
        await t.sendFeedback(kind: "app", text: "Карточка не помещается", card: nil, email: "", app: "1.2", os: "iOS 18.6", env: env)
        let sent = try XCTUnwrap(posts[0].body["env"] as? [String: String])
        let rules = (fields["feedback"] as! [String: Any])["env"] as! [String: Any]
        let name = try NSRegularExpression(pattern: rules["name"] as! String)
        XCTAssertLessThanOrEqual(sent.count, rules["maxEntries"] as! Int)
        for (k, v) in sent {
            XCTAssertNotNil(name.firstMatch(in: k, range: NSRange(k.startIndex..., in: k)), k)
            XCTAssertLessThanOrEqual(v.count, rules["maxString"] as! Int, k)
            XCTAssertFalse(v.unicodeScalars.contains { $0.value < 0x20 }, k)
        }
        XCTAssertEqual(sent["latin"], "true")
        XCTAssertEqual(sent["lock"], "widget")
        XCTAssertEqual(sent["device"], "iPhone15,2")
        XCTAssertEqual(sent["ui"], "sr")
    }

    func testACrashReportGoesOutWithoutTheRememberedEmail() async {
        await t.sendFeedback(kind: "app", text: "Привет", card: nil, email: "me@example.org", app: "1.2", os: "iOS 18.6")
        await t.sendFeedback(kind: "crash", text: "EXC_BAD_ACCESS", card: nil, email: "me@example.org", app: "1.2", os: "iOS 18.6")
        let m = posts[1].body
        XCTAssertEqual(m["kind"] as? String, "crash")
        XCTAssertTrue(names("feedback", "kinds").contains("crash"))
        XCTAssertNil(m["email"])
        XCTAssertEqual(t.state.email, "me@example.org")
    }

    func testAMessageQueuedByAnOlderVersionStillGoesOut() throws {
        let old = #"{"id":"0f8fad5b-d9cb-469f-a165-70867728950e","kind":"app","platform":"ios","app":"1.1","os":"iOS 18.6","text":"x"}"#
        let m = try JSONDecoder().decode(Message.self, from: Data(old.utf8))
        XCTAssertNil(m.env)
        XCTAssertNil((try JSONSerialization.jsonObject(with: JSONEncoder().encode(m)) as! [String: Any])["env"])
    }

    func testTheFirstCrashWaitsUntilItIsSentOrDeclined() {
        let r = CrashReport(dir: FileManager.default.temporaryDirectory.appendingPathComponent("reci-crash-\(UUID().uuidString)"))
        XCTAssertNil(r.pending)
        r.keep("first\n" + String(repeating: "x", count: 20000))
        r.keep("second")
        XCTAssertTrue(r.pending!.hasPrefix("first"))
        XCTAssertEqual(r.pending!.count, CrashReport.maxLength)
        r.clear()
        XCTAssertNil(r.pending)
    }

    func testWithoutNetworkAMessageWaitsAndGoesOutLater() async {
        reply = { _ in -1 }
        var sent = await t.sendFeedback(kind: "app", text: "Привет", card: nil, email: "", app: "0.12", os: "iOS 18.6")
        XCTAssertFalse(sent)
        XCTAssertEqual(Telemetry(file: t.file) { _, _ in 204 }.state.queue.count, 1)
        reply = { _ in 204 }
        await t.flush()
        sent = t.state.queue.isEmpty
        XCTAssertTrue(sent)
        XCTAssertEqual(posts.count, 2)
    }

    func testAMessageOverTheLimitWaitsARejectedOneIsDropped() async {
        reply = { _ in 429 }
        await t.sendFeedback(kind: "app", text: "один", card: nil, email: "", app: "0.12", os: "iOS 18.6")
        XCTAssertEqual(t.state.queue.count, 1)
        reply = { _ in 400 }
        await t.flush()
        XCTAssertTrue(t.state.queue.isEmpty)
    }

    func testMessagesGoOutInOrder() async {
        reply = { _ in -1 }
        await t.sendFeedback(kind: "app", text: "первое", card: nil, email: "", app: "0.12", os: "iOS 18.6")
        await t.sendFeedback(kind: "app", text: "второе", card: nil, email: "", app: "0.12", os: "iOS 18.6")
        posts.removeAll()
        reply = { _ in 204 }
        await t.flush()
        XCTAssertEqual(posts.map { $0.body["text"] as? String }, ["первое", "второе"])
    }

    func testControlCharactersAreDroppedFromAMessage() async {
        await t.sendFeedback(kind: "app", text: "a\u{0C}b\nc\u{00}", card: nil, email: "", app: "0.12", os: "iOS 18.6")
        XCTAssertEqual(posts[0].body["text"] as? String, "ab\nc")
    }

    func testAMessageSentDuringARunningFlushGoesOutToo() async {
        var release: CheckedContinuation<Void, Never>?
        reply = { _ in 204 }
        t.post = { [unowned self] url, body in
            posts.append((url, try! JSONSerialization.jsonObject(with: body) as! [String: Any]))
            if posts.count == 1 { await withCheckedContinuation { release = $0 } }
            return 204
        }
        async let first = t.sendFeedback(kind: "app", text: "первое", card: nil, email: "", app: "0.12", os: "iOS 18.6")
        while release == nil { await Task.yield() }
        async let second = t.sendFeedback(kind: "app", text: "второе", card: nil, email: "", app: "0.12", os: "iOS 18.6")
        while t.state.queue.count < 2 { await Task.yield() }
        release?.resume()
        let both = await [first, second]
        XCTAssertEqual(both, [true, true])
        XCTAssertEqual(posts.map { $0.body["text"] as? String }, ["первое", "второе"])
    }

    func testMessagesAreSentWithStatisticsOff() async {
        t.setEnabled(false)
        let sent = await t.sendFeedback(kind: "app", text: "Привет", card: nil, email: "", app: "0.12", os: "iOS 18.6")
        XCTAssertTrue(sent)
    }

    func testTheEmailCheckMatchesTheServer() {
        for ok in ["a@b.cd", "me.name+tag@mail.example.org"] { XCTAssertTrue(Telemetry.isEmail(ok), ok) }
        for bad in ["", "a@b", "a b@c.de", "@c.de", "a@.de", "<a>@c.de"] { XCTAssertFalse(Telemetry.isEmail(bad), bad) }
    }

    func testTheProgressFileCarriesNoStatisticsIds() throws {
        let repo = Repo(store: Fixtures.tempStore(), words: Fixtures.words, topics: [])
        let text = String(decoding: try Backup.export(repo), as: UTF8.self)
        XCTAssertFalse(text.contains(t.state.id))
        XCTAssertFalse(text.contains(t.state.feedbackId))
    }
}
