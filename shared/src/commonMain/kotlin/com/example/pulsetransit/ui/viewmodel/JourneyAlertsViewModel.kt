package com.example.pulsetransit.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.pulsetransit.data.TripInfo
import com.example.pulsetransit.data.journey.JourneyAlertPlanner
import com.example.pulsetransit.data.journey.JourneyHandoff
import com.example.pulsetransit.data.journey.JourneyOpenRequests
import com.example.pulsetransit.data.journey.JourneyStore
import com.example.pulsetransit.data.journey.JourneyTrackingMode
import com.example.pulsetransit.data.journey.TrackedJourney
import com.example.pulsetransit.data.tripKey
import com.example.pulsetransit.platform.JourneyLauncher
import com.example.pulsetransit.platform.JourneyPermissions
import com.example.pulsetransit.platform.PermissionState
import com.example.pulsetransit.platform.WatchAvailability
import com.example.pulsetransit.platform.WatchLink
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock

/**
 * The "Notify me about this journey" button of a route's details, and the journey being followed.
 *
 * On a tap:
 * - Notifications denied: there is no button.
 * - A permission never asked, or no mode chosen yet: the rationale, where the user picks alerts from
 *   live times only, or also noticing a missed ride with the location. The screen then shows the
 *   system prompts the choice needs ([UiState.permissionRequest]) and reports back.
 * - Location denied: time-only alerts.
 * - Otherwise: the mode chosen last time.
 *
 * With a watch connected that lacks the watch app ([watchLink]), a followed journey also offers
 * the app, until it is installed or the offer is turned down.
 *
 * A journey handed over from another of the user's devices ([handoff]) is followed here as it was
 * there, see [onHandoff].
 */
