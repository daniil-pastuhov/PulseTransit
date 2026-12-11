import Foundation
import Shared
import UIKit
import UserNotifications

/// Journey alerts as iOS notifications, and their actions: "Stop following", on a walk (to the
/// first stop, to another stop at a change, to the destination) "Open map", and on a faster route found at a transfer "Switch to it"; a tap opens
/// the journey. The progress goes to the Live Activity.
///
/// iOS suspends the app unless the journey reads the location, so every alert
/// still to come is also scheduled with the system, under the alert's own id. The tracker shows an
/// alert as it falls due when the app runs; one the system has already delivered is not repeated.
/// Only the latest alert stays in Notification Centre: the earlier ones are removed whenever the app
/// shows or is told of a newer one (one delivered while it is suspended waits for that).
final class JourneyNotifications: NSObject, JourneyNotifier, UNUserNotificationCenterDelegate {
    static let shared = JourneyNotifications()

    private enum Category {
        static let alert = "JOURNEY_ALERT"
        static let walk = "JOURNEY_WALK"
        static let fasterRoute = "JOURNEY_FASTER_ROUTE"
        static let info = "JOURNEY_INFO"
    }

    private enum Action {
        static let stop = "JOURNEY_STOP"
        static let navigate = "JOURNEY_NAVIGATE"
        static let switchRoute = "JOURNEY_SWITCH"
    }

    private static let prefix = "journey."
    private let center = UNUserNotificationCenter.current()
    private let clock = SystemClockFormatter()
    /// What is scheduled now, by notification id, so an unchanged schedule is not redone each tick.
    private var scheduled: [String: Int64] = [:]

    override private init() {
        super.init()
    }

    /// Call at launch, before the app finishes launching, so a tap that launched it is delivered.
    func register() {
        center.delegate = self
        let stop = UNNotificationAction(identifier: Action.stop, title: L("journey_stop_button"))
        let openMap = UNNotificationAction(identifier: Action.navigate, title: L("journey_action_open_map"), options: [.foreground])
        let switchRoute = UNNotificationAction(identifier: Action.switchRoute, title: L("journey_action_switch"))
        center.setNotificationCategories([
            UNNotificationCategory(identifier: Category.alert, actions: [stop], intentIdentifiers: []),
            UNNotificationCategory(identifier: Category.walk, actions: [openMap, stop], intentIdentifiers: []),
            UNNotificationCategory(identifier: Category.fasterRoute, actions: [switchRoute, stop], intentIdentifiers: []),
            UNNotificationCategory(identifier: Category.info, actions: [], intentIdentifiers: []),
        ])
    }

    // MARK: JourneyNotifier

    func show(journey: TrackedJourney, alert: any JourneyAlert) {
        let id = Self.identifier(journey, alert)
        // Scheduled with the system for a time now passed: the system shows it, or already has, and
        // the user may have opened or cleared it since. Either way it is not posted again, but it
        // still replaces the alerts before it.
        let dueBySystem = scheduled[id].map { $0 <= Int64(Date().timeIntervalSince1970 * 1000) } ?? false
        let content = content(for: alert)
        center.getDeliveredNotifications { [center] delivered in
            Self.removeAlerts(except: id, from: delivered, center: center)
            guard !dueBySystem else { return }
            // Delivered by the system while the app was suspended: already seen.
            guard !delivered.contains(where: { $0.request.identifier == id }) else { return }
            center.removePendingNotificationRequests(withIdentifiers: [id])
            center.add(UNNotificationRequest(identifier: id, content: content, trigger: nil))
        }
    }

    /// Takes down the journey alerts delivered before the one with [id], which replaces them.
    private static func removeAlerts(except id: String, from delivered: [UNNotification], center: UNUserNotificationCenter) {
        let earlier = delivered.map(\.request.identifier).filter { $0.hasPrefix(prefix) && $0 != id }
        if !earlier.isEmpty { center.removeDeliveredNotifications(withIdentifiers: earlier) }
    }

