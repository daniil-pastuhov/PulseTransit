import Shared
import SwiftUI

/// A route whose details are open, captured at the tap, with its destination's id. The details
/// follow refreshes through `currentTrip`, and keep this trip once a refresh no longer has it.
struct TripSelection: Identifiable {
    let destinationId: String
    let trip: TripInfo
    var id: String { destinationId }
}

/// A route's every leg, opened by tapping a fastest route: the board fits it on one line. Each ride
/// has its line, which way it heads, the platform, live times and delays; walks have their time and
/// distance, and waits between rides are shown. The stops each ride passes are fetched with
/// `loadLegStops` while the sheet is open, and listed on request. Under the header is the journey
/// alerts button, and the rationale it opens. While the trip is under way, a "Now" card says where
/// it is, and its legs show which one it is on. Each walk hands where it leads to the map app as
/// `mapAction` says (a pin or the walking route); choosing another from its menu calls
/// `onChooseMapAction`, which keeps it for every details sheet. With `onFilterOutLine`, each ride's menu filters its line out: the sheet
/// closes, since its route may no longer be offered, and the screen offers Undo. As on Android.
struct TripDetailsView: View {
    let trip: TripInfo
    let showDelays: Bool
    let showMessages: Bool
    let loadLegStops: (TripLeg) async -> [JourneyStop]
    @ObservedObject var journey: JourneyAlertsModel
    /// What a walk's map button does: the board's `UiState.mapAction`.
    let mapAction: MapAction
    /// Keeps an action chosen from a walk's menu (`StopBoardViewModel.chooseMapAction`).
    let onChooseMapAction: (MapAction) -> Void
    var onFilterOutLine: ((String) -> Void)? = nil

    @Environment(\.dismiss) private var dismiss
    /// By leg index; a leg missing from it is still loading.
    @State private var legStops: [Int: [JourneyStop]] = [:]
    /// Bumped by every tap inside, so only an untouched sheet closes itself.
    @State private var interactions = 0

    /// How long the details stay open untouched, as for a departure's.
    private static let autoCloseNanoseconds: UInt64 = 120 * 1_000_000_000

