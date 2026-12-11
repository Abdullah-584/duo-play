# DuoPlay — Testing

## Standalone unit tests (run on this VM, 2026-12-09)

The pure-Kotlin layers (all 16 game engines, content banks, domain models,
streak/daily/invite-code utils) have no Android imports, so they compile and
run with standalone kotlinc + JUnit — no Gradle, no emulator, no Android SDK.

Toolchain: kotlinc 2.0.21 + JDK 17 at `~/.tt-tools/`
(`~/.tt-tools/jdk-17.0.21.1+2/bin/java`, `~/.tt-tools/kotlinc/bin/kotlinc`),
JUnit 4.13.2 at `~/.tt-tools/junit.jar`, Hamcrest 1.3 at
`~/.tt-tools/hamcrest.jar`, kotlinx-serialization 1.6.2 jars in
`~/gradle-dist/gradle-8.12/lib/` (needed because the domain models use
`@Serializable`), kotlinx-coroutines 1.6.4 in the same directory
(needed because the repository interfaces use `Flow` and the local live
repository uses `MutableSharedFlow`), and `javax.inject-1.jar` there
for the `@Inject` / `@Singleton` annotations on the local repository.

### Recipe (run from the project root)

```bash
export PATH=$HOME/.tt-tools/jdk-17.0.21.1+2/bin:$HOME/.tt-tools/kotlinc/bin:$PATH
export JAVA_HOME=$HOME/.tt-tools/jdk-17.0.21.1+2
SER_CP="$HOME/gradle-dist/gradle-8.12/lib/kotlinx-serialization-core-jvm-1.6.2.jar:$HOME/gradle-dist/gradle-8.12/lib/kotlinx-serialization-json-jvm-1.6.2.jar"
COR_CP="$HOME/gradle-dist/gradle-8.12/lib/kotlinx-coroutines-core-jvm-1.6.4.jar:$HOME/gradle-dist/gradle-8.12/lib/javax.inject-1.jar"
kotlinc -Xplugin=$HOME/.tt-tools/kotlinc/lib/kotlinx-serialization-compiler-plugin.jar \
  -cp "$SER_CP:$COR_CP:$HOME/.tt-tools/junit.jar:$HOME/.tt-tools/hamcrest.jar" \
  -d /tmp/duoplay-test-out \
  $(find app/src/main/java/com/duoplay/app/domain app/src/main/java/com/duoplay/app/data/content app/src/main/java/com/duoplay/app/core/util -name "*.kt") \
  app/src/main/java/com/duoplay/app/data/repository/LocalLiveMatchRepository.kt \
  $(find app/src/test -name "*.kt")
CP="/tmp/duoplay-test-out:$SER_CP:$COR_CP:$HOME/.tt-tools/junit.jar:$HOME/.tt-tools/hamcrest.jar:$HOME/.tt-tools/kotlinc/lib/kotlin-stdlib.jar"
for cls in $(cd /tmp/duoplay-test-out && find . -name "*Test.class" | grep -v '\$' | sed 's|^\./||; s|/|.|g; s|\.class$||'); do
  java -cp "$CP" org.junit.runner.JUnitCore "$cls"
done
```

(The saved script is `/tmp/duoplay_test.sh` on the build VM only; it is not
part of the zip. It also prints a per-class line and a TOTAL count.)

### Result: 576/576 PASS, 0 failures (updated 2026-12-09 — all 15 remaining games wired for live play + simultaneous-collision handling)

| Test class | Tests |
|---|---|
| TicTacToeEngineTest | 16 |
| ConnectFourEngineTest | 14 |
| MemoryMatchEngineTest | 14 |
| RockPaperScissorsEngineTest | 15 |
| DotsAndBoxesEngineTest | 13 |
| GomokuEngineTest | 16 |
| BattleshipEngineTest | 16 |
| CheckersEngineTest | 16 |
| ReversiEngineTest | 12 |
| HangmanEngineTest | 14 |
| BingoEngineTest | 15 |
| DrawAndGuessEngineTest | 13 |
| ReactionEngineTest | 14 |
| CoupleQuizEngineTest | 10 |
| QuizDuelEngineTest | 13 |
| WordDuelEngineTest | 18 |
| ContentTest | 16 |
| StreakCalculatorTest | 18 |
| DailyChallengeEngineTest | 16 |
| PairingCodeTest | 8 |
| HeartsEngineTest | 20 |
| ThemeShopTest | 14 |
| TreatDareTest | 12 |
| StreakRestoreEngineTest | 15 |
| ScoreboardEngineTest | 13 |
| OnlineMatchSyncTest | 14 |
| OnlineMatchSyncUnorderedTest | 9 |
| SimultaneousSyncTest | 9 |
| OnlineSetupTest | 10 |
| LiveMoveSerializationTest | 5 |
| TicTacToeOnlineJsonTest | 4 |
| LocalLiveMatchRepositoryTest | 6 |
| OnlineMatchRecordTest | 13 |
| ConnectFourOnlineJsonTest | 7 |
| GomokuOnlineJsonTest | 7 |
| DotsAndBoxesOnlineTest | 6 |
| MemoryMatchOnlineTest | 10 |
| BattleshipOnlineTest | 9 |
| CheckersOnlineTest | 6 |
| ReversiOnlineTest | 9 |
| QuizDuelOnlineTest | 11 |
| WordDuelOnlineTest | 11 |
| RockPaperScissorsOnlineTest | 9 |
| HangmanDuelOnlineTest | 10 |
| BingoOnlineTest | 12 |
| DrawAndGuessOnlineTest | 11 |
| ReactionOnlineTest | 11 |
| CoupleQuizOnlineTest | 9 |
| OnlineCollisionTest | 7 |
| **Total** | **576** |

