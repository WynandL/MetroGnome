package com.example.metrognome.ui.components.metro_items

import android.content.Context
import androidx.core.content.edit
import com.example.metrognome.points.UsageDayTracker
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Persists usage counters and evaluates item unlock conditions.
 *
 * All counters are stored in SharedPreferences "metro_cosmetics".
 * Counters are append-only — nothing ever decrements them, so
 * there is no way to cheat by clearing and replaying.
 *
 * Thread-safety: addMetronomeSeconds / recordGameCompleted may be
 * called from any thread; SharedPreferences.edit() is thread-safe.
 */
class MetroItemTracker(context: Context) {

    private val prefs         = context.getSharedPreferences("metro_cosmetics", Context.MODE_PRIVATE)
    private val practicePrefs = context.getSharedPreferences("practice_sessions", Context.MODE_PRIVATE)
    private val usageDayTracker = UsageDayTracker(context)

    companion object {
        private const val KEY_METRONOME_SECONDS  = "metronome_seconds"
        private const val KEY_TUNER_SECONDS      = "tuner_seconds"
        private const val KEY_DRONE_SECONDS      = "drone_seconds"
        private const val KEY_GAMES_COMPLETED    = "games_completed"
        private const val KEY_FIRST_LAUNCH_MS    = "first_launch_ms"
        private const val KEY_CHEAT_MODE          = "cheat_mode"
        private const val KEY_FORCE_UNLOCKED_IDS  = "force_unlocked_ids"
        private const val KEY_TUNER_NOTES_LOCKED      = "tuner_notes_locked"
        private const val KEY_GAME_SCORE_TOTAL         = "game_score_total"
        private const val KEY_PRACTICE_MINUTES_TOTAL   = "practice_minutes_total"
        private const val KEY_TUNER_FEEDBACK          = "tuner_feedback_count"
        private const val KEY_SPEED_TRAINING_SESSIONS = "speed_training_sessions"
        // Distinct practice days with a completed Speed Trainer session, and the last such
        // day (PracticeSessionManager.currentEpochDay, the app's practice day). Added
        // 2026-11-19 for the Speed Trainer item, which follows the Music Stand's rule: five
        // days, not five sessions. Counting starts with this version.
        private const val KEY_SPEED_TRAINER_DAYS      = "speed_trainer_days"
        private const val KEY_METRONOME_STOPS         = "metronome_stops"
        private const val KEY_SPEED_TRAINER_LAST_DAY  = "speed_trainer_last_day"
        private const val KEY_SPEED_TRAINER_SECONDS   = "speed_trainer_seconds"
        private const val KEY_PERFORMANCE_BONUS       = "performance_bonus_points"
        private const val KEY_MIC_CHECKS_COMPLETED    = "mic_checks_completed"
        private const val KEY_CHORDS_DISCOVERED       = "chords_discovered"
        private const val KEY_CHORDS_NAMED            = "chords_named"
        private const val KEY_CHORDS_NAMED_MIC        = "chords_named_mic"
        private const val KEY_CHORDS_NAMED_TAP        = "chords_named_tap"

        // Mirrors PracticeSessionManager key — read-only here, written only by PracticeSessionManager
        private const val KEY_PRACTICE_TOTAL = "total_sessions"

        // App-wide signal, not per-instance: MetronomeScreen, RhythmGameScreen, and
        // SettingsScreen each hold their own MetroItemTracker (same underlying prefs
        // file), so this lives on the companion object to reach a single collector
        // (MainActivity) regardless of which screen's celebration fired it.
        private val _celebrationDismissed = MutableSharedFlow<Unit>(extraBufferCapacity = 4)
        val celebrationDismissed: SharedFlow<Unit> = _celebrationDismissed
    }

    init {
        // Record first launch once, permanently
        if (!prefs.contains(KEY_FIRST_LAUNCH_MS)) {
            prefs.edit { putLong(KEY_FIRST_LAUNCH_MS, System.currentTimeMillis()) }
        }
    }

    // ── Writers (called by engine / game) ─────────────────────────────────────

