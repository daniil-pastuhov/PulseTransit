import Shared
import UIKit

/// The app icon with the Norwegian flag on Norway's national day. iOS changes an icon only while the
/// app is open, so the icon follows the day when the app is opened: on the day the board asks first
/// (`shouldOffer`, then `showFlag`), and afterwards the everyday icon comes back unasked
/// (`restoreIfOver`). iOS itself tells the user of each change.
enum HolidayAppIcon {
    /// The alternate icon's asset (`ASSETCATALOG_COMPILER_ALTERNATE_APPICON_NAMES`).
    private static let name = "AppIconHoliday"
    /// The day (Norway's) the offer was last made, so it is made once, whatever the answer.
    private static let offeredKey = "holiday_icon_offered_day"

    /// Whether to ask now: the day calls for the flag, the icon is not it yet, and today's offer
    /// has not been made. Asking counts as the offer.
    @MainActor
    static func shouldOffer() -> Bool {
        let defaults = UserDefaults.standard
        // Never in the UI tests or the scripted tour the store previews are recorded from.
        guard !defaults.bool(forKey: "PTUITest"), !defaults.bool(forKey: "PTDemo") else { return false }
        let app = UIApplication.shared
        guard app.supportsAlternateIcons, app.alternateIconName != name, AppNudges.shared.holidayIconDue() else { return false }
        let today = norwayDay()
        guard defaults.string(forKey: offeredKey) != today else { return false }
        defaults.set(today, forKey: offeredKey)
        return true
    }

    @MainActor
    static func showFlag() {
        UIApplication.shared.setAlternateIconName(name) { _ in }
    }

    /// Back to the everyday icon once the day is over, or the setting was turned off.
    @MainActor
    static func restoreIfOver() {
        let app = UIApplication.shared
        guard app.alternateIconName == name, !AppNudges.shared.holidayIconDue() else { return }
        app.setAlternateIconName(nil) { _ in }
    }

    private static func norwayDay() -> String {
        let formatter = DateFormatter()
        formatter.calendar = Calendar(identifier: .gregorian)
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = .norway
        formatter.dateFormat = "yyyy-MM-dd"
        return formatter.string(from: Date())
    }
}
