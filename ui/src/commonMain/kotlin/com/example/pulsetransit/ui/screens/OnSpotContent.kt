package com.example.pulsetransit.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import com.example.pulsetransit.data.OnSpotSplit
import com.example.pulsetransit.data.SamplePlace
import com.example.pulsetransit.data.StopPlace
import com.example.pulsetransit.data.TripInfo
import com.example.pulsetransit.data.TripTime
import com.example.pulsetransit.data.autoTripOptionCount
import com.example.pulsetransit.data.currentTrip
import com.example.pulsetransit.data.visibleTripOptionCount
import com.example.pulsetransit.platform.LocationAccuracy
import com.example.pulsetransit.theme.FjordDimens
import com.example.pulsetransit.theme.PulseIcons
import com.example.pulsetransit.theme.PulseTheme
import com.example.pulsetransit.theme.type
import com.example.pulsetransit.ui.components.AdaptiveSheet
import com.example.pulsetransit.ui.components.Callout
import com.example.pulsetransit.ui.components.DestinationTripSaver
import com.example.pulsetransit.ui.components.DestinationTripsSheet
import com.example.pulsetransit.ui.components.LoadingPlaceholderList
import com.example.pulsetransit.ui.components.PlaceRow
import com.example.pulsetransit.ui.components.RefreshingIndicator
import com.example.pulsetransit.ui.components.ScreenMessage
import com.example.pulsetransit.ui.components.StopBoardPanel
import com.example.pulsetransit.ui.components.StopDistance
import com.example.pulsetransit.ui.components.TemporaryRouteActions
import com.example.pulsetransit.ui.components.TripDetailsSheet
import com.example.pulsetransit.ui.components.TripLegs
import com.example.pulsetransit.ui.components.clockText
import com.example.pulsetransit.ui.components.leavesInText
import com.example.pulsetransit.ui.components.loadFailureIcon
import com.example.pulsetransit.ui.components.stopDistanceDescription
import com.example.pulsetransit.ui.components.tripDurationText
import com.example.pulsetransit.ui.components.withRaisedDays
import com.example.pulsetransit.ui.platform.AppPermission
import com.example.pulsetransit.ui.platform.rememberLocationAccess
import com.example.pulsetransit.ui.platform.rememberPermissionRequest
import com.example.pulsetransit.ui.resources.*
import com.example.pulsetransit.ui.screens.routecards.arrivalClock
import com.example.pulsetransit.ui.sensors.StopDirection
import com.example.pulsetransit.ui.viewmodel.NearbyStop
import com.example.pulsetransit.ui.viewmodel.OnSpotLocation
import com.example.pulsetransit.ui.viewmodel.OnSpotRoutePrompt
import com.example.pulsetransit.ui.viewmodel.OnSpotRoutePromptLayout
import com.example.pulsetransit.ui.viewmodel.StopBoardViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import java.util.Locale
import kotlin.time.Clock

// Heights the auto route count is worked out from: one alternative's row, and a destination
// card's title and padding. Both grow with the font scale.
private const val TRIP_ROW_HEIGHT_DP = 64f
private const val DESTINATION_HEADER_HEIGHT_DP = 72f

// The routes/stop split: the bar a folded section keeps, the size below which a dropped section
// folds to it, and the grip between the two.
private val SPLIT_BAR_SIZE = 56.dp
private val SPLIT_MIN_SECTION_SIZE = 120.dp

// Route rows need more width than height.
private val SPLIT_MIN_SECTION_WIDTH = 240.dp

/** From this text size the half-width stop panel's "On board?" is its icon alone. */
private const val LARGE_TEXT_SCALE = 1.5f
private val SPLIT_HANDLE_SIZE = 20.dp

private const val METRES_PER_KILOMETRE = 1000

// The route prompt: its padding, and its search row's height, a text field's.
private val PROMPT_PADDING = FjordDimens.space4
private val PROMPT_SEARCH_MIN_HEIGHT = 56.dp

/**
 * The on-spot board below the header: route alternatives to each destination from where the
 * device is, taking most of the space, and the nearest stop's departures beside or below them.
 */
@Composable
fun OnSpotContent(
    uiState: StopBoardViewModel.UiState,
    viewModel: StopBoardViewModel,
    isLandscape: Boolean,
    onNavigateToSettings: () -> Unit,
    onSearchRoute: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val onRetryLocation = rememberLocationAccess(onGranted = viewModel::retryLocation)
    // Either answer goes on to the line picker; the ViewModel reads the access back itself.
    val requestMotion = rememberPermissionRequest(AppPermission.ACTIVITY) { viewModel.onMotionAccessAnswered() }
    uiState.rideQuestion?.let { question ->
        RideQuestionSheet(
            question = question,
            onPick = viewModel::confirmRide,
            onOtherLines = viewModel::openOtherLines,
            onBack = viewModel::closeOtherLines,
            onDecline = viewModel::declineRide,
            onAllowMotion = requestMotion,
            onSkipMotion = viewModel::skipMotionAccess,
        )
    }

    val location = uiState.location
    when {
        // Nothing near to show, and routes from abroad are no use: offer a place in Norway instead.
        uiState.isOutsideNorway -> OutsideNorway(onTrySamplePlace = viewModel::useSamplePlace, modifier = modifier)
        location is OnSpotLocation.Located -> {
            val samplePlace = uiState.samplePlace
            val proposal = uiState.walkingSpeedProposal
            if (samplePlace == null && proposal == null) {
                LocatedContent(uiState, viewModel, isLandscape, onNavigateToSettings, onSearchRoute, modifier)
            } else {
                Column(modifier = modifier) {
                    if (samplePlace != null) {
                        SamplePlaceCallout(
                            place = samplePlace,
                            onUseDeviceLocation = viewModel::useDeviceLocation,
                            modifier = Modifier.padding(start = 6.dp, top = 6.dp, end = 6.dp),
                        )
                    }
                    if (proposal != null) {
                        WalkingPaceProposalCallout(
                            proposal = proposal,
                            onAccept = viewModel::acceptWalkingSpeedProposal,
                            onDismiss = viewModel::dismissWalkingSpeedProposal,
                            modifier = Modifier.padding(start = 6.dp, top = 6.dp, end = 6.dp),
                        )
                    }
                    LocatedContent(uiState, viewModel, isLandscape, onNavigateToSettings, onSearchRoute, Modifier.weight(1f))
                }
            }
        }
        else ->
            LocationStatus(
                location,
                uiState.routeDestinations,
                onRetry = onRetryLocation,
                onTrySamplePlace = viewModel::useSamplePlace,
                modifier = modifier,
            )
    }
}

