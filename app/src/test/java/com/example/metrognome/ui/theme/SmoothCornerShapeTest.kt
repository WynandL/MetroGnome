package com.example.metrognome.ui.theme

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class SmoothCornerShapeTest {

    private val smoothings = (0..10).map { it / 10f }
    private val boxes = listOf(
        34f to 34f, 48f to 48f, 120f to 34f, 300f to 200f, 1000f to 60f, 20f to 400f,
    )
    private val radii = listOf(2f, 8f, 10f, 12f, 14f, 18f, 20f, 24f, 60f, 500f)

    /** The arc's two ends, as distances from the corner along the edge and into the shape. */
    private fun arcStart(k: SmoothCorner): Pair<Double, Double> {
        val alpha = (90.0 - k.arcDegrees) / 2.0 * PI / 180.0
        return (k.radius - k.radius * sin(alpha)) to (k.radius - k.radius * cos(alpha))
    }

    @Test
    fun theBezierMeetsTheArcExactly() {
        for ((w, h) in boxes) for (r in radii) for (s in smoothings) {
            val k = smoothCorner(w, h, r, s)
            if (k.radius == 0f) continue
            val (along, depth) = arcStart(k)
            val tol = 1e-3 * k.radius + 1e-4
            // The entry Bezier ends at (p - a - b - c) from the corner along the edge, d deep.
            assertEquals("along w=$w h=$h r=$r s=$s", along, (k.p - k.a - k.b - k.c).toDouble(), tol)
            assertEquals("depth w=$w h=$h r=$r s=$s", depth, k.d.toDouble(), tol)
        }
    }

    @Test
    fun aCornerNeverOverrunsHalfTheShorterSide() {
        for ((w, h) in boxes) for (r in radii) for (s in smoothings) {
            val k = smoothCorner(w, h, r, s)
            assertTrue("p=${k.p} w=$w h=$h r=$r s=$s", k.p <= minOf(w, h) / 2f + 1e-3f)
            assertTrue("control points run forward w=$w h=$h r=$r s=$s", k.a >= -1e-3f && k.b >= -1e-3f)
        }
    }

    @Test
    fun noSmoothingIsAnOrdinaryQuarterCircle() {
        val k = smoothCorner(200f, 100f, 20f, 0f)
        assertEquals(20f, k.p, 1e-4f)
        assertEquals(90f, k.arcDegrees, 1e-4f)
        assertEquals(0f, k.a, 1e-4f)
        assertEquals(0f, k.d, 1e-4f)
    }

    @Test
    fun smoothingLengthensTheCornerAlongTheEdge() {
        val k = smoothCorner(300f, 300f, 20f, 0.6f)
        assertEquals(32f, k.p, 1e-3f)
        assertEquals(36f, k.arcDegrees, 1e-3f)
    }

    @Test
    fun aRadiusOfHalfTheSideGivesUpItsSmoothing() {
        // A 34 dp key asked for radius 17 is a semicircle end: no room left to smooth.
        val k = smoothCorner(100f, 34f, 17f, 0.6f)
        assertEquals(17f, k.p, 1e-3f)
        assertEquals(90f, k.arcDegrees, 1e-3f)
    }
}
