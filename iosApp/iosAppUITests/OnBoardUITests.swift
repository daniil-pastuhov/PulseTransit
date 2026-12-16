import CoreLocation
import XCTest

/// Riding a line in on-spot mode, on the debug app's fixtures (-PTUITestScenario onboard: on-spot at
/// Oslo S routing to Majorstuen; metro L1 left Oslo S a minute ago; routes from on board stay on to
/// Majorstuen). The shared rules behind it are covered by OnBoardTest.
final class OnBoardUITests: XCTestCase {
    private let app = XCUIApplication()
    private let osloS = CLLocationCoordinate2D(latitude: 59.9111, longitude: 10.7528)

    override func setUpWithError() throws {
        continueAfterFailure = false
        guard #available(iOS 16.4, *) else { throw XCTSkip("simulating a location needs iOS 16.4") }
        XCUIDevice.shared.location = XCUILocation(location: CLLocation(latitude: osloS.latitude, longitude: osloS.longitude))
    }

    override func tearDown() {
        app.terminate()
    }

    /// "I'm on this one" in a departure's details rides it: the stop panel becomes the ride, the
    /// routes are read from on board, and "I got off" ends it with Undo.
    func testBoardingByHandAndGettingOff() {
        launch()
        let departure = app.staticTexts["Destination 1"].firstMatch
        XCTAssertTrue(departure.waitForExistence(timeout: 20), "the fixture stop's departures")
        departure.tap()

        let board = element("departureDetails.onBoard")
        XCTAssertTrue(board.waitForExistence(timeout: 5), "it leaves within minutes, so it can be boarded")
        attachScreenshot("details")
        board.tap()

        XCTAssertTrue(element("ride.gotOff").waitForExistence(timeout: 10), "the ride replaces the stop")
        XCTAssertTrue(element("ride.routesFrom").waitForExistence(timeout: 5))
        let route = element("ride.route")
        XCTAssertTrue(route.waitForExistence(timeout: 10), "routes are planned from on board")
        XCTAssertTrue(route.label.contains("Majorstuen"), "it stays on to Majorstuen: \(route.label)")
        attachScreenshot("riding")

        element("ride.gotOff").tap()
        let undo = app.buttons["Undo"].firstMatch
        XCTAssertTrue(undo.waitForExistence(timeout: 5), "getting off can be undone")
        XCTAssertTrue(app.staticTexts["Ride on line L1 ended"].exists)
        attachScreenshot("gotOff")
        undo.tap()
        XCTAssertTrue(element("ride.gotOff").waitForExistence(timeout: 5), "the ride is back")
    }

    /// Moving like a vehicle after being at Oslo S asks which line; the one that just left fits
    /// alone, "Another line" lists what left nearby, and "Yes" rides it.
    @available(iOS 16.4, *)
    func testMovingFastAsksWhichLine() {
        launch()
        XCTAssertTrue(app.staticTexts["Destination 1"].firstMatch.waitForExistence(timeout: 20), "at the fixture stop")
        // Long enough at the stop for it to count as the one the user was at.
        Thread.sleep(forTimeInterval: 3)
        let question = element("ride.question")
        // About 12 m/s north-west, a fix every 2 s, until the question comes (at most 40 s).
        for step in 1 ... 20 where !question.exists {
            let meters = Double(step) * 24
            XCUIDevice.shared.location = XCUILocation(location: CLLocation(
                latitude: osloS.latitude + meters / 111_195,
                longitude: osloS.longitude - meters / 111_195
            ))
            Thread.sleep(forTimeInterval: 2)
        }
        XCTAssertTrue(question.waitForExistence(timeout: 10), "moving like a vehicle asks")
        XCTAssertTrue(element("ride.yes").waitForExistence(timeout: 10), "the line that left Oslo S fits alone")
        attachScreenshot("question")

        element("ride.anotherLine").tap()
        XCTAssertTrue(element("ride.back").waitForExistence(timeout: 10))
        XCTAssertTrue(element("ride.candidate").waitForExistence(timeout: 10), "what left nearby")
        attachScreenshot("otherLines")
        element("ride.back").tap()

        XCTAssertTrue(element("ride.yes").waitForExistence(timeout: 5))
        element("ride.yes").tap()
        XCTAssertTrue(element("ride.gotOff").waitForExistence(timeout: 10), "riding L1")
        attachScreenshot("riding")
    }

    private func launch() {
        app.launchArguments = ["-PTUITest", "YES", "-PTUITestReset", "YES", "-PTUITestScenario", "onboard"]
        app.launch()
        allowLocationIfAsked(until: app.staticTexts["Destination 1"].firstMatch)
    }

    private func element(_ identifier: String) -> XCUIElement {
        app.descendants(matching: .any)[identifier].firstMatch
    }

    private func attachScreenshot(_ name: String) {
        // Past the sheet's animations.
        Thread.sleep(forTimeInterval: 1)
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }
}
