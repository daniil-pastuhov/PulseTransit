package com.example.pulsetransit.data

import com.example.pulsetransit.data.pace.WalkingPaceRecord
import com.example.pulsetransit.data.review.ReviewPromptRecord
import kotlinx.coroutines.flow.Flow

interface SettingsRepository {
    companion object {
        const val MAX_DESTINATION_STATIONS = 5

        /** More than this and a board takes turns showing them, which gets hard to follow. */
        const val MAX_FAVORITE_STOPS = 6

        /** [getTripOptionsCount] value meaning "as many as fit the screen". */
        const val TRIP_OPTIONS_AUTO = 0
        const val MAX_TRIP_OPTIONS = 5

        /** How many one-off destinations route search remembers. */
        const val MAX_RECENT_DESTINATIONS = 5
    }

    /**
     * The chosen mode, or null if the user has not picked one yet. Installs from before modes
     * existed that already have stops or destinations count as [AppMode.BOARD].
     */
    fun getAppMode(): AppMode?

    fun setAppMode(mode: AppMode)

    fun getAppModeFlow(): Flow<AppMode?>

    /**
     * True from choosing a mode on first launch until the intro that follows is finished or
     * skipped, so an intro left half-way is shown again on the next launch. False on installs
     * that chose a mode before the intro existed.
     */
    fun isIntroPending(): Boolean

    fun setIntroPending(pending: Boolean)

    /** Route alternatives per destination in on-spot mode: [TRIP_OPTIONS_AUTO] or 1..[MAX_TRIP_OPTIONS]. */
    fun getTripOptionsCount(): Int

    fun setTripOptionsCount(count: Int)

    /** The on-spot board's split between routes and the nearby stop; see [OnSpotSplit]. */
    fun getOnSpotSplit(): Float

    fun setOnSpotSplit(split: Float)

    /** On-spot mode: whether to ask "Which line are you on?" when the device moves like a vehicle. On by default. */
    fun isRideQuestionEnabled(): Boolean

    fun setRideQuestionEnabled(enabled: Boolean)

    /**
     * Whether the app has explained, once, why it would read the motion activity ("On board?" in
     * on-spot mode). Kept on this device: a new phone asks again.
     */
    fun isMotionAccessAsked(): Boolean

    fun setMotionAccessAsked()

    /** How routes to the destinations are ranked. */
    fun getRoutePreference(): RoutePreference

    fun setRoutePreference(preference: RoutePreference)

    /** What a walk's map button does: the action last chosen from its menu, [MapAction.SHOW_ON_MAP] until then. */
    fun getMapAction(): MapAction

    fun setMapAction(action: MapAction)

    fun getWalkingSpeed(): WalkingSpeed

    fun setWalkingSpeed(speed: WalkingSpeed)

    /**
     * The walking pace measured on this device (see [com.example.pulsetransit.data.pace.WalkingPace]):
     * per-walk speeds with a day stamp, never a coordinate. Like where the device last was, it is
     * kept out of backups and never leaves the device; on a platform without such a store it lasts
     * only while the app runs. Empty until something was measured.
     */
    fun getWalkingPace(): WalkingPaceRecord

    fun setWalkingPace(record: WalkingPaceRecord)

    /** Transit kinds routes to the destinations may not use; empty allows all. */
    fun getExcludedRouteModes(): Set<RouteTransportMode>

    fun setExcludedRouteModes(modes: Set<RouteTransportMode>)

    fun getFavorites(): List<StopPlace>

    fun addFavorite(stopPlace: StopPlace)

    fun removeFavorite(stopId: String)

    fun reorderFavorites(stopIds: List<String>)

    fun isFavorite(stopId: String): Boolean

    fun getRefreshIntervalSeconds(): Int

    fun setRefreshIntervalSeconds(seconds: Int)

    fun getAutoDimSeconds(): Int

    fun setAutoDimSeconds(seconds: Int)

    fun getAutoDimSecondsFlow(): Flow<Int>

    /** How bright the board stays while dimmed; [DimLevel.OFF] unless chosen. */
    fun getDimLevel(): DimLevel

    fun setDimLevel(level: DimLevel)

    fun getThemeMode(): ThemeMode

    fun setThemeMode(mode: ThemeMode)

    fun getAutoThemeDarkLux(): Float

    fun setAutoThemeDarkLux(lux: Float)

    fun getAutoThemeDarkLuxFlow(): Flow<Float>

    fun getAutoThemeLightLux(): Float

    fun setAutoThemeLightLux(lux: Float)

    fun getAutoThemeLightLuxFlow(): Flow<Float>

    fun getBurnInProtectionLevel(): BurnInProtectionLevel

    fun setBurnInProtectionLevel(level: BurnInProtectionLevel)

    fun getDateDisplayStyle(): DateDisplayStyle

    fun setDateDisplayStyle(style: DateDisplayStyle)

