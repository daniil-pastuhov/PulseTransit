package com.example.pulsetransit.ui.platform

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.pulsetransit.data.WalkMap
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMapOptions
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.RoundCap
import com.google.maps.android.compose.CameraPositionState
import com.google.maps.android.compose.GoogleMap
import com.google.maps.android.compose.MapProperties
import com.google.maps.android.compose.MapUiSettings
import com.google.maps.android.compose.Marker
import com.google.maps.android.compose.Polyline
import com.google.maps.android.compose.rememberUpdatedMarkerState
import kotlin.math.roundToInt

/**
 * A lite-mode Google map: a still image the SDK draws once, with no gestures, so several can sit in
 * the scrolling details sheet cheaply and the sheet still scrolls over them. Lite mode draws
 * polylines, markers and the my-location dot as a full map does, and takes JSON styling, the dark
 * one here; it cannot follow a dark colour scheme by itself. There is no map ID, so the map stays
 * on the SDK's free, unlimited SKU, and cloud styling and advanced markers are not available.
 */
@Composable
actual fun WalkMapView(
    map: WalkMap,
    showMyLocation: Boolean,
    darkTheme: Boolean,
    contentDescription: String,
    onClickLabel: String,
    onClick: (() -> Unit)?,
    modifier: Modifier,
) {
    val context = LocalContext.current
    if (!remember(context) { canShowMaps(context) }) return
    val line = remember(map) { map.path.map { LatLng(it.latitude, it.longitude) } }
    val pin = remember(map) { map.destination?.let { LatLng(it.latitude, it.longitude) } }
    val everything = remember(line, pin) { line + listOfNotNull(pin) }
    if (everything.isEmpty()) return
    val bounds = remember(everything) { LatLngBounds.builder().apply { everything.forEach(::include) }.build() }
    // Not saved: a changed walk gets a new map (key below), fitted afresh once it has loaded.
    val cameraState = remember(bounds) { CameraPositionState(CameraPosition.fromLatLngZoom(bounds.center, SINGLE_POINT_ZOOM)) }
    val paddingPx = with(LocalDensity.current) { MAP_PADDING.roundToPx() }
    val lineWidthPx = with(LocalDensity.current) { LINE_WIDTH.toPx() }
    val lineColor = MaterialTheme.colorScheme.primary
    val style = remember(darkTheme) { if (darkTheme) MapStyleOptions(DARK_STYLE) else null }

    key(bounds) {
        // Shown only once the SDK says the map has loaded: without a network, or with tiles that
        // never come, it would be the line and pin on a blank box. Until then it is laid out at its
        // full size (a map that is never laid out never loads) but takes no room, draws nothing and
        // is neither heard nor tapped; then it opens out, so the rows below glide down. Compose
        // follows the system's animator scale, so with animations removed it simply appears.
        var loaded by remember { mutableStateOf(false) }
        val reveal by animateFloatAsState(if (loaded) 1f else 0f, tween(REVEAL_MILLIS), label = "walkMapReveal")
        val tap = onClick.takeIf { loaded }
        GoogleMap(
            modifier =
                Modifier
                    .clipToBounds()
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, (placeable.height * reveal).roundToInt()) { placeable.place(0, 0) }
                    }.graphicsLayer { alpha = reveal }
                    .then(modifier)
                    .then(
                        if (!loaded) {
                            Modifier.clearAndSetSemantics {}
                        } else {
                            Modifier.semantics {
                                this.contentDescription = contentDescription
                                if (tap != null) {
                                    role = Role.Button
                                    onClick(label = onClickLabel) {
                                        tap()
                                        true
                                    }
                                }
                            }
                        },
                    ),
            mergeDescendants = true,
            focusable = false,
            cameraPositionState = cameraState,
            contentDescription = contentDescription,
            // Without its toolbar; a tap is the app's own (onMapClick), never the SDK's default of
            // opening Google Maps.
            googleMapOptionsFactory = { GoogleMapOptions().liteMode(true).mapToolbarEnabled(false) },
            properties = MapProperties(isMyLocationEnabled = showMyLocation, mapStyleOptions = style),
            uiSettings = MapUiSettings(mapToolbarEnabled = false, myLocationButtonEnabled = false, zoomControlsEnabled = false, compassEnabled = false),
            onMapClick = tap?.let { { _: LatLng -> it() } },
            onMapLoaded = {
                // Fitted once the map knows its size; a lone pin keeps the street-level zoom.
                if (everything.size > 1) cameraState.move(CameraUpdateFactory.newLatLngBounds(bounds, paddingPx))
                loaded = true
            },
            // The SDK's own scheme would override the style; lite mode ignores it anyway.
            mapColorScheme = null,
        ) {
            if (line.size > 1) {
                Polyline(points = line, color = lineColor, width = lineWidthPx, startCap = RoundCap(), endCap = RoundCap(), jointType = JointType.ROUND)
            }
            pin?.let {
                Marker(
                    state = rememberUpdatedMarkerState(position = it),
                    title = map.destination?.name,
                    contentDescription = map.destination?.name,
                    onClick = {
                        tap?.invoke()
                        true
                    },
                )
            }
        }
    }
}

/**
 * Whether a Google map can be drawn at all: Google Play services are there (as for the location
 * provider the app picks) and the build carries a Maps API key, which is left out of builds made
 * without one (see "In-app maps" in CLAUDE.md).
 */
private fun canShowMaps(context: Context): Boolean =
    mapsAvailable ?: run {
        val hasKey =
            runCatching {
                context.packageManager
                    .getApplicationInfo(context.packageName, PackageManager.GET_META_DATA)
                    .metaData
                    ?.getString(API_KEY_META_DATA)
            }.getOrNull()
                .isNullOrBlank()
                .not()
        val hasPlayServices = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
        (hasKey && hasPlayServices).also { mapsAvailable = it }
    }

/** Read once per process: neither changes while the app runs. */
private var mapsAvailable: Boolean? = null

private const val API_KEY_META_DATA = "com.google.android.geo.API_KEY"
private const val SINGLE_POINT_ZOOM = 16f
private const val REVEAL_MILLIS = 250
private val MAP_PADDING = 24.dp
private val LINE_WIDTH = 5.dp

/** A dark map for the dark theme, as bundled JSON styling (which needs no map ID). */
private const val DARK_STYLE =
    """[
  {"elementType":"geometry","stylers":[{"color":"#1d2430"}]},
  {"elementType":"labels.text.fill","stylers":[{"color":"#8a93a3"}]},
  {"elementType":"labels.text.stroke","stylers":[{"color":"#1d2430"}]},
  {"featureType":"poi","elementType":"geometry","stylers":[{"color":"#222b38"}]},
  {"featureType":"poi.park","elementType":"geometry","stylers":[{"color":"#1f3130"}]},
  {"featureType":"road","elementType":"geometry","stylers":[{"color":"#323c4c"}]},
  {"featureType":"road","elementType":"geometry.stroke","stylers":[{"color":"#1a212b"}]},
  {"featureType":"road","elementType":"labels.text.fill","stylers":[{"color":"#9aa4b4"}]},
  {"featureType":"transit","elementType":"geometry","stylers":[{"color":"#2a3342"}]},
  {"featureType":"water","elementType":"geometry","stylers":[{"color":"#101a28"}]},
  {"featureType":"water","elementType":"labels.text.fill","stylers":[{"color":"#4e5a6c"}]}
]"""
