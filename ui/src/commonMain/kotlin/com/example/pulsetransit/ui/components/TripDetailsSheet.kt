package com.example.pulsetransit.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.pulsetransit.data.JourneyStop
import com.example.pulsetransit.data.MapAction
import com.example.pulsetransit.data.TripInfo
import com.example.pulsetransit.data.TripLeg
import com.example.pulsetransit.data.WalkMap
import com.example.pulsetransit.data.clockTimeText
import com.example.pulsetransit.data.isShown
import com.example.pulsetransit.data.isTransit
import com.example.pulsetransit.data.journey.JourneyDetail
import com.example.pulsetransit.data.journey.JourneyPhase
import com.example.pulsetransit.data.journey.JourneyPosition
import com.example.pulsetransit.data.journey.JourneyProgress
import com.example.pulsetransit.data.legDelayMinutes
import com.example.pulsetransit.data.legEndName
import com.example.pulsetransit.data.transferCount
import com.example.pulsetransit.data.tripKey
import com.example.pulsetransit.data.waitMinutesBefore
import com.example.pulsetransit.data.walkDestination
import com.example.pulsetransit.data.walkDistanceMeters
import com.example.pulsetransit.data.walkMap
import com.example.pulsetransit.theme.FjordDimens
import com.example.pulsetransit.theme.PulseIcons
import com.example.pulsetransit.theme.PulseTheme
import com.example.pulsetransit.ui.platform.AppPermission
import com.example.pulsetransit.ui.platform.WalkMapView
import com.example.pulsetransit.ui.platform.rememberOpenMap
import com.example.pulsetransit.ui.platform.rememberPermissionGranted
import com.example.pulsetransit.ui.resources.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * What a route's details offer under their header, provided by the screen that owns the actions
 * (the board's journey alerts) so every details sheet gets them without passing them down.
 */
val LocalTripDetailsActions = staticCompositionLocalOf<@Composable (TripInfo) -> Unit> { {} }

/**
 * What a walk's map button does ([current]), and how a choice from its menu is kept ([choose]),
 * provided by the screen that holds the setting so every details sheet shares one choice.
 */
class MapActionChoice(
    val current: MapAction,
    val choose: (MapAction) -> Unit,
)

val LocalMapActionChoice = compositionLocalOf { MapActionChoice(MapAction.SHOW_ON_MAP) {} }

/**
 * A route's every leg, opened by tapping a fastest route: the board fits it on one line. Each ride
 * has its line, which way it heads, the platform, live times and delays; walks have their time and
 * distance, and waits between rides are shown. The stops each ride passes are fetched with
 * [loadLegStops] while the sheet is open, and listed on request. Under the header go the
 * [LocalTripDetailsActions]: the journey alerts button. While the trip is under way, a "Now" card
 * says where it is, and its legs show which one it is on. Each walk hands where it leads to the map
 * app, as the [LocalMapActionChoice] says: a pin, the walking route or navigation, from its button or
 * its small map ([WalkMapView]), which shows the user's position only where location access is
 * already granted, never asking for it. With [onFilterOutLine], each ride's menu filters its line out: the
 * sheet closes, since its route may no longer be offered, and the screen offers Undo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TripDetailsSheet(
    trip: TripInfo,
    showDelays: Boolean,
    showMessages: Boolean,
    loadLegStops: suspend (TripLeg) -> List<JourneyStop>,
    onDismiss: () -> Unit,
    onFilterOutLine: ((String) -> Unit)? = null,
) {
    // Bumped by every tap inside, so only an untouched sheet closes itself.
    var interactions by remember { mutableIntStateOf(0) }
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(interactions) {
        delay(AUTO_CLOSE_AFTER)
        currentOnDismiss()
    }
    val nowMillis by produceState(System.currentTimeMillis()) {
        while (true) {
            delay(CLOCK_TICK_MILLIS)
            value = System.currentTimeMillis()
        }
    }
    // By leg index; a leg missing from it is still loading. Keyed by the journeys ridden, so a
    // refresh of the same route keeps its stops.
    val legStops by produceState(emptyMap<Int, List<JourneyStop>>(), tripKey(trip)) {
        value = emptyMap()
        trip.legs.forEachIndexed { index, leg ->
            if (leg.serviceJourneyId != null) {
                launch {
                    // Loaded before the map is read: legs load in parallel, and reading it first
                    // would let the last to finish drop the others.
                    val stops = loadLegStops(leg)
                    value = value + (index to stops)
                }
            }
        }
    }

    val openMap = rememberOpenMap()
    val mapChoice = LocalMapActionChoice.current
    val locationGranted = rememberPermissionGranted(AppPermission.LOCATION)
    // Where the trip is, while it is under way; the same live times a followed journey goes by.
    val progress = remember(trip, legStops, nowMillis) { JourneyPosition.underWay(trip, legStops, nowMillis) }

    AdaptiveSheet(onDismiss = onDismiss) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        ) {
            TripHeader(trip, nowMillis)
            Spacer(modifier = Modifier.height(12.dp))
            progress?.let {
                TripProgressCard(it)
                Spacer(modifier = Modifier.height(12.dp))
            }
            LocalTripDetailsActions.current(trip)
            Spacer(modifier = Modifier.height(12.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(trip.legs.indices.filter { trip.legs[it].isShown }) { index ->
                    val leg = trip.legs[index]
                    val current = progress?.currentLegIndex == index
                    Column(
                        modifier =
                            when {
                                current ->
                                    Modifier
                                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                                        .padding(4.dp)
                                progress?.isLegDone(index) == true -> Modifier.alpha(DONE_LEG_ALPHA)
                                else -> Modifier
                            },
                    ) {
                        waitMinutesBefore(trip, index)?.let { WaitRow(it) }
                        if (leg.isTransit) {
                            RideCard(
                                leg = leg,
                                endName = legEndName(trip, index),
                                stops = legStops[index],
                                nowMillis = nowMillis,
                                showDelays = showDelays,
                                showMessages = showMessages,
                                onInteract = { interactions++ },
                                onFilterOut =
                                    onFilterOutLine?.let { filterOut ->
                                        { line ->
                                            filterOut(line)
                                            onDismiss()
                                        }
                                    },
                            )
                        } else {
                            WalkRow(
                                leg = leg,
                                endName = legEndName(trip, index),
                                map = remember(trip, index) { walkMap(trip, index) },
                                showMyLocation = locationGranted,
                                mapAction = mapChoice.current,
                                onMap =
                                    walkDestination(trip, index)?.let { target ->
                                        { action, chosen ->
                                            interactions++
                                            if (chosen) mapChoice.choose(action)
                                            openMap(action, target)
                                        }
                                    },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Where the trip is now, shown while it is under way: what to do ("On 5 to Majorstuen"), the
 * minutes to the step's next moment, how far along the trip is, and the step's live facts.
 */
@Composable
private fun TripProgressCard(progress: JourneyProgress) {
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(12.dp),
    ) {
        Text(
            text = stringResource(Res.string.now),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = progressHeadline(progress),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = onContainer),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            progress.minutesToNext?.let {
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(Res.string.journey_progress_in_minutes, it),
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold, color = onContainer),
                )
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { progress.elapsedFraction.toFloat() },
            modifier = Modifier.fillMaxWidth(),
        )
        // The arrival is in the header already.
        val facts = progress.details.filterNot { it is JourneyDetail.Arrival }.map { progressDetailText(it) }
        if (facts.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = facts.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium.copy(color = onContainer),
            )
        }
    }
}