    var body: some View {
        NavigationView {
            TimelineView(.periodic(from: .now, by: 1)) { timeline in
                let nowMillis = Int64(timeline.date.timeIntervalSince1970 * 1000)
                // Where the trip is, while it is under way; the same live times a followed journey goes by.
                let progress = JourneyPosition.shared.underWay(trip: trip, legStops: kotlinLegStops, nowMillis: nowMillis)
                ScrollView {
                    VStack(alignment: .leading, spacing: 8) {
                        TripHeader(trip: trip, nowMillis: nowMillis)
                            .padding(.bottom, 8)
                        if let progress {
                            TripProgressCard(progress: progress)
                                .padding(.bottom, 8)
                        }
                        JourneyNotifyButton(model: journey, trip: trip)
                            .padding(.bottom, 8)
                        ForEach(shownLegs, id: \.self) { index in
                            legState(leg(at: index, nowMillis: nowMillis), index: index, progress: progress)
                        }
                    }
                    .padding(.horizontal, 20)
                    .padding(.vertical, 12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                }
            }
            .foregroundColor(Palette.textPrimary)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button(L("back")) { dismiss() }
                        .accessibilityIdentifier("tripDetails.close")
                }
            }
        }
        .navigationViewStyle(.stack)
        .sheet(isPresented: rationaleShown) {
            JourneyRationaleView(
                onChoice: { journey.choose($0) },
                onDismiss: { journey.viewModel.onRationaleDismiss() }
            )
        }
        .onAppear { journey.refreshPermissions() }
        // Keyed by the journeys ridden, so a refresh of the same route keeps its stops.
        .task(id: TripDetailsKt.tripKey(trip: trip)) {
            legStops = [:]
            await withTaskGroup(of: (Int, [JourneyStop]).self) { group in
                for (index, leg) in trip.legs.enumerated() where leg.serviceJourneyId != nil {
                    group.addTask { (index, await loadLegStops(leg)) }
                }
                for await (index, stops) in group where !Task.isCancelled {
                    legStops[index] = stops
                }
            }
        }
        // The rationale counts as using the details, so they do not close under it.
        .task(id: interactions + (journey.state.rationaleFor == nil ? 0 : 1_000_000)) {
            try? await Task.sleep(nanoseconds: Self.autoCloseNanoseconds)
            if !Task.isCancelled { dismiss() }
        }
    }

    private var rationaleShown: Binding<Bool> {
        Binding(
            get: { journey.state.rationaleFor != nil },
            set: { shown in if !shown { journey.viewModel.onRationaleDismiss() } }
        )
    }

    /// The loaded stops as Kotlin wants them.
    private var kotlinLegStops: [KotlinInt: [JourneyStop]] {
        Dictionary(uniqueKeysWithValues: legStops.map { (KotlinInt(int: Int32($0.key)), $0.value) })
    }

    /// While the trip is under way, the leg it is on outlined and the ones it is past faded.
    @ViewBuilder
    private func legState(_ content: some View, index: Int, progress: JourneyProgress?) -> some View {
        if let progress, progress.currentLegIndex?.intValue == index {
            content
                .padding(4)
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(Palette.primary, lineWidth: 2))
        } else if progress?.isLegDone(legIndex: Int32(index)) == true {
            content.opacity(0.45)
        } else {
            content
        }
    }

    private var shownLegs: [Int] {
        trip.legs.indices.filter { trip.legs[$0].isShown }
    }

    /// Hands where the walk at `index` leads to the map app as the action given, keeping it when it
    /// was chosen from the menu; nil for a ride.
    private func openMap(forLeg index: Int) -> ((MapAction, Bool) -> Void)? {
        guard let target = TripDetailsKt.walkDestination(trip: trip, index: Int32(index)) else { return nil }
        return { action, chosen in
            interactions += 1
            if chosen { onChooseMapAction(action) }
            MapsApp.open(action, latitude: target.latitude, longitude: target.longitude, name: target.name)
        }
    }

    @ViewBuilder
    private func leg(at index: Int, nowMillis: Int64) -> some View {
        let leg = trip.legs[index]
        let endName = TripDetailsKt.legEndName(trip: trip, index: Int32(index))
        VStack(alignment: .leading, spacing: 8) {
            if let wait = TripDetailsKt.waitMinutesBefore(trip: trip, index: Int32(index)) {
                Label(L("trip_details_wait", tripDuration(wait.int32Value)), systemImage: "hourglass")
                    .font(.pulse(.subheadline))
                    .foregroundColor(Palette.textSecondary)
                    .padding(.leading, 12)
            }
            if leg.isTransit {
                RideCard(
                    leg: leg,
                    endName: endName,
                    stops: legStops[index],
                    nowMillis: nowMillis,
                    showDelays: showDelays,
                    showMessages: showMessages,
                    onInteract: { interactions += 1 },
                    onFilterOut: onFilterOutLine.map { filterOut in
                        { line in
                            filterOut(line)
                            dismiss()
                        }
                    }
                )
            } else {
                WalkRow(
                    leg: leg,
                    endName: endName,
                    map: TripDetailsKt.walkMap(trip: trip, index: Int32(index)),
                    mapAction: mapAction,
                    onMap: openMap(forLeg: index)
                )
            }
        }
    }
}

/// Where the trip is now, shown while it is under way: what to do ("On 5 to Majorstuen"), the
/// minutes to the step's next moment, how far along the trip is, and the step's live facts. As on
/// Android.
private struct TripProgressCard: View {
    let progress: JourneyProgress

    private static let clock = SystemClockFormatter()

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(L("now"))
                .font(.pulse(.caption, weight: .bold))
                .foregroundColor(Palette.primary)
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Text(JourneyProgressText.headline(progress))
                    .font(.pulse(.headline))
                    .lineLimit(2)
                Spacer(minLength: 0)
                if let minutes = progress.minutesToNext {
                    Text(L("journey_progress_in_minutes", minutes.intValue))
                        .font(.pulse(.headline))
                        .monospacedDigit()
                }
            }
            ProgressView(value: progress.elapsedFraction)
                .progressViewStyle(.linear)
                .tint(Palette.primary)
            // The arrival is in the header already.
            let facts = progress.details
                .filter { if case .arrival = onEnum(of: $0) { return false } else { return true } }
                .map { JourneyProgressText.detail($0, clock: Self.clock) }
            if !facts.isEmpty {
                Text(facts.joined(separator: " · "))
                    .font(.pulse(.subheadline))
                    .foregroundColor(Palette.textSecondary)
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 12).fill(Palette.primary.opacity(0.14)))
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("tripDetails.progress")
    }
}