    /**
     * Add [seconds] to the cumulative metronome play-time. This is the single sink for metronome
     * usage, feeding both the "Metronome" Gnotes category and the metronome-seconds item unlocks.
     *
     * POLICY (one source of truth): metronome time is credited whenever the metronome is playing, and
     * that INCLUDES while a Practice or Speed Trainer session is running. The two structured sessions
     * are treated identically: the player is actively using the metronome, and some items unlock on
     * cumulative metronome seconds, so that active use should count even though the session also earns
     * its own Practice / Speed Trainer Gnotes. (An earlier SessionFlags gate excluded Speed Trainer
     * time here; it was removed so the two sessions stay consistent and active use always counts.)
     */
    fun addMetronomeSeconds(seconds: Long) {
        val current = prefs.getLong(KEY_METRONOME_SECONDS, 0L)
        prefs.edit { putLong(KEY_METRONOME_SECONDS, current + seconds) }
    }

    /** The metronome was stopped after playing (every stop path, a session's included). */
    fun recordMetronomeStop() {
        prefs.edit { putInt(KEY_METRONOME_STOPS, prefs.getInt(KEY_METRONOME_STOPS, 0) + 1) }
    }

    /** Add [seconds] to the cumulative tuner listening time. */
    fun addTunerSeconds(seconds: Long) {
        val current = prefs.getLong(KEY_TUNER_SECONDS, 0L)
        prefs.edit { putLong(KEY_TUNER_SECONDS, current + seconds) }
    }

    /**
     * Add [seconds] to the cumulative tuning-drone sounding time.
     *
     * Kept separate from [addTunerSeconds] even though both happen on the Tuner screen: the
     * two are mutually exclusive by design (the drone closes the mic), they earn at
     * different rates, and an item that asks for drone time must not be satisfiable by
     * leaving the needle running instead.
     */
    fun addDroneSeconds(seconds: Long) {
        val current = prefs.getLong(KEY_DRONE_SECONDS, 0L)
        prefs.edit { putLong(KEY_DRONE_SECONDS, current + seconds) }
    }

    /**
     * Record that [chordSymbol] (root + quality, no slash or omission, e.g. "Am7") was named
     * in the Chord Finder. A set rather than a counter: the reward is for exploring
     * chords, not for naming one chord many times. Copied before mutation, since the set
     * SharedPreferences hands back must never be modified in place.
     */
    fun recordChordDiscovered(chordSymbol: String) {
        val current = prefs.getStringSet(KEY_CHORDS_DISCOVERED, emptySet()) ?: emptySet()
        if (chordSymbol in current) return
        prefs.edit { putStringSet(KEY_CHORDS_DISCOVERED, HashSet(current) + chordSymbol) }
    }

    /**
     * Count one chord named in the Chord Finder (the Gnotes-earning counter, capped per day
     * by the points system), and which way its last note arrived. The mic/tap split is
     * kept from day one so a future item can reward playing chords in specifically; the
     * total is what earns, so a tapped chord is worth the same as a played one.
     */
    fun recordChordNamed(fromMic: Boolean) {
        val splitKey = if (fromMic) KEY_CHORDS_NAMED_MIC else KEY_CHORDS_NAMED_TAP
        prefs.edit {
            putInt(KEY_CHORDS_NAMED, prefs.getInt(KEY_CHORDS_NAMED, 0) + 1)
            putInt(splitKey, prefs.getInt(splitKey, 0) + 1)
        }
    }

    /** Increment the count of individual notes the tuner has locked on to. */
    fun recordTunerNoteLocked() {
        val current = prefs.getInt(KEY_TUNER_NOTES_LOCKED, 0)
        prefs.edit { putInt(KEY_TUNER_NOTES_LOCKED, current + 1) }
    }

    /** Increment the completed-games counter by 1. */
    fun recordGameCompleted() {
        val current = prefs.getInt(KEY_GAMES_COMPLETED, 0)
        prefs.edit { putInt(KEY_GAMES_COMPLETED, current + 1) }
    }

    /** Accumulate [score] into the lifetime rhythm-game score total (used for Beats points). */
    fun addGameScore(score: Int) {
        val current = prefs.getInt(KEY_GAME_SCORE_TOTAL, 0)
        prefs.edit { putInt(KEY_GAME_SCORE_TOTAL, current + score) }
    }

