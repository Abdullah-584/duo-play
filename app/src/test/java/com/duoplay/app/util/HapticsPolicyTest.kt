package com.duoplay.app.util

import com.duoplay.app.core.util.HapticSignal
import com.duoplay.app.core.util.HapticsPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for HapticsPolicy. Pure JVM, no Android imports. */
class HapticsPolicyTest {

    @Test
    fun enabled_allSignalsPerform() {
        for (signal in HapticSignal.entries) {
            assertTrue(HapticsPolicy.shouldPerform(true, signal))
        }
    }

    @Test
    fun disabled_noSignalPerforms() {
        for (signal in HapticSignal.entries) {
            assertFalse(HapticsPolicy.shouldPerform(false, signal))
        }
    }
}
