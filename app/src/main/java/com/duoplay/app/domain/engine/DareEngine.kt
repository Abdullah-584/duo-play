package com.duoplay.app.domain.engine

import com.duoplay.app.domain.model.DareStatus
import com.duoplay.app.domain.model.TreatStatus

/**
 * Dare rules: sending a dare costs hearts, completing an accepted dare
 * earns hearts back. Pure logic, no Android classes.
 */
object DareEngine {
    const val SEND_COST = 20
    const val COMPLETE_REWARD = 10

    /** True when [balance] covers the cost of sending a dare. */
    fun canSend(balance: Int): Boolean = balance >= SEND_COST

    /** Hearts earned for a dare in [status]: the reward only, on completion. */
    fun rewardForStatus(status: DareStatus): Int =
        if (status == DareStatus.COMPLETED) COMPLETE_REWARD else 0

    /** Legal dare transitions: SENT to ACCEPTED or DECLINED, ACCEPTED to COMPLETED or DECLINED. */
    fun canTransition(from: DareStatus, to: DareStatus): Boolean = when (from) {
        DareStatus.SENT -> to == DareStatus.ACCEPTED || to == DareStatus.DECLINED
        DareStatus.ACCEPTED -> to == DareStatus.COMPLETED || to == DareStatus.DECLINED
        DareStatus.COMPLETED, DareStatus.DECLINED -> false
    }
}

/** Legal treat-request transitions: REQUESTED to ACCEPTED or DECLINED, ACCEPTED to DONE or DECLINED. */
object TreatFlow {
    fun canTransition(from: TreatStatus, to: TreatStatus): Boolean = when (from) {
        TreatStatus.REQUESTED -> to == TreatStatus.ACCEPTED || to == TreatStatus.DECLINED
        TreatStatus.ACCEPTED -> to == TreatStatus.DONE || to == TreatStatus.DECLINED
        TreatStatus.DONE, TreatStatus.DECLINED -> false
    }
}
