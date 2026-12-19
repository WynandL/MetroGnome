package com.example.metrognome.audio.selftest

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The recheck invitation and its promise: a rerun that fails never takes away a pass.
 * Runs on a device against the real SharedPreferences (the store's own file, cleared around
 * each test, so a phone's real calibration is wiped: run on the emulator).
 */
@RunWith(AndroidJUnit4::class)
class RecheckCalibrationTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var store: SelfTestCalibrationStore

    @Before fun setUp() {
        store = SelfTestCalibrationStore(context)
        store.clear()
    }

    @After fun tearDown() = store.clear()

    /** A pass as an older build stored it: the gate version it was graded with is older than 6. */
    private fun oldPass(gateVersion: Int?) {
        store.save(82f, AudioRoute.BUILTIN_SPEAKER)
        context.getSharedPreferences("mic_selftest_calibration", Context.MODE_PRIVATE).edit().apply {
            if (gateVersion == null) remove("gate_logic_version") else putInt("gate_logic_version", gateVersion)
        }.commit()
    }

    @Test fun aCurrentPassIsNotInvited() {
        store.save(82f, AudioRoute.BUILTIN_SPEAKER)
        assertFalse(store.needsRecheck)
    }

    @Test fun anOldPassIsInvited() {
        oldPass(5)
        assertTrue(store.needsRecheck)
    }

    @Test fun aPassFromBeforeGateVersionsIsInvited() {
        oldPass(null)
        assertTrue(store.needsRecheck)
    }

    @Test fun neverCheckedOrFailedIsNotInvited() {
        assertFalse(store.needsRecheck)
        store.recordFailure()
        assertFalse(store.needsRecheck)
    }

    @Test fun notNowEndsTheInvitation() {
        oldPass(5)
        store.declineRecheck()
        assertFalse(store.needsRecheck)
        assertEquals(82f, store.latencyMs)
    }

    @Test fun aFailedRerunKeepsTheEarlierPassAndEndsTheInvitation() {
        oldPass(5)
        assertTrue(store.recordFailureKeepingPass())
        assertTrue(store.isCalibrated)
        assertEquals(82f, store.latencyMs)
        assertEquals(CheckStatus.PASS, store.lastVerdict)
        assertFalse(store.needsRecheck)
    }

    @Test fun aPassingRerunReplacesTheConstantAndEndsTheInvitation() {
        oldPass(5)
        store.save(78f, AudioRoute.BUILTIN_SPEAKER)
        assertEquals(78f, store.latencyMs)
        assertFalse(store.needsRecheck)
    }

    @Test fun aFailWithNoEarlierPassIsStoredAsAFail() {
        assertFalse(store.recordFailureKeepingPass())
        assertFalse(store.isCalibrated)
        assertNull(store.latencyMs)
        assertEquals(CheckStatus.FAIL, store.lastVerdict)
    }
}
