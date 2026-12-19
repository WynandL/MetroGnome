package com.example.metrognome.audio.selftest

/**
 * Turns the output timestamps read during one Groove Check phase into the single frame-to-time
 * mapping the phase is measured with.
 *
 * Before 2026-12-19 each phase kept the first timestamp the track reported, read in the first
 * few tens of milliseconds after play(). That is the least trustworthy moment: the output path
 * is still starting, and on some phones the first report sits tens of ms off the steady ones.
 * Field rows showed the effect: on a Fold4 and three Xiaomis every scoring clap was off by the
 * same 31 to 46 ms (mean close to p95, so a constant shift between phases, not noise), and the
 * dev's S926B fell into two clusters, ~1.5 ms and ~9 ms. The metronome's own scoring reference
 * ([com.example.metrognome.audio.metronome.BeatPresentation]) re-reads the timestamp on every
 * beat in steady state, so Groove Check should measure against the same steady state.
 *
 * Every report gives an implied boot time of frame 0 (`bootNanos - frame / rate`). Reports
 * from after [settleFrames] are steady; their median is the anchor. If the phase was too short
 * to have any, the latest report is used (the old first-report behaviour is never preferred).
 */
internal object OutputAnchor {

    /** One [android.media.AudioTrack.getTimestamp] report: [frame] was presented at [bootNanos]. */
    data class Sample(val frame: Long, val bootNanos: Long)

    /**
     * The steady anchor, as frame 0's boot time in nanos, or null with no samples. Reports at or
     * past [endFrame] (the content ran out and the track is starving) are ignored, as is any
     * repeat of a frame already seen.
     */
    fun frameZeroBootNanos(samples: List<Sample>, sampleRate: Int, settleFrames: Long, endFrame: Long): Long? {
        val usable = samples
            .filter { it.frame in 1 until endFrame }
            .distinctBy { it.frame }
        if (usable.isEmpty()) return null
        val steady = usable.filter { it.frame >= settleFrames }
        val chosen = steady.ifEmpty { listOf(usable.maxBy { it.frame }) }
        val implied = chosen.map { it.bootNanos - framesToNanos(it.frame, sampleRate) }.sorted()
        return implied[implied.size / 2]
    }

    /** Spread (max - min, ms) of the steady reports' frame-0 times: how much the anchor wandered. */
    fun steadySpreadMs(samples: List<Sample>, sampleRate: Int, settleFrames: Long, endFrame: Long): Double? {
        val implied = samples
            .filter { it.frame in settleFrames until endFrame && it.frame > 0 }
            .distinctBy { it.frame }
            .map { it.bootNanos - framesToNanos(it.frame, sampleRate) }
        if (implied.size < 2) return null
        return (implied.max() - implied.min()) / 1_000_000.0
    }

    private fun framesToNanos(frames: Long, sampleRate: Int): Long =
        (frames * 1_000_000_000.0 / sampleRate).toLong()
}