/** What to do now, worded like the journey's notification. */
@Composable
private fun progressHeadline(progress: JourneyProgress): String {
    val line = progress.lineName.orEmpty()
    val target = progress.targetName.orEmpty()
    return when (progress.phase) {
        JourneyPhase.WAITING ->
            progress.towards?.let { stringResource(Res.string.journey_progress_towards, line, it) }
                ?: stringResource(Res.string.journey_progress_waiting, line, target)
        JourneyPhase.RIDING -> stringResource(Res.string.journey_progress_riding, line, target)
        JourneyPhase.WALKING -> stringResource(Res.string.journey_progress_walking, target)
        JourneyPhase.ARRIVED -> stringResource(Res.string.journey_progress_arrived, progress.destinationName)
    }
}

/** One of the progress' facts, worded like the journey's notification. */
@Composable
private fun progressDetailText(detail: JourneyDetail): String {
    fun time(millis: Long) = clockTimeText(millis)
    return when (detail) {
        is JourneyDetail.Departs ->
            if (detail.delayMinutes > 0) {
                stringResource(Res.string.journey_progress_leaves_late, time(detail.atMillis), detail.delayMinutes)
            } else {
                stringResource(Res.string.journey_progress_leaves, time(detail.atMillis))
            }
        is JourneyDetail.Platform -> stringResource(Res.string.journey_alert_platform, detail.platform)
        is JourneyDetail.From -> stringResource(Res.string.journey_alert_from, detail.stopName)
        is JourneyDetail.NextStop -> stringResource(Res.string.journey_progress_next_stop, detail.stopName)
        is JourneyDetail.StopsLeft -> pluralStringResource(Res.plurals.journey_progress_stops_left, detail.count, detail.count)
        is JourneyDetail.Change ->
            detail.platform?.let { stringResource(Res.string.journey_progress_change_platform, detail.lineName, time(detail.atMillis), it) }
                ?: stringResource(Res.string.journey_progress_change, detail.lineName, time(detail.atMillis))
        is JourneyDetail.Arrival -> stringResource(Res.string.journey_progress_arrival, time(detail.atMillis))
        is JourneyDetail.Arrived -> stringResource(Res.string.journey_progress_arrived_time, time(detail.atMillis))
        JourneyDetail.LocationLost -> stringResource(Res.string.journey_progress_location_lost)
        JourneyDetail.Muted -> stringResource(Res.string.journey_progress_muted)
    }
}

