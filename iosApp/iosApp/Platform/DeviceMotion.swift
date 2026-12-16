import CoreMotion
import Foundation
import Shared

/// Core Motion's activity, for on-spot mode to notice a ride sooner (docs/design/on-board.md):
/// whether the phone is in a vehicle ("automotive", above low confidence), from the motion
/// coprocessor. It needs no location, so it also works underground. Motion & Fitness is asked for
/// only from the board's explanation after "On board?" (`requestAccess`), never at launch.
final class DeviceMotion: MotionActivitySource {
    static let shared = DeviceMotion()

    private let manager = CMMotionActivityManager()
    private let queue: OperationQueue = {
        let queue = OperationQueue()
        queue.name = "DeviceMotion"
        queue.maxConcurrentOperationCount = 1
        return queue
    }()

    private var running = false

    func access() -> MotionAccess {
        guard CMMotionActivityManager.isActivityAvailable() else { return .unavailable }
        switch CMMotionActivityManager.authorizationStatus() {
        case .authorized: return .granted
        case .notDetermined: return .notAsked
        case .denied, .restricted: return .denied
        @unknown default: return .denied
        }
    }

    /// Shows the system's Motion & Fitness prompt, through a short history query, which is what
    /// asks for it; [done] runs on the main queue once it is answered, whatever the answer.
    func requestAccess(_ done: @escaping () -> Void) {
        guard access() == .notAsked else {
            done()
            return
        }
        let now = Date()
        manager.queryActivityStarting(from: now.addingTimeInterval(-60), to: now, to: queue) { _, _ in
            DispatchQueue.main.async(execute: done)
        }
    }

    func start(onVehicle: @escaping (KotlinBoolean) -> Void) {
        queue.addOperation { [self] in
            guard !running, access() == .granted else { return }
            running = true
            let report: (CMMotionActivity) -> Void = { activity in
                onVehicle(KotlinBoolean(value: activity.automotive && activity.confidence != .low))
            }
            // What the last minutes say, at once: the app may come to the front mid-ride.
            let now = Date()
            manager.queryActivityStarting(from: now.addingTimeInterval(-5 * 60), to: now, to: queue) { activities, _ in
                if let last = activities?.last { report(last) }
            }
            manager.startActivityUpdates(to: queue) { activity in
                if let activity { report(activity) }
            }
        }
    }

    func stop() {
        queue.addOperation { [self] in
            guard running else { return }
            running = false
            manager.stopActivityUpdates()
        }
    }
}
