package com.example.pulsetransit.data

import com.example.pulsetransit.data.onboard.PassingCall
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * What a line is shown as: its code, or else its name. Flights' lines have no code and are named
 * for both ways at once ("Oslo-Bergen" for the flight to Oslo), so a flight has its own number.
 */
internal fun lineLabel(
    lineCode: String?,
    journeyCode: String?,
    lineName: String?,
    mode: String?,
): String? = lineCode ?: journeyCode?.takeIf { mode == "air" && it.isNotBlank() } ?: lineName

private const val CALL_FIELDS =
    """
    fragment PassingCallFields on EstimatedCall {
      expectedDepartureTime
      aimedDepartureTime
      expectedArrivalTime
      date
      cancellation
      realtime
      destinationDisplay { frontText }
      quay { id publicCode }
      serviceJourney { id publicCode line { publicCode name transportMode } }
    }
    """

/** Most quays asked about near a point; a station has many, a street corner a few. */
private const val MAX_NEAR_QUAYS = 12
private const val CALLS_PER_QUAY = 20
private const val CALLS_PER_STOP = 40

/** See [EnturRepository.getPassingCalls]. */
@Suppress("LongParameterList") // the question's own parameters, plus Entur's client header
internal suspend fun HttpClient.fetchPassingCalls(
    lat: Double,
    lon: Double,
    radiusMeters: Int,
    startMillis: Long,
    rangeSeconds: Int,
    clientNameHeader: String,
    clientNameValue: String,
): List<PassingCall> {
    val query =
        """
        query PassingCalls(${'$'}lat: Float!, ${'$'}lon: Float!, ${'$'}radius: Float!, ${'$'}start: DateTime!, ${'$'}range: Int!) {
          nearest(latitude: ${'$'}lat, longitude: ${'$'}lon, maximumDistance: ${'$'}radius, maximumResults: $MAX_NEAR_QUAYS,
                  filterByPlaceTypes: [quay], filterByInUse: true) {
            edges {
              node {
                distance
                place {
                  ... on Quay {
                    id
                    stopPlace { id name }
                    estimatedCalls(startTime: ${'$'}start, timeRange: ${'$'}range, numberOfDepartures: $CALLS_PER_QUAY, arrivalDeparture: both) {
                      ...PassingCallFields
                    }
                  }
                }
              }
            }
          }
        }
        """.trimIndent() + "\n" + CALL_FIELDS.trimIndent()
    val variables =
        buildJsonObject {
            put("lat", lat)
            put("lon", lon)
            put("radius", radiusMeters.toDouble())
            put("start", enturDateTime(startMillis))
            put("range", rangeSeconds)
        }
    return request(query, variables, clientNameHeader, clientNameValue) { data ->
        data.nearest
            ?.edges
            .orEmpty()
            .flatMap { edge ->
                val quay = edge.node?.place ?: return@flatMap emptyList()
                val stopName = quay.stopPlace?.name ?: return@flatMap emptyList()
                quay.estimatedCalls.mapNotNull { call ->
                    call.toDeparture()?.let { PassingCall(it, quay.stopPlace.id, stopName, edge.node.distance) }
                }
            }
    }
}

/** See [EnturRepository.getStopCalls]. Departures only: what ends at the stop has not left it. */
internal suspend fun HttpClient.fetchStopCalls(
    stopId: String,
    startMillis: Long,
    rangeSeconds: Int,
    clientNameHeader: String,
    clientNameValue: String,
): List<PassingCall> {
    val query =
        """
        query StopCalls(${'$'}id: String!, ${'$'}start: DateTime!, ${'$'}range: Int!) {
          stopPlace(id: ${'$'}id) {
            id
            name
            estimatedCalls(startTime: ${'$'}start, timeRange: ${'$'}range, numberOfDepartures: $CALLS_PER_STOP, arrivalDeparture: departures) {
              ...PassingCallFields
            }
          }
        }
        """.trimIndent() + "\n" + CALL_FIELDS.trimIndent()
    val variables =
        buildJsonObject {
            put("id", stopId)
            put("start", enturDateTime(startMillis))
            put("range", rangeSeconds)
        }
    return request(query, variables, clientNameHeader, clientNameValue) { data ->
        val stop = data.stopPlace ?: return@request emptyList()
        stop.estimatedCalls.mapNotNull { call -> call.toDeparture()?.let { PassingCall(it, stop.id, stop.name ?: return@mapNotNull null) } }
    }
}

