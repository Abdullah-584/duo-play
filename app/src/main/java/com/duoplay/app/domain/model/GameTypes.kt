package com.duoplay.app.domain.model

/** Game catalogue. No emojis anywhere. Titles and taglines are plain text. */
enum class GameType(
    val id: String,
    val title: String,
    val tagline: String,
    val minutes: Int,
    val supportsBot: Boolean,
    val supportsOnline: Boolean,
) {
    TIC_TAC_TOE("tic_tac_toe", "Tic Tac Toe", "Classic 3 in a row. Quick, tense, endless rematches.", 2, true, true),
    CONNECT_FOUR("connect_four", "Four in a Row", "Drop discs, connect four before your partner does.", 5, true, true),
    MEMORY_MATCH("memory_match", "Memory Match", "Same shuffled board for both. Most pairs wins.", 4, true, true),
    ROCK_PAPER_SCISSORS("rock_paper_scissors", "Rock Paper Scissors", "Best of 5. No skill, all nerve.", 2, true, true),
    QUIZ_DUEL("quiz_duel", "Quiz Duel", "Same 10 questions. Faster correct answers score more.", 5, true, true),
    WORD_DUEL("word_duel", "Word Duel", "Five-letter guessing rounds and word scrambles. 5 rounds.", 5, true, true),
    DOTS_AND_BOXES("dots_and_boxes", "Dots and Boxes", "Draw lines, claim boxes, steal the board.", 5, true, true),
    GOMOKU("gomoku", "Gomoku", "Five in a row on a 15 by 15 board.", 8, true, true),
    BATTLESHIP("battleship", "Sea Battle", "Place ships in secret, then hunt your partner's fleet.", 12, true, true),
    CHECKERS("checkers", "Checkers", "Jumps, kings and captures on the full 8 by 8 board.", 12, true, true),
    REVERSI("reversi", "Reversi", "Flip discs to your colour. Easy to learn, hard to win.", 10, true, true),
    HANGMAN_DUEL("hangman_duel", "Hangman Duel", "Pick a word, guess letters, swap roles. 5 rounds.", 5, true, true),
    BINGO_DUEL("bingo_duel", "Bingo Duel", "Live number draws for both. Line or full house wins.", 8, true, true),
    DRAW_AND_GUESS("draw_and_guess", "Draw and Guess", "Draw the word, your partner guesses in 60 seconds.", 8, false, true),
    REACTION_RACE("reaction_race", "Reaction Race", "Wait for green, tap first. Best of 7.", 2, false, true),
    COUPLE_QUIZ("couple_quiz", "Who Knows Me Best", "Couple quiz plus clean Truth or Dare for two.", 6, false, true);

    companion object {
        fun all(): List<GameType> = entries.toList()
        fun fromId(id: String): GameType? = entries.firstOrNull { it.id == id }
    }
}

enum class GameMode { LOCAL, ONLINE, BOT }

enum class BotDifficulty { EASY, MEDIUM, HARD }

enum class PlayerId {
    ONE, TWO;

    fun other(): PlayerId = if (this == ONE) TWO else ONE
}

data class MatchResult(
    val winner: PlayerId?,
    val isDraw: Boolean,
    val scoreOne: Int,
    val scoreTwo: Int,
)

data class GameSession(
    val gameType: GameType,
    val mode: GameMode,
    val difficulty: BotDifficulty = BotDifficulty.MEDIUM,
    val bestOf: Int = 3,
)
