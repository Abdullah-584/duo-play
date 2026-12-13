package com.duoplay.app.domain.model

/**
 * Result of asking the server for the active online match (Phase 2
 * realtime reliability, migration_phase7): [matchId] is the shared
 * server match id (same on both phones), [resumed] is true when an
 * existing fresh active match was rejoined instead of a new one being
 * created, and [moveCount] is how many moves that match already has.
 * A resumed match with moves drives the "Resume game in progress?"
 * offer; a fresh match has resumed=false and moveCount=0.
 */
data class OnlineMatchInfo(
    val matchId: String,
    val resumed: Boolean,
    val moveCount: Int,
)

/**
 * Result of finish_match (migration_phase7): the match row after the
 * finish attempt. [alreadyFinished] is true when the row was already
 * finished (the stored result is returned unchanged — the first
 * finisher's result wins) or abandoned with no moves (nothing to
 * record). Only the caller that sees alreadyFinished=false advances
 * daily challenge/task progress; hearts, XP and streak are
 * server-idempotent and both phones may call them.
 */
data class FinishResult(
    val status: String,
    val winnerId: String?,
    val scoreOne: Int,
    val scoreTwo: Int,
    val alreadyFinished: Boolean,
)

/**
 * A partner-started active match the Home screen can invite this
 * device to join (Phase 2 item 8): the match is active and its last
 * activity is within 10 minutes. [gameType] drives the banner text
 * and the `game/<gameType.id>/ONLINE` navigation; joining goes
 * through the normal startOnlineMatch path, which rejoins this same
 * match id. [lastActivityEpochMs] is when the match last saw a move
 * (or was created).
 */
data class ActiveMatchInvite(
    val matchId: String,
    val gameType: GameType,
    val lastActivityEpochMs: Long,
)
