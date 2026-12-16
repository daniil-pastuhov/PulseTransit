import Shared
import SwiftUI

// The on-board views, the counterpart of Android's OnBoardViews.kt (docs/design/on-board.md): the
// "Which line are you on?" sheet, the ride in place of the nearest stop, and routes read from on board.

/// "Which line are you on?": the lines that fit, best first, or one asked about alone; "Other
/// line…" lists what left nearby. Dismissing it declines.
struct RideQuestionSheet: View {
    let question: RideQuestion
    let onPick: (RideCandidate) -> Void
    let onOtherLines: () -> Void
    let onBack: () -> Void
    let onDecline: () -> Void

    var body: some View {
        TimelineView(.periodic(from: .now, by: 15)) { timeline in
            let nowMillis = Int64(timeline.date.timeIntervalSince1970 * 1000)
            ScrollView {
                VStack(alignment: .leading, spacing: 0) {
                    content(nowMillis: nowMillis)
                    Button(L("ride_not_on_transport"), action: onDecline)
                        .accessibilityIdentifier("ride.decline")
                        .font(.pulse(.body, weight: .semibold))
                        .frame(maxWidth: .infinity)
                        .padding(.top, FjordTokens.space3)
                }
                .padding(.horizontal, 24)
                .padding(.vertical, 20)
            }
        }
        .background(Palette.surface.ignoresSafeArea())
    }

    @ViewBuilder
    private func content(nowMillis: Int64) -> some View {
        switch onEnum(of: question) {
        case .searching:
            header(L("ride_question_title"), L("ride_question_searching"))
            ProgressView().frame(maxWidth: .infinity).padding(.vertical, FjordTokens.space5)
            OtherLineRow(action: onOtherLines)
        case let .candidates(candidates):
            if candidates.single, let first = candidates.candidates.first {
                header(L("ride_question_single_title"), L("ride_question_single_body"))
                CandidateRow(candidate: first, nowMillis: nowMillis, showsChevron: false) { onPick(first) }
                HStack(spacing: FjordTokens.space2) {
                    Button { onPick(first) } label: {
                        Label(L("ride_yes"), systemImage: "checkmark").frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.borderedProminent)
                    .accessibilityIdentifier("ride.yes")
                    Button(action: onOtherLines) {
                        Text(L("ride_another_line")).frame(maxWidth: .infinity)
                    }
                    .buttonStyle(.bordered)
                    .accessibilityIdentifier("ride.anotherLine")
                }
                .font(.pulse(.body, weight: .semibold))
                .controlSize(.large)
                .padding(.top, FjordTokens.space3)
            } else {
                header(L("ride_question_title"), L("ride_question_body"))
                ForEach(Array(candidates.candidates.enumerated()), id: \.offset) { index, candidate in
                    if index > 0 { Divider() }
                    CandidateRow(candidate: candidate, nowMillis: nowMillis) { onPick(candidate) }
                }
                Divider()
                OtherLineRow(action: onOtherLines)
            }
        case .noneFits:
            header(L("ride_question_title"), L("ride_question_body"))
            VStack(spacing: 4) {
                Text(L("ride_none_title")).font(.pulse(.headline)).foregroundColor(Palette.textPrimary)
                Text(L("ride_none_body")).font(.pulse(.subheadline)).foregroundColor(Palette.textSecondary)
                    .multilineTextAlignment(.center)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, FjordTokens.space4)
            OtherLineRow(action: onOtherLines)
        case let .otherLines(other):
            header(L("ride_other_title"), L("ride_other_body"))
            if other.isLoading {
                ProgressView().frame(maxWidth: .infinity).padding(.vertical, FjordTokens.space5)
            } else if other.calls.isEmpty {
                Text(L("ride_other_empty"))
                    .font(.pulse(.subheadline))
                    .foregroundColor(Palette.textSecondary)
                    .padding(.vertical, FjordTokens.space4)
            } else {
                ForEach(Array(other.calls.enumerated()), id: \.offset) { index, call in
                    if index > 0 { Divider() }
                    CandidateRow(candidate: call, nowMillis: nowMillis, leadingTime: true) { onPick(call) }
                }
            }
            Button(action: onBack) {
                Label(L("ride_back"), systemImage: "chevron.backward")
            }
            .accessibilityIdentifier("ride.back")
            .font(.pulse(.body, weight: .semibold))
            .padding(.top, FjordTokens.space2)
        }
    }

