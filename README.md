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

## Phase 1 — toolchain upgrade to SDK 36 (2026-12-11)

The v1.6 toolchain (AGP 8.5.2 / Gradle 8.12 / Kotlin 2.0.21 / compileSdk 34)
is replaced by one modern, mutually compatible set, chosen against official
sources and verified against the libraries' own AAR metadata
(`minCompileSdk` read from each AAR's `aar-metadata.properties`):

| Component | Version | Source / why |
|---|---|---|
| AGP | **9.1.1** | developer.android.com AGP 9.1.1 release notes: Gradle 9.3.1 min, SDK Build Tools 36.0.0, JDK 17, supports API 37 and lower |
| Gradle | **9.3.1** | AGP 9.1 minimum Gradle version (same source) |
| Kotlin (compose + serialization plugins) | **2.4.21** | Latest stable (8 Oct 2026); Kotlin docs: supports Gradle 7.6.3-9.7.0 and AGP 8.5.2-9.3.1 |
| KSP | **2.3.15** | kotlinlang.org KSP docs: latest, supports KGP 2.3.20-2.4.x, AGP 8.13.0+, Gradle 8.13+; versioning decoupled from Kotlin since 2.3.0 |
| compileSdk / targetSdk | **36** (minSdk 26) | Release brief; Play Store requires target 36 since 31 Aug 2026 |
| Compose BOM | **2026.06.00** | compose 1.11.3 (minCompileSdk 35), material3 1.4.0 (35), icons 1.7.8. BOM 2026.09.00's compose 1.12.1 and BOM 2026.11.01/2026.12.00's compose 1.13 declare minCompileSdk 37 / 37.1 and fail the AAR check at SDK 36 — verified from their AARs |
| core-ktx | **1.18.0** | minCompileSdk 36; 1.19.1 needs 37 |
| lifecycle runtime/viewmodel-compose | **2.10.0** | minCompileSdk 35; 2.11.0 needs 37 |
| activity-compose | **1.13.0** | minCompileSdk 36 |
| navigation-compose | **2.9.0** | Stable; no AAR metadata constraint |
| datastore-preferences | **1.3.0** | Latest stable; no AAR metadata constraint |
| Room | **2.8.5** | Latest 2.x stable (9 Sep 2026, developer.android.com Room release notes). room-ktx is merged into room-runtime since 2.7 and is NOT declared. Room 2.7+ generates Kotlin sources under KSP |
| Hilt | **2.61** | Latest stable per Maven Central metadata; hilt-navigation-compose 1.4.0 |
| kotlinx-serialization-json / coroutines | **1.11.0** | Matches supabase-kt 3.8.0's transitive tree |
| Supabase BOM | **3.8.0** + Ktor **3.5.1** | 3.9.0 pulls Ktor 3.6.0 -> OkHttp 5.5.0, whose AAR declares minCompileSdk 37. 3.8.0's whole tree fits SDK 36 (lifecycle-process 2.10.0, kermit 2.1.0, Ktor 3.5.1 -> OkHttp 5.3.2 with minCompileSdk 1, browser 1.10.0 with minCompileSdk 36) — verified from Maven Central POMs and AARs. v4 is still only 4.0.0-alpha-1 (Supabase changelog, 1 Dec 2026) — do NOT migrate |
| ZXing core | **3.5.3** | Unchanged |

- **KSP migration:** `kotlin-kapt` removed; `kapt(room-compiler)` and
  `kapt(hilt-android-compiler)` are now `ksp(...)`. The
  `org.jetbrains.kotlin.android` plugin is gone (AGP 9 has Kotlin built in)
  and `kotlinOptions` is replaced by the `kotlin { compilerOptions {
  jvmTarget = JVM_17 } }` block. No `kapt {}` blocks or `annotationProcessor`
  entries existed elsewhere.
- **Removed:** the v1.6 `resolutionStrategy.force` block and its Kotlin-2.0
  pins. They existed only because Room 2.6.1's kapt processor could not read
  Kotlin 2.1 metadata; Room 2.8.5 + KSP handles current Kotlin metadata, so
  nothing needs pinning to a 2.0-era version any more.
- **Edge-to-edge (targetSdk 36):** `MainActivity` already called
  `enableEdgeToEdge()` and the `Scaffold` content padding already keeps
  screens out from under the status/navigation bars. One real defect was
  found: `themes.xml` hardcoded `windowLightStatusBar=true`, which draws
  dark (invisible) status/navigation icons over the dark Compose theme.
  `MainActivity` now drives the system-bar icon appearance from the active
  theme with a `SideEffect` (`isAppearanceLightStatusBars` /
  `isAppearanceLightNavigationBars = !darkTheme`); the XML value is only the
  light-theme startup default. Transparent status/navigation bar colours in
  `themes.xml` were already correct and are unchanged.
- **Back navigation (targetSdk 36):** no custom `BackHandler` or
  `OnBackPressed` code exists; back goes through Navigation Compose, whose
  `popBackStack()` calls are unchanged. The manifest now explicitly sets
  `android:enableOnBackInvokedCallback="true"` (predictive back; already the
  default at targetSdk 33+, now stated explicitly). Navigation Compose 2.9.0
  supports the predictive-back animations.
- **Required Android Studio: Panda 3 | 2025.3.3 (Patch 1 recommended).**
  The official AGP/Studio table lists Panda 3 as supporting AGP 7.0-9.1,
  and the API-37 minimum row lists Panda 3 Patch 1. Older Studios cannot
  open AGP 9.1.1.
- **Honest limit:** Gradle cannot run on this VM — the sandbox blocks the
  TCP connections the Gradle daemon needs (setting `other_tcp` to Ask would
  unblock it). So `assembleDebug` and the Gradle unit tests were NOT run
  here; the toolchain is verified by compatibility-table, release-note and
  AAR-metadata checks only. Standalone unit tests on this VM: **576/576
  PASS**. Muhammad must run `.\gradlew.bat testDebugUnitTest` and Build >
  Make Project on his PC to prove the Gradle build.

## Phase 2 — Accounts, pairing and online play (2026-12-11, v1.8-phase2)

Four workstreams, each with its own section below. In short: (1) email-only
auth screens + session routing, Google sign-in removed; (2) offline mode with
a local profile created in onboarding and a named second player on one phone,
plus guards so placeholder ids never reach Supabase; (3) server functions
`join_pair`, `get_or_create_active_match`, `end_match` in
`supabase/migration_phase2.sql` (schema.sql updated to match), one shared
active match per pair+game, stats count finished matches only; (4) match
integrity (joiner strict-game turn bug fixed, result written once by the
slot-ONE phone, Word Duel word leak fixed), Realtime rewritten with
server-side filters, unsubscribe, error surfacing and reconnect catch-up,
and live chat via `observeMessages` with dedupe. Standalone unit tests:
**652/652 PASS** (was 576/576 after Phase 1). Nothing was skipped except
items explicitly noted in the workstream sections. Still needs a device /
live backend: apply `migration_phase2.sql` in the Supabase SQL Editor first
(online join/start fails without it), then two-phone pairing, same-match-id
check, rematch, reconnect, live chat, and the email confirmation /
password-reset flows. Gradle was NOT run on this VM (sandbox TCP block);
`assembleDebug` still needs Muhammad's PC (Android Studio Panda 3 |
2025.3.3). No zip until all 7 phases are done.

## Phase 3 — Database security (2026-12-11, v1.9-phase3)

Every economy write now goes through a SECURITY DEFINER server function
— the client can no longer mint hearts, edit the ledger, or buy themes
for free. What changed, item by item (all confirmed in the code before
fixing; nothing in the brief was wrong, so nothing was skipped):

1. **Client writes to economy fields — closed.** `supabase/migration_phase3.sql`
   (schema.sql updated to match) revokes INSERT/UPDATE/DELETE on
   `hearts_transactions`, `themes_owned`, `treat_requests`, `dare_requests`,
   `streak_restores` and `daily_challenges` from `authenticated`, and the
   `profiles_insert` policy now forces `hearts_balance`/`xp`/`coins` = 0
   and `level` = 1 on insert. A `profiles_guard` trigger blocks any later
   change to those columns except from the server functions (which set a
   transaction-local `duoplay.internal_write` flag — direct client
   statements cannot set it). Every client write path was audited:
   `SupabaseHeartsRepository` no longer writes any of these tables (all
   methods are rpc now); the only other `profiles` write in the app is
   `SupabaseAuthRepository.ensureProfile`, which updates `display_name`
   only and is unaffected. No client code writes `daily_challenges`
   (confirmed: only a comment in `LocalDailyRepository`).
2. **Server functions for the economy — 10 new functions**, all
   `SECURITY DEFINER`, `search_path = public`, `REVOKE FROM public` +
   `GRANT TO authenticated`, atomic (one transaction per call), checking
   `auth.uid()` + pair membership: `award_match_hearts` (pays BOTH
   members from the stored finished match row — win 10, bot win 5,
   draw 3, loss 1; idempotent via a unique index on
   `(profile_id, match_id)`), `claim_daily` (challenge 15, task 5, once
   per day per kind), `award_milestone` (7 days 25, 30 days 100, once
   per day), `spend_hearts`, `buy_theme` (server-side price list),
   `request_treat` / `respond_treat` (catalogue prices validated
   server-side, recipient derived server-side), `send_dare` /
   `respond_dare` (20 to send, 10 to the recipient on completion, in
   the same transaction as the status change), `restore_streak`
   (charge + record + server `streaks` row atomically; monthly count
   and price re-checked server-side, 50 first / 100 second, max 2).
   `SupabaseHeartsRepository` calls these via rpc (params are
   `@Serializable` data classes); `HeartsViewModel.restoreStreak` is
   now one paid step (`recordRestore` charges and records — the
   separate spend call is gone, and the local streak is only restored
   after it succeeds); `LocalHeartsRepository.recordRestore` charges
   first, then records, so offline keeps the same one-step shape.
   `EconomyServerRules` (`domain/engine`) is the client-side mirror
   of the server amounts/reasons, tested by `EconomyServerRulesTest`.
3. **Messages** — split policies: insert requires `sender_id =
   auth.uid()`; only the sender can delete; a trigger makes
   text/sender/pair immutable (reactions may still change). The client
   never updated or deleted messages directly (confirmed — no such
   methods exist), so no client change was needed.
4. **Notes** — split policies: insert requires `author_id =
   auth.uid()`; a trigger makes `author_id`/`pair_id` immutable.
   Shared editing of title/body/pin is unchanged. No client change
   needed (`NotesViewModel` already builds notes with the current
   profile as author).
5. **Daily challenges** — select-only policy + REVOKE; no client write
   path existed, so nothing to remove.
6. **Treats and dares status** — select-only policies + triggers that
   allow only legal transitions (treats REQUESTED → ACCEPTED/DECLINED,
   ACCEPTED → DONE/DECLINED; dares SENT → ACCEPTED/DECLINED, ACCEPTED
   → COMPLETED/DECLINED), only by the recipient. The money moves only
   in the server functions, so a direct status change can never mint
   hearts (a direct dare completion pays nothing — by design, proven
   in `tests_phase3.sql` T14b). Client code now uses
   `respond_treat`/`respond_dare` and no longer awards the dare
   completion itself.
7. **Pairs** — a trigger blocks any direct UPDATE of a pair, so neither
   member can replace the other. `join_pair` was redefined in the
   Phase 3 migration (identical except it sets the internal-write flag
   before its UPDATE) — without this, the trigger would have broken
   joining. No client code updated pairs directly (confirmed).
