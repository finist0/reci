import XCTest

// systemTook and touchLost, the cases a tap is sent again, the second also for a swipe of shown()
// (UI.swift), read from touch logs the app gave in the runs of the CI. No app is launched.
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

    // TapWordUITests#testARussianWordOfTwoCardsOffersBoth in a run on 0ac4bb69 (job
    // 148305110576): the gate ended on a touch the app had on time. The touches as the log tells
    // them now, with how late the app got them.
    private let gateOnTime: String = "3352.72 began (224.0, 640.5) _UIHostingView, 0.00 s late; "
        + "3352.90 cancelled (224.0, 640.5) -, 0.00 s late; "
        + "3352.90 why: app active, scene -, 0 windows, not key, 0.00 s late, taken by "
        + "_UISystemGestureGateGestureRecognizer ended, UIKitResponderGestureRecognizer began"

    // iPad Pro 13, run 48543898950: the gate ended on a tap on the star the app had on time, with
    // the scene active, the window key and both recognizers of the app failed.
    private let gateOnIPad: String = "2941.10 app: stats sent, version 6; "
        + "2943.05 began (863.0, 106.0) PlatformGroupContainer, 0.01 s late; "
        + "2943.24 cancelled (863.0, 106.0) PlatformGroupContainer, 0.01 s late; "
        + "2943.25 why: app active, scene active, 1 windows, key, 0.01 s late, taken by "
        + "_UISystemGestureGateGestureRecognizer ended, idle UIScrollViewPanGestureRecognizer failed, "
        + "UIKitResponderGestureRecognizer failed"

    // A long press that opened a context menu, iPhone 17 Pro of run 48471587784: a recognizer of
    // the app took it, no gate.
    private let contextMenu: String = "1086.86 began (218.7, 495.0) PlatformGroupContainer, 0.04 s late; "
        + "1088.06 cancelled (218.7, 495.0) _UIContextMenuContainerView, 0.07 s late; "
        + "1088.13 why: app active, scene active, 2 windows, key, 0.07 s late, taken by "
        + "_UITouchDurationObservingGestureRecognizer changed, idle _UIContextMenuActionScrubbingHandoffGestureRecognizer "
        + "possible, _UIFlexInteractionPanGestureRecognizer failed, UIPanGestureRecognizer possible"

    // iPhone 17 Pro, run 48762877633: a tap on a hit of the search cancelled 0.18 s after its
    // touch went down, taken by no recognizer of the app; the cancel woke an idle main thread.
    // Nothing in it names the system, so no second tap.
    private let fromOutside: String = "4816.09 ended (366.0, 145.0) -, 0.01 s late, taken by UIKitResponderGestureRecognizer ended; "
        + "4822.52 began (201.0, 419.3) CellHostingView, 0.00 s late; "
        + "4822.70 cancelled (201.0, 419.3) CellHostingView, 0.00 s late; "
        + "4822.70 why: app active, scene active, 2 windows, key, 0.00 s late, taken by none of the app, "
        + "idle _UIDragLiftGestureRecognizer failed, UIScrollViewPanGestureRecognizer failed, "
        + "UILongPressGestureRecognizer failed | event 4822.70, views in a window, main busy since 4822.70, "
        + "held 4820.93+0.36 4821.32+0.19 4821.53+0.27 4822.02+0.38"

    // A tap the app got whole, iPhone 17 Pro of run 48454851340.
    private let whole: String = "2361.72 began (201.0, 795.0) _UIHostingView, 0.01 s late; "
        + "2361.79 ended (201.0, 795.0) -, 0.01 s late, taken by UIKitResponderGestureRecognizer began"

    // iPhone 17 Pro Max, run 50375947921: a swipe up of shown() on the settings whose moves the
    // simulator skipped; the tap on the settings button before it, which the app got whole.
    private let lostSwipe: String = "5151.03 began (406.0, 86.0) HostingView, 0.09 s late; "
        + "5151.10 ended (406.0, 86.0) -, 0.06 s late, taken by UIKitResponderGestureRecognizer ended; "
        + "5155.42 began (220.0, 578.0) PlatformGroupContainer, 0.03 s late; "
        + "5155.80 cancelled (220.0, 578.0) PlatformGroupContainer, 0.00 s late, began on PlatformGroupContainer "
        + "still in its window UIWindow, the point now hits the same view; "
        + "5155.81 why: app active, scene active, 1 windows, key, 0.01 s late, taken by none of the app, "
        + "idle UIScrollViewPanGestureRecognizer failed | event 5155.80, views in a window, main busy since 5155.80, "
        + "held 5154.58+0.26 5154.88+0.17 5155.12+0.12 5155.27+0.11"

    // iPhone 16, run 51618546168: a tap on a button of the import form whose lift the simulator
    // skipped.
    private let lostTap: String = "1523.80 ended (196.7, 414.7) CellHostingView, 0.01 s late; "
        + "1525.83 began (196.7, 487.7) CellHostingView, 0.01 s late; "
        + "1526.00 cancelled (196.7, 487.7) CellHostingView, 0.01 s late, began on CellHostingView "
        + "still in its window UIWindow, the point now hits the same view; "
        + "1526.02 why: app active, scene active, 2 windows, key, 0.02 s late, taken by none of the app, "
        + "idle UIScrollViewPanGestureRecognizer failed, _UIDragLiftGestureRecognizer possible, "
        + "UILongPressGestureRecognizer failed | event 1526.00, views in a window, main busy since 1526.02, "
        + "held 1525.31+0.17 1525.49+0.21"

    // iPhone 17 Pro, run 51829101989: a tap on a tile with letters whose lift the simulator skipped,
    // and with the touch it cancelled the recognizer of the tile.
    private let lostTile: String = "5325.26 ended (328.3, 608.0) -, 0.01 s late, taken by UIKitResponderGestureRecognizer ended; "
        + "5326.55 began (73.7, 672.0) HostingView, 0.01 s late; "
        + "5326.73 cancelled (73.7, 672.0) -, 0.00 s late, began on HostingView still in its window UIWindow, "
        + "the point now hits the same view; "
        + "5326.74 why: app active, scene active, 1 windows, key, 0.01 s late, taken by UIKitResponderGestureRecognizer cancelled, "
        + "idle none | event 5326.73, views not all in a window, main busy since 5326.73, held 5325.27+0.15"

    // The same run as lostSwipe: a swipe up of shown() the scroll view of the settings took.
    private let swipe: String = "5007.80 began (220.0, 578.0) PlatformGroupContainer, 0.01 s late; "
        + "5008.06 ended (220.0, 378.0) -, 0.01 s late, taken by UIScrollViewPanGestureRecognizer ended"

    func testATouchTheSystemGateCancelledBeforeTheAppGotItIsTheSystems() {
        XCTAssertTrue(systemTook(gate, since: 714.66))
        // Where the touch began, at the end of the cancelled line, changes nothing.
        let told: String = gate.replacingOccurrences(
            of: "-, 1.26 s late; ",
            with: "-, 1.26 s late, began on HostingView still in its window UIWindow, the point now hits the same view; ")
        XCTAssertTrue(systemTook(told, since: 714.66))
    }

    func testATouchTheSystemGateCancelledOnceTheAppHadItIsTheSystems() {
        XCTAssertTrue(systemTook(gateOnTime, since: 3352.60))
        XCTAssertTrue(systemTook(gateOnIPad, since: 2942.93))
    }

    func testACancelARecognizerOfTheAppTookIsNotTheSystems() {
        XCTAssertFalse(systemTook(contextMenu, since: 1086.50))
        // The gate and a recognizer of the app both ended: the app may have acted on the touch.
        let both: String = gateOnIPad.replacingOccurrences(
            of: "GateGestureRecognizer ended,", with: "GateGestureRecognizer ended, UILongPressGestureRecognizer ended,")
        XCTAssertFalse(systemTook(both, since: 2942.93))
    }

    func testACancelWithNoGateIsNotTheSystems() {
        XCTAssertFalse(systemTook(noGate, since: 2371.90))
    }

    func testACancelThatNoRecognizerOfTheAppTookIsNotTheSystems() {
        XCTAssertFalse(systemTook(fromOutside, since: 4821.98))
        // The main thread was busy when the cancel came, as on the iPhone SE of run 48623329224.
        let busy: String = fromOutside.replacingOccurrences(of: "main busy since 4822.70", with: "main busy since 4822.56")
        XCTAssertFalse(systemTook(busy, since: 4821.98))
        let gone: String = fromOutside.replacingOccurrences(of: "views in a window", with: "views not all in a window")
        XCTAssertFalse(systemTook(gone, since: 4821.98))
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

    func testASwipeWhoseMovesNeverCameIsLost() {
        XCTAssertTrue(touchLost(lostSwipe, since: 5155.30))
    }

    func testATapWhoseLiftNeverCameIsLost() {
        XCTAssertTrue(touchLost(lostTap, since: 1525.70))
        XCTAssertFalse(systemTook(lostTap, since: 1525.70))
        XCTAssertTrue(touchLost(lostTile, since: 5326.40))
        // The recognizer done with the touch, or cancelled with nothing told of the views under it.
        let done: String = lostTile.replacingOccurrences(of: "Recognizer cancelled", with: "Recognizer ended")
        XCTAssertFalse(touchLost(done, since: 5326.40))
        XCTAssertFalse(touchLost(noGate, since: 2371.90))
        // The control got the lift, or a recognizer of the app took the touch: it may have acted.
        XCTAssertFalse(touchLost(whole, since: 2361.50))
        XCTAssertFalse(touchLost(lostTap + "; 1526.40 ended (196.7, 487.7) CellHostingView, 0.01 s late", since: 1525.70))
        let taken: String = lostTap.replacingOccurrences(of: "none of the app", with: "UILongPressGestureRecognizer ended")
        XCTAssertFalse(touchLost(taken, since: 1525.70))
    }

    func testASwipeTheAppGotIsNotLost() {
        XCTAssertFalse(touchLost(swipe, since: 5007.50))
        // Cancelled away from where it began: the app got moves of it.
        let moved: String = lostSwipe.replacingOccurrences(of: "cancelled (220.0, 578.0)", with: "cancelled (220.0, 470.0)")
        XCTAssertFalse(touchLost(moved, since: 5155.30))
        XCTAssertFalse(touchLost(contextMenu, since: 1086.50))
    }

    // The views changed under the touch, or the app went away: a cause in the app or the test,
    // not the simulator's, and the swipe is not sent again.
    func testASwipeCancelledByTheAppIsNotLost() {
        let gone: String = lostSwipe.replacingOccurrences(of: "still in its window UIWindow", with: "now out of a window UIWindow")
        XCTAssertFalse(touchLost(gone, since: 5155.30))
        let other: String = lostSwipe.replacingOccurrences(of: "the point now hits the same view",
                                                           with: "the point now hits HostingView, at began PlatformGroupContainer")
        XCTAssertFalse(touchLost(other, since: 5155.30))
        let away: String = lostSwipe.replacingOccurrences(of: "why: app active, scene active,", with: "why: app inactive, scene -,")
        XCTAssertFalse(touchLost(away, since: 5155.30))
    }

    func testASwipeBeforeTheOneSentCountsForNothing() {
        XCTAssertFalse(touchLost(lostSwipe, since: 5156.00))
    }
}