    /** Accumulate [minutes] into the lifetime practice time total (used for Beats points). */
    fun addPracticeMinutes(minutes: Int) {
        val current = prefs.getInt(KEY_PRACTICE_MINUTES_TOTAL, 0)
        prefs.edit { putInt(KEY_PRACTICE_MINUTES_TOTAL, current + minutes) }
    }

    /** Increment the tuner feedback counter by 1 (any rating, up or down). */
    fun recordTunerFeedback() {
        val current = prefs.getInt(KEY_TUNER_FEEDBACK, 0)
        prefs.edit { putInt(KEY_TUNER_FEEDBACK, current + 1) }
    }

    /** Increment the Speed Trainer completed-sessions counter by 1. */
    fun recordSpeedTrainingCompleted() {
        val current = prefs.getInt(KEY_SPEED_TRAINING_SESSIONS, 0)
        val today = com.example.metrognome.practice.PracticeSessionManager.currentEpochDay()
        val newDay = prefs.getLong(KEY_SPEED_TRAINER_LAST_DAY, -1L) != today
        prefs.edit {
            putInt(KEY_SPEED_TRAINING_SESSIONS, current + 1)
            if (newDay) {
                putInt(KEY_SPEED_TRAINER_DAYS, prefs.getInt(KEY_SPEED_TRAINER_DAYS, 0) + 1)
                putLong(KEY_SPEED_TRAINER_LAST_DAY, today)
            }
        }
    }

    /** Accumulate [seconds] into the lifetime speed trainer time total (used for Beats points). */
    fun addSpeedTrainerSeconds(seconds: Long) {
        val current = prefs.getLong(KEY_SPEED_TRAINER_SECONDS, 0L)
        prefs.edit { putLong(KEY_SPEED_TRAINER_SECONDS, current + seconds) }
    }

    /** Increment the completed-mic-check ("Groove Check") counter by 1, on any verdict. */
    fun recordMicCheckCompleted() {
        val current = prefs.getInt(KEY_MIC_CHECKS_COMPLETED, 0)
        prefs.edit { putInt(KEY_MIC_CHECKS_COMPLETED, current + 1) }
    }

    /** Accumulate [points] into the lifetime graded timing-bonus total (used for Gnotes). */
    fun addPerformanceBonus(points: Int) {
        if (points <= 0) return
        val current = prefs.getInt(KEY_PERFORMANCE_BONUS, 0)
        prefs.edit { putInt(KEY_PERFORMANCE_BONUS, current + points) }
    }

    // ── Readers ───────────────────────────────────────────────────────────────

    fun metronomeSeconds(): Long    = prefs.getLong(KEY_METRONOME_SECONDS, 0L)

    /**
     * Times the metronome was stopped. Counted from 2026-12-19; anyone with metronome time from
     * before then has stopped it at least once, so they read as 1 (and unlock on their next
     * launch, as the dev asked).
     */
    fun metronomeStops(): Int {
        val stored = prefs.getInt(KEY_METRONOME_STOPS, 0)
        return if (stored == 0 && metronomeSeconds() > 0L) 1 else stored
    }
    fun tunerSeconds(): Long        = prefs.getLong(KEY_TUNER_SECONDS, 0L)
    fun droneSeconds(): Long        = prefs.getLong(KEY_DRONE_SECONDS, 0L)
    fun tunerNotesLocked(): Int     = prefs.getInt(KEY_TUNER_NOTES_LOCKED, 0)
    fun gamesCompleted(): Int       = prefs.getInt(KEY_GAMES_COMPLETED, 0)
    fun totalGameScore(): Int       = prefs.getInt(KEY_GAME_SCORE_TOTAL, 0)
    fun totalPracticeMinutes(): Int = prefs.getInt(KEY_PRACTICE_MINUTES_TOTAL, 0)
    fun tunerFeedbackGiven(): Int           = prefs.getInt(KEY_TUNER_FEEDBACK, 0)
    fun speedTrainingSessionsCompleted(): Int = prefs.getInt(KEY_SPEED_TRAINING_SESSIONS, 0)
    /** Distinct practice days with a completed Speed Trainer session (see the key's note). */
    fun speedTrainerDays(): Int = prefs.getInt(KEY_SPEED_TRAINER_DAYS, 0)
    fun speedTrainerSeconds(): Long           = prefs.getLong(KEY_SPEED_TRAINER_SECONDS, 0L)
    fun performanceBonusPoints(): Int        = prefs.getInt(KEY_PERFORMANCE_BONUS, 0)
    fun micChecksCompleted(): Int            = prefs.getInt(KEY_MIC_CHECKS_COMPLETED, 0)
    fun chordsDiscovered(): Int              = chordsDiscoveredSet().size
    fun chordsNamed(): Int                   = prefs.getInt(KEY_CHORDS_NAMED, 0)
    fun chordsNamedByMic(): Int              = prefs.getInt(KEY_CHORDS_NAMED_MIC, 0)
    fun chordsNamedByTap(): Int              = prefs.getInt(KEY_CHORDS_NAMED_TAP, 0)
    /** The distinct chords named so far (root + quality), for the profile snapshot. */
    fun chordsDiscoveredSet(): Set<String>   = prefs.getStringSet(KEY_CHORDS_DISCOVERED, emptySet())?.toSet() ?: emptySet()
    fun practiceSessionsCompleted(): Int = practicePrefs.getInt(KEY_PRACTICE_TOTAL, 0)
    /** Distinct calendar days on which the user has opened the app. */
    fun loyaltyDays(): Int = usageDayTracker.distinctDaysCount()

