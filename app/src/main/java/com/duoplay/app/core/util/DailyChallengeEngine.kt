package com.duoplay.app.core.util

import com.duoplay.app.data.content.CardKind
import com.duoplay.app.data.content.CoupleQuizBank
import com.duoplay.app.data.content.DrawWordBank
import com.duoplay.app.domain.engine.BattleshipEngine
import com.duoplay.app.domain.engine.BattleshipState
import com.duoplay.app.domain.engine.BingoCard
import com.duoplay.app.domain.engine.CheckerPiece
import com.duoplay.app.domain.engine.CheckersState
import com.duoplay.app.domain.engine.ConnectFourState
import com.duoplay.app.domain.engine.DrawAndGuessEngine
import com.duoplay.app.domain.engine.EconomyServerRules
import com.duoplay.app.domain.engine.DotsAndBoxesState
import com.duoplay.app.domain.engine.GomokuState
import com.duoplay.app.domain.engine.HangmanState
import com.duoplay.app.domain.engine.MemoryCard
import com.duoplay.app.domain.engine.MemoryMatchState
import com.duoplay.app.domain.engine.PlacedShip
import com.duoplay.app.domain.engine.ReactionPhase
import com.duoplay.app.domain.engine.ReversiState
import com.duoplay.app.domain.engine.RpsChoice
import com.duoplay.app.domain.engine.RpsState
import com.duoplay.app.domain.engine.ShipType
import com.duoplay.app.domain.engine.ShotResult
import com.duoplay.app.domain.engine.TicTacToeState
import com.duoplay.app.domain.model.DailyChallenge
import com.duoplay.app.domain.model.DailyTask
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.PlayerId
import java.util.Base64
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Deterministic daily content. The challenge and the three tasks for a
 * date depend only on that date string (yyyy-MM-dd), so every device
 * computes the same challenge for the same day and the content is stable
 * across app restarts. Seeding uses the date string's hash with
 * [Random], which is deterministic for a fixed seed.
 */
object DailyChallengeEngine {

    private data class ChallengeTemplate(
        val title: String,
        val description: String,
        val gameType: GameType?,
        val targetCount: Int,
    )

    private val CHALLENGES: List<ChallengeTemplate> = listOf(
        ChallengeTemplate(
            title = "Win 2 Tic Tac Toe games",
            description = "Beat your partner twice at Tic Tac Toe today.",
            gameType = GameType.TIC_TAC_TOE,
            targetCount = 2,
        ),
        ChallengeTemplate(
            title = "Score 1500 in Quiz Duel",
            description = "Fast correct answers score more. Reach 1500 points in Quiz Duel.",
            gameType = GameType.QUIZ_DUEL,
            targetCount = 1500,
        ),
        ChallengeTemplate(
            title = "Play 3 games together",
            description = "Play any three games with your partner today.",
            gameType = null,
            targetCount = 3,
        ),
        ChallengeTemplate(
            title = "Win a Four in a Row game",
            description = "Drop discs and connect four before your partner does.",
            gameType = GameType.CONNECT_FOUR,
            targetCount = 1,
        ),
        ChallengeTemplate(
            title = "Match 8 pairs in Memory Match",
            description = "Find all eight pairs on the same shuffled board.",
            gameType = GameType.MEMORY_MATCH,
            targetCount = 8,
        ),
        ChallengeTemplate(
            title = "Win 2 Rock Paper Scissors rounds",
            description = "Best of 5. Win two rounds against your partner.",
            gameType = GameType.ROCK_PAPER_SCISSORS,
            targetCount = 2,
        ),
        ChallengeTemplate(
            title = "Win 3 Word Duel rounds",
            description = "Out-word your partner across three Word Duel rounds.",
            gameType = GameType.WORD_DUEL,
            targetCount = 3,
        ),
        ChallengeTemplate(
            title = "Claim 5 boxes in Dots and Boxes",
            description = "Draw lines and claim five boxes for yourself.",
            gameType = GameType.DOTS_AND_BOXES,
            targetCount = 5,
        ),
    )

    private data class TaskTemplate(
        val title: String,
        val description: String,
        val gameType: GameType?,
        val targetCount: Int,
        val taskType: String,
    )

    private val TASKS: List<TaskTemplate> = listOf(
        TaskTemplate(
            title = "Play 3 games",
            description = "Play any three games with your partner.",
            gameType = null,
            targetCount = 3,
            taskType = "play_games",
        ),
        TaskTemplate(
            title = "Win 1 game",
            description = "Win any game against your partner.",
            gameType = null,
            targetCount = 1,
            taskType = "win_games",
        ),
        TaskTemplate(
            title = "Send a chat message",
            description = "Say something to your partner in chat.",
            gameType = null,
            targetCount = 1,
            taskType = "send_message",
        ),
        TaskTemplate(
            title = "Score 1000 in Quiz Duel",
            description = "Reach 1000 points in a Quiz Duel game.",
            gameType = GameType.QUIZ_DUEL,
            targetCount = 1000,
            taskType = "score_points",
        ),
        TaskTemplate(
            title = "Add a shared note",
            description = "Write a note for the two of you.",
            gameType = null,
            targetCount = 1,
            taskType = "add_note",
        ),
        TaskTemplate(
            title = "Win a Tic Tac Toe game",
            description = "Beat your partner once at Tic Tac Toe.",
            gameType = GameType.TIC_TAC_TOE,
            targetCount = 1,
            taskType = "win_game_type",
        ),
        TaskTemplate(
            title = "Play a Memory Match game",
            description = "Finish one game of Memory Match together.",
            gameType = GameType.MEMORY_MATCH,
            targetCount = 1,
            taskType = "play_game_type",
        ),
        TaskTemplate(
            title = "Keep the streak alive",
            description = "Play at least one game today to keep the streak going.",
            gameType = null,
            targetCount = 1,
            taskType = "streak",
        ),
    )

