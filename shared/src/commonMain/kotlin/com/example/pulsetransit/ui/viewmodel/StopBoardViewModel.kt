package com.example.pulsetransit.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pulsetransit.data.ARRIVED_RADIUS_METERS
import com.example.pulsetransit.data.AppMode
import com.example.pulsetransit.data.BoardRouteAlternatives
import com.example.pulsetransit.data.BurnInProtectionLevel
import com.example.pulsetransit.data.DateDisplayStyle
import com.example.pulsetransit.data.Departure
import com.example.pulsetransit.data.DepartureGroup
import com.example.pulsetransit.data.DestinationSchedule
import com.example.pulsetransit.data.DestinationTrips
import com.example.pulsetransit.data.DimLevel
import com.example.pulsetransit.data.DirectionSummary
import com.example.pulsetransit.data.EnturRepository
import com.example.pulsetransit.data.JourneyStop
import com.example.pulsetransit.data.MapAction
import com.example.pulsetransit.data.NorwayTimeZone
import com.example.pulsetransit.data.OnSpotSplit
import com.example.pulsetransit.data.Quay
import com.example.pulsetransit.data.RouteOptions
import com.example.pulsetransit.data.SamplePlace
import com.example.pulsetransit.data.SettingsRepository
import com.example.pulsetransit.data.Sourced
import com.example.pulsetransit.data.StopDepartures
import com.example.pulsetransit.data.StopPlace
import com.example.pulsetransit.data.ThemeMode
import com.example.pulsetransit.data.TripInfo
import com.example.pulsetransit.data.TripLeg
import com.example.pulsetransit.data.TripTime
import com.example.pulsetransit.data.WeatherInfo
import com.example.pulsetransit.data.WeatherRepository
import com.example.pulsetransit.data.differsFromNorwayTime
import com.example.pulsetransit.data.directionSummary
import com.example.pulsetransit.data.distanceMeters
import com.example.pulsetransit.data.earliestArriving
import com.example.pulsetransit.data.hasPassed
import com.example.pulsetransit.data.isArriveBy
import com.example.pulsetransit.data.isArrivedFrom
import com.example.pulsetransit.data.isHiddenBy
import com.example.pulsetransit.data.isInNorway
import com.example.pulsetransit.data.leaveByMillis
import com.example.pulsetransit.data.legStops
import com.example.pulsetransit.data.onboard.OnBoardRoute
import com.example.pulsetransit.data.onboard.PassingCall
import com.example.pulsetransit.data.onboard.Ride
import com.example.pulsetransit.data.onboard.RideCandidate
import com.example.pulsetransit.data.onboard.RideDetector
import com.example.pulsetransit.data.onboard.RideEndWatch
import com.example.pulsetransit.data.onboard.RideMatcher
import com.example.pulsetransit.data.onboard.RideQuestion
import com.example.pulsetransit.data.pace.PaceFix
import com.example.pulsetransit.data.pace.WalkingPaceRecorder
import com.example.pulsetransit.data.pace.WalkingSpeedProposal
import com.example.pulsetransit.data.review.ReviewPrompter
import com.example.pulsetransit.data.stopsAhead
import com.example.pulsetransit.platform.ClockFormatter
import com.example.pulsetransit.platform.ConnectivityMonitor
import com.example.pulsetransit.platform.LocationProvider
import com.example.pulsetransit.platform.LocationResult
import com.example.pulsetransit.ui.sensors.CameraMotionDetector
import com.example.pulsetransit.ui.sensors.CompassSensor
import com.example.pulsetransit.ui.sensors.MotionAccess
import com.example.pulsetransit.ui.sensors.NoCompassSensor
import com.example.pulsetransit.ui.sensors.NoVehicleMotionSensor
import com.example.pulsetransit.ui.sensors.StopDirection
import com.example.pulsetransit.ui.sensors.StopDirectionTracker
import com.example.pulsetransit.ui.sensors.SystemSensorManager
import com.example.pulsetransit.ui.sensors.VehicleMotionSensor
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

