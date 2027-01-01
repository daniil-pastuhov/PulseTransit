package com.example.pulsetransit.ui.viewmodel

import androidx.lifecycle.viewModelScope
import com.example.pulsetransit.data.journey.JourneyFixtures
import com.example.pulsetransit.data.journey.JourneyHandoff
import com.example.pulsetransit.data.journey.JourneyOpenRequests
import com.example.pulsetransit.data.journey.JourneyStoreImpl
import com.example.pulsetransit.data.journey.JourneyTrackingMode
import com.example.pulsetransit.platform.JourneyLauncher
import com.example.pulsetransit.platform.JourneyPermissions
import com.example.pulsetransit.platform.PermissionState
import com.example.pulsetransit.platform.PermissionState.DENIED
import com.example.pulsetransit.platform.PermissionState.GRANTED
import com.example.pulsetransit.platform.PermissionState.NOT_ASKED
import com.example.pulsetransit.platform.WatchAvailability
import com.example.pulsetransit.platform.WatchLink
import com.russhwolf.settings.MapSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant

/** Every path from the "Notify me" button to a followed journey, by permission state. */
@OptIn(ExperimentalCoroutinesApi::class)
class JourneyAlertsViewModelTest {
    private class FakePermissions(
        var notifications: PermissionState = NOT_ASKED,
        var location: PermissionState = NOT_ASKED,
        override val isSupported: Boolean = true,
    ) : JourneyPermissions {
        val asked = mutableListOf<Pair<Boolean, Boolean>>()

        override fun notificationState() = notifications

        override fun locationState() = location

        override fun markAsked(
            notifications: Boolean,
            location: Boolean,
        ) {
            asked += notifications to location
        }
    }

    private class FakeLauncher : JourneyLauncher {
        var starts = 0
        var stops = 0

        override fun start() {
            starts++
        }

        override fun stop() {
            stops++
        }
    }

    private class FakeWatch : WatchLink {
        override val availability = MutableStateFlow(WatchAvailability.NONE)
        override val incoming = emptyFlow<Map<String, Any?>>()
        override val storeAvailable = true
        var storeOpened = 0

        override fun openApp() = Unit

        override suspend fun send(message: Map<String, Any>) = false

        override fun openStore() {
            storeOpened++
        }
    }

    private val dispatcher = StandardTestDispatcher()
    private val watch = FakeWatch()
    private val store = JourneyStoreImpl(MapSettings())
    private val launcher = FakeLauncher()
    private val openRequests = JourneyOpenRequests()
    private val handoff = JourneyHandoff()
    private var nowMillis = JourneyFixtures.T0
    private val trip = JourneyFixtures.trip

    /** Another route: the same legs on other service journeys, so another journey. */
    private val otherTrip = trip.copy(legs = trip.legs.map { it.copy(serviceJourneyId = it.serviceJourneyId?.plus(":later")) })
    private val clock =
        object : Clock {
            override fun now() = Instant.fromEpochMilliseconds(nowMillis)
        }

