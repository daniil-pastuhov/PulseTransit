package com.example.pulsetransit.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.pulsetransit.data.TripInfo
import com.example.pulsetransit.data.onboard.OnBoardRoute
import com.example.pulsetransit.data.onboard.Ride
import com.example.pulsetransit.data.onboard.RideCandidate
import com.example.pulsetransit.data.onboard.RideQuestion
import com.example.pulsetransit.theme.FjordDimens
import com.example.pulsetransit.theme.PulseIcons
import com.example.pulsetransit.theme.PulseTheme
import com.example.pulsetransit.theme.type
import com.example.pulsetransit.ui.components.AdaptiveSheet
import com.example.pulsetransit.ui.components.LinePill
import com.example.pulsetransit.ui.components.TripLegs
import com.example.pulsetransit.ui.components.lineColor
import com.example.pulsetransit.ui.components.tripDurationText
import com.example.pulsetransit.ui.resources.*
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.Instant

private const val CLOCK_TICK_MILLIS = 15_000L
private const val MILLIS_PER_MINUTE = 60_000L
private const val PAST_STOP_ALPHA = 0.55f

/** Where an ISO-8601 time's "19:41" is. */
private const val CLOCK_START = 11
private const val CLOCK_END = 16

/** "19:41" from an ISO time, or "--:--". */
private fun hhmm(iso: String?): String = iso?.takeIf { it.length >= CLOCK_END }?.substring(CLOCK_START, CLOCK_END) ?: "--:--"

private fun millisOf(iso: String?): Long? = iso?.let { Instant.parseOrNull(it)?.toEpochMilliseconds() }

@Composable
private fun rememberNowMillis(): Long {
    val now by produceState(Clock.System.now().toEpochMilliseconds()) {
        while (true) {
            delay(CLOCK_TICK_MILLIS)
            value = Clock.System.now().toEpochMilliseconds()
        }
    }
    return now
}

/**
 * "Which line are you on?" (on-spot mode, see docs/design/on-board.md): the lines that fit, best
 * first, or one asked about alone; "Other line…" lists what left nearby. Dismissing it declines.
 */
@Composable
internal fun RideQuestionSheet(
    question: RideQuestion,
    onPick: (RideCandidate) -> Unit,
    onOtherLines: () -> Unit,
    onBack: () -> Unit,
    onDecline: () -> Unit,
) {
    val nowMillis = rememberNowMillis()
    AdaptiveSheet(onDismiss = onDecline) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, bottom = 16.dp),
        ) {
            when (question) {
                RideQuestion.Searching -> {
                    QuestionHeader(stringResource(Res.string.ride_question_title), stringResource(Res.string.ride_question_searching))
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = FjordDimens.space5),
                        horizontalArrangement = Arrangement.Center,
                    ) { CircularProgressIndicator(modifier = Modifier.size(32.dp)) }
                    OtherLineRow(onOtherLines)
                }
                is RideQuestion.Candidates -> {
                    val first = question.candidates.first()
                    if (question.single) {
                        QuestionHeader(stringResource(Res.string.ride_question_single_title), stringResource(Res.string.ride_question_single_body))
                        CandidateRow(first, nowMillis, onClick = { onPick(first) }, showChevron = false)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = FjordDimens.space3),
                            horizontalArrangement = Arrangement.spacedBy(FjordDimens.space2),
                        ) {
                            Button(onClick = { onPick(first) }, modifier = Modifier.weight(1f)) {
                                Icon(PulseIcons.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(FjordDimens.space2))
                                Text(stringResource(Res.string.ride_yes))
                            }
                            OutlinedButton(onClick = onOtherLines, modifier = Modifier.weight(1f)) {
                                Text(stringResource(Res.string.ride_another_line))
                            }
                        }
                    } else {
                        QuestionHeader(stringResource(Res.string.ride_question_title), stringResource(Res.string.ride_question_body))
                        question.candidates.forEachIndexed { index, candidate ->
                            if (index > 0) HorizontalDivider()
                            CandidateRow(candidate, nowMillis, onClick = { onPick(candidate) })
                        }
                        HorizontalDivider()
                        OtherLineRow(onOtherLines)
                    }
                }
                RideQuestion.NoneFits -> {
                    QuestionHeader(stringResource(Res.string.ride_question_title), stringResource(Res.string.ride_question_body))
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = FjordDimens.space4),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(stringResource(Res.string.ride_none_title), style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(Res.string.ride_none_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    OtherLineRow(onOtherLines)
                }
                is RideQuestion.OtherLines -> {
                    QuestionHeader(stringResource(Res.string.ride_other_title), stringResource(Res.string.ride_other_body))
                    when {
                        question.isLoading ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = FjordDimens.space5),
                                horizontalArrangement = Arrangement.Center,
                            ) { CircularProgressIndicator(modifier = Modifier.size(32.dp)) }
                        question.calls.isEmpty() ->
                            Text(
                                stringResource(Res.string.ride_other_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = FjordDimens.space4),
                            )
                        else ->
                            question.calls.forEachIndexed { index, call ->
                                if (index > 0) HorizontalDivider()
                                CandidateRow(call, nowMillis, onClick = { onPick(call) }, leadingTime = true)
                            }
                    }
                    TextButton(onClick = onBack, modifier = Modifier.padding(top = FjordDimens.space2)) {
                        Icon(PulseIcons.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(FjordDimens.space2))
                        Text(stringResource(Res.string.ride_back))
                    }
                }
            }
            Box(modifier = Modifier.fillMaxWidth().padding(top = FjordDimens.space2), contentAlignment = Alignment.Center) {
                TextButton(onClick = onDecline) { Text(stringResource(Res.string.ride_not_on_transport)) }
            }
        }
    }
}

