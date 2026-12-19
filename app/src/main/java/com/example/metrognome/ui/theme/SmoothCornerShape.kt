package com.example.metrognome.ui.theme

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * A rounded rectangle with smoothed ("continuous") corners: the curvature eases in along the
 * straight edge before the arc, instead of jumping from a line straight onto a circle. This is
 * the corner Apple uses across iOS and Figma calls "corner smoothing"; a plain circular corner
 * shows a visible kink where edge meets arc.
 *
 * The geometry is Figma's published construction (Desperately seeking squircles, 2018): each
 * corner is a cubic Bezier from the edge into a shortened circular arc of [radius], then a
 * mirrored Bezier back out to the next edge. The corner occupies `(1 + smoothing) * radius`
 * along each edge. [smoothing] 0 is an ordinary rounded corner; 0.6 is the iOS look.
 *
 * Where a shape is too small for the full smoothing (a 34 dp chip at radius 10 is fine, a
 * radius that reaches half the side is not), smoothing gives way first and then the radius,
 * so the corner never overlaps its neighbour; at half the side it is an exact semicircle.
 *
 * The arc's ends coincide with the Bezier ends by construction (`d = r(1 - cos a)`), so the
 * outline is continuous; `SmoothCornerShapeTest` checks it.
 */
class SmoothCornerShape(
    private val radius: Dp,
    private val smoothing: Float = DEFAULT_SMOOTHING,
) : Shape {

    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { radius.toPx() }
        return Outline.Generic(smoothRoundRectPath(size.width, size.height, r, smoothing))
    }

    override fun equals(other: Any?): Boolean =
        other is SmoothCornerShape && other.radius == radius && other.smoothing == smoothing

    override fun hashCode(): Int = 31 * radius.hashCode() + smoothing.hashCode()

    override fun toString(): String = "SmoothCornerShape(radius=$radius, smoothing=$smoothing)"

    companion object {
        /** The iOS / Figma "iOS" preset. */
        const val DEFAULT_SMOOTHING = 0.6f
    }
}

/** One corner's measurements in px, shared by all four corners of a shape. */
internal data class SmoothCorner(
    val radius: Float,
    /** Distance along each edge the corner occupies. */
    val p: Float,
    val a: Float,
    val b: Float,
    val c: Float,
    val d: Float,
    /** The arc's extent in degrees (90 with no smoothing). */
    val arcDegrees: Float,
)

/**
 * Figma's corner parameters for a [radius] (px) on a [width] x [height] box. The budget is half
 * the shorter side: smoothing is reduced until the corner fits it, then the radius is clamped.
 */
internal fun smoothCorner(width: Float, height: Float, radius: Float, smoothing: Float): SmoothCorner {
    val budget = min(width, height) / 2f
    val r = radius.coerceIn(0f, budget)
    if (r <= 0f) return SmoothCorner(0f, 0f, 0f, 0f, 0f, 0f, 90f)
    val s = min(smoothing.coerceIn(0f, 1f), budget / r - 1f).coerceAtLeast(0f)
    val p = min((1f + s) * r, budget)
    val arcDegrees = 90f * (1f - s)
    val arcSection = (sin(rad(arcDegrees / 2f)) * r * sqrt(2.0)).toFloat()
    val alpha = (90f - arcDegrees) / 2f
    val p3ToP4 = r * tan(rad(alpha / 2f)).toFloat()
    val beta = 45f * s
    val c = p3ToP4 * cos(rad(beta)).toFloat()
    val d = c * tan(rad(beta)).toFloat()
    val b = (p - arcSection - c - d) / 3f
    val a = 2f * b
    return SmoothCorner(r, p, a, b, c, d, arcDegrees)
}

/** The outline path of a smoothed rounded rectangle of [width] x [height] px. */
internal fun smoothRoundRectPath(width: Float, height: Float, radius: Float, smoothing: Float): Path {
    val path = Path()
    val k = smoothCorner(width, height, radius, smoothing)
    if (k.radius <= 0f) {
        path.addRect(Rect(0f, 0f, width, height))
        return path
    }
    val w = width
    val h = height
    val r = k.radius
    val p = k.p
    val a = k.a
    val b = k.b
    val c = k.c
    val d = k.d
    val sweep = k.arcDegrees
    val alpha = (90f - sweep) / 2f

    // Each corner: a Bezier off the edge, the shortened arc, the mirrored Bezier onto the next edge.
    path.moveTo(w - p, 0f)
    // Top right.
    path.cubicTo(w - p + a, 0f, w - p + a + b, 0f, w - p + a + b + c, d)
    path.arcTo(Rect(w - 2 * r, 0f, w, 2 * r), -90f + alpha, sweep, false)
    path.cubicTo(w, p - a - b, w, p - a, w, p)
    path.lineTo(w, h - p)
    // Bottom right.
    path.cubicTo(w, h - p + a, w, h - p + a + b, w - d, h - p + a + b + c)
    path.arcTo(Rect(w - 2 * r, h - 2 * r, w, h), 0f + alpha, sweep, false)
    path.cubicTo(w - p + a + b, h, w - p + a, h, w - p, h)
    path.lineTo(p, h)
    // Bottom left.
    path.cubicTo(p - a, h, p - a - b, h, p - a - b - c, h - d)
    path.arcTo(Rect(0f, h - 2 * r, 2 * r, h), 90f + alpha, sweep, false)
    path.cubicTo(0f, h - p + a + b, 0f, h - p + a, 0f, h - p)
    path.lineTo(0f, p)
    // Top left.
    path.cubicTo(0f, p - a, 0f, p - a - b, d, p - a - b - c)
    path.arcTo(Rect(0f, 0f, 2 * r, 2 * r), 180f + alpha, sweep, false)
    path.cubicTo(p - a - b, 0f, p - a, 0f, p, 0f)
    path.close()
    return path
}

private fun rad(deg: Float): Double = deg * PI / 180.0
