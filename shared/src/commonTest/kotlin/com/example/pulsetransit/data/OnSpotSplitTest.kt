package com.example.pulsetransit.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OnSpotSplitTest {
    @Test
    fun `an open split gives the routes their share`() {
        assertEquals(600f, OnSpotSplit.routesSize(0.6f, totalSize = 1000f, barSize = 56f, minSize = 120f))
    }

    @Test
    fun `a folded section keeps only its bar`() {
        assertEquals(56f, OnSpotSplit.routesSize(OnSpotSplit.ROUTES_COLLAPSED, totalSize = 1000f, barSize = 56f, minSize = 120f))
        assertEquals(944f, OnSpotSplit.routesSize(OnSpotSplit.STOP_COLLAPSED, totalSize = 1000f, barSize = 56f, minSize = 120f))
    }

    @Test
    fun `an open section is never shown below its minimum`() {
        // 0.9 of a short landscape board would leave the stop 40 high.
        assertEquals(280f, OnSpotSplit.routesSize(0.9f, totalSize = 400f, barSize = 56f, minSize = 120f))
        assertEquals(120f, OnSpotSplit.routesSize(0.05f, totalSize = 400f, barSize = 56f, minSize = 120f))
    }

    @Test
    fun `a board too short for two minimums still opens both sections`() {
        // 300 long: the minimum drops to a little under half, so the default split shows both, not two bars.
        val min = OnSpotSplit.minSectionSize(totalSize = 300f, minSize = 240f)
        assertEquals(135f, min)
        val routes = OnSpotSplit.routesSize(OnSpotSplit.DEFAULT, totalSize = 300f, barSize = 56f, minSize = 240f)
        assertTrue(routes >= min && 300f - routes >= min)
        assertEquals(0.5f, OnSpotSplit.settle(150f, totalSize = 300f, minSize = 240f))
        assertEquals(165f, OnSpotSplit.routesSize(0.9f, totalSize = 300f, barSize = 56f, minSize = 240f))
    }

    @Test
    fun `a section at its minimum is not folded by a rounding error`() {
        // Whatever the length, the default split with large text leaves the stop at its minimum.
        for (length in 9000..10_000) {
            val total = length / 10f
            val min = OnSpotSplit.minSectionSize(total, OnSpotSplit.minSectionWidth(240f, fontScale = 2f))
            val routes = OnSpotSplit.routesSize(OnSpotSplit.DEFAULT, total, barSize = 56f, minSize = min)
            assertEquals(false, OnSpotSplit.isFolded(total - routes, min), "$total long")
        }
        assertEquals(true, OnSpotSplit.isFolded(56f, minSize = 120f))
    }

    @Test
    fun `large text widens the narrowest a section may be`() {
        assertEquals(240f, OnSpotSplit.minSectionWidth(240f, fontScale = 0.85f))
        assertEquals(480f, OnSpotSplit.minSectionWidth(240f, fontScale = 2f))
    }

    @Test
    fun `routes needing less than their share give the rest to the stop`() {
        assertEquals(400f, OnSpotSplit.fittedRoutesSize(0.6f, totalSize = 1000f, barSize = 56f, minSize = 120f, contentSize = 400f))
        // Content taller than the share scrolls within it.
        assertEquals(600f, OnSpotSplit.fittedRoutesSize(0.6f, totalSize = 1000f, barSize = 56f, minSize = 120f, contentSize = 900f))
        // Not measured yet: the share as stored.
        assertEquals(
            600f,
            OnSpotSplit.fittedRoutesSize(0.6f, totalSize = 1000f, barSize = 56f, minSize = 120f, contentSize = Float.POSITIVE_INFINITY),
        )
    }

    @Test
    fun `fitted routes never shrink below an open section's minimum`() {
        assertEquals(120f, OnSpotSplit.fittedRoutesSize(0.6f, totalSize = 1000f, barSize = 56f, minSize = 120f, contentSize = 40f))
    }

    @Test
    fun `a folded section is not fitted to the routes`() {
        // With the stop folded the routes keep the board; folded routes keep their bar.
        assertEquals(
            944f,
            OnSpotSplit.fittedRoutesSize(OnSpotSplit.STOP_COLLAPSED, totalSize = 1000f, barSize = 56f, minSize = 120f, contentSize = 300f),
        )
        assertEquals(
            56f,
            OnSpotSplit.fittedRoutesSize(
                OnSpotSplit.ROUTES_COLLAPSED,
                totalSize = 1000f,
                barSize = 56f,
                minSize = 120f,
                contentSize = 300f,
            ),
        )
    }

    @Test
    fun `dragging stops at either bar`() {
        assertEquals(650f, OnSpotSplit.dragRoutesSize(600f, delta = 50f, totalSize = 1000f, barSize = 56f))
        assertEquals(56f, OnSpotSplit.dragRoutesSize(100f, delta = -500f, totalSize = 1000f, barSize = 56f))
        assertEquals(944f, OnSpotSplit.dragRoutesSize(900f, delta = 500f, totalSize = 1000f, barSize = 56f))
    }

    @Test
    fun `a drop leaving a section below its minimum folds it`() {
        assertEquals(OnSpotSplit.ROUTES_COLLAPSED, OnSpotSplit.settle(100f, totalSize = 1000f, minSize = 120f))
        assertEquals(OnSpotSplit.STOP_COLLAPSED, OnSpotSplit.settle(900f, totalSize = 1000f, minSize = 120f))
        assertEquals(0.5f, OnSpotSplit.settle(500f, totalSize = 1000f, minSize = 120f))
        // Exactly the minimum is still open.
        assertEquals(0.12f, OnSpotSplit.settle(120f, totalSize = 1000f, minSize = 120f))
    }

    @Test
    fun `a stored split out of range is made valid`() {
        assertEquals(OnSpotSplit.DEFAULT, OnSpotSplit.sanitize(Float.NaN))
        assertEquals(OnSpotSplit.STOP_COLLAPSED, OnSpotSplit.sanitize(3f))
        assertEquals(OnSpotSplit.ROUTES_COLLAPSED, OnSpotSplit.sanitize(-1f))
    }
}
