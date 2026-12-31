package com.example.pulsetransit.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.pulsetransit.data.TripInfo
import com.example.pulsetransit.data.minutesUntil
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
import com.example.pulsetransit.ui.components.clockColumnWidth
import com.example.pulsetransit.ui.components.lineColor
import com.example.pulsetransit.ui.components.spokenLegs
import com.example.pulsetransit.ui.components.tripDurationText
import com.example.pulsetransit.ui.components.withRaisedDays
import com.example.pulsetransit.ui.resources.*
import com.example.pulsetransit.ui.screens.routecards.arrivalClock
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.Instant

private const val CLOCK_TICK_MILLIS = 15_000L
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
 * "Which line are you on?" (on-spot mode, see docs/design/on-board.md): the lines that fit as rows a
 * tap rides, the best one marked when it fits clearly; "Other line…" and the line picker that
 * "On board?" opens list what left nearby, filtered by a typed line number. Before that picker, once,
 * why the app would read the motion activity ([onAllowMotion] shows the system prompt). Dismissing
 * the question declines it; dismissing what the user opened declines nothing.
 */
@Composable
internal fun RideQuestionSheet(
    question: RideQuestion,
    onPick: (RideCandidate) -> Unit,
    onOtherLines: () -> Unit,
    onBack: () -> Unit,
    onDecline: () -> Unit,
    onAllowMotion: () -> Unit,
    onSkipMotion: () -> Unit,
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
                    QuestionLinks(onOtherLines, onDecline)
                }
                is RideQuestion.Candidates -> {
                    QuestionHeader(stringResource(Res.string.ride_question_title), stringResource(Res.string.ride_question_body))
                    question.candidates.take(MAX_CANDIDATE_ROWS).forEachIndexed { index, candidate ->
                        val best = index == 0 && question.single
                        if (best) BestFitTag()
                        CandidateRow(candidate, nowMillis, onClick = { onPick(candidate) }, highlighted = best)
                    }
                    QuestionLinks(onOtherLines, onDecline)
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
                    QuestionLinks(onOtherLines, onDecline)
                }
                is RideQuestion.OtherLines -> LinePicker(question, nowMillis, onPick, onBack, onDecline)
                RideQuestion.AskMotionAccess -> MotionAccessQuestion(onAllowMotion, onSkipMotion)
            }
        }
    }
}

private const val MAX_CANDIDATE_ROWS = 3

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

/** "Other line…" and "Not on transport", under the question. */
@Composable
private fun QuestionLinks(
    onOtherLines: () -> Unit,
    onDecline: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = FjordDimens.space2),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = onOtherLines) { Text(stringResource(Res.string.ride_other_line)) }
        TextButton(onClick = onDecline) {
            Text(stringResource(Res.string.ride_not_on_transport), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BestFitTag() {
    Text(
        stringResource(Res.string.ride_best_fit),
        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier =
            Modifier
                .padding(bottom = FjordDimens.space1)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer)
                .padding(horizontal = FjordDimens.space2, vertical = 2.dp),
    )
}

/**
 * The lines that left nearby, filtered by a typed line number: first those from the stop the user
 * was at, then the rest. [RideQuestion.OtherLines.byHand] is the picker "On board?" opens, which has
 * no question to go back to or decline.
 */
@Composable
private fun LinePicker(
    picker: RideQuestion.OtherLines,
    nowMillis: Long,
    onPick: (RideCandidate) -> Unit,
    onBack: () -> Unit,
    onDecline: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    if (picker.byHand) {
        QuestionHeader(stringResource(Res.string.ride_question_title), stringResource(Res.string.ride_picker_body))
    } else {
        QuestionHeader(stringResource(Res.string.ride_other_title), stringResource(Res.string.ride_other_body))
    }
    OutlinedTextField(
        value = query,
        onValueChange = { query = it.take(MAX_LINE_LENGTH) },
        label = { Text(stringResource(Res.string.ride_line_filter)) },
        leadingIcon = { Icon(PulseIcons.Search, contentDescription = null) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Done),
        modifier = Modifier.fillMaxWidth().padding(bottom = FjordDimens.space2),
    )
    val atStop = picker.leftAtStop(query)
    val nearby = picker.nearby(query)
    when {
        picker.isLoading ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = FjordDimens.space5),
                horizontalArrangement = Arrangement.Center,
            ) { CircularProgressIndicator(modifier = Modifier.size(32.dp)) }
        atStop.isEmpty() && nearby.isEmpty() ->
            Text(
                if (query.isBlank()) stringResource(Res.string.ride_other_empty) else stringResource(Res.string.ride_picker_none_for_line, query.trim()),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = FjordDimens.space4),
            )
        else -> {
            val stopName = picker.atStopName
            if (atStop.isNotEmpty() && stopName != null) {
                SectionLabel(stringResource(Res.string.ride_picker_left_stop, stopName))
                atStop.forEach { CandidateRow(it, nowMillis, onClick = { onPick(it) }, leadingTime = true) }
            }
            if (nearby.isNotEmpty()) {
                if (atStop.isNotEmpty()) SectionLabel(stringResource(Res.string.ride_picker_nearby))
                nearby.forEach { CandidateRow(it, nowMillis, onClick = { onPick(it) }, leadingTime = true) }
            }
        }
    }
    if (!picker.byHand) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = FjordDimens.space2),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) {
                Icon(PulseIcons.ArrowBack, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(FjordDimens.space2))
                Text(stringResource(Res.string.ride_back))
            }
            TextButton(onClick = onDecline) {
                Text(stringResource(Res.string.ride_not_on_transport), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A line number is short ("L1", "FB2", "110"); longer text cannot match one. */
private const val MAX_LINE_LENGTH = 6

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = FjordDimens.space3, bottom = FjordDimens.space1).semantics { heading() },
    )
}

