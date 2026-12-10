import XCTest

// systemTook, the one case a tap is sent again (UI.swift), read from touch logs the app gave in
// the runs of the CI. No app is launched.
final class SystemTookUITests: XCTestCase {
    // iPhone 17 Pro Max, run 48454851340: the gate of the system gestures cancelled the touch
    // of a tap on the search button at 715.35, and the app got the touch only at 716.50, 1.34 s
    // late, cancelled already.
    private let gate: String = "696.25 app: reload on return; 696.25 app: changed to version 1; 696.27 app: reload done; "
        + "696.28 app: stats sent, version 2; 703.35 app: stats sent, version 3; "
        + "715.16 began (310.0, 86.0) HostingView, 1.34 s late; 715.35 cancelled (310.0, 86.0) -, 1.26 s late; "
        + "716.61 why: app active, scene -, 0 windows, not key, 1.26 s late, taken by "
        + "_UISystemGestureGateGestureRecognizer ended, UIKitResponderGestureRecognizer began"

    // iPhone 17 Pro, the same run: a touch cancelled with no gate ended. Not proven to be the
    // system's, so no second tap.
    private let noGate: String = "2370.58 app: intro shows offer; "
        + "2372.22 began (214.3, 585.7) PlatformGroupContainer, 0.01 s late; "
        + "2372.41 cancelled (214.3, 585.7) -, 0.00 s late; "
        + "2372.41 why: app active, scene -, 0 windows, not key, 0.00 s late, taken by UIKitResponderGestureRecognizer cancelled"

    // The gate ended, but the app had the touch on time, 0.18 s before the cancel: the app may
    // have had a part in it, so no second tap. The touches of a lost tap of
    // TapWordUITests#testARussianWordOfTwoCardsOffersBoth in a run on 0ac4bb69 (job
    // 148305110576), with how late the app got them, which the log did not tell then.
    private let gateOnTime: String = "3352.72 began (224.0, 640.5) _UIHostingView, 0.00 s late; "
        + "3352.90 cancelled (224.0, 640.5) -, 0.00 s late; "
        + "3352.90 why: app active, scene -, 0 windows, not key, 0.00 s late, taken by "
        + "_UISystemGestureGateGestureRecognizer ended, UIKitResponderGestureRecognizer began"

    // A tap the app got whole, iPhone 17 Pro of run 48454851340.
    private let whole: String = "2361.72 began (201.0, 795.0) _UIHostingView, 0.01 s late; "
        + "2361.79 ended (201.0, 795.0) -, 0.01 s late, taken by UIKitResponderGestureRecognizer began"

    func testATouchTheSystemGateCancelledBeforeTheAppGotItIsTheSystems() {
        XCTAssertTrue(systemTook(gate, since: 714.66))
    }

    func testACancelWithNoGateIsNotTheSystems() {
        XCTAssertFalse(systemTook(noGate, since: 2371.90))
    }

    func testAGateCancelOfATouchTheAppHadIsNotTheSystems() {
        XCTAssertFalse(systemTook(gateOnTime, since: 3352.60))
    }

    func testATouchThatEndedIsNotTheSystems() {
        XCTAssertFalse(systemTook(whole, since: 2361.50))
        let andAgain: String = gate + "; 717.00 began (310.0, 86.0) HostingView, 0.01 s late; "
            + "717.07 ended (310.0, 86.0) -, 0.01 s late"
        XCTAssertFalse(systemTook(andAgain, since: 714.66))
    }

    func testACancelBeforeTheTapCountsForNothing() {
        XCTAssertFalse(systemTook(gate, since: 716.00))
        let later: String = gate + "; 720.00 app: stats sent, version 4"
        XCTAssertFalse(systemTook(later, since: 719.00))
    }
}