/**
 * The device is outside Norway, where Entur has nothing: says so, and offers to try the board as
 * if standing at one of the [SamplePlace]s (for testers and store reviewers abroad).
 */
@Composable
private fun OutsideNorway(
    onTrySamplePlace: (SamplePlace) -> Unit,
    modifier: Modifier,
) {
    Box(modifier = modifier.verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
        ScreenMessage(
            title = stringResource(Res.string.outside_norway_title),
            body = stringResource(Res.string.outside_norway_body),
            icon = PulseIcons.Map,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FjordDimens.space2)) {
                SamplePlace.entries.forEachIndexed { index, place ->
                    val label = stringResource(Res.string.sample_place_try, place.displayName)
                    if (index == 0) {
                        Button(onClick = { onTrySamplePlace(place) }) { Text(label) }
                    } else {
                        OutlinedButton(onClick = { onTrySamplePlace(place) }) { Text(label) }
                    }
                }
            }
        }
    }
}

/** Says the board is at a sample place, not where the device is, with the way back. */
@Composable
private fun SamplePlaceCallout(
    place: SamplePlace,
    onUseDeviceLocation: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Callout(
        title = stringResource(Res.string.sample_place_active_title),
        body = stringResource(Res.string.sample_place_active, place.displayName),
        icon = PulseIcons.EditLocationAlt,
        modifier = modifier,
    ) {
        TextButton(onClick = onUseDeviceLocation) { Text(stringResource(Res.string.sample_place_use_mine)) }
    }
}

@Composable
private fun LocatedContent(
    uiState: StopBoardViewModel.UiState,
    viewModel: StopBoardViewModel,
    isLandscape: Boolean,
    onNavigateToSettings: () -> Unit,
    onSearchRoute: () -> Unit,
    modifier: Modifier,
) {
    OnSpotSplitBoard(
        uiState = uiState,
        isLandscape = isLandscape,
        onSplitChange = viewModel::setOnSpotSplit,
        routes = { countHeight, onContentHeight, sectionModifier ->
            RoutesSection(
                uiState = uiState,
                viewModel = viewModel,
                onNavigateToSettings = onNavigateToSettings,
                onSearchRoute = onSearchRoute,
                countHeight = countHeight,
                onContentHeight = onContentHeight,
                modifier = sectionModifier,
            )
        },
        stop = { sectionModifier -> NearbyStopSection(uiState, viewModel, isBesideRoutes = isLandscape, modifier = sectionModifier) },
        modifier = modifier,
    )
}

/**
 * The routes and the stop sharing the board along the split the user drags, each folding to a bar
 * below its minimum. [routes] gets the height its contents are counted for (null: its own, in
 * landscape) and reports the height they take, so the stop gets what the routes leave.
 */
