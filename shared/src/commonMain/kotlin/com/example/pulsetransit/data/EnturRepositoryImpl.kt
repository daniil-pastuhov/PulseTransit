package com.example.pulsetransit.data

import com.example.pulsetransit.data.cache.DepartureCacheDao
import com.example.pulsetransit.data.cache.TripCacheDao
import com.example.pulsetransit.data.onboard.PassingCall
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

@Suppress("LargeClass", "TooManyFunctions") // every Entur call and its cache; the queries are in their own files
class EnturRepositoryImpl(
    private val client: HttpClient,
    private val departureCache: DepartureCacheDao,
    private val tripCache: TripCacheDao,
    private val clock: Clock = Clock.System,
) : EnturRepository {
    private val clientNameHeader = "ET-Client-Name"
    private val clientNameValue = "personal-pulsetransit"
    private val lineIdLookup = LineIdLookup(client, clientNameHeader, clientNameValue)

    private companion object {
        /** How long departed rows are kept before pruning, purely to bound cache growth. */
        const val PRUNE_AFTER_MS = 6 * 60 * 60 * 1000L

        /**
         * The geocoder also indexes foreign stops (Berlin, Stockholm…) the app has no departures
         * for. Its `countries` filter takes the lower-case ISO 3166-1 alpha-2 code: "NOR" matches
         * nothing at all.
         */
        const val NORWAY = "no"

        const val COORDINATE_DECIMALS = 4
        const val COORDINATE_SCALE = 10_000.0

        /** What both trip queries ask of a route: enough per leg for the board and its details. */
        val TRIP_PATTERN_FRAGMENT =
            """
            fragment TripPatternFields on TripPattern {
              expectedStartTime
              expectedEndTime
              duration
              legs {
                mode
                duration
                distance
                expectedStartTime
                expectedEndTime
                aimedStartTime
                realtime
                serviceDate
                line {
                  publicCode
                  name
                  authority {
                    name
                  }
                }
                fromPlace {
                  name
                  latitude
                  longitude
                  quay {
                    id
                    publicCode
                  }
                }
                toPlace {
                  name
                  latitude
                  longitude
                  quay {
                    id
                  }
                }
                fromEstimatedCall {
                  destinationDisplay {
                    frontText
                  }
                  notices {
                    text
                  }
                }
                serviceJourney {
                  id
                  publicCode
                  notices {
                    text
                  }
                }
                pointsOnLink {
                  points
                }
              }
            }
            """.trimIndent()
    }

    // Geocoder V3 response data structures
    @Serializable
    private data class GeoJsonResponse(
        val features: List<GeoJsonFeature> = emptyList(),
    )

    @Serializable
    private data class GeoJsonFeature(
        val geometry: GeoJsonGeometry? = null,
        val properties: GeoJsonProperties? = null,
    )

    @Serializable
    private data class GeoJsonGeometry(
        val type: String,
        val coordinates: List<Double> = emptyList(), // [lon, lat]
    )

    @Serializable
    private data class GeoJsonProperties(
        val id: String,
        val layer: String? = null,
        val names: GeoJsonNames? = null,
        val address: GeoJsonAddress? = null,
    )

    @Serializable
    private data class GeoJsonNames(
        val default: String,
        val display: String? = null,
    )

    @Serializable
    private data class GeoJsonAddress(
        val locality: String? = null,
    )

    // GraphQL response data structures
    @Serializable
    private data class GraphQLRequest(
        val query: String,
        val variables: JsonObject,
    )

    @Serializable
    private data class GraphQLResponse<T>(
        val data: T? = null,
        val errors: List<GraphQLError>? = null,
    )

    @Serializable
    private data class GraphQLError(
        val message: String,
    )

    @Serializable
    private data class StopPlaceData(
        val stopPlace: StopPlaceGraphQL? = null,
        // Entur answers an unknown quay id with a null entry rather than an error.
        val quays: List<QuayGraphQL?>? = null,
    )

    @Serializable
    private data class TripData(
        val trip: TripGraphQL? = null,
    )

    @Serializable
    private data class TripGraphQL(
        val tripPatterns: List<TripPatternGraphQL> = emptyList(),
    )

    @Serializable
    private data class TripPatternGraphQL(
        val expectedStartTime: String,
        val expectedEndTime: String? = null,
        val duration: Long,
        val legs: List<LegGraphQL> = emptyList(),
    )

    @Serializable
    private data class LegGraphQL(
        val mode: String? = null,
        val duration: Long = 0,
        val distance: Double = 0.0,
        val expectedStartTime: String? = null,
        val expectedEndTime: String? = null,
        val aimedStartTime: String? = null,
        val realtime: Boolean = false,
        val serviceDate: String? = null,
        val line: LineGraphQL? = null,
        val fromPlace: TripPlaceGraphQL? = null,
        val toPlace: TripPlaceGraphQL? = null,
        val fromEstimatedCall: LegCallGraphQL? = null,
        val serviceJourney: ServiceJourneyGraphQL? = null,
        val pointsOnLink: PointsOnLinkGraphQL? = null,
    )

    /** A leg's way, as a Google encoded polyline. */
    @Serializable
    private data class PointsOnLinkGraphQL(
        val points: String? = null,
    )

    @Serializable
    private data class TripPlaceGraphQL(
        val name: String? = null,
        val latitude: Double? = null,
        val longitude: Double? = null,
        val quay: QuayIdGraphQL? = null,
    )

    @Serializable
    private data class LegCallGraphQL(
        val destinationDisplay: DestinationDisplayGraphQL? = null,
        val notices: List<NoticeGraphQL> = emptyList(),
    )

    @Serializable
    private data class StopPlaceGraphQL(
        val id: String,
        val name: String,
        val estimatedCalls: List<EstimatedCallGraphQL> = emptyList(),
        val quays: List<QuayGraphQL> = emptyList(),
    )

    @Serializable
    private data class QuayGraphQL(
        val id: String,
        val publicCode: String? = null,
        val name: String? = null,
        val description: String? = null,
        val stopPlace: StopPlaceRefGraphQL? = null,
        val lines: List<LineRefGraphQL> = emptyList(),
        val estimatedCalls: List<EstimatedCallGraphQL> = emptyList(),
    ) {
        fun toQuay() =
            Quay(
                id = id,
                publicCode = publicCode,
                name = name,
                description = description,
                lines =
                    lines
                        .mapNotNull { it.publicCode?.takeIf(String::isNotBlank) }
                        .distinct()
                        .sortedWith(::naturalCompare),
                destinations =
                    estimatedCalls
                        .mapNotNull { it.destinationDisplay?.frontText?.takeIf(String::isNotBlank) }
                        .distinct(),
                stopPlaceId = stopPlace?.id,
                stopPlaceName = stopPlace?.name,
                stopPlaceMode = stopPlace?.transportMode?.filterNotNull()?.singleOrNull(),
            )
    }

    @Serializable
    private data class StopPlaceRefGraphQL(
        val id: String,
        val name: String? = null,
        val transportMode: List<String?>? = null,
    )

    @Serializable
    private data class LineRefGraphQL(
        val publicCode: String? = null,
    )

    @Serializable
    private data class EstimatedCallGraphQL(
        val expectedDepartureTime: String? = null,
        val aimedDepartureTime: String? = null,
        val cancellation: Boolean = false,
        val realtimeState: String? = null,
        val destinationDisplay: DestinationDisplayGraphQL? = null,
        val serviceJourney: ServiceJourneyGraphQL? = null,
        val notices: List<NoticeGraphQL> = emptyList(),
        val quay: QuayIdGraphQL? = null,
        val date: String? = null,
    )

    @Serializable
    private data class QuayIdGraphQL(
        val id: String,
        val publicCode: String? = null,
    )

    @Serializable
    private data class NamedGraphQL(
        val name: String? = null,
    )

    @Serializable
    private data class NoticeGraphQL(
        val text: String? = null,
    )

    @Serializable
    private data class DestinationDisplayGraphQL(
        val frontText: String? = null,
    )

    @Serializable
    private data class ServiceJourneyGraphQL(
        val id: String? = null,
        val publicCode: String? = null,
        val line: LineGraphQL? = null,
        val notices: List<NoticeGraphQL> = emptyList(),
    )

    @Serializable
    private data class LineGraphQL(
        val publicCode: String? = null,
        val name: String? = null,
        val transportMode: String? = null,
        val authority: NamedGraphQL? = null,
        val operator: NamedGraphQL? = null,
    )

    override suspend fun searchStopPlaces(query: String): List<StopPlace>? {
        if (query.isBlank()) return emptyList()
        return try {
            val response =
                client
                    .get("https://api.entur.io/geocoder/v3/autocomplete") {
                        header(clientNameHeader, clientNameValue)
                        parameter("q", query)
                        parameter("layers", "stopPlace")
                        parameter("limit", 15)
                        parameter("countries", NORWAY)
                    }

            response.stopPlaces()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    override suspend fun searchPlaces(
        query: String,
        focusLat: Double?,
        focusLon: Double?,
    ): List<StopPlace>? {
        if (query.isBlank()) return emptyList()
        return try {
            val response =
                client
                    .get("https://api.entur.io/geocoder/v3/autocomplete") {
                        header(clientNameHeader, clientNameValue)
                        parameter("q", query)
                        // groupOfStopPlaces is left out: the trip planner can't route to one.
                        // street is its own layer: "address" alone finds no street by name in a query without a digit.
                        parameter("layers", "stopPlace,address,street,poi,place")
                        parameter("limit", 15)
                        parameter("countries", NORWAY)
                        if (focusLat != null && focusLon != null) {
                            parameter("lat", focusLat)
                            parameter("lon", focusLon)
                        }
                    }

            response.stopPlaces()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** The places in the geocoder's answer; null for an error, whose JSON body would read as no places at all. */
    private suspend fun HttpResponse.stopPlaces(): List<StopPlace>? = if (status.isSuccess()) body<GeoJsonResponse>().features.mapNotNull { it.toStopPlace() } else null

    private fun GeoJsonFeature.toStopPlace(): StopPlace? {
        val props = properties ?: return null
        val kind =
            when (props.layer) {
                "address", "street" -> PlaceKind.ADDRESS
                "poi" -> PlaceKind.POI
                "place" -> PlaceKind.PLACE
                // Absent on older responses, which only ever asked for stop places.
                else -> PlaceKind.STOP
            }
        return StopPlace(
            id = props.id,
            name = props.names?.default ?: "Unknown",
            locality = props.address?.locality,
            latitude = geometry?.coordinates?.getOrNull(1),
            longitude = geometry?.coordinates?.getOrNull(0),
            kind = kind,
        )
    }

    /**
     * The trip planner only knows NSR ids; an address or POI id finds no trips at all, so those
     * are routed to their coordinates instead.
     */
    private fun StopPlace.toTripLocation(): JsonObject {
        val lat = latitude
        val lon = longitude
        return buildJsonObject {
            if (kind != PlaceKind.STOP && lat != null && lon != null) {
                put("name", name)
                putJsonObject("coordinates") {
                    put("latitude", lat)
                    put("longitude", lon)
                }
            } else {
                put("place", id)
            }
        }
    }

    override suspend fun getNearbyStopPlaces(
        lat: Double,
        lon: Double,
        radiusKm: Double,
    ): List<StopPlace>? =
        try {
            val response =
                client
                    .get("https://api.entur.io/geocoder/v3/reverse") {
                        header(clientNameHeader, clientNameValue)
                        parameter("lat", lat)
                        parameter("lon", lon)
                        parameter("radius", radiusKm)
                        parameter("layers", "stopPlace")
                        parameter("limit", 20)
                        parameter("countries", NORWAY)
                    }

            response.stopPlaces()
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }

    // Length here is the inlined GraphQL query string, not branching logic.
    @Suppress("LongMethod", "CyclomaticComplexMethod")
    override suspend fun getDepartures(
        stopId: String,
        limit: Int,
        quayIds: Set<String>?,
        timeRangeSeconds: Int,
    ): Sourced<List<Departure>> {
        val queryStr =
            """
            query GetDepartures(${'$'}id: String!, ${'$'}limit: Int!, ${'$'}timeRange: Int!, ${'$'}quayIds: [String]!, ${'$'}byQuay: Boolean!) {
              stopPlace(id: ${'$'}id) {
                id
                name
                estimatedCalls(numberOfDepartures: ${'$'}limit, timeRange: ${'$'}timeRange, includeCancelledTrips: true) @skip(if: ${'$'}byQuay) {
                  ...Call
                }
              }
              quays(ids: ${'$'}quayIds) @include(if: ${'$'}byQuay) {
                id
                estimatedCalls(numberOfDepartures: ${'$'}limit, timeRange: ${'$'}timeRange, includeCancelledTrips: true) {
                  ...Call
                }
              }
            }

            fragment Call on EstimatedCall {
              expectedDepartureTime
              aimedDepartureTime
              cancellation
              realtimeState
              date
              destinationDisplay {
                frontText
              }
              quay {
                id
                publicCode
              }
              serviceJourney {
                id
                publicCode
                line {
                  publicCode
                  name
                  transportMode
                  authority {
                    name
                  }
                  operator {
                    name
                  }
                }
                notices {
                  text
                }
              }
              notices {
                text
              }
            }
            """.trimIndent()

        // With a quay selection, ask each quay for its own departures. Filtering the stop's calls
        // here instead lets a busy quay use up the whole limit: at a station shared with a bus
        // terminal, the trains drop out of the next [limit] calls and the board shows none.
        val byQuay = !quayIds.isNullOrEmpty()
        val variables =
            buildJsonObject {
                put("id", stopId)
                put("limit", limit)
                put("timeRange", timeRangeSeconds)
                putJsonArray("quayIds") { quayIds.orEmpty().forEach { add(it) } }
                put("byQuay", byQuay)
            }

        val now = clock.now().toEpochMilliseconds()

        return try {
            val response: GraphQLResponse<StopPlaceData> =
                client
                    .post("https://api.entur.io/journey-planner/v3/graphql") {
                        header(clientNameHeader, clientNameValue)
                        contentType(ContentType.Application.Json)
                        setBody(GraphQLRequest(queryStr, variables))
                    }.body()

            val data = response.data
            // A response without the stop is an API-level failure, not an empty stop, so it
            // falls back rather than wiping the cache.
            if (data?.stopPlace == null) return departuresFromCache(stopId, now)
            val estimatedCalls =
                if (byQuay) {
                    // Stable sort, so calls tied on time keep Entur's order within each quay.
                    data.quays
                        .orEmpty()
                        .filterNotNull()
                        .flatMap { it.estimatedCalls }
                        .sortedBy { call -> (call.expectedDepartureTime ?: call.aimedDepartureTime)?.let(::parseIsoToMillis) }
                        .take(limit)
                } else {
                    data.stopPlace.estimatedCalls
                }

            val departures =
                estimatedCalls
                    .filter { call -> quayIds == null || quayIds.contains(call.quay?.id) }
                    .map { call ->
                        val delay =
                            try {
                                val expected = call.expectedDepartureTime?.let { parseIsoToMillis(it) }
                                val aimed = call.aimedDepartureTime?.let { parseIsoToMillis(it) }
                                if (expected != null && aimed != null) {
                                    ((expected - aimed) / 60000).toInt()
                                } else {
                                    0
                                }
                            } catch (_: Exception) {
                                0
                            }

                        val notices =
                            (
                                call.notices.mapNotNull { it.text } +
                                    call.serviceJourney
                                        ?.notices
                                        ?.mapNotNull { it.text }
                                        .orEmpty()
                            ).distinct()

                        Departure(
                            line = lineLabel(call.serviceJourney?.line, call.serviceJourney, call.serviceJourney?.line?.transportMode) ?: "?",
                            destination = call.destinationDisplay?.frontText ?: "Unknown",
                            expectedTime = call.expectedDepartureTime ?: call.aimedDepartureTime ?: "",
                            aimedTime = call.aimedDepartureTime ?: "",
                            isRealtime = call.realtimeState != null && call.realtimeState != "scheduled",
                            isCancelled = call.cancellation,
                            transportMode = call.serviceJourney?.line?.transportMode,
                            delayMinutes = delay,
                            notices = notices,
                            quayId = call.quay?.id,
                            platform = call.quay?.publicCode?.takeIf(String::isNotBlank),
                            lineName =
                                call.serviceJourney
                                    ?.line
                                    ?.name
                                    ?.takeIf(String::isNotBlank),
                            authority =
                                call.serviceJourney
                                    ?.line
                                    ?.authority
                                    ?.name
                                    ?.takeIf(String::isNotBlank),
                            operator =
                                call.serviceJourney
                                    ?.line
                                    ?.operator
                                    ?.name
                                    ?.takeIf(String::isNotBlank),
                            serviceJourneyId = call.serviceJourney?.id,
                            serviceDate = call.date,
                        )
                    }

            departureCache.replaceStop(
                stopId,
                departures.mapIndexed { index, departure -> departure.toCacheEntity(stopId, index, now) },
            )
            departureCache.pruneDepartedBefore(now - PRUNE_AFTER_MS)
            Sourced.live(departures)
        } catch (e: Exception) {
            e.printStackTrace()
            departuresFromCache(stopId, now)
        }
    }

    /**
     * Last good departures for [stopId], minus anything already due. Note the cache mirrors the
     * quay selection in force when it was written, so a selection changed while offline only
     * takes effect on the next successful fetch.
     */
    private suspend fun departuresFromCache(
        stopId: String,
        nowMillis: Long,
    ): Sourced<List<Departure>> {
        val cached = departureCache.getUpcoming(stopId, nowMillis)
        val fetchedAt = cached.firstOrNull()?.fetchedAt ?: return Sourced.failed(emptyList())
        return Sourced.cached(cached.map { it.toDeparture() }, fetchedAt)
    }

    override suspend fun getJourneyStops(
        serviceJourneyId: String,
        serviceDate: String,
    ): List<JourneyStop> = client.fetchJourneyStops(serviceJourneyId, serviceDate, clientNameHeader, clientNameValue)

    override suspend fun getStopPlaceWithQuays(stopId: String): StopPlace? {
        val queryStr =
            """
            query GetStopPlace(${'$'}id: String!) {
              stopPlace(id: ${'$'}id) {
                id
                name
                quays {
                  id
                  publicCode
                  name
                  description
                  stopPlace {
                    id
                    name
                    transportMode
                  }
                  lines {
                    publicCode
                  }
                  estimatedCalls(numberOfDepartures: 10, timeRange: 43200) {
                    destinationDisplay {
                      frontText
                    }
                  }
                }
              }
            }
            """.trimIndent()

        val variables =
            buildJsonObject {
                put("id", stopId)
            }

        return try {
            val response: GraphQLResponse<StopPlaceData> =
                client
                    .post("https://api.entur.io/journey-planner/v3/graphql") {
                        header(clientNameHeader, clientNameValue)
                        contentType(ContentType.Application.Json)
                        setBody(GraphQLRequest(queryStr, variables))
                    }.body()

            val stop = response.data?.stopPlace ?: return null
            StopPlace(
                id = stop.id,
                name = stop.name,
                quays =
                    stop.quays
                        // A parent stop lists taxi ranks and unused bus bays too. Nothing ever
                        // departs from them, so they would only be noise in the quay picker.
                        .filter { it.lines.isNotEmpty() || it.estimatedCalls.isNotEmpty() }
                        .map { it.toQuay() },
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // Length here is the inlined GraphQL query string, not branching logic.
    @Suppress("LongMethod")
    override suspend fun getTripOptions(
        lat: Double,
        lon: Double,
        to: StopPlace,
        count: Int,
        options: RouteOptions,
    ): Sourced<List<TripInfo>> {
        val now = clock.now().toEpochMilliseconds()
        val routeKey = routeKey(lat, lon, to.id) + options.cacheKeySuffix
        val wanted = count.coerceAtLeast(1)
        val fetched = cachedRouteCount(wanted)

        val queryStr =
            """
            query GetTrip(${'$'}lat: Float!, ${'$'}lon: Float!, ${'$'}to: Location!, $TRIP_OPTION_VARIABLES) {
              trip(
                from: { coordinates: { latitude: ${'$'}lat, longitude: ${'$'}lon } }
                to: ${'$'}to
                $TRIP_OPTION_ARGUMENTS
              ) {
                tripPatterns {
                  ...TripPatternFields
                }
              }
            }
            """.trimIndent() + "\n" + TRIP_PATTERN_FRAGMENT

        return try {
            val variables =
                buildJsonObject {
                    put("lat", lat)
                    put("lon", lon)
                    put("to", to.toTripLocation())
                    putRouteOptions(options, fetched, lineIdLookup.lineIds(options.bannedLines))
                }
            val response: GraphQLResponse<TripData> =
                client
                    .post("https://api.entur.io/journey-planner/v3/graphql") {
                        header(clientNameHeader, clientNameValue)
                        contentType(ContentType.Application.Json)
                        setBody(GraphQLRequest(queryStr, variables))
                    }.body()

            val trips =
                response.data
                    ?.trip
                    ?.tripPatterns
                    .orEmpty()
                    .map(::parseTripPattern)
                    .notLeftBefore(now, options)
                    .withoutBeatenWalks(options.time.isArriveBy)
                    .rankedBy(options.preference, options.time.isArriveBy)
                    .take(fetched)
            if (trips.isEmpty()) {
                return Sourced(emptyList())
            }

            tripCache.replaceRoute(routeKey, trips.mapIndexed { index, trip -> trip.toCacheEntity(routeKey, index, now) })
            tripCache.pruneStartedBefore(now - PRUNE_AFTER_MS)
            Sourced.live(trips.take(wanted).bestThenByDeparture(options))
        } catch (e: Exception) {
            e.printStackTrace()
            val cached = tripCache.getUpcoming(routeKey, now)
            if (cached.isEmpty()) {
                Sourced.failed(emptyList())
            } else {
                Sourced.cached(cached.take(wanted).map { it.toTripInfo() }.bestThenByDeparture(options), cached.minOf { it.fetchedAt })
            }
        }
    }

    override suspend fun getPassingCalls(
        lat: Double,
        lon: Double,
        radiusMeters: Int,
        startMillis: Long,
        rangeSeconds: Int,
    ): List<PassingCall> = client.fetchPassingCalls(lat, lon, radiusMeters, startMillis, rangeSeconds, clientNameHeader, clientNameValue)

    override suspend fun getStopCalls(
        stopId: String,
        startMillis: Long,
        rangeSeconds: Int,
    ): List<PassingCall> = client.fetchStopCalls(stopId, startMillis, rangeSeconds, clientNameHeader, clientNameValue)

    override suspend fun getTripOptionsOnBoard(
        fromQuayId: String,
        atMillis: Long,
        to: StopPlace,
        count: Int,
        options: RouteOptions,
    ): Sourced<List<TripInfo>> {
        val now = clock.now().toEpochMilliseconds()
        // Planned for a moving time, so the key leaves the time out: offline, the last answer for
        // this stop still serves, minus routes already under way.
        val routeKey = "ride:$fromQuayId>${to.id}" + options.copy(time = TripTime.Now).cacheKeySuffix
        val wanted = count.coerceAtLeast(1)
        val fetched = cachedRouteCount(wanted)
        val timed = options.copy(time = TripTime.DepartAt(atMillis))
        val queryStr =
            """
            query GetTrip(${'$'}from: String!, ${'$'}to: Location!, $TRIP_OPTION_VARIABLES) {
              trip(
                from: { place: ${'$'}from }
                to: ${'$'}to
                $TRIP_OPTION_ARGUMENTS
              ) {
                tripPatterns {
                  ...TripPatternFields
                }
              }
            }
            """.trimIndent() + "\n" + TRIP_PATTERN_FRAGMENT
        return try {
            val variables =
                buildJsonObject {
                    put("from", fromQuayId)
                    put("to", to.toTripLocation())
                    putRouteOptions(timed, fetched, lineIdLookup.lineIds(options.bannedLines))
                }
            val response: GraphQLResponse<TripData> =
                client
                    .post("https://api.entur.io/journey-planner/v3/graphql") {
                        header(clientNameHeader, clientNameValue)
                        contentType(ContentType.Application.Json)
                        setBody(GraphQLRequest(queryStr, variables))
                    }.body()
            // Every route starts at the same stop at about the same time, so the one that
            // arrives first is the fastest; the preset then re-ranks as anywhere else.
            val trips =
                response.data
                    ?.trip
                    ?.tripPatterns
                    .orEmpty()
                    .map(::parseTripPattern)
                    .withoutBeatenWalks()
                    .sortedWith(compareBy(nullsLast()) { it.expectedEndTime })
                    .rankedBy(options.preference)
                    .take(fetched)
            if (trips.isEmpty()) return Sourced(emptyList())
            tripCache.replaceRoute(routeKey, trips.mapIndexed { index, trip -> trip.toCacheEntity(routeKey, index, now) })
            tripCache.pruneStartedBefore(now - PRUNE_AFTER_MS)
            Sourced.live(trips.take(wanted).bestThenByDeparture(timed))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            tripsFromCache(routeKey, now, wanted, timed)
        }
    }

    override suspend fun getFastestTrip(
        fromIds: List<String>,
        to: StopPlace,
        options: RouteOptions,
    ): Sourced<TripInfo?> {
        val trips = getTripOptionsFromStops(fromIds = fromIds, to = to, count = 1, options = options)
        return Sourced(trips.data.firstOrNull(), trips.fetchedAtMillis, trips.failed)
    }

    // Length here is the inlined GraphQL query string, not branching logic.
    @Suppress("LongMethod")
    override suspend fun getTripOptionsFromStops(
        fromIds: List<String>,
        to: StopPlace,
        count: Int,
        options: RouteOptions,
    ): Sourced<List<TripInfo>> {
        if (fromIds.isEmpty()) return Sourced(emptyList())

        val now = clock.now().toEpochMilliseconds()
        val routeKey = routeKey(fromIds, to.id) + options.cacheKeySuffix
        val wanted = count.coerceAtLeast(1)
        val fetched = cachedRouteCount(wanted)
        // The best [fetched] routes from each origin that has any, each origin's best first.
        val bestByOrigin = mutableListOf<TripInfo>()
        // Tracked so that "every origin failed" falls back to the cache, while "the API answered
        // but found no trips" is reported honestly as no trips.
        var anyRequestFailed = false

        for (fromId in fromIds) {
            val queryStr =
                """
                query GetTrip(${'$'}from: String!, ${'$'}to: Location!, $TRIP_OPTION_VARIABLES) {
                  trip(
                    from: { place: ${'$'}from }
                    to: ${'$'}to
                    $TRIP_OPTION_ARGUMENTS
                  ) {
                    tripPatterns {
                      ...TripPatternFields
                    }
                  }
                }
                """.trimIndent() + "\n" + TRIP_PATTERN_FRAGMENT

            try {
                val variables =
                    buildJsonObject {
                        put("from", fromId)
                        put("to", to.toTripLocation())
                        putRouteOptions(options, fetched, lineIdLookup.lineIds(options.bannedLines))
                    }
                val response: GraphQLResponse<TripData> =
                    client
                        .post("https://api.entur.io/journey-planner/v3/graphql") {
                            header(clientNameHeader, clientNameValue)
                            contentType(ContentType.Application.Json)
                            setBody(GraphQLRequest(queryStr, variables))
                        }.body()

                bestByOrigin +=
                    response.data
                        ?.trip
                        ?.tripPatterns
                        .orEmpty()
                        .map(::parseTripPattern)
                        .notLeftBefore(now, options)
                        .withoutBeatenWalks(options.time.isArriveBy)
                        .rankedBy(options.preference, options.time.isArriveBy)
                        .take(fetched)
            } catch (e: Exception) {
                e.printStackTrace()
                anyRequestFailed = true
            }
        }

        // One origin's walk may be its best, yet lose to the ride from another.
        val candidates = bestByOrigin.withoutBeatenWalks(options.time.isArriveBy)
        val ranked =
            when {
                options.preference != RoutePreference.FASTEST -> candidates.rankedBy(options.preference, options.time.isArriveBy)
                // To arrive by a time, the best route is the one that lets you leave latest.
                options.time.isArriveBy -> candidates.sortedByDescending { it.expectedStartTime }
                else -> candidates.sortedBy { it.expectedStartTime }
            }
        // A route is whatever Entur returned, later departures of the same line included; only the
        // very same departure found from two origins is listed once, as the better of the two.
        val trips = ranked.distinctBy(::sameDeparture).take(fetched)
        if (trips.isEmpty()) {
            // Only reach for the cache when the network is the reason we have nothing.
            return if (anyRequestFailed) tripsFromCache(routeKey, now, wanted, options) else Sourced(emptyList())
        }

        tripCache.replaceRoute(routeKey, trips.mapIndexed { index, trip -> trip.toCacheEntity(routeKey, index, now) })
        tripCache.pruneStartedBefore(now - PRUNE_AFTER_MS)
        return Sourced.live(trips.take(wanted).bestThenByDeparture(options))
    }

    /**
     * Drops routes that have already left. Only routes found to arrive by a time can have: Entur
     * plans back from the arrival, so a deadline close at hand turns up departures in the past.
     */
    private fun List<TripInfo>.notLeftBefore(
        nowMillis: Long,
        options: RouteOptions,
    ): List<TripInfo> =
        if (!options.time.isArriveBy) {
            this
        } else {
            filter { trip -> parseIsoToMillis(trip.expectedStartTime)?.let { it >= nowMillis } ?: true }
        }

    /**
     * The best route first, then the others by when they leave, as a list of later departures is
     * read: Entur's order goes by arrival, transfers and walking too. For the routes returned only,
     * once cut to how many were asked for: which those are is the ranking's to say. A search to
     * arrive by a time keeps its order, latest departure first.
     */
    private fun List<TripInfo>.bestThenByDeparture(options: RouteOptions): List<TripInfo> = if (options.time.isArriveBy) this else take(1) + drop(1).sortedBy { parseIsoToMillis(it.expectedStartTime) ?: Long.MAX_VALUE }

    private fun parseTripPattern(pattern: TripPatternGraphQL): TripInfo {
        // The first leg may be a foot leg (line == null); use the first transit leg for line/origin
        val transitLeg = pattern.legs.firstOrNull { it.line != null }
        return TripInfo(
            destinationName = "", // Will be filled by ViewModel or if we query for destination separately
            expectedStartTime = pattern.expectedStartTime,
            expectedEndTime = pattern.expectedEndTime,
            lineName = transitLeg?.let { lineLabel(it.line, it.serviceJourney, it.mode) } ?: "?",
            durationMinutes = shownMinutes(pattern.expectedStartTime, pattern.expectedEndTime, pattern.duration),
            originName =
                transitLeg?.fromPlace?.name ?: pattern.legs
                    .firstOrNull()
                    ?.fromPlace
                    ?.name ?: "Unknown",
            legs = pattern.legs.map(::parseLeg),
        )
    }

    private fun lineLabel(
        line: LineGraphQL?,
        journey: ServiceJourneyGraphQL?,
        mode: String?,
    ): String? = lineLabel(line?.publicCode, journey?.publicCode, line?.name, mode)

    /** How long a trip or ride takes, to match its times as shown; from [seconds] when one is missing. */
    private fun shownMinutes(
        start: String?,
        end: String?,
        seconds: Long,
    ): Int = (if (start != null && end != null) minutesBetween(start, end) else null)?.toInt() ?: seconds.seconds.inWholeMinutes.toInt()

    private fun parseLeg(leg: LegGraphQL) =
        TripLeg(
            mode = leg.mode,
            lineName = lineLabel(leg.line, leg.serviceJourney, leg.mode),
            fromName = leg.fromPlace?.name,
            // A walk keeps its own length, so a transfer of seconds stays out of sight.
            durationMinutes =
                if (leg.line == null) (leg.duration / 60).toInt() else shownMinutes(leg.expectedStartTime, leg.expectedEndTime, leg.duration),
            toName = leg.toPlace?.name,
            expectedStartTime = leg.expectedStartTime,
            expectedEndTime = leg.expectedEndTime,
            aimedStartTime = leg.aimedStartTime,
            distanceMeters = leg.distance.roundToInt(),
            isRealtime = leg.realtime,
            platform =
                leg.fromPlace
                    ?.quay
                    ?.publicCode
                    ?.takeIf(String::isNotBlank),
            destination =
                leg.fromEstimatedCall
                    ?.destinationDisplay
                    ?.frontText
                    ?.takeIf(String::isNotBlank),
            lineFullName = leg.line?.name?.takeIf(String::isNotBlank),
            authority =
                leg.line
                    ?.authority
                    ?.name
                    ?.takeIf(String::isNotBlank),
            notices =
                (
                    leg.fromEstimatedCall
                        ?.notices
                        .orEmpty()
                        .mapNotNull { it.text } +
                        leg.serviceJourney
                            ?.notices
                            .orEmpty()
                            .mapNotNull { it.text }
                ).distinct(),
            serviceJourneyId = leg.serviceJourney?.id,
            serviceDate = leg.serviceDate,
            fromQuayId = leg.fromPlace?.quay?.id,
            toQuayId = leg.toPlace?.quay?.id,
            fromLatitude = leg.fromPlace?.latitude,
            fromLongitude = leg.fromPlace?.longitude,
            toLatitude = leg.toPlace?.latitude,
            toLongitude = leg.toPlace?.longitude,
            // Rides' ways are long and no map draws them, so only walks keep theirs.
            walkPath = leg.pointsOnLink?.points?.takeIf { leg.line == null && it.isNotEmpty() },
        )

    /** Stable key for an origin set and destination, independent of the order favourites are in. */
    private fun routeKey(
        fromIds: List<String>,
        toId: String,
    ): String = fromIds.sorted().joinToString(",") + ">" + toId

    private fun routeKey(
        lat: Double,
        lon: Double,
        toId: String,
    ): String = "${fixed4(lat)},${fixed4(lon)}>$toId"

    /**
     * [value] with exactly four decimals and a dot ("59.9149"), in every locale. Four decimals is
     * about 11 m, close enough that nearby requests share a cache entry.
     */
    private fun fixed4(value: Double): String {
        val scaled = (abs(value) * COORDINATE_SCALE).roundToLong()
        val sign = if (value < 0 && scaled != 0L) "-" else ""
        val fraction = (scaled % COORDINATE_SCALE.toLong()).toString().padStart(COORDINATE_DECIMALS, '0')
        return "$sign${scaled / COORDINATE_SCALE.toLong()}.$fraction"
    }

    private suspend fun tripsFromCache(
        routeKey: String,
        nowMillis: Long,
        wanted: Int,
        options: RouteOptions,
    ): Sourced<List<TripInfo>> {
        val cached = tripCache.getUpcoming(routeKey, nowMillis).take(wanted)
        if (cached.isEmpty()) return Sourced.failed(emptyList())
        return Sourced.cached(cached.map { it.toTripInfo() }.bestThenByDeparture(options), cached.minOf { it.fetchedAt })
    }
}

/**
 * How many routes to a destination are fetched and cached when [wanted] are asked for: never
 * fewer than the board's [BoardRouteAlternatives.ROUTES_PER_DESTINATION]. The cache keeps one
 * list per route key whoever asks, so a widget asking for one must not cut the board's
 * alternatives to one; asking Entur for a few more patterns costs no extra request.
 */
private fun cachedRouteCount(wanted: Int): Int = maxOf(wanted, BoardRouteAlternatives.ROUTES_PER_DESTINATION)

/**
 * What makes two routes from different origins the same departure: the journeys they ride
 * ([tripKey]), whatever the walk to them. A route that rides none (a walk, or one cached
 * before journeys were kept) is only the same as an identical one.
 */
private fun sameDeparture(trip: TripInfo): Any = if (trip.legs.any { it.serviceJourneyId != null }) tripKey(trip) else trip