/**
 * Where to (wrapping, as details are where cut text is read in full), then "Leave 19:40 · 28 min ·
 * arr. 20:08" and the legs at a glance with how often it changes and how far it walks.
 */
@Composable
private fun TripHeader(
    trip: TripInfo,
    nowMillis: Long,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Text(
        text = stringResource(Res.string.trip_details_title, trip.destinationName),
        style = MaterialTheme.typography.headlineSmall,
    )
    Text(
        text =
            buildAnnotatedString {
                append(stringResource(Res.string.route_leave))
                append(" ")
                append(clockText(trip.expectedStartTime, nowMillis))
                append(" · ")
                append(tripDurationText(trip.durationMinutes))
                trip.expectedEndTime?.let {
                    append(" · ")
                    append(withRaisedDays(stringResource(Res.string.route_arrival, clockText(it, nowMillis).text)))
                }
            },
        style = MaterialTheme.typography.bodyLarge,
        color = muted,
    )
    Spacer(modifier = Modifier.height(FjordDimens.space2))
    val changes = transferCount(trip)
    val walked = walkDistanceMeters(trip)
    TripLegs(trip = trip, color = MaterialTheme.colorScheme.onSurface)
    Text(
        text =
            listOfNotNull(
                if (changes == 0) {
                    stringResource(Res.string.trip_details_direct)
                } else {
                    pluralStringResource(Res.plurals.trip_details_changes, changes, changes)
                },
                walked.takeIf { it > 0 }?.let { stringResource(Res.string.trip_details_walk_total, it) },
            ).joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
        color = muted,
    )
}