/** Why the app would read the motion activity, before the system asks. */
@Composable
private fun MotionAccessQuestion(
    onAllow: () -> Unit,
    onSkip: () -> Unit,
) {
    Icon(
        PulseIcons.Sensors,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(bottom = FjordDimens.space2).size(32.dp),
    )
    QuestionHeader(stringResource(Res.string.ride_motion_title), stringResource(Res.string.ride_motion_body))
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = FjordDimens.space2),
        horizontalArrangement = Arrangement.spacedBy(FjordDimens.space2),
    ) {
        OutlinedButton(onClick = onSkip, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.not_now)) }
        Button(onClick = onAllow, modifier = Modifier.weight(1f)) { Text(stringResource(Res.string.ride_motion_allow)) }
    }
}

/** A line the user may be on: pill, destination, and where and when it left ("Left Jernbanetorget 19:41"). */
@Composable
private fun CandidateRow(
    candidate: RideCandidate,
    nowMillis: Long,
    onClick: () -> Unit,
    leadingTime: Boolean = false,
    highlighted: Boolean = false,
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
                .then(if (highlighted) Modifier.background(MaterialTheme.colorScheme.primaryContainer) else Modifier)
                .clickable(onClick = onClick)
                .padding(horizontal = if (highlighted) FjordDimens.space2 else 0.dp, vertical = FjordDimens.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FjordDimens.space3),
    ) {
        if (leadingTime) {
            Text(time, style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold), softWrap = false, modifier = Modifier.widthIn(min = 48.dp))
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
        Icon(PulseIcons.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/**
 * "On board?" beside the nearest stop's name: the line picker, without waiting to be asked.
 * [iconOnly] where the words would leave the name no room.
 */
@Composable
internal fun OnBoardButton(
    iconOnly: Boolean = false,
    onClick: () -> Unit,
) {
    val description = stringResource(Res.string.ride_on_board_button_description)
    FilledTonalButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = FjordDimens.space3),
        modifier = Modifier.heightIn(min = 40.dp).semantics { contentDescription = description },
    ) {
        Icon(PulseIcons.Train, contentDescription = null, modifier = Modifier.size(18.dp))
        if (!iconOnly) {
            Spacer(Modifier.width(FjordDimens.space1))
            Text(stringResource(Res.string.ride_on_board_button), maxLines = 1)
        }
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
        // The last one it calls at: a shortened trip keeps its cancelled stops in the list.
        val lastServed = ride.stops.indexOfLast { !it.isCancelled }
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
                    time = hhmm(if (offset == 0) stop.leavesTime else stop.expectedTime),
                    name = stop.name,
                    sub =
                        when {
                            offset == 0 && past -> stringResource(Res.string.ride_you_got_on, hhmm(stop.leavesTime))
                            isNext -> {
                                val minutes = minutesUntil(stop.expectedTime, nowMillis) ?: 0
                                if (minutes <= 0) {
                                    stringResource(Res.string.ride_next_stop_now)
                                } else {
                                    stringResource(Res.string.ride_next_stop_in, minutes.toInt())
                                }
                            }
                            stop.isCancelled -> stringResource(Res.string.cancelled)
                            index == lastServed -> stringResource(Res.string.ride_last_stop)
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
            modifier = Modifier.width(clockColumnWidth(52.dp)).padding(top = 10.dp),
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
    val arrival = trip.arrivalClock(nowMillis) ?: hhmm(trip.expectedEndTime)
    val getOff = stringResource(Res.string.ride_route_description, route.getOffName, hhmm(route.getOffTime), arrival)
    val goesOn = route.after.any { it.lineName != null || it.durationMinutes > 0 }
    val description = if (goesOn) getOff + ". " + spokenLegs(trip.copy(legs = route.after)) else getOff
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
            if (goesOn) {
                TripLegs(trip = trip.copy(legs = route.after), color = onRoute, maxLines = 1)
            } else {
                Text(stringResource(Res.string.ride_then_arrive), style = MaterialTheme.typography.bodyMedium, color = onRoute)
            }
        }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.clearAndSetSemantics { }) {
            val minutes = trip.expectedEndTime?.let { minutesUntil(it, nowMillis) }
            minutes?.let { Text(tripDurationText(it.toInt()), style = MaterialTheme.typography.labelLarge, color = onRoute) }
            Text(withRaisedDays(stringResource(Res.string.route_arrival, arrival)), style = MaterialTheme.typography.labelSmall, color = onRoute)
        }
    }
}
