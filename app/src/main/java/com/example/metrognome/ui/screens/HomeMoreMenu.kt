package com.example.metrognome.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.metrognome.haptics.HapticPattern
import com.example.metrognome.haptics.LocalHaptics
import com.example.metrognome.ui.components.AppGlyph
import com.example.metrognome.ui.components.AppIcon
import com.example.metrognome.ui.components.AppIcons
import com.example.metrognome.ui.components.KeyTray
import com.example.metrognome.ui.components.RaisedControl
import com.example.metrognome.ui.components.TrayDirection
import com.example.metrognome.ui.components.TrayKey
import com.example.metrognome.ui.components.trayReveal
import com.example.metrognome.ui.theme.AppColors
import com.example.metrognome.ui.theme.AppRadius

/** One switch in [HomeMoreMenu]: a tile that is lit while the switch is on. */
internal class HomeMoreItem(
    val label: String,
    val caption: String,
    /** Every caption this switch can show, so the tile is sized for the widest and never moves. */
    val allCaptions: List<String>,
    val icon: AppGlyph,
    /** The switch is on: the tile is lit (purple face, gold glyph), as in a control centre. */
    val on: Boolean,
    /** The state deserves notice (sound muted): the caption turns gold, like the key's dot. */
    val alert: Boolean = false,
    val contentDescription: String,
    val onClick: () -> Unit,
)

/**
 * The "more" key at the end of Home's second row, holding the switches that are set once and
 * left (Screen, Sound) so the row keeps the keys you reach for mid-practice.
 *
 * Tapping it unfolds a [KeyTray] to the left: a tile per switch, each with its glyph, name and
 * state. The key wears a small gold dot while [badge] is set (Home passes "muted"): a silent
 * metronome with its cause hidden would look broken. [quiet] silences the toggle haptic during
 * a session, when the microphone may be listening.
 */
@Composable
internal fun HomeMoreMenu(
    items: List<HomeMoreItem>,
    badge: Boolean,
    modifier: Modifier = Modifier,
    quiet: Boolean = false,
) {
    val slide = with(LocalDensity.current) { 16.dp.toPx() }
    val description = "More: " + items.joinToString { "${it.label} ${it.caption}" }
    KeyTray(
        direction = TrayDirection.Left,
        modifier = modifier,
        key = { t, open, onClick, keyModifier ->
            TrayKey(
                t = t,
                onClick = onClick,
                description = if (open) "Close" else description,
                modifier = keyModifier,
            ) {
                AppIcon(
                    glyph = AppIcons.MoreVert,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.align(Alignment.Center).size(20.dp),
                )
                if (badge && !open) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = (-6).dp, y = 6.dp)
                            .size(6.dp)
                            .background(AppColors.gold, CircleShape)
                    )
                }
            }
        },
        items = { t, _, keySize ->
            items.forEachIndexed { index, item ->
                MoreTile(
                    item = item,
                    height = keySize.height,
                    quiet = quiet,
                    modifier = Modifier.trayReveal(t, items.size - index, TrayDirection.Left, slide),
                )
            }
        },
    )
}

/**
 * A switch as a tile: its glyph, its name, and its state in words. Lit while on; a toggle
 * crossfades the face, pops the glyph, and ticks (unless [quiet]).
 */
@Composable
private fun MoreTile(item: HomeMoreItem, height: Dp, quiet: Boolean, modifier: Modifier) {
    val haptics = LocalHaptics.current
    val face by animateColorAsState(
        targetValue = if (item.on) AppColors.primaryPurple else AppColors.surfaceVariant,
        animationSpec = tween(220),
        label = "tileFace",
    )
    val glyphTint by animateColorAsState(
        targetValue = if (item.on) AppColors.gold else Color.White.copy(alpha = 0.6f),
        animationSpec = tween(220),
        label = "tileGlyph",
    )
    val pop = remember { Animatable(1f) }
    var seen by remember { mutableStateOf(item.on) }
    LaunchedEffect(item.on) {
        if (item.on == seen) return@LaunchedEffect
        seen = item.on
        pop.snapTo(0.72f)
        pop.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium))
    }

    RaisedControl(
        onClick = {
            if (!quiet) haptics.fire(HapticPattern.TICK)
            item.onClick()
        },
        shape = AppRadius.Inset,
        tint = face,
        modifier = modifier
            .height(height)
            .semantics(mergeDescendants = true) {
                role = Role.Switch
                contentDescription = item.contentDescription
                stateDescription = item.caption
            },
    ) {
        Row(
            modifier = Modifier.fillMaxHeight().padding(start = 14.dp, end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIcon(
                glyph = item.icon,
                contentDescription = null,
                tint = glyphTint,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer {
                        scaleX = pop.value
                        scaleY = pop.value
                    },
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = item.label,
                    color = AppColors.textPrimary,
                    fontSize = 14.sp,
                    lineHeight = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // Sized by the widest caption (the others laid out unseen in the same box), so a
                // toggle never changes the tile's width and the tray never shifts.
                Box {
                    (item.allCaptions + item.caption).distinct().forEach { caption ->
                        Text(
                            text = caption,
                            color = when {
                                item.alert -> AppColors.goldSoft
                                item.on -> Color.White.copy(alpha = 0.75f)
                                else -> AppColors.textDim
                            },
                            fontSize = 12.sp,
                            lineHeight = 15.sp,
                            maxLines = 1,
                            modifier = Modifier.graphicsLayer { alpha = if (caption == item.caption) 1f else 0f },
                        )
                    }
                }
            }
        }
    }
}