@Composable
private fun WaitRow(minutes: Int) {
    Row(
        modifier = Modifier.padding(start = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FjordDimens.space2),
    ) {
        Icon(PulseIcons.HourglassTop, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        Text(
            text = stringResource(Res.string.trip_details_wait, tripDurationText(minutes)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * A walk's time, distance and end, then its small [map] where the platform draws one; with [onMap],
 * a split button that hands where it leads to the map app: [mapAction] on the button, the other two
 * in its menu, where choosing one tells [onMap] it was chosen, so it becomes the button's from then
 * on. Tapping the map runs [mapAction], as the button does.
 */
@Composable
private fun WalkRow(
    leg: TripLeg,
    endName: String?,
    map: WalkMap?,
    showMyLocation: Boolean,
    mapAction: MapAction,
    onMap: ((action: MapAction, chosen: Boolean) -> Unit)? = null,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                PulseIcons.DirectionsWalk,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.width(WALK_ICON_WIDTH),
            )
            Spacer(modifier = Modifier.width(WALK_ICON_GAP))
            Column {
                Text(
                    text =
                        listOfNotNull(
                            stringResource(Res.string.trip_details_walk, leg.durationMinutes),
                            leg.distanceMeters.takeIf { it > 0 }?.let { "$it m" },
                        ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyLarge,
                )
                endName?.let {
                    Text(
                        text = stringResource(Res.string.trip_details_to_place, it),
                        style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        map?.let {
            val name = it.destination?.name ?: endName
            WalkMapView(
                map = it,
                showMyLocation = showMyLocation,
                darkTheme = MaterialTheme.colorScheme.background.luminance() < DARK_LUMINANCE,
                contentDescription =
                    name?.let { place -> stringResource(Res.string.trip_details_walk_map, place) }
                        ?: stringResource(Res.string.trip_details_walk_map_unnamed),
                onClickLabel = mapAction.label(),
                onClick = onMap?.let { open -> { open(mapAction, false) } },
                modifier =
                    Modifier
                        .padding(start = WALK_ICON_WIDTH + WALK_ICON_GAP, top = 8.dp)
                        .fillMaxWidth()
                        .height(WALK_MAP_HEIGHT)
                        .clip(RoundedCornerShape(12.dp)),
            )
        }
        if (onMap != null) {
            MapSplitButton(
                current = mapAction,
                onMap = onMap,
                modifier = Modifier.padding(start = WALK_ICON_WIDTH + WALK_ICON_GAP, top = 6.dp),
            )
        }
    }
}

/**
 * [current] as a button, joined to a chevron whose menu offers the other map actions. The label
 * wraps rather than shrinking to its icon when the row is narrow or the text large.
 */
@Composable
private fun MapSplitButton(
    current: MapAction,
    onMap: (action: MapAction, chosen: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    val colors =
        ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    val outer = CornerSize(percent = 50)
    val inner = CornerSize(4.dp)
    Box(modifier = modifier) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.height(IntrinsicSize.Min),
        ) {
            FilledTonalButton(
                onClick = { onMap(current, false) },
                shape = RoundedCornerShape(topStart = outer, topEnd = inner, bottomEnd = inner, bottomStart = outer),
                colors = colors,
                contentPadding = PaddingValues(start = 10.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                modifier = Modifier.weight(1f, fill = false).heightIn(min = MAP_BUTTON_HEIGHT).fillMaxHeight(),
            ) {
                Icon(imageVector = current.icon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = current.label(), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            FilledTonalButton(
                onClick = { open = true },
                shape = RoundedCornerShape(topStart = inner, topEnd = outer, bottomEnd = outer, bottomStart = inner),
                colors = colors,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.widthIn(min = 40.dp).heightIn(min = MAP_BUTTON_HEIGHT).fillMaxHeight(),
            ) {
                Icon(
                    imageVector = PulseIcons.ExpandMore,
                    contentDescription = stringResource(Res.string.trip_details_more_map_actions),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            MapAction.entries.filter { it != current }.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label()) },
                    leadingIcon = { Icon(action.icon, contentDescription = null) },
                    onClick = {
                        open = false
                        onMap(action, true)
                    },
                )
            }
        }
    }
}

private val MapAction.icon
    get() =
        when (this) {
            MapAction.SHOW_ON_MAP -> PulseIcons.LocationOn
            MapAction.WALKING_ROUTE -> PulseIcons.Directions
            MapAction.NAVIGATE -> PulseIcons.Navigation
        }

@Composable
private fun MapAction.label() =
    stringResource(
        when (this) {
            MapAction.SHOW_ON_MAP -> Res.string.trip_details_show_on_map
            MapAction.WALKING_ROUTE -> Res.string.trip_details_walking_route
            MapAction.NAVIGATE -> Res.string.trip_details_start_navigation
        },
    )

/** How faint the legs the trip is past are, while it is under way. */
private const val DONE_LEG_ALPHA = 0.45f

/** The walk's icon column, so the map button lines up with the walk's text. */
private val WALK_ICON_WIDTH = 24.dp
private val WALK_ICON_GAP = 12.dp
private val MAP_BUTTON_HEIGHT = 36.dp
private val WALK_MAP_HEIGHT = 140.dp

/** Below this background luminance the theme is dark, and so is the walk's map. */
private const val DARK_LUMINANCE = 0.5f

/**
 * One ride: line badge and heading, who runs it, then where it boards and gets off. Once its stops
 * have loaded, a toggle swaps the two ends for every stop it passes.
 */
@Composable
private fun RideCard(
    leg: TripLeg,
    endName: String?,
    stops: List<JourneyStop>?,
    nowMillis: Long,
    showDelays: Boolean,
    showMessages: Boolean,
    onInteract: () -> Unit,
    onFilterOut: ((String) -> Unit)?,
) {
    var expanded by remember { mutableStateOf(false) }
    val rail = PulseTheme.colors.lines.forMode(leg.mode)
    // A ride sits on a rail in its line's colour, as the stop lists do.
    Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Box(
            Modifier
                .padding(start = 10.dp, end = FjordDimens.space3)
                .width(4.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(rail),
        )
        RideContent(leg, endName, stops, nowMillis, showDelays, showMessages, expanded, rail, onFilterOut) {
            expanded = !expanded
            onInteract()
        }
    }
}

/** A ride's line, heading and ends, or every stop once [expanded]. */
@Composable
private fun RowScope.RideContent(
    leg: TripLeg,
    endName: String?,
    stops: List<JourneyStop>?,
    nowMillis: Long,
    showDelays: Boolean,
    showMessages: Boolean,
    expanded: Boolean,
    rail: Color,
    onFilterOut: ((String) -> Unit)?,
    onToggle: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier =
            Modifier
                .weight(1f)
                .animateContentSize()
                .padding(vertical = FjordDimens.space2),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LinePill(line = leg.lineName.orEmpty(), mode = leg.mode)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TransportIcon(leg.mode, tint = MaterialTheme.colorScheme.onSurface)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = leg.destination ?: leg.lineFullName ?: leg.lineName.orEmpty(),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val line = listOfNotNull(leg.lineFullName, leg.authority).distinct().joinToString(" · ")
                if (line.isNotEmpty()) {
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall.copy(color = muted),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            // Foot legs have no line, and Entur's fallback "?" names none to filter.
            val lineName = leg.lineName?.takeIf { it.isNotBlank() && it != "?" }
            if (onFilterOut != null && lineName != null) LineMenu(lineName, onFilterOut)
        }
        LegFacts(leg)
        Spacer(modifier = Modifier.height(8.dp))
        if (expanded && !stops.isNullOrEmpty()) {
            stops.forEachIndexed { index, stop ->
                RouteStopRow(stop, nowMillis, isFirst = index == 0, isLast = index == stops.lastIndex, railColor = rail)
            }
        } else {
            EndpointRow(
                leg.expectedStartTime,
                leg.fromName,
                nowMillis,
                delayFrom =
                    leg.aimedStartTime.takeIf {
                        showDelays &&
                            legDelayMinutes(leg) > 0
                    },
            )
            EndpointRow(leg.expectedEndTime, endName, nowMillis)
        }
        StopsToggle(leg, stops, expanded, onToggle)
        if (showMessages) {
            leg.notices.forEach { notice ->
                NoticeText(notice)
            }
        }
    }
}

/** A ride's overflow menu: filtering its [line] out of the departures and routes. */
@Composable
private fun LineMenu(
    line: String,
    onFilterOut: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(PulseIcons.MoreVert, contentDescription = stringResource(Res.string.more_actions), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(Res.string.filter_out_line, line)) },
                leadingIcon = { Icon(PulseIcons.FilterAlt, contentDescription = null) },
                onClick = {
                    open = false
                    onFilterOut(line)
                },
            )
        }
    }
}

/** "● Live · Platform 2", or whichever of the two the leg has. */
@Composable
private fun LegFacts(leg: TripLeg) {
    val platform = leg.platform?.let { stringResource(Res.string.details_platform, it) }
    if (platform == null && !leg.isRealtime) return
    Spacer(modifier = Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FjordDimens.space2)) {
        if (leg.isRealtime) LiveChip()
        platform?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** A column for clock times, [width] at the normal text size and wider with larger text, so none is cut short. */
@Composable
internal fun clockColumnWidth(width: Dp): Dp = width * LocalDensity.current.fontScale.coerceAtLeast(1f)

/** A time and a stop name; with [delayFrom], the timetabled time struck through and the delay. */
@Composable
private fun EndpointRow(
    time: String?,
    name: String?,
    nowMillis: Long,
    delayFrom: String? = null,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 32.dp)) {
        Text(
            text = time?.let { clockText(it, nowMillis) } ?: buildAnnotatedString { append("--:--") },
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
            softWrap = false,
            // Room for a later day's "00:02⁺¹".
            modifier = Modifier.width(clockColumnWidth(68.dp)),
        )
        Text(
            text = name.orEmpty(),
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (delayFrom != null) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = clockText(delayFrom, nowMillis),
                style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.LineThrough, color = muted),
            )
        }
    }
}

/** "6 min · 5 stops", which shows or hides them once loaded; a spinner while they load. */
@Composable
private fun StopsToggle(
    leg: TripLeg,
    stops: List<JourneyStop>?,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val canExpand = (stops?.size ?: 0) > 1
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = canExpand, onClick = onToggle)
                .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ridden = stops?.let { it.size - 1 }?.takeIf { it > 0 }
        Text(
            text =
                listOfNotNull(
                    tripDurationText(leg.durationMinutes),
                    ridden?.let { pluralStringResource(Res.plurals.trip_details_stops, it, it) },
                ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium.copy(color = muted),
        )
        Spacer(modifier = Modifier.width(4.dp))
        when {
            stops == null && leg.serviceJourneyId != null ->
                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
            canExpand ->
                Icon(
                    imageVector = if (expanded) PulseIcons.ExpandLess else PulseIcons.ExpandMore,
                    contentDescription =
                        stringResource(
                            if (expanded) Res.string.trip_details_hide_stops else Res.string.trip_details_show_stops,
                        ),
                    tint = muted,
                )
        }
    }
}