@Composable
private fun QuestionHeader(
    title: String,
    body: String,
) {
    Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.semantics { heading() })
    Text(
        body,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = FjordDimens.space1, bottom = FjordDimens.space3),
    )
}

/** A line the user may be on: pill, destination, and where and when it left ("Left Jernbanetorget 19:41"). */
@Composable
private fun CandidateRow(
    candidate: RideCandidate,
    nowMillis: Long,
    onClick: () -> Unit,
    showChevron: Boolean = true,
    leadingTime: Boolean = false,
) {
    val departure = candidate.departure
    val time = hhmm(departure.expectedTime)
    val left = (millisOf(departure.expectedTime) ?: Long.MAX_VALUE) <= nowMillis
    val sub =
        when {
            leadingTime -> candidate.stopName
            left -> stringResource(Res.string.ride_left_stop, candidate.stopName, time)
            else -> stringResource(Res.string.ride_at_stop, candidate.stopName, time)
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clip(RoundedCornerShape(FjordDimens.radiusMd))
                .clickable(onClick = onClick)
                .padding(vertical = FjordDimens.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FjordDimens.space3),
    ) {
        if (leadingTime) {
            Text(time, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), modifier = Modifier.width(48.dp))
        }
        LinePill(line = departure.line, mode = departure.transportMode)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                departure.destination,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (showChevron) Icon(PulseIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun OtherLineRow(onClick: () -> Unit) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clip(RoundedCornerShape(FjordDimens.radiusMd))
                .clickable(onClick = onClick)
                .padding(vertical = FjordDimens.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FjordDimens.space3),
    ) {
        Box(modifier = Modifier.width(FjordDimens.pillW), contentAlignment = Alignment.Center) {
            Icon(PulseIcons.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(stringResource(Res.string.ride_other_line), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold))
            Text(
                stringResource(Res.string.ride_other_line_sub),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(PulseIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * The ride in place of the nearest stop: line and destination, "I got off", then its stops from
 * where the user got on, the passed ones dimmed and the next one marked, with the stops where a
 * destination's best route gets off tagged ([getOffFor]: stop index to destination names).
 */
@Composable
internal fun RidePanel(
    ride: Ride,
    nextIndex: Int?,
    getOffFor: Map<Int, List<String>>,
    isLive: Boolean,
    onGotOff: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val nowMillis = rememberNowMillis()
    val lineColor = lineColor(ride.transportMode)
    Column(
        modifier =
            modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(FjordDimens.radiusLg))
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = FjordDimens.space4, vertical = FjordDimens.space3),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FjordDimens.space3)) {
            LinePill(line = ride.line, mode = ride.transportMode)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    ride.destination,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FjordDimens.space1)) {
                    Icon(
                        if (isLive) PulseIcons.Sensors else PulseIcons.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        stringResource(if (isLive) Res.string.ride_on_board_live else Res.string.ride_on_board),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = onGotOff) {
                Icon(PulseIcons.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(FjordDimens.space1))
                Text(stringResource(Res.string.ride_got_off))
            }
        }
        HorizontalDivider(modifier = Modifier.padding(vertical = FjordDimens.space2))
        val shown = ride.stops.drop(ride.fromIndex)
        val listState = rememberLazyListState()
        // Keeps the next stop in view as the ride goes on, with the stop before it above.
        LaunchedEffect(nextIndex) {
            nextIndex?.let { listState.animateScrollToItem((it - ride.fromIndex - 1).coerceAtLeast(0)) }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().weight(1f)) {
            itemsIndexed(shown) { offset, stop ->
                val index = ride.fromIndex + offset
                val past = nextIndex != null && index < nextIndex
                val isNext = index == nextIndex
                RideStopRow(
                    time = hhmm(stop.expectedTime),
                    name = stop.name,
                    sub =
                        when {
                            offset == 0 && past -> stringResource(Res.string.ride_you_got_on, hhmm(stop.expectedDepartureTime ?: stop.expectedTime))
                            isNext -> {
                                val minutes = ((millisOf(stop.expectedTime) ?: nowMillis) - nowMillis) / MILLIS_PER_MINUTE
                                if (minutes <= 0) {
                                    stringResource(Res.string.ride_next_stop_now)
                                } else {
                                    stringResource(Res.string.ride_next_stop_in, minutes.toInt())
                                }
                            }
                            index == ride.stops.lastIndex -> stringResource(Res.string.ride_last_stop)
                            else -> null
                        },
                    getOffFor = getOffFor[index].orEmpty(),
                    isFirst = offset == 0,
                    isLast = index == ride.stops.lastIndex,
                    isPast = past,
                    isNext = isNext,
                    isCancelled = stop.isCancelled,
                    railColor = lineColor,
                )
            }
        }
    }
}

