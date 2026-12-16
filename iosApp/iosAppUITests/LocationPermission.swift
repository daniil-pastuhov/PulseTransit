import XCTest

extension XCTestCase {
    /// Taps "Allow While Using App" if iOS asks for location access, which a fresh simulator (CI's)
    /// does on the app's first launch; the on-spot board waits for a fix until someone answers.
    /// Returns as soon as `ready` shows, so an app that was answered before is not held up.
    func allowLocationIfAsked(until ready: XCUIElement, timeout: TimeInterval = 20) {
        let allow = XCUIApplication(bundleIdentifier: "com.apple.springboard").buttons["Allow While Using App"]
        let deadline = Date().addingTimeInterval(timeout)
        while Date() < deadline, !ready.exists {
            if allow.exists {
                allow.tap()
                return
            }
            Thread.sleep(forTimeInterval: 0.5)
        }
    }
}