    /**
     * The daily challenge for [date] (yyyy-MM-dd). XP reward is
     * 50-150, derived deterministically with
     * [EconomyServerRules.derivedDailyXpAmount] (FNV-1a) so
     * migration_phase8 can enforce the same amount server-side;
     * template selection is unchanged.
     */
    fun challengeFor(date: String): DailyChallenge {
        val random = Random(seedFor(date))
        val template = CHALLENGES[random.nextInt(CHALLENGES.size)]
        // "challenge" is always a valid kind, so this never falls back.
        val xpReward = EconomyServerRules.derivedDailyXpAmount("challenge", date) ?: 50
        return DailyChallenge(
            id = "daily-$date",
            date = date,
            title = template.title,
            description = template.description,
            gameType = template.gameType,
            targetCount = template.targetCount,
            progress = 0,
            xpReward = xpReward,
            isDone = false,
        )
    }

    /**
     * Exactly three daily tasks for [date] (yyyy-MM-dd). XP reward
     * is 50-100 each, derived deterministically with
     * [EconomyServerRules.derivedDailyXpAmount] (FNV-1a) under the
     * same kind the claim sends ("task:daily-<date>-task-N"), so
     * migration_phase8 can enforce the same amount server-side;
     * the shuffle/template selection is unchanged.
     */
    fun tasksFor(date: String): List<DailyTask> {
        val random = Random(seedFor(date) + 1L)
        val picked = TASKS.shuffled(random).take(3)
        return picked.mapIndexed { index, template ->
            DailyTask(
                id = "daily-$date-task-${index + 1}",
                date = date,
                title = template.title,
                description = template.description,
                gameType = template.gameType,
                targetCount = template.targetCount,
                progress = 0,
                // The generated kind is always valid for its date,
                // so this never falls back.
                xpReward = EconomyServerRules.derivedDailyXpAmount(
                    "task:daily-$date-task-${index + 1}",
                    date,
                ) ?: 50,
                isDone = false,
                taskType = template.taskType,
            )
        }
    }

    private fun seedFor(date: String): Long = abs(date.hashCode().toLong())

    // ------------------------------------------------------------------
    // Game-finish -> daily progress (Phase 4 item 6).
    //
    // Until now nothing ever called DailyRepository.updateProgress: the
    // challenge/tasks on Home only ever showed 0 progress, while the
    // hearts claim buttons in HeartsViewModel paid out regardless. The
    // functions below are the single place that turns a finished game
    // into new progress values; GameViewModel.recordMatch calls
    // [applyGameFinished] once per recorded game and persists the
    // changed ids through the repository.
    //
    // Semantics (documented because the challenge templates carry no
    // machine-readable kind — the kind is inferred from the title):
    //  - "Win ..." challenge (gameType set): +1 per finished game of
    //    that type with a winner (any player's win counts: on one
    //    shared phone, and in online play, only the recording phone
    //    updates progress, so this is the pair's shared progress).
    //  - "Score ...", "Match ..." and "Claim ..." challenges: progress
    //    is the best single-game score so far (max of previous
    //    progress and the higher of the two players' scores), because
    //    the target is a score reached in one game, not a cumulative
    //    total across games.
    //  - "Play ..." challenge (gameType null): +1 per finished game.
    //  - Tasks are matched by their stable [DailyTask.taskType]:
    //    play_games +1, win_games +1 on any win, score_points best
    //    score in the task's game, win_game_type +1 on a win in the
    //    task's game, play_game_type +1 on any finish of the task's
    //    game. send_message / add_note / streak are not game events
    //    and never move here.
    // Progress is capped at the target: a challenge at its target is
    // done, and further games must not push the number past it.
    // ------------------------------------------------------------------

    /** One finished game, as seen by the daily-progress rules. */
    data class DailyGameEvent(
        val gameType: GameType,
        val winner: PlayerId?,
        val scoreOne: Int,
        val scoreTwo: Int,
    ) {
        /** The higher of the two players' scores in this game. */
        val bestScore: Int get() = maxOf(scoreOne, scoreTwo)
    }

    /** New progress values after one finished game, plus XP newly earned. */
    data class DailyProgressUpdate(
        val challenge: DailyChallenge,
        val tasks: List<DailyTask>,
        /**
         * XP of the challenge/tasks that flipped from not-done to done
         * in this game. This is REPORTED only: no XP write path exists
         * anywhere in the app yet (nothing ever writes Profile.xp and
         * level is hardcoded to 1), so this value is not banked — the
         * bankable reward for completing a daily item is the hearts
         * claim (15 / 5) through HeartsRepository.claimDaily.
         */
        val xpEarned: Int,
    )

    /** Progress the daily challenge reaches after [event]. */
    fun progressForChallenge(challenge: DailyChallenge, event: DailyGameEvent): Int {
        val title = challenge.title
        val next = when {
            challenge.gameType == null -> challenge.progress + 1
            event.gameType != challenge.gameType -> challenge.progress
            title.startsWith("Win") ->
                if (event.winner != null) challenge.progress + 1 else challenge.progress
            title.startsWith("Score") || title.startsWith("Match") || title.startsWith("Claim") ->
                maxOf(challenge.progress, event.bestScore)
            else -> challenge.progress
        }
        return next.coerceIn(0, challenge.targetCount)
    }

    /** Progress the daily task reaches after [event]. */
    fun progressForTask(task: DailyTask, event: DailyGameEvent): Int {
        val next = when (task.taskType) {
            "play_games" -> task.progress + 1
            "win_games" -> if (event.winner != null) task.progress + 1 else task.progress
            "score_points" ->
                if (event.gameType == task.gameType) maxOf(task.progress, event.bestScore)
                else task.progress
            "win_game_type" ->
                if (event.winner != null && event.gameType == task.gameType) task.progress + 1
                else task.progress
            "play_game_type" ->
                if (event.gameType == task.gameType) task.progress + 1 else task.progress
            else -> task.progress
        }
        return next.coerceIn(0, task.targetCount)
    }

    /** Applies one finished game to today's challenge and tasks. */
    fun applyGameFinished(
        challenge: DailyChallenge,
        tasks: List<DailyTask>,
        event: DailyGameEvent,
    ): DailyProgressUpdate {
        val newChallengeProgress = progressForChallenge(challenge, event)
        val newChallenge = challenge.copy(
            progress = newChallengeProgress,
            isDone = newChallengeProgress >= challenge.targetCount,
        )
        val newTasks = tasks.map { task ->
            val progress = progressForTask(task, event)
            task.copy(progress = progress, isDone = progress >= task.targetCount)
        }
        var xpEarned = 0
        if (!challenge.isDone && newChallenge.isDone) xpEarned += challenge.xpReward
        tasks.zip(newTasks).forEach { (old, new) ->
            if (!old.isDone && new.isDone) xpEarned += new.xpReward
        }
        return DailyProgressUpdate(newChallenge, newTasks, xpEarned)
    }
}