@Composable
private fun RideStopRow(
    time: String,
    name: String,
    sub: String?,
    getOffFor: List<String>,
    isFirst: Boolean,
    isLast: Boolean,
    isPast: Boolean,
    isNext: Boolean,
    isCancelled: Boolean,
    railColor: androidx.compose.ui.graphics.Color,
) {
    val onNext = MaterialTheme.colorScheme.onPrimaryContainer
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .alpha(if (isPast) PAST_STOP_ALPHA else 1f),
    ) {
        Text(
            time,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            modifier = Modifier.width(52.dp).padding(top = 10.dp),
        )
        // The rail: the line's colour, a dot per stop, filled at the next one.
        Box(modifier = Modifier.width(24.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
            Column(modifier = Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.width(3.dp).height(13.dp).background(if (isFirst) androidx.compose.ui.graphics.Color.Transparent else railColor))
                Box(Modifier.width(3.dp).weight(1f).background(if (isLast) androidx.compose.ui.graphics.Color.Transparent else railColor))
            }
            Box(
                modifier =
                    Modifier
                        .padding(top = 6.dp)
                        .size(if (isNext) 16.dp else 14.dp)
                        .clip(CircleShape)
                        .background(railColor)
                        .padding(if (isNext) 0.dp else 3.dp)
                        .clip(CircleShape)
                        .background(if (isNext) railColor else MaterialTheme.colorScheme.surface),
            )
        }
        Column(
            modifier =
                Modifier
                    .weight(1f)
                    .padding(start = FjordDimens.space2, bottom = FjordDimens.space2)
                    .then(
                        if (isNext) {
                            Modifier
                                .clip(RoundedCornerShape(FjordDimens.radiusMd))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = FjordDimens.space3, vertical = FjordDimens.space2)
                        } else {
                            Modifier.padding(top = 8.dp)
                        },
                    ),
        ) {
            Text(
                name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (isNext) FontWeight.Bold else FontWeight.SemiBold),
                color = if (isNext) onNext else MaterialTheme.colorScheme.onSurface,
                textDecoration = if (isCancelled) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
            )
            sub?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isNext) onNext else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (getOffFor.isNotEmpty()) {
                Row(
                    modifier =
                        Modifier
                            .padding(top = 4.dp)
                            .clip(RoundedCornerShape(FjordDimens.radiusSm))
                            .background(if (isNext) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.primaryContainer)
                            .padding(horizontal = FjordDimens.space2, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(FjordDimens.space1),
                ) {
                    val tint = if (isNext) MaterialTheme.colorScheme.onSurface else onNext
                    Icon(PulseIcons.Logout, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
                    Text(
                        stringResource(Res.string.ride_get_off_here, getOffFor.joinToString(", ")),
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = tint,
                    )
                }
            }
        }
    }
}