Each engine test covers win/scoring detection, draw (where applicable),
illegal-move rejection (state unchanged), bot-move legality, and new-game
reset, plus engine-specific cases (forced captures / multi-jump / kinging in
Checkers, fleet sinking in Battleship, seeded-shuffle determinism in Memory
Match, duplicate-letter handling in Word Duel). The Hearts tests cover
match earnings (win 10 / draw 3 / loss 1 / bot win 5), spend checks (never
below 0), streak bonuses (7 days 25, 30 days 100), theme prices and
buy/owned rules, custom-treat cost bounds (30–300), treat/dare status
transitions and the dare completion reward (10), streak-restore
eligibility/costs (50 then 100, max 2 per month), per-profile balance
parsing, and scoreboard wins/losses/win-rate/leader/weekly filtering.

The live-play tests cover the ordered-move state machine (duplicate
rejected, out-of-order buffered then applied in order, wrong-player and
stale rejected, buffered wrong-player move dropped on drain, own-move
echo deduped, turn alternation, next-sequence tracking), the unordered
variant (same player twice in a row accepted, out-of-order still
buffered, duplicates and stale still rejected, drain in unordered mode
applies the same-player buffered move), the simultaneous collector (both
submit resolves in player order, duplicate and late submissions ignored,
out-of-order rounds resolve independently, one player only does not
resolve, unknown player ignored), the setup envelope (same match id
gives the same seed, different ids give different seeds, JSON round-trip
with and without extra fields, malformed payloads return null), the LiveMove
snake_case serialisation round-trip, the Tic Tac Toe `{"cell":N}` JSON
round-trip plus malformed-payload rejection, the local live
repository (sequence ordering, duplicate-send dedupe, observe emitting
stored moves then live ones), and the one-row online record flow
(create + result update is one row with no extra draw, rematch is one
row per game, LOCAL/BOT still insert one row per game, result without
a start row falls back to insert, createOnlineMatch is idempotent).

The per-game online tests (138 tests) cover each game's payload JSON
round-trip (every legal move where the space is small enough to
enumerate: all 7 Connect Four columns, all 225 Gomoku cells, all 100
Battleship cells), malformed-payload rejection, shared-setup
determinism (same seed gives the same questions, word, board, cards
and draw order on both sides), simultaneous resolution (a round
resolves only with both submissions, duplicates ignored, out-of-order
rounds), and a full two-device simulation folding the same ordered
move list on both sides to identical state, scores and winner — plus a
replay-purity regression in every file (replaying the same list twice
returns identical results; a prefix replay plus the full replay never
double-counts). The collision tests (7) cover the simultaneous twin
case: an unseen stale twin is recognised, an already-applied or
buffered move is not, and both devices end up holding both moves.

### Bugs found and fixed during testing

1. **Bingo (real engine bug):** `isMarkedAt` compared cell indices against
   `marked`, which holds drawn *numbers* — fixed to check
   `numbers[index] in marked`. Fixed 5 failing tests.
2. **Word Duel (wrong test expectation):** the engine's feedback for
   `paper` vs `apple` is correct; the test expectation was corrected.
3. **Hearts local double-credit (real bug, found at assembly 2026-12-09):**
   the offline hearts balance was a single value shared by every profile
   id on the device, so awarding both players of a local game credited the
   same balance twice. Fixed by storing balances per profile id
   (`HeartsEngine.parseBalances` / `serializeBalances`, used by
   `PreferencesStore.getHeartsBalanceFor` / `setHeartsBalanceFor` and
   `LocalHeartsRepository`); a pre-existing single balance is kept as a
   fallback for profiles with no per-profile entry. 4 tests added.
