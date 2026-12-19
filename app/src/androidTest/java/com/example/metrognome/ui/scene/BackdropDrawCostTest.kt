package com.example.metrognome.ui.scene

import android.util.Log
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.metrognome.ui.backdrop.BackdropChoice
import com.example.metrognome.ui.components.metro_items.items.ForestTree
import com.example.metrognome.ui.components.metro_items.items.NightBackdrop
import com.example.metrognome.ui.components.metro_items.items.TorchPost
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the Night Backdrop costs per frame, against two items already on every unlocked Home
 * (the Forest Tree and the Street Lantern). Draws into a software bitmap the size of a tall
 * phone's Home canvas, the worst case (the screen itself is hardware-drawn and cheaper).
 *
 * Prints `BackdropCost` lines to logcat. The bar: every view costs at most half of the tree
 * alone. 2026-12-19 on the Small Phone emulator: tree 6.2 ms, lantern 1.5, mountains 0.6, pines
 * 1.5, hills 0.5, aurora 1.8 (painted paths every frame had cost 2.6 to 7.2 ms; now one image). Run on the emulator:
 *   ./gradlew connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.example.metrognome.ui.scene.BackdropDrawCostTest
 */
@RunWith(AndroidJUnit4::class)
class BackdropDrawCostTest {

    private val w = 1080
    private val h = 1210
    private val frames = 400

    private fun timeDraws(block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit): Double {
        val bitmap = ImageBitmap(w, h)
        val canvas = Canvas(bitmap)
        val scope = CanvasDrawScope()
        val size = Size(w.toFloat(), h.toFloat())
        repeat(30) { scope.draw(Density(2.625f), LayoutDirection.Ltr, canvas, size, block) }  // warm caches and JIT
        val t0 = System.nanoTime()
        repeat(frames) { scope.draw(Density(2.625f), LayoutDirection.Ltr, canvas, size, block) }
        return (System.nanoTime() - t0) / 1e6 / frames
    }

    @Test
    fun everyViewCostsAtMostHalfOfTheTree() {
        val u = h / 17f
        val cx = w / 2f
        val baseY = h * 0.97f
        val tree = timeDraws { with(ForestTree) { draw(u, cx, baseY) } }
        val lamp = timeDraws { with(TorchPost) { draw(u, cx, baseY) } }
        Log.i("BackdropCost", "ForestTree %.3f ms/frame, TorchPost %.3f ms/frame".format(tree, lamp))
        Backdrop.entries.forEach { style ->
            BackdropChoice.setForTest(style)
            val ms = timeDraws { with(NightBackdrop) { draw(u, cx, baseY) } }
            Log.i("BackdropCost", "%s %.3f ms/frame".format(style.slug, ms))
            assertTrue("${style.slug} costs $ms ms, the tree $tree ms", ms <= tree * 0.5)
        }
        BackdropChoice.setForTest(Backdrop.DEFAULT)
    }
}
