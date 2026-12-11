import CoreLocation
import Foundation
import Shared
import UIKit

/// The compass, for the arrow beside a nearby stop's distance in on-spot mode: CoreLocation's
/// heading updates, only between `start` and `stop`. Whether a reading can be trusted is the shared
/// `StopDirectionTracker`'s decision; this only reports what CoreLocation says.
///
/// The heading is that of the top of the screen as the user sees it, so `headingOrientation`
/// follows the interface orientation. iOS's own calibration screen is never asked for: it would
/// cover the board unasked, and an uncalibrated compass only means the board says the direction in
/// words rather than with an arrow.
final class DeviceCompass: NSObject, CompassSource, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var onHeading: ((KotlinDouble, KotlinDouble) -> Void)?

    override init() {
        super.init()
        manager.delegate = self
        manager.headingFilter = 1
    }

    func start(latitude _: Double, longitude _: Double, onHeading: @escaping (KotlinDouble, KotlinDouble) -> Void) {
        // CoreLocation corrects to true north itself, from its own fix.
        DispatchQueue.main.async { [self] in
            guard CLLocationManager.headingAvailable() else { return } // the simulator: words only
            let running = self.onHeading != nil
            self.onHeading = onHeading
            guard !running else { return }
            updateOrientation()
            NotificationCenter.default.addObserver(
                self, selector: #selector(orientationChanged), name: UIDevice.orientationDidChangeNotification, object: nil
            )
            manager.startUpdatingHeading()
        }
    }

    func stop() {
        DispatchQueue.main.async { [self] in
            guard onHeading != nil else { return }
            onHeading = nil
            NotificationCenter.default.removeObserver(self, name: UIDevice.orientationDidChangeNotification, object: nil)
            manager.stopUpdatingHeading()
        }
    }

    @objc private func orientationChanged() {
        // The interface turns after the device does: read it once it has.
        DispatchQueue.main.async { [self] in updateOrientation() }
    }

    private func updateOrientation() {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
            .first { $0.activationState == .foregroundActive }
        // The interface's landscape left is the device's landscape right, and the other way round.
        switch scene?.interfaceOrientation {
        case .portraitUpsideDown: manager.headingOrientation = .portraitUpsideDown
        case .landscapeLeft: manager.headingOrientation = .landscapeRight
        case .landscapeRight: manager.headingOrientation = .landscapeLeft
        default: manager.headingOrientation = .portrait
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateHeading heading: CLHeading) {
        // A negative true heading (no location access) or accuracy says the reading is not to be trusted.
        let valid = heading.trueHeading >= 0 && heading.headingAccuracy >= 0
        onHeading?(KotlinDouble(value: heading.trueHeading), KotlinDouble(value: valid ? heading.headingAccuracy : -1))
    }

    func locationManagerShouldDisplayHeadingCalibration(_ manager: CLLocationManager) -> Bool { false }
}
