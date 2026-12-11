package com.example.pulsetransit.data

/**
 * What a walk's map button hands to the maps app. The trip details' split button performs the one
 * chosen last ([SettingsRepository.getMapAction]) and offers the other two in its menu.
 */
enum class MapAction {
    /** A named pin where the walk leads, which the maps app shows beside the user's own position. */
    SHOW_ON_MAP,

    /** The walking route there as a preview; nothing starts. */
    WALKING_ROUTE,

    /** Turn-by-turn walking navigation, started at once. */
    NAVIGATE,
}

/** Whose maps apps [MapLinks] addresses. */
enum class MapLinkPlatform {
    /** Google Maps, else any app that opens `geo:` links, else the browser. */
    ANDROID,

    /**
     * Google Maps when installed (`comgooglemaps:`), else Apple Maps, else Google Maps on the web. No
     * link starts navigation here, so [MapAction.NAVIGATE] gives the walking route's.
     */
    IOS,

    /** Google Maps in the browser, as on the desktop. */
    WEB,
}

/**
 * The links that open a [MapAction] in the maps app, in the order to try them, so both apps use the
 * same ones. The caller opens the first one that something can open: on Android the first that
 * resolves to an activity, the last (a web link) being opened regardless; on iOS a `comgooglemaps:`
 * link only when `canOpenURL` allows it, and the next one when opening fails. Every list ends with
 * a web link, so an action never does nothing while a browser is there.
 */
object MapLinks {
    fun uris(
        platform: MapLinkPlatform,
        action: MapAction,
        latitude: Double,
        longitude: Double,
        name: String?,
    ): List<String> {
        val point = "$latitude,$longitude"
        val label = name?.trim()?.takeIf { it.isNotEmpty() }
        val webPin = "https://www.google.com/maps/search/?api=1&query=$point"
        val webRoute = "https://www.google.com/maps/dir/?api=1&destination=$point&travelmode=walking"
        val webNavigate = "$webRoute&dir_action=navigate"
        return when (platform) {
            MapLinkPlatform.ANDROID ->
                when (action) {
                    MapAction.SHOW_ON_MAP -> listOf(geoPin(point, label), webPin)
                    // Google Maps opens its own web link as the route's preview; without it the
                    // browser shows the route.
                    MapAction.WALKING_ROUTE -> listOf(webRoute)
                    MapAction.NAVIGATE -> listOf("google.navigation:q=$point&mode=w", geoPin(point, label), webNavigate)
                }
            MapLinkPlatform.IOS -> {
                val appleQuery = label?.let(::encode) ?: point
                when (action) {
                    MapAction.SHOW_ON_MAP ->
                        listOf("comgooglemaps://?q=$point", "https://maps.apple.com/?ll=$point&q=$appleQuery", webPin)
                    // Neither Apple Maps nor Google Maps' documented iOS scheme has a link that starts
                    // navigation, so on iOS navigating is the route preview, one tap from Go/Start,
                    // and the iOS app offers only the other two actions.
                    MapAction.WALKING_ROUTE, MapAction.NAVIGATE ->
                        listOf(
                            "comgooglemaps://?daddr=$point&directionsmode=walking",
                            "https://maps.apple.com/?daddr=$point&dirflg=w",
                            webRoute,
                        )
                }
            }
            MapLinkPlatform.WEB ->
                when (action) {
                    MapAction.SHOW_ON_MAP -> listOf(webPin)
                    MapAction.WALKING_ROUTE -> listOf(webRoute)
                    MapAction.NAVIGATE -> listOf(webNavigate)
                }
        }
    }

    /** Whether [uri] is a web link, which any browser opens, rather than one only a maps app does. */
    fun isWebLink(uri: String): Boolean = uri.startsWith("https://")

    /** A `geo:` pin, labelled with [label] where the maps app shows labels. */
    private fun geoPin(
        point: String,
        label: String?,
    ) = "geo:$point?q=$point" + (label?.let { "(" + encode(it) + ")" } ?: "")

    /** Percent-encodes [text] as UTF-8, keeping only RFC 3986's unreserved characters. */
    internal fun encode(text: String): String =
        buildString {
            for (byte in text.encodeToByteArray()) {
                val c = byte.toInt() and BYTE_MASK
                if (c.toChar().isUnreserved()) {
                    append(c.toChar())
                } else {
                    append('%')
                    append(HEX[c shr NIBBLE_BITS])
                    append(HEX[c and NIBBLE_MASK])
                }
            }
        }

    private fun Char.isUnreserved() = this in 'A'..'Z' || this in 'a'..'z' || this in '0'..'9' || this in "-._~"

    private const val HEX = "0123456789ABCDEF"
    private const val BYTE_MASK = 0xFF
    private const val NIBBLE_BITS = 4
    private const val NIBBLE_MASK = 0x0F
}
