package com.example.metrognome.ui.components

import android.Manifest
import com.example.metrognome.ui.theme.AppRadius
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.metrognome.audio.selftest.AudioRoute
import com.example.metrognome.audio.selftest.AudioRouteMonitor
import com.example.metrognome.audio.selftest.MicCalibration
import com.example.metrognome.audio.selftest.SelfTestCalibrationStore
import com.example.metrognome.ui.components.metro_items.MetroItemTracker
import com.example.metrognome.ui.theme.AppColors

/**
 * Dual-state microphone-timing strip for the mic-scoring surfaces (Speed Trainer,
 * Practice, Rhythm Game). One component, two jobs, driven by the single master flag
 * [MicCalibration.isActive] plus whether a Groove Check has ever been run:
 *
 *  - **Active** (opted in AND calibrated AND the OS still actually holds RECORD_AUDIO):
 *    an informational reminder that mic timing is on, pointing to the single control in
 *    Settings. Always available; pass no [onStartCheck] and this is all you get (e.g.
 *    the Rhythm card).
 *  - **On but permission gone** (opted in AND calibrated, but the live permission check
 *    fails): [MicCalibration.isActive] alone can't tell this apart from the true active
 *    state - it only reads the persisted opt-in flag, which (unlike the OS grant) survives
 *    an uninstall/reinstall via SharedPreferences backup. Without this branch the pill
 *    would just vanish silently the moment permission is missing, which is exactly what
 *    made the mic being dead invisible during a session. Tapping calls [onFixPermission]
 *    where the caller offers it - a lightweight re-request (see
 *    [com.example.metrognome.ui.components.MicPermissionRecovery.fixPermission]), NOT the
 *    full Groove Check: the device already proved itself once, so re-running the whole
 *    onboarding flow here would be a needless, confusing detour. No [onFixPermission] means
 *    a non-interactive note pointing at Settings instead.
 *  - **Wrong output** (active and permitted, but the phone is on Bluetooth/headphones while
 *    the check was measured on the speaker): sessions run without mic scoring
 *    ([MicCalibration.isUsable]) and this says how to get it back. Follows the route live.
 *  - **Never checked** (not active AND zero completed checks) AND an [onStartCheck] is
 *    supplied: a tappable onboarding CTA inviting the user to run the Groove Check
 *    right here. This is how we surface an otherwise Settings-buried feature at the
 *    moment it is relevant (the player is about to practise their timing).
 *  - **Checked but off** (ran a check that did not enable it, e.g. a device that is not
 *    a good fit): renders nothing. The CTA self-terminates after one run so a player is
 *    never nagged to retry something their phone already declined.
 *
 * This is an inline layout element inside the host card/dialog, not the transient
 * banner queue. Renders nothing when neither state applies, so callers drop it in
 * unconditionally; the leading spacing is only emitted when it actually shows.
 */
@Composable
fun MicTimingNudge(
    modifier: Modifier = Modifier,
    /**
     * Fixes a live-permission gap on an already-calibrated device: a lightweight
     * re-request (or a hop to App Settings if permanently denied), never the full
     * Groove Check. See [com.example.metrognome.ui.components.MicPermissionRecovery].
     */
    onFixPermission: (() -> Unit)? = null,
    /** When supplied, enables the off-state onboarding CTA that launches the Groove Check. */
    onStartCheck: (() -> Unit)? = null,
    /**
     * Bump this from the host after a Groove Check resolves, or after
     * [MicPermissionRecovery.fixPermission] resolves, so the strip re-reads its
     * (non-reactive, SharedPreferences-backed) state in place. Without it Compose skips
     * this subtree and a just-finished check would not clear the CTA until the host
     * dialog is closed and reopened.
     */
    refreshKey: Int = 0,
) {
    val context = LocalContext.current
    val cal = remember(refreshKey) { MicCalibration.read(context) }
    val micGranted = remember(refreshKey) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }
    val checksDone = remember(refreshKey) { MetroItemTracker(context).micChecksCompleted() }
    // The live output route, so plugging in earbuds while this screen is open updates the
    // strip at once. Sessions read the route themselves when they start (MicCalibration.isUsable).
    var route by remember { mutableStateOf(cal.currentRoute) }
    DisposableEffect(Unit) {
        val monitor = AudioRouteMonitor(context)
        fun watch(from: AudioRoute) {
            route = from
            monitor.start(from) { now -> watch(now) }
        }
        watch(monitor.currentRoute())
        onDispose { monitor.stop() }
    }

    // An old pass invited to rerun once; "Not now" or any finished run ends it for good.
    var recheckDeclined by remember { mutableStateOf(false) }

    when {
        cal.isActive && micGranted && route != cal.calibratedRoute -> WrongRouteReminder(modifier, route)
        cal.isActive && micGranted && cal.needsRecheck && onStartCheck != null && !recheckDeclined ->
            RecheckCta(
                modifier = modifier,
                onStartCheck = onStartCheck,
                onDecline = {
                    SelfTestCalibrationStore(context).declineRecheck()
                    recheckDeclined = true
                },
            )
        cal.isActive && micGranted -> ActiveReminder(modifier)
        cal.isActive && !micGranted -> PermissionNeededReminder(modifier, onFixPermission)
        onStartCheck != null && checksDone == 0 -> StartCheckCta(modifier, onStartCheck)
        // Off and already checked once (or no CTA wanted here): stay silent.
    }
}