/**
 * Rotation / process-death snapshots for game boards (Phase 4 item 9).
 *
 * Game screens hold their engine state in Compose `remember`, which is
 * lost when the activity is recreated (rotation) and when the process
 * dies. Each board below encodes to one short String that
 * `rememberSaveable` can persist; decoding returns null for any
 * malformed input, so a corrupt snapshot restarts the game instead of
 * crashing it. Winner/draw fields are NOT stored: every screen derives
 * them with `engine.winner(state)` / `engine.isDraw(state)` from the
 * board, so a decoded board recomputes them identically.
 *
 * Lives in this file (rather than next to the screens) because this is
 * the standalone-testable util file: the round-trip is covered by
 * unit tests, and the screens only call encode/decode.
 */
object GameBoardSnapshot {

    private fun playerChar(player: PlayerId?): Char = when (player) {
        PlayerId.ONE -> '1'
        PlayerId.TWO -> '2'
        null -> '.'
    }

    private fun playerFromChar(ch: Char): PlayerId? = when (ch) {
        '1' -> PlayerId.ONE
        '2' -> PlayerId.TWO
        '.' -> null
        else -> null
    }

    private fun encodeCells(cells: List<PlayerId?>): String =
        cells.joinToString("") { playerChar(it).toString() }

    private fun decodeCells(raw: String, expected: Int): List<PlayerId?>? {
        if (raw.length != expected) return null
        if (raw.any { it != '.' && it != '1' && it != '2' }) return null
        // '.' is a legal empty cell, so map explicitly instead of
        // using playerFromChar with an elvis (which would mistake an
        // empty cell for malformed input).
        return raw.map {
            when (it) {
                '1' -> PlayerId.ONE
                '2' -> PlayerId.TWO
                else -> null
            }
        }
    }

    private fun splitOrNull(raw: String, prefix: String, parts: Int): List<String>? {
        if (!raw.startsWith(prefix)) return null
        val rest = raw.removePrefix(prefix).split(":")
        if (rest.size != parts) return null
        return rest
    }

    fun encodeTicTacToe(state: TicTacToeState): String =
        "ttt:${encodeCells(state.board)}:${playerChar(state.currentPlayer)}"

    fun decodeTicTacToe(raw: String): TicTacToeState? {
        val parts = splitOrNull(raw, "ttt:", 2) ?: return null
        val board = decodeCells(parts[0], 9) ?: return null
        val current = playerFromChar(parts[1].singleOrNull() ?: return null) ?: return null
        return TicTacToeState(board = board, currentPlayer = current)
    }

    fun encodeConnectFour(state: ConnectFourState): String =
        "c4:${encodeCells(state.board.flatten())}:${playerChar(state.currentPlayer)}"

    fun decodeConnectFour(raw: String): ConnectFourState? {
        val parts = splitOrNull(raw, "c4:", 2) ?: return null
        val flat = decodeCells(parts[0], ConnectFourState.ROWS * ConnectFourState.COLUMNS)
            ?: return null
        val current = playerFromChar(parts[1].singleOrNull() ?: return null) ?: return null
        val board = flat.chunked(ConnectFourState.COLUMNS)
        return ConnectFourState(board = board, currentPlayer = current)
    }

    fun encodeGomoku(state: GomokuState): String =
        "gom:${encodeCells(state.board.flatten())}:${playerChar(state.currentPlayer)}"

    fun decodeGomoku(raw: String): GomokuState? {
        val parts = splitOrNull(raw, "gom:", 2) ?: return null
        val flat = decodeCells(parts[0], GomokuState.SIZE * GomokuState.SIZE) ?: return null
        val current = playerFromChar(parts[1].singleOrNull() ?: return null) ?: return null
        return GomokuState(board = flat.chunked(GomokuState.SIZE), currentPlayer = current)
    }

    fun encodeReversi(state: ReversiState): String =
        "rev:${encodeCells(state.board.flatten())}:${playerChar(state.currentPlayer)}:${state.consecutivePasses}"

    fun decodeReversi(raw: String): ReversiState? {
        val parts = splitOrNull(raw, "rev:", 3) ?: return null
        val flat = decodeCells(parts[0], 64) ?: return null
        val current = playerFromChar(parts[1].singleOrNull() ?: return null) ?: return null
        val passes = parts[2].toIntOrNull() ?: return null
        return ReversiState(
            board = flat.chunked(8),
            currentPlayer = current,
            consecutivePasses = passes,
        )
    }

    private fun encodeBools(cells: List<List<Boolean>>): String =
        cells.flatten().joinToString("") { if (it) "1" else "0" }

    private fun decodeBools(raw: String, expected: Int): List<Boolean>? {
        if (raw.length != expected) return null
        if (raw.any { it != '0' && it != '1' }) return null
        return raw.map { it == '1' }
    }

    fun encodeDotsAndBoxes(state: DotsAndBoxesState): String =
        "dab:${encodeBools(state.hLines)}:${encodeBools(state.vLines)}:" +
            "${encodeCells(state.boxes.flatten())}:${playerChar(state.currentPlayer)}:" +
            "${state.scoreOne},${state.scoreTwo}"

    fun decodeDotsAndBoxes(raw: String): DotsAndBoxesState? {
        val parts = splitOrNull(raw, "dab:", 5) ?: return null
        val hFlat = decodeBools(parts[0], 20) ?: return null
        val vFlat = decodeBools(parts[1], 20) ?: return null
        val boxesFlat = decodeCells(parts[2], 16) ?: return null
        val current = playerFromChar(parts[3].singleOrNull() ?: return null) ?: return null
        val scores = parts[4].split(",")
        if (scores.size != 2) return null
        val scoreOne = scores[0].toIntOrNull() ?: return null
        val scoreTwo = scores[1].toIntOrNull() ?: return null
        return DotsAndBoxesState(
            hLines = hFlat.chunked(4),
            vLines = vFlat.chunked(5),
            boxes = boxesFlat.chunked(4),
            currentPlayer = current,
            scoreOne = scoreOne,
            scoreTwo = scoreTwo,
        )
    }