private suspend fun HttpClient.request(
    query: String,
    variables: JsonObject,
    clientNameHeader: String,
    clientNameValue: String,
    read: (PassingData) -> List<PassingCall>,
): List<PassingCall> =
    try {
        val response: PassingResponse =
            post("https://api.entur.io/journey-planner/v3/graphql") {
                header(clientNameHeader, clientNameValue)
                contentType(ContentType.Application.Json)
                setBody(PassingRequest(query, variables))
            }.body()
        response.data?.let(read).orEmpty()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        e.printStackTrace()
        emptyList()
    }

private fun PassingCallGraphQL.toDeparture(): Departure? {
    val journey = serviceJourney ?: return null
    val time = expectedDepartureTime ?: expectedArrivalTime ?: aimedDepartureTime ?: return null
    val line = lineLabel(journey.line?.publicCode, journey.publicCode, journey.line?.name, journey.line?.transportMode) ?: return null
    return Departure(
        line = line,
        destination = destinationDisplay?.frontText ?: "",
        expectedTime = time,
        aimedTime = aimedDepartureTime ?: time,
        isRealtime = realtime,
        isCancelled = cancellation,
        transportMode = journey.line?.transportMode,
        quayId = quay?.id,
        platform = quay?.publicCode?.takeIf(String::isNotBlank),
        lineName = journey.line?.name?.takeIf(String::isNotBlank),
        serviceJourneyId = journey.id,
        serviceDate = date,
    )
}

@Serializable
private data class PassingRequest(
    val query: String,
    val variables: JsonObject,
)

@Serializable
private data class PassingResponse(
    val data: PassingData? = null,
)

@Serializable
private data class PassingData(
    val nearest: NearestGraphQL? = null,
    val stopPlace: PassingStopGraphQL? = null,
)

@Serializable
private data class NearestGraphQL(
    val edges: List<NearestEdgeGraphQL> = emptyList(),
)

@Serializable
private data class NearestEdgeGraphQL(
    val node: NearestNodeGraphQL? = null,
)

@Serializable
private data class NearestNodeGraphQL(
    val distance: Double? = null,
    val place: PassingQuayGraphQL? = null,
)

@Serializable
private data class PassingQuayGraphQL(
    val id: String? = null,
    val stopPlace: PassingStopRefGraphQL? = null,
    val estimatedCalls: List<PassingCallGraphQL> = emptyList(),
)

@Serializable
private data class PassingStopRefGraphQL(
    val id: String,
    val name: String? = null,
)

@Serializable
private data class PassingStopGraphQL(
    val id: String,
    val name: String? = null,
    val estimatedCalls: List<PassingCallGraphQL> = emptyList(),
)

@Serializable
private data class PassingCallGraphQL(
    val expectedDepartureTime: String? = null,
    val aimedDepartureTime: String? = null,
    val expectedArrivalTime: String? = null,
    val date: String? = null,
    val cancellation: Boolean = false,
    val realtime: Boolean = false,
    val destinationDisplay: PassingDisplayGraphQL? = null,
    val quay: PassingQuayRefGraphQL? = null,
    val serviceJourney: PassingJourneyGraphQL? = null,
)

@Serializable
private data class PassingDisplayGraphQL(
    val frontText: String? = null,
)

@Serializable
private data class PassingQuayRefGraphQL(
    val id: String,
    val publicCode: String? = null,
)

@Serializable
private data class PassingJourneyGraphQL(
    val id: String,
    val publicCode: String? = null,
    val line: PassingLineGraphQL? = null,
)

@Serializable
private data class PassingLineGraphQL(
    val publicCode: String? = null,
    val name: String? = null,
    val transportMode: String? = null,
)