8. **Publication statements** — the three bare `ALTER PUBLICATION`
   adds for matches/moves/messages in schema.sql are now idempotent
   DO blocks (the Phase 2 pairs add and the hearts adds already were).
9. **SQL tests** — `supabase/tests_phase3.sql`: two paired users + one
   outsider + a fourth user with no profile yet, proving every
   forbidden action fails and every legitimate flow succeeds, with
   exact balance assertions (A 500 → 210, B 200 → 211). Run it in the
   Supabase SQL Editor after the migrations; it creates and removes
   its own test data and is safe to re-run.

Standalone unit tests: **662/662 PASS** (was 652/652 after Phase 2;
10 new tests in `EconomyServerRulesTest`). Nothing was skipped except
items explicitly noted below. Still needs the live backend: apply
`migration_phase2.sql` then `migration_phase3.sql` in the Supabase
SQL Editor (in that order — the Phase 3 file redefines `join_pair`,
and the app build that calls the new functions must ship with it;
an older app build loses award/spend/buy the moment Phase 3 is
applied), then run `tests_phase3.sql`, then verify on two phones:
buy a theme, send/accept/complete a treat and a dare, claim a daily
reward twice (second must fail), restore a streak, and confirm
balances move by exactly the documented amounts. Gradle was NOT run
on this VM (sandbox TCP block); `assembleDebug` still needs
Muhammad's PC (Android Studio Panda 3 | 2025.3.3). No zip until all
7 phases are done.

Known limits (Phase 3): `award_milestone` cannot verify the streak
length server-side — streaks still live locally in the app until
Phase 4 syncs them — so it trusts the client's report that a 7/30-day
milestone was reached, capped to 7/30 and to once per day per
milestone. `restore_streak` re-checks the monthly count and price
server-side, but the exactly-one-day-missed eligibility is still
enforced client-side (`StreakRestoreEngine`); the server stores the
previous streak length the client reports (the client still reports
1 — Phase 4 makes it report the real broken length). Moves are still
client-written (out of Phase 3 scope). A direct treat/dare status
update that passes the trigger changes the status but pays nothing —
only the server function pays the dare completion reward.

## Phase 4 — Functional bugs (2026-12-11, v1.10-phase4)

All 11 items confirmed in the code before fixing; nothing in the brief
was wrong, so nothing was skipped outright — items 6 and 9 are partial
(see known limits below).

1. **Errors and retry.** `ChatViewModel.sendMessage()` and
   `NotesViewModel` save/delete/pin/checklist used to ignore their
   `Result` and refresh the list, silently wiping a failed change.
   They now surface the error, keep the failed data
   (`failedMessage` / `failedNote`) and offer retry
   (`retryFailedMessage()` / `retryFailedSave()` / `discardFailedSave()`).
   `ChatScreen` shows the error with Retry/Dismiss; `NotesScreen`
   shows an error banner (both the empty state and the list) with the
   same actions. `GameViewModel.recordMatch()` ignored the match-write
   `Result` and its streak call sat outside any `runCatching`, so a
   failed write lost the game from history/stats and a streak failure
   could kill the coroutine: the write now stops the record with a
   visible error instead (hearts/streak/daily run only after a
   successful write), the streak call is guarded, and all 16 game
   screens show the error with Retry/Dismiss through
   `GameScreenScaffold` (`recordError` / `retryRecordMatch()` /
   `clearRecordError()`). Other ViewModels (Pairing, Auth, Onboarding,
   ResetPassword, Hearts) already surfaced errors — verified, no
   change.
2. **Fake IDs.** Every Supabase call site audited: all live in
   Supabase repositories and every one is already guarded by
   `SupabaseIdGuard` (chat, notes, matches, live matches, streaks,
   hearts, auth; pairing uses no caller-supplied ids). Hardening only:
   placeholder matching is now case-insensitive and `"ONE"` / `"TWO"`
   slot labels are rejected as any id.
3. **Bot wins.** The bot plays the player-two seat, so a BOT-mode win
   for slot two used to credit the partner — in the scoreboard
   (`ScoreboardEngine`), in Stats (`MatchRecord.winnerSlot` /
   `headToHeadFrom` / `perGameStatsFrom`, which also fed the "5 wins"
   milestone), and in `HeartsEngine.heartsForMatch` (5 hearts to the
   partner for a bot win). All three now treat a bot win as a human
   loss: no partner win, no partner hearts (only the human earns from
   a bot game), and it counts in total games but not as a draw. The
   server `award_match_hearts` and the `GameViewModel` award loop
   already paid only the human in BOT mode — verified, no change.
4. **Streak sync.** One date rule, documented in `DateUtils`,
   `migration_phase4.sql` and here: **a streak day is a UTC calendar
   date; the server `current_date` (UTC on Supabase) is the authority;
   the client uses `DateUtils.todayString()` (now UTC), never
   device-local dates.** New `SupabaseStreakRepository` (used when
   Supabase is configured, else the local repo) calls the new
   `record_streak_day(p_pair_id)` server function, which decides the
   date/length with a per-pair advisory lock (same day: no change;
   next day: +1; gap: restart at 1, preserving the old length in
   `streaks.last_streak_days`). Both phones read the same row, so
   both agree on the streak.
5. **Streak restore.** A paid restore now brings back the PREVIOUS
   streak length, not 1: the server derives it from
   `streaks.last_streak_days` (the client-reported value is only a
   range-checked cross-check) and the exactly-one-day-missed
   eligibility is now checked server-side (last played must be exactly
   `current_date - 2`). `HeartsViewModel` reports the real
   `lastStreakDays` and says "No streak to restore." when there is
   none. New error codes: `no_streak_to_restore`, `not_eligible`,
   `pair_archived`.
6. **Daily challenge and tasks.** Finished games never moved daily
   progress before — `GameViewModel.recordMatch()` now runs
   `DailyChallengeEngine.applyGameFinished()` after the result-writer
   check (online: only the recording phone advances progress) and
   persists the new progress. Partial: the XP for a completed daily
   item is computed (`xpEarned`) but NOT banked — no XP write path
   exists anywhere (nothing writes `Profile.xp`, level is hardcoded
   1); the bankable reward is the hearts claim (see known limits).
7. **Partner rewards.** Verified end to end: the `GameViewModel`
   award loop calls `heartsRepository.award()` for each player, and
   `SupabaseHeartsRepository.award()` with a match id calls
   `award_match_hearts`, which pays BOTH members from the stored
   match row and is a no-op on a second call — so neither phone can
   double-pay. Treat/dare completion rewards already moved only in
   `respond_treat` / `respond_dare` (Phase 3) — verified, no change.
8. **Unpair.** `PairingScreen` now asks for confirmation before
   unpairing, and unpair archives instead of deleting:
   `pairs.archived_at_epoch_ms` + `archive_pair()` (member-only,
   idempotent; the pairs guard trigger accepts it via the
   internal-write flag). Matches, messages, notes and history stay
   readable by pair id; an archived pair counts as unpaired for new
   games (`GameViewModel`, `HomeViewModel`, chat/notes pairing
   prompts) and `get_or_create_active_match` refuses archived pairs
   (`pair_archived`). No `ON DELETE CASCADE` destroys history.
9. **Rotation and process death.** `GameBoardSnapshot`
   (`core/util/DailyChallengeEngine.kt`) encodes 11 boards to one
   short string `rememberSaveable` can persist (Tic Tac Toe, Connect
   Four, Memory Match, Dots and Boxes, Gomoku, Reversi, Checkers,
   Hangman, Bingo, Rock Paper Scissors, Quiz Duel); decode returns
   null on malformed input, so a corrupt snapshot restarts the game
   instead of crashing it. `GameViewModel` keeps the recorded flag and
   the last online match id in `SavedStateHandle`, so a restored
   finished board cannot record twice. Partial: Battleship, Couple
   Quiz, Draw and Guess, Reaction and Word Duel keep scores/mode in
   `rememberSaveable` but their full in-progress board state is not
   snapshot-encoded — see known limits.
10. **Refresh on return.** Home, Stats, Streak, Notes, Chat, Pairing,
    Profile, Shop and Treats screens refresh on
    `Lifecycle.Event.ON_RESUME`, so data changed on another screen or
    on the partner's phone is visible without a manual pull.
11. **Achievement text.** The "5 wins in a row by one player"
    milestone counted TOTAL wins (`maxOf(winsOne, winsTwo) >= 5`) —
    the text was wrong, the logic was fine. Renamed to "5 wins by one
    player" / "One player reaches 5 total wins." The other milestones
    were checked for the same mismatch — none found.

Database change: new rerunnable `supabase/migration_phase4.sql`
(schema.sql updated to match) — `streaks.last_streak_days` +
`pairs.archived_at_epoch_ms` columns, new `record_streak_day()` and
`archive_pair()` functions, `award_milestone` and `restore_streak`
rewritten (server-verified streak length, server-side restore
eligibility), `get_or_create_active_match` rewritten (rejects archived
pairs), `streaks` added to the Realtime publication. `supabase/tests_phase4.sql`
covers it (idempotent record, outsider rejection, next-day +1, gap
restart preserving length, milestone gating, restore ignoring a
client-reported 999, archive idempotence + history readability +
blocked new games). **Apply `migration_phase2.sql`, then
`migration_phase3.sql`, then `migration_phase4.sql` in the Supabase
SQL Editor, then run `tests_phase4.sql` — none of this was run
against the live database.**

Standalone unit tests: **723/723 PASS** (was 662/662 after Phase 3;
61 new tests: `StreakSyncTest` 10, `MatchRecordStatsBotTest` 8,
`HeartsEngineBotPartnerTest` 7, `ScoreboardBotWinsTest` 8,
`SupabaseIdGuardCaseTest` 5, `DailyProgressTest` 9,
`GameBoardSnapshotTest` 14). No existing test weakened or deleted.
Gradle was NOT run on this VM (sandbox TCP block); `assembleDebug`
still needs Muhammad's PC (Android Studio Panda 3 | 2025.3.3). No zip
until all 7 phases are done.

Known limits (Phase 4): daily XP is computed but never banked — no
`Profile.xp` write path and no server XP function exist yet, so
completing a daily item pays hearts only; adding XP needs a
server-side award tied to a verified completion (Phase 5
half-built-features territory). Item 9 is partial: Battleship,
Couple Quiz, Draw and Guess, Reaction and Word Duel do not
snapshot-encode their full in-progress board — rotation/process
death on those five restarts the board (scores survive) and needs a
real-phone check. Read failures are invisible by interface design:
repository read methods return plain values and the Supabase
implementations swallow errors as empty lists, so a failed read
looks like "no data" — surfacing that needs an interface change, not
attempted here. Still needs the live backend / a device: apply the
Phase 4 migration and run `tests_phase4.sql`; two-phone streak
agreement, the restore flow, unpair archive, and rotation /
process-death on a real phone.

## Phase 5 — Half-built features (2026-12-11, v1.11-phase5)

