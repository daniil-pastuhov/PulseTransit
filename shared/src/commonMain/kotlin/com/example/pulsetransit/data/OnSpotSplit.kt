package com.example.pulsetransit.data

/**
 * How the on-spot board shares its space between the routes and the nearby stop, which the user
 * drags. The split is the routes' share, 0..1. A section dragged smaller than its minimum folds to
 * a bar at its edge, like a bottom sheet: [ROUTES_COLLAPSED] and [STOP_COLLAPSED] store that.
 *
 * Sizes are along the split's axis (height in portrait, width in landscape) and in any one unit:
 * dp on Android, points on iOS. Both apps call this so they agree.
 */
object OnSpotSplit {
    const val DEFAULT = 0.62f

    /** The routes are folded to a bar and the stop has the board. */
    const val ROUTES_COLLAPSED = 0f

    /** The stop is folded to a bar and the routes have the board. */
    const val STOP_COLLAPSED = 1f

    /** On a board too short for two minimums, an open section may shrink to this share of it. */
    private const val SHORT_BOARD_SHARE = 0.45f
    private const val FOLD_SLACK = 0.5f

    /**
     * The smallest an open section may be on a board [totalSize] long: [minSize], or a little
     * under half the board when two of those do not fit (a phone in split screen, or large text on
     * one on its side), so both sections can still open.
     * Callers deciding whether a section shows as folded use this, not [minSize].
     */
    fun minSectionSize(
        totalSize: Float,
        minSize: Float,
    ): Float = minOf(minSize, totalSize * SHORT_BOARD_SHARE)

    /**
     * Whether a section [size] long shows as its bar. Half a unit of slack, since what is left of a
     * board less a section at its minimum can come out a rounding error short of the minimum.
     */
    fun isFolded(
        size: Float,
        minSize: Float,
    ): Boolean = size < minSize - FOLD_SLACK

    /** The narrowest a section may be beside the other: [minWidth], more for larger text, which needs the room to be read. */
    fun minSectionWidth(
        minWidth: Float,
        fontScale: Float,
    ): Float = minWidth * maxOf(1f, fontScale)

    /**
     * The routes' size for a stored [split] of [totalSize]: [barSize] when folded, the rest less
     * [barSize] when the stop is. An open section keeps at least [minSectionSize], so a share saved
     * on a bigger screen or the other orientation does not leave one too small to use.
     */
    fun routesSize(
        split: Float,
        totalSize: Float,
        barSize: Float,
        minSize: Float,
    ): Float =
        when {
            split <= ROUTES_COLLAPSED -> barSize
            split >= STOP_COLLAPSED -> totalSize - barSize
            else -> {
                val low = minSectionSize(totalSize, minSize)
                (split * totalSize).coerceIn(low, totalSize - low)
            }
        }

    /**
     * The routes' size as shown for a stored [split] once their content is laid out: the
     * [routesSize], shrunk to [contentSize] when the routes need less, so the stop gets the space
     * that would sit empty below them (a share too small for another alternative). Only while both
     * sections are open, and never below [minSectionSize]. Pass [Float.POSITIVE_INFINITY] for a
     * [contentSize] not known yet, or one that does not run along the split (landscape).
     *
     * How many alternatives the routes show must come from [routesSize], not from this, or showing
     * fewer would shrink the routes and leave room for fewer still.
     */
    fun fittedRoutesSize(
        split: Float,
        totalSize: Float,
        barSize: Float,
        minSize: Float,
        contentSize: Float,
    ): Float {
        val size = routesSize(split, totalSize, barSize, minSize)
        if (split <= ROUTES_COLLAPSED || split >= STOP_COLLAPSED) return size
        return maxOf(minSectionSize(totalSize, minSize), minOf(size, contentSize))
    }

    /** The routes' size while dragged by [delta]: never past either section's bar. */
    fun dragRoutesSize(
        routesSize: Float,
        delta: Float,
        totalSize: Float,
        barSize: Float,
    ): Float = (routesSize + delta).coerceIn(barSize, maxOf(barSize, totalSize - barSize))

    /**
     * The split to keep once a drag ends with the routes at [routesSize]: a section left smaller
     * than [minSectionSize] folds to its bar, otherwise the share is kept as dropped.
     */
    fun settle(
        routesSize: Float,
        totalSize: Float,
        minSize: Float,
    ): Float {
        if (totalSize <= 0f) return DEFAULT
        val low = minSectionSize(totalSize, minSize)
        return when {
            isFolded(routesSize, low) -> ROUTES_COLLAPSED
            isFolded(totalSize - routesSize, low) -> STOP_COLLAPSED
            else -> routesSize / totalSize
        }
    }

    /** A stored split made valid: within 0..1, or [DEFAULT] if it is not a number. */
    fun sanitize(split: Float): Float = if (split.isNaN()) DEFAULT else split.coerceIn(ROUTES_COLLAPSED, STOP_COLLAPSED)
}
