package com.example.metrognome.audio.selftest

import android.content.Context

/**
 * The single place every microphone-scoring feature (Speed Trainer, Practice, Rhythm
 * Game) asks the same two questions: "may the user turn mic mode on?" and "what
 * latency should I correct for?". Every consumer reads mic calibration ONLY through
 * here, so the three features can never drift apart in how they gate or correct.
 *
 * There is exactly one user-facing control - the mic toggle in Settings. Every feature
 * reads [isActive] to decide whether to run the mic; nothing has its own toggle.
 *
 * Rules (one place, applied identically everywhere):
 *  - [isCalibrated]  a passing self-test exists, so the toggle MAY be turned on.
 *  - [enabled]       the user's single app-wide opt-in (kept even while disabled).
 *  - [isActive]      the mic should actually run now: [enabled] AND [isCalibrated].
 *  - [isUnsupported] a self-test FAIL is on record from the *current* gate rubric; a FAIL
 *                    from an older rubric reads as never tested, so the check is offered again.
 *  - [latencyMs]     the acoustic round-trip to subtract from raw onsets.
 *  - [isUsable]      what a scoring session gates on: [isActive] AND the phone is on the
 *                    output route the check was measured on ([calibratedRoute]). Bluetooth
 *                    adds ~150-250 ms and headphones keep the click out of the mic, so a
 *                    speaker calibration means nothing there; the session runs without mic
 *                    scoring and [com.example.metrognome.ui.components.MicTimingNudge] says why.
 *                    [isActive] alone still drives Settings and the permission recovery.
 *
 * Calibration is required for real use - there is no dev bypass, so the production flow
 * (turn on -> run check -> use the result) is exercised the same way in a debug build on
 * a real device. The toggle's visibility is gated separately (debug-only for now).
 *
 * This is an immutable snapshot. Read it fresh where you need the current state
 * ([read]); it is intentionally not a flow - state only changes via the Settings toggle
 * / self-test, and consumers re-read when their screen is shown or a session begins.
 */
class MicCalibration private constructor(
    val isCalibrated: Boolean,
    val isUnsupported: Boolean,
    val enabled: Boolean,
    val latencyMs: Float,
    /**
     * Device-tuned clap/click ratio threshold from the self-test, or null to use the detector's
     * portable default. Set on the capture detector before a mic session so this device separates
     * click from clap where it actually can, rather than at the shipped default.
     */
    val clapBandRatio: Float?,
    /** Device-tuned clap flatness threshold, same contract as [clapBandRatio]. */
    val clapFlatnessMin: Float?,
    /** The output route the passing check was measured on. */
    val calibratedRoute: AudioRoute,
    /** The output route at the moment of [read]. */
    val currentRoute: AudioRoute,
    /** An old pass invited to rerun once (see [SelfTestCalibrationStore.needsRecheck]). */
    val needsRecheck: Boolean = false,
) {
    /** The mic should run now: the user turned it on AND a passing calibration exists. */
    val isActive: Boolean get() = enabled && isCalibrated

    /** A scoring session may use the mic: [isActive] on the route the calibration belongs to. */
    val isUsable: Boolean get() = isActive && currentRoute == calibratedRoute

    companion object {
        fun read(context: Context): MicCalibration {
            val store = SelfTestCalibrationStore(context.applicationContext)
            return MicCalibration(
                isCalibrated = store.isCalibrated,
                isUnsupported = store.lastVerdict == CheckStatus.FAIL,
                enabled = store.micModeEnabled,
                latencyMs = store.latencyMs ?: 0f,
                clapBandRatio = store.clapBandRatio,
                clapFlatnessMin = store.clapFlatnessMin,
                calibratedRoute = store.route,
                currentRoute = AudioRouteMonitor(context).currentRoute(),
                needsRecheck = store.needsRecheck,
            )
        }
    }
}
