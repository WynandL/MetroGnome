package com.example.metrognome.viewmodel

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import com.example.metrognome.audio.rhythm.RhythmDetector
import com.example.metrognome.audio.selftest.MicCalibration
import androidx.lifecycle.viewModelScope
import com.example.metrognome.audio.metronome.MetronomeEngine
import com.example.metrognome.audio.metronome.subdivision.Subdivision
import com.example.metrognome.billing.PREMIUM_SOUND_REGISTRY
import com.example.metrognome.billing.clickSoundFor
import com.example.metrognome.billing.BillingManager
import com.example.metrognome.practice.PracticeSessionManager
import com.example.metrognome.theory.Meter
import com.example.metrognome.theory.MeterTheory
import com.example.metrognome.presets.BpmPreset
import com.example.metrognome.presets.BpmPresetsManager
import com.example.metrognome.ui.components.metro_items.MetroItemTracker
import com.example.metrognome.ui.components.metro_items.METRO_ITEM_REGISTRY
import com.example.metrognome.ui.components.metro_items.MetroItemEntry
import com.example.metrognome.billing.PURCHASABLE_ITEM_REGISTRY
import com.example.metrognome.debug.mic.MicDiagnosticsBuffer
import com.example.metrognome.debug.mic.SessionAudioRecorder
import com.example.metrognome.dev.DevEasterEgg
import com.example.metrognome.whatsnew.AppWhatsNew
import com.example.metrognome.whatsnew.WhatsNewTracker
import kotlinx.coroutines.Job
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import androidx.core.content.edit
import com.example.metrognome.analytics.AnalyticsTracker

/**
 * One metronome beat. [presentedMs] is when its click actually leaves the speaker, on the
 * boot clock the mic stamps onsets on; the event itself arrives ~a buffer earlier, which is
 * right for visuals. Anything timed against the mic uses [presentedMs].
 */
data class BeatEvent(val beat: Int, val presentedMs: Long)
data class PracticeResult(
    val durationMinutes: Int,
    val streak: Int,
    val totalSessions: Int,
    // Average absolute timing deviation (ms) when mic mode ran this session; null when
    // the mic was not used. Drives the graded timing bonus below.
    val micAvgDeviationMs: Float? = null,
    val micHitCount: Int = 0,
    // Graded timing bonus actually credited this session (after the daily cap), and the
    // 0..1 performance share behind it. 0 = hidden.
    val performanceBonus: Int = 0,
    val performanceFraction: Float = 0f,
    // Groove Check grade (0..100, length-independent) and its plain-language read, shown to the
    // player. grooveScore 0 = the mic did not produce a qualifying session (hidden by the overlay).
    val grooveScore: Int = 0,
    val grooveRead: String = "",
)

/** How often timed ad-free (the trial, the daily-Gnotes days) is checked against the clock. */
private const val AD_FREE_TICK_MS = 20_000L

class MetronomeViewModel(app: Application) : AndroidViewModel(app) {

    private val prefs = app.getSharedPreferences("metrognome_prefs", Context.MODE_PRIVATE)

    // Metro's backdrop view (the Night Backdrop item). Loaded here, right after prefs, so the
    // first frame of Home already draws the player's choice; see [setBackdrop].
    init {
        com.example.metrognome.ui.backdrop.BackdropChoice.load(app)
    }
    private val engine = MetronomeEngine()
    val itemTracker = MetroItemTracker(app)
    private val dailyLog    = com.example.metrognome.points.DailyActivityLog(app)
    val billingManager = BillingManager(app)
    private val whatsNewTracker = WhatsNewTracker(app)
    private val presetsManager   = BpmPresetsManager(app)
    private val practiceManager  = PracticeSessionManager(app)
    private val rewardManager    = com.example.metrognome.points.rewards.RewardManager(app, viewModelScope)

    private val usageDayTracker  = com.example.metrognome.points.UsageDayTracker(app)

    /**
     * The ad-free trial (adfree/). Built before [isAdFree] so a cold start mid-trial is
     * ad-free from the first frame, and never flashes a banner ad.
     */
    val adFreeTrial = com.example.metrognome.adfree.AdFreeTrialManager(
        context         = app,
        purchased       = { billingManager.isAdFree.value },
        otherwiseAdFree = { rewardManager.isAdFreeActive.value },
        usageDays       = { usageDayTracker.distinctDaysCount() },
        today           = { com.example.metrognome.practice.PracticeSessionManager.currentEpochDay() },
    )

    /**
     * Ads are off, for any reason: bought, the daily-Gnotes ad-free days, or the trial. Every
     * ad decision reads this. Screens that must say *why* (Settings) read [isAdFreePurchased],
     * [adFreeTrial] and [rewardAdFreeEndsAt] instead: only a purchase is "You're ad-free".
     */
    val isAdFree: StateFlow<Boolean> = combine(
        billingManager.isAdFree, rewardManager.isAdFreeActive, adFreeTrial.active,
    ) { billing, reward, trial -> billing || reward || trial }
        .stateIn(
            viewModelScope, SharingStarted.Eagerly,
            billingManager.isAdFree.value || rewardManager.isAdFreeActive.value || adFreeTrial.active.value,
        )
    val isAdFreePurchased: StateFlow<Boolean> = billingManager.isAdFree
    val rewardAdFreeEndsAt: StateFlow<Long?> = rewardManager.endsAtWallMs
    val rewardGranted: SharedFlow<Long> = rewardManager.rewardGranted

    val rewardedAdManager = com.example.metrognome.ads.RewardedAdManager(app).also { it.preload() }
    private val pointsManager    = com.example.metrognome.points.PointsManager(app, rewardedAdManager)
    private val activityLogger   = com.example.metrognome.usage.ActivitySummaryLogger(app)
    private val _gnoteCount = MutableStateFlow(pointsManager.getSnapshot().total)
    val gnoteCount: StateFlow<Int> = _gnoteCount.asStateFlow()

    /**
     * The in-app poll currently on screen, and whether it has been dealt with. Held here,
     * not in MetronomeScreen's `remember`, so a tab switch mid-show does not lose it: the
     * screen is disposed on leaving the tab, and on return PollManager's daily cooldown
     * would refuse to re-issue the same show. Session-scoped only; never persisted.
     */
    private val _activePoll = MutableStateFlow<com.example.metrognome.poll.PollConfig?>(null)
    val activePoll: StateFlow<com.example.metrognome.poll.PollConfig?> = _activePoll.asStateFlow()
    private val _pollDone = MutableStateFlow(false)
    val pollDone: StateFlow<Boolean> = _pollDone.asStateFlow()
    /** Set by the screen once this show has been counted, so a return to the tab does not count it again. */
    var pollShowLogged: Boolean = false

    fun setActivePoll(poll: com.example.metrognome.poll.PollConfig?) { _activePoll.value = poll }
    fun markPollDone() { _pollDone.value = true }

