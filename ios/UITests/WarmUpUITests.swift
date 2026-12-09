import XCTest

// Not a test of the app. The CI runs it alone before the tests, so that the first launch of the
// app through XCUITest on a fresh simulator, the slow one, is not the first test's. It checks
// nothing, and the run of the tests leaves it out.
final class WarmUpUITests: XCTestCase {
    func testTheAppStarts() {
        let app = XCUIApplication()
        app.launchArguments = fresh
        app.launch()
        _ = app.firstScreen()
    }
}
