package com.example.pulsetransit.data

import com.example.pulsetransit.data.pace.WalkingPaceRecord
import com.example.pulsetransit.data.pace.WalkingPaceSample
import com.russhwolf.settings.MapSettings
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The parts of the settings store that are more than a plain key lookup. */
class SettingsRepositoryImplTest {
    private val store = MapSettings()
    private val repo = SettingsRepositoryImpl(store)

    @Test
    fun `the device location is kept apart from the backed-up settings and rounded`() {
        val deviceState = MapSettings()
        val withDevice = SettingsRepositoryImpl(store, deviceState)

        withDevice.setDeviceLocation(59.9111234567, 10.7522987654)

        assertEquals(59.9111 to 10.7523, withDevice.getDeviceLocation())
        assertTrue(store.keys.isEmpty(), "nothing in the backed-up store")
        assertEquals(59.9111 to 10.7523, SettingsRepositoryImpl(MapSettings(), deviceState).getDeviceLocation())
    }

    @Test
    fun `the walking pace is kept with the device state and never in the backed-up settings`() {
        val deviceState = MapSettings()
        val record = WalkingPaceRecord(listOf(WalkingPaceSample(1.42, 150, 20_000)), boutCount = 3)

        SettingsRepositoryImpl(store, deviceState).setWalkingPace(record)

        assertTrue(store.keys.isEmpty(), "nothing in the backed-up store")
        assertEquals(record, SettingsRepositoryImpl(MapSettings(), deviceState).getWalkingPace())
        SettingsRepositoryImpl(store, deviceState).setWalkingPace(WalkingPaceRecord())
        assertTrue(deviceState.keys.isEmpty(), "forgetting removes it")
    }

    @Test
    fun `without a device store the walking pace lasts only while the app runs`() {
        val record = WalkingPaceRecord(listOf(WalkingPaceSample(1.42, 150, 20_000)), boutCount = 1)

        repo.setWalkingPace(record)

        assertEquals(record, repo.getWalkingPace())
        assertTrue(store.keys.isEmpty())
        assertEquals(WalkingPaceRecord(), SettingsRepositoryImpl(store).getWalkingPace())
    }

    @Test
    fun `the map action is the last one chosen and shows on the map until then`() {
        assertEquals(MapAction.SHOW_ON_MAP, repo.getMapAction())

        repo.setMapAction(MapAction.NAVIGATE)

        assertEquals(MapAction.NAVIGATE, SettingsRepositoryImpl(store).getMapAction())
        store.putString(SettingsRepositoryImpl.Keys.MAP_ACTION, "TELEPORT")
        assertEquals(MapAction.SHOW_ON_MAP, repo.getMapAction())
    }

    @Test
    fun `a walking pace it cannot read is empty`() {
        val deviceState = MapSettings()
        deviceState.putString(SettingsRepositoryImpl.Keys.WALKING_PACE, "not json")

        assertEquals(WalkingPaceRecord(), SettingsRepositoryImpl(store, deviceState).getWalkingPace())
    }

    @Test
    fun `without a device store the location is not kept at all`() {
        repo.setDeviceLocation(59.91, 10.75)

        assertNull(repo.getDeviceLocation())
        assertTrue(store.keys.isEmpty())
    }

    @Test
    fun `leaving on-spot mode forgets where the device was`() {
        val withDevice = SettingsRepositoryImpl(store, MapSettings())
        withDevice.setAppMode(AppMode.ON_SPOT)
        withDevice.setDeviceLocation(59.91, 10.75)

        withDevice.setAppMode(AppMode.BOARD)

        assertNull(withDevice.getDeviceLocation())
    }

    @Test
    fun `filtered lines round-trip and reach the flow`() {
        repo.addFilteredLine("L1")
        repo.addFilteredLine("31")
        repo.removeFilteredLine("L1")

        assertEquals(setOf("31"), repo.getFilteredLines())
        assertEquals(setOf("31"), SettingsRepositoryImpl(store).getFilteredLines())
    }

    @Test
    fun `selected quays distinguish unset from an explicit choice`() {
        val stop = "NSR:StopPlace:1"
        assertNull(repo.getSelectedQuays(stop), message = "nothing chosen means all quays")

        repo.setSelectedQuays(stop, setOf("NSR:Quay:1", "NSR:Quay:2"))
        assertEquals(setOf("NSR:Quay:1", "NSR:Quay:2"), repo.getSelectedQuays(stop))

        repo.setSelectedQuays(stop, null)
        assertNull(repo.getSelectedQuays(stop))
    }

    @Test
    fun `a corrupt stored set reads as unset rather than throwing`() {
        store.putString(SettingsRepositoryImpl.Keys.FILTERED_LINES, "not json")

        assertEquals(emptySet<String>(), repo.getFilteredLines())
    }

