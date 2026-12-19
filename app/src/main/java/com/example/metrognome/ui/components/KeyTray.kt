package com.example.metrognome.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.example.metrognome.ui.overlays.ModalPresence
import com.example.metrognome.ui.theme.AppColors
import com.example.metrognome.ui.theme.AppRadius
import com.example.metrognome.ui.theme.SmoothCornerShape
import com.example.metrognome.ui.theme.smoothRoundRectPath
import androidx.compose.ui.util.lerp as lerpFloat

/** Which way a [KeyTray] unfolds from its key. */
enum class TrayDirection { Left, Right }

/** Room the tray keeps around its keys. Tray radius 20 minus this = the keys' Inset 12: concentric. */
val TRAY_PAD = 8.dp
private val TRAY_RADIUS = 20.dp
private val TRAY_GAP = 8.dp
private const val CLOSE_MS = 180
private val EmphasizedAccelerate = CubicBezierEasing(0.3f, 0f, 0.8f, 0.15f)

/**
 * A key on Home's second row that unfolds sideways into a tray of more keys, the height of the
 * row, then folds back into itself. One grammar for every such key (the More key's Screen and
 * Sound, the subdivision key's Off / 2 / 3 / 4), so they open, move and close alike.
 *
 * The tray grows toward [direction] on a spring, its contents slide in nearest the key first
 * ([trayReveal]), and the key, which stays put at the tray's near end, turns into a close mark
 * ([TrayKey]). The tray is a smoothed rounded rectangle padded by the difference between its
 * radius and the keys' (18 - 6 = 12), so every corner is concentric. It is a popup counted by
 * [ModalPresence]; a tap outside or Back closes it.
 *
 * [key] draws the key: closed in the row (`t` = 0, `open` false) and inside the tray (`t` the
 * unfold progress, `open` true); its onClick opens or closes. [items] draws the tray's keys in
 * screen order, given the progress, a way to close, and the key's size.
 */
@Composable
fun KeyTray(
    direction: TrayDirection,
    modifier: Modifier = Modifier,
    key: @Composable (t: Float, open: Boolean, onClick: () -> Unit, modifier: Modifier) -> Unit,
    items: @Composable (t: Float, close: () -> Unit, keySize: DpSize) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(expanded) {
        if (expanded) {
            progress.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow))
        } else {
            progress.animateTo(0f, tween(CLOSE_MS, easing = EmphasizedAccelerate))
        }
    }
    var keySize by remember { mutableStateOf(IntSize.Zero) }

    Box(modifier = modifier.onSizeChanged { keySize = it }) {
        key(0f, false, { expanded = true }, Modifier.matchParentSize())
        if ((expanded || progress.value > 0f) && keySize != IntSize.Zero) {
            val density = LocalDensity.current
            val padPx = with(density) { TRAY_PAD.roundToPx() }
            val keyDp = with(density) { DpSize(keySize.width.toDp(), keySize.height.toDp()) }
            val close = { expanded = false }
            Popup(
                popupPositionProvider = remember(padPx, direction) { KeyAnchored(padPx, direction) },
                onDismissRequest = close,
                properties = PopupProperties(focusable = true),
            ) {
                ModalPresence.Register()
                val t = progress.value
                val shape = TrayShape(t, with(density) { keySize.width + 2 * TRAY_PAD.toPx() }, direction)
                val border = with(density) { 1.dp.toPx() }
                Row(
                    modifier = Modifier
                        .graphicsLayer {
                            clip = true
                            this.shape = shape
                        }
                        .drawBehind {
                            val path = (shape.createOutline(size, layoutDirection, this) as Outline.Generic).path
                            // A lit material rather than a flat fill: a touch lighter at the top,
                            // like a pane catching the room's light, then a gold hairline, then a
                            // brighter lip along the top edge only (the clip keeps both inside).
                            drawPath(
                                path,
                                Brush.verticalGradient(
                                    0f to lerp(AppColors.card, Color.White, 0.07f),
                                    1f to AppColors.card,
                                ),
                            )
                            drawPath(path, AppColors.goldBorder, style = Stroke(width = border * 2f))
                            drawPath(
                                path,
                                Brush.verticalGradient(
                                    0f to Color.White.copy(alpha = 0.16f),
                                    0.18f to Color.Transparent,
                                ),
                                style = Stroke(width = border * 2f),
                            )
                        }
                        .padding(TRAY_PAD),
                    horizontalArrangement = Arrangement.spacedBy(TRAY_GAP),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (direction == TrayDirection.Right) key(t, true, close, Modifier.size(keyDp))
                    items(t, close, keyDp)
                    if (direction == TrayDirection.Left) key(t, true, close, Modifier.size(keyDp))
                }
            }
        }
    }
}

