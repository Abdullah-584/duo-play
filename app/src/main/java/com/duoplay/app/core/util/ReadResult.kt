package com.duoplay.app.core.util

import kotlinx.coroutines.CancellationException

/**
 * Runs a repository read and returns its outcome as a [Result]
 * (Phase 2 item 12): a network or RLS failure is a failure the UI
 * can show with a Retry, never an empty list masquerading as "no
 * data yet".
 *
 * Unlike [runCatching], a [CancellationException] is rethrown: a
 * cancelled read (screen left, subscription restarted) is not a
 * load failure and must not surface as one.
 */
inline fun <T> readResult(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
