# DuoPlay — Play Together

A native Kotlin Android app for two people: 16 mini-games you play live against
your partner, plus a daily streak, daily challenges, shared notes, in-pair chat,
a head-to-head scoreboard and a Hearts economy — earn hearts by playing, spend
them on themes, treats for your partner, dares and streak restores. Supabase
backend (Auth, Postgres, Realtime). Jetpack Compose + Material 3. No emojis in
the UI, no AI-generated images — only Material Symbols vector icons and game
boards drawn in code.

**Status: SOURCE ONLY. No APK or AAB was built on this machine — see
"Build it on your PC" below. Do not call this production-ready until it builds
and runs in Android Studio and you have added your own Supabase keys.**

## The 16 games (all fully playable)

| # | Game | Modes |
|---|---|---|
| 1 | Tic Tac Toe — 3x3, best of 3/5, rematch | Local, Bot, Online |
| 2 | Connect Four — 7x6, drop animation, win line | Local, Bot, Online |
| 3 | Memory Match Duel — same shuffled board for both, most pairs wins | Local, Bot, Online |
| 4 | Rock Paper Scissors — best of 5, countdown | Local, Bot, Online |
| 5 | Quiz Duel — 10 questions, same for both, faster correct = more points | Local, Bot, Online |
| 6 | Word Duel — Wordle-style + word scramble, 5 rounds | Local, Bot, Online |
| 7 | Dots and Boxes — claim boxes, extra turn on a claim | Local, Bot, Online |
| 8 | Gomoku — five in a row, 15x15 | Local, Bot, Online |
| 9 | Battleship — secret placement, hit / miss / sink, 10x10 | Local, Bot, Online |
| 10 | Checkers — forced captures, multi-jumps, kings | Local, Bot, Online |
| 11 | Reversi — disc flipping, valid-move hints | Local, Bot, Online |
| 12 | Hangman Duel — pick a word, guess letters, swap roles, 5 rounds | Local, Bot, Online |
| 13 | Bingo Duel — live draws for both, line / full house | Local, Bot, Online |
| 14 | Draw and Guess — draw on canvas, partner guesses in 60 seconds | Local, Online |
| 15 | Reaction Race — wait for green, tap first, best of 7 | Local, Online |
| 16 | Who Knows Me Best + Truth or Dare — couple quiz + clean daily deck | Local, Online |

Bot mode has Easy / Medium / Hard where the game allows it. Draw and Guess,
Reaction Race and Couple Quiz are human-vs-human only (a bot makes no sense
there). Every game engine is pure Kotlin in `domain/engine/` — no Android
imports — so the logic is unit-tested without an emulator.

## Live online play

All 16 games are wired end-to-end for live online play: in ONLINE mode a
move publishes a `LiveMove` to the `moves` table and the partner's moves
arrive over a Supabase Realtime channel and apply to the game. One
matches row is written per online game (see below).

**Per-game live status**

| Game | Mode | Payload |
|---|---|---|
| Tic Tac Toe | Strict | `{"cell":N}` |
| Connect Four | Strict | `{"column":N}` |
| Gomoku | Strict | `{"row":R,"col":C}` |
| Dots and Boxes | Flexible | `{"h":bool,"row":R,"col":C}` |
| Memory Match Duel | Flexible + setup | setup `{"type":"setup","seed":N,"pairs":8}`, flip `{"type":"flip","index":I}` |
| Battleship | Flexible + placement | place `{"type":"place","player":"ONE","ships":[...]}`, shot `{"type":"shot","row":R,"col":C}` |
| Checkers | Flexible | `{"fr":R,"fc":C,"tr":R,"tc":C}` |
| Reversi | Flexible | `{"row":R,"col":C}`, pass `{"type":"pass"}` |
| Rock Paper Scissors | Simultaneous | `{"type":"throw","player":"ONE","round":R,"choice":"ROCK"}` |
| Quiz Duel | Simultaneous + setup | setup `{"type":"setup","seed":N,"count":10}`, answer `{"type":"answer","player":"ONE","q":Q,"choice":C,"ms":M}` |
| Word Duel | Simultaneous + setup | setup `{"type":"setup","seed":N,"word":"...","scramble":"..."}`, guess `{"type":"guess","player":"ONE","round":R,"guess":"..."}` |
| Hangman Duel | Simultaneous + setup | setup `{"type":"setup","round":R,"word":"..."}`, guess `{"type":"guess","player":"TWO","round":R,"letter":"a"}` |
| Bingo Duel | Simultaneous + setup | setup `{"type":"setup","seed":N}`, draw `{"type":"draw","number":N}`, claim `{"type":"claim","kind":"line","player":1}` |
| Draw and Guess | Simultaneous + setup | setup `{"type":"setup","round":R,"word":"..."}`, stroke `{"type":"stroke","round":R,"points":[[x,y]]}`, guess `{"type":"guess","round":R,"text":"...","secondsLeft":N}` |
| Reaction Race | Simultaneous | go `{"type":"go","round":R,"delayMs":D}`, tap `{"type":"tap","round":R,"ms":243,"player":1}` |
| Couple Quiz | Simultaneous + setup | setup `{"type":"setup","seed":N,"count":10}`, answer `{"type":"answer","q":Q,"choice":C,"player":1}` |

