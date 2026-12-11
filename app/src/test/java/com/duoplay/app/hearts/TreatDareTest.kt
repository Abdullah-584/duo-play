package com.duoplay.app.hearts

import com.duoplay.app.domain.engine.DareEngine
import com.duoplay.app.domain.engine.TreatCatalog
import com.duoplay.app.domain.engine.TreatFlow
import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.TreatStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TreatDareTest {

    @Test
    fun sixTreatsInOrderWithCosts() {
        val treats = TreatCatalog.TREATS
        assertEquals(6, treats.size)
        assertEquals(
            listOf("coffee_treat", "dessert_treat", "movie_night", "favourite_meal", "relax_treat", "surprise_date"),
            treats.map { it.id },
        )
        assertEquals(
            listOf(50, 60, 100, 120, 150, 200),
            treats.map { it.cost },
        )
    }

    @Test
    fun treatByIdFindsTreatAndNames() {
        assertEquals("Coffee Treat", TreatCatalog.treatById("coffee_treat")?.name)
        assertEquals("Surprise Date", TreatCatalog.treatById("surprise_date")?.name)
        assertEquals("Pick the film, partner brings the snacks.", TreatCatalog.treatById("movie_night")?.description)
        assertNull(TreatCatalog.treatById("no_such_treat"))
    }

    @Test
    fun customTreatValidationLowerBound() {
        assertFalse(TreatCatalog.validateCustom("Picnic", 29))
        assertTrue(TreatCatalog.validateCustom("Picnic", 30))
    }

    @Test
    fun customTreatValidationUpperBound() {
        assertTrue(TreatCatalog.validateCustom("Picnic", 300))
        assertFalse(TreatCatalog.validateCustom("Picnic", 301))
    }

    @Test
    fun customTreatValidationBlankName() {
        assertFalse(TreatCatalog.validateCustom("", 100))
        assertFalse(TreatCatalog.validateCustom("   ", 100))
    }

    @Test
    fun canRequestTreatChecksBalance() {
        assertTrue(TreatCatalog.canRequest(50, 50))
        assertFalse(TreatCatalog.canRequest(49, 50))
    }

    @Test
    fun dareSendCostAndCanSend() {
        assertEquals(20, DareEngine.SEND_COST)
        assertEquals(10, DareEngine.COMPLETE_REWARD)
        assertTrue(DareEngine.canSend(20))
        assertFalse(DareEngine.canSend(19))
    }

    @Test
    fun dareRewardOnlyOnComplete() {
        assertEquals(10, DareEngine.rewardForStatus(DareStatus.COMPLETED))
        assertEquals(0, DareEngine.rewardForStatus(DareStatus.SENT))
        assertEquals(0, DareEngine.rewardForStatus(DareStatus.ACCEPTED))
        assertEquals(0, DareEngine.rewardForStatus(DareStatus.DECLINED))
    }

    @Test
    fun dareLegalTransitions() {
        assertTrue(DareEngine.canTransition(DareStatus.SENT, DareStatus.ACCEPTED))
        assertTrue(DareEngine.canTransition(DareStatus.SENT, DareStatus.DECLINED))
        assertTrue(DareEngine.canTransition(DareStatus.ACCEPTED, DareStatus.COMPLETED))
        assertTrue(DareEngine.canTransition(DareStatus.ACCEPTED, DareStatus.DECLINED))
    }

    @Test
    fun dareIllegalTransitions() {
        assertFalse(DareEngine.canTransition(DareStatus.SENT, DareStatus.COMPLETED))
        assertFalse(DareEngine.canTransition(DareStatus.SENT, DareStatus.SENT))
        assertFalse(DareEngine.canTransition(DareStatus.ACCEPTED, DareStatus.SENT))
        assertFalse(DareEngine.canTransition(DareStatus.ACCEPTED, DareStatus.ACCEPTED))
        assertFalse(DareEngine.canTransition(DareStatus.COMPLETED, DareStatus.ACCEPTED))
        assertFalse(DareEngine.canTransition(DareStatus.COMPLETED, DareStatus.DECLINED))
        assertFalse(DareEngine.canTransition(DareStatus.DECLINED, DareStatus.ACCEPTED))
        assertFalse(DareEngine.canTransition(DareStatus.DECLINED, DareStatus.SENT))
    }

    @Test
    fun treatLegalTransitions() {
        assertTrue(TreatFlow.canTransition(TreatStatus.REQUESTED, TreatStatus.ACCEPTED))
        assertTrue(TreatFlow.canTransition(TreatStatus.REQUESTED, TreatStatus.DECLINED))
        assertTrue(TreatFlow.canTransition(TreatStatus.ACCEPTED, TreatStatus.DONE))
        assertTrue(TreatFlow.canTransition(TreatStatus.ACCEPTED, TreatStatus.DECLINED))
    }

    @Test
    fun treatIllegalTransitions() {
        assertFalse(TreatFlow.canTransition(TreatStatus.REQUESTED, TreatStatus.DONE))
        assertFalse(TreatFlow.canTransition(TreatStatus.REQUESTED, TreatStatus.REQUESTED))
        assertFalse(TreatFlow.canTransition(TreatStatus.ACCEPTED, TreatStatus.REQUESTED))
        assertFalse(TreatFlow.canTransition(TreatStatus.DONE, TreatStatus.ACCEPTED))
        assertFalse(TreatFlow.canTransition(TreatStatus.DONE, TreatStatus.DECLINED))
        assertFalse(TreatFlow.canTransition(TreatStatus.DECLINED, TreatStatus.ACCEPTED))
        assertFalse(TreatFlow.canTransition(TreatStatus.DECLINED, TreatStatus.REQUESTED))
    }
}