    private val pollResponded = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * True for the first caller only. Every outcome ("up", "down", "dismissed") must claim
     * this before it is recorded or reported, so one session can write at most one row
     * however the card is tapped (a double tap inside the cross-fade, or the card coming
     * back after an answer and being answered again; both happened in the field data).
     */
    fun claimPollResponse(): Boolean = pollResponded.compareAndSet(false, true)

    val rewardedAdLoaded: StateFlow<Boolean> = rewardedAdManager.adLoaded

    val removeAdsPriceText: StateFlow<String?>           = billingManager.priceText
    val isBillingAvailable: StateFlow<Boolean>           = billingManager.isBillingAvailable
    val isPurchasing: StateFlow<Boolean>                 = billingManager.isPurchasing
    val isBillingConnecting: StateFlow<Boolean>          = billingManager.isConnecting
    val purchaseError: StateFlow<String?>                = billingManager.purchaseError
    fun clearPurchaseError() = billingManager.clearPurchaseError()

    private val _isPracticeActive          = MutableStateFlow(false)
    val isPracticeActive: StateFlow<Boolean>             = _isPracticeActive.asStateFlow()

    private val _practiceSecondsRemaining  = MutableStateFlow(0)
    val practiceSecondsRemaining: StateFlow<Int>         = _practiceSecondsRemaining.asStateFlow()

    private val _practiceGoalSeconds       = MutableStateFlow(0)
    val practiceGoalSeconds: StateFlow<Int>              = _practiceGoalSeconds.asStateFlow()

    private val _pendingPracticeResult     = MutableStateFlow<PracticeResult?>(null)
    val pendingPracticeResult: StateFlow<PracticeResult?> = _pendingPracticeResult.asStateFlow()

    private val _practiceStreak = MutableStateFlow(practiceManager.getCurrentStreak())
    val practiceStreak: StateFlow<Int> = _practiceStreak.asStateFlow()

    private val _bestStreak = MutableStateFlow(practiceManager.getBestStreak())
    val bestStreak: StateFlow<Int> = _bestStreak.asStateFlow()

    private val _practicedEpochDays = MutableStateFlow(practiceManager.getPracticedEpochDays())
    val practicedEpochDays: StateFlow<Set<Long>> = _practicedEpochDays.asStateFlow()


    private var practiceJob: Job? = null

    // ── Practice mic pipeline (only live while a mic-enabled practice session runs) ──
    private var practiceDetector: RhythmDetector? = null
    /** Parent of all per-session practice-mic collectors; cancelled in [stopPracticeMic] so they don't leak. */
    private var practiceMicJob: Job? = null
    private var lastBeatMs = 0L
    private var practiceLatencyMs = 0f
    private val practiceDeviations = mutableListOf<Float>()
    // Raw accepted-onset times and the beats' presented times (both elapsedRealtime) for the
    // post-session SessionAnalyzer.
    private val practiceOnsetTimes = mutableListOf<Long>()
    private val practiceBeatTimes = mutableListOf<Long>()

    // Live room-noise indicator: a passive observer of the detector amplitude. See RoomNoiseIndicator.
    private val roomNoiseMonitor = com.example.metrognome.audio.rhythm.RoomNoiseMonitor()
    val roomNoisy: StateFlow<Boolean> = roomNoiseMonitor.noisy

    /** Dev easter-egg gate — mirrors SpeedTrainerViewModel so Practice feeds the Mic Timing Log. */
    private val isDevMode get() = DevEasterEgg.isDevModeActive(getApplication())

    // While a mic-measured session (Practice / Speed Trainer) is live, the engine plays the
    // classic click regardless of the user's chosen sound, so the spectral clap detector gets
    // the click profile it is tuned for. The saved sound (_soundType) is never mutated and is
    // restored when the session ends. A pause inside a session (the Home play key) keeps it:
    // the session is still on, and resuming used to come back on the saved voice. See
    // setMicSoundOverride / effectiveSoundType / micSessionLive.
    private var forceClassicForMic = false
        set(value) {
            field = value
            _soundPreviewBlocked.value = value
            _classicForSession.value = value
            pushSubdivision()
        }

    /** True while a Practice or Speed Trainer session holds the Classic click for Groove Check.
     *  Drives the Home sound pill ("Classic") and its one-time hint. */
    private val _classicForSession = MutableStateFlow(false)
    val classicForSession: StateFlow<Boolean> = _classicForSession.asStateFlow()

    // The Speed Trainer's session state lives in SpeedTrainerViewModel; the screen pushes it here
    // (setTrainerSessionActive) so a pause and resume inside a trainer session keeps Classic.
    private var trainerSessionActive = false

    /** A mic-scorable session is open, playing or paused. */
    private fun micSessionLive(): Boolean = _isPracticeActive.value || trainerSessionActive

    /** Re-derive the Classic override from whether a session is open (and Groove Check usable). */
    private fun refreshMicSoundOverride() = setMicSoundOverride(micSessionLive())

    /** Called by the screen as the Speed Trainer's session opens (Countdown/Running) and closes. */
    fun setTrainerSessionActive(active: Boolean) {
        if (trainerSessionActive == active) return
        trainerSessionActive = active
        refreshMicSoundOverride()
    }

    // A preview borrows the live beat while the metronome plays (MetronomeEngine.playPreview),
    // so during a mic-scored session it would hand the clap detector a voice it is not tuned
    // for, scored on the beat. The paywall's Preview button waits until the session ends.
    private val _soundPreviewBlocked = MutableStateFlow(false)
    val soundPreviewBlocked: StateFlow<Boolean> = _soundPreviewBlocked.asStateFlow()

    private val _presets = MutableStateFlow(presetsManager.loadPresets())
    val presets: StateFlow<List<BpmPreset>> = _presets.asStateFlow()

    private val _presetLongPressHintSeen = MutableStateFlow(prefs.getBoolean("preset_long_press_hint_seen", false))
    val presetLongPressHintSeen: StateFlow<Boolean> = _presetLongPressHintSeen.asStateFlow()

    // Sounds
    val purchasedSoundIds: StateFlow<Set<String>>        = billingManager.purchasedSoundIds
    val soundPrices: StateFlow<Map<String, String?>>     = billingManager.soundPrices
    val availableSoundProductIds: StateFlow<Set<String>> = billingManager.availableSoundProductIds

    // Items
    val purchasedItemProductIds: StateFlow<Set<String>>  = billingManager.purchasedItemProductIds
    val itemPrices: StateFlow<Map<String, String?>>      = billingManager.itemPrices
    val availableItemProductIds: StateFlow<Set<String>>  = billingManager.availableItemProductIds

    fun purchaseRemoveAds(activity: Activity) = billingManager.launchPurchaseFlow(activity)
    fun purchaseSound(activity: Activity, productId: String) =
        billingManager.launchSoundPurchaseFlow(activity, productId)