// The constructor is the DI seam: every collaborator is injected so the board runs on the JVM in
// tests. The function count is the board's public surface plus its refresh/clock loops. Its size
// is both modes sharing one departures pipeline; following the device lives in DeviceFollower.
@Suppress("LongParameterList", "TooManyFunctions", "LargeClass")
class StopBoardViewModel(
    private val enturRepository: EnturRepository,
    private val weatherRepository: WeatherRepository,
    private val settingsRepository: SettingsRepository,
    private val sensorManager: SystemSensorManager,
    private val cameraMotionDetector: CameraMotionDetector,
    private val clockFormatter: ClockFormatter,
    private val connectivityMonitor: ConnectivityMonitor,
    private val locationProvider: LocationProvider,
    private val clock: Clock = Clock.System,
    // The zone schedules and the night refresh stretch go by: Norway's, like every time shown.
    private val timeZone: () -> TimeZone = { NorwayTimeZone },
    // Read on each tick, so the "Norway time" label follows the device into another time zone.
    private val deviceTimeZone: () -> TimeZone = { TimeZone.currentSystemDefault() },
    // One per app in production (Koin), shared with Settings and the journey tracker.
    private val walkingPace: WalkingPaceRecorder = WalkingPaceRecorder(settingsRepository, clock),
    private val reviewPrompter: ReviewPrompter = ReviewPrompter(settingsRepository, clock),
    // On-spot mode's direction to each nearby stop; none on the desktop.
    private val compassSensor: CompassSensor = NoCompassSensor,
    // On-spot mode: the platform's word that the device is in a vehicle; none on the desktop.
    private val vehicleMotion: VehicleMotionSensor = NoVehicleMotionSensor,
    // Whether a journey is followed, which knows the user's line already; see maybeAskWhichLine.
    private val isFollowingJourney: () -> Boolean = { false },
) : ViewModel() {
    private companion object {
        // On board (see docs/design/on-board.md).
        const val RIDE_FIXES = 6
        const val RIDE_FIX_WINDOW_MILLIS = 3 * 60_000L

        /** How far a stop may be for the user to have been at it: a platform lies off the stop's point. */
        const val STOP_VISIT_METERS = 150
        const val STOP_VISIT_WINDOW_MILLIS = 10 * 60_000L
        const val STOP_VISIT_SLACK_MILLIS = 2 * 60_000L
        const val PASSING_RADIUS_METERS = 600
        const val RIDE_LOOKBACK_MILLIS = 10 * 60_000L
        const val RIDE_LOOKAHEAD_MILLIS = 2 * 60_000L

        /** Trips whose stops are fetched to match them: each is one request. */
        const val MAX_MATCHED_TRIPS = 12

        /** How long lines looked up ahead of the question still answer it. */
        const val PREFETCH_MAX_AGE_MILLIS = 30_000L
        // Auto theme hysteresis thresholds (lux). At/below DARK -> dark, at/above LIGHT -> light,
        // and the gap in between is a dead zone that holds the current theme to avoid flapping.

        // Dynamic refresh: the base interval is stretched overnight and while the
        // screen is dimmed, since nobody is reading the board in either case.
        val NIGHT_HOURS = 0..5
        const val NIGHT_REFRESH_MULTIPLIER = 5.0
        const val DIMMED_REFRESH_MULTIPLIER = 2.0

        /** How long after its time a departure or route is still shown, as "Now". */
        private const val DEPARTED_GRACE_MILLIS = 30_000L
        private const val DEPARTED_CHECK_MILLIS = 10_000L

        const val MILLIS_PER_SECOND = 1000L

        // While anything failed to load, try again this soon rather than waiting out the
        // (possibly stretched) normal interval, so a board recovers quickly once Entur answers.
        const val FAILURE_RETRY_SECONDS = 15

        /** How far before an unmet "arrive by" the earliest-arrival search starts. */
        const val EARLIEST_ARRIVAL_LOOKBACK_MINUTES = 90L

        /** Refresh intervals the data may age before the board says it is stale. */
        const val STALE_NOTICE_INTERVALS = 2

        // A stop's board starts with one page of departures and grows by a page each time the
        // user scrolls to its end, up to the cap, so an endless scroll can't grow the request
        // (refetched on every refresh) without bound.
        const val DEPARTURE_PAGE_SIZE = 15
        const val MAX_DEPARTURES = 150

        // A grown board shrinks back to one page this long after the user last asked for more,
        // so a board scrolled once doesn't refetch the bigger request on every refresh for good.
        const val LOAD_MORE_EXPIRY_MILLIS = 5 * 60 * 1000L

        // The forecast is for an area, so it is refetched early only after moving this far.
        const val WEATHER_MOVE_METERS = 1_000.0

        const val NEARBY_RADIUS_KM = 1.0
        private const val METERS_PER_KM = 1000

        // While a heading is trusted, the stop directions are worked out again this often, so an
        // arrow goes as soon as its heading is stale even if no reading comes.
        const val DIRECTION_RECHECK_MILLIS = 500L

        // Each keystroke in the route search waits this long, so typing doesn't fire a request per letter.
        const val SEARCH_DEBOUNCE_MS = 300L
    }

    data class UiState(
        val mode: AppMode = AppMode.BOARD,
        /**
         * The stops whose departures the board shows: the saved favourites in board mode, and the
         * selected nearby stop (at most one) in on-spot mode.
         */
        val favorites: List<StopPlace> = emptyList(),
        val departures: List<StopDepartures> = emptyList(),
        val weather: List<WeatherInfo> = emptyList(),
        /** Favorites whose departures are being fetched right now. */
        val loadingStopIds: Set<String> = emptySet(),
        /** Destination stations whose fastest trip is being fetched right now. */
        val loadingTripDestinationIds: Set<String> = emptySet(),
        val lastUpdated: String = "",
        val currentTime: String = "",
        val currentDayOfMonth: String = "",
        val currentWeekday: String = "",
        val currentMonth: String = "",
        val currentWeekdayLong: String = "",
        val currentMonthLong: String = "",
        val dateStyle: DateDisplayStyle = DateDisplayStyle.BESIDE,
        val themeMode: ThemeMode = ThemeMode.SYSTEM,
        val burnInLevel: BurnInProtectionLevel = BurnInProtectionLevel.MEDIUM,
        val refreshIntervalSeconds: Int = 60,
        val isScreenDimmed: Boolean = false,
        val showDelays: Boolean = true,
        val showMessages: Boolean = true,
        val showCancelledLines: Boolean = false,
        /** Whether the header shows the forecast (and the footer credits MET for it). */
        val showWeather: Boolean = true,
        val autoThemeDarkLux: Float = 10f,
        val autoThemeLightLux: Float = 40f,
        val activeTheme: ThemeMode = ThemeMode.SYSTEM,
        /**
         * Route alternatives per destination station id, best first; a destination with no route,
         * or that the origin is already at (see `isArrivedFrom`), is absent. Board mode
         * asks for [BoardRouteAlternatives.ROUTES_PER_DESTINATION], on-spot mode for up to
         * [tripOptionsCount].
         */
        val fastestTrips: Map<String, List<TripInfo>> = emptyMap(),
        /**
         * Board mode: the saved destinations whose card lists its alternatives below the banner,
         * as the user chose on the board or in Settings. Kept as chosen: nothing collapses a card
         * on its own. See [showsRouteAlternatives].
         */
        val routeAlternativesShownIds: Set<String> = emptySet(),
        /** The on-spot alternatives setting: [SettingsRepository.TRIP_OPTIONS_AUTO] or a fixed count. */
        val tripOptionsCount: Int = SettingsRepository.TRIP_OPTIONS_AUTO,
        /** On-spot mode only: the routes' share of the board, as the user dragged it; see [OnSpotSplit]. */
        val onSpotSplit: Float = OnSpotSplit.DEFAULT,
        /** What a walk's map button in the route details does; see [chooseMapAction]. */
        val mapAction: MapAction = MapAction.SHOW_ON_MAP,
        /** On-spot mode only: finding the device. */
        val location: OnSpotLocation = OnSpotLocation.Idle,
        /** On-spot mode only: stops near the device, nearest first. */
        val nearbyStops: List<NearbyStop> = emptyList(),
        /** On-spot mode only: the last search for nearby stops failed, so an empty [nearbyStops] says nothing. */
        val isNearbyFailed: Boolean = false,
        /** On-spot mode only: the stop whose departures are shown. */
        val selectedStopId: String? = null,
        /** On-spot mode only: the user picked [selectedStopId], so it no longer follows the nearest. */
        val isStopPinned: Boolean = false,
        val isSearchingNearby: Boolean = false,
        /** Every saved destination, including those outside their schedule right now. */
        val destinationStations: List<StopPlace> = emptyList(),
        /** When each saved destination is shown, by id; one without a schedule always is. */
        val destinationSchedules: Map<String, DestinationSchedule> = emptyMap(),
        /** The saved destinations inside their schedule, rechecked on each clock tick. */
        val activeDestinationIds: Set<String> = emptySet(),
        /**
         * A place picked from the board's route search, routed to like a saved destination until
         * it is dismissed or saved. Kept in memory only; never one of [destinationStations].
         */
        val temporaryDestination: StopPlace? = null,
        /**
         * When routes to [temporaryDestination] travel, and the time the route search picks its
         * next place for. Back to [TripTime.Now] once it passes or the route is closed or saved;
         * saved destinations always leave now.
         */
        val temporaryTripTime: TripTime = TripTime.Now,
        val routeSearchQuery: String = "",
        val routeSearchResults: List<StopPlace> = emptyList(),
        /** The search failed, so empty [routeSearchResults] do not mean that nothing matches. */
        val isRouteSearchFailed: Boolean = false,
        val isSearchingRoutePlaces: Boolean = false,
        val isFullScreenMode: Boolean = false,
        val isAlwaysOnEnabled: Boolean = false,
        val autoDimSeconds: Int = 30,
        /** How bright the board is drawn while [isScreenDimmed]. */
        val dimLevel: DimLevel = DimLevel.OFF,
        val cameraMotionWake: Boolean = false,
        val filteredLines: Set<String> = emptySet(),
        /**
         * When the transit board is showing cached data because Entur could not be reached, this
         * is when that data was actually fetched; null while the board is live. Weather is
         * excluded on purpose: it is cache-first by MET's rules, so a cache hit there is normal.
         */
        val staleSinceMillis: Long? = null,
        /** [staleSinceMillis] as whole minutes, recomputed on each clock tick. */
        val staleAgeMinutes: Int? = null,
        /**
         * Whether to tell the user the board is stale. A wall board is unattended, so a refresh
         * that failed while the data is still fresh says nothing; only once the data is older than
         * [STALE_NOTICE_INTERVALS] refresh intervals (stretched at night and while dimmed) does it
         * show. Recomputed on each clock tick.
         */
        val showStaleNotice: Boolean = false,
        /**
         * Stops the user asked to search further ahead for, because nothing departs within the
         * default window. Kept for the session so the next auto-refresh doesn't empty them again.
         */
        val extendedStopIds: Set<String> = emptySet(),
        /**
         * Stops whose board can grow when scrolled to its end: the last fetch was live and either
         * filled its limit or can still widen to the extended window. Cached or failed boards
         * can't, since there is nothing more to show until Entur answers again, and neither can a
         * board whose last page added no rows (a single line folds every page into one row).
         */
        val canLoadMoreStopIds: Set<String> = emptySet(),
        /**
         * Stops fetching their next page. Kept apart from [loadingStopIds] on purpose: growing one
         * board is not a board refresh, so it shows only at the end of that stop's list.
         */
        val loadingMoreStopIds: Set<String> = emptySet(),
        /**
         * Favorites whose last fetch failed with nothing cached to fall back on, so their empty
         * board means "unknown", not "no departures". A failure that was covered by the cache
         * shows up as [staleSinceMillis] instead.
         */
        val failedStopIds: Set<String> = emptySet(),
        /** Destinations whose fastest trip failed to load with nothing cached. */
        val failedTripDestinationIds: Set<String> = emptySet(),
        /** Destinations Entur answered for but found no route to, e.g. none arrives by the time asked. */
        val noRouteDestinationIds: Set<String> = emptySet(),
        /**
         * Shown destinations that were not asked for because the origin is already there (see
         * `isArrivedFrom`); they come back once it moves away.
         */
        val arrivedDestinationIds: Set<String> = emptySet(),
        /** Whether the device has a working connection; explains failures, never gates requests. */
        val isOnline: Boolean = true,
        /** The last change that can still be taken back, shown with Undo; null when there is none. */
        val pendingUndo: BoardUndo? = null,
        /** What each favorite's panel head says about its directions, by stop id. */
        val directionSummaries: Map<String, DirectionSummary> = emptyMap(),
        /**
         * True while a refresh the user asked for (pull to refresh) runs, for its progress bar.
         * Automatic refreshes never set it: an unattended wall board shows no activity.
         */
        val isManualRefreshing: Boolean = false,
        /** Places searched for in route search, newest first, offered before typing. */
        val recentDestinations: List<StopPlace> = emptyList(),
        /**
         * For a destination searched with "arrive by" that no route can meet: the trip that arrives
         * earliest after it, so route search still has an answer. By destination id.
         */
        val earliestArrivals: Map<String, TripInfo> = emptyMap(),
        /**
         * Whether the device's clock reads differently from Norway's, so the header labels its
         * times as Norway time; every time the board shows is Norway's (see [NorwayTimeZone]).
         */
        val isNorwayTimeLabelled: Boolean = false,
        /**
         * On-spot mode: the place in Norway the board pretends the device is at, so someone abroad
         * can try it; null while it follows the device.
         */
        val samplePlace: SamplePlace? = null,
        /** On-spot mode: the device was found outside Norway, where there is nothing to show. */
        val isOutsideNorway: Boolean = false,
        /**
         * One destination's longer list of routes, while its sheet is open (a tap on its card's
         * title); null when closed. Refreshed with the board. See [DestinationTrips].
         */
        val destinationTrips: DestinationTrips? = null,
        /**
         * On-spot mode: a walking speed for routes that fits how the user was measured to walk, to
         * accept ([acceptWalkingSpeedProposal]) or decline ([dismissWalkingSpeedProposal]); null
         * when there is none, and always in board mode.
         */
        val walkingSpeedProposal: WalkingSpeedProposal? = null,
        /**
         * On-spot: the trip the user said they are on. Routes are then planned from its next stop,
         * and its stops take the nearest stop's place on the board. See docs/design/on-board.md.
         */
        val ride: Ride? = null,
        /** Index in [ride]'s stops of the one it has not yet left; kept up with the clock. */
        val rideNextStopIndex: Int? = null,
        /** "Which line are you on?", while it is open. */
        val rideQuestion: RideQuestion? = null,
        /** Settings › On board › "Ask which line I'm on". */
        val rideQuestionEnabled: Boolean = true,
        /** Board mode: whether a location is saved in Settings, which routes then start from. */
        val hasSavedLocation: Boolean = false,
    ) {
        /**
         * There is nowhere to route from and nothing on its way, so a searched-for place gets no
         * routes: on the spot until location is allowed or found, on the wall board until it has a
         * stop or a saved location.
         */
        val lacksRouteOrigin: Boolean
            get() =
                if (mode == AppMode.ON_SPOT) {
                    ride == null && (location == OnSpotLocation.PermissionDenied || location == OnSpotLocation.Unavailable)
                } else {
                    favorites.isEmpty() && !hasSavedLocation
                }

        /** [trip] read as a route from on board (where to get off, then what), or null when not riding. */
        fun onBoardRoute(trip: TripInfo): OnBoardRoute? {
            val ride = ride ?: return null
            return OnBoardRoute.of(trip, ride, rideNextStopIndex ?: return null)
        }

        /** While riding: which destinations' best route gets off at each stop, index to names. */
        val rideGetOffs: Map<Int, List<String>>
            get() {
                val ride = ride ?: return emptyMap()
                val routes = routeDestinations.map { it.name to fastestTrips[it.id]?.firstOrNull()?.let(::onBoardRoute) }
                return ride.getOffStops(rideNextStopIndex, routes)
            }

        /**
         * Every destination routes are shown for: the temporary one first, then the saved ones
         * inside their schedule. A temporary destination has no schedule.
         */
        val routeDestinations: List<StopPlace>
            get() =
                listOfNotNull(temporaryDestination) +
                    destinationStations.filter { it.id in activeDestinationIds && it.id != temporaryDestination?.id }

        /**
         * Whether [temporaryDestination] fits among the saved destinations. It may already be one
         * that is outside its schedule, shown because the user searched for it.
         */
        val canSaveTemporaryDestination: Boolean
            get() =
                temporaryDestination != null &&
                    destinationStations.none { it.id == temporaryDestination.id } &&
                    destinationStations.size < SettingsRepository.MAX_DESTINATION_STATIONS

        /**
         * The time [destinationId] was searched for when Entur found no route to it, or null when
         * it has one or is unknown: the temporary destination's own time, and now for saved ones.
         */
        fun noRouteTime(destinationId: String): TripTime? =
            when {
                destinationId !in noRouteDestinationIds -> null
                destinationId == temporaryDestination?.id -> temporaryTripTime
                else -> TripTime.Now
            }

        /**
         * Whether [destinationId]'s card is one of the board's own: board mode, a saved destination,
         * not the searched-for one, whose banner stays as it is and has buttons of its own.
         */
        private fun isBoardRouteCard(destinationId: String): Boolean =
            mode == AppMode.BOARD &&
                destinationId != temporaryDestination?.id &&
                destinationStations.any { it.id == destinationId }

        /**
         * Whether [destinationId]'s route card is expanded: one of the board's own cards (see
         * [canToggleRouteAlternatives]) in [routeAlternativesShownIds].
         */
        fun showsRouteAlternatives(destinationId: String): Boolean = destinationId in routeAlternativesShownIds && isBoardRouteCard(destinationId)

        /**
         * Whether [destinationId]'s card offers "N more" / "Fewer": board mode, a saved destination
         * (not the searched-for one) with alternatives still to leave. An expanded card whose
         * alternatives have all left loses it until new ones come, and stays expanded meanwhile.
         */
        fun canToggleRouteAlternatives(
            destinationId: String,
            nowMillis: Long,
        ): Boolean =
            isBoardRouteCard(destinationId) &&
                BoardRouteAlternatives.alternatives(fastestTrips[destinationId], nowMillis).isNotEmpty()

        /**
         * The [routeDestinations] that get a route card: those with routes, loading or failed, and
         * the searched-for one always. One answered with no route, or arrived at, is left out, also
         * while it is asked for again, so that its card does not come and go with every refresh.
         */
        val shownRouteDestinations: List<StopPlace>
            get() =
                routeDestinations.filter {
                    it.id in fastestTrips ||
                        (it.id in loadingTripDestinationIds && it.id !in noRouteDestinationIds) ||
                        it.id in failedTripDestinationIds ||
                        it.id == temporaryDestination?.id
                }

        /**
         * The [routeDestinations] without a card because no route was found, for a line that says
         * so. Empty while [onSpotRoutePrompt] is shown, which says it instead.
         */
        val destinationsWithoutRoute: List<StopPlace>
            get() = withoutCard(noRouteDestinationIds - arrivedDestinationIds)

        /** The [routeDestinations] without a card because the origin is already there; see [destinationsWithoutRoute]. */
        val destinationsAlreadyAt: List<StopPlace>
            get() = withoutCard(arrivedDestinationIds)

        private fun withoutCard(ids: Set<String>): List<StopPlace> {
            if (onSpotRoutePrompt.isShown) return emptyList()
            val shown = shownRouteDestinations
            return routeDestinations.filter { it.id in ids && it !in shown }
        }

        /**
         * On-spot mode: what the routes section shows instead of cards when it has none; see
         * [OnSpotRoutePrompt]. [OnSpotRoutePrompt.NONE] whenever a card shows, while routes load
         * or failed, and while some shown destination has not been answered for yet (no fix).
         */
        val onSpotRoutePrompt: OnSpotRoutePrompt
            get() =
                when {
                    mode != AppMode.ON_SPOT || shownRouteDestinations.isNotEmpty() -> OnSpotRoutePrompt.NONE
                    destinationStations.isEmpty() -> OnSpotRoutePrompt.NO_DESTINATIONS
                    routeDestinations.isEmpty() -> OnSpotRoutePrompt.NONE_ACTIVE
                    routeDestinations.all { it.id in noRouteDestinationIds || it.id in arrivedDestinationIds } ->
                        OnSpotRoutePrompt.NONE_FOUND
                    else -> OnSpotRoutePrompt.NONE
                }

        /**
         * The destination the user is already at, when that is why [onSpotRoutePrompt] has no route
         * to show: the prompt then says so rather than that none was found.
         */
        val arrivedDestination: StopPlace?
            get() =
                routeDestinations.firstOrNull()?.takeIf {
                    onSpotRoutePrompt == OnSpotRoutePrompt.NONE_FOUND && routeDestinations.all { it.id in arrivedDestinationIds }
                }

        /**
         * The places the route prompt offers, in order: [recentDestinations] (newest first), then
         * the saved destinations, each once. Left out are those already shown or tried now, i.e.
         * the [activeDestinationIds] and the temporary destination, since a tap on one would change
         * nothing. Each goes to [StopBoardViewModel.showTemporaryDestination]. Empty unless
         * [onSpotRoutePrompt] is shown.
         */
        val onSpotRouteSuggestions: List<StopPlace>
            get() {
                if (!onSpotRoutePrompt.isShown) return emptyList()
                return (recentDestinations + destinationStations)
                    .distinctBy { it.id }
                    .filter { it.id !in activeDestinationIds && it.id != temporaryDestination?.id }
            }

        /** True while any part of the transit board is missing or stale because a fetch failed. */
        val hasLoadFailure: Boolean
            get() = failedStopIds.isNotEmpty() || failedTripDestinationIds.isNotEmpty() || staleSinceMillis != null
    }

    // Recent places change only through route search here, so they are read once.
    private val _uiState = MutableStateFlow(UiState(recentDestinations = settingsRepository.getRecentDestinations()))
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    /** Quays of favorites with picked directions, loaded once a session for their panel heads. */
    private var stopQuays: Map<String, List<Quay>> = emptyMap()
    private var quayLookups: Set<String> = emptySet()

    private var lastDepartedCheckMillis = 0L
    private var undoSerial = 0L

    private var refreshJob: Job? = null
    private var lightSensorJob: Job? = null
    private var cameraMotionJob: Job? = null
    private var lastWeatherUpdateTime: Long = 0
    private val weatherRefreshIntervalMs = 30 * 60 * 1000L // 30 minutes

    private var rawDepartures: Map<String, List<Departure>> = emptyMap()

    /** When each stop's departures were fetched if they came from the cache; null when live. */
    private var stopFetchedAt: Map<String, Long?> = emptyMap()

    /**
     * How many departures each stop asks for; absent means one page. Reset to one page
     * [LOAD_MORE_EXPIRY_MILLIS] after the stop's last load-more, timed by [loadMoreAtMillis].
     */
    private var departureLimits: Map<String, Int> = emptyMap()

    /**
     * Each stop's page, where its panel has room for more rows than [DEPARTURE_PAGE_SIZE], so a
     * tablet's tall panels fill instead of ending halfway down; absent means [DEPARTURE_PAGE_SIZE].
     * Per stop, since panels differ in height. Set by [setPanelRowCapacity].
     */
    private var pageSizes: Map<String, Int> = emptyMap()

    /** When each stop last asked for another page, by [clock]. */
    private var loadMoreAtMillis: Map<String, Long> = emptyMap()

    /**
     * Load-mores in flight: the stop's limit and row count before the page was asked for, so a
     * page that adds no rows can be undone.
     */
    private var loadMoreBases: Map<String, LoadMoreBase> = emptyMap()

    /**
     * Stops whose last page added no rows, so asking again would only fold more times into the
     * same rows. They can't load more until their grown limit expires.
     */
    private var saturatedStopIds: Set<String> = emptySet()

    private data class LoadMoreBase(
        val limit: Int,
        val groupCount: Int,
    )

    /** Stops whose last live fetch returned fewer departures than asked: the window ran out. */
    private var exhaustedStopIds: Set<String> = emptySet()

    // A new refresh supersedes one still in flight instead of racing it to the UI state.
    private var departuresJob: Job? = null

    /** Load-more fetches in flight, one per stop; a full refresh supersedes them all. */
    private var loadMoreJobs: Map<String, Job> = emptyMap()
    private var tripsJob: Job? = null

    /** The open [UiState.destinationTrips]' first page and its later page, each superseding the last. */
    private var destinationTripsJob: Job? = null
    private var laterTripsJob: Job? = null

    /**
     * On-spot: follows the device while the screen is showing (see [startLocationTracking]), or
     * stands at the chosen [UiState.samplePlace].
     */
    private val follower =
        DeviceFollower(
            SamplePlaceLocationProvider(locationProvider) { _uiState.value.samplePlace },
            clock,
            viewModelScope,
            onLocation = ::showLocation,
            onMoved = ::onDeviceMoved,
            // A sample place is not where the device is; its fixes carry no accuracy anyway.
            onFix = { fix -> if (_uiState.value.samplePlace == null) walkingPace.onFix(WalkingPaceRecorder.Source.ON_SPOT, fix) },
            onEveryFix = { fix ->
                onDirectionFix(fix)
                onRideFix(fix)
            },
            onStopped = { walkingPace.endBout(WalkingPaceRecorder.Source.ON_SPOT) },
        )
    private var isTrackingRequested = false

    /** On-spot: decides when to ask "Which line are you on?"; see [RideDetector]. */
    private val rideDetector = RideDetector()
    private var vehicleMotionJob: Job? = null

    /** Lines looked up ahead of the question, and when (see [prefetchRideCandidates]). */
    private var prefetched: Pair<Long, RideQuestion>? = null
    private var prefetchJob: Job? = null
    private val rideEndWatch = RideEndWatch()

    /** The last good fixes, for [RideMatcher]: within [RIDE_FIX_WINDOW_MILLIS], at most [RIDE_FIXES]. */
    private val recentFixes = ArrayDeque<PaceFix>()

    /** The stop the user was last at, and when: trips that left it are the likeliest rides. */
    private var stopVisit: StopVisit? = null
    private var rideQuestionJob: Job? = null
    private var rideStopsJob: Job? = null

    /** The candidates question, to go back to from "Other line…". */
    private var candidatesQuestion: RideQuestion? = null

    /** On-spot: what the board may say about the direction to each nearby stop; see [stopDirections]. */
    private val directionTracker = StopDirectionTracker()
    private val _stopDirections = MutableStateFlow<Map<String, StopDirection>>(emptyMap())

    /**
     * On-spot mode only: the direction to each nearby stop by stop id, for beside its distance; a
     * stop that is absent gets the distance alone. Its own flow, apart from [uiState], since it
     * changes with every compass reading. An arrow needs [startCompass].
     */
    val stopDirections: StateFlow<Map<String, StopDirection>> = _stopDirections.asStateFlow()
    private var isCompassRequested = false
    private var compassJob: Job? = null
    private var directionRecheckJob: Job? = null
    private var nearbyJob: Job? = null
    private var routeSearchJob: Job? = null
    private var lastWeatherFix: Pair<Double, Double>? = null

    private val isOnSpot: Boolean get() = _uiState.value.mode == AppMode.ON_SPOT

    init {
        loadSettings() // also starts the light sensor when the theme is AUTO
        // Only the board itself changes the sample place, so it is read once, at launch.
        settingsRepository.getSamplePlace()?.let(::applySamplePlace)
        startClock()
        startAutoRefresh()
        observeSettings()
        walkingPace.state
            .onEach { pace -> _uiState.update { it.copy(walkingSpeedProposal = shownProposal(it, pace.proposal)) } }
            .launchIn(viewModelScope)

        var wasOnline = true
        connectivityMonitor
            .isOnlineFlow()
            .onEach { online ->
                _uiState.update { it.copy(isOnline = online) }
                // Back online: refresh now instead of waiting for the next tick. Weather is on a
                // 30-minute cadence, so a forecast that failed while offline is retried too.
                if (online && !wasOnline) {
                    if (_uiState.value.weather.isEmpty()) lastWeatherUpdateTime = 0
                    refreshData()
                }
                wasOnline = online
            }.launchIn(viewModelScope)
    }

    private fun observeSettings() {
        settingsRepository
            .getFullScreenModeFlow()
            .onEach { isFullScreen -> _uiState.update { it.copy(isFullScreenMode = isFullScreen && !isOnSpot) } }
            .launchIn(viewModelScope)

        settingsRepository
            .getAlwaysOnEnabledFlow()
            .onEach { alwaysOn -> _uiState.update { it.copy(isAlwaysOnEnabled = alwaysOn && !isOnSpot) } }
            .launchIn(viewModelScope)

        settingsRepository
            .getShowDelaysFlow()
            .onEach { showDelays -> _uiState.update { it.copy(showDelays = showDelays) } }
            .launchIn(viewModelScope)

        settingsRepository
            .getShowMessagesFlow()
            .onEach { showMessages -> _uiState.update { it.copy(showMessages = showMessages) } }
            .launchIn(viewModelScope)

        settingsRepository
            .getShowCancelledLinesFlow()
            .onEach { showCancelled ->
                _uiState.update { it.copy(showCancelledLines = showCancelled) }
                updateGroupedDepartures()
            }.launchIn(viewModelScope)

        settingsRepository
            .getFilteredLinesFlow()
            .onEach { filteredLines ->
                // Routes avoid filtered lines too, but they are only asked for again on a change:
                // the first emission is what loadSettings already fetched them with.
                val changed = filteredLines != _uiState.value.filteredLines
                _uiState.update { it.copy(filteredLines = filteredLines) }
                refreshDepartures()
                if (changed) refreshFastestTrip()
            }.launchIn(viewModelScope)

        settingsRepository
            .getAutoDimSecondsFlow()
            .onEach { seconds ->
                _uiState.update { it.copy(autoDimSeconds = seconds) }
                if (!uiState.value.isScreenDimmed && uiState.value.cameraMotionWake && seconds > 0) {
                    wakeScreen()
                }
            }.launchIn(viewModelScope)

        settingsRepository
            .getAutoThemeDarkLuxFlow()
            .onEach { lux -> _uiState.update { it.copy(autoThemeDarkLux = lux) } }
            .launchIn(viewModelScope)

        settingsRepository
            .getAutoThemeLightLuxFlow()
            .onEach { lux -> _uiState.update { it.copy(autoThemeLightLux = lux) } }
            .launchIn(viewModelScope)

        settingsRepository
            .getCameraMotionWakeFlow()
            .onEach { setting ->
                val enabled = setting && !isOnSpot
                _uiState.update { it.copy(cameraMotionWake = enabled) }
                if (enabled && !uiState.value.isScreenDimmed) {
                    wakeScreen()
                } else if (!enabled) {
                    dimJob?.cancel()
                }
            }.launchIn(viewModelScope)
    }

    fun loadSettings() {
        val mode = settingsRepository.getAppMode() ?: AppMode.BOARD
        if (mode != _uiState.value.mode) switchMode(mode)
        val onSpot = mode == AppMode.ON_SPOT
        val favs = if (onSpot) _uiState.value.favorites else settingsRepository.getFavorites()
        val theme = settingsRepository.getThemeMode()
        val burnIn = settingsRepository.getBurnInProtectionLevel()
        val showWeather = settingsRepository.isShowWeather()
        val weatherTurnedOn = showWeather && !_uiState.value.showWeather
        val destinations = settingsRepository.getDestinationStations()
        val schedules = settingsRepository.getDestinationSchedules()
        val activeIds = activeDestinationIds(destinations, schedules)
        val isFullScreen = settingsRepository.isFullScreenMode()
        val alwaysOn = settingsRepository.isAlwaysOnEnabled()
        val autoDim = settingsRepository.getAutoDimSeconds()
        val cameraWake = settingsRepository.isCameraMotionWakeEnabled()

        _uiState.update {
            val kept = it.keepingTemporaryDestination(activeIds)
            kept.copy(
                favorites = favs,
                themeMode = theme,
                activeTheme = theme,
                // Pixel shift, auto-dim, camera wake, full screen and always-on are for the wall
                // board; a phone in the hand needs none of them.
                burnInLevel = if (onSpot) BurnInProtectionLevel.OFF else burnIn,
                dateStyle = settingsRepository.getDateDisplayStyle(),
                refreshIntervalSeconds = settingsRepository.getRefreshIntervalSeconds(),
                showDelays = settingsRepository.isShowDelays(),
                showMessages = settingsRepository.isShowMessages(),
                showCancelledLines = settingsRepository.isShowCancelledLines(),
                showWeather = showWeather,
                weather = if (showWeather) it.weather else emptyList(),
                destinationStations = destinations,
                destinationSchedules = schedules,
                activeDestinationIds = activeIds,
                fastestTrips = if (activeIds.isEmpty() && kept.temporaryDestination == null) emptyMap() else it.fastestTrips,
                isFullScreenMode = isFullScreen && !onSpot,
                isAlwaysOnEnabled = alwaysOn && !onSpot,
                autoDimSeconds = autoDim,
                dimLevel = settingsRepository.getDimLevel(),
                autoThemeDarkLux = settingsRepository.getAutoThemeDarkLux(),
                autoThemeLightLux = settingsRepository.getAutoThemeLightLux(),
                cameraMotionWake = cameraWake && !onSpot,
                filteredLines = settingsRepository.getFilteredLines(),
                tripOptionsCount = settingsRepository.getTripOptionsCount(),
                onSpotSplit = settingsRepository.getOnSpotSplit(),
                mapAction = settingsRepository.getMapAction(),
                routeAlternativesShownIds = settingsRepository.getRouteAlternativesShownIds(),
                rideQuestionEnabled = settingsRepository.isRideQuestionEnabled(),
                hasSavedLocation = settingsRepository.getSavedLatitude() != null && settingsRepository.getSavedLongitude() != null,
                // Turned off while asking: the question goes too.
                rideQuestion = it.rideQuestion?.takeIf(::keepsRideQuestion),
            )
        }

        applyWeatherSetting(showWeather, weatherTurnedOn)
        setupSensors()
        updateDirectionSummaries(favs)
        // The mode or the walking speed may have changed in Settings.
        walkingPace.refresh()
        val proposal = walkingPace.state.value.proposal
        _uiState.update { it.copy(walkingSpeedProposal = shownProposal(it, proposal)) }
    }

    /**
     * The walking speed proposal [state] shows: only on the on-spot board (the recorder makes none
     * in board mode anyway), and not at a sample place, whose notice takes the place and which says
     * nothing about how the device walks.
     */
    private fun shownProposal(
        state: UiState,
        proposal: WalkingSpeedProposal?,
    ): WalkingSpeedProposal? = proposal.takeIf { state.mode == AppMode.ON_SPOT && state.samplePlace == null }

    /**
     * Summarises each favorite's picked directions, and looks up the quays of those that have a
     * selection but whose quays aren't known yet. A failed lookup leaves the count without a total.
     */
    private fun updateDirectionSummaries(favorites: List<StopPlace>) {
        val selections = favorites.associate { it.id to settingsRepository.getSelectedQuays(it.id) }
        _uiState.update {
            it.copy(directionSummaries = selections.mapValues { (id, picked) -> directionSummary(picked, stopQuays[id].orEmpty()) })
        }
        selections
            .filter { (id, picked) -> !picked.isNullOrEmpty() && id !in stopQuays && id !in quayLookups }
            .keys
            .forEach { id ->
                quayLookups = quayLookups + id
                viewModelScope.launch {
                    val quays = enturRepository.getStopPlaceWithQuays(id)?.quays.orEmpty()
                    if (quays.isEmpty()) return@launch
                    stopQuays = stopQuays + (id to quays)
                    // Read the selection now: it may have changed in Settings while the lookup ran.
                    val picked = settingsRepository.getSelectedQuays(id)
                    _uiState.update {
                        it.copy(directionSummaries = it.directionSummaries + (id to directionSummary(picked, quays)))
                    }
                }
            }
    }

    private fun applyWeatherSetting(
        showWeather: Boolean,
        turnedOn: Boolean,
    ) {
        if (!showWeather) {
            lastWeatherFix = null
            lastWeatherUpdateTime = 0
        } else if (turnedOn && refreshWeather()) {
            // Back on: show the forecast now rather than on the next refresh tick.
            lastWeatherUpdateTime = clock.now().toEpochMilliseconds()
        }
    }

    /**
     * Drops everything that belongs to the mode being left, so neither mode shows the other's
     * stops or routes, and starts or stops following the device to match.
     */
    private fun switchMode(mode: AppMode) {
        follower.reset()
        resetDirections()
        nearbyJob?.cancel()
        departuresJob?.cancel()
        tripsJob?.cancel()
        routeSearchJob?.cancel()
        rideQuestionJob?.cancel()
        rideStopsJob?.cancel()
        rideDetector.resetFixes()
        prefetched = null
        rideEndWatch.reset()
        recentFixes.clear()
        stopVisit = null
        rawDepartures = emptyMap()
        stopFetchedAt = emptyMap()
        lastWeatherFix = null
        lastWeatherUpdateTime = 0
        _uiState.update {
            it.copy(
                mode = mode,
                favorites = emptyList(),
                departures = emptyList(),
                fastestTrips = emptyMap(),
                weather = emptyList(),
                loadingStopIds = emptySet(),
                loadingTripDestinationIds = emptySet(),
                failedStopIds = emptySet(),
                failedTripDestinationIds = emptySet(),
                noRouteDestinationIds = emptySet(),
                arrivedDestinationIds = emptySet(),
                staleSinceMillis = null,
                staleAgeMinutes = null,
                location = OnSpotLocation.Idle,
                nearbyStops = emptyList(),
                isNearbyFailed = false,
                selectedStopId = null,
                isStopPinned = false,
                isSearchingNearby = false,
                isScreenDimmed = false,
                temporaryDestination = null,
                temporaryTripTime = TripTime.Now,
                routeSearchQuery = "",
                routeSearchResults = emptyList(),
                isRouteSearchFailed = false,
                isSearchingRoutePlaces = false,
                ride = null,
                rideNextStopIndex = null,
                rideQuestion = null,
            )
        }
        if (mode == AppMode.ON_SPOT) {
            dimJob?.cancel()
            stopCameraMotion()
            if (isTrackingRequested) follower.start()
        }
        updateCompass() // dense fixes only in on-spot mode
    }

    /**
     * Starts the ambient-light collector while the theme is `AUTO` and stops it otherwise. Called
     * on every [loadSettings], so leaving `AUTO` tears the collector down instead of letting it
     * keep overwriting [UiState.activeTheme], and returning to `AUTO` brings it back.
     */
    private fun setupSensors() {
        if (_uiState.value.themeMode != ThemeMode.AUTO) {
            lightSensorJob?.cancel()
            lightSensorJob = null
            return
        }
        if (lightSensorJob?.isActive == true) return

        lightSensorJob =
            sensorManager
                .getLightFlow()
                .onEach { lux ->
                    // Hysteresis: switch to light only when clearly bright, and to dark only
                    // when clearly dim. The dead zone between the two thresholds prevents the
                    // theme from flapping when ambient light hovers near a single edge.
                    val current = _uiState.value.activeTheme
                    val state = _uiState.value
                    val autoTheme =
                        when {
                            lux <= state.autoThemeDarkLux -> ThemeMode.DARK
                            lux >= state.autoThemeLightLux -> ThemeMode.LIGHT
                            else -> current // within dead zone: keep the current theme
                        }
                    if (autoTheme != current) {
                        _uiState.update { it.copy(activeTheme = autoTheme) }
                    }
                }.launchIn(viewModelScope)
    }

    private var dimJob: Job? = null

    fun wakeScreen() {
        dimJob?.cancel()
        _uiState.update { it.copy(isScreenDimmed = false) }

        // Auto-dim after configured seconds of no motion if camera motion detection is enabled
        if (uiState.value.cameraMotionWake) {
            val autoDimSeconds = uiState.value.autoDimSeconds
            if (autoDimSeconds > 0) {
                dimJob =
                    viewModelScope.launch {
                        delay(autoDimSeconds.seconds)
                        dimScreen()
                    }
            }
        }
    }

    fun dimScreen() {
        _uiState.update { it.copy(isScreenDimmed = true) }
    }

    fun isCameraMotionEnabled(): Boolean = !isOnSpot && settingsRepository.isCameraMotionWakeEnabled()

    /**
     * Starts watching the camera for motion, if the setting is on. The camera stays open until
     * [stopCameraMotion], so the screen calls the pair from its start/stop lifecycle events.
     */
    fun startCameraMotion() {
        cameraMotionJob?.cancel()
        cameraMotionJob = null
        if (!isCameraMotionEnabled()) return

        cameraMotionJob =
            cameraMotionDetector
                .motionEvents()
                .onEach { wakeScreen() }
                .launchIn(viewModelScope)
    }

    fun stopCameraMotion() {
        cameraMotionJob?.cancel()
        cameraMotionJob = null
    }

    /** Advances the header date to the next [DateDisplayStyle] and remembers the choice. */
    fun cycleDateStyle() {
        val next = _uiState.value.dateStyle.next()
        settingsRepository.setDateDisplayStyle(next)
        _uiState.update { it.copy(dateStyle = next) }
    }

    private fun startClock() {
        viewModelScope.launch {
            while (true) {
                val now = clock.now().toEpochMilliseconds()
                val text = clockFormatter.clockText(now)
                _uiState.update {
                    it.copy(
                        currentTime = text.time,
                        currentDayOfMonth = text.dayOfMonth,
                        currentWeekday = text.weekdayShort,
                        currentMonth = text.monthShort,
                        currentWeekdayLong = text.weekdayLong,
                        currentMonthLong = text.monthLong,
                        isNorwayTimeLabelled = differsFromNorwayTime(now, deviceTimeZone()),
                        // Derived here so the age keeps climbing while the board stays offline.
                        staleAgeMinutes =
                            it.staleSinceMillis?.let { since ->
                                ((now - since) / MILLIS_PER_MINUTE).toInt()
                            },
                        showStaleNotice = isStaleNoticeDue(it.staleSinceMillis, now),
                    )
                }
                updateActiveDestinations()
                updateRideProgress(now)
                dropDeparted(now)
                delay(1000.milliseconds)
            }
        }
    }

    /**
     * Takes what has left off the board between refreshes, which can be minutes apart at night, so
     * it is not "Now" until the next one. A list where everything has left is kept until then:
     * emptied, it would say there is nothing to come. Routes from on board start in the past.
     */
    private fun dropDeparted(now: Long) {
        if (now - lastDepartedCheckMillis < DEPARTED_CHECK_MILLIS) return
        lastDepartedCheckMillis = now
        val cutoff = now - DEPARTED_GRACE_MILLIS

        fun hasLeft(millis: Long?) = (millis ?: Long.MAX_VALUE) < cutoff
        val ahead =
            rawDepartures.mapValues { (_, departures) ->
                departures.filterNot { hasLeft(parseMillis(it.expectedTime)) }.ifEmpty { departures }
            }
        if (ahead.any { (stopId, departures) -> departures.size != rawDepartures[stopId]?.size }) {
            rawDepartures = ahead
            updateGroupedDepartures()
        }
        val state = _uiState.value
        if (state.ride != null) return
        val trips = state.fastestTrips.mapValues { (_, trips) -> trips.filterNot { hasLeft(leaveByMillis(it)) }.ifEmpty { trips } }
        if (trips != state.fastestTrips) _uiState.update { it.copy(fastestTrips = trips) }
    }

    /** The saved destinations inside their schedule at [clock]'s current time. */
    private fun activeDestinationIds(
        destinations: List<StopPlace>,
        schedules: Map<String, DestinationSchedule>,
    ): Set<String> {
        val now = clock.now().toLocalDateTime(timeZone())
        return destinations.filter { schedules[it.id]?.isActive(now) ?: true }.map { it.id }.toSet()
    }

    /**
     * Shows or hides routes as their schedules open and close. A route that just came into its
     * window is fetched now rather than on the next refresh, which may be stretched for the night.
     */
    private fun updateActiveDestinations() {
        val state = _uiState.value
        val activeIds = activeDestinationIds(state.destinationStations, state.destinationSchedules)
        if (activeIds == state.activeDestinationIds) return
        _uiState.update {
            // A saved destination shown as temporary while outside its window is now just a saved one.
            val kept = it.keepingTemporaryDestination(activeIds)
            val temporary = kept.temporaryDestination
            kept.copy(
                activeDestinationIds = activeIds,
                // Dropped here too, since the refresh below returns early once nothing is left to route to.
                fastestTrips = it.fastestTrips.filterKeys { id -> id in activeIds || id == temporary?.id },
            )
        }
        refreshFastestTrip()
    }

    fun startAutoRefresh() {
        refreshJob?.cancel()
        refreshJob =
            viewModelScope.launch {
                while (true) {
                    refreshData()
                    // Wait for this round's results, so the next interval knows whether it failed.
                    awaitLatest { departuresJob }
                    awaitLatest { tripsJob }
                    var seconds = calculateNextRefreshInterval()
                    if (seconds <= 0) break
                    if (_uiState.value.hasLoadFailure) seconds = minOf(seconds, FAILURE_RETRY_SECONDS)
                    delay((seconds * MILLIS_PER_SECOND).milliseconds)
                }
            }
    }

    private fun calculateNextRefreshInterval(): Int {
        val base = _uiState.value.refreshIntervalSeconds
        // Someone holding the phone is reading it, whatever the hour.
        if (isOnSpot || !settingsRepository.isDynamicRefreshEnabled()) return base

        val hour = clock.now().toLocalDateTime(timeZone()).hour

        var multiplier = 1.0

        // Night mode (00:00 - 05:00)
        if (hour in NIGHT_HOURS) multiplier *= NIGHT_REFRESH_MULTIPLIER

        // Unoccupied mode (if dimmed)
        if (_uiState.value.isScreenDimmed) multiplier *= DIMMED_REFRESH_MULTIPLIER

        return (base * multiplier).toInt()
    }

    /**
     * Whether data fetched at [staleSinceMillis] is old enough to call stale: more than
     * [STALE_NOTICE_INTERVALS] of the current refresh interval. With auto-refresh off there is no
     * interval to wait for, so any cached data is stale.
     */
    private fun isStaleNoticeDue(
        staleSinceMillis: Long?,
        nowMillis: Long,
    ): Boolean {
        val since = staleSinceMillis ?: return false
        val interval = calculateNextRefreshInterval()
        return interval <= 0 || nowMillis - since > STALE_NOTICE_INTERVALS * interval * MILLIS_PER_SECOND
    }

    /** A refresh the user asked for, shown by [UiState.isManualRefreshing] until it finishes. */
    fun refreshNow() {
        refreshData()
        _uiState.update { it.copy(isManualRefreshing = true) }
        viewModelScope.launch {
            awaitLatest { departuresJob }
            awaitLatest { tripsJob }
            _uiState.update { it.copy(isManualRefreshing = false) }
        }
    }

    fun refreshData() {
        refreshRideStops()
        // Otherwise only moving searches again, and a device lying still would never find its stop.
        if (isOnSpot && _uiState.value.isNearbyFailed) follower.latestFix?.let(::refreshNearbyStops)
        refreshDepartures()
        refreshFastestTrip()

        val currentTime = clock.now().toEpochMilliseconds()
        // Only a fetch that actually started counts: with no location yet, the first one is due
        // as soon as a location is saved, not 30 minutes later.
        if (currentTime - lastWeatherUpdateTime >= weatherRefreshIntervalMs && refreshWeather()) {
            lastWeatherUpdateTime = currentTime
        }
    }

    /**
     * Fetches every favorite's departures concurrently and publishes each stop the moment it
     * arrives, so the board fills in panel by panel instead of waiting for the slowest stop.
     */
    fun refreshDepartures() {
        departuresJob?.cancel()
        loadMoreJobs.values.forEach { it.cancel() }
        loadMoreJobs = emptyMap()
        loadMoreBases = emptyMap()
        expireGrownLimits()
        val favs = _uiState.value.favorites
        if (favs.isEmpty()) {
            rawDepartures = emptyMap()
            stopFetchedAt = emptyMap()
            _uiState.update {
                it.copy(
                    departures = emptyList(),
                    loadingStopIds = emptySet(),
                    loadingMoreStopIds = emptySet(),
                    failedStopIds = emptySet(),
                    // Nothing was fetched, so the footer leaves out "Updated".
                    lastUpdated = "",
                )
            }
            return
        }

        val favIds = favs.map { it.id }.toSet()
        // Drop stops that are no longer favorites; the rest keep showing until replaced.
        rawDepartures = rawDepartures.filterKeys { it in favIds }
        stopFetchedAt = stopFetchedAt.filterKeys { it in favIds }
        departureLimits = departureLimits.filterKeys { it in favIds }
        pageSizes = pageSizes.filterKeys { it in favIds }
        loadMoreAtMillis = loadMoreAtMillis.filterKeys { it in favIds }
        saturatedStopIds = saturatedStopIds.intersect(favIds)
        exhaustedStopIds = exhaustedStopIds.intersect(favIds)
        _uiState.update {
            it.copy(
                loadingStopIds = favIds,
                loadingMoreStopIds = emptySet(),
                failedStopIds = it.failedStopIds.intersect(favIds),
                canLoadMoreStopIds = it.canLoadMoreStopIds.intersect(favIds),
            )
        }
        updateGroupedDepartures()

        departuresJob =
            viewModelScope.launch {
                for (stop in favs) {
                    launch { fetchStopDepartures(stop) }
                }
            }
    }

    /**
     * How many departures [stopId] asks for: its panel's page, or its grown limit when that is
     * bigger. A limit grown while the panel was shorter never holds a taller panel back.
     */
    private fun limitOf(stopId: String): Int = maxOf(departureLimits[stopId] ?: 0, pageSizes[stopId] ?: DEPARTURE_PAGE_SIZE)

    /** Drops every stop's grown limit once [LOAD_MORE_EXPIRY_MILLIS] have passed since its last load-more. */
    private fun expireGrownLimits() {
        val now = clock.now().toEpochMilliseconds()
        val expired = loadMoreAtMillis.filterValues { now - it >= LOAD_MORE_EXPIRY_MILLIS }.keys
        if (expired.isEmpty()) return
        departureLimits = departureLimits - expired
        loadMoreAtMillis = loadMoreAtMillis - expired
        saturatedStopIds = saturatedStopIds - expired
    }

    /** Fetches one stop's departures at its current limit and window, and publishes them. */
    private suspend fun fetchStopDepartures(stop: StopPlace) {
        val stopId = stop.id
        // Directions are chosen for a stop on the wall board. On the spot nothing shows or changes
        // them, so there they would only hide departures.
        val quayIds = if (_uiState.value.mode == AppMode.ON_SPOT) null else settingsRepository.getSelectedQuays(stopId)
        val timeRange =
            if (stopId in _uiState.value.extendedStopIds) {
                EnturRepository.EXTENDED_DEPARTURE_WINDOW_SECONDS
            } else {
                EnturRepository.DEFAULT_DEPARTURE_WINDOW_SECONDS
            }
        val limit = limitOf(stopId)
        val result =
            enturRepository.getDepartures(
                stopId,
                limit = limit,
                quayIds = quayIds,
                timeRangeSeconds = timeRange,
            )
        // The repository swallows exceptions, cancellation included, so a superseded request
        // still returns here; don't let it overwrite the newer one.
        currentCoroutineContext().ensureActive()
        publishStopDepartures(stopId, limit, result)
        // A day the board was of use, towards asking for a rating; a sample place is only a try-out.
        val isLive = !result.failed && !result.isFromCache
        if (isLive && result.data.isNotEmpty() && _uiState.value.samplePlace == null) reviewPrompter.onLiveDepartures()
        updateGroupedDepartures()
        val now = clock.now().toEpochMilliseconds()
        _uiState.update {
            val fresh = it.withFreshness(stopFetchedAt, now, clockFormatter)
            fresh.copy(showStaleNotice = isStaleNoticeDue(fresh.staleSinceMillis, now))
        }
    }

    /** Records one stop's answer: its departures, freshness, failure and whether it can grow. */
    private fun publishStopDepartures(
        stopId: String,
        limit: Int,
        result: Sourced<List<Departure>>,
    ) {
        val departures = result.data.filterNot { it.isHiddenBy(_uiState.value.filteredLines) }
        rawDepartures = rawDepartures + (stopId to departures)
        stopFetchedAt = stopFetchedAt + (stopId to result.fetchedAtMillis)
        val isLive = !result.failed && !result.isFromCache
        // Counted before the line filter, which is ours, not the window's.
        val exhausted = result.data.size < limit
        if (isLive) {
            exhaustedStopIds = if (exhausted) exhaustedStopIds + stopId else exhaustedStopIds - stopId
        }
        val base = loadMoreBases[stopId]
        loadMoreBases = loadMoreBases - stopId
        if (isLive && base != null) {
            // Rows, not departures, are what the user scrolled for: a page whose departures all
            // folded into rows already shown changed nothing visible, so undo it and stop asking.
            val groupCount = groupDepartures(departures, _uiState.value.showCancelledLines).size
            if (groupCount <= base.groupCount) {
                departureLimits = departureLimits + (stopId to base.limit)
                saturatedStopIds = saturatedStopIds + stopId
            }
        }
        val canLoadMore =
            isLive &&
                limit < MAX_DEPARTURES &&
                stopId !in saturatedStopIds &&
                (!exhausted || stopId !in _uiState.value.extendedStopIds)
        _uiState.update {
            it.copy(
                loadingStopIds = it.loadingStopIds - stopId,
                loadingMoreStopIds = it.loadingMoreStopIds - stopId,
                failedStopIds =
                    if (result.failed) it.failedStopIds + stopId else it.failedStopIds - stopId,
                canLoadMoreStopIds =
                    if (canLoadMore) it.canLoadMoreStopIds + stopId else it.canLoadMoreStopIds - stopId,
            )
        }
    }

    /**
     * Tells the board how many rows [stopId]'s panel shows without scrolling, so the stop asks for
     * enough departures to fill it. Some departures fold into rows above them or are filtered out,
     * so it asks for half as many again. A bigger page refetches at once; a smaller one waits for
     * the next refresh, as nothing on screen is missing.
     */
    fun setPanelRowCapacity(
        stopId: String,
        rows: Int,
    ) {
        val size = (rows + rows / 2).coerceIn(DEPARTURE_PAGE_SIZE, MAX_DEPARTURES)
        val current = pageSizes[stopId] ?: DEPARTURE_PAGE_SIZE
        if (size == current) return
        pageSizes = pageSizes + (stopId to size)
        if (size > current && _uiState.value.favorites.any { it.id == stopId }) refreshDepartures()
    }

    fun searchFurtherAhead(stopId: String) {
        _uiState.update { it.copy(extendedStopIds = it.extendedStopIds + stopId) }
        refreshDepartures()
    }

    /**
     * The stops [departure]'s trip still has ahead of it from [stopPlaceId], for its details. Asked
     * for only while the details are open, so it is not part of the board's state; empty when
     * Entur has no trip for it or cannot be reached.
     */
    suspend fun journeyStopsAhead(
        departure: Departure,
        stopPlaceId: String,
    ): List<JourneyStop> {
        val journeyId = departure.serviceJourneyId ?: return emptyList()
        val date = departure.serviceDate ?: return emptyList()
        return enturRepository.getJourneyStops(journeyId, date).stopsAhead(departure, stopPlaceId)
    }

    /**
     * The stops [leg] of a route rides through, boarding and alighting stops included, for the
     * route's details. Like [journeyStopsAhead], asked for only while they are open; empty for a
     * walk, or when Entur has no trip for it or cannot be reached.
     */
    suspend fun tripLegStops(leg: TripLeg): List<JourneyStop> {
        val journeyId = leg.serviceJourneyId ?: return emptyList()
        val date = leg.serviceDate ?: return emptyList()
        return enturRepository.getJourneyStops(journeyId, date).legStops(leg)
    }

    /**
     * Shows more of [stopId]'s departures, for a board scrolled to its end. Asks for another page,
     * and once the default window has run out, widens it to the extended one instead, so a quiet
     * stop keeps scrolling into the next days. Only that stop is fetched; the rest of the board is
     * left alone. A page that adds no rows is undone, and the grown limit lapses back to one page
     * [LOAD_MORE_EXPIRY_MILLIS] after the last call. Ignored while that stop is still loading, since the list stays at its end until
     * the answer arrives and would ask again on every scroll frame.
     */
    fun loadMoreDepartures(stopId: String) {
        val state = _uiState.value
        val stop = state.favorites.firstOrNull { it.id == stopId } ?: return
        if (stopId !in state.canLoadMoreStopIds || stopId in state.loadingStopIds || stopId in state.loadingMoreStopIds) return
        val limit = limitOf(stopId)
        departureLimits = departureLimits + (stopId to minOf(limit + DEPARTURE_PAGE_SIZE, MAX_DEPARTURES))
        loadMoreAtMillis = loadMoreAtMillis + (stopId to clock.now().toEpochMilliseconds())
        val groupCount = rawDepartures[stopId]?.let { groupDepartures(it, state.showCancelledLines).size } ?: 0
        loadMoreBases = loadMoreBases + (stopId to LoadMoreBase(limit, groupCount))
        _uiState.update {
            it.copy(
                loadingMoreStopIds = it.loadingMoreStopIds + stopId,
                extendedStopIds = if (stopId in exhaustedStopIds) it.extendedStopIds + stopId else it.extendedStopIds,
            )
        }
        loadMoreJobs = loadMoreJobs + (stopId to viewModelScope.launch { fetchStopDepartures(stop) })
    }

    private fun updateGroupedDepartures() {
        val showCancelled = _uiState.value.showCancelledLines
        // Follow favorites order, not arrival order, and leave out stops that haven't loaded
        // yet so the panel can tell "not loaded" apart from "no departures".
        val grouped =
            _uiState.value.favorites.mapNotNull { stop ->
                rawDepartures[stop.id]?.let { StopDepartures(stop.id, groupDepartures(it, showCancelled)) }
            }
        _uiState.update { it.copy(departures = grouped) }
    }

    /**
     * Fetches each destination's routes concurrently, publishing each as it arrives: one from the
     * saved location (or the favourites) in board mode, several from the device in on-spot mode.
     * A destination the origin is already at is not asked for, and its banner is dropped like one
     * with no route; it comes back once the origin moves away.
     */
    private fun refreshFastestTrip() {
        tripsJob?.cancel()
        expirePassedTripTime()
        refreshDestinationTrips()
        val onSpot = isOnSpot
        val fix = follower.latestFix
        val lat = if (onSpot) fix?.latitude else settingsRepository.getSavedLatitude()
        val lon = if (onSpot) fix?.longitude else settingsRepository.getSavedLongitude()
        val destinations = _uiState.value.routeDestinations.filterNot { isArrivedAt(it, onSpot, lat, lon) }
        val count = if (onSpot) tripOptionsToFetch() else BoardRouteAlternatives.ROUTES_PER_DESTINATION
        val options = routeOptions()
        val temporaryId = _uiState.value.temporaryDestination?.id
        val temporaryOptions = options.copy(time = _uiState.value.temporaryTripTime)
        val hasOrigin = hasRouteOrigin(onSpot, lat, lon)

        val destinationIds = destinations.map { it.id }.toSet()
        val arrivedIds =
            _uiState.value.routeDestinations
                .map { it.id }
                .toSet() - destinationIds
        // On-spot mode has nowhere to route from until the device is found.
        val noOrigin = onSpot && fix == null && _uiState.value.ride == null
        if (destinations.isEmpty() || noOrigin) {
            _uiState.update {
                it.copy(
                    // Drops the routes of destinations just arrived at. Without a fix none counts
                    // as arrived, so this keeps the last routes up until the device is found.
                    fastestTrips = it.fastestTrips.filterKeys { id -> id in destinationIds },
                    loadingTripDestinationIds = emptySet(),
                    failedTripDestinationIds = emptySet(),
                    noRouteDestinationIds = it.noRouteDestinationIds.intersect(destinationIds),
                    arrivedDestinationIds = arrivedIds,
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                fastestTrips = it.fastestTrips.filterKeys { id -> id in destinationIds },
                loadingTripDestinationIds = destinationIds,
                failedTripDestinationIds = it.failedTripDestinationIds.intersect(destinationIds),
                noRouteDestinationIds = it.noRouteDestinationIds.intersect(destinationIds),
                arrivedDestinationIds = arrivedIds,
            )
        }

        tripsJob =
            viewModelScope.launch {
                for (destination in destinations) {
                    launch {
                        val isTemporary = destination.id == temporaryId
                        loadTrips(destination, lat, lon, count, if (isTemporary) temporaryOptions else options, isTemporary, hasOrigin)
                    }
                }
            }
    }

    /**
     * Opens [destinationId]'s own list of routes ([UiState.destinationTrips]), starting from the
     * routes its card already has, and fetches [DestinationTrips.FIRST_PAGE] of them.
     */
    fun openDestinationTrips(destinationId: String) {
        val state = _uiState.value
        val destination = state.routeDestinations.firstOrNull { it.id == destinationId } ?: return
        val seed = DestinationTrips.chronological(state.fastestTrips[destinationId].orEmpty())
        _uiState.update { it.copy(destinationTrips = DestinationTrips(destination, trips = seed)) }
        refreshDestinationTrips()
    }

    fun closeDestinationTrips() {
        destinationTripsJob?.cancel()
        laterTripsJob?.cancel()
        _uiState.update { it.copy(destinationTrips = null) }
    }

    /**
     * Fetches the open list's first page again, from where the board routes from and as the board
     * does (a searched-for place at its own time); later pages already listed are kept past it.
     * Runs with every refresh of the board's routes, and on the sheet's refresh button.
     */
    fun refreshDestinationTrips() {
        val open = _uiState.value.destinationTrips ?: return
        destinationTripsJob?.cancel()
        laterTripsJob?.cancel()
        val destination = open.destination
        val onSpot = isOnSpot
        val lat = if (onSpot) follower.latestFix?.latitude else settingsRepository.getSavedLatitude()
        val lon = if (onSpot) follower.latestFix?.longitude else settingsRepository.getSavedLongitude()
        val options = destinationTripOptions(destination)
        val hasOrigin = hasRouteOrigin(onSpot, lat, lon)
        _uiState.update { it.copy(destinationTrips = it.destinationTrips?.copy(isLoading = true, isLoadingLater = false)) }
        destinationTripsJob =
            viewModelScope.launch {
                val result =
                    if (hasOrigin) fetchTrips(destination, lat, lon, DestinationTrips.FIRST_PAGE, options) else Sourced(emptyList<TripInfo>())
                currentCoroutineContext().ensureActive() // see fetchStopDepartures
                val named = result.copy(data = result.data.map { it.copy(destinationName = destination.name) })
                _uiState.update { state ->
                    val current = state.destinationTrips?.takeIf { it.destination.id == destination.id } ?: return@update state
                    state.copy(destinationTrips = current.withFirstPage(named, laterAllowed = !options.time.isArriveBy))
                }
            }
    }

    /** Adds [DestinationTrips.LATER_PAGE] routes leaving after the open list's last one. */
    fun loadLaterDestinationTrips() {
        val open = _uiState.value.destinationTrips ?: return
        if (!open.canLoadLater || open.isLoading || open.isLoadingLater) return
        val time = open.laterPageTime() ?: return
        val destination = open.destination
        val onSpot = isOnSpot
        val lat = if (onSpot) follower.latestFix?.latitude else settingsRepository.getSavedLatitude()
        val lon = if (onSpot) follower.latestFix?.longitude else settingsRepository.getSavedLongitude()
        val options = destinationTripOptions(destination).copy(time = time)
        _uiState.update { it.copy(destinationTrips = it.destinationTrips?.copy(isLoadingLater = true)) }
        laterTripsJob =
            viewModelScope.launch {
                val result = fetchTrips(destination, lat, lon, DestinationTrips.LATER_PAGE, options)
                currentCoroutineContext().ensureActive()
                val named = result.copy(data = result.data.map { it.copy(destinationName = destination.name) })
                _uiState.update { state ->
                    val current = state.destinationTrips?.takeIf { it.destination.id == destination.id } ?: return@update state
                    state.copy(destinationTrips = current.withLaterPage(named))
                }
            }
    }

    /** How the board routes to [destination]: the searched-for place at its own time, the rest now. */
    private fun destinationTripOptions(destination: StopPlace): RouteOptions {
        val state = _uiState.value
        val options = routeOptions()
        return if (destination.id == state.temporaryDestination?.id) options.copy(time = state.temporaryTripTime) else options
    }

    /**
     * Fetches and shows [destination]'s routes. A place searched for ([isTemporary]) gets
     * alternatives to pick from, as on the spot; an "arrive by" no route meets looks for the
     * earliest arrival instead.
     */
    private suspend fun loadTrips(
        destination: StopPlace,
        lat: Double?,
        lon: Double?,
        count: Int,
        options: RouteOptions,
        isTemporary: Boolean,
        hasOrigin: Boolean,
    ) {
        val destinationCount = if (isTemporary) maxOf(count, SettingsRepository.MAX_TRIP_OPTIONS) else count
        val result = fetchTrips(destination, lat, lon, destinationCount, options)
        val trips = result.data.map { it.copy(destinationName = destination.name) }
        currentCoroutineContext().ensureActive() // see fetchStopDepartures
        // A temporary destination may have been dismissed while its routes were on the way.
        if (_uiState.value.routeDestinations.none { it.id == destination.id }) return
        val noRoute = trips.isEmpty() && !result.failed && hasOrigin
        showTrips(destination.id, trips, failed = result.failed, noRoute = noRoute)
        val arriveBy = options.time as? TripTime.ArriveBy
        if (noRoute && arriveBy != null) findEarliestArrival(destination, lat, lon, arriveBy)
    }

    /**
     * The temporary destination, unless it has become one of the saved destinations shown
     * ([activeIds]), e.g. saved in Settings meanwhile. One outside its schedule, or routed for its
     * own time, stays until dismissed.
     */
    private fun UiState.keepingTemporaryDestination(activeIds: Set<String>): UiState {
        val kept = temporaryDestination?.takeIf { it.id !in activeIds || temporaryTripTime != TripTime.Now }
        return copy(temporaryDestination = kept, temporaryTripTime = if (kept == null) TripTime.Now else temporaryTripTime)
    }

    /** Whether there is anywhere to route from; without it an empty answer says nothing about the destination. */
    private fun hasRouteOrigin(
        onSpot: Boolean,
        lat: Double?,
        lon: Double?,
    ) = (lat != null && lon != null) || (!onSpot && _uiState.value.favorites.isNotEmpty()) || (onSpot && _uiState.value.ride != null)

    /** A searched-for time that has come goes back to now; see [UiState.temporaryTripTime]. */
    private fun expirePassedTripTime() {
        if (_uiState.value.temporaryTripTime.hasPassed(clock.now().toEpochMilliseconds())) {
            _uiState.update { it.copy(temporaryTripTime = TripTime.Now) }
        }
    }

    /**
     * Looks for the trip that arrives soonest after [arriveBy] could not be met: it searches
     * departures from [EARLIEST_ARRIVAL_LOOKBACK_MINUTES] before that time and takes the earliest
     * arrival. Nothing is shown when that fails too.
     */
    private suspend fun findEarliestArrival(
        destination: StopPlace,
        lat: Double?,
        lon: Double?,
        arriveBy: TripTime.ArriveBy,
    ) {
        val from = arriveBy.atMillis - EARLIEST_ARRIVAL_LOOKBACK_MINUTES * MILLIS_PER_MINUTE
        val options = routeOptions().copy(time = TripTime.DepartAt(maxOf(from, clock.now().toEpochMilliseconds())))
        val result = fetchTrips(destination, lat, lon, SettingsRepository.MAX_TRIP_OPTIONS, options)
        // A newer search (another time, say) cancels this one; its answer must not land under it.
        currentCoroutineContext().ensureActive()
        val earliest = earliestArriving(result.data)?.copy(destinationName = destination.name) ?: return
        val state = _uiState.value
        val stillAsked = destination.id != state.temporaryDestination?.id || state.temporaryTripTime == arriveBy
        if (stillAsked && state.noRouteDestinationIds.contains(destination.id)) {
            _uiState.update { it.copy(earliestArrivals = it.earliestArrivals + (destination.id to earliest)) }
        }
    }

    /** Shows the routes found to [destinationId], or why there are none. */
    private fun showTrips(
        destinationId: String,
        trips: List<TripInfo>,
        failed: Boolean,
        noRoute: Boolean,
    ) {
        _uiState.update {
            it.copy(
                fastestTrips = if (trips.isNotEmpty()) it.fastestTrips + (destinationId to trips) else it.fastestTrips - destinationId,
                loadingTripDestinationIds = it.loadingTripDestinationIds - destinationId,
                failedTripDestinationIds =
                    if (failed) {
                        it.failedTripDestinationIds + destinationId
                    } else {
                        it.failedTripDestinationIds -
                            destinationId
                    },
                noRouteDestinationIds = if (noRoute) it.noRouteDestinationIds + destinationId else it.noRouteDestinationIds - destinationId,
                earliestArrivals = it.earliestArrivals - destinationId,
            )
        }
    }

    /** How routes are planned, as set in Settings, avoiding the lines filtered off the board. */
    private fun routeOptions() =
        RouteOptions(
            preference = settingsRepository.getRoutePreference(),
            excludedModes = settingsRepository.getExcludedRouteModes(),
            bannedLines = _uiState.value.filteredLines,
            walkingSpeed = settingsRepository.getWalkingSpeed(),
        )

    /**
     * Whether the trip's origin is already within [ARRIVED_RADIUS_METERS] of [destination]: the
     * device's fix in on-spot mode; in board mode the saved location, or without one any favourite
     * stop, since those are then the origins. A temporary destination never is, since the user
     * just asked for a route there.
     */
    private fun isArrivedAt(
        destination: StopPlace,
        onSpot: Boolean,
        lat: Double?,
        lon: Double?,
    ): Boolean {
        if (destination.id == _uiState.value.temporaryDestination?.id) return false
        if (lat != null && lon != null) return destination.isArrivedFrom(lat, lon)
        if (onSpot) return false
        return _uiState.value.favorites.any { stop ->
            val stopLat = stop.latitude
            val stopLon = stop.longitude
            stop.id == destination.id || (stopLat != null && stopLon != null && destination.isArrivedFrom(stopLat, stopLon))
        }
    }

    /** The most alternatives the screen may show: the set count, or the maximum when it fits them itself. */
    private fun tripOptionsToFetch(): Int = _uiState.value.tripOptionsCount.takeIf { it != SettingsRepository.TRIP_OPTIONS_AUTO } ?: SettingsRepository.MAX_TRIP_OPTIONS

    /** Routes to [destination] from the coordinates, or failing those from the favourites. */
    private suspend fun fetchTrips(
        destination: StopPlace,
        lat: Double?,
        lon: Double?,
        count: Int,
        options: RouteOptions,
    ): Sourced<List<TripInfo>> {
        val onBoard = ridePlanning()
        val fromIds = _uiState.value.favorites.map { it.id }
        return when {
            onBoard != null -> {
                // On board: from the next stop, just before the vehicle gets there. A later page
                // asks from its own time; the routes then still leave from that stop.
                val (quayId, atMillis) = onBoard
                if (options.time == TripTime.Now) {
                    val now = clock.now().toEpochMilliseconds()
                    _uiState.value.ride
                        ?.tripToNextStop(destination, now)
                        ?.let { return Sourced(listOf(it)) }
                }
                val at = (options.time as? TripTime.DepartAt)?.atMillis?.coerceAtLeast(atMillis) ?: atMillis
                enturRepository.getTripOptionsOnBoard(quayId, at, destination, count, options.copy(time = TripTime.Now))
            }
            lat != null && lon != null ->
                enturRepository.getTripOptions(lat = lat, lon = lon, to = destination, count = count, options = options)
            fromIds.isEmpty() -> Sourced(emptyList())
            else -> enturRepository.getTripOptionsFromStops(fromIds = fromIds, to = destination, count = count, options = options)
        }
    }

    /**
     * Starts a weather fetch for the saved location, or the device's in on-spot mode; false when
     * there is no location yet or weather is turned off.
     */
    private fun refreshWeather(): Boolean {
        if (!_uiState.value.showWeather) return false
        val lat = if (isOnSpot) follower.latestFix?.latitude else settingsRepository.getSavedLatitude()
        val lon = if (isOnSpot) follower.latestFix?.longitude else settingsRepository.getSavedLongitude()
        if (lat == null || lon == null) return false
        lastWeatherFix = lat to lon

        viewModelScope.launch {
            // Cached or live, the forecast is hour-stamped and past hours are dropped, so a stale
            // one can only show fewer hours — never wrong ones. It does not raise the offline
            // banner, which tracks the transit board.
            val weather = weatherRepository.getWeather(lat, lon)
            // Turned off while the request was in flight: keep the header empty.
            _uiState.update { if (it.showWeather) it.copy(weather = weather.data) else it }
        }
        return true
    }

    fun reorderFavorites(
        fromIndex: Int,
        toIndex: Int,
    ) {
        if (isOnSpot) return
        val currentList = _uiState.value.favorites.toMutableList()
        if (fromIndex !in currentList.indices || toIndex !in currentList.indices) return

        val item = currentList.removeAt(fromIndex)
        currentList.add(toIndex, item)

        _uiState.update { it.copy(favorites = currentList) }
        settingsRepository.reorderFavorites(currentList.map { it.id })
    }

    /** Hides [line] at once; [undo] shows it again, as does Settings › Filtered out lines. */
    fun filterOutLine(line: String) {
        if (line in settingsRepository.getFilteredLines()) return
        settingsRepository.addFilteredLine(line)
        _uiState.update { it.copy(pendingUndo = BoardUndo.LineHidden(line, nextUndoSerial())) }
    }

    /** Reverses [UiState.pendingUndo], if any. */
    fun undo() {
        when (val pending = _uiState.value.pendingUndo) {
            is BoardUndo.LineHidden -> settingsRepository.removeFilteredLine(pending.line)
            is BoardUndo.DestinationSaved -> unsaveDestination(pending)
            is BoardUndo.RideEnded -> resumeRide(pending.ride)
            null -> return
        }
        _uiState.update { it.copy(pendingUndo = null) }
    }

    /** The Undo offer timed out or was closed. */
    fun dismissUndo() {
        _uiState.update { it.copy(pendingUndo = null) }
    }

    /** Takes a just-saved destination off the list and shows it as the one-off search it was. */
    private fun unsaveDestination(saved: BoardUndo.DestinationSaved) {
        settingsRepository.removeDestinationStation(saved.place.id)
        val destinations = settingsRepository.getDestinationStations()
        _uiState.update {
            it.copy(
                destinationStations = destinations,
                activeDestinationIds = activeDestinationIds(destinations, it.destinationSchedules),
                temporaryDestination = saved.place,
                temporaryTripTime = saved.tripTime,
                routeAlternativesShownIds = settingsRepository.getRouteAlternativesShownIds(),
            )
        }
        if (saved.tripTime != TripTime.Now) {
            dropTrips(saved.place.id)
            refreshFastestTrip()
        }
    }

    private fun nextUndoSerial() = ++undoSerial

    /**
     * Board mode: opens [destinationId]'s alternatives below its banner, or closes them ("N more" /
     * "Fewer"), and saves the choice, so an untouched wall board keeps it across refreshes, dimming
     * and restarts. Only saved destinations have one; see [UiState.showsRouteAlternatives].
     */
    fun toggleRouteAlternatives(destinationId: String) {
        setRouteAlternativesShown(destinationId, destinationId !in _uiState.value.routeAlternativesShownIds)
    }

    /** As [toggleRouteAlternatives], to a given state. */
    fun setRouteAlternativesShown(
        destinationId: String,
        shown: Boolean,
    ) {
        if (_uiState.value.destinationStations.none { it.id == destinationId }) return
        settingsRepository.setRouteAlternativesShown(destinationId, shown)
        _uiState.update { it.copy(routeAlternativesShownIds = settingsRepository.getRouteAlternativesShownIds()) }
    }

    /** Keeps the on-spot board's split where the user left it, across launches; see [OnSpotSplit]. */
    fun setOnSpotSplit(split: Float) {
        settingsRepository.setOnSpotSplit(split)
        _uiState.update { it.copy(onSpotSplit = settingsRepository.getOnSpotSplit()) }
    }

    /**
     * A map action chosen from a walk's menu in the route details: it is performed, and becomes
     * what the walk's map button does from now on, in every route's details.
     */
    fun chooseMapAction(action: MapAction) {
        settingsRepository.setMapAction(action)
        _uiState.update { it.copy(mapAction = action) }
    }

    /**
     * Searches for a place to route to from the board, near the device in on-spot mode and the
     * saved location otherwise. Each keystroke supersedes the last search.
     */
    fun onRouteSearchQueryChanged(query: String) {
        _uiState.update { it.copy(routeSearchQuery = query) }
        routeSearchJob?.cancel()
        if (query.isBlank()) {
            _uiState.update { it.copy(routeSearchResults = emptyList(), isRouteSearchFailed = false, isSearchingRoutePlaces = false) }
            return
        }
        routeSearchJob =
            viewModelScope.launch {
                _uiState.update { it.copy(isSearchingRoutePlaces = true) }
                delay(SEARCH_DEBOUNCE_MS.milliseconds)
                val lat = if (isOnSpot) follower.latestFix?.latitude else settingsRepository.getSavedLatitude()
                val lon = if (isOnSpot) follower.latestFix?.longitude else settingsRepository.getSavedLongitude()
                val results = enturRepository.searchPlaces(query, lat, lon)
                ensureActive() // see fetchStopDepartures
                _uiState.update { it.copy(routeSearchResults = results.orEmpty(), isRouteSearchFailed = results == null, isSearchingRoutePlaces = false) }
            }
    }

    /**
     * Forgets the route search, for when its sheet closes. A time chosen there with no place
     * picked goes too; one the temporary destination is routed for stays.
     */
    fun clearRouteSearch() {
        forgetRouteSearch()
        _uiState.update { if (it.temporaryDestination == null) it.copy(temporaryTripTime = TripTime.Now) else it }
    }

    private fun forgetRouteSearch() {
        routeSearchJob?.cancel()
        _uiState.update { it.copy(routeSearchQuery = "", routeSearchResults = emptyList(), isRouteSearchFailed = false, isSearchingRoutePlaces = false) }
    }

    /**
     * Routes to [place] alongside the saved destinations until [dismissTemporaryDestination],
     * replacing any earlier temporary one. A saved place inside its schedule is shown by its own
     * banner, unless a time is set, which saved destinations don't follow: then the temporary one
     * takes its place. One outside its schedule is shown as temporary, since the user asked for it.
     */
    fun showTemporaryDestination(place: StopPlace) {
        forgetRouteSearch()
        val state = _uiState.value
        if (place.id in state.activeDestinationIds && state.temporaryTripTime == TripTime.Now) {
            // Already on the board, routed for now: route search shows the routes it has.
            settingsRepository.addRecentDestination(place)
            _uiState.update { it.copy(recentDestinations = settingsRepository.getRecentDestinations()) }
            return
        }
        val previous = state.temporaryDestination
        if (previous?.id == place.id) return
        if (previous != null) dropTrips(previous.id)
        settingsRepository.addRecentDestination(place)
        _uiState.update { it.copy(temporaryDestination = place, recentDestinations = settingsRepository.getRecentDestinations()) }
        refreshFastestTrip()
    }

    fun dismissTemporaryDestination() {
        val temporary = _uiState.value.temporaryDestination ?: return
        _uiState.update { it.copy(temporaryDestination = null, temporaryTripTime = TripTime.Now) }
        dropTrips(temporary.id)
        // A saved destination it stood in for at another time goes back to leaving now.
        if (temporary.id in _uiState.value.activeDestinationIds) refreshFastestTrip()
    }

    /**
     * Sets when routes from the search travel: the temporary destination's, searched again at
     * once, and the next place picked. A time already past means now.
     */
    fun setTripTime(time: TripTime) {
        val effective = if (time.hasPassed(clock.now().toEpochMilliseconds())) TripTime.Now else time
        val state = _uiState.value
        if (state.temporaryTripTime == effective) return
        _uiState.update { it.copy(temporaryTripTime = effective) }
        val temporary = state.temporaryDestination ?: return
        // The routes shown were for the old time: don't leave them up while the new ones load.
        dropTrips(temporary.id)
        refreshFastestTrip()
    }

    /**
     * Makes the temporary destination a saved one. Its routes are already loaded, so they stay,
     * unless they were for another time: saved destinations leave now, so it is searched again.
     */
    fun saveTemporaryDestination() {
        val state = _uiState.value
        val temporary = state.temporaryDestination ?: return
        if (!state.canSaveTemporaryDestination) return
        settingsRepository.addDestinationStation(temporary)
        val destinations = settingsRepository.getDestinationStations()
        val wasTimed = state.temporaryTripTime != TripTime.Now
        _uiState.update {
            it.copy(
                destinationStations = destinations,
                activeDestinationIds = activeDestinationIds(destinations, it.destinationSchedules),
                temporaryDestination = null,
                temporaryTripTime = TripTime.Now,
                pendingUndo = BoardUndo.DestinationSaved(temporary, state.temporaryTripTime, nextUndoSerial()),
            )
        }
        if (wasTimed) {
            dropTrips(temporary.id)
            refreshFastestTrip()
        }
    }

    private fun dropTrips(destinationId: String) {
        _uiState.update {
            it.copy(
                fastestTrips = it.fastestTrips - destinationId,
                loadingTripDestinationIds = it.loadingTripDestinationIds - destinationId,
                failedTripDestinationIds = it.failedTripDestinationIds - destinationId,
                noRouteDestinationIds = it.noRouteDestinationIds - destinationId,
                arrivedDestinationIds = it.arrivedDestinationIds - destinationId,
            )
        }
    }

    /**
     * Uses [UiState.walkingSpeedProposal]'s walking speed for routes, and searches the routes again
     * with it, as changing it in Settings does.
     */
    fun acceptWalkingSpeedProposal() {
        if (walkingPace.accept()) refreshFastestTrip()
    }

    /** "Not now": the proposal goes, and its level is not proposed again until much more is measured. */
    fun dismissWalkingSpeedProposal() = walkingPace.dismiss()

    /**
     * Starts following the device in on-spot mode; in board mode it only remembers that the
     * screen is showing, so switching to on-spot starts it. Stays on until
     * [stopLocationTracking], so the screen calls the pair from its start/stop lifecycle events.
     */
    fun startLocationTracking() {
        isTrackingRequested = true
        if (isOnSpot) follower.start()
        // Also where the user just came back from the system settings with motion access.
        updateVehicleMotion()
    }

    fun stopLocationTracking() {
        isTrackingRequested = false
        follower.stop()
        updateVehicleMotion()
        // The device may move before the board shows again: no direction until a new fix.
        resetDirections()
    }

    /**
     * Starts the compass for the arrow beside each nearby stop's distance. The screen calls it while
     * a stop's distance is on screen, and [stopCompass] when it goes or the app leaves the
     * foreground. The compass runs only in on-spot mode, while the device is followed (not at a
     * sample place), and once there is a fix.
     */
    fun startCompass() {
        isCompassRequested = true
        updateCompass()
    }

    fun stopCompass() {
        isCompassRequested = false
        updateCompass()
    }

    private fun updateCompass() {
        updateVehicleMotion() // follows the same mode and sample place
        // Fine-grained fixes cost battery: only while the direction is on screen.
        follower.setDetailedFixes(isCompassRequested && isOnSpot && _uiState.value.samplePlace == null)
        val wanted = isCompassRequested && isTrackingRequested && isOnSpot && _uiState.value.samplePlace == null
        if (!wanted) {
            if (compassJob != null) {
                compassJob?.cancel()
                compassJob = null
                directionTracker.forgetCompass()
                updateDirections()
            }
            return
        }
        if (compassJob?.isActive == true) return
        val fix = directionTracker.latestFix ?: return // started on the first fix
        compassJob =
            compassSensor
                .headings(fix.latitude, fix.longitude)
                .onEach { reading ->
                    directionTracker.onCompass(reading)
                    updateDirections()
                }.launchIn(viewModelScope)
    }

    private fun onDirectionFix(fix: LocationResult.Fix) {
        // A sample place is not where the device is, so it has no direction (nor any accuracy).
        if (_uiState.value.samplePlace != null) return
        directionTracker.onFix(fix, clock.now().toEpochMilliseconds())
        updateDirections()
        updateCompass()
    }

    /** Works out [stopDirections] afresh, and again shortly while a heading is trusted. */
    private fun updateDirections() {
        val now = clock.now().toEpochMilliseconds()
        _stopDirections.value =
            _uiState.value.nearbyStops
                .mapNotNull { nearby ->
                    if (nearby.isHere) return@mapNotNull null // nor its distance
                    val lat = nearby.stop.latitude ?: return@mapNotNull null
                    val lon = nearby.stop.longitude ?: return@mapNotNull null
                    directionTracker.direction(lat, lon, now)?.let { nearby.stop.id to it }
                }.toMap()
        if (directionTracker.hasHeading(now) && directionRecheckJob?.isActive != true) {
            directionRecheckJob =
                viewModelScope.launch {
                    delay(DIRECTION_RECHECK_MILLIS.milliseconds)
                    directionRecheckJob = null
                    updateDirections()
                }
        }
    }

    private fun resetDirections() {
        compassJob?.cancel()
        compassJob = null
        directionRecheckJob?.cancel()
        directionRecheckJob = null
        directionTracker.reset()
        _stopDirections.value = emptyMap()
    }

    /**
     * Pretends the device is at [place], for someone abroad trying on-spot mode, until
     * [useDeviceLocation]. Kept across launches.
     */
    fun useSamplePlace(place: SamplePlace) {
        settingsRepository.setSamplePlace(place)
        applySamplePlace(place)
    }

    /** Follows the device again after [useSamplePlace]. */
    fun useDeviceLocation() {
        settingsRepository.setSamplePlace(null)
        applySamplePlace(null)
    }

    /**
     * Starts over from [place] (or the device): drops the stops and routes of where the board
     * was, and follows again if the screen is showing.
     */
    private fun applySamplePlace(place: SamplePlace?) {
        follower.reset()
        resetDirections()
        nearbyJob?.cancel()
        lastWeatherFix = null // the forecast is for the old place
        val onSpot = isOnSpot
        if (onSpot) {
            departuresJob?.cancel()
            tripsJob?.cancel()
            rawDepartures = emptyMap()
            stopFetchedAt = emptyMap()
        }
        _uiState.update {
            val cleared =
                if (onSpot) {
                    it.copy(
                        favorites = emptyList(),
                        departures = emptyList(),
                        fastestTrips = emptyMap(),
                        loadingStopIds = emptySet(),
                        loadingTripDestinationIds = emptySet(),
                        failedStopIds = emptySet(),
                        failedTripDestinationIds = emptySet(),
                        noRouteDestinationIds = emptySet(),
                        arrivedDestinationIds = emptySet(),
                    )
                } else {
                    it
                }
            cleared.copy(
                samplePlace = place,
                walkingSpeedProposal = shownProposal(cleared.copy(samplePlace = place), walkingPace.state.value.proposal),
                isOutsideNorway = false,
                location = OnSpotLocation.Idle,
                nearbyStops = emptyList(),
                isNearbyFailed = false,
                selectedStopId = null,
                isStopPinned = false,
                isSearchingNearby = false,
            )
        }
        updateCompass() // dense fixes only where the device is followed
        if (onSpot && isTrackingRequested) follower.start()
    }

    /** Feeds a fix to the ride question and, while riding, to the end rules. */
    private fun onRideFix(fix: LocationResult.Fix) {
        val state = _uiState.value
        if (state.mode != AppMode.ON_SPOT || state.samplePlace != null) return
        val now = clock.now().toEpochMilliseconds()
        val pace = PaceFix(fix.timeMillis ?: now, fix.latitude, fix.longitude, fix.accuracyMeters, fix.speedMetersPerSecond)
        rideDetector.onFix(pace)
        if ((pace.accuracyMeters ?: Double.MAX_VALUE) <= RideDetector.MAX_ACCURACY_METERS) {
            recentFixes.addLast(pace)
            // The new fix can be too old as well (iOS starts with a cached one), which leaves none.
            recentFixes.removeAll { now - it.atMillis > RIDE_FIX_WINDOW_MILLIS }
            while (recentFixes.size > RIDE_FIXES) recentFixes.removeFirst()
        }
        val ride = state.ride
        if (ride != null) {
            if (rideEndWatch.onFix(ride, pace, walking = rideDetector.isWalking)) endRide()
            return
        }
        prefetchRideCandidates(now)
        maybeAskWhichLine(now)
    }

    /**
     * Listens to the platform's motion activity while the device is followed in on-spot mode, where
     * the user allowed it: it tells a vehicle sooner than fixes do, and also underground.
     */
    private fun updateVehicleMotion() {
        val followsDevice = isTrackingRequested && isOnSpot && _uiState.value.samplePlace == null
        if (!followsDevice || vehicleMotion.access() != MotionAccess.GRANTED) {
            vehicleMotionJob?.cancel()
            vehicleMotionJob = null
            rideDetector.onVehicleMotion(false)
            return
        }
        if (vehicleMotionJob?.isActive == true) return
        vehicleMotionJob = vehicleMotion.inVehicle().onEach(::onVehicleMotion).launchIn(viewModelScope)
    }

    /** With the question turned off, only what the user opened stays. */
    private fun keepsRideQuestion(question: RideQuestion): Boolean = settingsRepository.isRideQuestionEnabled() || question is RideQuestion.OtherLines || question == RideQuestion.AskMotionAccess

    private fun onVehicleMotion(inVehicle: Boolean) {
        rideDetector.onVehicleMotion(inVehicle)
        if (!inVehicle || _uiState.value.ride != null) return
        val now = clock.now().toEpochMilliseconds()
        prefetchRideCandidates(now)
        maybeAskWhichLine(now)
    }

    /** Not while a journey is followed: it knows the line, and "On board?" is there to pick another. */
    private fun maybeAskWhichLine(now: Long) {
        if (isFollowingJourney()) return
        val state = _uiState.value
        val free = state.ride == null && state.rideQuestion == null
        if (free && state.rideQuestionEnabled && rideDetector.shouldAsk(now)) askWhichLine()
    }

    /**
     * Looks up the lines that fit at the first sign of a vehicle ([RideDetector.mayBeInVehicle]), so
     * the question opens with them rather than "Searching…". At most one lookup per
     * [PREFETCH_MAX_AGE_MILLIS], and none once asked on this ride.
     */
    private fun prefetchRideCandidates(now: Long) {
        val state = _uiState.value
        val busy = state.ride != null || state.rideQuestion != null || isFollowingJourney()
        if (busy || !state.rideQuestionEnabled) return
        if (!rideDetector.mayBeInVehicle || rideDetector.hasAsked || prefetchJob?.isActive == true) return
        if (prefetched?.let { now - it.first <= PREFETCH_MAX_AGE_MILLIS } == true) return
        prefetchJob =
            viewModelScope.launch {
                val question = findRideCandidates()
                ensureActive()
                if (_uiState.value.rideQuestion == RideQuestion.Searching) {
                    prefetched = null
                    showFoundLines(question)
                } else {
                    prefetched = clock.now().toEpochMilliseconds() to question
                }
            }
    }

    private fun showFoundLines(question: RideQuestion) {
        candidatesQuestion = question
        _uiState.update { if (it.rideQuestion == RideQuestion.Searching) it.copy(rideQuestion = question) else it }
    }

    /** Opens "Which line are you on?", with the lines looked up ahead when they are fresh. */
    private fun askWhichLine() {
        rideDetector.asked()
        val now = clock.now().toEpochMilliseconds()
        val ready = prefetched?.takeIf { now - it.first <= PREFETCH_MAX_AGE_MILLIS }?.second
        prefetched = null
        if (ready != null) {
            candidatesQuestion = ready
            _uiState.update { it.copy(rideQuestion = ready) }
            return
        }
        _uiState.update { it.copy(rideQuestion = RideQuestion.Searching) }
        // A lookup under way answers the question when it is back.
        if (prefetchJob?.isActive == true) return
        rideQuestionJob?.cancel()
        rideQuestionJob =
            viewModelScope.launch {
                val question = findRideCandidates()
                ensureActive()
                showFoundLines(question)
            }
    }

    /** The trips that fit the recent fixes and the stop the user was at, ranked. */
    private suspend fun findRideCandidates(): RideQuestion {
        val calls = passingCalls()
        val visit = recentStopVisit()
        val candidates =
            coroutineScope {
                calls
                    .filter { call -> isLeavingOrLeft(call) }
                    .take(MAX_MATCHED_TRIPS)
                    .map { call ->
                        async {
                            val departure = call.departure
                            val stops = enturRepository.getJourneyStops(departure.serviceJourneyId!!, departure.serviceDate!!)
                            RideCandidate(departure, call.stopName, call.stopPlaceId, stops)
                        }
                    }.awaitAll()
            }
        val ranked = RideMatcher.rank(candidates, recentFixes.toList(), visit?.stopId)
        return if (ranked.isEmpty()) RideQuestion.NoneFits else RideQuestion.Candidates(ranked, RideMatcher.isClearFit(ranked))
    }

    /**
     * Trips that called near the user, or at the stop they were at, lately: one call per trip, the
     * one at the stop they were at first, then by distance. Only trips Entur names, so their stops
     * can be asked for.
     */
    private suspend fun passingCalls(): List<PassingCall> {
        val now = clock.now().toEpochMilliseconds()
        val fix = recentFixes.lastOrNull() ?: follower.latestFix?.let { PaceFix(now, it.latitude, it.longitude, it.accuracyMeters) }
        val visit = recentStopVisit()
        return coroutineScope {
            val atStop =
                visit?.let { stop ->
                    val start = stop.atMillis - STOP_VISIT_SLACK_MILLIS
                    async { enturRepository.getStopCalls(stop.stopId, start, ((now + STOP_VISIT_SLACK_MILLIS - start) / MILLIS_PER_SECOND).toInt()) }
                }
            val near =
                fix?.let {
                    async {
                        enturRepository.getPassingCalls(
                            it.latitude,
                            it.longitude,
                            PASSING_RADIUS_METERS,
                            now - RIDE_LOOKBACK_MILLIS,
                            ((RIDE_LOOKBACK_MILLIS + RIDE_LOOKAHEAD_MILLIS) / MILLIS_PER_SECOND).toInt(),
                        )
                    }
                }
            val stopCalls = atStop?.await().orEmpty()
            val nearCalls = near?.await().orEmpty().sortedBy { it.distanceMeters ?: Double.MAX_VALUE }
            (stopCalls + nearCalls)
                .filter { it.departure.serviceJourneyId != null && it.departure.serviceDate != null && !it.departure.isCancelled }
                .distinctBy { it.departure.serviceJourneyId }
        }
    }

    /** Whether [call]'s trip has left that stop, or leaves within [RIDE_LOOKAHEAD_MILLIS]. */
    private fun isLeavingOrLeft(call: PassingCall): Boolean {
        val at = parseMillis(call.departure.expectedTime) ?: return false
        return at <= clock.now().toEpochMilliseconds() + RIDE_LOOKAHEAD_MILLIS
    }

    private fun recentStopVisit(): StopVisit? = stopVisit?.takeIf { clock.now().toEpochMilliseconds() - it.atMillis <= STOP_VISIT_WINDOW_MILLIS }

    /** "Other line…": every trip that left the stops passed lately, newest first. */
    fun openOtherLines() = showLinePicker(byHand = false)

    /**
     * "On board?": the line picker at once, without waiting for a ride to be noticed. The first
     * time, where the platform could still grant it, it first explains why the app would read the
     * motion activity ([RideQuestion.AskMotionAccess]).
     */
    fun openLinePicker() {
        if (_uiState.value.samplePlace != null) return
        if (vehicleMotion.access() == MotionAccess.NOT_ASKED && !settingsRepository.isMotionAccessAsked()) {
            rideQuestionJob?.cancel()
            _uiState.update { it.copy(rideQuestion = RideQuestion.AskMotionAccess) }
        } else {
            showLinePicker(byHand = true)
        }
    }

    /** The system prompt for the motion activity was answered, either way: on to the picker. */
    fun onMotionAccessAnswered() {
        settingsRepository.setMotionAccessAsked()
        updateVehicleMotion()
        showLinePicker(byHand = true)
    }

    /** "Not now": the picker without the motion activity, which is not explained again here. */
    fun skipMotionAccess() {
        settingsRepository.setMotionAccessAsked()
        showLinePicker(byHand = true)
    }

    private fun showLinePicker(byHand: Boolean) {
        val visit = recentStopVisit()

        fun picker(
            calls: List<RideCandidate>,
            loading: Boolean,
        ) = RideQuestion.OtherLines(calls, loading, visit?.stopId, visit?.name, byHand)
        _uiState.update { it.copy(rideQuestion = picker(emptyList(), loading = true)) }
        rideQuestionJob?.cancel()
        rideQuestionJob =
            viewModelScope.launch {
                val now = clock.now().toEpochMilliseconds()
                val calls =
                    passingCalls()
                        .filter { (parseMillis(it.departure.expectedTime) ?: Long.MAX_VALUE) <= now + RIDE_LOOKAHEAD_MILLIS }
                        .sortedByDescending { parseMillis(it.departure.expectedTime) }
                        .map { RideCandidate(it.departure, it.stopName, it.stopPlaceId) }
                ensureActive()
                _uiState.update {
                    if (it.rideQuestion is RideQuestion.OtherLines) it.copy(rideQuestion = picker(calls, loading = false)) else it
                }
            }
    }

    /** Back from "Other line…" to the lines that fit, or closes it when there were none. */
    fun closeOtherLines() {
        rideQuestionJob?.cancel()
        _uiState.update { it.copy(rideQuestion = candidatesQuestion) }
    }

    /**
     * "Not on transport", or the sheet dismissed: not asked again until the user has walked. Closing
     * what the user opened ("On board?") declines nothing; dismissing the motion explanation counts
     * as "Not now", without the picker.
     */
    fun declineRide() {
        val question = _uiState.value.rideQuestion ?: return
        rideQuestionJob?.cancel()
        when {
            question == RideQuestion.AskMotionAccess -> settingsRepository.setMotionAccessAsked()
            question is RideQuestion.OtherLines && question.byHand -> Unit
            else -> rideDetector.declined(clock.now().toEpochMilliseconds())
        }
        candidatesQuestion = null
        _uiState.update { it.copy(rideQuestion = null) }
    }

    /** The user is on [candidate]'s trip: plans routes from it and shows its stops. */
    fun confirmRide(candidate: RideCandidate) {
        rideQuestionJob?.cancel()
        rideDetector.asked()
        candidatesQuestion = null
        _uiState.update { it.copy(rideQuestion = null) }
        val departure = candidate.departure
        val id = departure.serviceJourneyId ?: return
        val date = departure.serviceDate ?: return
        rideQuestionJob =
            viewModelScope.launch {
                val stops = candidate.stops.ifEmpty { enturRepository.getJourneyStops(id, date) }
                val now = clock.now().toEpochMilliseconds()
                val boardedAt = candidate.stopPlaceId?.takeIf { it == recentStopVisit()?.stopId }
                val ride = Ride.of(departure, stops, now, boardedAt) ?: return@launch
                ensureActive()
                startRide(ride)
            }
    }

    /** "I'm on this one" in a departure's details: [departure] from the stop shown. */
    fun startRideFrom(departure: Departure) {
        val stop = _uiState.value.favorites.firstOrNull()
        confirmRide(RideCandidate(departure, stop?.name.orEmpty(), stop?.id))
    }

    private fun startRide(ride: Ride) {
        rideEndWatch.reset()
        prefetched = null
        val now = clock.now().toEpochMilliseconds()
        if (ride.hasEnded(now)) return
        _uiState.update {
            it.copy(
                ride = ride,
                rideNextStopIndex = ride.nextStopIndex(now),
                rideQuestion = null,
                fastestTrips = emptyMap(),
                pendingUndo = it.pendingUndo.takeUnless { undo -> undo is BoardUndo.RideEnded },
            )
        }
        refreshFastestTrip()
    }

    /** "I got off", or the app saw the user leave the vehicle; the snackbar offers Undo. */
    fun endRide() {
        val ride = _uiState.value.ride ?: return
        rideStopsJob?.cancel()
        rideEndWatch.reset()
        _uiState.update {
            it.copy(ride = null, rideNextStopIndex = null, fastestTrips = emptyMap(), pendingUndo = BoardUndo.RideEnded(nextUndoSerial(), ride))
        }
        refreshFastestTrip()
    }

    private fun resumeRide(ride: Ride) {
        startRide(ride)
        refreshRideStops()
    }

    /** Moves the next stop on with the clock, ending the ride after its last stop. */
    private fun updateRideProgress(nowMillis: Long) {
        val state = _uiState.value
        val ride = state.ride ?: return
        val next = ride.nextStopIndex(nowMillis)
        if (next == null || rideEndWatch.hasLeftBy(nowMillis)) {
            endRide()
            return
        }
        if (next == state.rideNextStopIndex) return
        _uiState.update { it.copy(rideNextStopIndex = next) }
        // Getting off at the stop just passed is no longer possible.
        refreshFastestTrip()
    }

    /** Fetches the ride's stops again for their live times. */
    private fun refreshRideStops() {
        val ride = _uiState.value.ride ?: return
        rideStopsJob?.cancel()
        rideStopsJob =
            viewModelScope.launch {
                val stops = enturRepository.getJourneyStops(ride.serviceJourneyId, ride.serviceDate)
                ensureActive()
                _uiState.update { state ->
                    val current = state.ride?.takeIf { it.serviceJourneyId == ride.serviceJourneyId } ?: return@update state
                    val fresh = current.withStops(stops)
                    state.copy(ride = fresh, rideNextStopIndex = fresh.nextStopIndex(clock.now().toEpochMilliseconds()))
                }
            }
    }

    /** Where and when routes leave while riding: the next stop's quay, just before the vehicle gets there. */
    private fun ridePlanning(): Pair<String, Long>? {
        val ride = _uiState.value.ride?.takeIf { isOnSpot } ?: return null
        val now = clock.now().toEpochMilliseconds()
        val quayId = ride.nextStopIndex(now)?.let { ride.stops[it].quayId }
        val at = ride.planningMillis(now)
        return if (quayId != null && at != null) quayId to at else null
    }

    private fun parseMillis(iso: String): Long? =
        kotlin.time.Instant
            .parseOrNull(iso)
            ?.toEpochMilliseconds()

    /** Looks for the device again after it could not be found or access was refused. */
    fun retryLocation() {
        if (isOnSpot) follower.start()
    }

    /** Shows [stopId]'s departures and keeps it, instead of the nearest stop, until [followNearest]. */
    fun selectStop(stopId: String) {
        val state = _uiState.value
        val stop = state.nearbyStops.firstOrNull { it.stop.id == stopId }?.stop ?: return
        _uiState.update {
            it.copy(
                isStopPinned =
                    stopId !=
                        state.nearbyStops
                            .first()
                            .stop.id,
            )
        }
        showStop(stop)
    }

    /** Goes back to showing whichever stop is nearest, and following it as the device moves. */
    fun followNearest() {
        _uiState.update { it.copy(isStopPinned = false) }
        _uiState.value.nearbyStops
            .firstOrNull()
            ?.let { showStop(it.stop) }
    }

    /**
     * Shows where on-spot mode stands in finding the device. Starting to look again (each time the
     * board comes back on screen) keeps showing a location already found rather than a spinner.
     */
    private fun showLocation(location: OnSpotLocation) {
        _uiState.update {
            val keepFound =
                it.location is OnSpotLocation.Located &&
                    (location is OnSpotLocation.Locating || location is OnSpotLocation.Unavailable)
            when {
                keepFound -> it
                // A sample place is in Norway, and a found location says nothing new until then.
                location is OnSpotLocation.Located ->
                    it.copy(location = location, isOutsideNorway = it.samplePlace == null && !isInNorway(location.latitude, location.longitude))
                else -> it.copy(location = location)
            }
        }
    }

    /** Refreshes what depends on where the device is, now it has moved far enough to matter. */
    private fun onDeviceMoved(fix: LocationResult.Fix) {
        // For the widgets, which cannot read the location in the background.
        settingsRepository.setDeviceLocation(fix.latitude, fix.longitude)
        refreshNearbyStops(fix)
        refreshFastestTrip()
        val weatherAt = lastWeatherFix
        val movedFar =
            weatherAt == null ||
                distanceMeters(weatherAt.first, weatherAt.second, fix.latitude, fix.longitude) >= WEATHER_MOVE_METERS
        if (movedFar && refreshWeather()) lastWeatherUpdateTime = clock.now().toEpochMilliseconds()
    }

    private fun refreshNearbyStops(fix: LocationResult.Fix) {
        nearbyJob?.cancel()
        _uiState.update { it.copy(isSearchingNearby = true) }
        nearbyJob =
            viewModelScope.launch {
                val stops = enturRepository.getNearbyStopPlaces(fix.latitude, fix.longitude, NEARBY_RADIUS_KM)
                ensureActive() // see fetchStopDepartures
                _uiState.update { it.copy(isNearbyFailed = stops == null) }
                val nearby =
                    stops
                        ?.map { stop -> NearbyStop.near(stop, fix.latitude, fix.longitude, fix.accuracyMeters) }
                        ?.sortedBy { it.distanceMeters ?: Int.MAX_VALUE }
                applyNearbyStops(nearby ?: listedStopsStillNear(fix))
            }
    }

    /**
     * What to show when the search fails: the stops already listed within the search radius of [fix],
     * seen from there. Further away they are not nearby any more.
     */
    private fun listedStopsStillNear(fix: LocationResult.Fix): List<NearbyStop> =
        _uiState.value.nearbyStops
            .map { NearbyStop.near(it.stop, fix.latitude, fix.longitude, fix.accuracyMeters) }
            .filter { (it.distanceMeters ?: 0) <= NEARBY_RADIUS_KM * METERS_PER_KM }
            .sortedBy { it.distanceMeters ?: Int.MAX_VALUE }

    private fun applyNearbyStops(nearby: List<NearbyStop>) {
        nearby.firstOrNull()?.takeIf { (it.distanceMeters ?: Int.MAX_VALUE) <= STOP_VISIT_METERS }?.let { closest ->
            stopVisit = StopVisit(closest.stop.id, closest.stop.name, clock.now().toEpochMilliseconds())
        }
        val state = _uiState.value
        val keepPinned = state.isStopPinned && nearby.any { it.stop.id == state.selectedStopId }
        val selected = if (keepPinned) nearby.first { it.stop.id == state.selectedStopId } else nearby.firstOrNull()
        _uiState.update { it.copy(nearbyStops = nearby, isStopPinned = keepPinned, isSearchingNearby = false) }
        updateDirections()
        if (selected == null) {
            _uiState.update { it.copy(selectedStopId = null, favorites = emptyList()) }
            refreshDepartures()
        } else {
            showStop(selected.stop)
        }
    }

    /** Makes [stop] the one on-spot board stop, fetching its departures if it is a change. */
    private fun showStop(stop: StopPlace) {
        if (_uiState.value.selectedStopId == stop.id) return
        _uiState.update { it.copy(selectedStopId = stop.id, favorites = listOf(stop)) }
        refreshDepartures()
    }
}

/**
 * Joins the job [current] returns, following on to any newer job that supersedes it meanwhile: a
 * settings change can start a fresh refresh that cancels the one being waited on.
 */
private suspend fun awaitLatest(current: () -> Job?) {
    var job = current()
    while (job != null) {
        job.join()
        val next = current()
        if (next === job) return
        job = next
    }
}

/**
 * Sets the board's freshness from each stop's cache fetch time (null for a live stop). The board
 * is only as fresh as its stalest stop, and reports when the data was actually fetched, not when
 * we last tried.
 */
private fun StopBoardViewModel.UiState.withFreshness(
    stopFetchedAt: Map<String, Long?>,
    nowMillis: Long,
    clockFormatter: ClockFormatter,
): StopBoardViewModel.UiState {
    val oldestCacheFetch = stopFetchedAt.values.filterNotNull().minOrNull()
    return copy(
        lastUpdated = clockFormatter.timeWithSeconds(oldestCacheFetch ?: nowMillis),
        staleSinceMillis = oldestCacheFetch,
        staleAgeMinutes = oldestCacheFetch?.let { since -> ((nowMillis - since) / MILLIS_PER_MINUTE).toInt() },
    )
}

private const val MILLIS_PER_MINUTE = 60_000L

/** Collapses consecutive departures of the same line to the same destination into one row. */
private fun groupDepartures(
    departures: List<Departure>,
    showCancelled: Boolean,
): List<DepartureGroup> {
    val filtered = if (showCancelled) departures else departures.filter { !it.isCancelled }
    val result = mutableListOf<DepartureGroup>()
    if (filtered.isNotEmpty()) {
        var currentList = mutableListOf(filtered[0])
        for (i in 1 until filtered.size) {
            val dep = filtered[i]
            val prev = filtered[i - 1]
            if (dep.line == prev.line && dep.destination == prev.destination) {
                currentList.add(dep)
            } else {
                result.add(DepartureGroup(currentList))
                currentList = mutableListOf(dep)
            }
        }
        result.add(DepartureGroup(currentList))
    }
    return result
}

/** A board change made at once, without asking, that [StopBoardViewModel.undo] reverses. [serial] tells repeats apart. */
sealed interface BoardUndo {
    val serial: Long

    /** A ride ended, by "I got off" or by the app; Undo takes it up again. */
    data class RideEnded(
        override val serial: Long,
        val ride: Ride,
    ) : BoardUndo

    /** [line] was filtered out of the departures. */
    data class LineHidden(
        val line: String,
        override val serial: Long,
    ) : BoardUndo

    /** The one-off destination [place], searched for at [tripTime], was saved to the destinations. */
    data class DestinationSaved(
        val place: StopPlace,
        val tripTime: TripTime,
        override val serial: Long,
    ) : BoardUndo
}

/** The stop the user was last at, and when; see [StopBoardViewModel]'s ride question. */
private data class StopVisit(
    val stopId: String,
    val name: String,
    val atMillis: Long,
)
