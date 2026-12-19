package com.example.metrognome.ui.scene

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/*
 * Metro's backdrop: a far landscape behind every other item, in Home's night. Unlocked as the
 * Night Backdrop item (items/NightBackdrop.kt); the player picks one of these four in Settings
 * (ui/backdrop/BackdropPicker.kt). Chosen 2026-12-19 from five drawn in the real scene (the
 * fifth, tall trunks, "made no sense" to the dev).
 *
 * Rules that keep it from fighting the items (BackdropGeometryTest holds them):
 * - Every solid layer is LIGHTER than the sky's base (GnomeColors.bgBottom), farther layers
 *   lighter still, like haze at night. Metro's near-black suit and the lamp post's iron keep
 *   their outline only because of this; a dark silhouette swallows both.
 * - Low: every silhouette stays within the bottom [MAX_RISE_U] u, under the BPM box and pills.
 * - No moon, no stars of its own (MoonAndStars owns the sky), nothing that moves (the bee,
 *   fireflies and Glissie already do), and nothing that depends on another item.
 * - Features near Metro are placed in u from his centre (he is sized in u), the fill to the
 *   canvas edges by width, so peaks land beside him on every aspect ratio.
 *
 * Geometry is pure ([BackdropGeometry], plain floats, tested on the JVM); [drawBackdrop] paints
 * it once per canvas size and view into a bitmap, so a frame is one image draw.
 */

/** The four views. [slug] is persisted and sent to analytics: never rename one. */
enum class Backdrop(val slug: String, val displayName: String, val shortName: String, val blurb: String) {
    MOUNTAINS("mountains", "Moonlit Mountains", "Peaks", "A far range with moonlit caps and pines at its feet."),
    PINES("pines", "Misty Pines", "Pines", "Ridges of pines fading into the mist, and a few far birds."),
    HILLS("hills", "Rolling Hills", "Hills", "Soft hills and a few round trees. The calmest view."),
    AURORA("aurora", "Northern Lights", "Aurora", "A faint ribbon of light over a low ridge of pines.");

    companion object {
        val DEFAULT = MOUNTAINS
        fun fromSlug(slug: String?): Backdrop = entries.firstOrNull { it.slug == slug } ?: DEFAULT
    }
}

/** One drawn part of a backdrop, in canvas pixels. Colours are ARGB. */
sealed class BackdropLayer {
    /** A closed, filled polygon: x0, y0, x1, y1, ... */
    class Silhouette(val xy: FloatArray, val argb: Long) : BackdropLayer()
    /** A full-width band of mist, clear at both edges, densest just below the middle. */
    class Mist(val top: Float, val bottom: Float, val alpha: Float) : BackdropLayer()
    /** An open polyline stroke, coloured by a left-to-right gradient of [argb] stops. */
    class Line(val xy: FloatArray, val width: Float, val argb: List<Long>) : BackdropLayer()
    /** A filled disc (a round tree's crown). */
    class Disc(val x: Float, val y: Float, val r: Float, val argb: Long) : BackdropLayer()
}

internal const val HAZE_FAR = 0xFF34306EL
internal const val HAZE_MID = 0xFF2A2660L
internal const val HAZE_NEAR = 0xFF221E52L
internal const val MIST = 0xFF4A4590L
internal const val CAP = 0x5598A0D8L
internal const val BIRD = 0x66B8B0E8L
internal const val AURORA_TEAL = 0x1435E0B0L
internal const val AURORA_VIOLET = 0x0C7A6CF0L
internal const val AURORA_CLEAR = 0x0035E0B0L

/** No silhouette rises more than this many u above Metro's feet. */
internal const val MAX_RISE_U = 6f

object BackdropGeometry {

    /**
     * The layers of [style] on a [w] x [h] canvas, back to front. [u], [cx] and [baseY] are
     * GnomeCanvas's own: u = h / 17, cx = w / 2, baseY = 0.97 h (Metro's feet).
     */
    fun layers(style: Backdrop, w: Float, h: Float, u: Float, cx: Float, baseY: Float): List<BackdropLayer> =
        when (style) {
            Backdrop.PINES -> pines(w, h, u, baseY)
            Backdrop.MOUNTAINS -> mountains(w, u, cx, baseY)
            Backdrop.HILLS -> hills(w, u, cx, baseY)
            Backdrop.AURORA -> aurora(w, h, u, baseY)
        }