/// Where to, when it leaves and arrives, how long it takes, how often it changes and how far it walks.
private struct TripHeader: View {
    let trip: TripInfo
    let nowMillis: Int64

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(L("trip_details_title", trip.destinationName))
                .font(.pulse(role: FjordTokens.typeHeadline, relativeTo: .title2))
                .fixedSize(horizontal: false, vertical: true)
            Text(times)
                .font(.pulse(.body))
                .foregroundColor(Palette.textSecondary)
            TripLegs(trip: trip)
                .padding(.top, 6)
            Text(facts)
                .font(.pulse(.subheadline))
                .foregroundColor(Palette.textSecondary)
        }
    }

    private var times: String {
        // "Leave 19:40 · 28 min · arr. 20:08"
        [
            "\(L("route_leave")) \(clockText(trip.expectedStartTime, nowMillis: nowMillis))",
            tripDuration(trip.durationMinutes),
            trip.expectedEndTime.map { L("route_arrival", clockText($0, nowMillis: nowMillis)) },
        ]
        .compactMap { $0 }
        .joined(separator: " · ")
    }

    private var facts: String {
        let changes = Int(TripDetailsKt.transferCount(trip: trip))
        let walked = Int(TripDetailsKt.walkDistanceMeters(trip: trip))
        return [
            changes == 0 ? L("trip_details_direct") : L("trip_details_changes", changes),
            walked > 0 ? L("trip_details_walk_total", walked) : nil,
        ]
        .compactMap { $0 }
        .joined(separator: " · ")
    }
}

/// A walk's time, distance and end, then its small `map` (`WalkMapView`); with `onMap`, a split
/// button that hands where it leads to the map app: `mapAction` on the button, the other in its
/// menu, where choosing it tells `onMap` it was chosen, so it becomes the button's from then on.
/// Tapping the map runs `mapAction`, as the button does.
private struct WalkRow: View {
    let leg: TripLeg
    let endName: String?
    let map: WalkMap?
    let mapAction: MapAction
    let onMap: ((MapAction, Bool) -> Void)?

    @Environment(\.dynamicTypeSize) private var typeSize

    var body: some View {
        // No spacing of its own: the map carries the gap above it, so a map that has not loaded
        // leaves none.
        VStack(alignment: .leading, spacing: 0) {
            summary
            if let map {
                let shown = MapsApp.offered(mapAction)
                let name = map.destination?.name ?? endName
                WalkMapView(
                    map: map,
                    label: name.map { L("trip_details_walk_map", $0) } ?? L("trip_details_walk_map_unnamed"),
                    actionLabel: MapSplitButton.title(shown),
                    onTap: onMap.map { open in { open(shown, false) } }
                )
                // Another walk is another map, hidden until it has loaded.
                .id(map)
                .padding(.leading, typeSize.isAccessibilitySize ? 0 : 36)
            }
            if let onMap {
                MapSplitButton(current: mapAction, onMap: onMap)
                    // Under the text beside the walk icon; at the largest sizes the whole width.
                    .padding(.leading, typeSize.isAccessibilitySize ? 0 : 36)
                    .padding(.top, 6)
            }
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 4)
    }

    private var summary: some View {
        HStack(spacing: 12) {
            Image(systemName: "figure.walk").font(.pulse(.headline)).foregroundColor(Palette.textSecondary).accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(
                    [L("trip_details_walk", Int(leg.durationMinutes)), leg.distanceMeters > 0 ? "\(leg.distanceMeters) m" : nil]
                        .compactMap { $0 }
                        .joined(separator: " · ")
                )
                if let endName {
                    Text(L("trip_details_to_place", endName))
                        .font(.pulse(.subheadline))
                        .foregroundColor(Palette.textSecondary)
                        .lineLimit(1)
                }
            }
        }
        .accessibilityElement(children: .combine)
    }
}

/// `current` as a tonal button joined to a chevron whose menu offers the other map actions, as on
/// Android. A tap on the button performs its action (a long press opens the menu too); one chosen
/// from the menu is performed and kept. The label wraps rather than shrinking away when the row is
/// narrow or the text large, and both halves keep one height.
private struct MapSplitButton: View {
    let current: MapAction
    let onMap: (MapAction, Bool) -> Void

    /// The tonal pill's own height; the tap target adds to it.
    @ScaledMetric(relativeTo: .subheadline) private var height: CGFloat = 36