@Composable
private fun ActiveReminder(modifier: Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(AppRadius.Button)
            .background(AppColors.goldTint)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    ) {
        AppIcon(
            glyph = AppIcons.Mic,
            contentDescription = null,
            tint = AppColors.gold,
            modifier = Modifier.size(14.dp),
        )
        Text(
            "Groove Check is on",
            color = AppColors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            "· change in Settings",
            color = AppColors.textMuted,
            fontSize = 10.sp,
            lineHeight = 14.sp,
        )
    }
}

/**
 * Mic mode is on, but the phone is not on the output the Groove Check was measured on, so
 * this session scores without the mic. Not tappable: the fix is the user's (unplug, disconnect).
 */
@Composable
private fun WrongRouteReminder(modifier: Modifier, route: AudioRoute) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(AppRadius.Button)
            .background(AppColors.goldTint)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AppIcon(
            glyph = AppIcons.Mic,
            contentDescription = null,
            tint = AppColors.gold,
            modifier = Modifier.size(16.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Groove Check needs the phone speaker",
                color = AppColors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                when (route) {
                    AudioRoute.BLUETOOTH -> "Disconnect Bluetooth audio to score your timing"
                    AudioRoute.WIRED -> "Unplug headphones to score your timing"
                    else -> "Switch to the phone speaker to score your timing"
                },
                color = AppColors.textMuted,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
    }
}

@Composable
private fun PermissionNeededReminder(modifier: Modifier, onFix: (() -> Unit)?) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(AppRadius.Button)
            .background(AppColors.goldTint)
            .let { if (onFix != null) it.clickable(onClick = onFix) else it }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AppIcon(
            glyph = AppIcons.Mic,
            contentDescription = null,
            tint = AppColors.gold,
            modifier = Modifier.size(16.dp),
        )
        // Title + subtitle stack instead of one wrapping row: the "tap to fix" hint
        // gets its own line so it can't end up stranded at an odd height once the
        // headline wraps to two lines on narrower screens or larger text scale.
        //
        // Every headline here sets lineHeight explicitly alongside fontSize. Material3
        // provides Typography.bodyLarge as the ambient text style, and that carries a FIXED
        // lineHeight of 24.sp to go with its 16.sp size. Overriding only fontSize leaves the
        // 24.sp behind, so a 12.sp headline is laid out on double-height lines — invisible
        // while it fits on one line, and a gaping hole the moment it wraps.
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Groove Check needs microphone access",
                color = AppColors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                if (onFix != null) "Tap to fix" else "Fix in Settings",
                color = AppColors.textMuted,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        if (onFix != null) {
            AppIcon(
                glyph = AppIcons.ChevronRight,
                contentDescription = null,
                tint = AppColors.gold,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * A pass measured before the steady output anchor (gate logic 6) is invited to run the check
 * once more: on the dev's phone the old anchor set the constant ~10 ms off in 3 of 5 runs. A
 * failed rerun keeps the earlier pass, so the invitation can never take mic timing away.
 */
@Composable
private fun RecheckCta(modifier: Modifier, onStartCheck: () -> Unit, onDecline: () -> Unit) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(AppRadius.Button)
            .background(AppColors.goldTint)
            .clickable(onClick = onStartCheck)
            .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppIcon(
            glyph = AppIcons.Mic,
            contentDescription = null,
            tint = AppColors.gold,
            modifier = Modifier.size(15.dp),
        )
        Column(modifier = Modifier.weight(1f).padding(vertical = 7.dp)) {
            Text(
                "Groove Check got sharper",
                color = AppColors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Run it again, about a minute",
                color = AppColors.textMuted,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        QuietCloseButton(onClick = onDecline)
    }
}

@Composable
private fun StartCheckCta(modifier: Modifier, onStartCheck: () -> Unit) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(AppRadius.Button)
            .background(AppColors.goldTint)
            .clickable(onClick = onStartCheck)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        AppIcon(
            glyph = AppIcons.Mic,
            contentDescription = null,
            tint = AppColors.gold,
            modifier = Modifier.size(15.dp),
        )
        // Title over subtitle, as in PermissionNeededReminder: side by side, the subtitle
        // wrapped into a ragged second column at 1.3x fonts.
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Score your timing",
                color = AppColors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                "Run a quick Groove Check",
                color = AppColors.textMuted,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                modifier = Modifier.padding(top = 1.dp),
            )
        }
        AppIcon(
            glyph = AppIcons.ChevronRight,
            contentDescription = null,
            tint = AppColors.gold,
            modifier = Modifier.size(16.dp),
        )
    }
}
