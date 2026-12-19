package com.example.metrognome.ui.components.metro_items.items

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.example.metrognome.ui.backdrop.BackdropChoice
import com.example.metrognome.ui.components.metro_items.MetroItem
import com.example.metrognome.ui.scene.drawBackdrop

/**
 * The Night Backdrop: a far landscape behind the whole scene, in one of four views the player
 * picks in Settings ([BackdropChoice], ui/scene/Backdrop.kt). Added 2026-12-19.
 *
 * An item like any other (registry, unlock popup, collection, dev preview, item_unlocked), with
 * three differences:
 * - It must draw before every other background item, so its registry entry is the first
 *   non-body-attached one (the registry's order is the background draw order).
 * - It has no tap target ([hitCenter] stays null). It covers the whole scene, so any target
 *   would swallow taps meant for the tree, the guitar or the lamp post, which are tested in
 *   registry order after it.
 * - Its preview (unlock popup, collection) frames the landscape itself: centred 2.6 u above
 *   Metro's feet with a 3.8 u radius, so the box shows from the ground to above the peaks
 *   instead of mostly empty sky. (The aurora's ribbon sits higher and stays out of frame.)
 */
object NightBackdrop : MetroItem {
    override val id            = "night_backdrop"
    override val displayName   = "Night Backdrop"
    override val description   = "A far landscape behind Metro's night: mountains, pines, hills or the northern lights."
    override val earnedMessage = "Your first beats earned Metro a horizon. Pick a view; change it any time in Settings."
    override val isBodyAttached = false

    override fun previewCenter(canvasW: Float, canvasH: Float, u: Float, baseY: Float) =
        Offset(canvasW * 0.5f, baseY - 2.6f * u)

    override fun previewRadius(u: Float) = u * 3.8f

    override fun DrawScope.draw(u: Float, cx: Float, baseY: Float) {
        drawBackdrop(BackdropChoice.style, u, cx, baseY)
    }
}
