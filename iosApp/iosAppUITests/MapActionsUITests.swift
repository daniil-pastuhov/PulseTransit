import XCTest

/// A walk's map button in a route's details, on the debug app launched with fixed data
/// (-PTUITest YES): it shows on the map until another action is chosen from its chevron's menu,
/// which then becomes the button's. iOS has no link that starts navigation, so the menu never
/// offers "Start navigation".
final class MapActionsUITests: XCTestCase {
    private let app = XCUIApplication()

    override func setUp() {
        continueAfterFailure = false
    }

    override func tearDown() {
        app.terminate()
    }

    func testChosenActionBecomesTheButtons() {
        app.launchArguments = ["-PTUITest", "YES", "-PTUITestReset", "YES"]
        app.launch()
        let banner = element("fastestTrip")
        XCTAssertTrue(banner.waitForExistence(timeout: 15), "the fixture route is on the board")
        banner.tap()

        let button = element("tripDetails.showOnMap")
        XCTAssertTrue(button.waitForExistence(timeout: 5), "the fixture route starts with a walk")
        XCTAssertEqual(button.label, "Show on map", "the default until one is chosen")
        attachScreenshot("button")

        element("tripDetails.moreMapActions").tap()
        let walkingRoute = app.buttons["Walking route"].firstMatch
        XCTAssertTrue(walkingRoute.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["Start navigation"].exists, "nothing starts navigation on iOS")
        attachScreenshot("menu")

        walkingRoute.tap()
        // The maps app takes over; the details are as they were on coming back.
        app.activate()
        let relabelled = expectation(for: NSPredicate(format: "label == %@", "Walking route"), evaluatedWith: button)
        XCTAssertEqual(XCTWaiter().wait(for: [relabelled], timeout: 10), .completed, "the chosen action is the button's from now on")
        attachScreenshot("chosen")
    }

    /// The walk's small map names where it leads, scrolls with the sheet rather than panning, and a
    /// tap hands the walk to the maps app as the button would.
    func testWalkMapScrollsWithTheSheetAndOpensTheMap() {
        app.launchArguments = ["-PTUITest", "YES", "-PTUITestReset", "YES"]
        app.launch()
        let banner = element("fastestTrip")
        XCTAssertTrue(banner.waitForExistence(timeout: 15), "the fixture route is on the board")
        banner.tap()

        let map = element("tripDetails.walkMap")
        XCTAssertTrue(map.waitForExistence(timeout: 5), "the fixture's first walk has a way")
        XCTAssertEqual(map.label, "Map of the walk to Jernbanetorget")
        attachScreenshot("map")

        let top = map.frame.minY
        map.swipeUp()
        XCTAssertLessThan(map.frame.minY, top, "a drag on the map scrolls the sheet")

        app.swipeDown()
        map.tap()
        XCTAssertTrue(app.wait(for: .runningBackground, timeout: 10), "the maps app takes over")
        app.activate()
    }

    private func element(_ identifier: String) -> XCUIElement {
        app.descendants(matching: .any)[identifier].firstMatch
    }

    private func attachScreenshot(_ name: String) {
        // Past the sheet's and the menu's animations.
        Thread.sleep(forTimeInterval: 1)
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