    private fun pines(w: Float, h: Float, u: Float, baseY: Float): List<BackdropLayer> {
        val out = mutableListOf<BackdropLayer>(
            BackdropLayer.Silhouette(pineRidge(w, baseY - 2.9f * u, 0.8f * u, 2.6f * u, 0.9f * u, 11, baseY), HAZE_FAR),
            BackdropLayer.Mist(baseY - 3.6f * u, baseY - 1.2f * u, 0.22f),
            BackdropLayer.Silhouette(pineRidge(w, baseY - 1.7f * u, 0.9f * u, 2.4f * u, 1.1f * u, 23, baseY), HAZE_MID),
            BackdropLayer.Mist(baseY - 2.2f * u, baseY - 0.2f * u, 0.18f),
            BackdropLayer.Silhouette(pineRidge(w, baseY - 0.4f * u, 0.8f * u, 2.0f * u, 1.3f * u, 37, baseY + u), HAZE_NEAR),
        )
        // A small far flock, upper left: clear of the Gnote pill above it, the hat and the BPM
        // box to its right, and Glissie (0.22 w, 6.5 u up) below it.
        val flock = listOf(0.07f to 0.255f, 0.11f to 0.24f, 0.14f to 0.262f, 0.18f to 0.248f, 0.04f to 0.272f)
        flock.forEach { (fx, fy) -> out += BackdropLayer.Line(bird(fx * w, fy * h, 0.16f * u), 0.045f * u, listOf(BIRD)) }
        return out
    }

    private fun mountains(w: Float, u: Float, cx: Float, baseY: Float): List<BackdropLayer> {
        // (x from Metro's centre in u, height above his feet in u). The two near peaks stand
        // either side of him: the left one between the tree's crown and his arm, the right one
        // between his baton and the lamp post (never closer than cx + 5.2 u), its slope passing
        // under the lantern. The outer pair only show on wide canvases (small phones, landscape).
        val ridge = listOf(
            -16f to 3.4f, -11.5f to 4.3f, -8f to 3.3f, -6.2f to 4.0f, -4.8f to 3.4f,
            -3.4f to 4.5f, -1.8f to 3.4f, 0.4f to 3.8f, 1.9f to 3.3f,
            3.6f to 5.0f, 5.6f to 3.6f, 7.5f to 3.9f, 9.3f to 3.2f, 11.5f to 4.4f, 16f to 3.5f,
        )
        val left = minOf(0f, cx - 16f * u)
        val right = maxOf(w, cx + 16f * u)
        val xy = FloatArray(ridge.size * 2 + 4)
        xy[0] = left; xy[1] = baseY + u
        ridge.forEachIndexed { i, (dx, hu) -> xy[2 + i * 2] = cx + dx * u; xy[3 + i * 2] = baseY - hu * u }
        xy[xy.size - 2] = right; xy[xy.size - 1] = baseY + u
        val out = mutableListOf<BackdropLayer>(BackdropLayer.Silhouette(xy, HAZE_FAR))
        // Moonlit caps on the peaks that rise above their neighbours.
        listOf(-11.5f to 4.3f, -6.2f to 4.0f, -3.4f to 4.5f, 3.6f to 5.0f, 11.5f to 4.4f).forEach { (dx, hu) ->
            out += BackdropLayer.Silhouette(cap(cx + dx * u, baseY - hu * u, u), CAP)
        }
        out += BackdropLayer.Mist(baseY - 3.2f * u, baseY - 0.8f * u, 0.25f)
        out += BackdropLayer.Silhouette(pineRidge(w, baseY - 0.9f * u, 0.6f * u, 1.6f * u, 0.8f * u, 51, baseY + u), HAZE_NEAR)
        return out
    }

    private fun hills(w: Float, u: Float, cx: Float, baseY: Float): List<BackdropLayer> {
        fun crest(x: Float, y0: Float, amp: Float, k: Float, ph: Float) = y0 - amp * sin(x / w * k * PI.toFloat() + ph)
        fun hill(y0: Float, amp: Float, k: Float, ph: Float): FloatArray {
            val n = 48
            val xy = FloatArray((n + 1) * 2 + 4)
            xy[0] = 0f; xy[1] = baseY + u
            for (i in 0..n) {
                val x = w * i / n
                xy[2 + i * 2] = x; xy[3 + i * 2] = crest(x, y0, amp, k, ph)
            }
            xy[xy.size - 2] = w; xy[xy.size - 1] = baseY + u
            return xy
        }
        val farY = baseY - 3.4f * u
        val out = mutableListOf<BackdropLayer>(BackdropLayer.Silhouette(hill(farY, 0.9f * u, 1.6f, 0.4f), HAZE_FAR))
        // A few round trees on the far crest, between Metro and the lamp post and out at the
        // edges of wide canvases; none behind the lamp or Metro's own tree.
        listOf(3.0f to 0.40f, 3.65f to 0.30f, -10.5f to 0.36f, 10.8f to 0.34f).forEach { (dx, ru) ->
            val x = cx + dx * u
            if (x < 0f || x > w) return@forEach
            val y = crest(x, farY, 0.9f * u, 1.6f, 0.4f) + 0.1f * u
            val r = ru * u
            out += BackdropLayer.Line(floatArrayOf(x, y, x, y - r * 1.3f), r * 0.28f, listOf(HAZE_FAR))
            out += BackdropLayer.Disc(x, y - r * 1.5f, r, HAZE_FAR)
        }
        out += BackdropLayer.Mist(baseY - 3.0f * u, baseY - 1.0f * u, 0.2f)
        out += BackdropLayer.Silhouette(hill(baseY - 2.0f * u, 0.7f * u, 2.3f, 2.2f), HAZE_MID)
        out += BackdropLayer.Silhouette(hill(baseY - 0.7f * u, 0.5f * u, 1.3f, 4.0f), HAZE_NEAR)
        return out
    }

