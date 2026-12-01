import Shared
import StoreKit
import UIKit

/// The App Store's rating prompt, asked for when the shared `ReviewPrompter` finds the time right:
/// after several days of use, on a day the board has worked. iOS decides whether it shows.
enum ReviewPrompt {
    /// How long the board is on screen before anything is asked.
    static let delaySeconds: Double = 20

    @MainActor
    static func askIfDue() {
        // Never in the UI tests or the scripted tour the store previews are recorded from.
        let defaults = UserDefaults.standard
        guard !defaults.bool(forKey: "PTUITest"), !defaults.bool(forKey: "PTDemo") else { return }
        guard AppNudges.shared.reviewPromptDue() else { return }
        let scenes = UIApplication.shared.connectedScenes
        guard let scene = scenes.first(where: { $0.activationState == .foregroundActive }) as? UIWindowScene else { return }
        AppNudges.shared.reviewPromptAsked()
        if #available(iOS 16.0, *) {
            AppStore.requestReview(in: scene)
        } else {
            SKStoreReviewController.requestReview(in: scene)
        }
    }
}

/// "Send feedback" in Settings: an email in the user's mail app, with the version and device filled in.
enum FeedbackMail {
    @MainActor
    static func open() {
        let version = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? ""
        let device = "\(UIDevice.current.systemName) \(UIDevice.current.systemVersion), \(modelIdentifier())"
        guard let url = URL(string: Feedback.shared.mailto(appVersion: version, device: device)) else { return }
        UIApplication.shared.open(url)
    }

    /// The hardware model, e.g. "iPhone17,1"; `UIDevice.model` only says "iPhone".
    private static func modelIdentifier() -> String {
        var info = utsname()
        uname(&info)
        return withUnsafePointer(to: &info.machine) {
            $0.withMemoryRebound(to: CChar.self, capacity: Int(_SYS_NAMELEN)) { String(cString: $0) }
        }
    }
}