@Suppress("LongParameterList") // the constructor is the DI seam
class JourneyAlertsViewModel(
    private val store: JourneyStore,
    private val permissions: JourneyPermissions,
    private val launcher: JourneyLauncher,
    private val openRequests: JourneyOpenRequests,
    private val handoff: JourneyHandoff = JourneyHandoff(),
    private val watchLink: WatchLink? = null,
    private val clock: Clock = Clock.System,
) : ViewModel() {
    /** System prompts to show: [notifications] and/or [location]. The screen answers with [onPermissionsResult]. */
    data class PermissionRequest(
        val mode: JourneyTrackingMode,
        val notifications: Boolean,
        val location: Boolean,
    )

    data class UiState(
        /** Whether the button is shown at all. */
        val available: Boolean = false,
        val activeJourney: TrackedJourney? = null,
        /** The route the rationale is open for; null when it is closed. */
        val rationaleFor: TripInfo? = null,
        val permissionRequest: PermissionRequest? = null,
        /** The app was opened by a tap on an alert: open the followed journey's details. */
        val openJourneyRequested: Boolean = false,
        /**
         * Notifications are denied in the system settings, so alerts cannot be offered; the
         * details say so, with the way to turn them on, instead of hiding the button silently.
         */
        val notificationsDenied: Boolean = false,
        /**
         * The followed journey wanted the location (to notice a missed ride) but location is
         * denied, so it follows live times only. Cleared when the journey ends.
         */
        val followingWithoutLocation: Boolean = false,
        /**
         * A watch is connected without the watch app, and the offer of it was not turned down:
         * the followed journey's details offer it.
         */
        val watchAppOffered: Boolean = false,
        /** The offer can open the app's store page; without one it only says where to find it. */
        val watchStoreAvailable: Boolean = false,
    ) {
        fun isFollowing(trip: TripInfo): Boolean = activeJourney?.id == journeyId(trip)
    }

    private val _uiState = MutableStateFlow(UiState())
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private var pendingTrip: TripInfo? = null

    /** A journey from another device, waiting for the system prompts it needs here. */
    private var pendingHandoff: TrackedJourney? = null

    init {
        refreshPermissions()
        viewModelScope.launch {
            store.active.collect { journey ->
                // A journey that ends by itself (arrived, expired) takes its fallback note with it.
                _uiState.update {
                    it.copy(activeJourney = journey, followingWithoutLocation = journey != null && it.followingWithoutLocation)
                }
            }
        }
        watchLink?.let { link ->
            _uiState.update { it.copy(watchStoreAvailable = link.storeAvailable) }
            viewModelScope.launch {
                link.availability.collect { availability ->
                    val offered = availability == WatchAvailability.APP_MISSING && !store.watchOfferDismissed()
                    _uiState.update { it.copy(watchAppOffered = offered) }
                }
            }
        }
        viewModelScope.launch {
            openRequests.pending.collect { pending -> _uiState.update { it.copy(openJourneyRequested = pending) } }
        }
        viewModelScope.launch {
            handoff.incoming.collect { journey ->
                if (journey != null) {
                    handoff.consume()
                    onHandoff(journey)
                }
            }
        }
    }

    /**
     * Another of the user's devices handed [journey] over: it is followed here from where it was
     * (the alerts already shown stay shown) and its details open. The mode was chosen there, so
     * there is no rationale; only the system prompts this device never showed are shown first
     * ([UiState.permissionRequest]). With notifications denied here nothing is followed, as
     * without the button, and with location denied it follows times only.
     */
    private fun onHandoff(journey: TrackedJourney) {
        val end = JourneyAlertPlanner.endMillis(journey)
        val over = end != null && clock.now().toEpochMilliseconds() >= end
        val notifications = permissions.notificationState()
        val location = permissions.locationState()
        when {
            !permissions.isSupported || over -> Unit
            // Already followed here: this device's copy is at least as far along.
            store.active.value?.id == journey.id -> openRequests.request()
            notifications == PermissionState.DENIED -> refreshPermissions()
            notifications == PermissionState.NOT_ASKED ||
                (journey.mode.usesLocation && location == PermissionState.NOT_ASKED) -> {
                pendingTrip = null
                pendingHandoff = journey
                _uiState.update {
                    it.copy(
                        rationaleFor = null,
                        permissionRequest =
                            PermissionRequest(
                                mode = journey.mode,
                                notifications = notifications != PermissionState.GRANTED,
                                location = journey.mode.usesLocation && location != PermissionState.GRANTED,
                            ),
                    )
                }
            }
            else -> continueHere(journey, locationGranted = location == PermissionState.GRANTED)
        }
    }

    private fun continueHere(
        journey: TrackedJourney,
        locationGranted: Boolean,
    ) {
        val mode = if (journey.mode.usesLocation && !locationGranted) JourneyTrackingMode.TIME_ONLY else journey.mode
        follow(journey.copy(mode = mode), fellBack = mode != journey.mode)
        openRequests.request()
    }

    /** The board has opened the details asked for by [UiState.openJourneyRequested]. */
    fun onJourneyOpened() = openRequests.consume()

    /** Re-reads the permissions, which may have changed in system settings; call when a screen shows. */
    fun refreshPermissions() {
        val denied = permissions.isSupported && permissions.notificationState() == PermissionState.DENIED
        _uiState.update { it.copy(available = permissions.isSupported && !denied, notificationsDenied = denied) }
    }

    fun onNotifyClick(trip: TripInfo) {
        if (!permissions.isSupported) return
        val notifications = permissions.notificationState()
        val location = permissions.locationState()
        val preferred = store.preferredMode()
        when {
            notifications == PermissionState.DENIED -> refreshPermissions()
            notifications == PermissionState.GRANTED && location == PermissionState.DENIED ->
                start(trip, JourneyTrackingMode.TIME_ONLY, fellBack = preferred?.usesLocation == true)
            // A mode chosen before (in the rationale or Settings) is used without asking again,
            // unless it needs the location and that was never asked.
            notifications == PermissionState.NOT_ASKED ||
                preferred == null ||
                (preferred.usesLocation && location == PermissionState.NOT_ASKED) -> {
                pendingTrip = trip
                _uiState.update { it.copy(rationaleFor = trip) }
            }
            else -> start(trip, preferred)
        }
    }

    /** The user picked [mode] in the rationale. */
    fun onRationaleChoice(mode: JourneyTrackingMode) {
        val trip = pendingTrip ?: return
        store.setPreferredMode(mode)
        val request =
            PermissionRequest(
                mode = mode,
                notifications = permissions.notificationState() != PermissionState.GRANTED,
                location = mode.usesLocation && permissions.locationState() != PermissionState.GRANTED,
            )
        _uiState.update { it.copy(rationaleFor = null) }
        if (request.notifications || request.location) {
            _uiState.update { it.copy(permissionRequest = request) }
        } else {
            pendingTrip = null
            start(trip, mode)
        }
    }

    /**
     * The rationale was closed without a choice. Ignored once it is already closed: SwiftUI reports
     * a sheet's dismissal after a choice too, which must not cancel the prompts the choice started.
     */
    fun onRationaleDismiss() {
        if (_uiState.value.rationaleFor == null) return
        pendingTrip = null
        _uiState.update { it.copy(rationaleFor = null) }
    }

    /**
     * The system prompts of [UiState.permissionRequest] were answered. Without notifications nothing
     * starts and the button goes away; without location the journey follows times only.
     */
    fun onPermissionsResult(
        notificationsGranted: Boolean,
        locationGranted: Boolean,
    ) {
        val request = _uiState.value.permissionRequest ?: return
        val trip = pendingTrip
        val handedOver = pendingHandoff
        pendingTrip = null
        pendingHandoff = null
        permissions.markAsked(notifications = request.notifications, location = request.location)
        _uiState.update { it.copy(permissionRequest = null) }
        refreshPermissions()
        if (!notificationsGranted) return
        if (handedOver != null) continueHere(handedOver, locationGranted)
        if (trip == null) return
        val mode = if (request.mode.usesLocation && !locationGranted) JourneyTrackingMode.TIME_ONLY else request.mode
        start(trip, mode, fellBack = mode != request.mode)
    }

    /** "Get the watch app" in the offer. It stays until the app is there, as the store may be left without installing. */
    fun onGetWatchApp() {
        watchLink?.openStore()
    }

    /** "Not now" in the offer: it is not made again. Settings still says the app is missing. */
    fun onDismissWatchOffer() {
        store.dismissWatchOffer()
        _uiState.update { it.copy(watchAppOffered = false) }
    }

    /**
     * "Stop following" takes the place of "Notify me" as the journey starts, so the second tap of a
     * double tap lands on it: ignored for a moment, or following would end unnoticed.
     */
    fun onStopClick() {
        val now = clock.now().toEpochMilliseconds()
        val startedAt = store.active.value?.startedAtMillis
        if (startedAt != null && now - startedAt in 0 until DOUBLE_TAP_MILLIS) return
        _uiState.update { it.copy(followingWithoutLocation = false) }
        store.finish(now)
        launcher.stop()
    }

    /**
     * Follows [trip] in [mode], replacing any journey followed before. [fellBack] when [mode] is
     * time-only because the location the user wanted is denied; set for every start, so a note
     * about one journey never carries over to the next.
     */
    private fun start(
        trip: TripInfo,
        mode: JourneyTrackingMode,
        fellBack: Boolean = false,
    ) {
        follow(
            TrackedJourney(
                id = journeyId(trip),
                trip = trip,
                mode = mode,
                startedAtMillis = clock.now().toEpochMilliseconds(),
            ),
            fellBack,
        )
    }

    private fun follow(
        journey: TrackedJourney,
        fellBack: Boolean,
    ) {
        _uiState.update { it.copy(followingWithoutLocation = fellBack) }
        store.start(journey)
        launcher.start()
    }

    companion object {
        private const val DOUBLE_TAP_MILLIS = 1000L

        /** A journey is the trips it rides, so the same route found again is the same journey. */
        fun journeyId(trip: TripInfo): String = tripKey(trip)
    }
}