@Composable
private fun OnSpotSplitBoard(
    uiState: StopBoardViewModel.UiState,
    isLandscape: Boolean,
    onSplitChange: (Float) -> Unit,
    routes: @Composable (countHeight: Dp?, onContentHeight: (Float?) -> Unit, modifier: Modifier) -> Unit,
    stop: @Composable (modifier: Modifier) -> Unit,
    modifier: Modifier,
) {
    BoxWithConstraints(modifier = modifier.padding(6.dp)) {
        // Sizes along the split's axis, in dp, as OnSpotSplit takes them.
        val total = ((if (isLandscape) maxWidth else maxHeight) - SPLIT_HANDLE_SIZE).value
        val bar = SPLIT_BAR_SIZE.value
        val fontScale = LocalDensity.current.fontScale
        val wantedMin = if (isLandscape) OnSpotSplit.minSectionWidth(SPLIT_MIN_SECTION_WIDTH.value, fontScale) else SPLIT_MIN_SECTION_SIZE.value
        val min = OnSpotSplit.minSectionSize(total, wantedMin)
        // How tall the routes' cards are, measured; null while they show something else.
        var routesContentHeight by remember { mutableStateOf<Float?>(null) }

        // The routes get no more than their cards need, the stop taking the rest.
        fun fitted(split: Float) =
            OnSpotSplit.fittedRoutesSize(
                split = split,
                totalSize = total,
                barSize = bar,
                minSize = min,
                contentSize = routesContentHeight?.takeUnless { isLandscape } ?: Float.POSITIVE_INFINITY,
            )
        val target = fitted(uiState.onSpotSplit)
        var isDragging by remember { mutableStateOf(false) }
        // A new size (rotation, a window resize) jumps there; a new split or content animates to
        // it, though not while dragged, so the grip follows the finger.
        val routesSize = remember(total) { Animatable(target) }
        LaunchedEffect(target, isDragging) { if (!isDragging) routesSize.animateTo(target) }

        val scope = rememberCoroutineScope()
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val dragState =
            rememberDraggableState { deltaPx ->
                val delta = with(density) { deltaPx.toDp().value }
                scope.launch { routesSize.snapTo(OnSpotSplit.dragRoutesSize(routesSize.value, delta, total, bar)) }
            }

        // A folded bar opens when dragged, but the section turns back into its content on the way,
        // so the drag sits on a wrapper that stays and is kept enabled until the drag ends.
        fun drag(enabled: Boolean = true) =
            Modifier.draggable(
                state = dragState,
                orientation = if (isLandscape) Orientation.Horizontal else Orientation.Vertical,
                enabled = enabled || isDragging,
                // In a right-to-left row the routes are on the right, so dragging right shrinks them.
                reverseDirection = isLandscape && layoutDirection == LayoutDirection.Rtl,
                onDragStarted = { isDragging = true },
                onDragStopped = {
                    isDragging = false
                    val split = OnSpotSplit.settle(routesSize.value, total, min)
                    onSplitChange(split)
                    routesSize.animateTo(fitted(split))
                },
            )
        val onExpand = { onSplitChange(OnSpotSplit.DEFAULT) }

        // A section dragged below its minimum shows the bar it will fold to.
        val routesFolded = OnSpotSplit.isFolded(routesSize.value, min)
        val stopFolded = OnSpotSplit.isFolded(total - routesSize.value, min)
        // How many alternatives show follows the routes' share, not the fitted size, or showing
        // fewer would leave room for fewer still. Landscape counts the full height.
        val countHeight =
            when {
                isLandscape -> null
                isDragging -> routesSize.value.dp
                else -> OnSpotSplit.routesSize(uiState.onSpotSplit, total, bar, min).dp
            }
        val routesPart: @Composable (Modifier) -> Unit = { sectionModifier ->
            Box(modifier = sectionModifier.then(drag(enabled = routesFolded))) {
                Crossfade(targetState = routesFolded, label = "routesFolded") { folded ->
                    if (folded) {
                        FoldedSection(
                            // Says what it hides: "Show routes · 2 destinations", or "Find a route"
                            // when it hides the route prompt.
                            label =
                                listOf(
                                    stringResource(Res.string.on_spot_show_routes),
                                    if (uiState.onSpotRoutePrompt.isShown) {
                                        stringResource(Res.string.search_route)
                                    } else {
                                        val count = uiState.shownRouteDestinations.size
                                        pluralStringResource(Res.plurals.on_spot_destinations, count, count)
                                    },
                                ).joinToString(" · "),
                            icon = PulseIcons.Directions,
                            expandLabel = stringResource(Res.string.on_spot_show_routes),
                            edge = if (isLandscape) FoldedEdge.START else FoldedEdge.TOP,
                            onExpand = onExpand,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        routes(countHeight, { routesContentHeight = it }, Modifier.fillMaxSize())
                    }
                }
            }
        }
        val stopPart: @Composable (Modifier) -> Unit = { sectionModifier ->
            Box(modifier = sectionModifier.then(drag(enabled = stopFolded))) {
                Crossfade(targetState = stopFolded, label = "stopFolded") { folded ->
                    if (folded) {
                        val shown = uiState.favorites.firstOrNull()
                        val distance = uiState.nearbyStops.firstOrNull { it.stop.id == shown?.id }?.shownDistanceMeters
                        val ride = uiState.ride
                        FoldedSection(
                            // Says what it hides: "Show departures · Oslo S · 83 m", or the ride.
                            label =
                                if (ride != null) {
                                    listOf(stringResource(Res.string.ride_on_board), ride.line, ride.destination).joinToString(" · ")
                                } else {
                                    listOfNotNull(
                                        stringResource(Res.string.on_spot_show_departures),
                                        shown?.name,
                                        distance?.let { distanceText(it) },
                                    ).joinToString(" · ")
                                },
                            icon = PulseIcons.DirectionsBus,
                            expandLabel = stringResource(Res.string.on_spot_show_departures),
                            edge = if (isLandscape) FoldedEdge.END else FoldedEdge.BOTTOM,
                            onExpand = onExpand,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        stop(Modifier.fillMaxSize())
                    }
                }
            }
        }
        if (isLandscape) {
            Row(modifier = Modifier.fillMaxSize()) {
                routesPart(Modifier.width(routesSize.value.dp).fillMaxHeight())
                SplitHandle(isVertical = true, modifier = Modifier.width(SPLIT_HANDLE_SIZE).fillMaxHeight().then(drag()))
                stopPart(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(modifier = Modifier.fillMaxSize()) {
                routesPart(Modifier.height(routesSize.value.dp).fillMaxWidth())
                SplitHandle(isVertical = false, modifier = Modifier.height(SPLIT_HANDLE_SIZE).fillMaxWidth().then(drag()))
                stopPart(Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

/** The grip between the routes and the stop, dragged to share the board between them. */
@Composable
private fun SplitHandle(
    isVertical: Boolean,
    modifier: Modifier,
) {
    val description = stringResource(Res.string.on_spot_resize)
    Box(modifier = modifier.semantics { contentDescription = description }, contentAlignment = Alignment.Center) {
        Box(
            modifier =
                Modifier
                    .size(width = if (isVertical) 4.dp else 32.dp, height = if (isVertical) 32.dp else 4.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f), RoundedCornerShape(2.dp)),
        )
    }
}

/** The board edge a folded section sits at, which its arrow points away from. */
private enum class FoldedEdge { TOP, BOTTOM, START, END }

/**
 * A section folded to a bar at its [edge], like a bottom sheet: tapped, it opens to the default
 * split; dragged, it opens as far as it is pulled. Side bars, in landscape, are too narrow for the label.
 */
@Composable
private fun FoldedSection(
    label: String,
    icon: ImageVector,
    expandLabel: String,
    edge: FoldedEdge,
    onExpand: () -> Unit,
    modifier: Modifier,
) {
    val arrow =
        when (edge) {
            FoldedEdge.TOP -> PulseIcons.KeyboardArrowDown
            FoldedEdge.BOTTOM -> PulseIcons.KeyboardArrowUp
            FoldedEdge.START -> PulseIcons.ChevronRight
            FoldedEdge.END -> PulseIcons.ChevronLeft
        }
    Box(
        modifier =
            modifier
                .clip(RoundedCornerShape(FjordDimens.radiusLg))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable(onClickLabel = expandLabel, onClick = onExpand),
    ) {
        if (edge == FoldedEdge.START || edge == FoldedEdge.END) {
            Column(
                modifier = Modifier.fillMaxSize().semantics(mergeDescendants = true) { contentDescription = label },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Icon(icon, contentDescription = null)
                Icon(arrow, contentDescription = null)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(icon, contentDescription = null)
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(arrow, contentDescription = null)
            }
        }
    }
}

/**
 * Before a fix: "Finding your location…" over the routes and stop as skeletons, so the layout
 * doesn't jump when it comes. Without one: why (denied, T5, or unavailable, T5 with Try again),
 * leaving the header so search and Settings stay in reach.
 */
@Composable
private fun LocationStatus(
    location: OnSpotLocation,
    destinations: List<StopPlace>,
    onRetry: () -> Unit,
    onTrySamplePlace: (SamplePlace) -> Unit,
    modifier: Modifier,
) {
    // Without a location the device may well be abroad (a tester, a store reviewer): offer a place in Norway.
    val trySample: @Composable () -> Unit = {
        val place = SamplePlace.entries.first()
        TextButton(onClick = { onTrySamplePlace(place) }) {
            Text(stringResource(Res.string.sample_place_hint) + " " + stringResource(Res.string.sample_place_try, place.displayName))
        }
    }
    when (location) {
        OnSpotLocation.PermissionDenied ->
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                ScreenMessage(
                    title = stringResource(Res.string.on_spot_denied_title),
                    body = stringResource(Res.string.location_denied),
                    icon = PulseIcons.LocationOff,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FjordDimens.space2)) {
                        Button(onClick = onRetry) { Text(stringResource(Res.string.location_allow)) }
                        Text(
                            stringResource(Res.string.on_spot_search_hint),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        trySample()
                    }
                }
            }
        OnSpotLocation.Unavailable ->
            Box(modifier = modifier, contentAlignment = Alignment.Center) {
                ScreenMessage(
                    title = stringResource(Res.string.location_unavailable),
                    body = stringResource(Res.string.on_spot_unavailable_body),
                    icon = PulseIcons.WrongLocation,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(FjordDimens.space2)) {
                        OutlinedButton(onClick = onRetry) { Text(stringResource(Res.string.try_again)) }
                        trySample()
                    }
                }
            }
        else -> {
            val approximate = (location as? OnSpotLocation.Locating)?.accuracy == LocationAccuracy.APPROXIMATE
            Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(FjordDimens.space3)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(FjordDimens.space2)) {
                    Icon(PulseIcons.MyLocation, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Text(
                        stringResource(if (approximate) Res.string.locating_approximate else Res.string.locating_precise),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                destinations.forEach { FastestTripPlaceholder(destinationName = it.name) }
                Column(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(FjordDimens.radiusLg))
                            .background(MaterialTheme.colorScheme.surface)
                            .padding(FjordDimens.space4),
                ) { LoadingPlaceholderList() }
            }
        }
    }
}

/**
 * The route alternatives, as many per destination as fit [countHeight] (or the section's own
 * height when null), or the route prompt when there are none to show. The height of the cards or
 * the prompt goes to [onContentHeight].
 */
@Composable
private fun RoutesSection(
    uiState: StopBoardViewModel.UiState,
    viewModel: StopBoardViewModel,
    onNavigateToSettings: () -> Unit,
    onSearchRoute: () -> Unit,
    countHeight: Dp?,
    onContentHeight: (Float?) -> Unit,
    modifier: Modifier,
) {
    DisposableEffect(Unit) { onDispose { onContentHeight(null) } }
    // The tapped alternative, with its destination's id; the details follow its refreshes. Keyed by
    // name, since turning the device moves this section from a column to a row.
    var detailsTrip by rememberSaveable(key = "on_spot_trip_details", stateSaver = DestinationTripSaver) {
        mutableStateOf<Pair<String, TripInfo>?>(null)
    }
    detailsTrip?.let { (destinationId, selected) ->
        TripDetailsSheet(
            trip = currentTrip(uiState.fastestTrips[destinationId], selected),
            showDelays = uiState.showDelays,
            showMessages = uiState.showMessages,
            loadLegStops = viewModel::tripLegStops,
            onDismiss = { detailsTrip = null },
            onFilterOutLine = viewModel::filterOutLine,
        )
    }
    // A destination's own, longer list of routes, opened from its card's title.
    uiState.destinationTrips?.let { list ->
        DestinationTripsSheet(
            list = list,
            originLabel = stringResource(Res.string.route_from_here),
            isOnline = uiState.isOnline,
            showDelays = uiState.showDelays,
            showMessages = uiState.showMessages,
            onRefresh = viewModel::refreshDestinationTrips,
            onLoadLater = viewModel::loadLaterDestinationTrips,
            loadLegStops = viewModel::tripLegStops,
            onFilterOutLine = viewModel::filterOutLine,
            onDismiss = viewModel::closeDestinationTrips,
        )
    }
    val prompt = uiState.onSpotRoutePrompt
    if (prompt.isShown) {
        RoutePrompt(
            prompt = prompt,
            arrivedAt = uiState.arrivedDestination?.name,
            suggestions = uiState.onSpotRouteSuggestions,
            recentIds = remember(uiState.recentDestinations) { uiState.recentDestinations.map { it.id }.toSet() },
            availableHeight = countHeight,
            onSearch = onSearchRoute,
            onPick = viewModel::showTemporaryDestination,
            onAddDestination = onNavigateToSettings,
            onContentHeight = onContentHeight,
            modifier = modifier,
        )
        return
    }
    // A destination with no route is left out once it has loaded, as on the wall board, except
    // the searched-for one, which says so and keeps its buttons.
    val destinations = uiState.shownRouteDestinations
    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val fontScale = density.fontScale
        val autoCount =
            autoTripOptionCount(
                availableHeight = (countHeight ?: maxHeight).value,
                destinationCount = destinations.size,
                rowHeight = TRIP_ROW_HEIGHT_DP * fontScale,
                headerHeight = DESTINATION_HEADER_HEIGHT_DP * fontScale,
            )
        val count = visibleTripOptionCount(uiState.tripOptionsCount, autoCount)
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .wrapContentHeight(Alignment.Top)
                    .onSizeChanged { onContentHeight(with(density) { it.height.toDp().value }) },
        ) {
            uiState.ride?.let { ride -> RideRoutesLabel(ride, modifier = Modifier.padding(bottom = FjordDimens.space2)) }
            if (uiState.ride == null && (uiState.location as? OnSpotLocation.Located)?.accuracy == LocationAccuracy.APPROXIMATE) {
                // Distances and walks come from a rough fix until a precise one replaces it (T4).
                ApproximateTag(modifier = Modifier.padding(bottom = FjordDimens.space2))
            }
            destinations.forEach { destination ->
                key(destination.id) {
                    DestinationRoutesCard(
                        destination = destination,
                        trips = uiState.fastestTrips[destination.id],
                        count = count,
                        isRefreshing = destination.id in uiState.loadingTripDestinationIds,
                        isFailed = destination.id in uiState.failedTripDestinationIds,
                        noRouteTime = uiState.noRouteTime(destination.id),
                        isOnline = uiState.isOnline,
                        onTripClick = { detailsTrip = destination.id to it },
                        onOpenAll = { viewModel.openDestinationTrips(destination.id) },
                        onBoardRoute = if (uiState.ride != null) uiState::onBoardRoute else null,
                        actions =
                            if (destination.id == uiState.temporaryDestination?.id) {
                                {
                                    TemporaryRouteActions(
                                        time = uiState.temporaryTripTime,
                                        onTimeChange = { viewModel.setTripTime(it) },
                                        canSave = uiState.canSaveTemporaryDestination,
                                        onSave = { viewModel.saveTemporaryDestination() },
                                        onDismiss = { viewModel.dismissTemporaryDestination() },
                                    )
                                }
                            } else {
                                null
                            },
                    )
                }
            }
        }
    }
}

/**
 * What the routes section shows when it has no route card ([prompt] says why, or
 * [arrivedAt], the destination the user is already at): a row like a search
 * field that opens the route search ([onSearch]), "Add destination" when none is saved, and below
 * them as many [suggestions] as fit [availableHeight] (null: the section's own height), each routed
 * to with one tap ([onPick]). Its height goes to [onContentHeight], so the stop gets the rest.
 *
 * [availableHeight] is the height the section is given, not the one it shrinks to around the
 * prompt, or showing fewer rows would leave room for fewer still. Where even the title does not fit
 * (the section's minimum, a large font), the suggestions go first, then the button, then the title:
 * the search row always shows.
 */
@Composable
private fun RoutePrompt(
    prompt: OnSpotRoutePrompt,
    arrivedAt: String?,
    suggestions: List<StopPlace>,
    recentIds: Set<String>,
    availableHeight: Dp?,
    onSearch: () -> Unit,
    onPick: (StopPlace) -> Unit,
    onAddDestination: () -> Unit,
    onContentHeight: (Float?) -> Unit,
    modifier: Modifier,
) {
    val title =
        when (prompt) {
            OnSpotRoutePrompt.NO_DESTINATIONS -> Res.string.on_spot_no_destinations_title
            OnSpotRoutePrompt.NONE_ACTIVE -> Res.string.on_spot_none_active_title
            OnSpotRoutePrompt.NONE_FOUND, OnSpotRoutePrompt.NONE -> Res.string.on_spot_none_found_title
        }
    val density = LocalDensity.current
    BoxWithConstraints(modifier = modifier) {
        val inner = (availableHeight ?: maxHeight) - PROMPT_PADDING * 2
        Box(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Layout(
                contents =
                    listOf(
                        {
                            Text(
                                arrivedAt?.let { stringResource(Res.string.widget_at_destination, it) } ?: stringResource(title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        },
                        { PromptSearchRow(onSearch) },
                        {
                            if (prompt.offersAddDestination) {
                                OutlinedButton(onClick = onAddDestination) {
                                    Icon(PulseIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(FjordDimens.space2))
                                    Text(stringResource(Res.string.add_destination))
                                }
                            }
                        },
                        {
                            suggestions.forEach { place ->
                                key(place.id) { PlaceRow(place, query = "", onPick = onPick, recent = place.id in recentIds) }
                            }
                        },
                    ),
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .onSizeChanged { onContentHeight(with(density) { it.height.toDp().value }) }
                        .clip(RoundedCornerShape(FjordDimens.radiusLg))
                        .background(MaterialTheme.colorScheme.surface)
                        .padding(PROMPT_PADDING),
            ) { parts, constraints ->
                val child = Constraints(maxWidth = constraints.maxWidth)
                val titlePlaceable = parts[0].first().measure(child)
                val search = parts[1].first().measure(child)
                val button = parts[2].firstOrNull()?.measure(child)
                val rows = parts[3].map { it.measure(child) }
                val gap = FjordDimens.space3.roundToPx()
                val available = inner.roundToPx()

                fun fixed(
                    withTitle: Boolean,
                    withButton: Boolean,
                ) = search.height +
                    (if (withTitle) titlePlaceable.height + gap else 0) +
                    (if (withButton && button != null) button.height + gap else 0)
                // The search row stays; the button goes before the title.
                val shownButton = button?.takeIf { fixed(withTitle = true, withButton = true) <= available }
                val showTitle = fixed(withTitle = true, withButton = shownButton != null) <= available
                val fixedHeight = fixed(showTitle, shownButton != null)
                val rowsGap = FjordDimens.space2.roundToPx()
                val shownRows =
                    OnSpotRoutePromptLayout.visibleSuggestionRows(
                        availableHeight = available.toFloat(),
                        fixedHeight = (fixedHeight + rowsGap).toFloat(),
                        rowHeight = (rows.maxOfOrNull { it.height } ?: 0).toFloat(),
                        suggestionCount = rows.size,
                    )
                val rowsHeight = if (shownRows > 0) rowsGap + rows.take(shownRows).sumOf { it.height } else 0
                val height = (fixedHeight + rowsHeight).coerceIn(constraints.minHeight, constraints.maxHeight)
                layout(constraints.maxWidth, height) {
                    var y = 0
                    if (showTitle) {
                        titlePlaceable.place(0, y)
                        y += titlePlaceable.height + gap
                    }
                    search.place(0, y)
                    y += search.height
                    shownButton?.let {
                        y += gap
                        it.place(0, y)
                        y += it.height
                    }
                    if (shownRows > 0) y += rowsGap
                    rows.take(shownRows).forEach {
                        it.place(0, y)
                        y += it.height
                    }
                }
            }
        }
    }
}

/** A row drawn like a search field, "Where to?" over the hint, that opens the route search. */
@Composable
private fun PromptSearchRow(onSearch: () -> Unit) {
    val shape = RoundedCornerShape(FjordDimens.radiusMd)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = PROMPT_SEARCH_MIN_HEIGHT)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                .clickable(onClickLabel = stringResource(Res.string.search_route), role = Role.Button, onClick = onSearch)
                .padding(horizontal = FjordDimens.space4, vertical = FjordDimens.space2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FjordDimens.space3),
    ) {
        Icon(PulseIcons.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                stringResource(Res.string.on_spot_where_to),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                stringResource(Res.string.search_destination_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * The on-spot board below the header as the offscreen gallery draws it (`GalleryOnSpot`): the
 * real split, the route prompt and the stop's panel from [uiState] alone, nothing reacting to a tap.
 * Only for states whose routes section shows the prompt.
 */
@Composable
internal fun GalleryOnSpotContent(
    uiState: StopBoardViewModel.UiState,
    stopDirections: Map<String, StopDirection>,
    isLandscape: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        uiState.walkingSpeedProposal?.let { proposal ->
            WalkingPaceProposalCallout(
                proposal = proposal,
                onAccept = {},
                onDismiss = {},
                modifier = Modifier.padding(start = 6.dp, top = 6.dp, end = 6.dp),
            )
        }
        OnSpotSplitBoard(
            uiState = uiState,
            isLandscape = isLandscape,
            onSplitChange = {},
            routes = { countHeight, onContentHeight, sectionModifier ->
                RoutePrompt(
                    prompt = uiState.onSpotRoutePrompt,
                    arrivedAt = uiState.arrivedDestination?.name,
                    suggestions = uiState.onSpotRouteSuggestions,
                    recentIds = uiState.recentDestinations.map { it.id }.toSet(),
                    availableHeight = countHeight,
                    onSearch = {},
                    onPick = {},
                    onAddDestination = {},
                    onContentHeight = onContentHeight,
                    modifier = sectionModifier,
                )
            },
            stop = { sectionModifier ->
                val stop = uiState.favorites.first()
                StopBoardPanel(
                    stopPlace = stop,
                    departureGroups = uiState.departures.find { it.stopId == stop.id }?.groups,
                    modifier = sectionModifier,
                    header = {
                        StopPicker(
                            selected = stop,
                            approximate = false,
                            isSearching = false,
                            nearbyStops = uiState.nearbyStops,
                            directions = stopDirections,
                            isPinned = false,
                            onSelect = {},
                            onFollowNearest = {},
                        )
                    },
                )
            },
            modifier = Modifier.weight(1f),
        )
    }
}

/**
 * One destination's next [count] route alternatives, best first, with [actions] beside its title.
 * Its title opens [onOpenAll], the destination's longer list of routes.
 */
@Composable
private fun DestinationRoutesCard(
    destination: StopPlace,
    trips: List<TripInfo>?,
    count: Int,
    isRefreshing: Boolean,
    isFailed: Boolean,
    /** Set when Entur found no route: the time it was searched for. */
    noRouteTime: TripTime?,
    isOnline: Boolean,
    onTripClick: (TripInfo) -> Unit,
    onOpenAll: () -> Unit,
    /** While riding: each route read from on board, shown as "Off at …" instead. */
    onBoardRoute: ((TripInfo) -> com.example.pulsetransit.data.onboard.OnBoardRoute?)? = null,
    actions: (@Composable () -> Unit)? = null,
) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(bottom = FjordDimens.space2)
                .clip(RoundedCornerShape(FjordDimens.radiusLg))
                .background(if (trips == null) MaterialTheme.colorScheme.surfaceContainer else PulseTheme.colors.route),
    ) {
        when {
            trips == null ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.weight(1f)) {
                        if (isFailed) {
                            FastestTripUnavailable(destinationName = destination.name, isOnline = isOnline, isRetrying = isRefreshing)
                        } else if (noRouteTime != null) {
                            FastestTripNone(destinationName = destination.name, time = noRouteTime)
                        } else {
                            FastestTripPlaceholder(destinationName = destination.name)
                        }
                    }
                    actions?.invoke()
                }
            else -> {
                Box {
                    Column(modifier = Modifier.padding(vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // The title, with a chevron, opens every route there; the routes below
                            // keep their own taps, which open one route's details.
                            Row(
                                modifier =
                                    Modifier
                                        .weight(1f)
                                        .clickable(
                                            onClickLabel = stringResource(Res.string.route_more_description, destination.name),
                                            onClick = onOpenAll,
                                        ).padding(horizontal = 16.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = stringResource(Res.string.route_to, destination.name),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = PulseTheme.colors.onRoute,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Icon(
                                    PulseIcons.ChevronRight,
                                    contentDescription = null,
                                    tint = PulseTheme.colors.onRoute,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            actions?.invoke()
                        }
                        // Alternatives come and go as the split or the setting changes.
                        trips.forEachIndexed { index, trip ->
                            AnimatedVisibility(visible = index < count) {
                                Column {
                                    if (index > 0) {
                                        HorizontalDivider(
                                            modifier = Modifier.padding(horizontal = 16.dp),
                                            color = PulseTheme.colors.onRoute.copy(alpha = 0.15f),
                                        )
                                    }
                                    val fromBoard = onBoardRoute?.invoke(trip)
                                    if (fromBoard != null) {
                                        OnBoardTripRow(trip = trip, route = fromBoard, isFirst = index == 0, onClick = { onTripClick(trip) })
                                    } else {
                                        TripOptionRow(trip = trip, isFirst = index == 0, onClick = { onTripClick(trip) })
                                    }
                                }
                            }
                        }
                    }
                    if (isRefreshing) {
                        RefreshingIndicator(
                            modifier = Modifier.fillMaxWidth().height(2.dp).align(Alignment.BottomCenter),
                            color = PulseTheme.colors.onRoute.copy(alpha = 0.6f),
                        )
                    }
                }
            }
        }
    }
}

/**
 * One alternative: "19:41 in 4 min", the legs, then how long it takes and when it arrives. Also
 * the rows of an expanded route card on the wall board.
 */
@Composable
private fun TripOptionRow(
    trip: TripInfo,
    isFirst: Boolean,
    onClick: () -> Unit,
) {
    val onRoute = PulseTheme.colors.onRoute
    // Ticks on its own, so "in 4 min" counts down between refreshes of the trips.
    val nowMillis by produceState(Clock.System.now().toEpochMilliseconds()) {
        while (true) {
            delay(TRIP_ROW_CLOCK_TICK_MILLIS)
            value = Clock.System.now().toEpochMilliseconds()
        }
    }
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FjordDimens.space3),
    ) {
        Column {
            Text(
                text = clockText(trip.expectedStartTime, nowMillis),
                style = if (isFirst) PulseTheme.type.countdown else MaterialTheme.typography.titleMedium,
                color = if (isFirst) PulseTheme.colors.routeAccent else onRoute,
            )
            leavesInText(trip.expectedStartTime, nowMillis)?.let {
                Text(it, style = MaterialTheme.typography.labelSmall, color = onRoute)
            }
        }
        TripLegs(trip = trip, color = onRoute, maxLines = 2, modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(tripDurationText(trip.durationMinutes), style = MaterialTheme.typography.labelLarge, color = onRoute)
            trip.arrivalClock(nowMillis)?.let {
                Text(withRaisedDays(stringResource(Res.string.route_arrival, it)), style = MaterialTheme.typography.labelSmall, color = onRoute)
            }
        }
    }
}

/** "Approximate location": distances and walks are from a rough fix for now. */
@Composable
private fun ApproximateTag(modifier: Modifier = Modifier) {
    Row(
        modifier =
            modifier
                .clip(RoundedCornerShape(FjordDimens.radiusSm))
                .background(PulseTheme.colors.warningContainer)
                .padding(horizontal = FjordDimens.space2, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(FjordDimens.space1),
    ) {
        Icon(PulseIcons.NearMe, contentDescription = null, tint = PulseTheme.colors.onWarningContainer, modifier = Modifier.size(14.dp))
        Text(stringResource(Res.string.on_spot_approximate), style = MaterialTheme.typography.labelSmall, color = PulseTheme.colors.onWarningContainer)
    }
}

@Composable
private fun NearbyStopSection(
    uiState: StopBoardViewModel.UiState,
    viewModel: StopBoardViewModel,
    isBesideRoutes: Boolean,
    modifier: Modifier,
) {
    val ride = uiState.ride
    if (ride != null) {
        RidePanel(
            ride = ride,
            nextIndex = uiState.rideNextStopIndex,
            getOffFor = uiState.rideGetOffs,
            isLive = uiState.isOnline,
            onGotOff = viewModel::endRide,
            modifier = modifier,
        )
        return
    }
    val stop = uiState.favorites.firstOrNull()
    if (stop == null) {
        Box(
            modifier =
                modifier
                    .clip(RoundedCornerShape(FjordDimens.radiusLg))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(FjordDimens.space4),
            contentAlignment = Alignment.Center,
        ) {
            if (uiState.isNearbyFailed) {
                // Not "No stops": nobody could say. Searched again with every refresh.
                ScreenMessage(
                    title = stringResource(if (uiState.isOnline) Res.string.nearby_failed_title else Res.string.stale_no_internet_title),
                    body = stringResource(if (uiState.isOnline) Res.string.panel_failed_body else Res.string.nearby_offline_body),
                    icon = loadFailureIcon(uiState.isOnline),
                )
            } else if (uiState.isSearchingNearby || uiState.nearbyStops.isNotEmpty()) {
                LoadingPlaceholderList()
            } else {
                // Empty, not an error: routes still work, as the planner includes the walk.
                ScreenMessage(
                    title = stringResource(Res.string.no_stops_nearby),
                    body = stringResource(Res.string.on_spot_no_stops_body),
                    icon = PulseIcons.NearMeDisabled,
                )
            }
        }
        return
    }
    // The compass runs only while a stop's distance, and so its direction, is on screen.
    LifecycleStartEffect(viewModel) {
        viewModel.startCompass()
        onStopOrDispose { viewModel.stopCompass() }
    }
    val directions by viewModel.stopDirections.collectAsState()
    // Beside the routes, large text leaves the stop's name no room next to a worded button.
    val isLargeText = LocalDensity.current.fontScale >= LARGE_TEXT_SCALE
    StopBoardPanel(
        stopPlace = stop,
        departureGroups = uiState.departures.find { it.stopId == stop.id }?.groups,
        showDelays = uiState.showDelays,
        showMessages = uiState.showMessages,
        isLoading = stop.id in uiState.loadingStopIds,
        isExtended = stop.id in uiState.extendedStopIds,
        isFailed = stop.id in uiState.failedStopIds,
        isOnline = uiState.isOnline,
        canLoadMore = stop.id in uiState.canLoadMoreStopIds,
        isLoadingMore = stop.id in uiState.loadingMoreStopIds,
        onFilterOut = viewModel::filterOutLine,
        onSearchFurtherAhead = { viewModel.searchFurtherAhead(stop.id) },
        onLoadMore = { viewModel.loadMoreDepartures(stop.id) },
        loadJourney = { departure -> viewModel.journeyStopsAhead(departure, stop.id) },
        onBoard = if (uiState.samplePlace == null) viewModel::startRideFrom else null,
        // Asks for enough departures to fill the panel, as on the wall board.
        onRowCapacity = { rows -> viewModel.setPanelRowCapacity(stop.id, rows) },
        modifier = modifier,
        header = {
            StopPicker(
                selected = stop,
                approximate = (uiState.location as? OnSpotLocation.Located)?.accuracy == LocationAccuracy.APPROXIMATE,
                isSearching = uiState.isSearchingNearby,
                nearbyStops = uiState.nearbyStops,
                directions = directions,
                isPinned = uiState.isStopPinned,
                onSelect = viewModel::selectStop,
                onFollowNearest = viewModel::followNearest,
            )
            if (uiState.samplePlace == null) OnBoardButton(iconOnly = isBesideRoutes && isLargeText, onClick = viewModel::openLinePicker)
        },
    )
}

/**
 * The shown stop's name and distance ("83 m · Oslo", or "About 300 m" from a rough fix) with its
 * direction from [directions], opening a sheet of the stops within 1 km, nearest first; and "Back to
 * nearest" while another is chosen.
 */
@Composable
private fun RowScope.StopPicker(
    selected: StopPlace,
    approximate: Boolean,
    isSearching: Boolean,
    nearbyStops: List<NearbyStop>,
    directions: Map<String, StopDirection>,
    isPinned: Boolean,
    onSelect: (String) -> Unit,
    onFollowNearest: () -> Unit,
) {
    var choosing by rememberSaveable(key = "on_spot_choosing_stop") { mutableStateOf(false) }
    // None while at the stop: "Oslo S, Oslo" rather than "0 m".
    val distance = nearbyStops.firstOrNull { it.stop.id == selected.id }?.shownDistanceMeters
    val distanceLabel = distance?.let { distanceText(it) }?.let { if (approximate) stringResource(Res.string.distance_about, it) else it }
    Row(
        modifier =
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(FjordDimens.radiusSm))
                .clickable(onClickLabel = stringResource(Res.string.choose_stop)) { choosing = true },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Read as "Oslo S, 322 m, ahead to the left, Oslo", not with the separator drawn between them.
        val description =
            listOfNotNull(
                selected.name,
                distanceLabel?.let { stopDistanceDescription(it, directions[selected.id]) },
                selected.locality,
            ).joinToString(", ")
        Column(modifier = Modifier.weight(1f, fill = false).clearAndSetSemantics { contentDescription = description }) {
            Text(text = selected.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val style = MaterialTheme.typography.bodyMedium
                val color = MaterialTheme.colorScheme.onSurfaceVariant
                if (distanceLabel != null) StopDistance(distanceLabel, directions[selected.id], style, color = color)
                selected.locality?.let { locality ->
                    val text = if (distanceLabel != null) " · $locality" else locality
                    Text(text = text, style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Icon(PulseIcons.ExpandMore, contentDescription = null)
    }
    if (isPinned) {
        AssistChip(
            onClick = onFollowNearest,
            label = { Text(stringResource(Res.string.back_to_nearest)) },
            leadingIcon = { Icon(PulseIcons.MyLocation, contentDescription = null, Modifier.size(AssistChipDefaults.IconSize)) },
        )
    }
    if (choosing) {
        StopChooserSheet(
            selectedId = selected.id,
            nearbyStops = nearbyStops,
            directions = directions,
            isSearching = isSearching,
            approximate = approximate,
            onSelect = {
                choosing = false
                onSelect(it)
            },
            onDismiss = { choosing = false },
        )
    }
}

/** The stops within 1 km, nearest first with a comparable distance; the shown one checked. */
@Composable
private fun StopChooserSheet(
    selectedId: String,
    nearbyStops: List<NearbyStop>,
    directions: Map<String, StopDirection>,
    isSearching: Boolean,
    approximate: Boolean,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AdaptiveSheet(onDismiss = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 16.dp)) {
            Text(stringResource(Res.string.on_spot_stops_nearby), style = MaterialTheme.typography.headlineSmall)
            Spacer(modifier = Modifier.height(FjordDimens.space3))
            when {
                nearbyStops.isEmpty() && isSearching -> LoadingPlaceholderList()
                nearbyStops.isEmpty() ->
                    ScreenMessage(
                        title = stringResource(Res.string.no_stops_nearby),
                        body = stringResource(Res.string.on_spot_search_hint),
                        icon = PulseIcons.NearMeDisabled,
                    )
                else ->
                    LazyColumn {
                        items(nearbyStops, key = { it.stop.id }) { nearby ->
                            val selected = nearby.stop.id == selectedId
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = FjordDimens.touch)
                                        .clickable { onSelect(nearby.stop.id) }
                                        .semantics { this.selected = selected }
                                        .padding(vertical = FjordDimens.space2),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(FjordDimens.space3),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(nearby.stop.name, style = MaterialTheme.typography.bodyLarge)
                                    nearby.stop.locality?.let {
                                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                nearby.shownDistanceMeters?.let {
                                    val text = distanceText(it)
                                    StopDistance(
                                        if (approximate) stringResource(Res.string.distance_about, text) else text,
                                        directions[nearby.stop.id],
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (selected) Icon(PulseIcons.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
            }
        }
    }
}

@Composable
internal fun distanceText(meters: Int): String =
    if (meters < METRES_PER_KILOMETRE) {
        stringResource(Res.string.distance_meters, meters)
    } else {
        val kilometres = meters / METRES_PER_KILOMETRE.toFloat()
        stringResource(Res.string.distance_kilometers, String.format(Locale.getDefault(), "%.1f", kilometres))
    }

private const val TRIP_ROW_CLOCK_TICK_MILLIS = 1_000L
