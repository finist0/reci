import XCTest

// The icons of the seasons in the build. The look of the card screen is the same in every season:
// winter has themes of its own.
final class SeasonUITests: XCTestCase {
    private var app: XCUIApplication!

    override func setUp() {
        continueAfterFailure = false
        app = XCUIApplication()
    }

    // The build has the icons of the seasons, under the names the app asks for.
    func testTheBuildHasTheIconsOfTheSeasons() {
        app.launchArguments = fresh
        app.launch()
        XCTAssertTrue(app.firstScreen())
        let icons = app.descendants(matching: .any)["season.icons"]
        XCTAssertTrue(icons.waitForExistence(timeout: uiWait))
        XCTAssertEqual(icons.label, "AppIconGarland,AppIconSnow")
    }
}