Strict = turns alternate by sequence parity. Flexible = the same player
may move twice in a row (extra turn, multi-jump, pass); the screen
publishes the turn from its engine state. Simultaneous = both players
submit per round and the round resolves when both submissions arrive;
there is no turn. Setup = the host sends a setup envelope first so both
devices derive the same board, word, questions or cards from one seed.

**How it works**

- `domain/model/LiveMove.kt` — one row of the `moves` table (id, match_id,
  pair_id, player_id, move_json, sequence, created_at_epoch_ms). `move_json`
  is the game-specific payload as a JSON string; the transport never
  interprets it.
- `domain/engine/OnlineMatchSync.kt` — pure-Kotlin ordered-move state
  machine. Moves apply in sequence order only; an early move is buffered
  until the gap fills, a duplicate (including your own move echoed back
  through Realtime) is rejected, a stale or wrong-player move is rejected,
  and the turn alternates strictly. `nextSequence()` gives the sequence
  the next move must carry. The unordered variant
  (`applyIncoming(..., enforceTurn = false)`) keeps every ordering
  guarantee but skips the turn check, so the same player may move twice
  in a row — for games where the engine, not alternation, decides whose
  turn it is.
- `domain/engine/OnlineSetup.kt` — pure Kotlin. `seedForMatch(matchId)`
  derives the same deterministic seed on both devices (FNV-1a 64-bit
  hash of the match id, never `hashCode` or `Random`), and
  `buildSetupJson` / `parseSetupJson` build and read the setup envelope
  `{"type":"setup","seed":<long>,...}`. Engines that shuffle or deal seed
  their random source with it so both devices build the same board, card
  or question order.
- `domain/engine/SimultaneousSync.kt` — pure-Kotlin collector for
  simultaneous games. One submission per player per round; the round
  resolves when both are present, in player order, never arrival order.
  Duplicates and late submissions are ignored, rounds may arrive out of
  order and resolve independently. No sequence number, no turn check.
- `domain/repository/LiveMatchRepository` — `createOnlineMatch`,
  `sendMove`, `movesFor`, `observeMoves`, `endOnlineMatch`. Supabase
  implementation (`SupabaseLiveMatchRepository`, Realtime channel
  `duoplay-moves-<matchId>`, same re-read-and-dedupe pattern as chat) when
  keys are configured, in-memory implementation (`LocalLiveMatchRepository`)
  otherwise, selected at runtime in `AppModule`.
- `GameViewModel` — `startOnlineMatch(record)` / `stopOnlineMatch()`,
  `sendOnlineMove(moveJson, sequence, playerSlot)`, `onlineMoves` (every
  applied move, in sequence order), `incomingMove` (latest partner move),
  `onlineConnection` (OFFLINE / WAITING / CONNECTED / ERROR),
  `onlinePlayerSlot`, `onlineIsMyTurn`, `nextOnlineSequence()`, plus the
  flexible-turn mode: `setOnlineTurnMode(flexible)` (call before
  `startOnlineMatch`; `stopOnlineMatch` resets it to strict) and
  `setOnlineTurn(isMyTurn)` (the screen publishes the turn from its
  engine state after each fold; ignored in strict mode).
- **Replay from fresh, never fold onto current state.** On every
  `onlineMoves` change each screen replays the whole ordered move list
  from a fresh game and replaces its state. Re-applying a move is not a
  no-op in every engine (a Connect Four drop re-applied stacks another
  disc), so incremental folding corrupts the board. Replay also handles
  rejoining a match the partner already started.