    // A click voice being bought to be used: selected the moment its purchase lands, from
    // whichever screen bought it. This used to be a LaunchedEffect in SettingsScreen, which
    // would not have followed a second selling surface.
    private var soundAwaitingPurchase: Int? = null

    /** Buy the paid click voice [soundTypeIndex] and switch to it once it is owned. */
    fun buySound(activity: Activity, soundTypeIndex: Int) {
        val productId = clickSoundFor(soundTypeIndex).productId ?: return setSoundType(soundTypeIndex, "stage")
        soundAwaitingPurchase = soundTypeIndex
        billingManager.launchSoundPurchaseFlow(activity, productId)
    }

    private fun selectSoundIfJustBought(owned: Set<String>) {
        val waiting = soundAwaitingPurchase ?: return
        if (clickSoundFor(waiting).productId in owned) {
            soundAwaitingPurchase = null
            setSoundType(waiting, "purchase")
        }
    }
    fun purchaseItem(activity: Activity, productId: String) =
        billingManager.launchItemPurchaseFlow(activity, productId)
    fun restorePurchases() = billingManager.restorePurchases()
    fun reconcilePurchases() { viewModelScope.launch { billingManager.reconcileInBackground() } }
    /**
     * Brings every timed ad-free state up to the clock: the daily-Gnotes days, then the trial
     * (which reads the days, so it goes second). Run every 20 s by [init] and on every
     * return to the foreground by MainActivity.
     */
    fun refreshAdFree() {
        rewardManager.refresh()
        adFreeTrial.tick()
    }

    private val _pollOnScreen = MutableStateFlow(false)
    /**
     * The Home poll card is on screen. The ad-free trial's cards wait for it rather than
     * cover it: both want the same calm moment, and a covered poll would be spent unseen.
     */
    val pollOnScreen: StateFlow<Boolean> = _pollOnScreen.asStateFlow()
    fun setPollOnScreen(onScreen: Boolean) { _pollOnScreen.value = onScreen }

    /** Remove Ads tapped on a trial surface: tagged, then the normal Play purchase. */
    fun purchaseRemoveAdsFromTrial(activity: Activity, source: String) {
        AnalyticsTracker.logAdFreeTrialBuy(source)
        purchaseRemoveAds(activity)
    }
    fun recordUsageDay() {
        usageDayTracker.recordDay()
        _gnoteCount.value = pointsManager.getSnapshot().total
        activityLogger.log()
    }
    fun debugResetReview() = com.example.metrognome.review.AppReviewManager(getApplication()).debugReset()
    fun debugClearAdFree() = billingManager.debugClearAdFree()
    fun debugClearPresets() {
        presetsManager.debugClear()
        _presets.value = emptyList()
    }
    fun debugClearSoundPurchases() {
        billingManager.debugClearSoundPurchases()
        val premiumIndexes = PREMIUM_SOUND_REGISTRY.map { it.soundTypeIndex }.toSet()
        if (_soundType.value in premiumIndexes) setSoundType(0, "dev")
    }
    fun debugClearItemPurchases() {
        billingManager.debugClearItemPurchases()
        itemTracker.debugClearItemPurchases()
        _activeItemIds.value = itemTracker.unlockedIds(METRO_ITEM_REGISTRY)
    }

    /** True while a sound preview is audible; the paywall's Preview button follows it. */
    val soundPreviewing: StateFlow<Boolean> get() = engine.previewing

    fun previewSound(soundTypeIndex: Int) {
        if (forceClassicForMic) return
        engine.playPreview(soundTypeIndex)
    }

    /** Ends a preview early (the paywall closed), handing the beat back to the chosen sound. */
    fun stopSoundPreview() = engine.stopPreview()

    fun savePreset(name: String, bpm: Int): Boolean {
        val saved = presetsManager.savePreset(name, bpm)
        if (saved) {
            _presets.value = presetsManager.loadPresets()
            AnalyticsTracker.logPresetSaved(bpm)
        }
        return saved
    }

    fun selectPreset(preset: BpmPreset) {
        setBpm(preset.bpm)
        AnalyticsTracker.logPresetLoaded(preset.bpm)
    }

    fun deletePreset(index: Int) {
        presetsManager.deletePreset(index)
        _presets.value = presetsManager.loadPresets()
    }

    fun markPresetLongPressHintSeen() {
        if (_presetLongPressHintSeen.value) return
        _presetLongPressHintSeen.value = true
        prefs.edit { putBoolean("preset_long_press_hint_seen", true) }
    }

    fun startPractice(minutes: Int) {
        if (!_isPlaying.value) {
            if (!requestAudioFocus()) return
            // Force the classic click before syncing so the engine starts on it (no-op if mic off).
            setMicSoundOverride(true)
            syncEngineSettings()
            engine.start()
            sessionStartMs = System.currentTimeMillis()
            _isPlaying.value = true
            AnalyticsTracker.logMetronomeStarted(
                _bpm.value, clickSoundFor(_soundType.value).slug, _timeSig.value,
                _subdivision.value.slug, soundingSubdivision(),
            )
            startPlayTimer()
        } else {
            // Metronome already running — swap the live click to classic for the mic session.
            setMicSoundOverride(true)
        }
        _practiceGoalSeconds.value = minutes * 60
        _practiceSecondsRemaining.value = minutes * 60
        _isPracticeActive.value = true
        AnalyticsTracker.logPracticeStarted(minutes)
        startPracticeTimer()
        startPracticeMic()
    }

    fun cancelPractice() {
        if (_isPracticeActive.value) {
            val elapsed = _practiceGoalSeconds.value - _practiceSecondsRemaining.value
            AnalyticsTracker.logPracticeCancelled(elapsed, _practiceGoalSeconds.value)
        }
        practiceJob?.cancel()
        practiceJob = null
        stopPracticeMic()
        _isPracticeActive.value = false
        _practiceSecondsRemaining.value = 0
        refreshMicSoundOverride()
    }

    // ── Practice mic helpers ────────────────────────────────────────────────────

