package com.example.metrognome.ui.subdivision

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.metrognome.audio.metronome.subdivision.Subdivision
import com.example.metrognome.haptics.HapticPattern
import com.example.metrognome.haptics.LocalHaptics
import com.example.metrognome.ui.components.KeyTray
import com.example.metrognome.ui.components.RaisedControl
import com.example.metrognome.ui.components.TrayDirection
import com.example.metrognome.ui.components.TrayKey
import com.example.metrognome.ui.components.trayReveal
import com.example.metrognome.ui.theme.AppColors
import com.example.metrognome.ui.theme.AppRadius
import com.example.metrognome.viewmodel.SubdivisionStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** How long the chosen key shows lit before the tray folds away. */
private const val CHOSEN_HOLD_MS = 260L
private val CHOICE_WIDTH = 52.dp

/**
 * Home's subdivision key. A tap unfolds a tray to the right with the four settings side by
 * side, Off, 2, 3, 4, the current one lit; one tap picks, lights it, and the tray folds away.
 *
 * Before 2026-12-19 the key stepped round Off, 2, 3, 4 a tap at a time, so going from 2 back
 * to Off took three taps, each logged and each with its own snackbar. GA4 (28 days to 12-18)
 * showed 1,470 subdivision_changed events from 79 users, 18.6 each: people stepping past the
 * setting they wanted. [onChoose] fires once per real choice; [quiet] silences the haptic in a
 * session, when the microphone may be listening.
 */
@Composable
fun SubdivisionTrayKey(
    status: SubdivisionStatus,
    onChoose: (Subdivision) -> Unit,
    modifier: Modifier = Modifier,
    quiet: Boolean = false,
) {
    val slide = with(LocalDensity.current) { 16.dp.toPx() }
    val on = status.chosen != Subdivision.OFF
    KeyTray(
        direction = TrayDirection.Right,
        modifier = modifier,
        key = { t, open, onClick, keyModifier ->
            TrayKey(
                t = t,
                onClick = onClick,
                description = if (open) "Close" else "Subdivision, ${if (on) status.chosen.label else "off"}",
                modifier = keyModifier,
                closedTint = if (on) AppColors.primaryPurple else AppColors.surfaceVariant,
            ) {
                SubdivisionMark(
                    clicks = status.chosen.clicks,
                    color = markColor(on, status.sounding),
                    modifier = Modifier.align(Alignment.Center).size(width = 30.dp, height = 20.dp),
                )
            }
        },
        items = { t, close, keySize ->
            val scope = rememberCoroutineScope()
            val haptics = LocalHaptics.current
            Subdivision.entries.forEachIndexed { index, choice ->
                SubdivisionChoice(
                    choice = choice,
                    selected = choice == status.chosen,
                    sounding = status.sounding,
                    height = keySize.height,
                    onClick = {
                        if (!quiet) haptics.fire(HapticPattern.TICK)
                        if (choice != status.chosen) onChoose(choice)
                        scope.launch {
                            delay(CHOSEN_HOLD_MS)
                            close()
                        }
                    },
                    modifier = Modifier.trayReveal(t, index + 1, TrayDirection.Right, slide),
                )
            }
        },
    )
}

/** Gold while the sub-ticks sound, dim while held (tempo or session), muted when off. */
private fun markColor(on: Boolean, sounding: Boolean): Color = when {
    !on -> AppColors.textMuted
    sounding -> AppColors.gold
    else -> AppColors.textDim
}

@Composable
private fun SubdivisionChoice(
    choice: Subdivision,
    selected: Boolean,
    sounding: Boolean,
    height: Dp,
    onClick: () -> Unit,
    modifier: Modifier,
) {
    val face by animateColorAsState(
        targetValue = if (selected) AppColors.primaryPurple else AppColors.surfaceVariant,
        animationSpec = tween(200),
        label = "choiceFace",
    )
    RaisedControl(
        onClick = onClick,
        shape = AppRadius.Inset,
        tint = face,
        modifier = modifier
            .size(width = CHOICE_WIDTH, height = height)
            .semantics(mergeDescendants = true) {
                role = Role.RadioButton
                this.selected = selected
                contentDescription = if (choice == Subdivision.OFF) "No subdivision" else "${choice.clicks} clicks per beat"
            },
    ) {
        if (choice == Subdivision.OFF) {
            Text(
                text = "Off",
                color = if (selected) Color.White else AppColors.textMuted,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        } else {
            SubdivisionMark(
                clicks = choice.clicks,
                color = when {
                    !selected -> AppColors.textMuted
                    sounding -> AppColors.gold
                    else -> Color.White
                },
                modifier = Modifier.size(width = 30.dp, height = 20.dp),
            )
        }
    }
}