    private func header(_ title: String, _ body: String) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.pulse(.title2, weight: .bold))
                .foregroundColor(Palette.textPrimary)
                .accessibilityAddTraits(.isHeader)
                .accessibilityIdentifier("ride.question")
            Text(body).font(.pulse(.subheadline)).foregroundColor(Palette.textSecondary)
        }
        .padding(.bottom, FjordTokens.space3)
    }
}

/// A line the user may be on: pill, destination, and where and when it left ("Left Jernbanetorget 19:41").
private struct CandidateRow: View {
    let candidate: RideCandidate
    let nowMillis: Int64
    var showsChevron = true
    var leadingTime = false
    let action: () -> Void

    var body: some View {
        let departure = candidate.departure
        let time = isoClockTime(departure.expectedTime)
        let left = DepartureCountdownKt.departureClock(time: departure.expectedTime, nowMillis: nowMillis).map { $0.epochMillis <= nowMillis } ?? false
        let detail = leadingTime
            ? candidate.stopName
            : L(left ? "ride_left_stop" : "ride_at_stop", candidate.stopName, time)
        Button(action: action) {
            HStack(spacing: FjordTokens.space3) {
                if leadingTime {
                    Text(time)
                        .font(.pulse(.body, weight: .semibold))
                        .monospacedDigit()
                        .reservingWidth(of: "00:00")
                }
                LinePill(line: departure.line, mode: departure.transportMode)
                VStack(alignment: .leading, spacing: 2) {
                    Text(departure.destination)
                        .font(.pulse(.body, weight: .semibold))
                        .foregroundColor(Palette.textPrimary)
                        .lineLimit(1)
                    Text(detail).font(.pulse(.subheadline)).foregroundColor(Palette.textSecondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                if showsChevron {
                    Image(systemName: "chevron.forward").foregroundColor(Palette.textSecondary).accessibilityHidden(true)
                }
            }
            .frame(minHeight: 56)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("\(departure.line) \(departure.destination), \(detail)")
        .accessibilityAddTraits(.isButton)
        .accessibilityIdentifier("ride.candidate")
    }
}

private struct OtherLineRow: View {
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            HStack(spacing: FjordTokens.space3) {
                Image(systemName: "magnifyingglass")
                    .foregroundColor(Palette.primary)
                    .frame(width: FjordTokens.pillW)
                VStack(alignment: .leading, spacing: 2) {
                    Text(L("ride_other_line")).font(.pulse(.body, weight: .semibold)).foregroundColor(Palette.textPrimary)
                    Text(L("ride_other_line_sub")).font(.pulse(.subheadline)).foregroundColor(Palette.textSecondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Image(systemName: "chevron.forward").foregroundColor(Palette.textSecondary).accessibilityHidden(true)
            }
            .frame(minHeight: 56)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityIdentifier("ride.otherLine")
    }
}

/// The ride in place of the nearest stop: line and destination, "I got off", then its stops from
/// where the user got on, the passed ones dimmed and the next one marked, with the stops where a
/// destination's best route gets off tagged (`getOffFor`: stop index to destination names).
struct RidePanel: View {
    let ride: Ride
    let nextIndex: Int?
    let getOffFor: [Int: [String]]
    let isLive: Bool
    let onGotOff: () -> Void
    @Environment(\.colorScheme) private var colorScheme

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: FjordTokens.space3) {
                LinePill(line: ride.line, mode: ride.transportMode)
                VStack(alignment: .leading, spacing: 2) {
                    Text(ride.destination)
                        .font(.pulse(role: FjordTokens.typeTitle, relativeTo: .title3))
                        .foregroundColor(Palette.textPrimary)
                        .lineLimit(1)
                        .accessibilityAddTraits(.isHeader)
                    Label(L(isLive ? "ride_on_board_live" : "ride_on_board"), systemImage: isLive ? "dot.radiowaves.left.and.right" : "clock")
                        .font(.pulse(.caption))
                        .foregroundColor(Palette.textSecondary)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Button(action: onGotOff) {
                    Label(L("ride_got_off"), systemImage: "rectangle.portrait.and.arrow.right")
                        .font(.pulse(.subheadline, weight: .semibold))
                }
                .buttonStyle(.borderless)
                .accessibilityIdentifier("ride.gotOff")
            }
            Divider().padding(.vertical, FjordTokens.space2)
            TimelineView(.periodic(from: .now, by: 15)) { timeline in
                let nowMillis = Int64(timeline.date.timeIntervalSince1970 * 1000)
                ScrollViewReader { proxy in
                    ScrollView {
                        LazyVStack(alignment: .leading, spacing: 0) {
                            let from = Int(ride.fromIndex)
                            ForEach(from ..< ride.stops.count, id: \.self) { index in
                                row(index: index, from: from, nowMillis: nowMillis).id(index)
                            }
                        }
                    }
                    // Keeps the next stop in view as the ride goes on, with the stop before it above.
                    .onAppear { scroll(proxy) }
                    .onChange(of: nextIndex) { _ in withAnimation { scroll(proxy) } }
                }
            }
        }
        .padding(.horizontal, FjordTokens.space4)
        .padding(.vertical, FjordTokens.space3)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .top)
        .background(
            RoundedRectangle(cornerRadius: FjordTokens.radiusLg)
                .fill(Palette.surface)
                .shadow(color: colorScheme == .dark ? .clear : .black.opacity(0.08), radius: 2, y: 1)
        )
        .padding(6)
    }

    private func scroll(_ proxy: ScrollViewProxy) {
        guard let nextIndex else { return }
        proxy.scrollTo(max(Int(ride.fromIndex), nextIndex - 1), anchor: .top)
    }

    private func row(index: Int, from: Int, nowMillis: Int64) -> some View {
        let stop = ride.stops[index]
        let isPast = nextIndex.map { index < $0 } ?? false
        let isNext = index == nextIndex
        let isLast = index == ride.stops.count - 1
        var detail: String?
        if index == from && isPast {
            detail = L("ride_you_got_on", isoClockTime(stop.expectedDepartureTime ?? stop.expectedTime))
        } else if isNext {
            let minutes = DepartureDetailsKt.minutesUntil(time: stop.expectedTime, nowMillis: nowMillis)?.int64Value ?? 0
            detail = minutes <= 0 ? L("ride_next_stop_now") : L("ride_next_stop_in", Int(minutes))
        } else if isLast {
            detail = L("ride_last_stop")
        }
        return RideStopRow(
            time: isoClockTime(stop.expectedTime),
            name: stop.name,
            detail: detail,
            getOffFor: getOffFor[index] ?? [],
            isFirst: index == from,
            isLast: isLast,
            isPast: isPast,
            isNext: isNext,
            isCancelled: stop.isCancelled,
            railColor: Palette.transport(ride.transportMode)
        )
    }
}

private struct RideStopRow: View {
    let time: String
    let name: String
    let detail: String?
    let getOffFor: [String]
    let isFirst: Bool
    let isLast: Bool
    let isPast: Bool
    let isNext: Bool
    let isCancelled: Bool
    let railColor: Color

    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            Text(time)
                .font(.pulse(.subheadline, weight: .semibold))
                .monospacedDigit()
                .reservingWidth(of: "00:00")
                .padding(.top, 10)
                .padding(.trailing, FjordTokens.space2)
            // The rail: the line's colour, a dot per stop, filled at the next one.
            ZStack(alignment: .top) {
                VStack(spacing: 0) {
                    Rectangle().fill(isFirst ? Color.clear : railColor).frame(width: 3, height: 14)
                    Rectangle().fill(isLast ? Color.clear : railColor).frame(width: 3)
                }
                Circle()
                    .strokeBorder(railColor, lineWidth: isNext ? 0 : 3)
                    .background(Circle().fill(isNext ? railColor : Palette.surface))
                    .frame(width: isNext ? 16 : 14, height: isNext ? 16 : 14)
                    .padding(.top, 7)
            }
            .frame(width: 24)
            VStack(alignment: .leading, spacing: 2) {
                Text(name)
                    .font(.pulse(.body, weight: isNext ? .bold : .semibold))
                    .strikethrough(isCancelled)
                    .foregroundColor(isNext ? Palette.onPrimaryContainer : Palette.textPrimary)
                if let detail {
                    Text(detail)
                        .font(.pulse(.caption))
                        .foregroundColor(isNext ? Palette.onPrimaryContainer : Palette.textSecondary)
                }
                if !getOffFor.isEmpty {
                    Label(L("ride_get_off_here", getOffFor.joined(separator: ", ")), systemImage: "rectangle.portrait.and.arrow.right")
                        .font(.pulse(.caption, weight: .semibold))
                        .foregroundColor(isNext ? Palette.textPrimary : Palette.onPrimaryContainer)
                        .padding(.horizontal, FjordTokens.space2)
                        .padding(.vertical, 2)
                        .background(
                            RoundedRectangle(cornerRadius: FjordTokens.radiusSm)
                                .fill(isNext ? Palette.surface : Palette.primaryContainer)
                        )
                        .padding(.top, 4)
                }
            }
            .padding(.horizontal, isNext ? FjordTokens.space3 : 0)
            .padding(.vertical, isNext ? FjordTokens.space2 : 8)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: FjordTokens.radiusMd)
                    .fill(isNext ? Palette.primaryContainer : Color.clear)
            )
            .padding(.leading, FjordTokens.space2)
            .padding(.bottom, FjordTokens.space2)
        }
        .opacity(isPast ? 0.55 : 1)
        .accessibilityElement(children: .combine)
    }
}

