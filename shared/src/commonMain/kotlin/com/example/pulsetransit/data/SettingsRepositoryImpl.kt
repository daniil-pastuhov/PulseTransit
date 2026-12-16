package com.example.pulsetransit.data

import com.example.pulsetransit.data.pace.WalkingPaceRecord
import com.example.pulsetransit.data.review.ReviewPromptRecord
import com.example.pulsetransit.platform.holidayIconDefault
import com.russhwolf.settings.Settings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/** Scales a coordinate so rounding keeps 4 decimals. */
private const val FOUR_DECIMALS = 10_000.0

/**
 * Settings in a key-value [Settings] store: SharedPreferences on Android, NSUserDefaults on iOS.
 *
 * Sets of strings are stored as JSON under the keys in [Keys], because NSUserDefaults has no
 * string-set type. Android builds with string sets from before that change are migrated once, by
 * [migrateLegacyStringSets].
 */
class SettingsRepositoryImpl(
    private val prefs: Settings,
    /**
     * Where the device last was, kept apart from [prefs] because settings are backed up and a
     * followed location must stay on the device. Null where nothing needs it (no widgets): then
     * it is not stored at all.
     */
    private val deviceState: Settings? = null,
) : SettingsRepository {
    object Keys {
        const val DEVICE_LAT = "device_lat"
        const val DEVICE_LON = "device_lon"
        const val FILTERED_LINES = "filtered_lines_json"
        const val EXCLUDED_ROUTE_MODES = "route_excluded_modes_json"
        const val DESTINATION_SCHEDULES = "destination_schedules_json"
        const val ROUTE_ALTERNATIVES_SHOWN = "route_alternatives_shown_json"
        const val SAMPLE_PLACE = "sample_place"
        const val WALKING_PACE = "walking_pace_json"
        const val MAP_ACTION = "map_action"
        const val MOTION_ACCESS_ASKED = "motion_access_asked"

        fun selectedQuays(stopId: String) = "quays_json_$stopId"
    }

    private companion object {
        const val DEFAULT_REFRESH_INTERVAL_SECONDS = 60
        const val DEFAULT_AUTO_DIM_SECONDS = 30
        const val DEFAULT_AUTO_THEME_DARK_LUX = 10f
        const val DEFAULT_AUTO_THEME_LIGHT_LUX = 100f
    }

    private val json = Json { ignoreUnknownKeys = true }

    private val _appMode = MutableStateFlow(getAppMode())

    override fun getAppModeFlow(): Flow<AppMode?> = _appMode.asStateFlow()

    private val _fullScreenMode = MutableStateFlow(isFullScreenMode())

    override fun getFullScreenModeFlow(): Flow<Boolean> = _fullScreenMode.asStateFlow()

    private val _alwaysOnEnabled = MutableStateFlow(isAlwaysOnEnabled())

    override fun getAlwaysOnEnabledFlow(): Flow<Boolean> = _alwaysOnEnabled.asStateFlow()

    private val _showCancelledLines = MutableStateFlow(isShowCancelledLines())

    override fun getShowCancelledLinesFlow(): Flow<Boolean> = _showCancelledLines.asStateFlow()

    private val _showDelays = MutableStateFlow(isShowDelays())

    override fun getShowDelaysFlow(): Flow<Boolean> = _showDelays.asStateFlow()

    private val _showMessages = MutableStateFlow(isShowMessages())

    override fun getShowMessagesFlow(): Flow<Boolean> = _showMessages.asStateFlow()

    private val _autoDimSeconds = MutableStateFlow(getAutoDimSeconds())

    override fun getAutoDimSecondsFlow(): Flow<Int> = _autoDimSeconds.asStateFlow()

    private val _autoThemeDarkLux = MutableStateFlow(getAutoThemeDarkLux())

    override fun getAutoThemeDarkLuxFlow(): Flow<Float> = _autoThemeDarkLux.asStateFlow()

    private val _autoThemeLightLux = MutableStateFlow(getAutoThemeLightLux())

    override fun getAutoThemeLightLuxFlow(): Flow<Float> = _autoThemeLightLux.asStateFlow()

    private val _cameraMotionWake = MutableStateFlow(isCameraMotionWakeEnabled())

    override fun getCameraMotionWakeFlow(): Flow<Boolean> = _cameraMotionWake.asStateFlow()

    private val _filteredLines = MutableStateFlow(getFilteredLines())

    override fun getFilteredLinesFlow(): Flow<Set<String>> = _filteredLines.asStateFlow()

    override fun getAppMode(): AppMode? {
        val stored = prefs.getStringOrNull("app_mode")?.let { name -> AppMode.entries.firstOrNull { it.name == name } }
        return stored
            ?: if (getFavorites().isNotEmpty() || getDestinationStations().isNotEmpty()) AppMode.BOARD else null
    }

    override fun setAppMode(mode: AppMode) {
        // Only on the spot does anything follow the device; a wall board has no use for where it was.
        if (mode != AppMode.ON_SPOT) clearDeviceLocation()
        prefs.putString("app_mode", mode.name)
        _appMode.value = mode
    }

    override fun isIntroPending(): Boolean = prefs.getBoolean("intro_pending", false)

    override fun setIntroPending(pending: Boolean) {
        prefs.putBoolean("intro_pending", pending)
    }

    override fun getTripOptionsCount(): Int =
        prefs
            .getInt("trip_options_count", SettingsRepository.TRIP_OPTIONS_AUTO)
            .coerceIn(SettingsRepository.TRIP_OPTIONS_AUTO, SettingsRepository.MAX_TRIP_OPTIONS)

    override fun setTripOptionsCount(count: Int) {
        prefs.putInt(
            "trip_options_count",
            count.coerceIn(SettingsRepository.TRIP_OPTIONS_AUTO, SettingsRepository.MAX_TRIP_OPTIONS),
        )
    }

    override fun getOnSpotSplit(): Float = OnSpotSplit.sanitize(prefs.getFloat("on_spot_split", OnSpotSplit.DEFAULT))

    override fun setOnSpotSplit(split: Float) {
        prefs.putFloat("on_spot_split", OnSpotSplit.sanitize(split))
    }

    override fun isRideQuestionEnabled(): Boolean = prefs.getBoolean("ride_question_enabled", true)

    override fun setRideQuestionEnabled(enabled: Boolean) {
        prefs.putBoolean("ride_question_enabled", enabled)
    }

    override fun getRoutePreference(): RoutePreference {
        val stored = prefs.getString("route_preference", RoutePreference.FASTEST.name)
        return RoutePreference.entries.firstOrNull { it.name == stored } ?: RoutePreference.FASTEST
    }

    override fun setRoutePreference(preference: RoutePreference) {
        prefs.putString("route_preference", preference.name)
    }

    override fun getMapAction(): MapAction {
        val stored = prefs.getString(Keys.MAP_ACTION, MapAction.SHOW_ON_MAP.name)
        return MapAction.entries.firstOrNull { it.name == stored } ?: MapAction.SHOW_ON_MAP
    }

    override fun setMapAction(action: MapAction) {
        prefs.putString(Keys.MAP_ACTION, action.name)
    }

    override fun getWalkingSpeed(): WalkingSpeed {
        val stored = prefs.getString("walking_speed", WalkingSpeed.NORMAL.name)
        return WalkingSpeed.entries.firstOrNull { it.name == stored } ?: WalkingSpeed.NORMAL
    }

    override fun setWalkingSpeed(speed: WalkingSpeed) {
        prefs.putString("walking_speed", speed.name)
    }

    /** The measured pace when there is no [deviceState] to keep it in: this run only, never backed up. */
    private var walkingPaceInMemory = WalkingPaceRecord()

    // In deviceState, never in prefs: prefs are backed up, and the pace must stay on the device.
    override fun getWalkingPace(): WalkingPaceRecord {
        val store = deviceState ?: return walkingPaceInMemory
        val jsonStr = store.getStringOrNull(Keys.WALKING_PACE) ?: return WalkingPaceRecord()
        return try {
            json.decodeFromString<WalkingPaceRecord>(jsonStr)
        } catch (_: Exception) {
            WalkingPaceRecord()
        }
    }

    /** Without a [deviceState]: asked this run only. */
    private var motionAccessAskedInMemory = false

    // In deviceState: the permission belongs to this device, so a restored phone asks again.
    override fun isMotionAccessAsked(): Boolean = deviceState?.getBoolean(Keys.MOTION_ACCESS_ASKED, false) ?: motionAccessAskedInMemory

    override fun setMotionAccessAsked() {
        val store = deviceState
        if (store == null) motionAccessAskedInMemory = true else store.putBoolean(Keys.MOTION_ACCESS_ASKED, true)
    }

    override fun setWalkingPace(record: WalkingPaceRecord) {
        val store = deviceState
        if (store == null) {
            walkingPaceInMemory = record
        } else if (record == WalkingPaceRecord()) {
            store.remove(Keys.WALKING_PACE)
        } else {
            store.putString(Keys.WALKING_PACE, json.encodeToString(record))
        }
    }

    // A name this build does not know (from a newer one) is dropped, and so is a set excluding
    // everything, which would leave no transit to route by.
    override fun getExcludedRouteModes(): Set<RouteTransportMode> =
        getStringSet(Keys.EXCLUDED_ROUTE_MODES)
            .orEmpty()
            .mapNotNull { name -> RouteTransportMode.entries.firstOrNull { it.name == name } }
            .toSet()
            .takeIf { it.size < RouteTransportMode.entries.size }
            .orEmpty()

    override fun setExcludedRouteModes(modes: Set<RouteTransportMode>) {
        putStringSet(Keys.EXCLUDED_ROUTE_MODES, modes.map { it.name }.toSet())
    }

    override fun getFavorites(): List<StopPlace> {
        val jsonStr = prefs.getStringOrNull("favorites") ?: return emptyList()
        return try {
            json.decodeFromString<List<StopPlace>>(jsonStr)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override fun addFavorite(stopPlace: StopPlace) {
        val current = getFavorites().toMutableList()
        // An install from before the limit keeps the stops it has, but cannot add more.
        if (current.none { it.id == stopPlace.id } && current.size < SettingsRepository.MAX_FAVORITE_STOPS) {
            current.add(stopPlace)
            prefs.putString("favorites", json.encodeToString(current))
        }
    }

    override fun removeFavorite(stopId: String) {
        val current = getFavorites().filter { it.id != stopId }
        prefs.putString("favorites", json.encodeToString(current))
    }

    override fun reorderFavorites(stopIds: List<String>) {
        val current = getFavorites()
        val reordered = stopIds.mapNotNull { id -> current.find { it.id == id } }
        prefs.putString("favorites", json.encodeToString(reordered))
    }

    override fun isFavorite(stopId: String): Boolean = getFavorites().any { it.id == stopId }

    override fun getRefreshIntervalSeconds(): Int = prefs.getInt("refresh_interval", DEFAULT_REFRESH_INTERVAL_SECONDS)

    override fun setRefreshIntervalSeconds(seconds: Int) {
        prefs.putInt("refresh_interval", seconds)
    }

    override fun getAutoDimSeconds(): Int = prefs.getInt("auto_dim_seconds", DEFAULT_AUTO_DIM_SECONDS)

    override fun setAutoDimSeconds(seconds: Int) {
        prefs.putInt("auto_dim_seconds", seconds)
        _autoDimSeconds.value = seconds
    }

    override fun getThemeMode(): ThemeMode {
        val modeStr = prefs.getString("theme_mode", ThemeMode.SYSTEM.name)
        return try {
            ThemeMode.valueOf(modeStr)
        } catch (_: Exception) {
            ThemeMode.SYSTEM
        }
    }

    override fun setThemeMode(mode: ThemeMode) {
        prefs.putString("theme_mode", mode.name)
    }

    override fun getAutoThemeDarkLux(): Float = prefs.getFloat("auto_theme_dark_lux", DEFAULT_AUTO_THEME_DARK_LUX)

    override fun setAutoThemeDarkLux(lux: Float) {
        prefs.putFloat("auto_theme_dark_lux", lux)
        _autoThemeDarkLux.value = lux
    }

    override fun getAutoThemeLightLux(): Float = prefs.getFloat("auto_theme_light_lux", DEFAULT_AUTO_THEME_LIGHT_LUX)

    override fun setAutoThemeLightLux(lux: Float) {
        prefs.putFloat("auto_theme_light_lux", lux)
        _autoThemeLightLux.value = lux
    }

    override fun getBurnInProtectionLevel(): BurnInProtectionLevel {
        val levelStr = prefs.getString("burn_in_protection", BurnInProtectionLevel.MEDIUM.name)
        return try {
            BurnInProtectionLevel.valueOf(levelStr)
        } catch (_: Exception) {
            BurnInProtectionLevel.MEDIUM
        }
    }

    override fun setBurnInProtectionLevel(level: BurnInProtectionLevel) {
        prefs.putString("burn_in_protection", level.name)
    }

    override fun getDateDisplayStyle(): DateDisplayStyle {
        val styleStr = prefs.getString("date_display_style", DateDisplayStyle.BESIDE.name)
        return try {
            DateDisplayStyle.valueOf(styleStr)
        } catch (_: Exception) {
            DateDisplayStyle.BESIDE
        }
    }

    override fun setDateDisplayStyle(style: DateDisplayStyle) {
        prefs.putString("date_display_style", style.name)
    }

    override fun getSavedLatitude(): Double? {
        val valStr = prefs.getStringOrNull("saved_lat") ?: return null
        return valStr.toDoubleOrNull()
    }

    override fun getSavedLongitude(): Double? {
        val valStr = prefs.getStringOrNull("saved_lon") ?: return null
        return valStr.toDoubleOrNull()
    }

    override fun setSavedLocation(
        lat: Double?,
        lon: Double?,
    ) {
        if ((lat == null) || (lon == null)) {
            prefs.remove("saved_lat")
            prefs.remove("saved_lon")
        } else {
            prefs.putString("saved_lat", lat.toString())
            prefs.putString("saved_lon", lon.toString())
        }
    }

    override fun getDeviceLocation(): Pair<Double, Double>? {
        val store = deviceState ?: return null
        val lat = store.getStringOrNull(Keys.DEVICE_LAT)?.toDoubleOrNull() ?: return null
        val lon = store.getStringOrNull(Keys.DEVICE_LON)?.toDoubleOrNull() ?: return null
        return lat to lon
    }

    override fun setDeviceLocation(
        lat: Double,
        lon: Double,
    ) {
        val store = deviceState ?: return
        // As precise as a widget needs: MET takes 4 decimals (about 10 m), and a route starts there.
        store.putString(Keys.DEVICE_LAT, roundTo4(lat).toString())
        store.putString(Keys.DEVICE_LON, roundTo4(lon).toString())
    }

    override fun clearDeviceLocation() {
        deviceState?.remove(Keys.DEVICE_LAT)
        deviceState?.remove(Keys.DEVICE_LON)
    }

    override fun getSamplePlace(): SamplePlace? = prefs.getStringOrNull(Keys.SAMPLE_PLACE)?.let { name -> SamplePlace.entries.firstOrNull { it.name == name } }

    override fun setSamplePlace(place: SamplePlace?) {
        if (place == null) prefs.remove(Keys.SAMPLE_PLACE) else prefs.putString(Keys.SAMPLE_PLACE, place.name)
    }

    private fun roundTo4(value: Double) = kotlin.math.round(value * FOUR_DECIMALS) / FOUR_DECIMALS

    override fun isShowDelays(): Boolean = prefs.getBoolean("show_delays", true)

    override fun setShowDelays(show: Boolean) {
        prefs.putBoolean("show_delays", show)
        _showDelays.value = show
    }

    override fun isShowMessages(): Boolean = prefs.getBoolean("show_messages", true)

    override fun setShowMessages(show: Boolean) {
        prefs.putBoolean("show_messages", show)
        _showMessages.value = show
    }

    override fun getSelectedQuays(stopId: String): Set<String>? = getStringSet(Keys.selectedQuays(stopId))

    override fun setSelectedQuays(
        stopId: String,
        quayIds: Set<String>?,
    ) {
        if (quayIds == null) {
            prefs.remove(Keys.selectedQuays(stopId))
        } else {
            putStringSet(Keys.selectedQuays(stopId), quayIds)
        }
    }

    override fun isCameraMotionWakeEnabled(): Boolean = prefs.getBoolean("camera_motion_wake", false)

    override fun setCameraMotionWakeEnabled(enabled: Boolean) {
        prefs.putBoolean("camera_motion_wake", enabled)
        _cameraMotionWake.value = enabled
    }

    override fun getDimLevel(): DimLevel =
        prefs.getStringOrNull("dim_level")?.let { name -> DimLevel.entries.firstOrNull { it.name == name } }
            ?: DimLevel.OFF

    override fun setDimLevel(level: DimLevel) {
        prefs.putString("dim_level", level.name)
    }

    override fun getCameraSensitivity(): CameraSensitivity {
        val str = prefs.getString("camera_sensitivity", CameraSensitivity.MEDIUM.name)
        return try {
            CameraSensitivity.valueOf(str)
        } catch (_: Exception) {
            CameraSensitivity.MEDIUM
        }
    }

    override fun setCameraSensitivity(sensitivity: CameraSensitivity) {
        prefs.putString("camera_sensitivity", sensitivity.name)
    }

    override fun isShowWeather(): Boolean = prefs.getBoolean("show_weather", true)

    override fun setShowWeather(show: Boolean) = prefs.putBoolean("show_weather", show)

    override fun isHolidayIcon(): Boolean = prefs.getBoolean("holiday_icon", holidayIconDefault ?: false)

    override fun setHolidayIcon(enabled: Boolean) = prefs.putBoolean("holiday_icon", enabled)

    override fun getReviewPrompt(): ReviewPromptRecord {
        val jsonStr = prefs.getStringOrNull("review_prompt") ?: return ReviewPromptRecord()
        return try {
            json.decodeFromString<ReviewPromptRecord>(jsonStr)
        } catch (_: Exception) {
            ReviewPromptRecord()
        }
    }

    override fun setReviewPrompt(record: ReviewPromptRecord) = prefs.putString("review_prompt", json.encodeToString(record))

    override fun isDynamicRefreshEnabled(): Boolean = prefs.getBoolean("dynamic_refresh", true)

    override fun setDynamicRefreshEnabled(enabled: Boolean) = prefs.putBoolean("dynamic_refresh", enabled)

    override fun getDestinationStations(): List<StopPlace> {
        val jsonStr = prefs.getStringOrNull("destination_stations") ?: return emptyList()
        return try {
            json.decodeFromString<List<StopPlace>>(jsonStr)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override fun addDestinationStation(stopPlace: StopPlace) {
        val current = getDestinationStations().toMutableList()
        if (current.none { it.id == stopPlace.id } &&
            current.size < SettingsRepository.MAX_DESTINATION_STATIONS
        ) {
            current.add(stopPlace)
            prefs.putString("destination_stations", json.encodeToString(current))
        }
    }

    override fun getRecentDestinations(): List<StopPlace> {
        val jsonStr = prefs.getStringOrNull("recent_destinations") ?: return emptyList()
        return try {
            json.decodeFromString<List<StopPlace>>(jsonStr)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override fun addRecentDestination(place: StopPlace) {
        val recent = (listOf(place) + getRecentDestinations().filter { it.id != place.id }).take(SettingsRepository.MAX_RECENT_DESTINATIONS)
        prefs.putString("recent_destinations", json.encodeToString(recent))
    }

    override fun removeDestinationStation(stopId: String) {
        val current = getDestinationStations().filter { it.id != stopId }
        prefs.putString("destination_stations", json.encodeToString(current))
        setDestinationSchedule(stopId, null)
        setRouteAlternativesShown(stopId, false)
    }

    override fun getRouteAlternativesShownIds(): Set<String> = getStringSet(Keys.ROUTE_ALTERNATIVES_SHOWN).orEmpty()

    override fun setRouteAlternativesShown(
        destinationId: String,
        shown: Boolean,
    ) {
        val current = getRouteAlternativesShownIds()
        val updated = if (shown) current + destinationId else current - destinationId
        if (updated != current) putStringSet(Keys.ROUTE_ALTERNATIVES_SHOWN, updated)
    }

    override fun reorderDestinationStations(stopIds: List<String>) {
        val current = getDestinationStations()
        val listed = stopIds.distinct().mapNotNull { id -> current.find { it.id == id } }
        val reordered = listed + current.filter { it !in listed }
        prefs.putString("destination_stations", json.encodeToString(reordered))
    }

    override fun getDestinationSchedules(): Map<String, DestinationSchedule> {
        val jsonStr = prefs.getStringOrNull(Keys.DESTINATION_SCHEDULES) ?: return emptyMap()
        return try {
            json.decodeFromString<Map<String, DestinationSchedule>>(jsonStr)
        } catch (_: Exception) {
            emptyMap()
        }
    }

    override fun setDestinationSchedule(
        destinationId: String,
        schedule: DestinationSchedule?,
    ) {
        val current = getDestinationSchedules()
        val updated = if (schedule == null) current - destinationId else current + (destinationId to schedule)
        if (updated != current) prefs.putString(Keys.DESTINATION_SCHEDULES, json.encodeToString(updated))
    }

    override fun isFullScreenMode(): Boolean = prefs.getBoolean("full_screen_mode", false)

    override fun setFullScreenMode(enabled: Boolean) {
        prefs.putBoolean("full_screen_mode", enabled)
        _fullScreenMode.value = enabled
    }

    override fun getDismissedUpdateVersion(): String? = prefs.getStringOrNull("dismissed_update_version")

    override fun setDismissedUpdateVersion(version: String) {
        prefs.putString("dismissed_update_version", version)
    }

    override fun isAlwaysOnEnabled(): Boolean = prefs.getBoolean("always_on_enabled", false)

    override fun setAlwaysOnEnabled(enabled: Boolean) {
        prefs.putBoolean("always_on_enabled", enabled)
        _alwaysOnEnabled.value = enabled
    }

    override fun isShowCancelledLines(): Boolean = prefs.getBoolean("show_cancelled_lines", false)

    override fun setShowCancelledLines(show: Boolean) {
        prefs.putBoolean("show_cancelled_lines", show)
        _showCancelledLines.value = show
    }

    override fun getFilteredLines(): Set<String> = getStringSet(Keys.FILTERED_LINES) ?: emptySet()

    override fun addFilteredLine(line: String) {
        val current = getFilteredLines().toMutableSet()
        if (current.add(line)) {
            putStringSet(Keys.FILTERED_LINES, current)
            _filteredLines.value = current
        }
    }

    override fun removeFilteredLine(line: String) {
        val current = getFilteredLines().toMutableSet()
        if (current.remove(line)) {
            putStringSet(Keys.FILTERED_LINES, current)
            _filteredLines.value = current
        }
    }

    private fun getStringSet(key: String): Set<String>? {
        val jsonStr = prefs.getStringOrNull(key) ?: return null
        return try {
            json.decodeFromString<List<String>>(jsonStr).toSet()
        } catch (_: Exception) {
            null
        }
    }

    private fun putStringSet(
        key: String,
        values: Set<String>,
    ) {
        prefs.putString(key, json.encodeToString(values.toList()))
    }
}