    /** Start mic listening for this practice session, if mic mode is active and permitted. */
    @Suppress("MissingPermission")
    private fun startPracticeMic() {
        val micCal = MicCalibration.read(getApplication())
        practiceDeviations.clear()
        practiceOnsetTimes.clear()
        practiceBeatTimes.clear()
        practiceLatencyMs = 0f
        roomNoiseMonitor.reset()
        if (!(micCal.isUsable && hasMicPermission())) return

        practiceLatencyMs = micCal.latencyMs
        // Spectral mode: the detector rejects the metronome click by its signature, so a hit
        // landing on the beat still counts (the old time-suppression window dropped those).
        val det = RhythmDetector()
        det.clapBandRatio = micCal.clapBandRatio?.toDouble()
        det.clapFlatnessMin = micCal.clapFlatnessMin?.toDouble()
        practiceMicJob?.cancel()
        practiceDetector = det
        det.start()
        if (isDevMode) {
            MicDiagnosticsBuffer.startSession("Practice", det.echoCancellationActive)
            det.debugOnClickRejected = { onset, onsetMs ->
                MicDiagnosticsBuffer.logClickRejected(onsetMs, onset.lowRms, onset.highRms, onset.peakRatio, onset.flatness)
            }
            SessionAudioRecorder.begin(getApplication())
            det.debugOnPcm = { buf, n, sr -> SessionAudioRecorder.append(buf, n, sr) }
        }
        // All per-session collectors are children of practiceMicJob so stopPracticeMic cancels them
        // together (collecting flows that never close, they would otherwise leak the detector each session).
        practiceMicJob = viewModelScope.launch {
            launch { det.detections.collect { onsetMs -> onPracticeOnset(onsetMs) } }
            // Feed the live room-noise monitor (production) and, in dev, the diagnostics buffer.
            launch { det.amplitude.collect { roomNoiseMonitor.update(it) } }
            if (isDevMode) {
                launch { det.amplitude.collect { MicDiagnosticsBuffer.updateAmplitude(it) } }
            }
        }
    }

    /** Collect one corrected timing deviation against the most recent beat. */
    private fun onPracticeOnset(onsetMs: Long) {
        // Fold onto the nearest beat (not just the previous one): an early clap reads as early,
        // not as a near-full-interval-late hit. See GrooveScorer.nearestBeatDeviation.
        val intervalMs = 60_000f / _bpm.value.coerceAtLeast(1)
        // Latency is removed before the fold (see GrooveScorer.correctedBeatDeviation).
        val calibrated = com.example.metrognome.groove.GrooveScorer
            .correctedBeatDeviation(onsetMs, lastBeatMs, practiceLatencyMs, intervalMs)
        val raw = calibrated + practiceLatencyMs      // diagnostics: relative to the beat callback
        if (kotlin.math.abs(calibrated) > 500f) {     // outside a generous window — not a beat hit
            if (isDevMode) MicDiagnosticsBuffer.logOnsetRejected(onsetMs, raw)
            return
        }
        if (isDevMode) MicDiagnosticsBuffer.logOnsetAccepted(onsetMs, raw, calibrated)
        // A very accurate clap fires a celebratory firework (visual only).
        if (kotlin.math.abs(calibrated) <= com.example.metrognome.groove.GrooveScorer.GREAT_HIT_MS) {
            _greatHit.tryEmit(Unit)
        }
        practiceDeviations.add(calibrated)
        practiceOnsetTimes.add(onsetMs)
    }

    private fun stopPracticeMic() {
        practiceMicJob?.cancel()
        practiceMicJob = null
        if (isDevMode && practiceDetector != null) {
            MicDiagnosticsBuffer.endSession()
            SessionAudioRecorder.finish(getApplication())
        }
        practiceDetector?.stop()
        practiceDetector = null
    }