    fun daysSinceFirstLaunch(): Int {
        val sdf = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val firstMs  = prefs.getLong(KEY_FIRST_LAUNCH_MS, System.currentTimeMillis())
        val firstDay = sdf.parse(sdf.format(Date(firstMs))) ?: return 0
        val today    = sdf.parse(sdf.format(Date())) ?: return 0
        return TimeUnit.MILLISECONDS.toDays(today.time - firstDay.time).toInt() + 1
    }

    // ── Cheat / developer mode ────────────────────────────────────────────────

    fun isCheatModeEnabled(): Boolean = prefs.getBoolean(KEY_CHEAT_MODE, false)

    /** Toggle developer cheat-mode. All items appear unlocked while active. */
    fun toggleCheatMode() {
        prefs.edit { putBoolean(KEY_CHEAT_MODE, !isCheatModeEnabled()) }
    }

    // ── Purchase-based unlock override ────────────────────────────────────────

    /**
     * Permanently mark [itemId] as unlocked regardless of its time/game condition.
     * Called by the ViewModel when a purchase is confirmed or restored.
     * Idempotent — safe to call on every app launch during purchase restore.
     */
    fun forceUnlock(itemId: String) {
        val current = prefs.getStringSet(KEY_FORCE_UNLOCKED_IDS, emptySet())?.toMutableSet()
            ?: mutableSetOf()
        if (itemId !in current) {
            current.add(itemId)
            prefs.edit { putStringSet(KEY_FORCE_UNLOCKED_IDS, current) }
        }
    }

    /** DEV: clear purchase-based unlocks (does not touch time counters or celebrations). */
    fun debugClearItemPurchases() {
        prefs.edit { remove(KEY_FORCE_UNLOCKED_IDS) }
    }

    // ── Unlock evaluation ─────────────────────────────────────────────────────

    fun isUnlocked(condition: UnlockCondition): Boolean {
        if (isCheatModeEnabled()) return true
        return when (condition) {
            is UnlockCondition.MetronomeSeconds        -> metronomeSeconds() >= condition.required
            is UnlockCondition.MetronomeStops          -> metronomeStops() >= condition.required
            is UnlockCondition.TunerSeconds            -> tunerSeconds() >= condition.required
            is UnlockCondition.DroneSeconds            -> droneSeconds() >= condition.required
            is UnlockCondition.RhythmGamesCompleted    -> gamesCompleted() >= condition.required
            is UnlockCondition.DaysSinceFirstLaunch    -> daysSinceFirstLaunch() >= condition.required
            is UnlockCondition.LoyaltyDays             -> loyaltyDays() >= condition.required
            is UnlockCondition.PracticeSessionsCompleted -> practiceSessionsCompleted() >= condition.required
            is UnlockCondition.TunerFeedbackGiven              -> tunerFeedbackGiven() >= condition.required
            is UnlockCondition.SpeedTrainingSessionsCompleted  -> speedTrainingSessionsCompleted() >= condition.required
            is UnlockCondition.SpeedTrainerDays                -> speedTrainerDays() >= condition.required
            is UnlockCondition.MicChecksCompleted              -> micChecksCompleted() >= condition.required
            is UnlockCondition.ChordsDiscovered                -> chordsDiscovered() >= condition.required
            UnlockCondition.Always                             -> true
        }
    }

