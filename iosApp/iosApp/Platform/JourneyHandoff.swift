import Shared
import SwiftUI

/// Handoff of a followed journey between the user's devices: while one is followed here the
/// system offers it on their other devices, and one continued here goes to the shared
/// `JourneyHandoff`, from which the board follows it on. The payload and what the receiving
/// device does with it are shared with Android (`JourneyHandoff`, `JourneyAlertsViewModel`).
/// The activity type is declared in the Info.plist (`NSUserActivityTypes`).
enum JourneyHandoffActivity {
    static let type = "com.homieapps.pulsetransit.journey"
}

extension View {
    /// Offers `journey` (the followed one, or none) to the user's other devices, and takes one
    /// continued from them.
    func journeyHandoff(_ journey: TrackedJourney?) -> some View {
        let key = JourneyHandoff.companion.KEY
        return userActivity(JourneyHandoffActivity.type, element: journey) { journey, activity in
            activity.title = L("journey_following", journey.trip.destinationName)
            activity.isEligibleForHandoff = true
            activity.isEligibleForSearch = false
            activity.userInfo = [key: JourneyHandoff.companion.encode(journey: journey)]
            activity.requiredUserInfoKeys = [key]
        }
        .onContinueUserActivity(JourneyHandoffActivity.type) { activity in
            guard let payload = activity.userInfo?[key] as? String else { return }
            _ = JourneyHandoffIos.shared.continueJourney(payload: payload)
        }
    }
}
