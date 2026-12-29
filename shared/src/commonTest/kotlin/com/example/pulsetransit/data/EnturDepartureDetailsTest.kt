package com.example.pulsetransit.data

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a departure's details need from Entur: its trip and line, and the trip's stops. */
class EnturDepartureDetailsTest {
    private val departureCache = FakeDepartureCacheDao()
    private val tripCache = FakeTripCacheDao()
    private val stopId = "NSR:StopPlace:5719"
    private val minute = 60 * 1000L

    private fun client(engine: MockEngine) =
        HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }

    private fun repo(engine: MockEngine) = EnturRepositoryImpl(client(engine), departureCache, tripCache)

    private fun ok(body: String) =
        MockEngine {
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }

    @Test
    fun `departures carry their trip and line details live and from the cache`() =
        runTest {
            val at = isoOslo(nowMillis() + 10 * minute)
            val body =
                """{"data":{"stopPlace":{"id":"$stopId","name":"Kantarellen legesenter","estimatedCalls":[
                   {"expectedDepartureTime":"$at","aimedDepartureTime":"$at","cancellation":false,
                    "realtimeState":"updated","date":"2026-10-16",
                    "destinationDisplay":{"frontText":"Holmlia stasjon"},
                    "quay":{"id":"NSR:Quay:10487","publicCode":"B"},
                    "serviceJourney":{"id":"RUT:ServiceJourney:1",
                      "line":{"publicCode":"73","name":"Holmlia stasjon - Brenna","transportMode":"bus",
                              "authority":{"name":"Ruter"},"operator":{"name":"Connect Bus AS"}},
                      "notices":[]},
                    "notices":[]}]}}}"""
            var online = true
            val engine =
                MockEngine {
                    if (!online) throw IOException("offline")
                    respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }
            val repo = repo(engine)

            val live = repo.getDepartures(stopId, limit = 15)
            online = false
            val cached = repo.getDepartures(stopId, limit = 15)

            assertFalse(live.isFromCache)
            assertTrue(cached.isFromCache)
            for (departure in listOf(live.data.single(), cached.data.single())) {
                assertEquals("B", departure.platform)
                assertEquals("Holmlia stasjon - Brenna", departure.lineName)
                assertEquals("Ruter", departure.authority)
                assertEquals("Connect Bus AS", departure.operator)
                assertEquals("RUT:ServiceJourney:1", departure.serviceJourneyId)
                assertEquals("2026-10-16", departure.serviceDate)
            }
        }

    @Test
    fun `a flight goes by its number - a train without a code by its line's name`() =
        runTest {
            val at = isoOslo(nowMillis() + 10 * minute)

            fun call(
                mode: String,
                name: String,
            ) = """{"expectedDepartureTime":"$at","aimedDepartureTime":"$at","cancellation":false,
                    "destinationDisplay":{"frontText":"Oslo"},
                    "serviceJourney":{"publicCode":"SK284","line":{"publicCode":null,"name":"$name","transportMode":"$mode"}},"notices":[]}"""
            val calls = call("air", "Oslo-Bergen") + "," + call("rail", "Bergensbanen")

            val departures = repo(ok("""{"data":{"stopPlace":{"id":"$stopId","name":"Bergen lufthavn","estimatedCalls":[$calls]}}}""")).getDepartures(stopId, limit = 15).data

            assertEquals(listOf("SK284", "Bergensbanen"), departures.map { it.line })
            assertEquals("Oslo-Bergen", departures.first().lineName)
        }

    @Test
    fun `what left a stop asks for departures only and names a flight by its number`() =
        runTest {
            val at = isoOslo(nowMillis())
            var asked = ""
            val engine =
                MockEngine { request ->
                    asked = (request.body as TextContent).text
                    respond(
                        """{"data":{"stopPlace":{"id":"$stopId","name":"Oslo lufthavn","estimatedCalls":[
                           {"expectedDepartureTime":"$at","destinationDisplay":{"frontText":"Bergen"},
                            "serviceJourney":{"id":"AVI:1","publicCode":"DY620","line":{"publicCode":null,"name":"Oslo-Bergen","transportMode":"air"}}}]}}}""",
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }

            val calls = repo(engine).getStopCalls(stopId, nowMillis(), rangeSeconds = 600)

            assertEquals(listOf("DY620"), calls.map { it.departure.line })
            assertTrue("arrivalDeparture: departures" in asked, "a trip that ends at the stop has not left it")
        }

    @Test
    fun `a blank platform code is no platform`() =
        runTest {
            val at = isoOslo(nowMillis() + 10 * minute)
            val body =
                """{"data":{"stopPlace":{"id":"$stopId","name":"Kantarellen legesenter","estimatedCalls":[
                   {"expectedDepartureTime":"$at","aimedDepartureTime":"$at","cancellation":false,
                    "destinationDisplay":{"frontText":"Brenna"},"quay":{"id":"NSR:Quay:10486","publicCode":""},
                    "serviceJourney":{"line":{"publicCode":"73"}},"notices":[]}]}}}"""

            val departure = repo(ok(body)).getDepartures(stopId, limit = 15).data.single()

            assertEquals(null, departure.platform)
        }

    @Test
    fun `a trip's stops are asked for by id and date with the client name`() =
        runTest {
            val requests = mutableListOf<HttpRequestData>()
            val engine =
                MockEngine { request ->
                    requests += request
                    respond(
                        """{"data":{"serviceJourney":{"estimatedCalls":[]}}}""",
                        HttpStatusCode.OK,
                        headersOf(HttpHeaders.ContentType, "application/json"),
                    )
                }

            repo(engine).getJourneyStops("RUT:ServiceJourney:1", "2026-10-16")

            val request = requests.single()
            assertTrue(request.headers["ET-Client-Name"]?.isNotBlank() == true)
            val variables =
                Json
                    .parseToJsonElement((request.body as TextContent).text)
                    .jsonObject["variables"]!!
                    .jsonObject
            assertEquals("RUT:ServiceJourney:1", variables["id"]!!.jsonPrimitive.content)
            assertEquals("2026-10-16", variables["date"]!!.jsonPrimitive.content)
        }

    @Test
    fun `a trip's stops use arrival times keep departure times and skip calls missing a time or a name`() =
        runTest {
            val body =
                """{"data":{"serviceJourney":{"estimatedCalls":[
                   {"expectedDepartureTime":"2026-10-16T20:29:00+02:00",
                    "quay":{"id":"Q1","name":"Mortensrud quay","stopPlace":{"id":"S1","name":"Mortensrud T"}}},
                   {"expectedArrivalTime":"2026-10-16T20:32:00+02:00","expectedDepartureTime":"2026-10-16T20:33:00+02:00",
                    "quay":{"id":"Q2","name":"Kantarellen legesenter"}},
                   {"quay":{"id":"Q3","stopPlace":{"id":"S3","name":"No time"}}},
                   {"expectedArrivalTime":"2026-10-16T20:42:00+02:00","cancellation":true,"quay":{"id":"Q4"}},
                   {"expectedArrivalTime":"2026-10-16T20:45:00+02:00","cancellation":true,
                    "quay":{"id":"Q5","stopPlace":{"id":"S5","name":"Holmlia stasjon"}}}
                ]}}}"""

            val stops = repo(ok(body)).getJourneyStops("RUT:ServiceJourney:1", "2026-10-16")

            assertEquals(
                listOf(
                    JourneyStop("Q1", "S1", "Mortensrud T", "2026-10-16T20:29:00+02:00", "2026-10-16T20:29:00+02:00"),
                    JourneyStop("Q2", null, "Kantarellen legesenter", "2026-10-16T20:32:00+02:00", "2026-10-16T20:33:00+02:00"),
                    JourneyStop("Q5", "S5", "Holmlia stasjon", "2026-10-16T20:45:00+02:00", isCancelled = true),
                ),
                stops,
            )
        }

    @Test
    fun `a trip's stops carry their quay's position for journey alerts`() =
        runTest {
            val body =
                """{"data":{"serviceJourney":{"estimatedCalls":[
                   {"expectedDepartureTime":"2026-10-16T20:29:00+02:00",
                    "quay":{"id":"Q1","latitude":59.8475,"longitude":10.8269,"stopPlace":{"id":"S1","name":"Mortensrud T"}}},
                   {"expectedArrivalTime":"2026-10-16T20:32:00+02:00","quay":{"id":"Q2","name":"No position"}}
                ]}}}"""

            val stops = repo(ok(body)).getJourneyStops("RUT:ServiceJourney:1", "2026-10-16")

            assertEquals(59.8475 to 10.8269, stops[0].latitude to stops[0].longitude)
            assertEquals(null to null, stops[1].latitude to stops[1].longitude)
        }

    @Test
    fun `route legs carry where they start and end and keep it in the cache`() =
        runTest {
            val body =
                """{"data":{"trip":{"tripPatterns":[{"expectedStartTime":"2026-10-16T20:29:00+02:00",
                   "expectedEndTime":"2026-10-16T20:50:00+02:00","duration":1260,"legs":[
                   {"mode":"foot","duration":300,"distance":400,
                    "fromPlace":{"name":"Origin","latitude":59.91,"longitude":10.75},
                    "toPlace":{"name":"Destination","latitude":59.92,"longitude":10.67}}]}]}}}"""

            val trip =
                repo(ok(body))
                    .getTripOptions(59.91, 10.75, StopPlace(id = "NSR:StopPlace:1", name = "Home"), count = 1)
                    .data
                    .single()
            val leg = trip.legs.single()

            assertEquals(listOf(59.91, 10.75, 59.92, 10.67), listOf(leg.fromLatitude, leg.fromLongitude, leg.toLatitude, leg.toLongitude))
            assertEquals(leg, leg.toCacheEntity().toTripLeg())
        }

    @Test
    fun `walks keep their way for the map and rides do not`() =
        runTest {
            val body =
                """{"data":{"trip":{"tripPatterns":[{"expectedStartTime":"2026-10-16T20:29:00+02:00",
                   "expectedEndTime":"2026-10-16T20:50:00+02:00","duration":1260,"legs":[
                   {"mode":"foot","duration":300,"distance":400,"pointsOnLink":{"points":"_p~iF~ps|U_ulLnnqC"}},
                   {"mode":"bus","duration":900,"distance":4000,"line":{"publicCode":"31"},
                    "pointsOnLink":{"points":"_mqNvxq`@"}}]}]}}}"""
            val requests = mutableListOf<HttpRequestData>()
            val engine =
                MockEngine { request ->
                    requests += request
                    respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
                }

            val legs =
                repo(engine)
                    .getTripOptions(59.91, 10.75, StopPlace(id = "NSR:StopPlace:1", name = "Home"), count = 1)
                    .data
                    .single()
                    .legs

            assertTrue((requests.single().body as TextContent).text.contains("pointsOnLink"))
            assertEquals(listOf("_p~iF~ps|U_ulLnnqC", null), legs.map { it.walkPath })
            assertEquals(legs[0], legs[0].toCacheEntity().toTripLeg())
        }

    @Test
    fun `a trip whose stops cannot be fetched has none`() =
        runTest {
            val stops = repo(MockEngine { throw IOException("offline") }).getJourneyStops("RUT:ServiceJourney:1", "2026-10-16")

            assertEquals(emptyList(), stops)
        }
}