    @Test
    fun `saved location is cleared when either coordinate is missing`() {
        repo.setSavedLocation(59.91, 10.75)
        assertEquals(59.91, repo.getSavedLatitude()!!, absoluteTolerance = 0.0)

        repo.setSavedLocation(59.91, null)
        assertNull(repo.getSavedLatitude())
        assertNull(repo.getSavedLongitude())
    }

    @Test
    fun `the dim level is off until chosen and an unknown stored one reads as off`() {
        assertEquals(DimLevel.OFF, repo.getDimLevel())

        repo.setDimLevel(DimLevel.HALF)
        assertEquals(DimLevel.HALF, SettingsRepositoryImpl(store).getDimLevel())

        store.putString("dim_level", "BRIGHT")
        assertEquals(DimLevel.OFF, repo.getDimLevel())
    }

    @Test
    fun `a fresh install has no mode until one is chosen`() {
        assertNull(repo.getAppMode())

        repo.setAppMode(AppMode.ON_SPOT)

        assertEquals(AppMode.ON_SPOT, SettingsRepositoryImpl(store).getAppMode())
    }

    @Test
    fun `the intro is not pending until set and the flag persists`() {
        assertEquals(false, repo.isIntroPending())
        repo.setIntroPending(true)
        assertTrue(SettingsRepositoryImpl(store).isIntroPending())
        repo.setIntroPending(false)
        assertEquals(false, SettingsRepositoryImpl(store).isIntroPending())
    }

    @Test
    fun `an install from before modes with stops set up is a board`() {
        repo.addDestinationStation(StopPlace(id = "NSR:StopPlace:1", name = "Oslo S"))

        assertEquals(AppMode.BOARD, SettingsRepositoryImpl(store).getAppMode())
    }

    @Test
    fun `favorite stops stop at the maximum`() {
        repeat(SettingsRepository.MAX_FAVORITE_STOPS + 1) { repo.addFavorite(StopPlace(id = "NSR:StopPlace:$it", name = "Stop $it")) }

        assertEquals(SettingsRepository.MAX_FAVORITE_STOPS, repo.getFavorites().size)
    }

    @Test
    fun `stops saved before the maximum are kept`() {
        val stops = List(SettingsRepository.MAX_FAVORITE_STOPS + 2) { StopPlace(id = "NSR:StopPlace:$it", name = "Stop $it") }
        store.putString("favorites", Json.encodeToString(stops))

        repo.addFavorite(StopPlace(id = "NSR:StopPlace:new", name = "New"))

        assertEquals(stops, repo.getFavorites())
    }

    @Test
    fun `destination schedules round-trip and null clears one`() {
        val schedule = DestinationSchedule(DestinationSchedule.WEEKDAYS, startMinute = 8 * 60, endMinute = 9 * 60)
        assertEquals(emptyMap(), repo.getDestinationSchedules(), "an install from before schedules has none")

        repo.setDestinationSchedule("NSR:StopPlace:1", schedule)
        assertEquals(mapOf("NSR:StopPlace:1" to schedule), SettingsRepositoryImpl(store).getDestinationSchedules())

        repo.setDestinationSchedule("NSR:StopPlace:1", null)
        assertEquals(emptyMap(), repo.getDestinationSchedules())
    }

    @Test
    fun `removing a destination forgets its schedule`() {
        val oslo = StopPlace(id = "NSR:StopPlace:1", name = "Oslo S")
        repo.addDestinationStation(oslo)
        repo.setDestinationSchedule(oslo.id, DestinationSchedule(DestinationSchedule.WEEKEND))

        repo.removeDestinationStation(oslo.id)

        assertEquals(emptyMap(), repo.getDestinationSchedules())
    }

    @Test
    fun `shown route alternatives are kept as a JSON list and survive a relaunch`() {
        repo.setRouteAlternativesShown("a", true)
        repo.setRouteAlternativesShown("b", true)
        repo.setRouteAlternativesShown("a", false)

        assertEquals(setOf("b"), SettingsRepositoryImpl(store).getRouteAlternativesShownIds())
        assertEquals(listOf("b"), Json.decodeFromString<List<String>>(store.getString(SettingsRepositoryImpl.Keys.ROUTE_ALTERNATIVES_SHOWN, "")))
    }

    @Test
    fun `removing a destination forgets that its alternatives were shown`() {
        val oslo = StopPlace(id = "NSR:StopPlace:1", name = "Oslo S")
        val bergen = StopPlace(id = "NSR:StopPlace:2", name = "Bergen")
        repo.addDestinationStation(oslo)
        repo.addDestinationStation(bergen)
        repo.setRouteAlternativesShown(oslo.id, true)
        repo.setRouteAlternativesShown(bergen.id, true)

        repo.removeDestinationStation(oslo.id)

        assertEquals(setOf(bergen.id), repo.getRouteAlternativesShownIds())
    }