4. **Online match wrote two matches rows (real bug, fixed 2026-12-09):**
   `createOnlineMatch` inserted the start row (no winner, 0-0) and
   `recordMatch` inserted the finished result as a second row, so Stats
   counted one extra draw per online game. Fixed with an update-result
   flow: `MatchRepository.updateMatchResult` upserts the row with the
   online match id (update when it exists, insert when it does not),
   `GameViewModel.recordMatch` updates that row in ONLINE mode and keeps
   inserting a fresh row in LOCAL/BOT mode, and `createOnlineMatch` is
   idempotent for the same match id in both implementations. 13 tests
   added (`OnlineMatchRecordTest`); the Supabase update path itself
   needs its first Gradle compile on a PC.
5. **Incremental live-move folding corrupts the board (real bug, found
   2026-12-09 while wiring Connect Four):** folding `onlineMoves` onto
   the current board re-applies old moves, and re-applying a Connect
   Four drop stacks another disc in the same column. Fixed by replaying
   the whole ordered move list from a fresh game on every `onlineMoves`
   change in all 16 screens. Regression tests in every online test file.
6. **Simultaneous moves could be lost (real race, fixed 2026-12-09):**
   when both devices picked the same next sequence at the same moment,
   each applied its own move first and the partner's twin arrived stale
   and was dropped, leaving the round waiting forever. Fixed in
   `GameViewModel`: in flexible mode an unseen stale twin is accepted
   into the move list (`OnlineMatchSync.isUnseenStaleMove`, plus a check
   that its id is not already in the list), and `sendOnlineMove` retries
   once with the fresh sequence when its own move goes stale between tap
   and send. 7 tests added (`OnlineCollisionTest`); the fix is
   unit-tested at the sync level only and has not been observed on two
   real devices yet.

### What the standalone run does NOT cover

Compose screens, Hilt wiring, Room, DataStore, Supabase repositories and
AdMob cannot compile with standalone kotlinc (they import AndroidX / Hilt /
Supabase). They need the first Gradle build on a PC with the Android SDK:
`./gradlew testDebugUnitTest` in Android Studio, then run the app on a
device/emulator. See `README.md` for the exact Gradle failures recorded on
this VM (wrapper download blocked by the egress proxy; local Gradle 8.12
daemon killed — "Could not receive a message from the daemon").

The one exception is `LocalLiveMatchRepository`, which has no Android
imports and is compiled and tested standalone (see the recipe above).
`SupabaseLiveMatchRepository`, the `GameViewModel` online wiring and
all 16 game screens' online wiring are NOT covered by the standalone
run: they need the Gradle build, and the two-device behaviour needs two
real devices (see the manual checklist in `README.md`, "Live online
play"). That includes the flexible-turn mode (`setOnlineTurnMode` /
`setOnlineTurn` in `GameViewModel`) and the simultaneous-collision
handling (stale twin acceptance in `applyRemoteMove`, stale send retry
in `sendOnlineMove`): only the underlying unordered sync variant,
`OnlineSetup`, `SimultaneousSync` and `isUnseenStaleMove` are covered
standalone. The same applies to the Supabase side of the one-row
record fix (`SupabaseMatchRepository.updateMatchResult` and the
idempotent `SupabaseLiveMatchRepository.createOnlineMatch`): only the
decision logic (`OnlineMatchRecorder`) and the in-memory upsert
behaviour are covered standalone.

## Manual checklist for the first PC run

1. App launches, onboarding completes, pairing screen creates a code and
   shows a QR code.
2. Each of the 16 games opens from Home, plays a full local 2-player game,
   shows the win/draw dialog, Rematch works, and the result appears in Stats.
3. Bot mode works for the 13 bot games; difficulty changes the bot's play.
4. Streak increments after one game per day; calendar shows the streak.
5. Notes: create, pin, checklist, delete. Chat: send a message.
6. Dark / light theme toggle in Settings applies everywhere.
7. With Supabase keys added: sign-up, pair two devices with one invite code,
   shared notes and chat sync.
8. Hearts: finish a game and check the winner's balance rises by 10 (5 vs
   Bot) and the loser's by 1; buy a theme in the Shop and check the balance
   drops, the theme applies everywhere and stays equipped after restart;
   send a treat with too few hearts and check it is refused; send a dare
   from Truth or Dare (20 hearts) and have the partner complete it for
   10 hearts; miss one day, then check the Streak screen offers a restore
   for 50 hearts and restores the streak from the missed day.
9. Online play (all 16 games wired): follow the manual
   2-device checklist in `README.md`, "Live online play", for Tic Tac
   Toe, then repeat it for at least one game of each kind — a flexible
   game (Dots and Boxes, extra turn), a simultaneous game (Rock Paper
   Scissors, both throw at once), and a setup game (Quiz Duel, same
   questions on both devices). Check Stats afterwards: exactly one
   matches row per online game, no extra draw.
