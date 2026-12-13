package com.duoplay.app.util

import com.duoplay.app.core.util.rangeToApply
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Incremental online fold ranges (Phase 2 item 10): a game screen
 * folds only the new tail of the move list, skips no-op changes,
 * and refolds from fresh when the list shrinks (new match /
 * start-new), so boards stay exact without replaying every move.
 */
class OnlineMoveFoldTest {

    @Test
    fun `first fold applies the whole list`() {
        assertEquals(0..4, rangeToApply(appliedCount = 0, totalCount = 5))
    }

    @Test
    fun `growing list applies only the new tail`() {
        assertEquals(3..5, rangeToApply(appliedCount = 3, totalCount = 6))
        assertEquals(5..5, rangeToApply(appliedCount = 5, totalCount = 6))
    }

    @Test
    fun `unchanged list is a no-op`() {
        assertNull(rangeToApply(appliedCount = 0, totalCount = 0))
        assertNull(rangeToApply(appliedCount = 7, totalCount = 7))
    }

    @Test
    fun `shrinking list resets to a full refold`() {
        assertEquals(0..1, rangeToApply(appliedCount = 9, totalCount = 2))
    }

    @Test
    fun `shrinking to empty resets with an empty range starting at zero`() {
        val range = rangeToApply(appliedCount = 9, totalCount = 0)
        assertEquals(0..-1, range)
        assertTrue(range!!.isEmpty())
        assertEquals(0, range.first)
    }

    @Test
    fun `negative counts are coerced instead of crashing`() {
        assertEquals(0..2, rangeToApply(appliedCount = -3, totalCount = 3))
        assertNull(rangeToApply(appliedCount = 0, totalCount = -1))
    }
}
