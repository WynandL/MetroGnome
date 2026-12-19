package com.example.metrognome.ui.backdrop

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import com.example.metrognome.analytics.AnalyticsTracker
import com.example.metrognome.ui.scene.Backdrop

/**
 * The backdrop the player chose. Snapshot state, so every canvas that draws the Night Backdrop
 * (Home, the unlock popup, the collection, the pickers) redraws the moment it changes, without
 * being handed it. Persisted in `metrognome_prefs` (`backdrop_style` as [Backdrop.slug],
 * `backdrop_off`); [load] runs once at start (MetronomeViewModel), [choose] is the one writer
 * (the Settings dialog and the unlock popup both call it).
 *
 * A choice can be made before the item is unlocked: it is stored, and the scene shows it once
 * the item unlocks.
 */
object BackdropChoice {
    private const val PREFS = "metrognome_prefs"
    private const val KEY_STYLE = "backdrop_style"
    private const val KEY_OFF = "backdrop_off"

    /** The view. Kept while [off], so turning the backdrop back on returns to it. */
    var style: Backdrop by mutableStateOf(Backdrop.DEFAULT)
        private set

    /**
     * The player turned the backdrop off: Home's scene (GnomeCanvas) skips it. Previews of the
     * item itself (collection, dev preview) still show [style], since they show what it is.
     */
    var off: Boolean by mutableStateOf(false)
        private set

    /** What Home shows: null when [off]. */
    val shown: Backdrop? get() = if (off) null else style

    fun load(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        style = Backdrop.fromSlug(prefs.getString(KEY_STYLE, null))
        off = prefs.getBoolean(KEY_OFF, false)
    }

    /**
     * Shows [choice] (null: off), saves it and logs `backdrop_changed`. [unlocked] says whether
     * the Night Backdrop is already on Home (a pick before the unlock is a look-through).
     */
    fun choose(context: Context, choice: Backdrop?, unlocked: Boolean) {
        val previous = shown
        if (choice == previous) return
        if (choice == null) off = true else { style = choice; off = false }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_OFF, off)
            putString(KEY_STYLE, style.slug)
        }
        AnalyticsTracker.logBackdropChanged(
            style = choice?.slug ?: "off",
            previous = previous?.slug ?: "off",
            unlocked = unlocked,
        )
    }

    /** For tests that draw a view directly. */
    internal fun setForTest(view: Backdrop) { style = view; off = false }
}
