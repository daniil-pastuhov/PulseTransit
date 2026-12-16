package com.example.pulsetransit.ui.platform

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.example.pulsetransit.data.MapAction
import com.example.pulsetransit.data.MapLinks
import com.example.pulsetransit.data.WalkDestination
import com.example.pulsetransit.data.WalkMap
import com.example.pulsetransit.ui.viewmodel.StopBoardViewModel

// The board's few needs that Compose Multiplatform has no common API for: permissions, the system
// bars and the store. Android implements them; the desktop app, which exists to develop the UI
// under Compose Hot Reload, mostly does without.

/** Makes the status and navigation bar icons contrast with the theme. */
@Composable
expect fun SystemBarsAppearance(darkTheme: Boolean)

/**
 * Runs camera motion wake while the board is visible and camera access is granted. It never asks
 * for access: Settings does, with its rationale, where camera wake is turned on. Restarts when
 * [key] changes (e.g. the mode).
 */
@Composable
expect fun CameraMotionEffect(
    viewModel: StopBoardViewModel,
    key: Any?,
)

/** What the update notice's button does: installs the store's newer version. */
@Composable
expect fun rememberAppUpdateAction(): () -> Unit

/**
 * Location access for on-spot mode's "Allow location": the returned action retries the fix, or
 * asks for access, sending the user to the system settings once asking no longer shows a prompt.
 * It never asks on its own; onboarding asks first, after its rationale. [onGranted] runs when
 * access is granted.
 */
@Composable
expect fun rememberLocationAccess(onGranted: () -> Unit): () -> Unit

/**
 * Asks for location access when the user taps "Detect location" in Settings; [onGranted] runs once
 * it is granted. Unlike [rememberLocationAccess], it never asks on its own.
 */
@Composable
expect fun rememberLocationPermissionRequest(onGranted: () -> Unit): () -> Unit

/**
 * Shows the system prompts journey alerts need, once the user has picked a mode in the rationale:
 * notifications and/or location, as the returned action is told. [onResult] then gets what is
 * granted, whether or not a prompt could be shown.
 */
@Composable
expect fun rememberJourneyPermissionRequest(onResult: (notificationsGranted: Boolean, locationGranted: Boolean) -> Unit): (notifications: Boolean, location: Boolean) -> Unit

/** Whether the user reads time on a 24-hour clock, for the schedule editor's times. */
@Composable
expect fun is24HourClock(): Boolean

/**
 * Hands a walk's destination to the maps app as a [MapAction], through the [MapLinks] of the
 * platform: Google Maps, else any app that opens `geo:` links, else the browser on Android; the
 * browser's Google Maps on the desktop.
 */
@Composable
expect fun rememberOpenMap(): (action: MapAction, destination: WalkDestination) -> Unit

/**
 * A small still map of a walk: its way, the pin it leads to and, with [showMyLocation] (only ever
 * true where location access is already granted), where the user is. Tapping it runs [onClick],
 * announced as [onClickLabel]. Draws nothing at all, not even an empty box, where no map can be
 * drawn: on Android without Google Play services or without a Maps API key in the build, and on
 * the desktop. Nor until the map has loaded: it then opens out, and one that never loads (no
 * network, say) stays hidden. So [modifier]'s size and padding apply only to a map that is shown.
 */
@Composable
expect fun WalkMapView(
    map: WalkMap,
    showMyLocation: Boolean,
    darkTheme: Boolean,
    contentDescription: String,
    onClickLabel: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
)

/** Opens this app's page in the system settings, where a denied permission can be turned on. */
@Composable
expect fun rememberOpenAppSettings(): () -> Unit

/** The permissions the app explains before the system prompt asks for them. */
enum class AppPermission {
    LOCATION,
    CAMERA,

    /** The motion activity: physical activity on Android, Motion & Fitness on iOS. */
    ACTIVITY,
}

/** Whether [permission] is granted, read again whenever the app comes back to the front. */
@Composable
expect fun rememberPermissionGranted(permission: AppPermission): Boolean

/** Shows the system prompt for [permission]; [onResult] then gets whether it is granted. */
@Composable
expect fun rememberPermissionRequest(
    permission: AppPermission,
    onResult: (granted: Boolean) -> Unit,
): () -> Unit

/** Handles the system back gesture or button while [enabled]; nothing on the desktop. */
@Composable
expect fun SystemBackHandler(
    enabled: Boolean = true,
    onBack: () -> Unit,
)

/** The app's version as people see it in the store, e.g. "3.2.1". */
@Composable
expect fun appVersion(): String

/** The system and the device, as a feedback email names them: "Android 16, Google Pixel 9". */
expect fun deviceSummary(): String