    private fun pieceChar(piece: CheckerPiece?): Char = when (piece) {
        CheckerPiece.ONE -> '1'
        CheckerPiece.ONE_KING -> 'K'
        CheckerPiece.TWO -> '2'
        CheckerPiece.TWO_KING -> 'k'
        null -> '.'
    }

    fun encodeCheckers(state: CheckersState): String {
        val board = state.board.flatten().joinToString("") { pieceChar(it).toString() }
        val must = state.mustContinueFrom?.let { "${it.first},${it.second}" } ?: "-"
        return "chk:$board:${playerChar(state.currentPlayer)}:$must"
    }

    fun decodeCheckers(raw: String): CheckersState? {
        val parts = splitOrNull(raw, "chk:", 3) ?: return null
        if (parts[0].length != 64) return null
        if (parts[0].any { it != '.' && it != '1' && it != 'K' && it != '2' && it != 'k' }) return null
        val flat = parts[0].map {
            when (it) {
                '1' -> CheckerPiece.ONE
                'K' -> CheckerPiece.ONE_KING
                '2' -> CheckerPiece.TWO
                'k' -> CheckerPiece.TWO_KING
                else -> null
            }
        }
        val current = playerFromChar(parts[1].singleOrNull() ?: return null) ?: return null
        val must = if (parts[2] == "-") {
            null
        } else {
            val coords = parts[2].split(",")
            if (coords.size != 2) return null
            val row = coords[0].toIntOrNull() ?: return null
            val col = coords[1].toIntOrNull() ?: return null
            row to col
        }
        return CheckersState(
            board = flat.chunked(8),
            currentPlayer = current,
            mustContinueFrom = must,
        )
    }

    fun encodeMemoryMatch(state: MemoryMatchState): String {
        val ids = state.cards.joinToString(",") { it.id.toString() }
        // Pair ids 0..9 encode as one char; anything else encodes as
        // '?' so decode rejects the snapshot instead of crashing.
        val pairs = state.cards.joinToString("") {
            if (it.pairId in 0..9) it.pairId.digitToChar().toString() else "?"
        }
        val faceUp = state.cards.joinToString("") { if (it.isFaceUp) "1" else "0" }
        val matched = state.cards.joinToString("") { if (it.isMatched) "1" else "0" }
        return "mem:$ids:$pairs:$faceUp:$matched:${playerChar(state.currentPlayer)}:" +
            "${state.scoreOne},${state.scoreTwo}"
    }

    fun decodeMemoryMatch(raw: String): MemoryMatchState? {
        val parts = splitOrNull(raw, "mem:", 6) ?: return null
        val ids = parts[0].split(",").map { it.toIntOrNull() ?: return null }
        val pairChars = parts[1]
        val faceUp = decodeBools(parts[2], ids.size) ?: return null
        val matched = decodeBools(parts[3], ids.size) ?: return null
        if (pairChars.length != ids.size) return null
        val current = playerFromChar(parts[4].singleOrNull() ?: return null) ?: return null
        val scores = parts[5].split(",")
        if (scores.size != 2) return null
        val scoreOne = scores[0].toIntOrNull() ?: return null
        val scoreTwo = scores[1].toIntOrNull() ?: return null
        val cards = ids.mapIndexed { index, id ->
            val pairId = pairChars[index].digitToIntOrNull() ?: return null
            MemoryCard(
                id = id,
                pairId = pairId,
                isFaceUp = faceUp[index],
                isMatched = matched[index],
            )
        }
        return MemoryMatchState(
            cards = cards,
            currentPlayer = current,
            scoreOne = scoreOne,
            scoreTwo = scoreTwo,
        )
    }

    private fun rpsChar(choice: RpsChoice?): Char = when (choice) {
        RpsChoice.ROCK -> 'R'
        RpsChoice.PAPER -> 'P'
        RpsChoice.SCISSORS -> 'S'
        null -> '-'
    }

    private fun rpsFromChar(ch: Char): RpsChoice? = when (ch) {
        'R' -> RpsChoice.ROCK
        'P' -> RpsChoice.PAPER
        'S' -> RpsChoice.SCISSORS
        '-' -> null
        else -> null
    }

    fun encodeRockPaperScissors(state: RpsState): String =
        "rps:${state.scoreOne},${state.scoreTwo},${state.bestOf}:" +
            "${encodeCells(state.rounds)}:${rpsChar(state.lastChoiceOne)}"

    fun decodeRockPaperScissors(raw: String): RpsState? {
        val parts = splitOrNull(raw, "rps:", 3) ?: return null
        val nums = parts[0].split(",")
        if (nums.size != 3) return null
        val scoreOne = nums[0].toIntOrNull() ?: return null
        val scoreTwo = nums[1].toIntOrNull() ?: return null
        val bestOf = nums[2].toIntOrNull() ?: return null
        val roundsRaw = parts[1]
        if (roundsRaw.any { it != '.' && it != '1' && it != '2' }) return null
        val rounds = roundsRaw.map {
            when (it) {
                '1' -> PlayerId.ONE
                '2' -> PlayerId.TWO
                else -> null
            }
        }
        val lastChar = parts[2].singleOrNull() ?: return null
        // '-' is a legal value (no last choice yet); anything outside
        // R/P/S/- is malformed input and must be rejected.
        if (lastChar !in listOf('R', 'P', 'S', '-')) return null
        val last = rpsFromChar(lastChar)
        return RpsState(
            scoreOne = scoreOne,
            scoreTwo = scoreTwo,
            rounds = rounds,
            bestOf = bestOf,
            lastChoiceOne = last,
        )
    }

    fun encodeHangman(state: HangmanState): String =
        "han:${state.word}:${state.guessed.joinToString("")}:${state.wrongGuesses},${state.maxWrong}"

    fun decodeHangman(raw: String): HangmanState? {
        val parts = splitOrNull(raw, "han:", 3) ?: return null
        val word = parts[0]
        if (word.isEmpty() || word.any { !it.isLetter() }) return null
        val nums = parts[2].split(",")
        if (nums.size != 2) return null
        val wrong = nums[0].toIntOrNull() ?: return null
        val maxWrong = nums[1].toIntOrNull() ?: return null
        return HangmanState(
            word = word,
            guessed = parts[1].toSet(),
            wrongGuesses = wrong,
            maxWrong = maxWrong,
        )
    }

