package com.duoplay.app.core.util

import com.duoplay.app.domain.engine.BingoCard
import com.duoplay.app.domain.engine.CheckerPiece
import com.duoplay.app.domain.engine.CheckersState
import com.duoplay.app.domain.engine.ConnectFourState
import com.duoplay.app.domain.engine.DotsAndBoxesState
import com.duoplay.app.domain.engine.GomokuState
import com.duoplay.app.domain.engine.HangmanState
import com.duoplay.app.domain.engine.MemoryCard
import com.duoplay.app.domain.engine.MemoryMatchState
import com.duoplay.app.domain.engine.ReversiState
import com.duoplay.app.domain.engine.RpsChoice
import com.duoplay.app.domain.engine.RpsState
import com.duoplay.app.domain.engine.TicTacToeState
import com.duoplay.app.domain.model.DailyChallenge
import com.duoplay.app.domain.model.DailyTask
import com.duoplay.app.domain.model.GameType
import com.duoplay.app.domain.model.PlayerId
import kotlin.math.abs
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

    /** The daily challenge for [date] (yyyy-MM-dd). XP reward is 50-150. */
    fun challengeFor(date: String): DailyChallenge {
        val random = Random(seedFor(date))
        val template = CHALLENGES[random.nextInt(CHALLENGES.size)]
        val xpReward = 50 + random.nextInt(11) * 10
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

    /** Exactly three daily tasks for [date] (yyyy-MM-dd). XP reward is 50-100 each. */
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
                xpReward = 50 + random.nextInt(6) * 10,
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

}