    fun getSavedLatitude(): Double?

    fun getSavedLongitude(): Double?

    fun setSavedLocation(
        lat: Double?,
        lon: Double?,
    )

    /**
     * Where the device last was while the on-spot board followed it. Widgets refresh in the
     * background, where the location cannot be read, so in on-spot mode they route from here.
     * Kept out of backups; null on platforms without widgets, which do not store it.
     */
    fun getDeviceLocation(): Pair<Double, Double>?

    fun setDeviceLocation(
        lat: Double,
        lon: Double,
    )

    fun clearDeviceLocation()

    /**
     * The place in Norway on-spot mode pretends the device is at, so someone abroad can try it; null
     * to follow the device. Kept until they choose their own location again.
     */
    fun getSamplePlace(): SamplePlace?

    fun setSamplePlace(place: SamplePlace?)

    // New settings
    fun isShowDelays(): Boolean

    fun setShowDelays(show: Boolean)

    fun getShowDelaysFlow(): Flow<Boolean>

    fun isShowMessages(): Boolean

    fun setShowMessages(show: Boolean)

    fun getShowMessagesFlow(): Flow<Boolean>

    /** Whether the board shows the MET forecast; off, it is not fetched at all. */
    fun isShowWeather(): Boolean

    fun setShowWeather(show: Boolean)

    /** Whether the app icon shows the Norwegian flag on public holidays ([HolidayIcon]). */
    fun isHolidayIcon(): Boolean

    fun setHolidayIcon(enabled: Boolean)

    /** The days of use behind the request for a store rating ([ReviewPrompter]). */
    fun getReviewPrompt(): ReviewPromptRecord

    fun setReviewPrompt(record: ReviewPromptRecord)

    fun getSelectedQuays(stopId: String): Set<String>?

    fun setSelectedQuays(
        stopId: String,
        quayIds: Set<String>?,
    )

    fun isCameraMotionWakeEnabled(): Boolean

    fun setCameraMotionWakeEnabled(enabled: Boolean)

    fun getCameraMotionWakeFlow(): Flow<Boolean>

    fun getCameraSensitivity(): CameraSensitivity

    fun setCameraSensitivity(sensitivity: CameraSensitivity)

    fun isDynamicRefreshEnabled(): Boolean

    fun setDynamicRefreshEnabled(enabled: Boolean)

    /** Places searched for in route search, newest first, at most [MAX_RECENT_DESTINATIONS]. */
    fun getRecentDestinations(): List<StopPlace>

    /** Puts [place] first among the recent destinations, dropping it from further down and the oldest past the limit. */
    fun addRecentDestination(place: StopPlace)

    fun getDestinationStations(): List<StopPlace>

    fun addDestinationStation(stopPlace: StopPlace)

    /** Also forgets the destination's schedule and whether its alternatives were shown. */
    fun removeDestinationStation(stopId: String)

    /**
     * Saves the destinations in the order of [stopIds], which the board shows their routes in.
     * Ids not among them are ignored; a saved destination left out of [stopIds] keeps its place
     * after the others, so a stale list can reorder but never drop one.
     */
    fun reorderDestinationStations(stopIds: List<String>)

    /**
     * Board mode: the saved destinations whose route card shows its alternatives below the banner
     * ("N more" tapped, or the switch in Settings > Destinations). Empty unless chosen; a removed
     * destination is dropped from it.
     */
    fun getRouteAlternativesShownIds(): Set<String>

    /** Shows or hides [destinationId]'s alternatives on the board; see [getRouteAlternativesShownIds]. */
    fun setRouteAlternativesShown(
        destinationId: String,
        shown: Boolean,
    )

    /** Schedules by destination id; a destination without one is always shown. */
    fun getDestinationSchedules(): Map<String, DestinationSchedule>

    /** Sets when [destinationId]'s route is shown; null shows it always. */
    fun setDestinationSchedule(
        destinationId: String,
        schedule: DestinationSchedule?,
    )

    fun isFullScreenMode(): Boolean

    fun setFullScreenMode(enabled: Boolean)

    fun getFullScreenModeFlow(): Flow<Boolean>

    fun isAlwaysOnEnabled(): Boolean

    fun setAlwaysOnEnabled(enabled: Boolean)

    fun getAlwaysOnEnabledFlow(): Flow<Boolean>

    fun isShowCancelledLines(): Boolean

    fun setShowCancelledLines(show: Boolean)

    fun getShowCancelledLinesFlow(): Flow<Boolean>

    fun getFilteredLines(): Set<String>

    fun addFilteredLine(line: String)

    fun removeFilteredLine(line: String)

    fun getFilteredLinesFlow(): Flow<Set<String>>

    /** The store version whose "new version" notice the user closed, so it isn't shown again. */
    fun getDismissedUpdateVersion(): String?

    fun setDismissedUpdateVersion(version: String)
}