/** "Routes from on board" with the ride's line, over the route cards while riding. */
@Composable
internal fun RideRoutesLabel(
    ride: Ride,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.padding(horizontal = FjordDimens.space1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FjordDimens.space2),
    ) {
        LinePill(line = ride.line, mode = ride.transportMode, small = true)
        Text(
            stringResource(Res.string.ride_routes_from),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * One route from on board: when to get off ("Next stop" or "Stay on" under it), "Off at Grønland",
 * what follows, then how long until arrival and when.
 */
@Composable
internal fun OnBoardTripRow(
    trip: TripInfo,
    route: OnBoardRoute,
    isFirst: Boolean,
    onClick: () -> Unit,
) {
    val onRoute = PulseTheme.colors.onRoute
    val nowMillis = rememberNowMillis()
    val arrival = hhmm(trip.expectedEndTime)
    val description = stringResource(Res.string.ride_route_description, route.getOffName, hhmm(route.getOffTime), arrival)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .semantics(mergeDescendants = true) { contentDescription = description }
                .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FjordDimens.space3),
    ) {
        Column {
            Text(
                hhmm(route.getOffTime),
                style = if (isFirst) PulseTheme.type.countdown else MaterialTheme.typography.titleMedium,
                color = if (isFirst) PulseTheme.colors.routeAccent else onRoute,
            )
            Text(
                stringResource(if (route.staysOn) Res.string.ride_stay_on else Res.string.ride_next_stop),
                style = MaterialTheme.typography.labelSmall,
                color = onRoute,
            )
        }
        Column(modifier = Modifier.weight(1f).clearAndSetSemantics { }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FjordDimens.space1)) {
                Icon(PulseIcons.Logout, contentDescription = null, tint = onRoute, modifier = Modifier.size(14.dp))
                Text(
                    stringResource(Res.string.ride_off_at, route.getOffName),
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = onRoute,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (route.after.any { it.lineName != null || it.durationMinutes > 0 }) {
                TripLegs(trip = trip.copy(legs = route.after), color = onRoute, maxLines = 1)
            } else {
                Text(stringResource(Res.string.ride_then_arrive), style = MaterialTheme.typography.bodyMedium, color = onRoute)
            }
        }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.clearAndSetSemantics { }) {
            val minutes = millisOf(trip.expectedEndTime)?.let { ((it - nowMillis) / MILLIS_PER_MINUTE).toInt().coerceAtLeast(0) }
            minutes?.let { Text(tripDurationText(it), style = MaterialTheme.typography.labelLarge, color = onRoute) }
            Text(stringResource(Res.string.route_arrival, arrival), style = MaterialTheme.typography.labelSmall, color = onRoute)
        }
    }
}

/** Which destinations' best route gets off at each of [ride]'s stops: index to names. */
internal fun getOffStops(
    ride: Ride,
    nextIndex: Int?,
    routes: List<Pair<String, OnBoardRoute?>>,
): Map<Int, List<String>> {
    val from = nextIndex ?: return emptyMap()
    return routes
        .mapNotNull { (name, route) ->
            route ?: return@mapNotNull null
            val index = (from until ride.stops.size).firstOrNull { ride.stops[it].name == route.getOffName } ?: return@mapNotNull null
            index to name
        }.groupBy({ it.first }, { it.second })
}