    private fun hasMicPermission() =
        ContextCompat.checkSelfPermission(getApplication(), Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED

    fun dismissPracticeResult() {
        _pendingPracticeResult.value = null
    }

    // Dev-only: while true, checkForNewUnlocks leaves the streak flows alone. It re-reads
    // them from the store on every screen entry, which silently wiped an in-memory
    // simulation on the first navigation to the Gnome tab. Cleared whenever real streak
    // data is written (a completed practice session, or either dev reset).
    private var streakSimActive = false

    // In-memory only — SharedPrefs untouched, real data survives app restart.
    fun debugSimulateStreak(days: Int) {
        streakSimActive = true
        _practiceStreak.value = days
        _bestStreak.value = maxOf(_bestStreak.value, days)
        val today = PracticeSessionManager.currentEpochDay()
        _practicedEpochDays.value = (0 until days).map { today - it }.toSet()
    }

    fun debugClearStreakSim() {
        streakSimActive = false
        _practiceStreak.value = practiceManager.getCurrentStreak()
        _bestStreak.value = practiceManager.getBestStreak()
        _practicedEpochDays.value = practiceManager.getPracticedEpochDays()
    }

    fun debugClearPracticeMode() {
        streakSimActive = false
        practiceManager.debugClear()
        cancelPractice()
        _practiceStreak.value = 0
        _bestStreak.value = 0
        _practicedEpochDays.value = emptySet()
    }

    private fun startPracticeTimer() {
        practiceJob?.cancel()
        practiceJob = viewModelScope.launch {
            while (_practiceSecondsRemaining.value > 0 && _isPracticeActive.value) {
                delay(1.seconds)
                if (_isPlaying.value && _isPracticeActive.value) {
                    _practiceSecondsRemaining.value -= 1
                }
            }
            if (_isPracticeActive.value && _practiceSecondsRemaining.value == 0) {
                completePractice()
            }
        }
    }

    private fun completePractice() {
        val goalMinutes = _practiceGoalSeconds.value / 60

        // Snapshot baseline BEFORE writing so day-rollover resets correctly.
        val activityBefore = dailyLog.todayActivity(itemTracker)

        val newStreak     = practiceManager.recordSession()
        val totalSessions = practiceManager.getTotalSessions()
        itemTracker.addPracticeMinutes(goalMinutes)

        val activityAfter = dailyLog.todayActivity(itemTracker)

        // Points banner: time-based, delta between before/after capped at daily limit.
        run {
            val limitMins  = com.example.metrognome.points.PointsLimits.PRACTICE_MINUTES_PER_DAY
            val rate       = com.example.metrognome.points.PointsConfig.PER_PRACTICE_MINUTE
            val prevBeats  = (activityBefore.practiceMinutesToday * rate).coerceAtMost(limitMins * rate)
            val todayBeats = (activityAfter.practiceMinutesToday  * rate).coerceAtMost(limitMins * rate)
            val earnedNow  = (todayBeats - prevBeats).coerceAtLeast(0)
            val cappedMins = activityAfter.practiceMinutesToday.coerceAtMost(limitMins)
            com.example.metrognome.points.PointsBannerQueue.post(
                com.example.metrognome.points.PointsBannerData(
                    pointsEarned     = earnedNow,
                    activityLabel    = "Practice",
                    todayCount       = cappedMins,
                    dailyLimit       = limitMins,
                    limitJustReached = cappedMins == limitMins,
                )
            )
        }

        // Snapshot mic timing (if it ran) before tearing the detector down.
        val micHits = practiceOnsetTimes.size
        val micAvgDeviation = practiceDeviations
            .map { kotlin.math.abs(it) }
            .takeIf { it.isNotEmpty() }
            ?.average()?.toFloat()
        // Adaptive Groove Check grade from the COMPLETE session via SessionAnalyzer (post-session
        // rhythm statistics: estimates the player's own pulse, rejects ambient outliers, grades
        // self-consistency - so steady-but-off-the-click still scores). Adapted into the shared
        // GrooveScorer.Result so the bonus + result UI are unchanged.
        val correctedOnsets = practiceOnsetTimes.map { it - practiceLatencyMs.toLong() }
        val analysis = com.example.metrognome.groove.SessionAnalyzer
            .analyze(correctedOnsets, practiceBeatTimes.toList())
        // Field check of beat timing per phone model (practice_completed.clap_offset_ms); only a
        // confident rhythm, so stray room noise never reads as an offset.
        val clapOffsetMs = if (analysis.confident) {
            com.example.metrognome.groove.SessionAnalyzer
                .medianGridOffsetMs(correctedOnsets, practiceBeatTimes.toList())?.roundToInt()
        } else null
        val realGroove = com.example.metrognome.groove.GrooveScorer.Result(
            grooveScore = analysis.grooveScore,
            fraction = analysis.fraction,
            biasMs = analysis.gridBiasMs,
            jitterMs = analysis.selfConsistencyMs,
            hitCount = analysis.validInputs,
            qualified = analysis.confident,
            read = analysis.read,
        )
        if (isDevMode) MicDiagnosticsBuffer.setLastAnalysis(analysis)
        stopPracticeMic()

        // Dev "simulate timing": with no real hits on a device/emulator that has no usable mic,
        // synthesize a plausible grade so the bonus + result UI can still be exercised. Only the
        // PERFORMANCE is synthesized; the session length stays real (max = session minutes).
        val simulate = isDevMode &&
            com.example.metrognome.audio.selftest.SelfTestCalibrationStore(getApplication()).devSimulateTiming &&
            micHits < com.example.metrognome.groove.GrooveScorer.MIN_HITS
        val groove = if (simulate) {
            val f = (40..90).random() / 100f
            realGroove.copy(
                grooveScore = (f * 100).roundToInt(),
                fraction = f,
                hitCount = 12,
                qualified = true,
                read = "Simulated timing",
            )
        } else realGroove

        val rawBonus = com.example.metrognome.groove.GrooveScorer.bonusGnotes(groove.fraction, groove.hitCount, goalMinutes)
        var perfBonusEarned = 0
        if (rawBonus > 0) {
            val limit  = com.example.metrognome.points.PointsLimits.PERFORMANCE_BONUS_PER_DAY
            val before = dailyLog.todayActivity(itemTracker).performanceBonusToday.coerceAtMost(limit)
            itemTracker.addPerformanceBonus(rawBonus)
            val after  = dailyLog.todayActivity(itemTracker).performanceBonusToday.coerceAtMost(limit)
            perfBonusEarned = (after - before).coerceAtLeast(0)
            if (perfBonusEarned > 0) {
                AnalyticsTracker.logTimingBonusEarned(
                    source = "practice",
                    bonus = perfBonusEarned,
                    fraction = groove.fraction,
                    hitCount = groove.hitCount,
                )
                com.example.metrognome.points.PointsBannerQueue.post(
                    com.example.metrognome.points.PointsBannerData(
                        pointsEarned     = perfBonusEarned,
                        activityLabel    = "Timing Bonus",
                        todayCount       = after,
                        dailyLimit       = limit,
                        limitJustReached = after == limit && before < limit,
                    )
                )
            }
        }


        _isPracticeActive.value = false
        streakSimActive = false   // a real session's data always wins over a dev simulation
        _practiceStreak.value = newStreak
        _bestStreak.value = practiceManager.getBestStreak()
        _practicedEpochDays.value = practiceManager.getPracticedEpochDays()
        AnalyticsTracker.logPracticeCompleted(
            goalMinutes, newStreak, totalSessions,
            clapOffsetMs = clapOffsetMs, clapCount = analysis.validInputs,
        )
        _pendingPracticeResult.value = PracticeResult(
            durationMinutes = goalMinutes,
            streak = newStreak,
            totalSessions = totalSessions,
            micAvgDeviationMs = micAvgDeviation,
            micHitCount = micHits,
            performanceBonus = perfBonusEarned,
            performanceFraction = groove.fraction,
            grooveScore = if (groove.qualified) groove.grooveScore else 0,
            grooveRead = groove.read,
        )
        checkForNewUnlocks()
    }

    private val _activeItemIds = MutableStateFlow(itemTracker.unlockedIds(METRO_ITEM_REGISTRY))
    val activeItemIds: StateFlow<Set<String>> = _activeItemIds.asStateFlow()

    private val _unlockQueue = MutableStateFlow<List<MetroItemEntry>>(emptyList())
    val unlockQueue: StateFlow<List<MetroItemEntry>> = _unlockQueue.asStateFlow()

    private val _pendingWhatsNew = MutableStateFlow(whatsNewTracker.pendingKey(AppWhatsNew.ALL))
    val pendingWhatsNew: StateFlow<String?> = _pendingWhatsNew.asStateFlow()

    private val _cheatModeEnabled = MutableStateFlow(itemTracker.isCheatModeEnabled())
    val cheatModeEnabled: StateFlow<Boolean> = _cheatModeEnabled.asStateFlow()

    fun toggleCheatMode() {
        itemTracker.toggleCheatMode()
        _cheatModeEnabled.value = itemTracker.isCheatModeEnabled()
        _activeItemIds.value = itemTracker.unlockedIds(METRO_ITEM_REGISTRY)
    }

    private var playTimerJob: Job? = null

    private val audioManager = app.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    // ── Audio Focus ────────────────────────────────────────────────────────────

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> stopInternal()
        }
    }

    private val focusRequest: AudioFocusRequest? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusChangeListener)
                .build()
        } else null

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioManager.requestAudioFocus(focusRequest!!) ==
                    AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioManager.abandonAudioFocusRequest(focusRequest!!)
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusChangeListener)
        }
    }

    // ── Observable state ───────────────────────────────────────────────────────

    private val _bpm = MutableStateFlow(prefs.getInt("bpm", 120))
    private val _isPlaying = MutableStateFlow(false)
    private val _currentBeat = MutableStateFlow(0)
    private val _timeSig = MutableStateFlow(prefs.getInt("time_sig", 4))
    private val _timeSigDenom = MutableStateFlow(prefs.getInt("time_sig_denom", 4))
    private val _accentBeats = MutableStateFlow(loadAccentBeats())
    private val _soundType = MutableStateFlow(prefs.getInt("sound_type", 0))
    private val _volume = MutableStateFlow(prefs.getFloat("volume", 0.85f))
    private val _flashOnBeat = MutableStateFlow(prefs.getBoolean("flash", true))
    private val _isMuted = MutableStateFlow(prefs.getBoolean("muted", false))
    private val _keepScreenOn = MutableStateFlow(prefs.getBoolean("keep_screen_on", false))

    val bpm: StateFlow<Int> = _bpm.asStateFlow()
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()
    val currentBeat: StateFlow<Int> = _currentBeat.asStateFlow()
    val timeSig: StateFlow<Int> = _timeSig.asStateFlow()
    val timeSigDenom: StateFlow<Int> = _timeSigDenom.asStateFlow()
    val accentBeats: StateFlow<Set<Int>> = _accentBeats.asStateFlow()
    val soundType: StateFlow<Int> = _soundType.asStateFlow()
    val volume: StateFlow<Float> = _volume.asStateFlow()
    val flashOnBeat: StateFlow<Boolean> = _flashOnBeat.asStateFlow()
    val isMuted: StateFlow<Boolean> = _isMuted.asStateFlow()
    val keepScreenOn: StateFlow<Boolean> = _keepScreenOn.asStateFlow()

    // ── Subdivision ────────────────────────────────────────────────────────────
    // The setting is the player's and is never changed by a hold. Two things hold it (the
    // beat plays alone): a Groove Check session (the clap detector is tuned to the plain
    // click; forceClassicForMic), and a tempo above the voice's limit, which the engine
    // checks itself every beat (MetronomeEngine.soundingClicks). The status repeats the
    // engine's rule so Home and the meter stage can say why it is quiet.

    private val _subdivision = MutableStateFlow(Subdivision.fromClicks(prefs.getInt("subdivision", 1)))
    val subdivision: StateFlow<Subdivision> = _subdivision.asStateFlow()

    val subdivisionStatus: StateFlow<SubdivisionStatus> =
        combine(_subdivision, _bpm, _soundType, _classicForSession) { sub, bpm, sound, classic ->
            subdivisionStatusFor(sub, bpm, if (classic) 0 else sound, classic)
        }.stateIn(viewModelScope, SharingStarted.Eagerly,
            subdivisionStatusFor(_subdivision.value, _bpm.value, _soundType.value, false))

    private fun subdivisionStatusFor(sub: Subdivision, bpm: Int, voice: Int, session: Boolean): SubdivisionStatus {
        val max = engine.subdivisionMaxBpm(voice, sub.clicks)
        val hold = when {
            sub == Subdivision.OFF -> SubdivisionHold.NONE
            session -> SubdivisionHold.SESSION
            bpm > max -> SubdivisionHold.TEMPO
            else -> SubdivisionHold.NONE
        }
        return SubdivisionStatus(sub, hold, max, voice)
    }

    init {
        // subdivision_capped: once each time a playing metronome's subdivision falls silent
        // because the tempo passed the voice's limit (tells us whether the limits bite).
        viewModelScope.launch {
            combine(subdivisionStatus, _isPlaying) { st, playing -> if (playing && st.hold == SubdivisionHold.TEMPO) st else null }
                .distinctUntilChanged { a, b -> (a == null) == (b == null) }
                .collect { st ->
                    if (st != null) AnalyticsTracker.logSubdivisionCapped(
                        st.chosen.slug, _bpm.value, clickSoundFor(effectiveSoundType()).slug, st.maxBpm,
                    )
                }
        }
    }

    /** What [sub] would do right now: Home's toast says it at the tap, before the flow catches up. */
    fun subdivisionStatusIf(sub: Subdivision): SubdivisionStatus =
        subdivisionStatusFor(sub, _bpm.value, effectiveSoundType(), forceClassicForMic)

    /** [source]: "home" (the key on Home) or "stage" (the meter stage). */
    fun setSubdivision(next: Subdivision, source: String) {
        val previous = _subdivision.value
        if (next == previous) return
        _subdivision.value = next
        pushSubdivision()
        prefs.edit { putInt("subdivision", next.clicks) }
        AnalyticsTracker.logSubdivisionChanged(
            next.slug, previous.slug, source, _bpm.value, clickSoundFor(_soundType.value).slug, _isPlaying.value,
        )
    }

    /** The engine gets the setting, or none while a Groove Check session holds the click. */
    private fun pushSubdivision() {
        engine.subdivision = if (forceClassicForMic) 1 else _subdivision.value.clicks
    }

    /** What the started metronome sounds per beat, for metronome_started. */
    private fun soundingSubdivision(): Int =
        engine.soundingClicks(effectiveSoundType(), _bpm.value, engine.subdivision)

    private val _beatEvents = MutableSharedFlow<BeatEvent>(extraBufferCapacity = 4)
    val beatEvents: SharedFlow<BeatEvent> = _beatEvents.asSharedFlow()

    // Emitted when a practice clap lands very close to the beat - drives the celebratory firework
    // in the Gnome canvas. Purely visual; no effect on scoring. See FireworkEffect.kt.
    private val _greatHit = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
    val greatHit: SharedFlow<Unit> = _greatHit.asSharedFlow()

    private val tapTimes = ArrayDeque<Long>(8)

    init {
        // Timed ad-free is checked against the clock, not on events: every 20 s while the
        // process lives (the check reads stored times, so a missed tick in deep sleep loses
        // nothing) and whenever Remove Ads ownership changes, which ends a running trial.
        viewModelScope.launch {
            while (true) {
                refreshAdFree()
                kotlinx.coroutines.delay(AD_FREE_TICK_MS)
            }
        }
        viewModelScope.launch {
            billingManager.isAdFree.collect { adFreeTrial.tick() }
        }

        val savedType = _soundType.value
        val requiredProduct = PREMIUM_SOUND_REGISTRY.find { it.soundTypeIndex == savedType }?.productId
        if (requiredProduct != null && requiredProduct !in billingManager.purchasedSoundIds.value) {
            _soundType.value = 0
            prefs.edit { putInt("sound_type", 0) }
        }

        // Ownership follows Play: select a voice the moment its purchase lands, and drop a
        // paid voice that is no longer owned (a refund, seen by reconcile) back to Classic
        // straight away rather than at the next launch, which was the only check before.
        viewModelScope.launch {
            billingManager.purchasedSoundIds.collect { owned ->
                selectSoundIfJustBought(owned)
                val required = clickSoundFor(_soundType.value).productId
                if (required != null && required !in owned) setSoundType(0, "ownership")
            }
        }

        viewModelScope.launch {
            com.example.metrognome.points.PointsBannerQueue.events.collect { _ ->
                _gnoteCount.value = pointsManager.getSnapshot().total
            }
        }

        // Continuous earners credit the tracker without a banner (see postSilentEarn).
        // Without this the pill keeps showing a total that stopped being true minutes ago.
        viewModelScope.launch {
            com.example.metrognome.points.PointsBannerQueue.silentEarn.collect { _ ->
                _gnoteCount.value = pointsManager.getSnapshot().total
            }
        }

        viewModelScope.launch {
            billingManager.purchasedItemProductIds.collect { purchasedProductIds ->
                PURCHASABLE_ITEM_REGISTRY.forEach { def ->
                    if (def.productId in purchasedProductIds) {
                        itemTracker.forceUnlock(def.itemId)
                    }
                }
                _activeItemIds.value = itemTracker.unlockedIds(METRO_ITEM_REGISTRY)
                checkForNewUnlocks()
            }
        }

        engine.onBeatTimed = { beat, presentedMs ->
            // Stamp the beat for practice-mic deviation math at the moment its click is
            // presented, not at this callback (~a buffer earlier; it read on-time claps ~190 ms
            // late on a real phone). The detector rejects the click spectrally, so no
            // time-suppression window is needed any more.
            lastBeatMs = presentedMs
            if (practiceDetector != null) practiceBeatTimes.add(lastBeatMs)
            if (isDevMode && practiceDetector != null) {
                MicDiagnosticsBuffer.logBeat(
                    beat = beat,
                    suppressUntilMs = 0L,   // spectral mode has no suppression window
                    estimatedPlayMs = lastBeatMs + practiceLatencyMs.toLong(),
                )
            }
            viewModelScope.launch {
                _currentBeat.value = beat
                _beatEvents.emit(BeatEvent(beat, presentedMs))
            }
        }
        syncEngineSettings()
        checkForNewUnlocks()
    }

    fun markWhatsNewShown(versionKey: String) {
        whatsNewTracker.markShown(versionKey)
        _pendingWhatsNew.value = whatsNewTracker.pendingKey(AppWhatsNew.ALL)
    }

    fun debugResetWhatsNew() {
        whatsNewTracker.resetShown(AppWhatsNew.ALL.last())
        _pendingWhatsNew.value = whatsNewTracker.pendingKey(AppWhatsNew.ALL)
    }

    fun resetAllProgress() {
        itemTracker.resetAllProgress()
        _activeItemIds.value = itemTracker.unlockedIds(METRO_ITEM_REGISTRY)
        _unlockQueue.value = emptyList()
    }

    fun previewUnlockCelebration(index: Int) {
        if (METRO_ITEM_REGISTRY.isEmpty()) return
        val entry = METRO_ITEM_REGISTRY[index.coerceIn(0, METRO_ITEM_REGISTRY.lastIndex)]
        if (entry !in _unlockQueue.value) {
            _unlockQueue.value += entry
        }
    }

    fun checkForNewUnlocks() {
        if (!streakSimActive) {
            _practiceStreak.value = practiceManager.getCurrentStreak()
            _bestStreak.value = practiceManager.getBestStreak()
            _practicedEpochDays.value = practiceManager.getPracticedEpochDays()
        }
        _activeItemIds.value = itemTracker.unlockedIds(METRO_ITEM_REGISTRY)
        val celebrated = itemTracker.celebratedIds()
        _unlockQueue.value = _unlockQueue.value.filter { it.item.id in _activeItemIds.value && it.item.id !in celebrated }
        val newEntries = METRO_ITEM_REGISTRY.filter { it.item.id in _activeItemIds.value && it.item.id !in celebrated }
        if (newEntries.isEmpty()) return
        val existing = _unlockQueue.value.map { it.item.id }.toSet()
        val toAdd = newEntries.filter { it.item.id !in existing }
        if (toAdd.isNotEmpty()) {
            _unlockQueue.value += toAdd
            AnalyticsTracker.logItemsUnlocked(itemTracker, toAdd)
        }
    }

    fun markCelebrated(id: String) {
        itemTracker.markCelebrated(id)
        _unlockQueue.value = _unlockQueue.value.filter { it.item.id != id }
    }

    // ── Public actions ─────────────────────────────────────────────────────────

    /** Wall-clock ms when the current/last play session started. */
    private var sessionStartMs: Long = 0L

    /** Duration (seconds) of the most recently completed play session.
     *  Updated on every stop so callers can read it immediately after stopping. */
    var lastSessionDurationSeconds: Int = 0
        private set

    fun togglePlay() {
        if (_isPlaying.value) {
            stopPlayback()
        } else {
            if (!requestAudioFocus()) return
            // Resuming a paused Practice or Speed Trainer session: back on Classic, not the saved
            // voice. A plain start (no session open) lifts nothing, since nothing is forced.
            refreshMicSoundOverride()
            syncEngineSettings()
            engine.start()
            sessionStartMs = System.currentTimeMillis()
            _isPlaying.value = true
            AnalyticsTracker.logMetronomeStarted(
                _bpm.value, clickSoundFor(_soundType.value).slug, _timeSig.value,
                _subdivision.value.slug, soundingSubdivision(),
            )
            startPlayTimer()
        }
    }

    fun stopPlayback() {
        if (_isPlaying.value) {
            stopInternal()
            abandonAudioFocus()
        }
    }

    private fun stopInternal() {
        lastSessionDurationSeconds = ((System.currentTimeMillis() - sessionStartMs) / 1000L)
            .toInt().coerceAtLeast(0)
        stopPlayTimer()
        engine.stop()
        // Every stop path (practice/trainer complete or cancel, manual stop) funnels through
        // here. A pause inside an open session is also a stop, and must NOT lift the override,
        // or the resume plays the saved voice to a clap detector tuned for Classic. The
        // session's own end (cancelPractice, setTrainerSessionActive(false)) lifts it then.
        if (!micSessionLive()) forceClassicForMic = false
        _isPlaying.value = false
        AnalyticsTracker.logMetronomeStopped()
        _currentBeat.value = 0
        // The first stop unlocks the Night Backdrop (the first unlock, so a new player earns
        // something in the first minute); the popup shows straight away.
        itemTracker.recordMetronomeStop()
        checkForNewUnlocks()
    }

    private fun startPlayTimer() {
        playTimerJob?.cancel()
        playTimerJob = viewModelScope.launch {
            while (true) {
                delay(10.seconds)
                // Credited unconditionally while the metronome plays - including during Practice and
                // Speed Trainer sessions. See MetroItemTracker.addMetronomeSeconds for why structured
                // sessions intentionally also accrue metronome time.
                itemTracker.addMetronomeSeconds(10)
                _activeItemIds.value = itemTracker.unlockedIds(METRO_ITEM_REGISTRY)
                checkForNewUnlocks()
                // Metronome-time Gnotes accrue silently in prefs above with no banner event to
                // announce them (unlike Practice/Rhythm/Tuner completions), so this loop is the
                // only place a free-run session's total ever changes - without this, gnoteCount
                // stays stale until the next PointsBannerQueue event or app resume.
                _gnoteCount.value = pointsManager.getSnapshot().total
            }
        }
    }

    private fun stopPlayTimer() {
        playTimerJob?.cancel()
        playTimerJob = null
    }

    fun setBpm(newBpm: Int) {
        val clamped = newBpm.coerceIn(20, 300)
        _bpm.value = clamped
        engine.bpm = clamped
        prefs.edit { putInt("bpm", clamped) }
    }

    fun tapTempo() {
        val now = System.currentTimeMillis()
        if (tapTimes.isNotEmpty() && now - tapTimes.last() > 2500) tapTimes.clear()

        tapTimes.addLast(now)
        if (tapTimes.size > 6) tapTimes.removeFirst()

        if (tapTimes.size >= 2) {
            val intervals = (1 until tapTimes.size).map { tapTimes[it] - tapTimes[it - 1] }
            val avgInterval = intervals.average()
            val tappedBpm = (60000.0 / avgInterval).toInt().coerceIn(20, 300)
            setBpm(tappedBpm)
        }
    }

    /**
     * Set the time signature. The bar length (top) drives the engine's pulse count, and the
     * accents are reset to the meter's natural grouping (see [MeterTheory.defaultAccents]).
     * The user can then fine-tune individual accents with [toggleAccent].
     */
    fun setMeter(top: Int, bottom: Int) {
        val accents = MeterTheory.defaultAccents(Meter(top, bottom))
        _timeSig.value = top
        _timeSigDenom.value = bottom
        _accentBeats.value = accents
        engine.timeSignature = top
        engine.accentBeats = accents
        prefs.edit {
            putInt("time_sig", top)
            putInt("time_sig_denom", bottom)
            putString("accent_beats", accents.joinToString(","))
        }
    }

    // The Home strip's "tap the beats" hint (MeterStrip). It ends for good once acknowledged:
    // "Got it" on its card, or opening the meter stage at all. Persisted with commit, since it
    // is a user's answer.
    private val _meterHintDone = MutableStateFlow(prefs.getBoolean("meter_hint_done", false))
    val meterHintDone: StateFlow<Boolean> = _meterHintDone.asStateFlow()

    fun acknowledgeMeterHint() {
        if (_meterHintDone.value) return
        _meterHintDone.value = true
        prefs.edit(commit = true) { putBoolean("meter_hint_done", true) }
    }

    // Until acknowledged, the card shows at most once per launch: anything the player does on
    // Home puts it away, and it does not come back the next time they pause. The glow on the
    // strip itself still returns at every idle moment. Held here, not in the screen, so a tab
    // switch does not re-arm it.
    var meterHintCardShown = false

    /** Flip the accent on a single 0-based pulse, leaving the rest of the pattern intact. */
    fun toggleAccent(beatIndex: Int) {
        val next = _accentBeats.value.toMutableSet()
        if (!next.add(beatIndex)) next.remove(beatIndex)
        _accentBeats.value = next
        engine.accentBeats = next
        prefs.edit { putString("accent_beats", next.joinToString(",")) }
    }

    /**
     * Restore the accent pattern saved in prefs, or derive the meter's natural accents when
     * none is stored yet (first run, or upgrade from the old single-accent setting).
     */
    private fun loadAccentBeats(): Set<Int> {
        prefs.getString("accent_beats", null)?.let { csv ->
            return csv.split(",").mapNotNull { it.trim().toIntOrNull() }.toSet()
        }
        val top = prefs.getInt("time_sig", 4)
        val bottom = prefs.getInt("time_sig_denom", 4)
        return MeterTheory.defaultAccents(Meter(top, bottom))
    }

    /**
     * Choose the click voice. [source] says where ("stage", "purchase", "ownership", "dev") for
     * `sound_changed`. A paid voice that is not owned is ignored; to buy and then use one,
     * call [buySound], which selects it itself when the purchase lands.
     */
    fun setSoundType(type: Int, source: String) {
        val requiredProduct = PREMIUM_SOUND_REGISTRY.find { it.soundTypeIndex == type }?.productId
        if (requiredProduct != null && requiredProduct !in billingManager.purchasedSoundIds.value) return
        val changed = type != _soundType.value
        _soundType.value = type
        // Respect an active mic override: keep playing the classic click, but remember the pick
        // so it takes effect the moment the override lifts.
        engine.soundType = effectiveSoundType()
        prefs.edit { putInt("sound_type", type) }
        if (changed) AnalyticsTracker.logSoundChanged(clickSoundFor(type).slug, source)
    }

    /** The click the engine should actually play: classic while a mic session overrides it. */
    private fun effectiveSoundType(): Int = if (forceClassicForMic) 0 else _soundType.value

    /**
     * Engage (or lift) the classic-click override for a mic-measured session. The override only
     * takes hold when the mic is genuinely active and permitted, so this is a no-op for users who
     * have mic accuracy off. The user's saved sound is untouched; [stopInternal] and the lift call
     * restore it. Idempotent and safe to call repeatedly (e.g. on every trainer step).
     */
    fun setMicSoundOverride(sessionActive: Boolean) {
        val shouldForce = sessionActive &&
                MicCalibration.read(getApplication()).isUsable && hasMicPermission()
        if (forceClassicForMic == shouldForce) return
        forceClassicForMic = shouldForce
        // The clap detector rejects both the 1100 Hz click and the 1800 Hz accent narrowly, so the
        // engine keeps its normal voices; only the SOUND TYPE is forced to Classic here.
        if (_isPlaying.value) engine.soundType = effectiveSoundType()
    }

    fun setVolume(v: Float) {
        _volume.value = v
        engine.volume = v
        prefs.edit { putFloat("volume", v) }
    }

    fun setFlashOnBeat(on: Boolean) {
        _flashOnBeat.value = on
        prefs.edit { putBoolean("flash", on) }
    }

    /**
     * Metro's backdrop view, chosen in Settings. Stored even while the Night Backdrop is still
     * locked (the player may look through the views first); the scene shows it once unlocked.
     */
    /** [style] null turns the backdrop off (the last view is kept for when it comes back). */
    fun setBackdrop(style: com.example.metrognome.ui.scene.Backdrop?) {
        com.example.metrognome.ui.backdrop.BackdropChoice.choose(
            getApplication(), style,
            unlocked = com.example.metrognome.ui.components.metro_items.items.NightBackdrop.id in _activeItemIds.value,
        )
    }

    fun toggleMute() {
        val next = !_isMuted.value
        _isMuted.value = next
        engine.muted = next
        prefs.edit { putBoolean("muted", next) }
    }

    fun setKeepScreenOn(on: Boolean) {
        _keepScreenOn.value = on
        prefs.edit { putBoolean("keep_screen_on", on) }
    }

    private fun syncEngineSettings() {
        engine.bpm = _bpm.value
        engine.timeSignature = _timeSig.value
        engine.accentBeats = _accentBeats.value
        engine.soundType = effectiveSoundType()
        engine.volume = _volume.value
        engine.muted = _isMuted.value
        pushSubdivision()
    }

    override fun onCleared() {
        practiceJob?.cancel()
        stopPracticeMic()
        stopInternal()
        abandonAudioFocus()
        billingManager.release()
    }
}

enum class SubdivisionHold { NONE, SESSION, TEMPO }

/**
 * The subdivision chosen, whether it is sounding, and the tempo limit for the voice in use
 * ([voice], a sound index, so the limit can be explained by the sound's name).
 */
data class SubdivisionStatus(val chosen: Subdivision, val hold: SubdivisionHold, val maxBpm: Int, val voice: Int = 0) {
    val sounding: Boolean get() = chosen != Subdivision.OFF && hold == SubdivisionHold.NONE
}