    fun encodeBingoCard(card: BingoCard): String =
        "bingo:${card.numbers.joinToString(",")}:${card.marked.joinToString(",")}"

    fun decodeBingoCard(raw: String): BingoCard? {
        val parts = splitOrNull(raw, "bingo:", 2) ?: return null
        val numbers = parts[0].split(",").map { it.toIntOrNull() ?: return null }
        if (numbers.size != 25) return null
        val marked = if (parts[1].isEmpty()) {
            emptySet()
        } else {
            parts[1].split(",").map { it.toIntOrNull() ?: return null }.toSet()
        }
        return runCatching { BingoCard(numbers = numbers, marked = marked) }.getOrNull()
    }


    // ------------------------------------------------------------------
    // Phase 3 (programme v2) item 1: the five boards that used to lose
    // their state on rotation / process death — Sea Battle, Couple
    // Quiz, Draw and Guess, Reaction and Word Duel.
    //
    // Unlike the ten boards above, these screens keep their local game
    // in several fields (board + phase + scores + round + selections),
    // so each snapshot below is one holder data class carrying the
    // FULL local state, encoded to one String for rememberSaveable.
    // In ONLINE mode the move list stays the source of truth: the
    // screens keep folding online moves into their separate online
    // state (Sea Battle folds into BattleshipBoard.state, exactly as
    // Tic Tac Toe folds into its saved board), so a restored snapshot
    // never fights the fold — it only preserves the local game and
    // the shared display fields until the fold replays.
    //
    // Timer choices (restore never resurrects a stale running clock):
    //  - Draw and Guess: the local countdown restores PAUSED
    //    (timerRunning = false) with the seconds left preserved; the
    //    screen shows a Resume button. An in-progress stroke is
    //    merged into the finished strokes instead of being dropped.
    //  - Reaction: a round saved in READY or GO restores to WAITING
    //    (ready to start the attempt again, same attempt player,
    //    scores and round winners kept); the green timestamp is not
    //    stored at all, so no reaction time can be measured against
    //    a pre-rotation clock. botPlaying restores false.
    //  - Word Duel: botThinking restores false (the bot effect
    //    re-runs on restore when it is the bot's round).
    // Free text (guess, message, custom dare) is Base64url-encoded so
    // it can never break the colon/comma format, capped at 2000 chars
    // on encode so one field cannot blow the saved-state bundle.
    // ------------------------------------------------------------------

    private fun boolChar(value: Boolean): Char = if (value) '1' else '0'

    private fun boolFromChar(ch: Char): Boolean? = when (ch) {
        '1' -> true
        '0' -> false
        else -> null
    }

    /** Parses exactly [count] comma-separated ints, or null. */
    private fun parseInts(raw: String, count: Int): List<Int>? {
        val parts = raw.split(",")
        if (parts.size != count) return null
        return parts.map { it.toIntOrNull() ?: return null }
    }

    /** Parses a comma-separated int list; empty string means empty list. */
    private fun parseIntList(raw: String): List<Int>? {
        if (raw.isEmpty()) return emptyList()
        return raw.split(",").map { it.toIntOrNull() ?: return null }
    }

    private fun encodeText(text: String): String =
        "t" + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(text.take(2000).toByteArray(Charsets.UTF_8))

    private fun decodeText(raw: String): String? {
        if (!raw.startsWith("t") || raw.length > 4000) return null
        val bytes = runCatching {
            Base64.getUrlDecoder().decode(raw.drop(1))
        }.getOrNull() ?: return null
        return String(bytes, Charsets.UTF_8)
    }

    // ---- Sea Battle ---------------------------------------------------

    enum class BattleshipPhase { PLACING_ONE, PLACING_TWO, FIRING }

    /** Full local Sea Battle state: engine board plus screen phase/scores. */
    data class BattleshipBoard(
        val state: BattleshipState = BattleshipState(),
        val phase: BattleshipPhase = BattleshipPhase.PLACING_ONE,
        val placingIndex: Int = 0,
        val horizontal: Boolean = true,
        val lastShot: ShotResult? = null,
        val scoreOne: Int = 0,
        val scoreTwo: Int = 0,
    )

    private fun encodeShots(shots: Set<Pair<Int, Int>>): String =
        (0 until 100).joinToString("") { index ->
            if ((index / 10 to index % 10) in shots) "1" else "0"
        }

    private fun decodeShots(raw: String): Set<Pair<Int, Int>>? {
        val bits = decodeBools(raw, 100) ?: return null
        return bits.mapIndexedNotNull { index, shot ->
            if (shot) index / 10 to index % 10 else null
        }.toSet()
    }

    private fun encodeShips(ships: List<PlacedShip>): String =
        ships.joinToString("|") { ship ->
            "${ship.type.ordinal},${ship.row},${ship.col},${boolChar(ship.horizontal)}"
        }

    private fun decodeShips(raw: String): List<PlacedShip>? {
        if (raw.isEmpty()) return emptyList()
        val entries = raw.split("|")
        if (entries.size > ShipType.entries.size) return null
        val ships = entries.map { entry ->
            val nums = parseInts(entry, 4) ?: return null
            val type = ShipType.entries.getOrNull(nums[0]) ?: return null
            val horizontal = when (nums[3]) {
                1 -> true
                0 -> false
                else -> return null
            }
            PlacedShip(type, nums[1], nums[2], horizontal)
        }
        // A partial fleet is legal mid-placement; duplicates, ships off
        // the board and overlaps are not.
        if (ships.map { it.type }.toSet().size != ships.size) return null
        val cells = ships.flatMap { it.cells() }
        if (cells.any { (row, col) -> row !in 0..9 || col !in 0..9 }) return null
        if (cells.toSet().size != cells.size) return null
        return ships
    }

    fun encodeBattleship(board: BattleshipBoard): String =
        "bat:${encodeShots(board.state.shotsOne)}:${encodeShots(board.state.shotsTwo)}:" +
            "${encodeShips(board.state.shipsOne)}:${encodeShips(board.state.shipsTwo)}:" +
            "${playerChar(board.state.currentPlayer)}:${playerChar(board.state.winner)}:" +
            "${board.phase.ordinal},${board.placingIndex},${boolChar(board.horizontal)}," +
            "${board.lastShot?.ordinal ?: -1},${board.scoreOne},${board.scoreTwo}"