    @Test
    fun `a corrupt schedule store reads as no schedules`() {
        store.putString(SettingsRepositoryImpl.Keys.DESTINATION_SCHEDULES, """{"a":{"startMinute":9999}}""")

        assertEquals(emptyMap(), repo.getDestinationSchedules())
    }

    @Test
    fun `route alternatives default to auto and stay within range`() {
        assertEquals(SettingsRepository.TRIP_OPTIONS_AUTO, repo.getTripOptionsCount())

        repo.setTripOptionsCount(3)
        assertEquals(3, repo.getTripOptionsCount())

        repo.setTripOptionsCount(99)
        assertEquals(SettingsRepository.MAX_TRIP_OPTIONS, repo.getTripOptionsCount())
    }

    @Test
    fun `the on-spot split survives a relaunch and stays within range`() {
        assertEquals(OnSpotSplit.DEFAULT, repo.getOnSpotSplit())

        repo.setOnSpotSplit(OnSpotSplit.ROUTES_COLLAPSED)
        assertEquals(OnSpotSplit.ROUTES_COLLAPSED, SettingsRepositoryImpl(store).getOnSpotSplit())

        repo.setOnSpotSplit(0.4f)
        assertEquals(0.4f, SettingsRepositoryImpl(store).getOnSpotSplit())

        repo.setOnSpotSplit(7f)
        assertEquals(OnSpotSplit.STOP_COLLAPSED, repo.getOnSpotSplit())
    }

    @Test
    fun `route options round-trip and default to Entur's own choice`() {
        assertEquals(RoutePreference.FASTEST, repo.getRoutePreference())
        assertEquals(WalkingSpeed.NORMAL, repo.getWalkingSpeed())
        assertEquals(emptySet(), repo.getExcludedRouteModes())

        repo.setRoutePreference(RoutePreference.LESS_WALKING)
        repo.setWalkingSpeed(WalkingSpeed.FAST)
        repo.setExcludedRouteModes(setOf(RouteTransportMode.EXPRESS_TRAIN, RouteTransportMode.PLANE))

        val reread = SettingsRepositoryImpl(store)
        assertEquals(RoutePreference.LESS_WALKING, reread.getRoutePreference())
        assertEquals(WalkingSpeed.FAST, reread.getWalkingSpeed())
        assertEquals(setOf(RouteTransportMode.EXPRESS_TRAIN, RouteTransportMode.PLANE), reread.getExcludedRouteModes())
    }

    @Test
    fun `excluded route modes never exclude every kind or keep unknown names`() {
        store.putString(SettingsRepositoryImpl.Keys.EXCLUDED_ROUTE_MODES, """["EXPRESS_BUS","HOVERCRAFT"]""")
        assertEquals(setOf(RouteTransportMode.EXPRESS_BUS), repo.getExcludedRouteModes())

        repo.setExcludedRouteModes(RouteTransportMode.entries.toSet())
        assertEquals(emptySet(), repo.getExcludedRouteModes())
    }

    @Test
    fun `destinations are saved in the order given and none is dropped`() {
        val (a, b, c) = listOf("A", "B", "C").map { StopPlace(id = "NSR:StopPlace:$it", name = it) }
        listOf(a, b, c).forEach(repo::addDestinationStation)

        repo.reorderDestinationStations(listOf(c.id, a.id, b.id))
        assertEquals(listOf(c, a, b), repo.getDestinationStations())

        // A stale list that misses one, or names one since removed, still keeps every destination.
        repo.reorderDestinationStations(listOf(b.id, "NSR:StopPlace:gone"))
        assertEquals(listOf(b, c, a), repo.getDestinationStations())
    }

    @Test
    fun `recent destinations are kept newest first without repeats`() {
        val (a, b) = listOf("A", "B").map { StopPlace(id = "NSR:StopPlace:$it", name = it) }
        repo.addRecentDestination(a)
        repo.addRecentDestination(b)
        repo.addRecentDestination(a)

        assertEquals(listOf(a, b), SettingsRepositoryImpl(store).getRecentDestinations())
    }

    @Test
    fun `only the latest recent destinations are kept`() {
        val places = (1..SettingsRepository.MAX_RECENT_DESTINATIONS + 2).map { StopPlace(id = "NSR:StopPlace:$it", name = "$it") }
        places.forEach(repo::addRecentDestination)

        assertEquals(places.reversed().take(SettingsRepository.MAX_RECENT_DESTINATIONS), repo.getRecentDestinations())
    }

    @Test
    fun `an unreadable recent list reads as empty and is replaced on the next search`() {
        store.putString("recent_destinations", "not json")
        assertEquals(emptyList(), repo.getRecentDestinations())

        val a = StopPlace(id = "NSR:StopPlace:A", name = "A")
        repo.addRecentDestination(a)
        assertEquals(listOf(a), repo.getRecentDestinations())
    }
}
