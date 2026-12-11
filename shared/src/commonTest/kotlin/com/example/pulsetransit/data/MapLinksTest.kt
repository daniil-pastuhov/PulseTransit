package com.example.pulsetransit.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MapLinksTest {
    private fun links(
        platform: MapLinkPlatform,
        action: MapAction,
        name: String? = "Jernbanetorget",
    ) = MapLinks.uris(platform, action, 59.9115, 10.7505, name)

    @Test
    fun `android pins the named place in a geo link and falls back to the web`() {
        assertEquals(
            listOf(
                "geo:59.9115,10.7505?q=59.9115,10.7505(Jernbanetorget)",
                "https://www.google.com/maps/search/?api=1&query=59.9115,10.7505",
            ),
            links(MapLinkPlatform.ANDROID, MapAction.SHOW_ON_MAP),
        )
    }

    @Test
    fun `the name of the pin is percent-encoded and left out when blank`() {
        assertEquals(
            "geo:59.9115,10.7505?q=59.9115,10.7505(Sk%C3%B8yen%20%28spor%201%29%20%26%20co)",
            links(MapLinkPlatform.ANDROID, MapAction.SHOW_ON_MAP, "Skøyen (spor 1) & co").first(),
        )
        assertEquals("geo:59.9115,10.7505?q=59.9115,10.7505", links(MapLinkPlatform.ANDROID, MapAction.SHOW_ON_MAP, " ").first())
        assertEquals("geo:59.9115,10.7505?q=59.9115,10.7505", links(MapLinkPlatform.ANDROID, MapAction.SHOW_ON_MAP, null).first())
    }

    @Test
    fun `android previews the route through the google maps web link`() {
        assertEquals(
            listOf("https://www.google.com/maps/dir/?api=1&destination=59.9115,10.7505&travelmode=walking"),
            links(MapLinkPlatform.ANDROID, MapAction.WALKING_ROUTE),
        )
    }

    @Test
    fun `android navigates in google maps then any map app then the web`() {
        assertEquals(
            listOf(
                "google.navigation:q=59.9115,10.7505&mode=w",
                "geo:59.9115,10.7505?q=59.9115,10.7505(Jernbanetorget)",
                "https://www.google.com/maps/dir/?api=1&destination=59.9115,10.7505&travelmode=walking&dir_action=navigate",
            ),
            links(MapLinkPlatform.ANDROID, MapAction.NAVIGATE),
        )
    }

    @Test
    fun `ios tries google maps then apple maps then the web`() {
        assertEquals(
            listOf(
                "comgooglemaps://?q=59.9115,10.7505",
                "https://maps.apple.com/?ll=59.9115,10.7505&q=Jernbanetorget",
                "https://www.google.com/maps/search/?api=1&query=59.9115,10.7505",
            ),
            links(MapLinkPlatform.IOS, MapAction.SHOW_ON_MAP),
        )
        assertEquals(
            "https://maps.apple.com/?ll=59.9115,10.7505&q=59.9115,10.7505",
            links(MapLinkPlatform.IOS, MapAction.SHOW_ON_MAP, null)[1],
        )
        assertEquals(
            listOf(
                "comgooglemaps://?daddr=59.9115,10.7505&directionsmode=walking",
                "https://maps.apple.com/?daddr=59.9115,10.7505&dirflg=w",
                "https://www.google.com/maps/dir/?api=1&destination=59.9115,10.7505&travelmode=walking",
            ),
            links(MapLinkPlatform.IOS, MapAction.WALKING_ROUTE),
        )
        // No documented iOS link starts navigation: it is the route preview there.
        assertEquals(links(MapLinkPlatform.IOS, MapAction.WALKING_ROUTE), links(MapLinkPlatform.IOS, MapAction.NAVIGATE))
    }

    @Test
    fun `every action ends in a web link`() {
        for (platform in MapLinkPlatform.entries) {
            for (action in MapAction.entries) {
                assertTrue(MapLinks.isWebLink(links(platform, action).last()), "$platform $action")
            }
        }
        assertEquals(1, links(MapLinkPlatform.WEB, MapAction.NAVIGATE).size)
    }
}