/**
 * The slide-in for the tray key [fromKey] places away from the key (1 = beside it): it fades in
 * and travels out from the key's side, each one a beat after the one nearer the key.
 */
fun Modifier.trayReveal(t: Float, fromKey: Int, direction: TrayDirection, slidePx: Float): Modifier =
    this.graphicsLayer {
        // Each item starts a beat after the one nearer the key and always lands at t = 1, so the
        // furthest of four is as fully revealed as the nearest (a fixed duration left it at 82%).
        val start = (0.1f + 0.08f * (fromKey - 1)).coerceAtMost(0.6f)
        val local = ((t - start) / (1f - start)).coerceIn(0f, 1f)
        alpha = local
        val sign = if (direction == TrayDirection.Left) 1f else -1f
        translationX = (1f - local) * slidePx * sign
    }

/**
 * The key a [KeyTray] unfolds from. At [t] 0 it shows [closed] on its own face; as the tray
 * opens the face lights purple and [closed] turns away while a close mark turns in.
 */
@Composable
fun TrayKey(
    t: Float,
    onClick: () -> Unit,
    description: String,
    modifier: Modifier = Modifier,
    closedTint: Color = AppColors.surfaceVariant,
    closed: @Composable BoxScope.() -> Unit,
) {
    val tt = t.coerceIn(0f, 1f)
    RaisedControl(
        onClick = onClick,
        shape = AppRadius.Inset,
        tint = lerp(closedTint, AppColors.primaryPurple, tt),
        modifier = modifier.semantics { contentDescription = description },
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    rotationZ = 90f * tt
                    alpha = 1f - tt
                    scaleX = 1f - 0.4f * tt
                    scaleY = 1f - 0.4f * tt
                },
            content = closed,
        )
        if (tt > 0f) {
            AppIcon(
                glyph = AppIcons.Close,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(18.dp)
                    .graphicsLayer {
                        rotationZ = -90f * (1f - tt)
                        alpha = tt
                        scaleX = 0.6f + 0.4f * tt
                        scaleY = 0.6f + 0.4f * tt
                    },
            )
        }
    }
}

/** Places the popup so the key inside the tray lands exactly on the key in the row. */
private class KeyAnchored(private val pad: Int, private val direction: TrayDirection) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ) = IntOffset(
        x = if (direction == TrayDirection.Left) anchorBounds.right + pad - popupContentSize.width
        else anchorBounds.left - pad,
        y = anchorBounds.bottom + pad - popupContentSize.height,
    )
}

/**
 * The tray at progress [t]: the key plus its rim ([startWidthPx]) at the key's end, reaching the
 * full width at 1. Draws the tray and clips its keys, so nothing shows outside it while it opens.
 */
private class TrayShape(
    private val t: Float,
    private val startWidthPx: Float,
    private val direction: TrayDirection,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val width = lerpFloat(startWidthPx.coerceAtMost(size.width), size.width, t.coerceIn(0f, 1f))
        val path = smoothRoundRectPath(
            width, size.height, with(density) { TRAY_RADIUS.toPx() }, SmoothCornerShape.DEFAULT_SMOOTHING,
        )
        val left = if (direction == TrayDirection.Left) size.width - width else 0f
        return Outline.Generic(Path().apply { addPath(path, Offset(left, 0f)) })
    }
}
