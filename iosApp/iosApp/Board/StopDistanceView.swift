import Shared
import SwiftUI

/// A nearby stop's `distance` ("350 m", or "About 350 m") with the arrow of its `direction` beside
/// it, turned towards the stop from the top of the screen; the distance alone without one. The
/// counterpart of Android's StopDistance. A screen reader hears where the arrow points in words.
/// Whether there is an arrow is the shared `StopDirectionTracker`'s decision, never this view's.
struct StopDistanceView: View {
    let distance: String
    let direction: StopDirection?

    var body: some View {
        if let direction {
            HStack(spacing: FjordTokens.space1) {
                Text(distance).lineLimit(1)
                DirectionArrow(degrees: Int(direction.relativeDegrees))
            }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel(stopDistanceDescription(distance: distance, direction: direction))
        } else {
            Text(distance).lineLimit(1)
        }
    }
}

/// What a screen reader says for a stop's distance and direction: the distance, and where the arrow
/// points when one is shown ("350 m, ahead to the right").
func stopDistanceDescription(distance: String, direction: StopDirection?) -> String {
    guard let direction else { return distance }
    return L("stop_direction_arrow", distance, direction.relative.label)
}

/// An arrow `degrees` clockwise from straight up, turning the short way round as it changes.
private struct DirectionArrow: View {
    let degrees: Int
    /// Kept unwrapped, so going from 170 to -170 turns 20 degrees rather than 340.
    @State private var angle: Double?

    var body: some View {
        // In the font of the distance beside it.
        Image(systemName: "arrow.up")
            .rotationEffect(.degrees(angle ?? Double(degrees)))
            .onChange(of: degrees) { target in
                let from = angle ?? Double(degrees)
                let delta = (Double(target) - from).truncatingRemainder(dividingBy: 360)
                let turn = delta > 180 ? delta - 360 : (delta <= -180 ? delta + 360 : delta)
                withAnimation(.easeInOut(duration: 0.3)) { angle = from + turn }
            }
    }
}

extension RelativeDirection {
    /// Where the arrow points, in words, for a screen reader: "ahead to the right".
    var label: String {
        switch self {
        case .ahead: L("relative_ahead")
        case .aheadRight: L("relative_ahead_right")
        case .right: L("relative_right")
        case .behindRight: L("relative_behind_right")
        case .behind: L("relative_behind")
        case .behindLeft: L("relative_behind_left")
        case .left: L("relative_left")
        case .aheadLeft: L("relative_ahead_left")
        }
    }
}
