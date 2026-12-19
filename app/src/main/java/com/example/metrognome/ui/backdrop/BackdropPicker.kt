package com.example.metrognome.ui.backdrop

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.metrognome.haptics.HapticPattern
import com.example.metrognome.haptics.LocalHaptics
import com.example.metrognome.ui.components.ItemProgressBar
import com.example.metrognome.ui.components.PinnedLines
import com.example.metrognome.ui.components.PinnedSlot
import com.example.metrognome.ui.components.PrimaryButton
import com.example.metrognome.ui.components.RaisedControl
import com.example.metrognome.ui.components.drawGnome
import com.example.metrognome.ui.dialogs.AppDialog
import com.example.metrognome.ui.dialogs.DialogCloseButton
import com.example.metrognome.ui.dialogs.DialogTitle
import com.example.metrognome.ui.overlays.OverlayEyebrow
import com.example.metrognome.ui.scene.Backdrop
import com.example.metrognome.ui.scene.drawBackdrop
import com.example.metrognome.ui.theme.AppColors
import com.example.metrognome.ui.theme.AppRadius

private val PREVIEW_HEIGHT = 200.dp
private val CHOICE_HEIGHT = 52.dp

/**
 * The key pictures brighten the landscape 1.8x: at key size the scene's deliberately faint
 * colours (every layer only a little lighter than the night sky) read as an empty key.
 */