1. **Reminders with WorkManager.** `androidx.work:work-runtime-ktx:2.12.0`
   (latest stable, Android Developers release notes, 23 Sep 2026).
   One note = one unique one-time work (`ReminderScheduler.syncNoteReminder`,
   named by `ReminderScheduling.noteReminderWorkName`): saving a note with a
   future reminder (re)schedules it, saving without one or deleting the note
   cancels it, editing re-enqueues with the new time (REPLACE, so a changed
   reminder never fires twice). The daily 8pm reminder is one unique periodic
   work (24h, first run next 8pm local time), owned by the 8pm toggle in
   `SettingsViewModel.setReminder8pm`. `POST_NOTIFICATIONS` is requested
   properly on Android 13+ (targetSdk 36): rationale dialog, then the system
   prompt, then a settings dialog when permanently denied
   (`presentation/components/NotificationPermission.kt`), triggered when a
   note is saved with a reminder, when Notifications is turned on, and when
   the 8pm reminder is turned on; the action always proceeds — the permission
   only gates whether the notification displays. Turning Notifications off
   cancels all scheduled reminder work. Notification channel
   `duoplay_reminders` is created by the workers before posting.
   Copy audit: the only partner-notification promise anywhere was the
   Settings description "Reminders and partner activity." — now "Note
   reminders and the daily reminder." No push notifications exist and none
   are promised.
2. **Haptics everywhere, sound removed.** One shared settings-gated helper
   (`presentation/components/GatedHaptics.kt` + pure `core/util/HapticsPolicy.kt`):
   every one of the 16 game screens gets haptics through
   `rememberGatedHaptics(viewModel.hapticsEnabled)` (exposed by
   `GameViewModel`), so no game bypasses the setting — off means no vibration
   anywhere. The 6 screens that already vibrated (Tic Tac Toe, Connect Four,
   Dots and Boxes, Gomoku, Reversi, Checkers) now go through the helper
   (`place()` keeps their LongPress feel); the other 10 gained feedback at
   their primary interaction (Memory Match flip, RPS choice, Quiz/Couple Quiz
   answers, Word Duel guess submit, Battleship ship placement + shots,
   Hangman letter, Bingo draw, Draw and Guess submit, Reaction tap), all on
   accepted moves only. The win buzz fires once from `EndGameDialog` when it
   appears. The sound setting is REMOVED (setting, UI toggle, dead code,
   `strings.xml` entry) — the brief's choice, since adding real sounds is
   out of scope and no sound code existed anywhere. Reduced motion: Android
   has no system setting that gates vibration (accessibility "Remove
   animations" affects animations, not haptics), so the app's Haptics
   setting is the control; reduced-motion animation easing is Phase 6 scope.
3. **Deep link `duoplay://join/CODE` end to end.** Manifest intent filter
   verified (scheme `duoplay`, host `join`, VIEW/DEFAULT/BROWSABLE) and
   `MainActivity` is now `singleTop` with `onNewIntent`, so a link works cold
   and while running. Routing is pure and tested (`DeepLinkRouting`: signed-in
   → straight to joining; signed-out → sign in first with the code preserved
   in `PendingDeepLink`, then joined from the auth callback — or after
   onboarding when onboarding is still pending). The pairing route is now
   `pairing?code={code}` (`DuoPlayRoute.Pairing.create(code)`); `PairingScreen`
   prefills the code and joins once (keyed `LaunchedEffect`, so rotation
   cannot double-join). Invalid/expired/used codes show the real error from
   `PairingViewModel.joinWithCode` ("Enter the 6 character invite code." /
   the server error) — never silently dropped.
4. **Ads — REMOVED 2026-12-11 (v1.15), at Muhammad's request.** What Phase 5
   originally built: interstitials ONLY between games, at the end-game
   dialog's Rematch/Home buttons (`EndGameDialog` →
   `GameViewModel.showInterstitialThen`); the limit (`InterstitialGate`):
   never before 2 finished games, never in the first 60 seconds of a
   session, at least 90 seconds and at least 3 finished games between ads;
   counters persisted in `PreferencesStore`. The rewarded ad had already
   been REMOVED entirely in Phase 5 (no UI ever offered it, no ad-reward
   economy existed). The removal deleted `monetization/AdsManager.kt`,
   `monetization/ConsentManager.kt`, `core/util/InterstitialGate.kt`,
   `core/util/AdMobIds.kt`, `core/util/AdConsentPolicy.kt`, the
   `play-services-ads` + UMP dependencies, the AdMob BuildConfig fields
   and manifest placeholder, the `verifyReleaseAdMobIds` Gradle task, the
   Home banner slot, the Rematch/Home interstitial gate and the
   finished-games/ad counters in `PreferencesStore`, plus
   `InterstitialGateTest` (8 tests) and the 12 AdMob/consent tests in
   `Phase7ReleaseRulesTest`. No database change was needed, so there is
   no `migration_phase5.sql` and `schema.sql` is unchanged.

Standalone unit tests: **759/759 PASS** (was 723/723 after Phase 4;
36 new tests: `ReminderSchedulingTest` 9, `JoinDeepLinkTest` 9,
`InterstitialGateTest` 8, `HapticsPolicyTest` 2, `DeepLinkRoutingTest` 8).
No existing test weakened or deleted. Gradle was NOT run on this VM
(sandbox TCP block); `assembleDebug` still needs Muhammad's PC
(Android Studio Panda 3 | 2025.3.3). No zip until all 7 phases are done.

Known limits (Phase 5): the WorkManager wiring, the permission flow and the
deep link from a cold start all need a real phone — none of it was exercised
on a device here. Daily XP is still
unbanked (Phase 4 limit, unchanged). The 5 non-snapshot boards are still
unencoded (Phase 4 item 9 partial, unchanged). Still needs the live backend /
a device: apply migrations phase 2 → 3 → 4 and run the SQL test files;
on a phone, check a note reminder fires, the 8pm reminder fires, the
permission rationale/settings dialogs, a `duoplay://join/CODE` link cold and
while signed out.

## Phase 6 — Visual design (2026-12-11, v1.12-phase6; previews approved by Muhammad)

The approved previews (`docs/phase6-previews/`) are now the app's look:
coral #F0533F / teal #12A594 for the two players (deepened #BE3A22 / #0B7C6F
for small text so it passes WCAG AA), marigold #FFC23D for rewards, plum
#241B3A text on cool white #F6F4FB, dark mode on deepened plum #1C1433,
Bricolage Grotesque headings/scores + Figtree body (bundled as TTFs in
`res/font/` with OFL licences in `assets/fonts/`). Players are never colour
alone: P1 = coral + rounded-square avatar + X, P2 = teal + circular avatar
+ O, carried through avatars, chips, turn pills, boards and win screens.

