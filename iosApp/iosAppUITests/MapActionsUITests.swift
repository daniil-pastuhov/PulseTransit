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
    /// tap hands the walk to the maps app as the button would. It shows only once MapKit has drawn
    /// it, so this one needs the network for Apple's map tiles.
    func testWalkMapScrollsWithTheSheetAndOpensTheMap() {
        app.launchArguments = ["-PTUITest", "YES", "-PTUITestReset", "YES"]
        app.launch()
        let banner = element("fastestTrip")
        XCTAssertTrue(banner.waitForExistence(timeout: 15), "the fixture route is on the board")
        banner.tap()

        // By its label: on a slow network the next walk's map may load first.
        let map = app.descendants(matching: .any)
            .matching(NSPredicate(format: "identifier == %@ AND label == %@", "tripDetails.walkMap", "Map of the walk to Jernbanetorget"))
            .firstMatch
        XCTAssertTrue(map.waitForExistence(timeout: 45), "the fixture's first walk has a way, shown once its tiles have loaded")
        attachScreenshot("map")

        let top = map.frame.minY
        map.swipeUp()
        XCTAssertLessThan(map.frame.minY, top, "a drag on the map scrolls the sheet")

        app.swipeDown()
        map.tap()
        // Slow on CI's simulators.
        XCTAssertTrue(app.wait(for: .runningBackground, timeout: 30), "the maps app takes over")
        app.activate()
    }

    /// A map that does not load (forced here by -PTWalkMapFails, as MapKit's failure would) is not
    /// shown at all: nothing for VoiceOver or a tap, and the button sits right under the walk.
    func testWalkMapThatFailsIsNotShown() {
        app.launchArguments = ["-PTUITest", "YES", "-PTUITestReset", "YES", "-PTWalkMapFails", "YES"]
        app.launch()
        let banner = element("fastestTrip")
        XCTAssertTrue(banner.waitForExistence(timeout: 15), "the fixture route is on the board")
        banner.tap()

        let button = element("tripDetails.showOnMap")
        XCTAssertTrue(button.waitForExistence(timeout: 5), "the walk still offers the maps app")
        XCTAssertFalse(element("tripDetails.walkMap").waitForExistence(timeout: 5), "no map, not even an empty one")
        attachScreenshot("noMap")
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
