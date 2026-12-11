import Shared
import SwiftUI

/// A nearby stop's `distance` ("350 m", or "About 350 m") with its `direction` beside it, the
/// counterpart of Android's StopDistance: an arrow turned towards the stop from the top of the screen
/// while a heading is trusted, else the compass point in words ("350 m north-east"), else the
/// distance alone. A screen reader hears the direction in words either way. Which one is shown is
/// the shared `StopDirectionTracker`'s decision, never this view's.
struct StopDistanceView: View {
    let distance: String
    let direction: (any StopDirection)?

    var body: some View {
        if let direction {
            switch onEnum(of: direction) {
            case let .toward(toward):
                Text(L("distance_toward", distance, toward.point.label)).lineLimit(1)
            case let .arrow(arrow):
                HStack(spacing: FjordTokens.space1) {
                    Text(distance).lineLimit(1)
                    DirectionArrow(degrees: Int(arrow.relativeDegrees))
                }
                .accessibilityElement(children: .ignore)
                .accessibilityLabel(stopDistanceDescription(distance: distance, direction: direction))
            }
        } else {
            Text(distance).lineLimit(1)
        }
    }
}

/// What a screen reader says for a stop's distance and direction: "350 m north-east", with where
/// the arrow points when one is shown ("350 m north-east, ahead to the right").
func stopDistanceDescription(distance: String, direction: (any StopDirection)?) -> String {
    guard let direction else { return distance }
    switch onEnum(of: direction) {
    case let .toward(toward): return L("distance_toward", distance, toward.point.label)
    case let .arrow(arrow): return L("stop_direction_arrow", distance, arrow.point.label, arrow.relative.label)
    }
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

extension CompassPoint {
    /// The compass point in words, as said after a distance: "north-east".
    var label: String {
        switch self {
        case .north: L("compass_north")
        case .northEast: L("compass_north_east")
        case .east: L("compass_east")
        case .southEast: L("compass_south_east")
        case .south: L("compass_south")
        case .southWest: L("compass_south_west")
        case .west: L("compass_west")
        case .northWest: L("compass_north_west")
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