    fun decodeBattleship(raw: String): BattleshipBoard? {
        val parts = splitOrNull(raw, "bat:", 7) ?: return null
        val shotsOne = decodeShots(parts[0]) ?: return null
        val shotsTwo = decodeShots(parts[1]) ?: return null
        val shipsOne = decodeShips(parts[2]) ?: return null
        val shipsTwo = decodeShips(parts[3]) ?: return null
        val current = playerFromChar(parts[4].singleOrNull() ?: return null) ?: return null
        val winnerChar = parts[5].singleOrNull() ?: return null
        if (winnerChar !in listOf('1', '2', '.')) return null
        val winner = playerFromChar(winnerChar)
        val nums = parseInts(parts[6], 6) ?: return null
        val phase = BattleshipPhase.entries.getOrNull(nums[0]) ?: return null
        if (nums[1] !in 0 until ShipType.entries.size) return null
        val horizontal = when (nums[2]) {
            1 -> true
            0 -> false
            else -> return null
        }
        val lastShot = if (nums[3] == -1) null
            else ShotResult.entries.getOrNull(nums[3]) ?: return null
        if (nums[4] !in 0..1000 || nums[5] !in 0..1000) return null
        val state = BattleshipState(
            shotsOne = shotsOne,
            shotsTwo = shotsTwo,
            shipsOne = shipsOne,
            shipsTwo = shipsTwo,
            currentPlayer = current,
            winner = winner,
        )
        // The stored winner must agree with the board, or the snapshot
        // is corrupt and the game restarts instead of showing a
        // finished board that never finished.
        if (BattleshipEngine().winner(state) != winner) return null
        return BattleshipBoard(
            state = state,
            phase = phase,
            placingIndex = nums[1],
            horizontal = horizontal,
            lastShot = lastShot,
            scoreOne = nums[4],
            scoreTwo = nums[5],
        )
    }

    // ---- Couple Quiz --------------------------------------------------

    enum class CoupleSubMode { QUIZ, TRUTH_DARE }
    enum class CoupleQuizPhase { PLAYER_ONE, PLAYER_TWO }

    /**
     * Full local Couple Quiz state. Questions are stored as bank ids
     * (the screen maps them back to CoupleQuizBank entries), so the
     * same ten questions come back after rotation instead of a fresh
     * shuffle that no longer matches the saved answers.
     */
    data class CoupleQuizBoard(
        val subMode: CoupleSubMode = CoupleSubMode.QUIZ,
        val questionIds: List<Int> = emptyList(),
        val index: Int = 0,
        val answersOne: List<Int> = emptyList(),
        val answersTwo: List<Int> = emptyList(),
        val phase: CoupleQuizPhase = CoupleQuizPhase.PLAYER_ONE,
        val scoreOne: Int = 0,
        val scoreTwo: Int = 0,
        val quizDone: Boolean = false,
        val cardFilter: CardKind? = null,
        val cardIndex: Int = 0,
        val revealed: Boolean = false,
        val customDare: String = "",
    )

    fun encodeCoupleQuiz(board: CoupleQuizBoard): String =
        "cqz:${board.subMode.ordinal}:${board.questionIds.joinToString(",")}:" +
            "${board.index},${board.phase.ordinal},${board.scoreOne},${board.scoreTwo}," +
            "${boolChar(board.quizDone)}:" +
            "${board.answersOne.joinToString(",")}:${board.answersTwo.joinToString(",")}:" +
            "${board.cardFilter?.ordinal ?: -1},${board.cardIndex},${boolChar(board.revealed)}:" +
            encodeText(board.customDare)

    fun decodeCoupleQuiz(raw: String): CoupleQuizBoard? {
        val parts = splitOrNull(raw, "cqz:", 7) ?: return null
        val subMode = CoupleSubMode.entries.getOrNull(parts[0].toIntOrNull() ?: return null)
            ?: return null
        val questionIds = parseIntList(parts[1]) ?: return null
        if (questionIds.isEmpty() || questionIds.size > CoupleQuizBank.questions.size) return null
        if (questionIds.toSet().size != questionIds.size) return null
        val questions = questionIds.map { id ->
            CoupleQuizBank.questions.firstOrNull { it.id == id } ?: return null
        }
        val nums = parseInts(parts[2], 5) ?: return null
        val index = nums[0]
        if (index !in questions.indices) return null
        val phase = CoupleQuizPhase.entries.getOrNull(nums[1]) ?: return null
        if (nums[2] !in 0..questions.size || nums[3] !in 0..questions.size) return null
        val quizDone = when (nums[4]) {
            1 -> true
            0 -> false
            else -> return null
        }
        val answersOne = parseIntList(parts[3]) ?: return null
        val answersTwo = parseIntList(parts[4]) ?: return null
        // Answer flow invariant: player ONE answers first each
        // question, so answersOne is answersTwo or one ahead, and the
        // phase/index must agree with how many answers exist.
        val flowOk = if (quizDone) {
            answersOne.size == questions.size && answersTwo.size == questions.size
        } else if (phase == CoupleQuizPhase.PLAYER_ONE) {
            answersOne.size == index && answersTwo.size == index
        } else {
            answersOne.size == index + 1 && answersTwo.size == index
        }
        if (!flowOk) return null
        val choicesOk = answersOne.withIndex().all { (i, choice) ->
            choice in questions[i].options.indices
        } && answersTwo.withIndex().all { (i, choice) ->
            choice in questions[i].options.indices
        }
        if (!choicesOk) return null
        val cardNums = parseInts(parts[5], 3) ?: return null
        val cardFilter = if (cardNums[0] == -1) null
            else CardKind.entries.getOrNull(cardNums[0]) ?: return null
        if (cardNums[1] !in 0..1000) return null
        val revealed = when (cardNums[2]) {
            1 -> true
            0 -> false
            else -> return null
        }
        val customDare = decodeText(parts[6]) ?: return null
        return CoupleQuizBoard(
            subMode = subMode,
            questionIds = questionIds,
            index = index,
            answersOne = answersOne,
            answersTwo = answersTwo,
            phase = phase,
            scoreOne = nums[2],
            scoreTwo = nums[3],
            quizDone = quizDone,
            cardFilter = cardFilter,
            cardIndex = cardNums[1],
            revealed = revealed,
            customDare = customDare,
        )
    }