private val THUMB_BOOST = ColorFilter.colorMatrix(
    ColorMatrix(
        floatArrayOf(
            1.8f, 0f, 0f, 0f, 0f,
            0f, 1.8f, 0f, 0f, 0f,
            0f, 0f, 1.8f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    ),
)

private const val TITLE = "Metro's Backdrop"

/**
 * Settings' "Metro's Backdrop" row in the Items card, built like Glissie's row (title,
 * description, one full-width button; purple, since gold there means buying). The button opens [BackdropDialog], where the view is chosen.
 *
 * Locked, it says what unlocks it with the progress so far; the views can still be looked
 * through and picked (the pick is kept for the unlock).
 */
@Composable
fun BackdropSection(
    unlocked: Boolean,
    unlockText: String,
    progress: Float,
    progressLabel: String,
    onOpen: () -> Unit,
) {
    val shown = BackdropChoice.shown
    Column(modifier = Modifier.padding(bottom = 14.dp)) {
        Text(TITLE, color = AppColors.textPrimary, modifier = Modifier.padding(bottom = 2.dp))
        Text(
            text = when {
                !unlocked -> "A far landscape behind Metro's night. To unlock: $unlockText."
                shown == null -> "Off. Metro's night has no horizon."
                else -> "Showing ${shown.displayName}. ${shown.blurb}"
            },
            color = AppColors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(bottom = 6.dp),
        )
        if (!unlocked) BackdropProgress(progress, progressLabel, Modifier.padding(bottom = 10.dp))
        PrimaryButton(
            label = if (unlocked) "Choose the view" else "Look through the views",
            onClick = onOpen,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * The backdrop picker: Metro in front of the view, its name and a line about it, then one key
 * per view plus Off. A tap changes the view at once (Home follows live); Done or the X closes.
 * Built on [AppDialog], the shared spring-in shell, with the close row and eyebrow of the
 * item dialogs.
 */
@Composable
fun BackdropDialog(
    unlocked: Boolean,
    unlockText: String,
    progress: Float,
    progressLabel: String,
    onChoose: (Backdrop?) -> Unit,
    onDismiss: () -> Unit,
) {
    val shown = BackdropChoice.shown
    AppDialog(onDismiss = onDismiss, maxWidth = 392.dp, scrollable = true) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            DialogCloseButton(onClick = onDismiss)
        }
        OverlayEyebrow("✦   ${TITLE.uppercase()}   ✦", color = AppColors.goldSoft)
        Spacer(Modifier.height(8.dp))
        DialogTitle(shown?.displayName ?: "No backdrop")
        Spacer(Modifier.height(18.dp))
        BackdropChooser(onChoose = onChoose)
        if (!unlocked) {
            Spacer(Modifier.height(14.dp))
            Text(
                "Your pick shows on Home once it unlocks. To unlock: $unlockText.",
                color = AppColors.textMuted,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
            BackdropProgress(progress, progressLabel)
        }
        Spacer(Modifier.height(20.dp))
        PrimaryButton("Done", onDismiss, Modifier.fillMaxWidth())
    }
}

/**
 * The choosing itself, shared by [BackdropDialog] and the Night Backdrop's unlock popup: Metro
 * in front of the view shown, a pinned line about it, and one key per view plus Off. A tap
 * changes the view at once.
 */
@Composable
fun BackdropChooser(
    onChoose: (Backdrop?) -> Unit,
    previewHeight: androidx.compose.ui.unit.Dp = PREVIEW_HEIGHT,
    showBlurb: Boolean = true,
) {
    val shown = BackdropChoice.shown
    val haptics = LocalHaptics.current
    BackdropPreview(style = shown, modifier = Modifier.fillMaxWidth().height(previewHeight))
    Spacer(Modifier.height(12.dp))
    if (showBlurb) PinnedSlot(lineHeight = 19.sp, lines = 2, alignment = Alignment.Center) {
        Text(
            text = shown?.blurb ?: "Just Metro and the night sky.",
            color = AppColors.textSecondary,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            textAlign = TextAlign.Center,
            style = PinnedLines,
            minLines = 2,
            maxLines = 2,
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (showBlurb) Spacer(Modifier.height(14.dp))
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().selectableGroup(),
    ) {
        (listOf<Backdrop?>(null) + Backdrop.entries).forEach { style ->
            BackdropChoiceKey(
                style = style,
                selected = style == shown,
                onClick = {
                    haptics.fire(HapticPattern.TICK)
                    onChoose(style)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun BackdropProgress(progress: Float, label: String, modifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier) {
        ItemProgressBar(progress = progress, modifier = Modifier.weight(1f).height(5.dp))
        Spacer(Modifier.width(10.dp))
        Text(label, color = AppColors.textMuted, fontSize = 12.sp, lineHeight = 16.sp)
    }
}

/** Metro in front of [style] (null: no backdrop), drawn as Home draws them (u = height / 17, feet at 97%). */
@Composable
fun BackdropPreview(style: Backdrop?, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(AppRadius.Inset)
            .background(Brush.verticalGradient(listOf(AppColors.previewBgTop, AppColors.previewBgBottom)))
            .semantics { contentDescription = style?.let { "Metro in front of ${it.displayName}" } ?: "Metro, no backdrop" },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val u = size.height / 17f
            val cx = size.width / 2f
            val baseY = size.height * 0.97f
            if (style != null) drawBackdrop(style, u, cx, baseY)
            drawGnome(u = u, cx = cx, baseY = baseY)
        }
    }
}

/** One view's key: a brightened picture of it over the night sky, its short name below. */
@Composable
private fun BackdropChoiceKey(
    style: Backdrop?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val face by animateColorAsState(
        targetValue = if (selected) AppColors.primaryPurple else AppColors.surfaceVariant,
        animationSpec = tween(200),
        label = "backdropFace",
    )
    val name = style?.shortName ?: "Off"
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.semantics(mergeDescendants = true) {
            role = Role.RadioButton
            this.selected = selected
            contentDescription = style?.displayName ?: "No backdrop"
        },
    ) {
        RaisedControl(
            onClick = onClick,
            shape = AppRadius.Inset,
            tint = face,
            modifier = Modifier.fillMaxWidth().height(CHOICE_HEIGHT),
        ) {
            Canvas(
                Modifier
                    .padding(5.dp)
                    .fillMaxSize()
                    .clip(AppRadius.Small)
                    .background(Brush.verticalGradient(listOf(AppColors.previewBgTop, AppColors.previewBgBottom))),
            ) {
                if (style != null) {
                    drawBackdrop(style, size.height / 5f, size.width / 2f, size.height * 1.02f, THUMB_BOOST)
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            name,
            color = if (selected) AppColors.textPrimary else AppColors.textMuted,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}
