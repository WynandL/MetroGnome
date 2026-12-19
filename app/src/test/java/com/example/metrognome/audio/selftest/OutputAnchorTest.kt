package com.example.metrognome.audio.selftest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OutputAnchorTest {

    private val rate = 48_000
    private val zero = 5_000_000_000L          // true boot time of frame 0
    private val settle = 19_200L               // 400 ms
    private val end = 480_000L                 // a 10 s phase

    /** A report that agrees with [zero], displaced by [skewMs]. */
    private fun report(frame: Long, skewMs: Double = 0.0) =
        OutputAnchor.Sample(frame, zero + (frame * 1_000_000_000.0 / rate).toLong() + (skewMs * 1e6).toLong())

    private fun steadyReports() = (1..200).map { report(settle + it * 960L) }   // every 20 ms

    @Test
    fun aSkewedFirstReportDoesNotMoveTheAnchor() {
        // The start-up report sits 45 ms off, the size of the shift seen in the field.
        val samples = listOf(report(960L, skewMs = 45.0)) + steadyReports()
        val got = OutputAnchor.frameZeroBootNanos(samples, rate, settle, end)!!
        assertEquals(zero.toDouble(), got.toDouble(), 1e5)   // within 0.1 ms
    }

    @Test
    fun oneWildSteadyReportCannotWin() {
        val samples = steadyReports().toMutableList().apply { this[50] = report(this[50].frame, skewMs = 80.0) }
        val got = OutputAnchor.frameZeroBootNanos(samples, rate, settle, end)!!
        assertEquals(zero.toDouble(), got.toDouble(), 1e5)
    }

    @Test
    fun reportsPastTheEndOfTheContentAreIgnored() {
        // A starving track can keep reporting its last frame against a later time.
        val stale = (1..300).map { OutputAnchor.Sample(end, zero + 99_000_000_000L + it) }
        val got = OutputAnchor.frameZeroBootNanos(steadyReports() + stale, rate, settle, end)!!
        assertEquals(zero.toDouble(), got.toDouble(), 1e5)
    }

    @Test
    fun aShortPhaseFallsBackToTheLatestReport() {
        val samples = listOf(report(960L, skewMs = 30.0), report(9_600L))
        val got = OutputAnchor.frameZeroBootNanos(samples, rate, settle, end)!!
        assertEquals(zero.toDouble(), got.toDouble(), 1e5)
    }

    @Test
    fun noReportsMeansNoAnchor() {
        assertNull(OutputAnchor.frameZeroBootNanos(emptyList(), rate, settle, end))
        assertNull(OutputAnchor.frameZeroBootNanos(listOf(OutputAnchor.Sample(0L, zero)), rate, settle, end))
    }

    @Test
    fun spreadReportsHowFarTheSteadyReportsWandered() {
        val samples = steadyReports().toMutableList().apply { this[10] = report(this[10].frame, skewMs = 3.0) }
        assertEquals(3.0, OutputAnchor.steadySpreadMs(samples, rate, settle, end)!!, 0.05)
    }
}