    // ---- Draw and Guess -----------------------------------------------

    /**
     * Full local Draw and Guess state. Strokes reuse the online
     * stroke type (points normalised to 0..1000, ARGB colour, width)
     * so the same drawing renders at any canvas size after rotation.
     */
    data class DrawAndGuessBoard(
        val word: String,
        val strokes: List<DrawAndGuessEngine.DrawOnlineStroke> = emptyList(),
        val currentStroke: DrawAndGuessEngine.DrawOnlineStroke? = null,
        val brushColorArgb: Int = -16777216, // Color.Black
        val brushSize: Float = 8f,
        val guess: String = "",
        val timeLeft: Int = 60,
        val round: Int = 1,
        val scoreOne: Int = 0,
        val scoreTwo: Int = 0,
        val message: String = "",
        val roundOver: Boolean = false,
        val timerRunning: Boolean = true,
    )

    /**
     * Downsamples a stroke to at most 250 points for the snapshot: a
     * long drag can produce thousands of points, and the saved-state
     * bundle is size-limited. 250 points render visually identical.
     */
    private fun snapshotPoints(
        points: List<Pair<Float, Float>>,
    ): List<Pair<Int, Int>> {
        if (points.isEmpty()) return emptyList()
        val step = maxOf(1, points.size / 250)
        val picked = points.filterIndexed { index, _ -> index % step == 0 }
            .map { (x, y) ->
                x.roundToInt().coerceIn(0, 1000) to y.roundToInt().coerceIn(0, 1000)
            }
        val last = points.last().let { (x, y) ->
            x.roundToInt().coerceIn(0, 1000) to y.roundToInt().coerceIn(0, 1000)
        }
        return if (picked.lastOrNull() == last) picked else picked + last
    }

    private fun encodeStroke(stroke: DrawAndGuessEngine.DrawOnlineStroke): String {
        val points = snapshotPoints(stroke.points)
            .joinToString("-") { (x, y) -> "$x.$y" }
        return "${stroke.colorArgb},${(stroke.width * 10).roundToInt()},$points"
    }

    private fun decodeStroke(raw: String): DrawAndGuessEngine.DrawOnlineStroke? {
        val fields = raw.split(",", limit = 3)
        if (fields.size != 3) return null
        val colorArgb = fields[0].toIntOrNull() ?: return null
        val widthTenths = fields[1].toIntOrNull() ?: return null
        if (widthTenths !in 10..300) return null
        if (fields[2].isEmpty()) return null
        val pointParts = fields[2].split("-")
        if (pointParts.size > 251) return null
        val points = pointParts.map { part ->
            val coords = part.split(".")
            if (coords.size != 2) return null
            val x = coords[0].toIntOrNull() ?: return null
            val y = coords[1].toIntOrNull() ?: return null
            if (x !in 0..1000 || y !in 0..1000) return null
            x.toFloat() to y.toFloat()
        }
        return DrawAndGuessEngine.DrawOnlineStroke(
            points = points,
            colorArgb = colorArgb,
            width = widthTenths / 10f,
        )
    }

    fun encodeDrawAndGuess(board: DrawAndGuessBoard): String =
        "dag:${board.word}:" +
            "${board.strokes.take(200).joinToString("|") { encodeStroke(it) }}:" +
            "${board.currentStroke?.let { encodeStroke(it) } ?: "-"}:" +
            "${board.brushColorArgb},${(board.brushSize * 10).roundToInt()}:" +
            "${encodeText(board.guess)}:" +
            "${board.timeLeft},${board.round},${board.scoreOne},${board.scoreTwo}:" +
            "${encodeText(board.message)}:" +
            "${boolChar(board.roundOver)},${boolChar(board.timerRunning)}"

    fun decodeDrawAndGuess(raw: String): DrawAndGuessBoard? {
        val parts = splitOrNull(raw, "dag:", 8) ?: return null
        val word = parts[0]
        if (word !in DrawWordBank.words) return null
        val strokes = if (parts[1].isEmpty()) {
            emptyList()
        } else {
            val entries = parts[1].split("|")
            if (entries.size > 200) return null
            entries.map { decodeStroke(it) ?: return null }
        }
        val currentStroke = if (parts[2] == "-") null
            else decodeStroke(parts[2]) ?: return null
        val brush = parseInts(parts[3], 2) ?: return null
        if (brush[1] !in 10..300) return null
        val guess = decodeText(parts[4]) ?: return null
        val nums = parseInts(parts[5], 4) ?: return null
        if (nums[0] !in 0..60 || nums[1] !in 1..4) return null
        if (nums[2] !in 0..100000 || nums[3] !in 0..100000) return null
        val message = decodeText(parts[6]) ?: return null
        val flags = parts[7].split(",")
        if (flags.size != 2) return null
        val roundOver = boolFromChar(flags[0].singleOrNull() ?: return null) ?: return null
        // The saved timer flag is validated but never restored as
        // running: the countdown restores paused (see header) and the
        // screen's Resume button restarts it from timeLeft.
        boolFromChar(flags[1].singleOrNull() ?: return null) ?: return null
        return DrawAndGuessBoard(
            word = word,
            // The in-progress stroke joins the finished strokes: the
            // drag that was drawing it ended with the rotation.
            strokes = if (currentStroke != null) strokes + currentStroke else strokes,
            currentStroke = null,
            brushColorArgb = brush[0],
            brushSize = brush[1] / 10f,
            guess = guess,
            timeLeft = nums[0],
            round = nums[1],
            scoreOne = nums[2],
            scoreTwo = nums[3],
            message = message,
            roundOver = roundOver,
            timerRunning = false,
        )
    }

    // ---- Reaction -----------------------------------------------------

    /** Full local Reaction state. The green timestamp is never stored. */
    data class ReactionBoard(
        val phase: ReactionPhase = ReactionPhase.WAITING,
        val roundWinners: List<PlayerId?> = emptyList(),
        val scoreOne: Int = 0,
        val scoreTwo: Int = 0,
        val attemptPlayer: PlayerId = PlayerId.ONE,
        val timeOneMs: Long? = null,
        val timeTwoMs: Long? = null,
        val lastTimeMs: Long? = null,
        val message: String = "Tap Start to begin round 1.",
        val botPlaying: Boolean = false,
    )