    private fun aurora(w: Float, h: Float, u: Float, baseY: Float): List<BackdropLayer> {
        val out = mutableListOf<BackdropLayer>()
        for (band in 0 until 3) {
            val n = 40
            val xy = FloatArray((n + 1) * 2)
            val y0 = h * (0.24f + band * 0.03f)
            for (i in 0..n) {
                val x = w * i / n
                xy[i * 2] = x; xy[i * 2 + 1] = y0 - 1.2f * u * sin(x / w * 2.2f * PI.toFloat() + band * 0.7f)
            }
            out += BackdropLayer.Line(xy, (1.3f - band * 0.3f) * u, listOf(AURORA_CLEAR, AURORA_TEAL, AURORA_VIOLET, AURORA_CLEAR))
        }
        out += BackdropLayer.Mist(baseY - 2.6f * u, baseY - 0.6f * u, 0.2f)
        out += BackdropLayer.Silhouette(pineRidge(w, baseY - 1.2f * u, 0.7f * u, 1.9f * u, 0.95f * u, 71, baseY + u), HAZE_MID)
        out += BackdropLayer.Silhouette(pineRidge(w, baseY - 0.2f * u, 0.6f * u, 1.5f * u, 1.25f * u, 79, baseY + u), HAZE_NEAR)
        return out
    }

    /**
     * A row of pine spires standing on [base], peaks [lo]..[hi] above it, each about [tw] wide,
     * rising and falling in a slow swell so it never runs flat like a fence. Seeded: the same
     * ridge every time.
     */
    internal fun pineRidge(w: Float, base: Float, lo: Float, hi: Float, tw: Float, seed: Int, bottom: Float): FloatArray {
        val r = Random(seed)
        val pts = ArrayList<Float>(256)
        fun at(x: Float, y: Float) { pts += x; pts += y }
        at(-tw, bottom)
        var x = -tw
        val phase = r.nextFloat() * 6.28f
        while (x < w + tw) {
            val hw = tw * (0.35f + r.nextFloat() * 0.25f)
            val swell = 0.5f + 0.5f * sin(x / w * 2.3f * PI.toFloat() + phase)
            val ht = lo + (hi - lo) * (0.55f * swell + 0.45f * r.nextFloat())
            at(x - hw, base)
            at(x - hw * 0.45f, base - ht * 0.45f)
            at(x - hw * 0.62f, base - ht * 0.45f)
            at(x, base - ht)
            at(x + hw * 0.62f, base - ht * 0.45f)
            at(x + hw * 0.45f, base - ht * 0.45f)
            at(x + hw, base)
            x += hw * (1.1f + r.nextFloat() * 0.7f)
        }
        at(w + tw, bottom)
        return pts.toFloatArray()
    }

    /** Snow on a peak at ([px], [py]): a ragged cap reaching 0.8 u down its flanks. */
    private fun cap(px: Float, py: Float, u: Float) = floatArrayOf(
        px, py,
        px + 0.70f * u, py + 0.62f * u,
        px + 0.34f * u, py + 0.52f * u,
        px + 0.05f * u, py + 0.78f * u,
        px - 0.30f * u, py + 0.55f * u,
        px - 0.66f * u, py + 0.64f * u,
    )

    /** A far bird as a shallow "m", centred on ([cxp], [cyp]), [s] half its span. */
    private fun bird(cxp: Float, cyp: Float, s: Float): FloatArray {
        val n = 8
        val xy = FloatArray((n + 1) * 2)
        for (i in 0..n) {
            val t = i / n.toFloat() * 2f - 1f                  // -1..1 across the wings
            val a = kotlin.math.abs(t)
            xy[i * 2] = cxp + t * s
            xy[i * 2 + 1] = cyp - s * (0.55f * sin(a * PI.toFloat()) - 0.35f * a) // up at the shoulders, down at the tips
        }
        return xy
    }
}

