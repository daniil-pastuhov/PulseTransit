package com.example.pulsetransit.data

/** A place on the earth, in degrees. */
data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
)

/**
 * Google's encoded polyline format at five decimals, which is how Entur's Journey Planner gives a
 * leg's way (`pointsOnLink.points`): each point is the difference from the one before, as
 * variable-length groups of five bits in printable characters.
 */
object EncodedPolyline {
    private const val PRECISION = 1e5
    private const val CHAR_OFFSET = 63
    private const val CHUNK_BITS = 5
    private const val CHUNK_MASK = 0x1f
    private const val CONTINUES = 0x20
    private const val MAX_SHIFT = 30

    /**
     * The points [encoded] holds. A malformed or cut-off string yields the points before the fault
     * rather than throwing, so a bad geometry costs only the line on the map.
     */
    fun decode(encoded: String): List<GeoPoint> {
        val points = ArrayList<GeoPoint>()
        var index = 0
        var latitude = 0
        var longitude = 0
        while (index < encoded.length) {
            val latitudeStep = readValue(encoded, index)
            val longitudeStep = latitudeStep?.let { readValue(encoded, it.next) } ?: return points
            index = longitudeStep.next
            latitude += latitudeStep.value
            longitude += longitudeStep.value
            points += GeoPoint(latitude / PRECISION, longitude / PRECISION)
        }
        return points
    }

    private class Step(
        val value: Int,
        val next: Int,
    )

    /** The signed value starting at [start], and where the next begins; null when it is broken. */
    private fun readValue(
        encoded: String,
        start: Int,
    ): Step? {
        var result = 0
        var shift = 0
        var index = start
        while (true) {
            if (index >= encoded.length || shift > MAX_SHIFT) return null
            val chunk = encoded[index++].code - CHAR_OFFSET
            if (chunk !in 0 until CONTINUES * 2) return null
            result = result or ((chunk and CHUNK_MASK) shl shift)
            shift += CHUNK_BITS
            if (chunk < CONTINUES) break
        }
        val value = if (result and 1 != 0) (result shr 1).inv() else result shr 1
        return Step(value, index)
    }
}