    fun encodeReaction(board: ReactionBoard): String =
        "rea:${board.phase.ordinal}:${encodeCells(board.roundWinners)}:" +
            "${playerChar(board.attemptPlayer)}:${board.scoreOne},${board.scoreTwo}:" +
            "${board.timeOneMs ?: -1},${board.timeTwoMs ?: -1},${board.lastTimeMs ?: -1}:" +
            "${encodeText(board.message)}:${boolChar(board.botPlaying)}"

    fun decodeReaction(raw: String): ReactionBoard? {
        val parts = splitOrNull(raw, "rea:", 7) ?: return null
        val phase = ReactionPhase.entries.getOrNull(parts[0].toIntOrNull() ?: return null)
            ?: return null
        if (parts[1].length > 500) return null
        if (parts[1].any { it != '.' && it != '1' && it != '2' }) return null
        val roundWinners = parts[1].map {
            when (it) {
                '1' -> PlayerId.ONE
                '2' -> PlayerId.TWO
                else -> null
            }
        }
        val attemptPlayer = playerFromChar(parts[2].singleOrNull() ?: return null)
            ?: return null
        val scores = parseInts(parts[3], 2) ?: return null
        // Scores are exactly the round-winner counts (finishRound
        // increments both together); anything else is corrupt.
        if (scores[0] != roundWinners.count { it == PlayerId.ONE }) return null
        if (scores[1] != roundWinners.count { it == PlayerId.TWO }) return null
        val times = parts[4].split(",")
        if (times.size != 3) return null
        val parsedTimes = times.map { token ->
            val value = token.toLongOrNull() ?: return null
            if (value == -1L) null
            else if (value in 0..3600000L) value
            else return null
        }
        val message = decodeText(parts[5]) ?: return null
        boolFromChar(parts[6].singleOrNull() ?: return null) ?: return null
        // READY/GO restore to WAITING (see header): the attempt starts
        // again from Start, with scores, winners and the attempt
        // player kept. The stale "wait for green" message goes too.
        val interrupted = phase == ReactionPhase.READY || phase == ReactionPhase.GO
        return ReactionBoard(
            phase = if (interrupted) ReactionPhase.WAITING else phase,
            roundWinners = roundWinners,
            scoreOne = scores[0],
            scoreTwo = scores[1],
            attemptPlayer = attemptPlayer,
            timeOneMs = parsedTimes[0],
            timeTwoMs = parsedTimes[1],
            lastTimeMs = parsedTimes[2],
            message = if (interrupted) {
                "Tap Start to continue round ${roundWinners.size + 1}."
            } else {
                message
            },
            botPlaying = false,
        )
    }

    // ---- Word Duel ----------------------------------------------------

    enum class WordSubMode { WORDLE, SCRAMBLE }

    /** Full local Word Duel state (both sub-modes). */
    data class WordDuelBoard(
        val subMode: WordSubMode = WordSubMode.WORDLE,
        val answer: String,
        val scrambleWord: String,
        val scrambled: String,
        val guess: String = "",
        val guesses: List<String> = emptyList(),
        val attempts: Int = 0,
        val round: Int = 1,
        val scoreOne: Int = 0,
        val scoreTwo: Int = 0,
        val message: String = "",
        val roundOver: Boolean = false,
        val botThinking: Boolean = false,
    )

    fun encodeWordDuel(board: WordDuelBoard): String =
        "wdu:${board.subMode.ordinal}:${board.answer}:${board.scrambleWord}:" +
            "${board.scrambled}:${encodeText(board.guess)}:" +
            "${board.guesses.joinToString(",")}:" +
            // Attempts cap at 100 on encode (scramble tries are
            // unlimited; past 6 they score 0 anyway) so a long
            // scramble can never encode into a corrupt snapshot.
            "${board.attempts.coerceAtMost(100)},${board.round},${board.scoreOne},${board.scoreTwo}:" +
            "${encodeText(board.message)}:" +
            "${boolChar(board.roundOver)},${boolChar(board.botThinking)}"

    fun decodeWordDuel(raw: String): WordDuelBoard? {
        val parts = splitOrNull(raw, "wdu:", 9) ?: return null
        val subMode = WordSubMode.entries.getOrNull(parts[0].toIntOrNull() ?: return null)
            ?: return null
        val answer = parts[1]
        if (answer.length != 5 || answer.any { !it.isLetter() }) return null
        val scrambleWord = parts[2]
        val scrambled = parts[3]
        if (scrambleWord.length !in 3..15 || scrambleWord.any { !it.isLetter() }) return null
        if (scrambled.length != scrambleWord.length ||
            scrambled.lowercase().toList().sorted() != scrambleWord.lowercase().toList().sorted()
        ) return null
        val guess = decodeText(parts[4]) ?: return null
        val guesses = if (parts[5].isEmpty()) emptyList() else parts[5].split(",")
        if (guesses.size > 6) return null
        if (guesses.any { it.length != 5 || it.any { ch -> !ch.isLetter() } }) return null
        val nums = parseInts(parts[6], 4) ?: return null
        if (nums[0] !in 0..100 || nums[1] !in 1..6) return null
        if (nums[2] !in 0..100000 || nums[3] !in 0..100000) return null
        val message = decodeText(parts[7]) ?: return null
        val flags = parts[8].split(",")
        if (flags.size != 2) return null
        val roundOver = boolFromChar(flags[0].singleOrNull() ?: return null) ?: return null
        boolFromChar(flags[1].singleOrNull() ?: return null) ?: return null
        return WordDuelBoard(
            subMode = subMode,
            answer = answer,
            scrambleWord = scrambleWord,
            scrambled = scrambled,
            guess = guess,
            guesses = guesses,
            attempts = nums[0],
            round = nums[1],
            scoreOne = nums[2],
            scoreTwo = nums[3],
            message = message,
            roundOver = roundOver,
            // The bot effect re-runs on restore when it is the bot's
            // round; a restored "thinking" flag could otherwise leave
            // the input disabled with no bot ever moving.
            botThinking = false,
        )
    }

}