- Tokens + components: `core/theme/DuoPlayTokens.kt` + `core/util/DuoPlayTokenValues.kt`
  (light/dark/per-theme colours, type scale, spacing, shapes; contrast ratios
  recomputed and asserted in tests), `presentation/components/DuoPlayComponents.kt`
  (`DuoButton`, `PlayerChip`, `TurnPill`, `GameTile` featured/medium/row,
  `ScoreCard`, `RewardPill`, `EmptyState`, `DuoDialog`, `placementPop`
  gated on the system's "Remove animations" setting). No hardcoded styles in
  screens; all 8 shop themes restyle boards and pieces via tokens, not just
  colours (theme supplies its own paper, line, P1/P2 pair and reward colour).
- Icons: 16 original vector game icons (`res/drawable/ic_game_<id>.xml`,
  24x24 grid, 2.2 stroke, round caps/joins), 7 achievement icons, 6 treat
  icons, adaptive + themed (monochrome) app icon, splash screen (plum lid,
  X/O mark, "DuoPlay" wordmark). No copied artwork, no emoji, no stock art.
- Home rebuilt: plum game-box lid with the couple + score bar + streak/hearts
  first, data-driven featured game (most-played / daily pick), two medium
  duel tiles, library grouped by type as list rows, inactive nav labels now
  token #6E6884 (passes AA).
- Game scaffold restyled (paper board card, TurnPill stating the player to
  move in words); Tic Tac Toe board rebuilt as the pattern (paper card,
  hand-drawn grid, winning line, last-move tint, 120 ms placement pop).
  All other 15 boards restyled with boards/pieces suited to each game
  (Four in a Row discs with face marks, Checkers square-vs-round pieces,
  Reversi filled-vs-ringed discs, Draw and Guess palette fixed for both
  modes, and more) — presentation only, no game logic changed.
- Win screen is now a FULL SCREEN (`WinScreen.kt`, route `result/{gameId}?...`)
  replacing the old `EndGameDialog` (zero call sites left): trophy, score
  card with crown, hearts in marigold, streak, Rematch/Home, head-to-head
  link; draws and bot losses have proper states; one ~900 ms confetti burst,
  once, gated on animations. Rematch/Home exits act directly (the Phase 5
  interstitial gate was removed with the ads, 2026-12-11). Two races found
  and fixed on review: Rematch
  re-navigation and series-score double-increment on return.
- Renames: Connect Four → "Four in a Row", Battleship → "Sea Battle"
  everywhere the user sees them (code ids `connect_four` / `battleship`
  unchanged). Reversi, Word Duel, Draw and Guess kept (see design note).
- Fixes found on the way: dark-mode tints were near-white (coral text
  ~3.2:1) — tints now derived per theme/mode, worst text pairing across all
  8 themes x both modes is 4.50:1; dark P1 text lightened one step to
  #F1604E (4.66:1 on paper); a pre-existing Kotlin syntax error in
  `BingoScreen.kt` (local property with custom getter) that would have
  blocked any Gradle build; scaffold now scrolls (Draw and Guess opts out
  so canvas drags work); Quiz/Word/Duel chip rows scroll horizontally.
- Skipped: hearts pill in the game top bar (no data source in GameViewModel
  — needs HeartsRepository plumbing, follow-up); "Round X of Y" line under
  boards (no reliable round counter — draws don't increment scores, so none
  was invented); `values-night` colour variants for the vector tints (vectors
  use `@color/` refs, so this is a one-file follow-up).

Standalone unit tests: **822/822 PASS** (was 759/759 after Phase 5; +63 new
tests across the four workstreams: tokens/contrast, win-result mapping,
home game picker, Tic Tac Toe board UI, title renames, board helpers,
theme readability). One existing test expectation changed, and only to
reflect the dark-P1-text fix above. No existing test weakened or deleted.
Gradle was NOT run on this VM (sandbox TCP block); `assembleDebug` still
needs Muhammad's PC (Android Studio Panda 3 | 2025.3.3). No zip until all
7 phases are done.

Known limits (Phase 6): no Compose screen, font, vector drawable or theme
wiring has been compiled or rendered anywhere yet — the first Gradle build
on Muhammad's PC is the real check. Screenshot pass was code review only;
still needs a real phone, small (360x640) and large (430x932), light +
dark, for: all 16 boards (long player names at default and largest font
scale, top-bar title wrap); disc/stone visibility in Sunset Gold light and
Ocean Teal / Lavender Dream dark; Memory Match grid on large phone;
Quiz/Word chip-row scrolling and long option text; Word Duel tiles at
largest font scale; Bingo two cards + ball on small phone; Hangman keys at
large font scale; Draw and Guess on a small phone (guess field + Guess
button sit below the fold by design — confirm reachability); Reaction pad
label at largest font scale; Who Knows Me Best dare button wrapping;
rotation/landscape on all boards (the 5 partial-rotation boards: Sea
Battle, Couple Quiz, Draw and Guess, Reaction, Word Duel); all 8 shop
themes x light/dark spot-check on one canvas board and one tile board.
Daily XP still unbanked (Phase 4 limit, unchanged). The 5 non-snapshot
boards are still unencoded (Phase 4 item 9 partial, unchanged). Still
needs the live backend / a device: apply migrations phase 2 → 3 → 4 and
run the SQL test files; two-phone checks outstanding.

## Phase 2 — Auth (2026-12-11, workstream 1 of 4: auth screens + session routing)

Email-only auth; Google sign-in is removed (`signInWithGoogle`, the
`IDToken` provider and the `Google` provider are gone from the
interface, both repository implementations and every call site — the
only "Google" strings left are quiz content and explanatory comments).

- **New screens:** `AuthScreen` + `AuthViewModel` (sign in / sign up
  toggle, email + password + display name on sign-up, "Forgot
  password?" link, loading state on submit, repository error messages
  shown verbatim) and `ResetPasswordScreen` +
  `ResetPasswordViewModel` (sends the reset email, then a "check your
  email" state). No emojis in UI strings; Material 3, existing
  DuoPlayTheme. Routes `auth` and `reset-password` in `DuoPlayRoute`.
- **Session routing:** `AuthRepository.sessionState:
  Flow<AuthSessionState>` (`Loading` / `SignedIn(Profile)` /
  `SignedOut`) replaces the old nullable-profile check, which could
  not tell "still loading" from "signed out". `MainActivity` shows a
  loading screen until the session has finished loading AND the stored
  onboarding flag has been read, then picks the start destination
  (`AuthRouting.resolveStartDestination`): signed out -> `auth`;
  signed in + onboarding done -> `home`; signed in + onboarding not
  done -> `onboarding`. After sign-in/sign-up the auth route is popped
  off the back stack; after sign-out (Settings) the app navigates to
  `auth` with the back stack cleared.
- **Email confirmation:** sign-up with "Confirm email" on no longer
  throws a generic error when there is no session yet. It fails with
  the typed `EmailConfirmationRequired(email)`, and the auth screen
  shows a "check your email" state with a resend button
  (`resendConfirmation`) instead of an error toast.
- **Password reset / resend:** `AuthRepository.resetPassword` and
  `resendConfirmation`. Supabase impl uses supabase-kt 3.8.0
  `auth.resetPasswordForEmail(email)` and
  `auth.resendEmail(OtpType.Email.SIGNUP, email)`; the session stream
  uses `auth.awaitInitialization()` + `auth.sessionStatus`
  (`Initializing` / `Authenticated` / `NotAuthenticated` /
  `RefreshFailure`, the last treated as signed out). Verified against
  the 3.8.0 source on the `supabase/supabase-kt` 3.8.0 tag, not the
  stale supabase.com Kotlin reference (which still documents the
  pre-3.0 `gotrue` names). Local (offline) impl validates the email
  shape and returns success as a documented no-op — there is no
  server in offline mode — and sign-up never needs confirmation there.
- **Sign-out** now also drops the cached Supabase client
  (`SupabaseClientProvider.clear()`), so the next session load starts
  from storage; the local impl already cleared the cached profile.
- **Bug fixed on the way:** nothing ever called
  `setOnboardingDone(true)`, so every launch showed onboarding again.
  Completing onboarding (Get Started / Skip) now marks it done.
- **Tests:** 13 new pure-Kotlin tests (`AuthValidationTest` 4,
  `AuthRoutingTest` 5, `AuthSessionTest` 4) — standalone total is now
  **589/589 PASS**. No existing test was touched.
- **Honest limit:** Gradle cannot run on this VM (same sandbox TCP
  block as Phase 1), so `assembleDebug` and the Gradle unit tests were
  NOT run here — the Compose screens, Hilt wiring and Supabase
  repositories are verified by code review only. Still needs a device
  or the live backend: real sign-up email delivery, the confirmation
  link flow (deep-link handling of the link itself is Phase 5), the
  password-reset email, session restore after process death, and the
  sign-out -> auth -> sign-in round trip on two backends (Supabase and
  offline).

## Phase 2 — Offline mode (2026-12-11, workstream 2 of 4: local profile + named second player + id-leak guards)

Offline is a first-class mode, not a demo: the app runs fully on one
phone with no Supabase keys, and nothing fake leaks to Supabase when
keys are added.

- **Onboarding creates the local profile:** onboarding never created
  a profile before — the auth screen did, and offline sign-in derived
  the name from the email address. `OnboardingScreen` now has a "Your
  name" field on its last page (prefilled from the signed-in profile)
  and an `OnboardingViewModel` that persists it through the new
  `AuthRepository.ensureProfile(displayName)` — creates the profile
  when none exists, renames it when one does, never changes the id.
  Local impl stores it in DataStore; Supabase impl creates/updates
  the profiles row for the signed-in user. Skip and Get Started both
  run the same finish path; an empty field keeps the existing name
  (or "Player" when there is no profile at all).
- **Named second player, no fake invite code offline:** the old
  offline flow created a code on the device and accepted it back on
  the same device, inventing a second player with the literal
  `"player-two"` id. That flow is gone offline:
  `LocalPairingRepository.createInviteCode` / `joinWithCode` now fail
  with "Invite codes need Supabase. On this phone, add your partner
  by name instead." The replacement is
  `PairingRepository.addLocalPartner(displayName)`: the partner gets a
  stable generated uuid plus the typed display name, stored in
  DataStore (`partner_id` / `partner_name` in `PreferencesStore`),
  and the pair reuses an existing stored pair id when one is left
  over from the old flow. `Pair` gains `playerTwoDisplayName`
  (nullable, defaults to null so older rows still decode; never sent
  to Supabase — the Supabase impl maps its own `PairRow`). Adding a
  second partner fails until the user unpairs first, so the first
  partner's hearts and history cannot be orphaned. The Supabase impl
  of `addLocalPartner` fails: online, the partner is a real account
  that joins with an invite code. `PairingScreen` / `PairingViewModel`
  show the right flow per mode (`onlineConfigured` from
  `AuthRepository.isConfigured()`): offline -> "Add your partner by
  name"; online -> the unchanged invite-code + QR flow.
- **Names everywhere:** `resolvePlayerNames(profile, pair)` (pure
  Kotlin, `core/util/PlayerNames.kt`) is the one rule all screens
  share: player one is the profile name when the signed-in user is
  player one, player two is the profile name when the user is player
  two, else the stored partner name, else the "Player One" /
  "Player Two" role label. Home shows "Playing together with
  \<name\>" (and no longer shows an empty invite code for a local
  pair); Stats shows the names in head-to-head, per-player and
  per-game rows and resolves the leader id to a name instead of
  printing the raw profile id; all 16 game screens show the names in
  the score header, turn text and result dialogs via
  `GameViewModel.playerOneName` / `playerTwoName` and new
  `playerOneName` / `playerTwoName` params on `GameScreenScaffold`.
- **Offline features work with the local pair:** Shop, treats,
  dares, daily rewards and streaks all run against the local
  repositories with the real local pair ids (per-profile hearts
  balances were already keyed by profile id). No feature was
  disabled; the audit found the local repositories needed no change
  — the fake ids were produced by the callers, not the stores.
- **Real ids only (and a stats bug fixed on the way):**
  `GameViewModel` no longer uses `"player_one"` / `"player_two"`
  anywhere. A finished match records the pair's real ids, the
  profile id for player one, and the documented `"ONE"` / `"TWO"`
  slot labels (see `MatchRecord`) when a local game has no pair yet.
  The old stand-ins also broke stats — `winnerSlot` does not
  recognise them, so unpaired local wins used to count as draws;
  they now count correctly. Online mode on one shared phone without
  Supabase keys still works with no pair (local repository).
- **Id-leak guards:** `SupabaseIdGuard` (`core/util/`) rejects
  blank, `"local"`, `"player_one"`, `"player_two"`, `"player-one"`
  and `"player-two"` ids, plus `"ONE"` / `"TWO"` winner ids (a draw,
  null winner, is allowed). Every Supabase repository applies it:
  `SupabaseMatchRepository` (record, update, reads),
  `SupabaseLiveMatchRepository` (create, send, moves, observe, end),
  `SupabaseHeartsRepository` (balance, transactions, award, spend,
  claim, themes, treats, dares, restores), `SupabaseChatRepository`
  (messages, send, observe) and `SupabaseNotesRepository` (notes,
  save, delete, toggle). Writes fail with `Result.failure`; reads
  return empty results. `SupabasePairingRepository.joinWithCode`
  used to be untouched (workstream 3 owned the server function) —
  it now calls `join_pair` (see the workstream 3 section below); its
  ids come from the auth session, so no guard applies there.
- **Pairing prompt instead of a failed call:** where a feature needs
  a real pair and there is none, the UI says so instead of attempting
  the call. `GameViewModel.startOnlineMatch` refuses to start when
  Supabase is configured but there is no pair or no profile
  (connection ERROR; the scaffold shows "Couldn't start the online
  match. Check you're paired with your partner and signed in..."),
  `recordMatch` skips the server write and hearts in that case,
  `HeartsViewModel.buyTheme` shows "Pair with your partner first.",
  and Chat / Notes show a "Pair with your partner to chat / for
  notes" prompt with a working "Pair now" button when online and
  unpaired (offline they keep working with the "local" bucket, as
  before). The 16 game screens' `onlineRecord()` seeds still carry
  `pairId = "local"`, but that value is dead input: `startOnlineMatch`
  overwrites it with the real pair id (or the offline bucket) before
  any repository call, and refuses before any call when online
  without a pair.
- **Tests:** 28 new pure-Kotlin tests (`SupabaseIdGuardTest` 11,
  `PlayerNamesTest` 6, `LocalPairFactoryTest` 8,
  `PairSerializationTest` 3 — the last proves the new `Pair` field
  round-trips and that rows written before it existed still decode)
  — standalone total is now **617/617 PASS**. No existing test was
  touched. One test caught a real bug on the first run: the guard
  rejected a null winner id, which is a legitimate draw; the guard
  was fixed, not the test.
- **Honest limit:** Gradle cannot run on this VM (same sandbox TCP
  block as Phase 1), so `assembleDebug` and the Gradle unit tests were
  NOT run here — the Compose screens, Hilt wiring, DataStore
  persistence and Supabase repositories are verified by code review
  only. Still needs a device or the live backend: the onboarding
  name field and profile creation on a fresh install (both modes),
  adding a partner by name and playing a full two-player local game
  on one phone, the pairing screen in both modes, the online
  start-refusal and its error card, chat/notes pairing prompts when
  online and unpaired, and confirming no placeholder id ever reaches
  the Supabase tables. The offline invite-code rejection and the
  Supabase guard wiring are covered by unit tests at the pure-rule
  level only, not by an end-to-end run.

## Phase 2 — Server pairing & shared match (2026-12-11, workstream 3 of 4: SQL migration + repository wiring)

The server now owns match identity. Before this, each phone generated
its own match UUID and created its own matches row, so two phones
playing the "same" online game were in two different matches and never
saw each other's moves; joining with a code was a client-side
select-then-update, so two joiners racing one code could both get in.

- **Apply `supabase/migration_phase2.sql` first.** Run it once in the
  Supabase SQL Editor on the live project BEFORE shipping this build —
  the app calls the new functions through PostgREST rpc and filters on
  `matches.status`, so without it online join/start fails and stats
  come back empty. The file is rerunnable
  (`IF NOT EXISTS` / `CREATE OR REPLACE` / DO-block checks), and
  `supabase/schema.sql` carries the same objects, so a fresh install
  gets the identical schema without the migration. Do NOT run it
  against the live database from here — there is no live DB access on
  this VM; the file was verified by re-reading only.
- **What the migration adds.** `matches.status` (`'active'` /
  `'finished'` / `'abandoned'`, `NOT NULL DEFAULT 'active'`) with a
  CHECK constraint and the partial unique index
  `idx_matches_one_active_per_pair_game` — at most one active match
  per (pair, game). Backfill: a pre-existing row with a result
  (winner set, or either score above 0) becomes `'finished'`; every
  other row was a never-finished start row and becomes `'abandoned'`.
  Known limit: a finished 0-0 draw is indistinguishable from an
  unfinished start row, so it backfills as `'abandoned'` and drops
  out of stats. Three `SECURITY DEFINER` functions (all
  `set search_path = public`, all `REVOKE ... FROM public` +
  `GRANT ... TO authenticated`, so only signed-in users can call
  them): `join_pair(p_code text)` returns `SETOF pairs` — locks the
  pair row (`SELECT ... FOR UPDATE`) and rejects a missing code, a
  used code, a self-join, or a caller already a member of ANY pair
  (including their own waiting pair); `get_or_create_active_match(
  p_pair_id uuid, p_game_type text)` returns `TABLE(match_id uuid)` —
  the existing active match for (pair, game), or a fresh one, safe
  under concurrency via the partial unique index + `INSERT ...
  ON CONFLICT ... DO NOTHING` with a re-read fallback, so both phones
  get the SAME id; `end_match(p_match_id uuid, p_status text)`
  returns `text` — flips an active match to `'finished'` or
  `'abandoned'`, a no-op on an already finished/abandoned match, so a
  double end can never resurrect or re-finish one. `public.pairs`
  joins the `supabase_realtime` publication for the inviter refresh.
  The read policy on pairs is NOT widened.
- **The client uses the server id everywhere.** `LiveMatchRepository.
  createOnlineMatch(record)` now returns `Result<String>` — the server
  match id. `GameViewModel.startOnlineMatch` uses it for moves, the
  seed and the result, and exposes it as `onlineMatchId:
  StateFlow<String?>` for screens. The client id in the screen's
  `onlineRecord()` is only a template (pair + game) and is ignored.
  The 7 screens that derive a setup seed or gate setup on a match id
  (Bingo, Couple Quiz, Draw and Guess, Memory Match, Quiz Duel,
  Reaction, Word Duel) now collect `viewModel.onlineMatchId` instead
  of keeping their own client UUID; the other 9 screens needed no
  change. `SupabaseLiveMatchRepository` calls the rpc functions
  (supabase-kt 3.8.0: `supabase.postgrest.rpc(name, @Serializable
  params)` decoded with `decodeSingle`, verified against the official
  Kotlin reference); `LocalLiveMatchRepository` mirrors the contract
  in-memory (active match keyed by pair+game, fresh id after end).
- **Rematch ends the old match first.** `startOnlineMatch` awaits
  `endOnlineMatch` on the previous match BEFORE creating the new one
  — creating first would rejoin the old active match. There is no
  separate `rematchOnline()` helper: all 16 screens rematch the same
  way (`reset()` -> `startOnlineMatch`), so the end-before-create
  lives in `startOnlineMatch` itself. Leaving a game mid-match keeps
  it `'active'` (a deliberate rejoin: reopening the same game resumes
  it, moves replayed); the Rematch button is the way to start fresh.
- **Results finish the row through the server.** `MatchRepository.
  updateMatchResult` upserts winner/scores as before, then calls
  `end_match(id, 'finished')`. `MatchRecord` gains `status`
  (default `'finished'`, so older rows and LOCAL/BOT inserts still
  decode and count). Stats and history count ONLY finished matches:
  `SupabaseMatchRepository` filters `status = 'finished'` in its
  queries, `LocalMatchRepository` forces `'finished'` on writes and
  filters in `recentMatches`, and the pure helpers
  (`headToHeadFrom`, `perGameStatsFrom`, `ScoreboardEngine.
  playerScore` / `leaderId`) filter too, so an active row can never
  count as a 0-0 draw and an abandoned row never counts at all. The
  Room `matches` table has no status column (no schema change):
  it only ever stores finished rows, and rows reloaded from it
  default to `'finished'`.
- **The inviter learns the partner joined, live.**
  `PairingRepository.observeMyPair(): Flow<Pair?>` — the Supabase
  impl subscribes to Realtime UPDATEs on `public.pairs` and re-reads
  `myPair()` on each one; `PairingViewModel` collects it and updates
  state, which fires `PairingScreen`'s existing `onPaired`
  navigation. The collection job is cancelled in `onCleared`
  (viewModelScope is cancelled there too). Fallback:
  `PairingScreen` also refreshes on `ON_RESUME`
  (`LifecycleEventEffect`), covering a join that happened while the
  app was backgrounded. Offline the flow emits the stored pair once.
- **Join errors are mapped, not raw.** `join_pair`'s RAISE messages
  carry stable codes (`code_not_found`, `code_already_used`,
  `self_join`, `already_paired`, `not_authenticated`) and
  `SupabasePairingRepository` maps each to a user-facing string.
  Behaviour change: joining your OWN code now fails (it used to
  return your own pair as a success).
- **Tests:** 12 new pure-Kotlin tests (`ServerMatchFlowTest`) —
  same pair+game returns the same id (even with different client
  template ids), different game/pair returns a different id, end
  then create returns a new id, the rematch order (end before
  create, old moves still replayable), the seed is deterministic
  from the server id, moves use the returned id, and stats /
  scoreboard exclude active and abandoned rows — standalone total is
  now **629/629 PASS**. No existing test was weakened (the two
  `createOnlineMatch` tests still pass unchanged against the new
  `Result<String>` contract).
- **Honest limit:** Gradle cannot run on this VM (same sandbox TCP
  block as Phase 1), so `assembleDebug` and the Gradle unit tests
  were NOT run here — the Compose screens, Hilt wiring and Supabase
  repositories are verified by code review only, and the SQL was
  verified by re-reading, never executed. Still needs a device or
  the live backend: (1) apply `migration_phase2.sql` in the Supabase
  SQL Editor; (2) the two-user test below; (3) a two-phone online
  game in each mode, including a rematch; (4) the inviter refresh
  when the partner joins; (5) stats/history after an abandoned
  (quit mid-game) match.
- **Manual SQL validation (run in the Supabase SQL Editor, as two
  signed-in users — use the app on two phones, or two SQL Editor
  sessions with each user's JWT):**
  1. Inviter creates an invite code in the app; joiner joins with it
     — the join succeeds and the pair row has the joiner as
     `player_two_id`.
  2. A second user joins with the same code — it fails with
     `join_pair: code_already_used`.
  3. The inviter joins with their own code — it fails with
     `join_pair: self_join`.
  4. A user who is already paired joins with another code — it fails
     with `join_pair: already_paired`.
  5. Both phones start the same game online — both get the SAME match
     id (one row in `matches` with `status = 'active'`), moves from
     each phone appear on the other, and the setup seed matches.
  6. One phone taps Rematch — the old row is `'abandoned'` (or
     `'finished'` if it had a result) and a NEW active row exists;
     there is never a second active row for the same pair+game
     (`select * from matches where status = 'active'` shows at most
     one per pair+game).
  7. Finish a game — its row is `'finished'` with winner/scores, and
     it appears in Stats/history; quit a game mid-way — its row is
     `'abandoned'` and does NOT appear in Stats/history.
  8. Re-run `migration_phase2.sql` — it succeeds with no errors
     (rerunnable), and `schema.sql` run on a fresh project produces
     the same objects.

## Phase 2 — Match integrity, Realtime & chat (2026-12-11, workstream 4 of 4: the last Phase 2 workstream)

Audit of all 16 games' online sync, the three Realtime subscriptions,
and live chat. Three real bugs found and fixed, plus the chat made
live.

- **Joiner could never move in strict games (real bug, fixed).**
  `GameViewModel.expectedPlayerFor` used "my partner" for odd
  sequences — correct on the inviter's phone (partner is TWO) but
  wrong on the joiner's phone (partner is ONE), so the joiner's own
  moves at odd sequences rejected as `WRONG_PLAYER` while the turn
  indicator (driven by last-move parity) correctly said it was their
  turn. The move was dropped silently and the boards diverged. Fixed
  with the pure helper `domain/engine/OnlinePlayerSlots.kt`
  (`slotForPlayer`, `otherPlayerId`,
  `expectedPlayerForSequence`): the odd-sequence player is derived
  from the STARTING player, never from "my partner", so both phones
  agree on every sequence. Regression tests in
  `OnlinePlayerSlotsTest`, including a two-phone agreement test.
- **Slots and seeds audited, all 16 games.** Slots come only from the
  pair (`playerOneId` = ONE, joiner = TWO) on both devices, including
  rejoin — no screen overrides the slot with local state (the
  `onlineLocalActor` / `onlineActor` fallbacks exist only for one
  shared phone, where there is no Supabase pair). Every game that
  shuffles, deals or picks derives its randomness from the shared
  match id via `OnlineSetup.seedForMatch` (Memory Match, Bingo,
  Quiz Duel, Word Duel, Couple Quiz, Reaction go-delays, Draw and
  Guess round words) or sends the shared data itself in the setup
  envelope (Hangman word, Battleship fleet); the remaining
  `Random.Default` uses are local/bot only. Strict turns come from
  sequence parity + starting player; flexible turns from the folded
  engine state (`setOnlineTurn`); simultaneous rounds resolve only
  when both submissions are present, in player order
  (`SimultaneousSync` in the engines). Tic Tac Toe now replays from
  a fresh game like the other strict games instead of folding onto
  the current board.
- **Word Duel leaked the word (real bug, fixed).** The partner's
  guesses were shown with full coloured feedback during the round —
  each guess leaks letter information about the shared word. The
  partner's guesses now stay hidden until this device has finished
  the round (solved it, or used all 6 attempts); before that only
  the count of partner guesses is shown. The other simultaneous
  games already hid the partner's submission correctly (RPS shows
  only resolved rounds; Quiz Duel and Couple Quiz show a partner's
  answer only after you answered; Hangman never shows the word to
  the guesser; Draw and Guess shows the word only to the drawer).
- **Result recorded exactly once (rule + server guard).** RULE: in an
  online game on two devices only the slot-ONE phone writes the
  finished result (and the hearts + streak that go with it); the
  slot-TWO phone skips — see
  `OnlineMatchRecorder.isResultWriter` (unit-tested in
  `OnlineMatchResultOnceTest`). Both phones fold the same move list
  so they compute the same result, but not always at the same moment
  (a rejoining phone starts from 0-0 local scores; Draw and Guess
  timers run per device), so a second write could overwrite the
  first with a different result — and a second hearts award would
  credit both players twice, because awards are not idempotent
  (that double-credit is also fixed by this rule: only one phone
  awards now). Trade-off: if the slot-ONE phone dies at game end,
  the match stays `'active'` and out of stats — a lost result, not
  a wrong one. On one shared phone, and in LOCAL/BOT mode, the
  single device always writes. BACKSTOP:
  `OnlineMatchRecorder.shouldWriteResult` — `updateMatchResult`
  only writes into a row that does not exist yet or is still
  `'active'`; a write against an already `'finished'` row is a
  no-op success (first writer wins), and a late result never
  resurrects an `'abandoned'` row. Enforced in both
  `SupabaseMatchRepository` and `LocalMatchRepository`. A rematch
  uses a fresh match id, so the guard never blocks the next game's
  result. Stats already excluded active/abandoned matches
  (workstream 3) — verified, not redone.
- **Realtime: filtered, unsubscribed, surfaced, reconnected.** All
  three subscriptions (`observeMoves`, `observeMessages`,
  `observeMyPair`) now use a server-side filter in the
  `postgresChangeFlow` (`match_id` / `pair_id` / pair `id`,
  supabase-kt `filter { eq(...) }` per the official Kotlin
  reference), so the server only forwards this match's / pair's
  rows — the old moves flow re-read the table on every insert in ANY
  match, and chat shared one channel name for ALL pairs with no
  filter at all (chat now also uses a per-pair channel,
  `duoplay-messages-<pairId>`). The channel is unsubscribed in
  `try/finally` with `NonCancellable` when collection ends, so
  cancelling the collect job (screen exit) really leaves the
  channel. The join is awaited with a 15-second timeout
  (`subscribe(blockUntilSubscribed = true)`), and subscribe /
  collect failures propagate to the collector instead of being
  swallowed: `GameViewModel` sets connection ERROR,
  `ChatViewModel` / `PairingViewModel` show a message, and nothing
  crashes. Reconnect: the socket client re-joins the channel after
  a drop, and every re-SUBSCRIBE re-reads the table (plus a re-read
  right after the first subscribe), so moves/messages stored while
  disconnected are fetched even when no new insert arrives. The
  local implementations are unchanged (in-memory, same device
  only).
- **Chat is live now.** `ChatViewModel` only ever called the one-shot
  `messages()` (and re-read after each send) — the partner's
  messages needed a manual refresh, and `observeMessages` existed on
  the Supabase repository but was not in the `ChatRepository`
  interface and was never collected. It is now in the interface,
  implemented in `LocalChatRepository` (stored messages first, then
  a shared flow of new sends), and `ChatViewModel` collects it from
  startup, merging with the pure `core/util/ChatMessageMerge.kt`
  (dedupe by id, oldest first — unit-tested in
  `ChatMessageMergeTest`), so a sent message appears exactly once
  despite the Realtime echo. `sendMessage` no longer re-reads after
  sending. `ChatScreen` shows the live-chat error when the feed
  drops.
- **Tests:** 23 new pure-Kotlin tests (`OnlinePlayerSlotsTest` 8,
  `ChatMessageMergeTest` 6, `OnlineMatchResultOnceTest` 9) — standalone
  total is now **652/652 PASS**. No existing test was weakened.
- **Honest limit:** Gradle cannot run on this VM (same sandbox TCP
  block as Phase 1), so `assembleDebug` and the Gradle unit tests
  were NOT run here — the Compose screens, Hilt wiring and Supabase
  repositories are verified by code review only. Still needs two
  phones / the live backend: (1) strict games as the joiner
  (Tic Tac Toe / Connect Four / Gomoku — the joiner moves at odd
  sequences); (2) two-phone slot/seed/turn/result agreement in all
  modes, including a rejoin mid-game; (3) two-phone reconnect +
  missed moves/messages (kill the network mid-game, restore it,
  confirm the catch-up re-read); (4) live chat on two phones,
  including the sent-message echo appearing once; (5) one result
  row + one hearts credit per online game when both phones finish;
  (6) a rematch after a finished game records into the new row.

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
- **One matches row per online game.** `createOnlineMatch` returns
  the server match id (the single active match for the pair+game,
  created server-side by `get_or_create_active_match`) and
  `recordMatch` writes the finished result into that same row via
  `MatchRepository.updateMatchResult` (upsert, then `end_match`
  flips it to `'finished'`), so Stats counts no extra draw. LOCAL
  and BOT games still insert one fresh row each. A rematch ends the
  old match first, so it starts a fresh row.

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

## v1.6 kapt fix, second part (2026-12-10) — force Kotlin 2.0 libraries

v1.5 still failed `kaptDebugKotlin` with the identical error: "Provided Metadata
instance has version 2.1.0, while maximum supported version is 2.0.0", this time
while Room read the `Continuation` type of a DAO suspend method. The v1.5
diagnosis was incomplete: Supabase 3.0.2 itself is Kotlin 2.0, but
**kotlinx-serialization 1.8.0** — pulled in by supabase-kt 3.0.2 / Ktor 3.0.1
and resolved above our pinned 1.7.1 — is built with Kotlin 2.1.0 and depends
on kotlin-stdlib 2.1.0. Room 2.6.1's kapt processor reads kotlin-stdlib types
(`List`, `Continuation`) while processing DAO suspend methods, so the 2.1.0
metadata was still on the classpath.

Fix: `app/build.gradle.kts` now has a `configurations.all {
resolutionStrategy { force(...) } }` block pinning kotlin-stdlib 2.0.21,
kotlinx-coroutines 1.9.0, kotlinx-serialization 1.7.3 and kotlinx-datetime
0.6.1 — every Kotlin library on the compile classpath is now Kotlin-2.0-built.
Direct pins also updated: serialization-json 1.7.1 -> 1.7.3, coroutines-android
and coroutines-test 1.8.1 -> 1.9.0 (the versions supabase-kt 3.0.2 / Ktor 3.0.1
were built against). Supabase stays 3.0.2 / Ktor 3.0.1; AGP 8.5.2 / Kotlin
2.0.21 / compileSdk 34 unchanged. Tests still 576/576 standalone.

## Build it on your PC (Android Studio, Windows)

1. Use Android Studio **Panda 3 | 2025.3.3 (Patch 1 recommended)** or newer.
   Open this folder. Let it download Gradle 9.3.1 and the Android SDK
   (compileSdk 37, minSdk 26). Needs about 4 GB free RAM for the Gradle
   daemon — close other apps if the daemon is killed.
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

- Add your own keystore and sign the release bundle.
- Run the Supabase setup in `supabase/SETUP.md` — already done on
  2026-12-09 (schema + Hearts migration ran in the `duoplay` project,
  all 13 tables live). On your PC you still need to copy the Project URL
  + anon key into `local.properties` (see "Build it on your PC" above).
- Play Billing is **not** included; if you add a paid tier, wire it
  through Play Billing before release. There are no ads in the app
  (removed 2026-12-11), so there is no Remove Ads tier to sell.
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
- **Online matches write one matches row per game (fixed 2026-12-09,
  server-owned since workstream 3, 2026-12-11).**
  `createOnlineMatch` returns the server match id (one active match
  per pair+game) and `recordMatch` writes the finished result into
  that same row via `MatchRepository.updateMatchResult`
  (upsert: update when the row exists, insert when it does not, then
  `end_match` flips it to `'finished'`), so Stats no longer counts an
  extra draw per online game. A rematch ends the old match first and
  starts a fresh row. Verified by 13 standalone tests (see
  `docs/TESTING.md`) plus 12 more in `ServerMatchFlowTest`; the
  Supabase update path itself still needs its first Gradle compile
  on a PC.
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

## Phase 7 — Release readiness (2026-12-11, v1.13-phase7; THE LAST PHASE)

All 7 phases are done. The final source zip is built in this phase
(`duoplay-kotlin-source.zip` + versioned `duoplay-kotlin-source-v1.13.zip`
in `your_files/duoplay/`). No visual design changed (Phase 6 approved
look is untouched) and no economy/security logic changed (Phases 2-4
untouched). No existing test was weakened or deleted. Standalone unit
tests: **838/838 PASS** (was 822/822 after Phase 6; +16 new tests in
`Phase7ReleaseRulesTest`). Gradle was NOT run on this VM (sandbox TCP
block) — `assembleDebug`, `assembleRelease`, `bundleRelease` and lint
still need Muhammad's PC; see "Build it on your PC" below.
AdMob was removed after this phase (2026-12-11, v1.15): the current
standalone total is **818/818** (see the post-v1.13 note below and
`docs/TESTING.md`).

1. **AdMob IDs from BuildConfig — REMOVED 2026-12-11 (v1.15).** What
   this phase built: `app/build.gradle.kts` read `admob.appId`,
   `admob.bannerAdUnitId`, `admob.interstitialAdUnitId` from
   local.properties into BuildConfig fields (+ a `${admobAppId}`
   manifest placeholder); `AdsManager` used `AdMobIds.effectiveId()`;
   a Gradle task `verifyReleaseAdMobIds` failed release builds on
   test IDs. All of it is gone now — no AdMob code, dependency,
   ID or Gradle check remains, and no AdMob account or privacy
   message is needed for release.
2. **UMP consent flow — REMOVED 2026-12-11 (v1.15).** What this
   phase built: `monetization/ConsentManager.kt` gathered consent
   at every launch and `MainActivity` only loaded ads when it
   reported ads may be requested; Settings showed a "Privacy
   choices" row. All of it is gone with the ads — there is no
   consent form any more.
3. **Privacy policy + account deletion.** Settings has a "Privacy
   policy" row opening `AppLinks.PRIVACY_POLICY_URL`. Since
   programme v2 Phase 4 (2026-12-13) both pages are real static
   HTML in `docs/privacy-policy.html` and
   `docs/account-deletion.html`, written from the app's actual data
   use, and AppLinks points at GitHub Pages
   (`https://abdullah-584.github.io/duo-play/…`). Muhammad must push
   the files and enable Pages (Settings → Pages → Deploy from
   branch `main`, folder `/docs`) for the URLs to go live; a Gradle
   guard (`verifyNoPlaceholderUrls`) fails release builds if a
   placeholder URL ever returns. See `docs/RELEASE_CHECKLIST.md`. In-app deletion is server-side: new rerunnable
   `supabase/migration_phase5.sql` adds `delete_my_account()`
   (SECURITY DEFINER, granted to `authenticated` only, takes no
   arguments so a caller can only delete themselves). It deletes the
   caller's profile, hearts/transactions, themes, treats, dares,
   restores, own notes/messages, then the auth user. Shared history
   is kept per the Phase 4 archived-pair rule: matches and moves
   stay (winner/player go NULL), the pair survives with the partner
   promoted to player one (or player two nulled); only a
   sole-member pair is deleted with its history. Moves are never
   deleted (a gap would break live-play sequence ordering) and
   daily_challenges seed data is never touched. `schema.sql` carries
   the same function. The app calls it from `AuthRepository.
   deleteAccount()` (Supabase impl: rpc then sign-out; offline impl:
   wipes the Room cache + all preferences), behind a type-to-confirm
   dialog in Settings (type DELETE — pure rule
   `core/util/DeleteConfirmation.kt`, tested) that warns deletion
   is permanent, then signs the user out. New SQL tests
   `supabase/tests_phase5.sql` (T1 own-data delete + partner
   promotion, T2 sole-pair delete + no cross-user delete, T3
   unauthenticated rejected, T4 double-delete is a no-op) — parse
   checked with pglast, NOT run against the live database.
4. **Release signing.** `app/build.gradle.kts` reads
   `release.storeFile/storePassword/keyAlias/keyPassword` from
   local.properties into a `signingConfigs.release` — created ONLY
   when a keystore file actually exists. Without one, release builds
   sign with the debug key and print a warning instead of failing,
   so a machine without a keystore (and Play App Signing) still
   builds. NO keystore was created here and none is committed
   (`*.jks` / `*.keystore` are git-ignored). Muhammad creates his
   own on his PC, in the project root:
   `keytool -genkeypair -v -keystore duoplay-release.keystore -alias duoplay -keyalg RSA -keysize 2048 -validity 10000`
   (RSA 2048, ~27 years validity — past Play's 2033 minimum. Let
   keytool prompt for the store/key passwords; do NOT pass
   `-storepass` on the command line, it lands in shell history.)
   then fills in the four `release.*` properties from
   `local.properties.example`. Back up the keystore + passwords
   somewhere safe (offline copy, not only on the PC). Enrol in
   **Play App Signing** when creating the Play listing: this
   keystore then becomes only the *upload* key and Google holds the
   app signing key, so a lost upload key can be reset via Play
   Console support. Without Play App Signing, losing this keystore
   means a new app listing. The Play upload build MUST use the
   opt-in signing guard so a debug-signed bundle can never be
   uploaded by mistake:
   `gradlew.bat bundleRelease -Pduoplay.requireReleaseSigning=true`
   (or env `DUOPLAY_REQUIRE_RELEASE_SIGNING=1`). With the guard on
   and no keystore configured, the build fails immediately with a
   clear message. Default is off so CI/local `assembleRelease`
   stays green without a keystore.
5. **R8 + resource shrinking.** Release now sets
   `isMinifyEnabled = true` + `isShrinkResources = true`.
   `proguard-rules.pro` was rewritten from the audit: the Firebase
   rules are gone (Firebase is not a dependency — they were copied
   from another project), the blanket `-keep class io.ktor.**` keep
   is gone (Ktor ships consumer rules) and the blanket
   `-keep class com.google.android.gms.ads.**` keep is gone with the
   ads (AdMob removed 2026-12-11), Gson has no rule (not used), and
   each kept rule is documented (Room entities/DAOs, Hilt generated
   components, kotlinx.serialization serializers — every Supabase
   DTO goes through them — and the two WorkManager workers by name,
   so a reminder can never silently disappear). The minified bundle
   was NOT built here (Gradle blocked); it is a PC item
   (`assembleRelease`, then install and smoke-test the release
   build — especially the Supabase rpc calls and Room, which R8
   touches).
6. **Room migrations.** The destructive migration is gone.
   `AppDatabase` is now version 3 with `exportSchema = true`
   (schema JSON lands in `app/schemas/` on the first PC build;
   commit it). `MIGRATION_2_3` adds `matches.status` (default
   'finished' — every pre-migration row was a completed local game)
   and the entity/model mapping now carries the status instead of
   dropping it on every local round-trip. There is deliberately NO
   v1 -> v2 Migration object: the v1 schema was never recorded (no
   exported schema, no migration object before this phase), so it
   cannot be reconstructed with certainty; v1 installs rebuild
   destructively via `fallbackToDestructiveMigrationFrom(1)` — safe
   because the local database is only a cache and v1 never shipped
   to Play.
7. **Backup rules.** New `res/xml/backup_rules.xml` (Auto Backup)
   and `res/xml/data_extraction_rules.xml` (Android 12+ cloud
   backup + device transfer), wired in the manifest. Both exclude
   `datastore/` (DataStore preferences AND the Supabase session
   token — supabase-kt persists its session in a DataStore file
   whose name the library manages, so the whole directory is
   excluded) and `database/` (Room cache + WorkManager DB, so a
   restore can never resurrect deleted data or re-fire old
   reminders). After a restore/transfer the user signs in again and
   re-syncs; theme settings also reset (accepted trade-off).
8. **Strings + accessibility.** All static user-visible strings in
   the top-level screens, the game screens and the notification
   dialogs moved to `strings.xml` (102 new entries + 4 new
   content-description entries; existing entries reused where the
   text already existed), and every `Icon` now has a
   `contentDescription` (decorative icons use `null` explicitly).
   Settings/Profile screens are fully resourced. Two fixes from
   inspection: WinScreen Rematch/Home buttons changed from fixed
   `56.dp` height to `heightIn(min = 56.dp)` so they grow instead
   of clipping at the largest font scale; MainActivity "Loading…"
   uses a resource. NOT done (needs a Gradle build to verify):
   interpolated strings (`"Balance: ${...} hearts"` and ~60 more)
   still live in code — converting them to formatted resources
   (`stringResource(R.string.x, arg)`) is a follow-up, not
   attempted blind here. Large-font and 360dp-width checks remain
   PC items (see the checklist below).
9. **Docs.** README (this section + two-phone checklist),
   `supabase/SETUP.md` (migration order 2→3→4→5, keystore,
   privacy policy + account deletion, data-safety pointers; the
   stale Google-provider step is marked removed — auth is
   email-only since Phase 2), `docs/TESTING.md`
   (838/838 + `tests_phase5.sql`), `VERSION.txt` (v1.13-phase7),
   `local.properties.example` (release.* properties only — the
   admob.* properties were removed with the ads in v1.15).

### Post-v1.13 fixes (2026-12-11 evening, v1.14 — no app-code change)

All three SQL suites now pass live against the real database
(migrations 2–5 applied live the same evening):
`tests_phase5.sql`, `tests_phase4.sql` and `tests_phase3.sql`
(T1–T20). Along the way the tests caught two real `restore_streak`
bugs — a validation on a value the function ignores (would have
broken streaks over 365 days) and a repeat restore returning the
wrong error — both fixed in `migration_phase4.sql` + `schema.sql`
and re-applied live. `tests_phase3.sql` also gained a harness rule:
the SQL Editor runs a pasted script as one transaction, so the
internal-write flag must be reset to 'off' at the start of every
authenticated block (see the file header). No app code changed;
unit tests still 838/838 standalone.

### Post-v1.16 fix (2026-12-11, v1.17 — Pairing screen crash)

Tapping "Pair now" crashed the app for every unpaired user: the
Pairing screen computed "paired" as `pair?.archivedAtEpochMs == null`,
which is also true when there is no pair at all, so the status text
read the pair's name from a pairing that does not exist the moment
the screen opened — and the screen also tried to navigate away as if
paired. Fixed to check the pair exists first (the same form the Home
screen already used). No other screen had this pattern. Unit tests
unchanged at 818/818 standalone.

### Post-v1.15 fixes (2026-12-11, v1.16 — docs only, no app-code change)

The v1.15 AdMob removal deleted all ad code, but five current
instructions still told Muhammad to do ad work: the two-phone
checklist still said an interstitial appears after 2 finished
games (it never does now), the Phase 7 known-limits paragraph
still listed the UMP form as a PC item and said a consent form
appears after a privacy message is created in the AdMob console,
the docs list still pointed at admob.* properties that no longer
exist in `local.properties.example`, and both data-safety pointers
(README + `supabase/SETUP.md`) still declared an advertising ID
collected by the AdMob SDK — the README one was also garbled
mid-sentence. All five are fixed here: no ads, no advertising ID,
no UMP, no AdMob account or privacy message anywhere in the
current instructions. The Phase 5/6/7 history sections still
describe what the ads originally were — that is history, not
instructions. Unit tests unchanged at 818/818 standalone.
### Phase 8 — UX Pilot redesign (2026-12-11, v1.18)

Whole app restyled to the 19-screen UX Pilot reference (spec:
`docs/REDESIGN_UXPILOT.md`, renders `docs/uxpilot-ref/pg-01.png` …
`pg-19.png`). Dark-first palette (`#1C1433` background, `#241B3A`
cards, coral/teal/gold — the same hex as the Phase 6 dark tokens),
default theme mode now dark (Light/Dark/System setting kept), floating
5-tab pill bottom nav (Home / Games / Together / Rewards / Profile).
New screens: Games library (`games`), Daily challenges (`challenges`,
Rewards landing), Hearts (`hearts`). Game details (lobby) restyled;
all 16 boards + Win screen restyled (light paper Tic Tac Toe, dark
Four in a Row / Memory / Reversi / Checkers, ScoreCards + HintBar
scaffold); Profile / Stats / Settings / Auth / Onboarding / Pairing
restyled; Notes / Chat / Treats restyled with section switchers.
Presentation only — no ViewModel, repository, engine or economy
change; Hearts amounts unchanged. Honest gaps (no fake data was
invented): partner-online presence does not exist anywhere in the
app, so no screen claims the partner is online and the Home bell
shows no unread dot (no read state exists); the Win screen shows no
XP card (no per-match XP exists — Hearts + streak only); the
all-tasks bonus card claims no amount (no bonus payout exists in
the economy); achievements are the 7 real milestones, not 24; the
weekly chart is derived from the 10 recent matches. Coordinator
fixes at merge: IconChip/ModeRow accept Material icons, GhostButton
gained `enabled`, `onSelect` → `onSelected` call sites, nav calls
corrected to the real Challenges/Hearts signatures, Notes switcher
and Profile/Settings navigation wired, welcome-screen buttons open
Auth in sign-up/sign-in mode, Profile gained a Statistics link.
357 new strings merged into `strings.xml`. Tests 819/819 standalone
(DuoPlayTokensTest 21, was 17). Gradle/lint/release bundle and the
two-phone checklist remain PC items.

Deliberately narrowed: item 6 has no v1 -> v2 migration (v1 schema
unrecorded — see above); item 8 leaves interpolated strings in code
(needs a compiler to verify the format-arg conversions); the
minified bundle, lint, Room schema export and all device checks
are PC items (Gradle cannot run here).

Known limits (Phase 7, unchanged from before unless noted): daily
XP is now banked (v1.19, Fix 2 — see below); the 5 non-snapshot boards are still
unencoded (Phase 4 item 9 partial); read failures are still
invisible by interface design (Phase 4); no Compose screen, font,
vector, Room migration or R8 output has been compiled or rendered
anywhere yet — the first PC Gradle build is the real check for all
of it. There is no UMP/consent flow any more (AdMob removed
2026-12-11, v1.15) and no AdMob account or privacy message is
needed.

## v1.19 — the four missing bits: presence, XP, bonus, achievements (2026-12-12)

Spec: `docs/FIXES_UXPILOT_GAPS.md` (all four sections). Migration
`supabase/migration_phase6.sql` + tests `supabase/tests_phase6.sql`
(READY FOR LIVE APPLICATION — not run against the live database);
`supabase/schema.sql` carries the same objects identically (verified
byte-identical). The app code and migration_phase6 MUST ship together:
the new rpc calls (`award_match_xp`, the 4-argument `claim_daily`,
`claim_all_tasks_bonus`) fail on an old server.

### Fix 1: partner online status (Realtime presence)

`PairingRepository.observePartnerOnline` joins a per-pair Realtime
presence channel (`"duoplay-presence-<pairId>"`, supabase-kt 3.8.0
`presenceDataFlow` / `track`, verified against the official docs) and
reports true only while the partner's user id is in the server-sent
presence list; it emits false first (no presence data yet), re-tracks
on every SUBSCRIBED (a reconnect drops the old track), and untracks +
unsubscribes when collection ends. No fallback migration was needed —
presence is transport state, not a table — and no new dependency (the
app already used realtime-kt). Home hero pill: teal "{partner} is
online" / muted "Offline". Chat header: "Online · Private space" teal
/ "Offline" muted. Online is never claimed without presence data.
Known 3.8.0 limitation (fixed upstream in 3.9.0): after a reconnect a
stale presence entry can briefly survive until the server's leave
arrives, so a just-disconnected partner can read online for a few
seconds longer than the socket lived. Home bell unread dot: real
unread partner messages since Chat was last opened — a client-side
DataStore last-read watermark per pair (`ChatUnread.hasUnread`;
`ChatViewModel` advances the watermark on open). The dot shows only
when there really are unread partner messages; the bell navigates to
Chat as before.

### Fix 2: server-banked XP + level curve

Level curve — ONE formula, implemented identically in Kotlin
(`domain/engine/LevelCurve.kt`) and SQL (`xp_threshold_for_level` /
`level_for_xp`): XP needed to REACH level L (cumulative) =
`25 * (L-1) * (L+2)`. L2=100, L3=250, L4=450, L5=700, L6=1000,
L7=1350, L8=1750, L9=2200, L10=2700, L11=3250, then the formula
continues. Progress inside a level = xp − threshold(level); next
level at threshold(level+1). `profiles.level` is recomputed from
`profiles.xp` in the same transaction as every XP award
(`apply_xp_gain`), so the two can never disagree. Boundary values
are pinned by `LevelCurveTest` (Kotlin) and `tests_phase6.sql` T1
(SQL).

XP amounts (server is the authority; the client only mirrors them in
`EconomyServerRules`): per match — win 40, draw 20, loss 10, bot win
20 (`award_match_xp`, idempotent per match, pays both members, returns
the caller's gain + new total + level); daily — challenge 50–150 and
task 50–100 in steps of 10, the engine's actual `xpReward` values
(`DailyChallengeEngine`), banked atomically with the hearts by the
4-argument `claim_daily` overload. The 3-argument `claim_daily` is
unchanged (its tests_phase3 assertions still hold — re-checked by
tests_phase6 T16). The server cannot compute the daily XP itself
(the engine generates it with Kotlin Random seeded from the date
hash, which Postgres cannot reproduce), so the overload validates the
client-sent amount against the range + step and rejects anything else
(`invalid_xp`); exposure is bounded to at most 150 XP, once per day
per kind. Milestones bank XP too (7-day 50, 30-day 100) in the same
transaction as their hearts (`award_milestone` redefined; hearts
amounts, streak verification and error codes unchanged). XP has its
own ledger (`xp_transactions`, same idempotency indexes and RLS as
`hearts_transactions`); direct client writes to it are revoked.

App: `GameViewModel.recordMatch` calls `award_match_xp` after the
result is recorded (same slot-ONE result-writer rule as Hearts) and
exposes the banked value as `lastMatchXpGained`; the Win screen
shows it as a teal star card ("+N XP gained"), hidden until it lands
— never a guessed number. Daily claims go through
`HeartsRepository.claimDailyWithXp` and report the real banked XP in
the confirmation message. Profile already reads the real
`profiles.xp` / `profiles.level` (via `HomeViewModel` state); the
Stats level card reads the same real values (`StatsScreen` takes the
profile from `HomeViewModel`) and uses `LevelCurve` for the "X / Y
XP" denominator and progress bar. Offline mode banks XP into
the device XP total (`PreferencesStore`); online the server is the
authority. Standalone tests: 873/873 (819 + 12 ChatUnreadTest + 20
LevelCurveTest + 4 AllTasksBonusTest + 18 AchievementsTest).
Live application note: PostgREST resolves the `claim_daily` overload
from the arguments sent (4 args → the 4-arg version); verify the
app's rpc call live after applying the migration.

### Fix 3: all-tasks bonus (real payout)

`claim_all_tasks_bonus(p_pair_id, p_date)` pays **+30 Hearts and
+50 XP**, once per day **per pair** (first claimer only), and only
when the caller really claimed all three daily tasks for that date —
the server verifies the three task claims from its own hearts ledger
(`daily_task:<id>:<date>` rows) before paying and refuses with
`not_all_tasks_claimed` otherwise; a second claim for the pair on the
same date is refused with `already_claimed` (advisory lock per pair
plus the per-profile unique index as backstop). Amounts are computed
server-side, never taken from the caller. The XP is banked by the
shared `apply_xp_gain` helper, so the level comes from the one curve
— no inline copy of the formula lives in the bonus function. The
bonus writes no `xp_transactions` row: the hearts ledger row
(`daily_all_tasks_bonus:<date>`, +30) is the audit trail for the
bonus as a whole, and the +50 XP is fixed, so the payout is
reconstructible from it (widening the XP partial unique index would
also change the `ON CONFLICT` arbiters in `claim_daily` and
`award_milestone` — not worth the risk for a fixed-amount payout).
The bonus card on the Challenges screen shows the claim button only
when all three tasks are claimed; before that it shows "Unlocks when
all three tasks are claimed" with the real N/3 count, and on success
it shows the real payout. Interpretation flag: the card's (and the
ViewModel gate's) claimed state reads the CALLER's own ledger, so a
bonus the partner claimed is only learned on tap — the server then
refuses with `already_claimed` and the app says "Reward already
claimed."

### Fix 4: achievements 7 → 24, all real

Exactly 24 achievements, defined in `domain/model/Achievement.kt`
as a pure `evaluate()` over stats the app already computes: wins,
draws, games played, per-game wins, streak days, hearts earned total,
daily-task/challenge completions, treats/dares completed. Each has
locked/unlocked state and progress text ("5 of 7", never "12 of 10").
The 7 original milestone names are kept where they fit (First Win,
5 Day Streak, Draw Master, 14 Day …). `StatsViewModel`'s
`buildMilestones` became `buildAchievements`; Profile shows the real
"N of 24" (achieved count + `achievements.size`); Stats shows the
same achievement chips plus the level card. No achievement claims
progress the stats do not support.

Reconciliation notes (v1.19 coordinator pass): the bonus SQL fragment
was merged into `migration_phase6.sql` as section 6 and its tests
into `tests_phase6.sql` as B1–B8 (after T1–T17, before the teardown;
the B suite reuses the T suite's test UUIDs sequentially, separated
by the teardown); the fragment files were deleted. The bonus
function's inline level computation was replaced with the shared
`apply_xp_gain` helper. `schema.sql` was re-mirrored and verified
byte-identical to the merged migration. No signature conflicts
between the four fix passes: `HeartsViewModel` carries both the Fix 2
claim methods and Fix 3's `claimAllTasksBonus`; `Repositories.kt`
carries `awardMatchXp`, `claimDailyWithXp` and `claimAllTasksBonus`
with both Supabase and local implementations. Defect sweep: no
TODO/FIXME/XXX in the touched code; the one `!!` in touched
presentation code (`ChatScreen` error text) is guarded by a null
check; the v1.17 PairingScreen fix is intact; no AdMob, no new
dependencies, no fake data.

## Build it on your PC (final)

Android Studio Panda 3 | 2025.3.3 (Patch 1 recommended). AGP 9.1.1 /
Gradle 9.3.1 / Kotlin 2.4.21. First, in the Supabase SQL Editor, apply
in order `migration_phase2.sql`, `migration_phase3.sql`,
`migration_phase4.sql`, `migration_phase5.sql`, `migration_phase6.sql`
(v1.19 — the new rpc calls fail on an old server, so the app code and
this migration must ship together), then run
`tests_phase3.sql`, `tests_phase4.sql`, `tests_phase5.sql`,
`tests_phase6.sql` (all four
print only PASS notices on a clean run; migrations 2–5 were applied
live on 2026-12-11 evening and all three suites passed live the same
evening — re-running them is safe, they are rerunnable and clean up
after themselves). Then:

```bat
copy local.properties.example local.properties
:: fill in supabase.url, supabase.anonKey, and (for a
:: signed release) the release.* keystore properties.
keytool -genkeypair -v -keystore duoplay-release.keystore -alias duoplay -keyalg RSA -keysize 2048 -validity 10000
gradlew.bat testDebugUnitTest
gradlew.bat lint
gradlew.bat assembleDebug
gradlew.bat assembleRelease
:: Play upload build — signing guard ON (fails if no keystore):
gradlew.bat bundleRelease -Pduoplay.requireReleaseSigning=true
```

What to check: `app/schemas/` gains the v3 schema JSON (commit it);
install the release APK on a phone and smoke-test sign-in, one game
and a Supabase rpc (buy a theme — proves R8 kept the serializers).
There are no ads in the app any more, so nothing ad-related needs
checking.

## Two-phone release checklist

Run through this on two real phones (A and B) with the release build
before uploading to Play. Tick each item; anything failing goes back
as a bug, not a "check later".

1. Sign-up: A and B each create an account by email; the
   confirmation email arrives; the link signs them in; sign-out from
   Settings returns to auth with the back stack cleared.
2. Pairing: A creates an invite code (QR shows); B joins with it;
   both phones show the same pair. A `duoplay://join/CODE` link
   opened on B (cold, and while signed out) joins the pair.
3. All 16 games: play a full online game of each (Tic Tac Toe,
   Four in a Row, Memory Match, Rock Paper Scissors, Quiz Duel,
   Word Duel, Dots and Boxes, Gomoku, Sea Battle, Checkers, Reversi,
   Hangman Duel, Bingo Duel, Draw and Guess, Reaction Race, Couple
   Quiz). Both phones agree on the board, the score and the winner;
   Stats shows exactly one finished match per game, no extra draw.
4. Rematch: after a game, Rematch on either phone starts a fresh
   game (old match ends first — no two active matches for one
   pair+game); no ad appears — Rematch/Home go straight to the
   next screen (AdMob removed 2026-12-11, v1.15).
5. Reconnect: kill the app mid-game on A, reopen — the game
   resumes from the shared match; moves made while offline appear
   after reconnect.
6. Chat: a message sent on A arrives on B live (once, no echo
   duplicate); reactions work.
7. Notes: create, edit, pin, checklist and delete on A; B sees the
   change. A note reminder fires at its time; the 8pm reminder
   fires; turning notifications off cancels them.
8. Rewards: winner +10 hearts (5 vs bot, 3 draw, 1 loss), exactly
   once per match even when both phones finish; buy a theme in the
   Shop (balance drops by the exact price, theme applies on both
   phones and stays equipped after restart); send a treat and a dare,
   accept and complete them (dare completion +10 to the recipient);
   claim a daily reward twice (second claim fails); restore a streak
   after missing exactly one day (50 hearts first, restores the
   previous length).
9. Streak: play one game per day on both phones — both agree on the
   streak length; a 7-day milestone pays 25, 30-day pays 100.
10. Unpair: A unpairs (confirmation shown); matches, messages and
    notes stay readable; neither phone can start a new online game
    until paired again.
11. Account deletion: on B, Settings → Delete account → type
    DELETE → confirm. B is signed out and its local data is wiped;
    A's profile, hearts, notes, messages and the shared match
    history are untouched; the pair now lists A as player one.
    (Do this LAST — it deletes the test account.)
12. Accessibility + layout: largest font scale on both phones (no
    clipped buttons or titles on Home, all 16 boards, Win screen);
    360dp-wide phone (no horizontal clipping); light + dark on all
    16 boards; all 8 shop themes on one canvas board and one tile
    board.
13. Rotation: rotate mid-game on all 16 boards (the 5 partial ones
    — Sea Battle, Couple Quiz, Draw and Guess, Reaction, Word Duel
    — restart the board but keep the score).
14. No ads: the app shows no ads anywhere (AdMob removed 2026-12-11) — no banner on Home, no interstitial between games, no consent form on first launch.

## Play Console — data safety form (pointers for Muhammad)

Answer from what the app actually does (see the privacy policy you
host — the form must match it): email address + display name
(account), chat messages + notes (user content, shared with the pair
only), game/match history (app activity), hearts/transactions
(purchases — in-app virtual currency only, no real-money payments
in the app). The app shows no ads and collects no advertising ID
(AdMob removed 2026-12-11, v1.15). Data is encrypted in transit by
Supabase; data can be deleted in-app via Settings → Delete account
AND via the web deletion page in `docs/account-deletion-page.md` —
put that URL in the store listing). The app does NOT collect
location, contacts, photos, or precise device identifiers, and
does NOT sell data.