    /** Returns the set of item IDs that are currently unlocked (by time OR by purchase). */
    fun unlockedIds(registry: List<MetroItemEntry>): Set<String> {
        val forced = prefs.getStringSet(KEY_FORCE_UNLOCKED_IDS, emptySet()) ?: emptySet()
        return registry.filter { entry ->
            entry.item.id in forced || isUnlocked(entry.condition)
        }.map { it.item.id }.toSet()
    }

    // ── Celebration tracking ──────────────────────────────────────────────────

    private val KEY_CELEBRATED_IDS = "celebrated_item_ids"

    /** Mark an item's unlock popup as already shown so it never appears again. */
    fun markCelebrated(id: String) {
        val current = celebratedIds()
        prefs.edit { putStringSet(KEY_CELEBRATED_IDS, current + id) }
        _celebrationDismissed.tryEmit(Unit)
    }

    fun celebratedIds(): Set<String> =
        prefs.getStringSet(KEY_CELEBRATED_IDS, emptySet()) ?: emptySet()

    // ── Unlock reporting ──────────────────────────────────────────────────────

    private val KEY_REPORTED_IDS = "reported_unlock_ids"

    /**
     * Of [ids], the ones whose unlock has not been reported to analytics on this install yet,
     * marking them reported as it goes. The `item_unlocked` event is logged only through
     * `AnalyticsTracker.logItemsUnlocked`, which calls this, so each item is counted once per
     * install whichever screen notices it first. Before 2026-11-19 every ViewModel logged its
     * own unlocks: the Rhythm game logged none at all (so its two items read as never earned),
     * and the others logged the same item again on every check until its popup was dismissed.
     */
    fun claimUnreported(ids: Collection<String>): List<String> {
        val reported = prefs.getStringSet(KEY_REPORTED_IDS, emptySet()) ?: emptySet()
        val fresh = ids.filter { it !in reported }.distinct()
        if (fresh.isNotEmpty()) prefs.edit { putStringSet(KEY_REPORTED_IDS, reported + fresh) }
        return fresh
    }

    /** DEV: wipe all progress counters and celebrations — simulates a clean installation. */
    fun resetAllProgress() {
        prefs.edit {
            remove(KEY_METRONOME_SECONDS)
            remove(KEY_TUNER_SECONDS)
            remove(KEY_DRONE_SECONDS)
            remove(KEY_TUNER_NOTES_LOCKED)
            remove(KEY_GAMES_COMPLETED)
            remove(KEY_GAME_SCORE_TOTAL)
            remove(KEY_PRACTICE_MINUTES_TOTAL)
            remove(KEY_FIRST_LAUNCH_MS)
            remove(KEY_CELEBRATED_IDS)
            remove(KEY_REPORTED_IDS)
            remove(KEY_TUNER_FEEDBACK)
            remove(KEY_SPEED_TRAINING_SESSIONS)
            remove(KEY_SPEED_TRAINER_DAYS)
            remove(KEY_METRONOME_STOPS)
            remove(KEY_SPEED_TRAINER_LAST_DAY)
            remove(KEY_SPEED_TRAINER_SECONDS)
            remove(KEY_PERFORMANCE_BONUS)
            remove(KEY_MIC_CHECKS_COMPLETED)
            remove(KEY_CHORDS_DISCOVERED)
            remove(KEY_CHORDS_NAMED)
            remove(KEY_CHORDS_NAMED_MIC)
            remove(KEY_CHORDS_NAMED_TAP)
            // KEY_FORCE_UNLOCKED_IDS is intentionally preserved — it reflects real purchases
        }
    }
}