/// "Routes from on board" with the ride's line, over the route cards while riding.
struct RideRoutesLabel: View {
    let ride: Ride

    var body: some View {
        HStack(spacing: FjordTokens.space2) {
            LinePill(line: ride.line, mode: ride.transportMode, small: true)
            Text(L("ride_routes_from"))
                .font(.pulse(.subheadline, weight: .semibold))
                .foregroundColor(Palette.textSecondary)
        }
        .padding(.horizontal, 10)
        .padding(.top, 6)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("ride.routesFrom")
    }
}

/// One route from on board: when to get off ("Next stop" or "Stay on" under it), "Off at Grønland",
/// what follows, then how long until arrival and when.
struct OnBoardTripRow: View {
    let trip: TripInfo
    let route: OnBoardRoute
    let isFirst: Bool

    var body: some View {
        let arrival = trip.expectedEndTime.map(isoClockTime) ?? "--:--"
        let after = trip.doCopy(
            destinationName: trip.destinationName,
            expectedStartTime: trip.expectedStartTime,
            expectedEndTime: trip.expectedEndTime,
            lineName: trip.lineName,
            durationMinutes: trip.durationMinutes,
            originName: trip.originName,
            legs: route.after
        )
        HStack(spacing: 12) {
            VStack(alignment: .leading, spacing: 0) {
                Text(isoClockTime(route.getOffTime))
                    .font(isFirst ? .pulse(role: FjordTokens.typeCountdown, relativeTo: .title3) : .pulse(.headline))
                    .foregroundColor(isFirst ? Palette.routeAccent : Palette.onRoute)
                Text(L(route.staysOn ? "ride_stay_on" : "ride_next_stop")).font(.pulse(.caption))
            }
            VStack(alignment: .leading, spacing: 2) {
                Label(L("ride_off_at", route.getOffName), systemImage: "rectangle.portrait.and.arrow.right")
                    .font(.pulse(.subheadline, weight: .semibold))
                    .lineLimit(1)
                if after.legs.contains(where: { $0.lineName != nil || $0.durationMinutes > 0 }) {
                    TripLegs(trip: after, color: Palette.onRoute, maxLines: 1)
                } else {
                    Text(L("ride_then_arrive")).font(.pulse(.subheadline))
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            VStack(alignment: .trailing, spacing: 0) {
                TimelineView(.periodic(from: .now, by: 15)) { timeline in
                    let nowMillis = Int64(timeline.date.timeIntervalSince1970 * 1000)
                    if let end = trip.expectedEndTime, let minutes = DepartureDetailsKt.minutesUntil(time: end, nowMillis: nowMillis) {
                        Text(tripDuration(Int32(max(0, minutes.int64Value)))).font(.pulse(.subheadline, weight: .semibold))
                    }
                }
                Text(L("route_arrival", arrival)).font(.pulse(.caption))
            }
        }
        .foregroundColor(Palette.onRoute)
        .padding(.horizontal, 16)
        .padding(.vertical, 8)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(L("ride_route_description", route.getOffName, isoClockTime(route.getOffTime), arrival))
        .accessibilityIdentifier("ride.route")
    }
}