    @BeforeTest
    fun setUp() = Dispatchers.setMain(dispatcher)

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private fun vmTest(
        permissions: FakePermissions,
        body: suspend TestScope.(JourneyAlertsViewModel) -> Unit,
    ) = runTest(dispatcher) {
        val vm = JourneyAlertsViewModel(store, permissions, launcher, openRequests, handoff, watch, clock)
        runCurrent()
        try {
            body(vm)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    private val followedMode get() = store.active.value?.mode

    @Test
    fun `without journey alerts on the platform there is no button`() =
        vmTest(FakePermissions(GRANTED, GRANTED, isSupported = false)) { vm ->
            assertFalse(vm.uiState.value.available)
            vm.onNotifyClick(trip)
            assertNull(store.active.value)
        }

    @Test
    fun `the second tap of a double tap does not stop the journey it just started`() =
        vmTest(FakePermissions(GRANTED, GRANTED)) { vm ->
            store.setPreferredMode(JourneyTrackingMode.TIME_ONLY)
            vm.onNotifyClick(trip)
            nowMillis += 300
            vm.onStopClick()
            assertEquals(JourneyTrackingMode.TIME_ONLY, followedMode)
            assertEquals(0, launcher.stops)
            nowMillis += 700
            vm.onStopClick()
            assertNull(store.active.value, "a tap a second later is meant")
        }

    @Test
    fun `with notifications denied there is no button`() =
        vmTest(FakePermissions(DENIED, GRANTED)) { vm ->
            assertFalse(vm.uiState.value.available)
            assertTrue(vm.uiState.value.notificationsDenied, "so the details can say how to turn them on")
            vm.onNotifyClick(trip)
            assertNull(store.active.value)
            assertNull(vm.uiState.value.rationaleFor)
        }

    @Test
    fun `never asked shows the rationale first`() =
        vmTest(FakePermissions(NOT_ASKED, NOT_ASKED)) { vm ->
            assertTrue(vm.uiState.value.available)
            assertFalse(vm.uiState.value.notificationsDenied)
            vm.onNotifyClick(trip)

            assertEquals(trip, vm.uiState.value.rationaleFor)
            assertNull(store.active.value)
        }

    @Test
    fun `time-only asks for notifications alone`() =
        vmTest(FakePermissions(NOT_ASKED, NOT_ASKED)) { vm ->
            vm.onNotifyClick(trip)
            vm.onRationaleChoice(JourneyTrackingMode.TIME_ONLY)

            assertEquals(
                JourneyAlertsViewModel.PermissionRequest(JourneyTrackingMode.TIME_ONLY, notifications = true, location = false),
                vm.uiState.value.permissionRequest,
            )
            assertNull(vm.uiState.value.rationaleFor)

            vm.onPermissionsResult(notificationsGranted = true, locationGranted = false)
            assertEquals(JourneyTrackingMode.TIME_ONLY, followedMode)
            assertEquals(1, launcher.starts)
            assertNull(vm.uiState.value.permissionRequest)
        }

    @Test
    fun `noticing a missed ride asks for both and follows with location`() =
        vmTest(FakePermissions(NOT_ASKED, NOT_ASKED)) { vm ->
            vm.onNotifyClick(trip)
            vm.onRationaleChoice(JourneyTrackingMode.LOCATION)
            assertEquals(
                JourneyAlertsViewModel.PermissionRequest(JourneyTrackingMode.LOCATION, notifications = true, location = true),
                vm.uiState.value.permissionRequest,
            )

            vm.onPermissionsResult(notificationsGranted = true, locationGranted = true)
            assertEquals(JourneyTrackingMode.LOCATION, followedMode)
            assertEquals(JourneyTrackingMode.LOCATION, store.preferredMode())
        }

    @Test
    fun `location refused at the prompt falls back to time-only`() =
        vmTest(FakePermissions(NOT_ASKED, NOT_ASKED)) { vm ->
            vm.onNotifyClick(trip)
            vm.onRationaleChoice(JourneyTrackingMode.LOCATION)
            vm.onPermissionsResult(notificationsGranted = true, locationGranted = false)

            assertEquals(JourneyTrackingMode.TIME_ONLY, followedMode)
            assertTrue(vm.uiState.value.followingWithoutLocation)
        }

    @Test
    fun `a journey that wanted the location but has none says so until it ends`() =
        vmTest(FakePermissions(GRANTED, DENIED)) { vm ->
            store.setPreferredMode(JourneyTrackingMode.LOCATION)
            vm.onNotifyClick(trip)
            assertTrue(vm.uiState.value.followingWithoutLocation)

            nowMillis += 1_000
            vm.onStopClick()
            runCurrent()

            assertFalse(vm.uiState.value.followingWithoutLocation)
        }

    @Test
    fun `a journey that replaces a fallen-back one starts without the note`() {
        val permissions = FakePermissions(GRANTED, DENIED)
        vmTest(permissions) { vm ->
            store.setPreferredMode(JourneyTrackingMode.LOCATION)
            vm.onNotifyClick(trip)
            assertTrue(vm.uiState.value.followingWithoutLocation)

            permissions.location = GRANTED
            vm.onNotifyClick(otherTrip)
            runCurrent()

            assertEquals(JourneyTrackingMode.LOCATION, followedMode)
            assertFalse(vm.uiState.value.followingWithoutLocation)
        }
    }

    @Test
    fun `a fallen-back journey that ends by itself takes its note with it`() =
        vmTest(FakePermissions(GRANTED, DENIED)) { vm ->
            store.setPreferredMode(JourneyTrackingMode.LOCATION)
            vm.onNotifyClick(trip)
            runCurrent()
            assertTrue(vm.uiState.value.followingWithoutLocation)

            store.finish(endedAtMillis = 0)
            runCurrent()

            assertNull(vm.uiState.value.activeJourney)
            assertFalse(vm.uiState.value.followingWithoutLocation)
        }

    @Test
    fun `notifications denied since the screen opened are noticed on the tap`() {
        val permissions = FakePermissions(GRANTED, GRANTED)
        vmTest(permissions) { vm ->
            assertTrue(vm.uiState.value.available)
            permissions.notifications = DENIED

            vm.onNotifyClick(trip)

            assertNull(store.active.value)
            assertFalse(vm.uiState.value.available)
            assertTrue(vm.uiState.value.notificationsDenied)
        }
    }

    @Test
    fun `live times chosen with location denied is not a fallback`() =
        vmTest(FakePermissions(GRANTED, DENIED)) { vm ->
            store.setPreferredMode(JourneyTrackingMode.TIME_ONLY)
            vm.onNotifyClick(trip)

            assertEquals(JourneyTrackingMode.TIME_ONLY, followedMode)
            assertFalse(vm.uiState.value.followingWithoutLocation)
        }

    @Test
    fun `notifications refused at the prompt start nothing and hide the button`() =
        vmTest(FakePermissions(NOT_ASKED, NOT_ASKED)) { vm ->
            vm.onNotifyClick(trip)
            vm.onRationaleChoice(JourneyTrackingMode.TIME_ONLY)
            vm.onPermissionsResult(notificationsGranted = false, locationGranted = false)
            assertNull(store.active.value)
            assertEquals(0, launcher.starts)
        }

    @Test
    fun `the prompts are recorded so denied is told from never asked`() {
        val permissions = FakePermissions(NOT_ASKED, NOT_ASKED)
        vmTest(permissions) { vm ->
            vm.onNotifyClick(trip)
            vm.onRationaleChoice(JourneyTrackingMode.LOCATION)
            permissions.notifications = DENIED
            permissions.location = DENIED
            vm.onPermissionsResult(notificationsGranted = false, locationGranted = false)

            assertEquals(listOf(true to true), permissions.asked)
            assertFalse(vm.uiState.value.available)
        }
    }

    @Test
    fun `location denied before follows by time without asking again`() =
        vmTest(FakePermissions(GRANTED, DENIED)) { vm ->
            vm.onNotifyClick(trip)

            assertNull(vm.uiState.value.rationaleFor)
            assertEquals(JourneyTrackingMode.TIME_ONLY, followedMode)
            assertFalse(vm.uiState.value.followingWithoutLocation, "no mode was chosen, so nothing fell back")
        }

    @Test
    fun `granted before with a mode chosen starts straight away`() =
        vmTest(FakePermissions(GRANTED, GRANTED)) { vm ->
            store.setPreferredMode(JourneyTrackingMode.LOCATION)
            vm.onNotifyClick(trip)

            assertNull(vm.uiState.value.rationaleFor)
            assertEquals(JourneyTrackingMode.LOCATION, followedMode)
        }

    @Test
    fun `live times chosen before start straight away though location was never asked`() =
        vmTest(FakePermissions(GRANTED, NOT_ASKED)) { vm ->
            store.setPreferredMode(JourneyTrackingMode.TIME_ONLY)
            vm.onNotifyClick(trip)

            assertNull(vm.uiState.value.rationaleFor)
            assertEquals(JourneyTrackingMode.TIME_ONLY, followedMode)
        }

    @Test
    fun `location chosen in settings but never asked shows the rationale`() =
        vmTest(FakePermissions(GRANTED, NOT_ASKED)) { vm ->
            store.setPreferredMode(JourneyTrackingMode.LOCATION)
            vm.onNotifyClick(trip)

            assertEquals(trip, vm.uiState.value.rationaleFor)
        }

    @Test
    fun `granted before but no mode chosen asks which without prompts`() =
        vmTest(FakePermissions(GRANTED, GRANTED)) { vm ->
            vm.onNotifyClick(trip)
            assertEquals(trip, vm.uiState.value.rationaleFor)

            vm.onRationaleChoice(JourneyTrackingMode.LOCATION)
            assertNull(vm.uiState.value.permissionRequest)
            assertEquals(JourneyTrackingMode.LOCATION, followedMode)
        }

    @Test
    fun `the rationale closing after a choice does not cancel its prompts`() =
        vmTest(FakePermissions(NOT_ASKED, NOT_ASKED)) { vm ->
            vm.onNotifyClick(trip)
            vm.onRationaleChoice(JourneyTrackingMode.LOCATION)
            // As SwiftUI reports the sheet going away once the choice has closed it.
            vm.onRationaleDismiss()
            vm.onPermissionsResult(notificationsGranted = true, locationGranted = true)

            assertEquals(JourneyTrackingMode.LOCATION, followedMode)
        }

    @Test
    fun `dismissing the rationale starts nothing`() =
        vmTest(FakePermissions(NOT_ASKED, NOT_ASKED)) { vm ->
            vm.onNotifyClick(trip)
            vm.onRationaleDismiss()
            vm.onRationaleChoice(JourneyTrackingMode.TIME_ONLY)

            assertNull(vm.uiState.value.rationaleFor)
            assertNull(store.active.value)
        }

    @Test
    fun `the followed journey is shown and can be stopped`() =
        vmTest(FakePermissions(GRANTED, DENIED)) { vm ->
            vm.onNotifyClick(trip)
            runCurrent()
            assertTrue(vm.uiState.value.isFollowing(trip))
            assertEquals(
                trip,
                vm.uiState.value.activeJourney
                    ?.trip,
            )

            nowMillis += 1_000
            vm.onStopClick()
            runCurrent()
            assertFalse(vm.uiState.value.isFollowing(trip))
            assertEquals(1, launcher.stops)
            assertEquals(JourneyFixtures.T0 + 1_000, store.history().single().endedAtMillis)
        }

    @Test
    fun `a journey saved before is there when the screen opens`() {
        store.start(JourneyFixtures.journey())
        vmTest(FakePermissions(GRANTED, GRANTED)) { vm ->
            assertTrue(vm.uiState.value.isFollowing(trip))
        }
    }

    @Test
    fun `permissions changed in system settings are picked up`() {
        val permissions = FakePermissions(GRANTED, GRANTED)
        vmTest(permissions) { vm ->
            permissions.notifications = DENIED
            vm.refreshPermissions()
            assertFalse(vm.uiState.value.available)

            permissions.notifications = GRANTED
            vm.refreshPermissions()
            assertTrue(vm.uiState.value.available)
        }
    }

    /** The journey as another device followed it: by location, some alerts already shown. */
    private val handedOver = JourneyFixtures.journey(JourneyTrackingMode.LOCATION, fired = setOf("walk-0", "depart-1"))

    private fun TestScope.handOver() {
        assertTrue(handoff.receive(JourneyHandoff.encode(handedOver)))
        runCurrent()
        assertNull(handoff.incoming.value, "taken by the board")
    }

    @Test
    fun `a journey handed over is followed from where it was and opens`() =
        vmTest(FakePermissions(GRANTED, GRANTED)) { vm ->
            handOver()

            assertEquals(handedOver, store.active.value)
            assertEquals(1, launcher.starts)
            assertTrue(vm.uiState.value.openJourneyRequested)
            assertNull(vm.uiState.value.permissionRequest)
        }

    @Test
    fun `a journey handed over asks for what this device never asked and then follows`() =
        vmTest(FakePermissions(NOT_ASKED, NOT_ASKED)) { vm ->
            handOver()

            assertNull(store.active.value)
            assertNull(vm.uiState.value.rationaleFor, "the mode was chosen on the other device")
            assertEquals(
                JourneyAlertsViewModel.PermissionRequest(JourneyTrackingMode.LOCATION, notifications = true, location = true),
                vm.uiState.value.permissionRequest,
            )

            vm.onPermissionsResult(notificationsGranted = true, locationGranted = false)
            runCurrent()
            assertEquals(handedOver.copy(mode = JourneyTrackingMode.TIME_ONLY), store.active.value)
            assertTrue(vm.uiState.value.followingWithoutLocation)
            assertTrue(vm.uiState.value.openJourneyRequested)
            assertEquals(1, launcher.starts)
        }

    @Test
    fun `a journey handed over follows times only where location is denied`() =
        vmTest(FakePermissions(GRANTED, DENIED)) { vm ->
            handOver()

            assertEquals(JourneyTrackingMode.TIME_ONLY, followedMode)
            assertTrue(vm.uiState.value.followingWithoutLocation)
        }

    @Test
    fun `a journey handed over is not followed where notifications are denied`() =
        vmTest(FakePermissions(DENIED, GRANTED)) { vm ->
            handOver()

            assertNull(store.active.value)
            assertNull(vm.uiState.value.permissionRequest)
            assertEquals(0, launcher.starts)
        }

    @Test
    fun `a journey handed over is not followed when its prompt is refused`() =
        vmTest(FakePermissions(NOT_ASKED, GRANTED)) { vm ->
            handOver()
            vm.onPermissionsResult(notificationsGranted = false, locationGranted = true)
            runCurrent()

            assertNull(store.active.value)
            assertFalse(vm.uiState.value.openJourneyRequested)
        }

    @Test
    fun `a journey handed over after it arrived is dropped`() =
        vmTest(FakePermissions(GRANTED, GRANTED)) { vm ->
            nowMillis = JourneyFixtures.at(32)
            handOver()

            assertNull(store.active.value)
            assertFalse(vm.uiState.value.openJourneyRequested)
        }

    @Test
    fun `a journey handed over that is already followed here only opens`() =
        vmTest(FakePermissions(GRANTED, GRANTED)) { vm ->
            val here = handedOver.copy(firedAlertIds = handedOver.firedAlertIds + "next-stop-1")
            store.start(here)
            handOver()

            assertEquals(here, store.active.value)
            assertEquals(0, launcher.starts)
            assertTrue(vm.uiState.value.openJourneyRequested)
        }

    @Test
    fun `show journey from a notification opens the details once`() =
        vmTest(FakePermissions(GRANTED, GRANTED)) { vm ->
            openRequests.request()
            runCurrent()
            assertTrue(vm.uiState.value.openJourneyRequested)

            vm.onJourneyOpened()
            runCurrent()
            assertFalse(vm.uiState.value.openJourneyRequested)
        }

    @Test
    fun `a watch without the watch app is offered it until it is installed`() =
        vmTest(FakePermissions(GRANTED, GRANTED)) { vm ->
            assertFalse(vm.uiState.value.watchAppOffered)

            watch.availability.value = WatchAvailability.APP_MISSING
            runCurrent()
            assertTrue(vm.uiState.value.watchAppOffered)
            assertTrue(vm.uiState.value.watchStoreAvailable)

            vm.onGetWatchApp()
            assertEquals(1, watch.storeOpened)
            // Back from the store without installing: still offered.
            assertTrue(vm.uiState.value.watchAppOffered)

            watch.availability.value = WatchAvailability.READY
            runCurrent()
            assertFalse(vm.uiState.value.watchAppOffered)
        }

    @Test
    fun `an offer turned down is not made again`() =
        vmTest(FakePermissions(GRANTED, GRANTED)) { vm ->
            watch.availability.value = WatchAvailability.APP_MISSING
            runCurrent()
            vm.onDismissWatchOffer()
            assertFalse(vm.uiState.value.watchAppOffered)

            // The watch reconnects, or the app starts again: the answer was kept.
            watch.availability.value = WatchAvailability.NONE
            runCurrent()
            watch.availability.value = WatchAvailability.APP_MISSING
            runCurrent()
            assertFalse(vm.uiState.value.watchAppOffered)
            assertTrue(store.watchOfferDismissed())
        }
}