    func updateProgress(progress: JourneyProgress) {
        if #available(iOS 16.2, *) {
            JourneyLiveActivity.shared.update(progress: progress, clock: clock)
        }
    }

    func scheduleUpcoming(journey: TrackedJourney, upcoming: [ScheduledAlert]) {
        let wanted = Dictionary(upcoming.map { (Self.identifier(journey, $0.alert), $0.atMillis) }, uniquingKeysWith: { first, _ in first })
        guard wanted != scheduled else { return }
        // Those gone or moved by a delay; the rest stay scheduled as they are.
        let changed = scheduled.filter { wanted[$0.key] != $0.value }.map(\.key)
        center.removePendingNotificationRequests(withIdentifiers: changed)
        let now = Date().timeIntervalSince1970
        for item in upcoming {
            let id = Self.identifier(journey, item.alert)
            guard scheduled[id] != item.atMillis else { continue }
            let seconds = max(1, Double(item.atMillis) / 1000 - now)
            let trigger = UNTimeIntervalNotificationTrigger(timeInterval: seconds, repeats: false)
            center.add(UNNotificationRequest(identifier: id, content: content(for: item.alert), trigger: trigger))
        }
        scheduled = wanted
    }

    func end(journey: TrackedJourney, clearAlerts: Bool) {
        // Only this journey's: by the time the lists arrive the next journey may have scheduled its own.
        let prefix = Self.idPrefix(journey)
        // Those known to be scheduled go at once; the system's list then catches any from an
        // earlier run of the app.
        let known = scheduled.keys.filter { $0.hasPrefix(prefix) }
        if !known.isEmpty { center.removePendingNotificationRequests(withIdentifiers: known) }
        center.getPendingNotificationRequests { [center] requests in
            center.removePendingNotificationRequests(
                withIdentifiers: requests.map(\.identifier).filter { $0.hasPrefix(prefix) }
            )
        }
        if clearAlerts {
            center.getDeliveredNotifications { [center] delivered in
                center.removeDeliveredNotifications(
                    withIdentifiers: delivered.map(\.request.identifier).filter { $0.hasPrefix(prefix) }
                )
            }
        }
        scheduled = [:]
        if #available(iOS 16.2, *) {
            JourneyLiveActivity.shared.end(immediately: clearAlerts)
        }
    }

    /// One per alert of one followed journey: following the same trip again later is a new journey,
    /// whose alerts must not be taken for the ones already delivered.
    private static func identifier(_ journey: TrackedJourney, _ alert: any JourneyAlert) -> String {
        "\(idPrefix(journey))\(alert.id)"
    }

    private static func idPrefix(_ journey: TrackedJourney) -> String {
        "\(prefix)\(journey.startedAtMillis)."
    }

    // MARK: Content

    /// An alert's title and body; the watch says the same.
    func content(for alert: any JourneyAlert) -> UNMutableNotificationContent {
        let content = UNMutableNotificationContent()
        content.sound = .default
        content.categoryIdentifier = Category.alert
        switch onEnum(of: alert) {
        case let .departingSoon(departing):
            // Clock times, not "in 9 minutes": a delivered notification is never updated.
            content.title = L("journey_alert_departing", departing.lineName, clockTime(departing.departsAtMillis))
            content.body = [
                departing.stopName.map { L("journey_alert_from", $0) },
                departing.platform.map { L("journey_alert_platform", $0) },
                departing.destination.map { L("journey_alert_towards", $0) },
            ].compactMap { $0 }.joined(separator: " · ")
        case let .nextStopIsYours(next):
            content.title = L("journey_alert_next_stop", next.stopName)
            content.body = L("journey_alert_next_stop_detail")
        case let .transfer(transfer):
            content.title = L("journey_alert_transfer", transfer.lineName)
            content.body = [
                L("journey_alert_leaves_at", clockTime(transfer.departsAtMillis)),
                transfer.platform.map { L("journey_alert_platform", $0) },
            ].compactMap { $0 }.joined(separator: " · ")
            if transfer.canNavigate, let latitude = transfer.latitude, let longitude = transfer.longitude {
                content.categoryIdentifier = Category.walk
                content.userInfo = ["latitude": latitude.doubleValue, "longitude": longitude.doubleValue]
            }
        case let .fasterRoute(faster):
            if let line = faster.lineName, let departs = faster.departsAtMillis {
                content.title = L("journey_alert_faster", line, clockTime(departs.int64Value))
            } else {
                content.title = L("journey_alert_faster_walk")
            }
            content.body = [
                L("journey_alert_faster_detail", clockTime(faster.arrivesAtMillis), Int(faster.minutesSooner)),
                faster.lineName == nil ? nil : faster.stopName.map { L("journey_alert_from", $0) },
                faster.platform.map { L("journey_alert_platform", $0) },
            ].compactMap { $0 }.joined(separator: " · ")
            content.categoryIdentifier = Category.fasterRoute
        case let .walkTo(walk):
            content.title = L("journey_alert_walk", walk.name)
            content.body = L("journey_alert_walk_detail", Int(walk.minutes))
            if walk.canNavigate, let latitude = walk.latitude, let longitude = walk.longitude {
                content.categoryIdentifier = Category.walk
                content.userInfo = ["latitude": latitude.doubleValue, "longitude": longitude.doubleValue]
            }
        case .missedJourney:
            content.title = L("journey_alert_missed")
            content.body = L("journey_alert_missed_detail")
            content.categoryIdentifier = Category.info
        case let .arrived(arrived):
            content.title = L("journey_alert_arrived", arrived.destinationName)
            content.categoryIdentifier = Category.info
        }
        return content
    }

    private func clockTime(_ epochMillis: Int64) -> String {
        clock.clockText(epochMillis: epochMillis).time
    }

    // MARK: UNUserNotificationCenterDelegate

    /// Alerts show as banners while the app is open too: the user may be looking at another screen.
    /// A scheduled alert presented now replaces the ones before it.
    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        let id = notification.request.identifier
        if id.hasPrefix(Self.prefix) {
            center.getDeliveredNotifications { delivered in
                Self.removeAlerts(except: id, from: delivered, center: center)
            }
        }
        completionHandler([.banner, .list, .sound])
    }

    func userNotificationCenter(
        _: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        let info = response.notification.request.content.userInfo
        DispatchQueue.main.async {
            switch response.actionIdentifier {
            case Action.stop:
                PulseTransitIos.shared.stopFollowingJourney()
            case Action.switchRoute:
                PulseTransitIos.shared.switchToFasterRoute()
            case Action.navigate:
                if let latitude = info["latitude"] as? Double, let longitude = info["longitude"] as? Double {
                    // Navigation, as on Android; on iOS that is the walking route (`MapsApp`).
                    MapsApp.open(.navigate, latitude: latitude, longitude: longitude, name: nil)
                }
            case UNNotificationDismissActionIdentifier:
                break
            default:
                // A tap on the notification itself.
                PulseTransitIos.shared.requestOpenJourney()
            }
            completionHandler()
        }
    }
}