- **Simultaneous-collision handling.** If both devices pick the same
  next sequence at the same moment, each applies its own move first and
  the partner's twin arrives stale. In flexible mode
  `GameViewModel` accepts such a twin into the move list when
  `OnlineMatchSync.isUnseenStaleMove` says its id was never seen, and
  `sendOnlineMove` retries once with the fresh sequence when its own
  move goes stale between tap and send (safe in strict mode: the retry
  still fails as wrong-player when it is not that player's turn).
  A genuinely duplicate move is never re-admitted.
- **One matches row per online game.** `createOnlineMatch` inserts the
  start row (idempotent for the same match id) and `recordMatch` writes
  the finished result into that same row via
  `MatchRepository.updateMatchResult` (upsert), so Stats counts no extra
  draw. LOCAL and BOT games still insert one fresh row each.

**Which games use which mode**

- STRICT (turns alternate by sequence parity; the screen does nothing
  special) — Tic Tac Toe, Connect Four, Gomoku.
- FLEXIBLE (unordered sync + `setOnlineTurnMode(true)` +
  `setOnlineTurn` after each fold) — Dots and Boxes (extra turn on a
  claim), Memory Match (a match keeps the turn), Battleship (a hit grants
  another shot), Checkers (a multi-jump keeps the turn), Reversi (a pass
  means the same player moves again). Memory Match also sends the setup
  envelope so both devices share the same shuffled board.
- SIMULTANEOUS (`SimultaneousSync` per round, no `OnlineMatchSync`) —
  Rock Paper Scissors (one throw per round), Reaction Race (one tap time
  per round), Quiz Duel, Word Duel, Hangman Duel, Bingo Duel, Draw and
  Guess, Couple Quiz (one answer per round). Hangman Duel and Bingo Duel
  also use the setup envelope so both devices derive the same word /
  card / draw order from the match id; Quiz Duel and Word Duel derive
  the same question / word order the same way.

**Adoption pattern for the next game (same as Tic Tac Toe, plus the
mode-specific step)**

1. Engine: add `moveToJson(move): String` and `moveFromJson(json): Move?`
   (return null for malformed payloads, never crash), following
   `TicTacToeEngine`.
2. Screen: in ONLINE mode, call `viewModel.startOnlineMatch(record)` on
   entry (and on rematch, with a fresh match id), replay the whole
   `onlineMoves` list from a fresh game on each change (never fold a
   move onto the current state — re-applying is not a no-op in every
   engine), and on a tap send
   `viewModel.sendOnlineMove(engine.moveToJson(move),
   viewModel.nextOnlineSequence(), state.currentPlayer)`. Gate taps on
   `onlineIsMyTurn` and an empty sync buffer when Supabase is configured;
   leave LOCAL and BOT modes untouched.
3. Flexible games only: call `viewModel.setOnlineTurnMode(true)` before
   `startOnlineMatch`, and after each fold call
   `viewModel.setOnlineTurn(state.currentPlayer == viewModel.onlinePlayerSlot.value)`
   so the turn follows the engine, not parity.
4. Simultaneous games only: keep one `SimultaneousSyncState` per match,
   send each submission as its own `LiveMove` (round index inside the
   payload), feed arrivals through `SimultaneousSync.submit`, and resolve
   the round when it returns `Resolved`.
5. Shared-setup games only (Memory Match, Hangman Duel, Bingo Duel, Quiz
   Duel, Word Duel): send `OnlineSetup.buildSetupJsonForMatch(matchId)`
   as the first move and build the board / word / questions from
   `OnlineSetup.parseSetupJson(it)?.seed` on both devices.
6. Tests: JSON round-trip plus malformed-payload rejection, in
   `app/src/test/java/com/duoplay/app/sync/`.

**Manual 2-device checklist (first PC run, needs Supabase keys)**

1. On device A and device B, sign in as two different users and pair with
   one invite code.
2. On both devices open Tic Tac Toe in ONLINE mode. Device A (player one)
   taps a cell: the mark appears on device B within a second, and the
   turn flips to B.
3. Tap through a full game: win, draw and rematch all stay in sync on
   both devices. Check Stats afterwards: exactly one matches row per
   game, no extra draw.
4. Turn off device B's network mid-game, tap on A, then reconnect B:
   B catches up from the stored moves (or shows the waiting state until
   it does).
5. With no Supabase keys, ONLINE mode on one device still plays: both
   players tap the same phone and moves flow through the local
   implementation (the "not configured" banner still shows, because a
   partner on another device cannot connect).

## Partner features

- **Pairing:** invite code (6 chars), QR code, or `duoplay://join/{code}` share
  link. One pair = one private room, no random strangers.
- **Realtime:** Supabase Realtime channels for moves, presence, match state;
  every move is stored in the `moves` table for replay. Live move sync is
  implemented (`LiveMatchRepository` + `OnlineMatchSync`) and all 16 games
  are wired end-to-end — see "Live online play" above.
- **Daily streak:** play at least 1 game together per day, calendar view,
  streak freeze, 8pm reminder toggle.
- **Daily challenge + 3 daily tasks:** new content every day, deterministic by
  date, XP and coins as rewards.
- **Shared notes:** private notes for the pair only, pinned notes, checklists,
  reminders. Love Notes appear on your partner's home screen.
- **Chat:** in-pair messages plus text-only quick reactions
  ("Love it", "Nice move", "Rematch?", "Good game").
- **Stats:** head-to-head wins, win rate, current leader, last 10 results,
  per-game stats, Weekly / Monthly / All-time views, hearts earned per
  match, milestones (7-day / 30-day streak, 100 games, first win in each
  game), XP, levels and badges for the pair.
- **Hearts economy:** earn hearts on every match — win vs partner 10, draw 3,
  loss 1, win vs Bot 5, Daily Challenge 15, each Daily Task 5, 7-day streak
  bonus 25, 30-day streak bonus 100. Hearts are per player, with a full
  earn/spend ledger; a balance can never go below 0 and every spend checks
  the balance first.
- **Themes Shop:** 8 real Material 3 colour themes applied app-wide and
  persisted per user — Midnight Navy free, Rose Blush 100, Ocean Teal 150,
  Forest Green 200, Sunset Gold 250, Lavender Dream 300, Crimson Love 400,
  Emerald Luxe 500 hearts.
- **Treats from your partner:** Coffee 50, Dessert 60, Movie Night 100,
  Favourite Meal 120, Relax Treat 150, Surprise Date 200, plus a Custom
  Treat (30–300 hearts). Your partner can Accept, Decline or Mark Done.
- **Give a Dare:** sending a dare costs 20 hearts (not refunded if
  declined); a completed dare earns your partner 10 hearts. Send from the
  Truth or Dare screen or the Treats and Dares screen.
- **Restore a streak:** if exactly 1 day was missed and it is within 48
  hours, restore it for 50 hearts (first restore in a month) or 100 hearts
  (second), max 2 restores per month. The streak restarts at 1 day from the
  missed day — the broken streak's old length is not retained anywhere, so
  it cannot be restored exactly. Ineligible restores show the reason
  instead of a button.
- **Profile / settings:** display name, dark / light / system theme,
  notification, sound and haptics toggles, sign out, Supabase status line.

## Project layout

```
DuoPlay/
  app/src/main/java/com/duoplay/app/
    core/theme/            Material 3 theme (navy #0B1E33, warm white, gold, coral)
    core/util/             StreakCalculator, DailyChallengeEngine, DateUtils, InviteCodeGenerator
    domain/model/          Profile, Pair, MatchRecord, Note, ChatMessage, Streak, Daily, GameTypes,
                           Hearts (transactions, treats, dares, streak restores, theme ownership),
                           LiveMove (one row of the moves table)
    domain/engine/         16 pure-Kotlin game engines + HeartsEngine, ThemeShop,
                           TreatCatalog, DareEngine, StreakRestoreEngine, ScoreboardEngine,
                           OnlineMatchSync (ordered-move state machine for live play),
                           OnlineSetup (deterministic setup seed + envelope),
                           SimultaneousSync (per-round collector for simultaneous games)
    domain/repository/     Repository interfaces (frozen API) + HeartsRepository
                           + LiveMatchRepository (live online moves)
    data/content/          QuizBank (201 questions), WordList (300 + 111), CoupleQuizBank (61),
                           TruthDareDeck (61 truth + 61 dare), DrawWordBank (122 words)
    data/local/            Room AppDatabase (v2: + heart_transactions, treat_requests,
                           dare_requests, streak_restores), DataStore PreferencesStore
    data/remote/           SupabaseConfig, SupabaseClientProvider
    data/repository/       Local (offline-first) + Supabase implementations, incl.
                           LocalHeartsRepository / SupabaseHeartsRepository,
                           LocalLiveMatchRepository / SupabaseLiveMatchRepository
    di/AppModule.kt        Hilt module (Supabase impl when keys configured, else local)
    presentation/          Navigation, 8 viewmodels, 12 screens, 16 game screens
                           (incl. Themes Shop + Treats and Dares screens)
    monetization/          AdsManager (AdMob TEST IDs only)
  app/src/test/            49 JUnit test files — 576 tests, all passing (see docs/TESTING.md)
  supabase/schema.sql      13 tables, indexes, RLS policies, Realtime publication
  supabase/migration_hearts.sql  Additive Hearts migration for existing installs
  supabase/SETUP.md        Exact Supabase setup steps (incl. the Hearts migration)
  docs/API_CONTRACT.md     The frozen API contract the build followed
  docs/TESTING.md          How to run the tests
```

## Verification (actually run on this VM, 2026-12-09)

- **Unit tests: 576/576 PASS** — standalone kotlinc 2.0.21 + JDK 17 + JUnit 4.13.2,
  one combined compile of all pure-Kotlin sources and all 49 test classes.
  Per game: TicTacToe 16, ConnectFour 14, MemoryMatch 14, RockPaperScissors 15,
  DotsAndBoxes 13, Gomoku 16, Battleship 16, Checkers 16, Reversi 12, Hangman 14,
  Bingo 15, DrawAndGuess 13, Reaction 14, CoupleQuiz 10, QuizDuel 13, WordDuel 18,
  Content 16, StreakCalculator 18, DailyChallengeEngine 16, PairingCode 8.
  Hearts economy (added 2026-12-09): HeartsEngine 20, ThemeShop 14,
  TreatDare 12, StreakRestoreEngine 15, ScoreboardEngine 13 — 74 tests.
  Live online play (added 2026-12-09): OnlineMatchSync 14, LiveMove
  serialisation 5, TicTacToe online JSON 4, LocalLiveMatchRepository 6 —
  29 tests. Online one-row record fix (added 2026-12-09): 13 tests.
  Flexible-turn + shared-state core (added 2026-12-09): OnlineMatchSync
  unordered 9, SimultaneousSync 9, OnlineSetup 10 — 28 tests.
  All 15 remaining games wired for live play (added 2026-12-09):
  ConnectFour online 7, Gomoku online 7, DotsAndBoxes online 6,
  MemoryMatch online 10, Battleship online 9, Checkers online 6,
  Reversi online 9, QuizDuel online 11, WordDuel online 11,
  RockPaperScissors online 9, Hangman online 10, Bingo online 12,
  DrawAndGuess online 11, Reaction online 11, CoupleQuiz online 9 —
  138 tests. Simultaneous-collision handling (added 2026-12-09): 7 tests.
  A local double-credit bug was found during assembly (the offline balance
  was shared by both players) and fixed by storing balances per profile id;
  see `docs/TESTING.md`.
  Two real bugs were found and fixed during testing (a Bingo marking bug and a
  WordDuel test expectation); see `docs/TESTING.md`.
- **Content counts verified by script:** QuizBank 201 questions (40+ per
  category), WordList 300 unique five-letter words + 111 scramble words,
  CoupleQuizBank 61 questions, TruthDareDeck 61 truth + 61 dare, DrawWordBank
  122 words.
- **No TODO / FIXME / lorem / emoji** anywhere in the source (grep + Unicode
  scan, 2026-12-09).
- **Gradle / APK: NOT BUILT on this VM.** `./gradlew` fails because the wrapper
  cannot download Gradle 8.12 (SSL handshake / broken pipe through the egress
  proxy), and the locally installed Gradle 8.12 fails with
  "Could not receive a message from the daemon" (same low-memory failure as
  Block Bazaar, Screw Sort, Nail Pull and Word Search on this VM). There is
  also no Android SDK on this VM. The Compose UI, Hilt wiring, Room and
  Supabase layers therefore still need their first Gradle compile on your PC.

## Supabase SDK note (2026-12-10)

Supabase was migrated to supabase-kt **3.9.0**: the auth module is
`auth-kt` (the pre-3.0.0 module name is no longer published), all
imports use the `io.github.jan.supabase` package, and the BOM
`io.github.jan-tennert.supabase:bom:3.9.0` aligns the module versions.
A Ktor engine is required — `io.ktor:ktor-client-okhttp:3.6.0`, the
Ktor version supabase-kt 3.9.0 was released with. No 3.x API changes
were needed beyond the renames: Auth (`signInWith`/`signUpWith` with
`Email`/`IDToken`, `currentUserOrNull`, `signOut`), Postgrest
(`select`/`insert`/`update`/`upsert`/`delete` with the request DSL)
and Realtime (`postgresChangeFlow`, `channel.subscribe()`) are used
exactly as documented for 3.x. The Supabase code has not had a Gradle
compile yet — it still needs its first build on a PC to prove it.

## v1.2 toolchain fix (2026-12-10) — Route A, modern toolchain upgrade

The first PC build failed `checkDebugAarMetadata` with 35 issues: transitive
dependencies had resolved to versions needing compileSdk 35-37 and AGP 8.6-9.1
(compose 1.10/1.11, lifecycle 2.11, core-ktx 1.16, browser 1.10, OkHttp 5.5,
kermit 2.2), while the project was AGP 8.5.2 / compileSdk 34 / Kotlin 2.0.21.
The culprit is supabase-kt 3.9.0 itself: its `supabase-kt-android` 3.9.0 release
added `kermit-android 2.2.0` and bumped `lifecycle-process` to 2.11.0, and it was
built with Kotlin 2.4.21 and Ktor 3.6.0 (which needs OkHttp 5). Pinning those
transitive libraries back down to SDK-34 versions would have fought the library
the app is built around, so the toolchain was upgraded to match what
supabase-kt 3.9.0 was released with instead of pinning them down.

- AGP 8.5.2 -> **9.1.1**, Gradle wrapper 8.12 -> **9.3.1**, Kotlin 2.0.21 ->
  **2.4.21** (all three inside their official tested ranges), compileSdk /
  targetSdk 34 -> **37**, minSdk stays 26, Compose BOM 2024.09.00 ->
  **2026.09.00** (compose 1.11, lifecycle 2.11, activity 1.13 — versions now
  come from the BOM, do not pin them individually), Room 2.6.1 -> **2.8.5**,
  Hilt 2.57.2 -> **2.60.1**, core-ktx 1.13.1 -> **1.16.0**, kotlinx-serialization
  1.7.1 -> **1.11.0**, kotlinx-coroutines 1.8.1 -> **1.11.0**,
  hilt-navigation-compose 1.2.0 -> **1.4.0**, Gradle JVM args `-Xmx2G` ->
  `-Xmx4G`. Supabase stays at 3.9.0 / auth-kt / Ktor 3.6.0 — unchanged.
- AGP 9 has Kotlin built in, so the `org.jetbrains.kotlin.android` plugin and
  `kotlin-kapt` are gone: Room and Hilt now use KSP 2.3.15, and
  `kotlinOptions` moved to the `kotlin { compilerOptions { } }` block.
  Hilt 2.60.1 is required — Hilt 2.57.2 cannot read Kotlin 2.4 metadata.
- **Minimum Android Studio: Panda 3 | 2025.3.3 Patch 1** (the minimum Studio
  for API 37 / AGP 9.1.1). Older Studio versions cannot open this project.
- Command to run on the PC (PowerShell): `.\gradlew.bat testDebugUnitTest`
- This fix is verified by compatibility-table checks only — Gradle cannot run
  on this VM, so it still needs its first Gradle build on a PC to prove it.

## v1.3 theme fix (2026-12-10) — resource linking failure

The first v1.2 PC build got past dependency resolution and Gradle 9.3.1
download, then failed `processDebugResources`: "resource
style/Theme.Material3.DayNight.NoActionBar not found" plus
"attr/colorPrimary / colorPrimaryDark / colorAccent not found".

Root cause: that parent style is a Material Components (MDC) XML style, not a
Compose style — `androidx.compose.material3` has no XML resources at all, and
this project never declared `com.google.android.material:material`. It only
linked before because some transitive dependency used to pull MDC in by
accident; the v1.2 toolchain upgrade removed that accidental pull. The three
colour attrs are MDC/AppCompat attrs too, and they did nothing in a pure
Compose app anyway (all colours come from `DuoPlayTheme` in `Theme.kt`).

Fix: `app/src/main/res/values/themes.xml` now uses the framework parent
`android:Theme.Material.NoActionBar` (always present, no dependency) and the
three MDC-only colour items were removed. Window items kept:
`android:windowLightStatusBar`, transparent status/navigation bar colours.
No other file changed for this fix. Tests still 576/576 standalone.

## v1.4 toolchain downgrade (2026-12-10) — back to AGP 8.5.2 / SDK 34

Muhammad's Android Studio reports the v1.2/v1.3 project as incompatible:
"The project is using an incompatible version (AGP 9.1.1) of the Android
Gradle plugin. Latest supported version is AGP 8.5.0." So the project is
fitted to his Studio instead of asking him to update it: AGP 9.1.1 ->
**8.5.2**, Gradle wrapper 9.3.1 -> **8.12**, Kotlin 2.4.21 -> **2.0.21**,
compileSdk / targetSdk 37 -> **34**, minSdk stays 26, Compose BOM 2026.09.00
-> **2024.09.00**, Room 2.8.5 -> **2.6.1**, Hilt 2.60.1 -> **2.57.2**,
Gradle JVM args `-Xmx4G` -> `-Xmx2G`. AGP 8.5.2 needs the
`org.jetbrains.kotlin.android` plugin and `kotlin-kapt` back, so KSP and the
`kotlin { compilerOptions { } }` block are gone and `kotlinOptions {
jvmTarget = "17" }` is restored. The v1.3 themes.xml fix is kept (framework
parent `android:Theme.Material.NoActionBar`, no MDC colour attrs).

A plain revert was not enough, because the v1.1 project failed
`checkDebugAarMetadata` on supabase-kt 3.9.0's transitive tree. So Supabase
is downgraded too: 3.9.0 -> **3.1.4** with Ktor **3.1.2**. 3.1.4 is the
newest supabase-kt 3.x whose whole transitive tree fits compileSdk 34 /
AGP 8.5.2, verified against the published Maven Central POMs and Gradle
module metadata (repo1.maven.org), not guessed:

- supabase-kt-android 3.1.4 POM: `lifecycle-process 2.8.7`, `kermit-android
  2.0.5`, Ktor `3.1.2`, `kotlin-stdlib 2.1.20`, coroutines 1.10.1, datetime
  0.6.2. Its `.module` file confirms the same three pins.
- auth-kt-android 3.1.4 POM: `browser 1.8.0`, stdlib 2.1.20,
  multiplatform-settings 1.3.0. postgrest/realtime/storage 3.1.4 POMs pull
  nothing but stdlib 2.1.20 (+ Ktor websockets 3.1.2 for realtime).
- ktor-client-okhttp-jvm 3.1.2 POM: `okhttp 4.12.0`, okio 3.10.2,
  coroutines 1.10.1, stdlib 2.1.20. OkHttp 4.12.0 has no compileSdk
  requirement; the AARs of lifecycle-process 2.8.7 and browser 1.8.0 carry
  no aar-metadata minimum at all, and kermit-android 2.0.4's metadata says
  `minCompileSdk=1`.
- Why not newer: 3.2.0 jumps to `lifecycle-process 2.9.1` (lifecycle 2.9
  was the first to require compileSdk 35) and Kotlin 2.2.0, whose 2.2.0
  metadata a Kotlin 2.0.21 compiler cannot read (a Kotlin compiler reads
  metadata up to one minor version ahead of itself, so 2.0.21 reads up to
  2.1.0 — exactly what 3.1.4's stdlib 2.1.20 carries). 3.2.4 adds `browser
  1.9.0` (compileSdk 35) and Ktor 3.3.0, whose okhttp engine moves to
  OkHttp 5.1.0. 3.9.0's `.module` declares `lifecycle-process 2.11.0`,
  `kermit 2.2.0` and Ktor 3.6.0 (OkHttp 5.5.0) — the exact versions in the
  v1.1 `checkDebugAarMetadata` failure. 2.x was not used (it would bring
  back gotrue-kt and a different API) and neither was 4.0.0-alpha-1.
- API check: every Supabase call the project uses — `install(Auth /
  Postgrest / Realtime / Storage)`, `signInWith(Email)`,
  `signUpWith(Email)`, `signInWith(IDToken)`, `currentUserOrNull`,
  Postgrest `from / select / filter / order / insert / update / upsert /
  delete / decode`, Realtime `channel / postgresChangeFlow<PostgresAction>`
  — is the core 3.0.0 API, unchanged in 3.1.4. The 3.1.4 -> 3.9.0
  additions (`maybeSingle`, `dryRun`, `notIn`, `StorageRestException`,
  OAuth consent flow) are not used anywhere in the project, so **no Kotlin
  code changed for this downgrade**. Auth stays `auth-kt`, package stays
  `io.github.jan.supabase.*`.
- This fix is verified by compatibility-table + Maven POM checks only —
  Gradle cannot run on this VM, so it still needs its first Gradle build on
  a PC to prove it. Tests still 576/576 standalone.

## v1.5 kapt fix (2026-12-10) — Supabase 3.1.4 -> 3.0.2

The v1.4 PC build got further than any earlier version — dependency resolution,
`checkDebugAarMetadata` and resource linking all passed (31 tasks executed) —
then failed `kaptDebugKotlin`:

```
java.lang.IllegalArgumentException: Provided Metadata instance has version
2.1.0, while maximum supported version is 2.0.0. To support newer versions,
update the kotlinx-metadata-jvm library.
    at androidx.room.jarjarred.kotlinx.metadata.jvm.KotlinClassMetadata$Companion.read
```

Diagnosis: the DAOs are project code compiled with Kotlin 2.0.21 (metadata
2.0.0), so the 2.1.0 metadata can only come from a compiled library on the
classpath. Room's kapt processor, while processing a DAO `suspend` query
method (`QueryMethodProcessor` -> `isSuspendAndReturnsDeferredType`), resolves
the suspend signature's coroutine types (`kotlinx.coroutines.Deferred` /
`kotlin.coroutines.Continuation`) and reads their Kotlin metadata. In the
v1.4 classpath those types come from supabase-kt 3.1.4's transitive tree:
kotlin-stdlib **2.1.20** and kotlinx-coroutines **1.10.1** — and the
coroutines changelog says 1.10.0 "Kotlin was updated to 2.1.0", so its
classes carry metadata 2.1.0. Room 2.6.1's bundled kotlinx-metadata-jvm only
supports up to 2.0.0, so kapt dies on the first DAO suspend method it checks.

Fix chosen — **Option 2, downgrade supabase-kt 3.1.4 -> 3.0.2 with Ktor
3.0.1**: 3.0.2 is the newest supabase-kt whose whole transitive tree is
Kotlin 2.0. The changelog proves the boundary: 3.0.1 "Add support for Kotlin
2.0.21 / Ktor 3.0.0", 3.0.2 only "Add support for Ktor 3.0.1" (no Kotlin
bump), and **3.0.3 "Add support for Kotlin 2.1.0"** — so 3.0.3 would
reintroduce exactly this failure. With 3.0.2 the classpath carries stdlib
2.0.21, coroutines 1.9.0 (changelog: 1.9.0 "Kotlin was updated to 2.0"),
datetime 0.6.1 and Ktor 3.0.1 — no Kotlin 2.1 metadata anywhere for Room's
kapt processor to choke on. The compileSdk-34 fit from v1.4 is preserved
(Ktor 3.0.1 still uses OkHttp 4.12.0).

Why the other options were rejected:
- **Option 1, Room 2.6.1 -> 2.7.0**: could not be verified. Room 2.7.0's
  release notes do not state its AAR `minCompileSdk`, and its own stdlib is
  2.1.10 — choosing it on an unverified assumption risked resurrecting the
  `checkDebugAarMetadata` failure that v1.4 fixed.
- **Option 3, kapt -> KSP**: could not be shown to avoid the same check —
  Room's metadata reading lives in the shared `room-compiler-processing`
  library, not in the javac backend, and switching Hilt to KSP too would be
  a second toolchain change on top.
- **Force-pinning coroutines to 1.9.0**: fragile — even if it fixed the
  `Deferred` read, kotlin-stdlib 2.1.20 (required by supabase-kt 3.1.4)
  would stay in the classpath, and Room also reads stdlib metadata
  (`kotlin.coroutines.Continuation`) when resolving suspend signatures.
  Removing the Kotlin 2.1 sources entirely is the robust fix.

API check: every Supabase call the project uses is the core 3.0.0 API and
unchanged in 3.0.2 — `install(Auth / Postgrest / Realtime / Storage)`,
`signInWith(Email)`, `signUpWith(Email)`, `signInWith(IDToken)` (IDToken is a
2.x API, documented in the Kotlin reference v3.0 and extended to Kakao only
in 3.0.2), `currentUserOrNull`, `signOut`, Postgrest `from / select /
filter { eq } / order / limit / insert / update / upsert / delete /
decodeList / decodeSingleOrNull`, Realtime `channel /
postgresChangeFlow<PostgresAction.Insert>`. **No Kotlin code changed for
this downgrade.** Auth stays `auth-kt`, package stays
`io.github.jan.supabase.*`. Toolchain otherwise unchanged from v1.4 (AGP
8.5.2, Gradle 8.12, Kotlin 2.0.21, compileSdk/targetSdk 34, Room 2.6.1 via
kapt, Hilt 2.57.2 via kapt). This fix is verified by changelog + Maven POM
checks only — Gradle cannot run on this VM, so it still needs its first
Gradle build on a PC to prove it. Tests still 576/576 standalone.

## Build it on your PC (Android Studio, Windows)

1. Open Android Studio, open this folder. Let it download Gradle 8.12 and the
   Android SDK (compileSdk 34, minSdk 26). Needs about 2 GB free RAM for the
   Gradle daemon — close other apps if the daemon is killed.
2. Copy `local.properties.example` to `local.properties` and fill in your
   Supabase URL + anon key (see `supabase/SETUP.md`). Without keys the app
   still runs fully offline (local play, bots, streak, notes, chat on-device);
   with keys it syncs through Supabase. **Never commit `local.properties` or
   real keys.**
3. Run **Build > Make Project**, fix any error Android Studio reports, then
   run the unit tests: `./gradlew testDebugUnitTest`.
4. Run on a device/emulator. To test pairing properly you need two devices
   (or two emulators) signed in as two different users.
5. Build the release bundle: **Build > Generate Signed Bundle / APK > Android
   App Bundle**, using your own keystore (create one in Android Studio if you
   do not have one; keep the password safe — a lost keystore cannot be
   recovered). Upload the `.aab` to Play Console.

## Before release (still to do)

- Swap the AdMob **test** IDs in `monetization/AdsManager.kt` and
  `AndroidManifest.xml` for your real AdMob app/unit IDs.
- Add your own keystore and sign the release bundle.
- Run the Supabase setup in `supabase/SETUP.md` — already done on
  2026-12-09 (schema + Hearts migration ran in the `duoplay` project,
  all 13 tables live). On your PC you still need to copy the Project URL
  + anon key into `local.properties` (see "Build it on your PC" above).
- Play Billing is **not** included; if you add a paid Duo+ / Remove Ads tier,
  wire it through Play Billing before release.
- Google Sign-In needs a SHA-1 from your keystore added in Supabase Auth and
  in Google Cloud Console.

## Known limits (honest)

- **Live online play: all 16 games wired end-to-end, but not yet
  verified on two real devices.** The sync state machine, the LiveMove
  serialisation, the local repository, the one-row online record flow,
  the unordered sync variant, the setup envelope, the simultaneous
  collector, the per-game payloads and the simultaneous-collision
  handling are unit-tested (215 sync tests in total), but
  `SupabaseLiveMatchRepository`, the GameViewModel wiring and all 16
  game screens need their first Gradle compile on a PC, then the manual
  2-device checklist above. Realtime delivery speed, reconnect-after-drop
  and the exact Realtime channel behaviour are unverified until then.
  The simultaneous-collision fix (stale twin acceptance + stale send
  retry) is unit-tested at the sync level only; on two devices it has
  not been observed yet.
- **Online matches write one matches row per game (fixed 2026-12-09).**
  `createOnlineMatch` inserts the start row and `recordMatch` writes the
  finished result into that same row via `MatchRepository.updateMatchResult`
  (upsert: update when the row exists, insert when it does not), so Stats
  no longer counts an extra draw per online game. `createOnlineMatch` is
  idempotent for the same match id, and a rematch starts a fresh row.
  Verified by 13 standalone tests (see `docs/TESTING.md`); the Supabase
  update path itself still needs its first Gradle compile on a PC.
- **Online play, per-game approximations.** Reaction Race green timing
  is approximate across devices (each device waits the host's delay from
  its own go-arrival clock). Bingo online is a single duel, not the local
  5-round duel. Draw and Guess round timers run on each device's own
  60-second clock from its round-setup arrival, so the two timers can
  differ by network latency; the next round setup re-syncs both devices.
- **Streak restore restarts at 1 day** from the missed day (see above); the
  broken streak's old length is not retained anywhere.
- **Stats Weekly/Monthly per-game stats** are derived from the recent
  matches shown in that period, not from the full match history (the full
  history is not exposed to the Stats screen).
- **Supabase treat/dare spend is not atomic:** the hearts spend and the
  request insert are two round trips, so if the insert fails after a
  successful spend the hearts stay spent. A server-side function would fix
  this later.
- **Local-mode themes** are device-level (owned/equipped themes are shared
  on the device); in Supabase mode owned themes are per profile.
- `SupabaseChatRepository.observeMessages` re-reads the table on each Realtime
  insert event instead of decoding the payload record; it needs a
  Gradle-compile check on your PC.
- Streak freezes are tracked (`freezesLeft`, `nextFreezeEarnsAt`) but the
  earn/use flow is not wired to a button yet; the streak itself works.
- The streak calendar derives played days from the streak count and last
  played date; individual historical play dates are not stored.
- Chat quick reactions send the label as a message (there is no
  update-reaction endpoint yet).
- Scramble words are 5–8 letters (the plan said 4–8); no 4-letter scramble
  words are in the list.
- The RPS Hard bot only biases against a player who repeats their previous
  throw; it is documented as such in the engine KDoc.