// ── Drawing ───────────────────────────────────────────────────────────────────

/** A backdrop painted once: [image] covers the canvas from [top] down to its bottom edge. */
private class Painted(val image: ImageBitmap, val top: Float)

private data class PaintKey(val style: Backdrop, val w: Int, val h: Int)

/**
 * Painted backdrops, most recently used last. A few, because two canvases can draw at once
 * (Home under the unlock popup's preview, the Settings preview beside its tray keys); a single
 * slot would repaint on every frame as they took turns. Small canvases cost little; Home's is
 * one band of the screen.
 */
private val painted = object : LinkedHashMap<PaintKey, Painted>(8, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PaintKey, Painted>?) = size > 8
}

/**
 * Draws [style] behind everything else on a GnomeCanvas-shaped canvas ([u], [cx], [baseY] as
 * GnomeCanvas computes them).
 *
 * The backdrop never moves, so it is painted once per view and canvas size into a bitmap that
 * covers only its own band (from its highest point to the bottom), and a frame is one image
 * draw. Measured on the emulator (BackdropDrawCostTest), drawing the paths every frame cost 2.6
 * to 7.2 ms in software against 5.2 ms for the Forest Tree; the image is a fraction of that.
 *
 * [colorFilter] is for small pictures of a view (the picker's keys), where the scene's faint
 * colours would read as nothing; the scene itself never sets one.
 */
internal fun DrawScope.drawBackdrop(
    style: Backdrop,
    u: Float,
    cx: Float,
    baseY: Float,
    colorFilter: androidx.compose.ui.graphics.ColorFilter? = null,
) {
    val w = size.width.toInt()
    val h = size.height.toInt()
    if (w <= 0 || h <= 0) return
    val p = painted.getOrPut(PaintKey(style, w, h)) { paint(style, w, h, u, cx, baseY, density) }
    drawImage(p.image, topLeft = Offset(0f, p.top), colorFilter = colorFilter)
}

private fun paint(style: Backdrop, w: Int, h: Int, u: Float, cx: Float, baseY: Float, density: Float): Painted {
    val layers = BackdropGeometry.layers(style, w.toFloat(), h.toFloat(), u, cx, baseY)
    var top = h.toFloat()
    layers.forEach { layer ->
        top = minOf(top, when (layer) {
            is BackdropLayer.Silhouette -> minY(layer.xy)
            is BackdropLayer.Line -> minY(layer.xy) - layer.width
            is BackdropLayer.Mist -> layer.top
            is BackdropLayer.Disc -> layer.y - layer.r
        })
    }
    top = top.coerceIn(0f, h - 1f).let { kotlin.math.floor(it) }
    val bandH = (h - top).toInt().coerceAtLeast(1)
    val image = ImageBitmap(w, bandH)
    CanvasDrawScope().draw(Density(density), LayoutDirection.Ltr, Canvas(image), Size(w.toFloat(), bandH.toFloat())) {
        translate(0f, -top) { layers.forEach { drawLayer(it, w.toFloat()) } }
    }
    return Painted(image, top)
}

private fun minY(xy: FloatArray): Float {
    var m = Float.MAX_VALUE
    var i = 1
    while (i < xy.size) { m = minOf(m, xy[i]); i += 2 }
    return m
}

private fun DrawScope.drawLayer(layer: BackdropLayer, w: Float) {
    when (layer) {
        is BackdropLayer.Silhouette -> drawPath(pathOf(layer.xy, close = true), Color(layer.argb))
        is BackdropLayer.Mist -> drawRect(
            Brush.verticalGradient(
                0f to Color.Transparent,
                0.55f to Color(MIST).copy(alpha = layer.alpha),
                1f to Color.Transparent,
                startY = layer.top,
                endY = layer.bottom,
            ),
            topLeft = Offset(0f, layer.top),
            size = Size(w, layer.bottom - layer.top),
        )
        is BackdropLayer.Line -> {
            val stroke = Stroke(width = layer.width, cap = StrokeCap.Round)
            val path = pathOf(layer.xy, close = false)
            if (layer.argb.size == 1) drawPath(path, Color(layer.argb[0]), style = stroke)
            else drawPath(path, Brush.horizontalGradient(layer.argb.map { Color(it) }, startX = 0f, endX = w), style = stroke)
        }
        is BackdropLayer.Disc -> drawCircle(Color(layer.argb), layer.r, Offset(layer.x, layer.y))
    }
}

private fun pathOf(xy: FloatArray, close: Boolean) = Path().apply {
    moveTo(xy[0], xy[1])
    var i = 2
    while (i < xy.size) { lineTo(xy[i], xy[i + 1]); i += 2 }
    if (close) close()
}