    var body: some View {
        let shown = MapsApp.offered(current)
        let others = MapsApp.actions.filter { $0 != shown }
        HStack(spacing: 2) {
            Menu {
                items(others)
            } label: {
                Label {
                    Text(Self.title(shown)).fixedSize(horizontal: false, vertical: true)
                } icon: {
                    Image(systemName: Self.symbol(shown))
                }
                .font(.pulse(.subheadline, weight: .semibold))
                .padding(.leading, 12)
                .padding(.trailing, 14)
                .padding(.vertical, 6)
                .segment(height: height, leading: height / 2, trailing: 4)
            } primaryAction: {
                onMap(shown, false)
            }
            // A menu keeps the label it was first drawn with; a new action is a new button.
            .id(shown)
            .accessibilityIdentifier("tripDetails.showOnMap")
            Menu {
                items(others)
            } label: {
                Image(systemName: "chevron.down")
                    .font(.pulse(.subheadline, weight: .semibold))
                    .padding(.horizontal, 10)
                    .segment(height: height, leading: 4, trailing: height / 2)
            }
            .accessibilityLabel(L("trip_details_more_map_actions"))
            .accessibilityIdentifier("tripDetails.moreMapActions")
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    @ViewBuilder
    private func items(_ actions: [MapAction]) -> some View {
        ForEach(actions, id: \.self) { action in
            Button {
                onMap(action, true)
            } label: {
                Label(Self.title(action), systemImage: Self.symbol(action))
            }
        }
    }

    static func title(_ action: MapAction) -> String {
        switch action {
        case .showOnMap: return L("trip_details_show_on_map")
        case .walkingRoute: return L("trip_details_walking_route")
        case .navigate: return L("trip_details_start_navigation")
        }
    }

    static func symbol(_ action: MapAction) -> String {
        switch action {
        case .showOnMap: return "mappin.and.ellipse"
        case .walkingRoute: return "arrow.triangle.turn.up.right.diamond"
        case .navigate: return "location.north.fill"
        }
    }
}

private extension View {
    /// One half of the split button: the tonal fill with its own corners, stretched to the row's
    /// height, inside a tap target at least 44 points high.
    func segment(height: CGFloat, leading: CGFloat, trailing: CGFloat) -> some View {
        frame(minHeight: height)
            .frame(maxHeight: .infinity)
            .foregroundColor(Palette.onPrimaryContainer)
            .background(SegmentShape(leading: leading, trailing: trailing).fill(Palette.primaryContainer))
            .padding(.vertical, max(0, (44 - height) / 2))
            .contentShape(Rectangle())
    }
}

/// A rectangle with the leading corners rounded by `leading` and the trailing ones by `trailing`
/// (`UnevenRoundedRectangle` is iOS 16).
private struct SegmentShape: Shape {
    let leading: CGFloat
    let trailing: CGFloat

    func path(in rect: CGRect) -> Path {
        let cap = min(rect.width, rect.height) / 2
        let l = min(leading, cap)
        let t = min(trailing, cap)
        var path = Path()
        path.move(to: CGPoint(x: rect.minX + l, y: rect.minY))
        path.addArc(tangent1End: CGPoint(x: rect.maxX, y: rect.minY), tangent2End: CGPoint(x: rect.maxX, y: rect.maxY), radius: t)
        path.addArc(tangent1End: CGPoint(x: rect.maxX, y: rect.maxY), tangent2End: CGPoint(x: rect.minX, y: rect.maxY), radius: t)
        path.addArc(tangent1End: CGPoint(x: rect.minX, y: rect.maxY), tangent2End: CGPoint(x: rect.minX, y: rect.minY), radius: l)
        path.addArc(tangent1End: CGPoint(x: rect.minX, y: rect.minY), tangent2End: CGPoint(x: rect.maxX, y: rect.minY), radius: l)
        path.closeSubpath()
        return path
    }
}

/// One ride: line badge and heading, who runs it, then where it boards and gets off. Once its stops
/// have loaded, a toggle swaps the two ends for every stop it passes.
private struct RideCard: View {
    let leg: TripLeg
    let endName: String?
    let stops: [JourneyStop]?
    let nowMillis: Int64
    let showDelays: Bool
    let showMessages: Bool
    let onInteract: () -> Void
    let onFilterOut: ((String) -> Void)?
    @State private var expanded = false

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 12) {
                LinePill(line: leg.lineName ?? "", mode: leg.mode)
                VStack(alignment: .leading, spacing: 2) {
                    (Text(Image(systemName: Palette.transportSymbol(leg.mode))) + Text("  \(leg.destination ?? leg.lineFullName ?? leg.lineName ?? "")"))
                        .font(.pulse(.headline))
                        .lineLimit(1)
                    let line = [leg.lineFullName, leg.authority].compactMap { $0 }.uniqued().joined(separator: " · ")
                    if !line.isEmpty {
                        Text(line).font(.pulse(.caption)).foregroundColor(Palette.textSecondary).lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                // Entur's fallback "?" names no line to filter.
                if let onFilterOut, let line = leg.lineName, !line.isEmpty, line != "?" {
                    Menu {
                        Button { onFilterOut(line) } label: {
                            Label(L("filter_out_line", line), systemImage: "line.3.horizontal.decrease.circle")
                        }
                    } label: {
                        Image(systemName: "ellipsis.circle")
                            .font(.pulse(.title3))
                            .foregroundColor(Palette.textSecondary)
                            .frame(width: 44, height: 44)
                    }
                    .accessibilityLabel(L("more_actions"))
                }
            }
            facts
            Spacer().frame(height: 8)
            if expanded, let stops, !stops.isEmpty {
                ForEach(Array(stops.enumerated()), id: \.offset) { index, stop in
                    RouteStopRow(stop: stop, nowMillis: nowMillis, isFirst: index == 0, isLast: index == stops.count - 1, railColor: Palette.transport(leg.mode))
                }
            } else {
                let isDelayed = showDelays && TripDetailsKt.legDelayMinutes(leg: leg) > 0
                EndpointRow(time: leg.expectedStartTime, name: leg.fromName, nowMillis: nowMillis, delayFrom: isDelayed ? leg.aimedStartTime : nil)
                EndpointRow(time: leg.expectedEndTime, name: endName, nowMillis: nowMillis, delayFrom: nil)
            }
            stopsToggle
            if showMessages {
                ForEach(leg.notices, id: \.self) { notice in
                    NoticeText(notice: notice)
                }
            }
        }
        .padding(.vertical, 8)
        .padding(.leading, 16)
        .frame(maxWidth: .infinity, alignment: .leading)
        // A ride sits on a rail in its line's colour, as the stop lists do.
        .overlay(alignment: .leading) {
            RoundedRectangle(cornerRadius: 2).fill(Palette.transport(leg.mode)).frame(width: 4).padding(.leading, 2)
        }
    }

    /// "● Live · Platform 2", or whichever of the two the leg has.
    @ViewBuilder
    private var facts: some View {
        let platform = leg.platform.map { L("details_platform", $0) }
        if platform != nil || leg.isRealtime {
            HStack(spacing: 8) {
                if leg.isRealtime { LiveChip() }
                if let platform { Text(platform).font(.pulse(.caption)).foregroundColor(Palette.textSecondary) }
            }
            .padding(.top, 4)
        }
    }

    /// "6 min · 5 stops", which shows or hides them once loaded; a spinner while they load.
    private var stopsToggle: some View {
        let ridden = stops.map { $0.count - 1 }.flatMap { $0 > 0 ? $0 : nil }
        let canExpand = (stops?.count ?? 0) > 1
        return Button {
            withAnimation { expanded.toggle() }
            onInteract()
        } label: {
            HStack(spacing: 4) {
                Text(
                    [tripDuration(leg.durationMinutes), ridden.map { L("trip_details_stops", $0) }]
                        .compactMap { $0 }
                        .joined(separator: " · ")
                )
                if stops == nil && leg.serviceJourneyId != nil {
                    ProgressView().scaleEffect(0.6)
                } else if canExpand {
                    Image(systemName: expanded ? "chevron.up" : "chevron.down")
                        .accessibilityLabel(L(expanded ? "trip_details_hide_stops" : "trip_details_show_stops"))
                }
            }
            .font(.pulse(.subheadline))
            .foregroundColor(Palette.textSecondary)
            .padding(.vertical, 4)
        }
        .buttonStyle(.plain)
        .disabled(!canExpand)
    }
}

/// A time and a stop name; with `delayFrom`, the timetabled time struck through.
private struct EndpointRow: View {
    let time: String?
    let name: String?
    let nowMillis: Int64
    let delayFrom: String?

    var body: some View {
        HStack(spacing: 8) {
            Text(time.map { clockText($0, nowMillis: nowMillis) } ?? "--:--")
                .monospacedDigit()
                .reservingWidth(of: widestClockText)
            Text(name ?? "").lineLimit(1)
            if let delayFrom {
                Text(clockText(delayFrom, nowMillis: nowMillis))
                    .font(.pulse(.caption))
                    .monospacedDigit()
                    .strikethrough()
                    .foregroundColor(Palette.textSecondary)
            }
        }
        .font(.pulse(.body, weight: .bold))
        .frame(height: 32)
    }
}
