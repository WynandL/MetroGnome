package com.example.metrognome.ui.scene

import com.example.metrognome.ui.components.metro_items.items.NightBackdrop
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rules that keep Metro's backdrop from fighting the scene (see Backdrop.kt), checked on
 * the canvas shapes Home really has: a tall phone (1080 x 1210 px), a small one (720 x 405 px)
 * and landscape (2400 x 700 px).
 */
class BackdropGeometryTest {

    private data class Canvas(val name: String, val w: Float, val h: Float) {
        val u get() = h / 17f
        val cx get() = w / 2f
        val baseY get() = h * 0.97f
    }

    private val canvases = listOf(
        Canvas("tall", 1080f, 1210f),
        Canvas("small", 720f, 405f),
        Canvas("landscape", 2400f, 700f),
    )

    private fun luminance(argb: Long): Double {
        fun ch(shift: Int): Double {
            val c = ((argb shr shift) and 0xFF) / 255.0
            return if (c <= 0.04045) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * ch(16) + 0.7152 * ch(8) + 0.0722 * ch(0)
    }

    private fun opaque(argb: Long) = (argb ushr 24) == 0xFFL

    private val skyBottom = 0xFF16133AL   // GnomeColors.bgBottom

    @Test
    fun everySolidLayerIsLighterThanTheSkySoDarkThingsKeepTheirOutline() {
        Backdrop.entries.forEach { style ->
            val c = canvases[0]
            BackdropGeometry.layers(style, c.w, c.h, c.u, c.cx, c.baseY)
                .filterIsInstance<BackdropLayer.Silhouette>()
                .filter { opaque(it.argb) }
                .forEach {
                    assertTrue("$style: a solid layer darker than the sky", luminance(it.argb) > luminance(skyBottom))
                }
        }
    }

    @Test
    fun fartherLayersArePaler() {
        assertTrue(luminance(HAZE_FAR) > luminance(HAZE_MID))
        assertTrue(luminance(HAZE_MID) > luminance(HAZE_NEAR))
    }

    @Test
    fun silhouettesStayLowUnderTheBpmBoxAndPills() {
        Backdrop.entries.forEach { style ->
            canvases.forEach { c ->
                BackdropGeometry.layers(style, c.w, c.h, c.u, c.cx, c.baseY)
                    .filterIsInstance<BackdropLayer.Silhouette>()
                    .forEach { layer ->
                        var minY = Float.MAX_VALUE
                        var i = 1
                        while (i < layer.xy.size) { minY = minOf(minY, layer.xy[i]); i += 2 }
                        val riseU = (c.baseY - minY) / c.u
                        assertTrue("$style on ${c.name} rises ${riseU}u", riseU <= MAX_RISE_U + 0.01f)
                    }
            }
        }
    }

    @Test
    fun theAuroraStaysFaint() {
        val c = canvases[0]
        BackdropGeometry.layers(Backdrop.AURORA, c.w, c.h, c.u, c.cx, c.baseY)
            .filterIsInstance<BackdropLayer.Line>()
            .flatMap { it.argb }
            .forEach { assertTrue("aurora alpha ${it ushr 24}", (it ushr 24) <= 0x14L) }
    }

    @Test
    fun theTwoNearPeaksStandBesideMetroNotBehindHimNorBehindTheLamp() {
        // Metro is about 2.6 u either side of his centre (arm to baton); the lamp post stands at
        // max(0.82 w, cx + 5.2 u). The highest point left and right of him must be in the open.
        canvases.forEach { c ->
            val ridge = BackdropGeometry.layers(Backdrop.MOUNTAINS, c.w, c.h, c.u, c.cx, c.baseY)
                .filterIsInstance<BackdropLayer.Silhouette>().first().xy
            val lampX = maxOf(c.w * 0.82f, c.cx + 5.2f * c.u)
            fun peak(range: ClosedFloatingPointRange<Float>): Float {
                var best = Float.MAX_VALUE; var bx = 0f
                var i = 0
                while (i < ridge.size) {
                    val dx = (ridge[i] - c.cx) / c.u
                    if (dx in range && ridge[i + 1] < best) { best = ridge[i + 1]; bx = ridge[i] }
                    i += 2
                }
                return bx
            }
            val right = peak(0f..5.2f)
            assertTrue("${c.name}: right peak behind Metro", (right - c.cx) / c.u > 2.6f)
            assertTrue("${c.name}: right peak behind the lamp", lampX - right > 1.0f * c.u)
            val left = peak(-5f..0f)
            assertTrue("${c.name}: left peak behind Metro", (c.cx - left) / c.u > 2.6f)
        }
    }

    @Test
    fun geometryIsTheSameEveryTimeSoNothingFlickers() {
        val c = canvases[0]
        Backdrop.entries.forEach { style ->
            val a = BackdropGeometry.layers(style, c.w, c.h, c.u, c.cx, c.baseY)
            val b = BackdropGeometry.layers(style, c.w, c.h, c.u, c.cx, c.baseY)
            assertEquals(a.size, b.size)
            a.zip(b).forEach { (x, y) ->
                if (x is BackdropLayer.Silhouette && y is BackdropLayer.Silhouette) assertTrue(x.xy.contentEquals(y.xy))
            }
        }
    }

    @Test
    fun slugsAreStableAndUnknownFallsBackToTheDefault() {
        assertEquals(listOf("mountains", "pines", "hills", "aurora"), Backdrop.entries.map { it.slug })
        assertEquals(Backdrop.MOUNTAINS, Backdrop.fromSlug(null))
        assertEquals(Backdrop.MOUNTAINS, Backdrop.fromSlug("trunks"))
        Backdrop.entries.forEach { assertEquals(it, Backdrop.fromSlug(it.slug)) }
    }

    @Test
    fun theItemHasNoTapTargetSoItNeverSwallowsTapsMeantForTheTreeOrLamp() {
        // (Its place as the first background entry of METRO_ITEM_REGISTRY, which is the draw
        // order, is commented at the entry: the registry cannot load on the JVM.)
        assertNull(NightBackdrop.hitCenter(10f))
        assertNull(NightBackdrop.hitCenterOnCanvas(1080f, 1210f, 71f, 2.6f))
    }
}
