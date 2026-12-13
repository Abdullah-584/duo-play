# Phase 2 design — realtime reliability (programme v2)

Status: IMPLEMENTED 2026-12-13 (coordinator + 4 implementers). Standalone tests 927/927; tests_phase7 31 PASS on local Postgres 16.2, regression suites phase3-6 green. migration_phase7 NOT applied live — Muhammad must approve; client and migration ship together. Coordinator addition during reconcile: matches.started_by (Home invite self-filter).
Implementers: build to these contracts exactly; if code contradicts a
contract, stop and report instead of improvising a different shape.

## Defects confirmed in code (before fix)

1. `GameViewModel._onlineIsMyTurn` defaults **true** and `stopOnlineMatch`
   resets it to true; `sendOnlineMove` silently returns when
   `activeOnlineMatchId == null` (match still loading / create failed) while
   the screen has already drawn the move → boards diverge. Connection state
   exists (`OFFLINE/WAITING/CONNECTED/ERROR`) but WAITING means "no partner
   move yet", not "subscribed and safe to tap".
2. Failed `sendMove` only sets ERROR; no retry, move lost for the partner.
3. `moves_all` policy: any pair member can insert/update/delete any move
   row in the pair, with any `player_id`, into any match (even finished).
   Only client insert path is `SupabaseLiveMatchRepository.sendMove`
   (verified by grep). Bot/local play never touches `moves`.
4. No `last_activity`; `get_or_create_active_match` rejoins an active match
   forever, however old. Leaving calls `end_match('abandoned')` from
   `stopOnlineMatch` — one player leaving abandons for both.
5. Result-once = slot-ONE phone only (`OnlineMatchRecorder.isResultWriter`);
   `updateMatchResult` refuses non-active rows, so if slot two rematches
   first (`end_match('abandoned')`), slot one's result write is dropped.
6. `observeMoves`/`observeMessages` re-select the whole table on every
   realtime insert (conflated signal → `emitUnseen()` full re-read).
7. No polling/backfill except reconnect re-read. A missed event while the
   socket stays up is never repaired.
8. Presence exists per-pair (`duoplay-presence-<pairId>`, Home/Chat) but not
   per-match; no Home invite when partner starts a game. `matches` is
   already in the `supabase_realtime` publication.
9. Reaction/Draw/Quiz timers use device clocks; no server time source.
10. Every game screen folds the whole `onlineMoves` list on each change
    (`LaunchedEffect(onlineMoves) { for (move in onlineMoves) … }`).
11. Chat send is not optimistic; no pending/failed state; history is a
    fixed latest-50 with no pagination.
12. Repository reads swallow errors → empty lists (e.g.
    `SupabaseChatRepository.messages`, `movesFor`, `recentMatches`).

## No unique index on (match_id, sequence) — verified

Flexible/simultaneous games legitimately produce two moves with the same
sequence: both phones pick `nextSequence` at the same moment (RPS, quiz,
bingo, reaction), and `OnlineMatchSync.isUnseenStaleMove` exists precisely
to accept that twin. A unique index would reject the second twin and break
those games. Idempotency is by move **id** (client UUID, PK) instead.

## Locked contracts

### Connection state (item 1) — owner A, consumed by B

```kotlin
enum class OnlineConnectionState { OFFLINE, CONNECTING, READY, RECONNECTING, ERROR }
```
Replaces WAITING/CONNECTED everywhere (grep must return no WAITING/CONNECTED
connection usages). Semantics:
- CONNECTING: `startOnlineMatch` called, match id / initial moves / channel
  subscribe not all done. Input blocked.
- READY: match id known, initial moves applied, channel subscribed.
  Input allowed when it is my turn.
- RECONNECTING: was READY, channel dropped (status != SUBSCRIBED after
  first subscribe) or poll/backfill failing. Input blocked for new moves
  (outbox still holds already-made moves). Returns to READY on re-subscribe
  + backfill.
- ERROR: create failed / no pair / subscribe timeout. Input blocked,
  retry affordance.
- `_onlineIsMyTurn` initial value **false**; `stopOnlineMatch` sets false.
- `sendOnlineMove` when not READY: still enqueue to outbox if a match id
  exists (move was drawn); if no match id yet, queue in VM pending list and
  flush when READY. Never silently drop. (Screens also gate taps, so this
  is the backstop.)

Repository signal: `observeMoves(matchId, onSubscribed, onDisconnected)`
callbacks (default no-op params so Local impl stays trivial).

### Outbox (item 2) — owner A

Pure Kotlin `domain/engine/MoveOutbox.kt`:
- FIFO queue of `LiveMove`; `enqueue(move)`, `peek(): LiveMove?`,
  `markSent(id)`, `recordFailure(id, nowMs): Long` (next retry epoch ms),
  `dueMoves(nowMs): List<LiveMove>`, `pendingCount`, `clear()`.
- Backoff per move: 1s, 2s, 5s, then 5s cap. Order preserved: only the
  head is sent; a stuck head blocks later moves (sequence order matters).
- VM retry loop job while outbox non-empty; flush triggers: enqueue,
  backoff expiry, READY transition, foreground, network return.
- `pendingMoveCount: StateFlow<Int>` on GameViewModel → scaffold shows
  "Not sent yet…" indicator when > 0.
- Duplicate-key from server = success (see submit_move 'duplicate').

### SQL migration_phase7 (items 3,4,5,9) — owner C, client A

Rerunnable, mirrored identically into schema.sql, NOT applied live.
1. `matches.last_activity timestamptz not null default now()` (add column
   if not exists) + trigger `trg_moves_last_activity` AFTER INSERT ON
   moves → update matches set last_activity = now().
2. `submit_move(p_id uuid, p_match_id uuid, p_pair_id uuid,
   p_move_json jsonb, p_sequence int, p_created_at_epoch_ms bigint)
   returns text` SECURITY DEFINER: auth required; caller pair member;
   match exists, belongs to p_pair_id, status='active'; player_id forced
   to auth.uid(). If p_id already exists: same match+player → return
   'duplicate', else raise. Else insert, return 'inserted'.
3. Moves policies: drop `moves_all`; `moves_select` (pair member) only.
   No insert/update/delete policy → direct writes denied for
   authenticated; submit_move (definer) is the only write path.
4. `get_or_create_active_match` returns
   `table(match_id uuid, resumed boolean, move_count int)`; active match
   with last_activity older than 6 hours → set 'abandoned', create fresh
   (resumed=false). Existing fresh active → resumed=true + move count.
   NOTE return-type change: drop function if exists first (create or
   replace cannot change return type). Client ships with migration.
5. `start_new_match(p_pair_id uuid, p_game_type text)` same return shape:
   member check; abandon current active match for pair+game (if any);
   create fresh; resumed=false, move_count=0.
6. `finish_match(p_match_id uuid, p_winner_id uuid, p_score_one int,
   p_score_two int) returns table(status text, winner_id uuid,
   score_one int, score_two int, already_finished boolean)` SECURITY
   DEFINER, advisory xact lock on match id: member check; if finished →
   return stored row, already_finished=true; if active → write result,
   status='finished', already_finished=false; if abandoned AND has moves
   → same as active; if abandoned without moves → return row unchanged,
   already_finished=true (nothing to record). Winner must be null or one
   of the pair's two player ids, else raise.
7. `server_time() returns timestamptz` stable, granted to authenticated.
8. Grants/revokes follow existing pattern (revoke public, grant
   authenticated). tests_phase7.sql: outsider + wrong-player + duplicate
   + finished-match submit + stale abandon + finish idempotency +
   abandoned-with-moves finish + server_time. Prove: stub → schema →
   migration_phase7 → migration_phase7 again → tests_phase7; regression
   tests_phase3–6 on stub+schema (schema now includes phase7 objects).

Client (A): `createOnlineMatch` returns `Result<OnlineMatchInfo>`
(matchId, resumed, moveCount); `startNewOnlineMatch(record)` same;
`finishOnlineMatch(matchId, winnerId, scoreOne, scoreTwo):
Result<FinishResult>`; `sendMove` via submit_move rpc; `movesSince(matchId,
afterSequence): Result<List<LiveMove>>`; `serverTimeMs(): Result<Long>`.
Local impls mirror semantics in-memory.

### Resume offer (item 4) — A exposes, B renders

`GameViewModel.resumeOffer: StateFlow<ResumeOffer?>` where
`data class ResumeOffer(val moveCount: Int)` set when resumed &&
moveCount > 0. `acceptResume()` clears it. `startNewFromResume()` clears
it and restarts via start_new_match, resetting sync/moves. Scaffold/game
screen shows dialog: "Resume game in progress? (N moves played)" /
[Resume] [Start new]. Leaving a game no longer abandons the match:
`stopOnlineMatch` only unsubscribes (no end_match) — abandon happens via
6-hour rule, start_new_match, or rematch-after-finish. Rematch: await
pending finish, then end_match('abandoned') is unnecessary if finished;
for unfinished rematch use start_new_match path.

### Finish flow (item 5) — owner A

recordMatch online: BOTH phones call finishOnlineMatch. Remove
isResultWriter slot-one guard for the online result write (keep recorder
for local/bot planning). Side effects:
- hearts + XP award calls: both phones may call (server idempotent).
- streak recordPlayedToday: both may call (idempotent per day).
- daily challenge/tasks progress: only when already_finished == false
  (first finisher), documented limit.
- `pendingFinish: Job?`; `startOnlineMatch` joins it before creating the
  rematch match. recordError/retry preserved.

### Incremental realtime (item 6) — A moves, D chat

Decode `PostgresAction.Insert.record` JsonObject → LiveMove/ChatMessage.
move_json may arrive as JsonObject or JSON string: handle both
(JsonPrimitive content, else element.toString()). Track seen ids +
lastSeenSequence; gap (sequence > lastSeen+1) or decode failure →
`movesSince(lastSeen)` range re-read, emit in order, dedupe by id.
Initial load + reconnect catch-up keep range re-read (not full table:
movesSince(-1) initially is the full match, which is correct once).

### Poll / foreground / network (item 7) — owner A, hooks B

VM poll job while match active: every 4s ± 1s jitter, only when waiting
for partner (strict: !onlineIsMyTurn; flexible: always while READY) or
gap buffered; calls movesSince(lastAppliedSequence) and feeds
applyRemoteMove; failures → RECONNECTING after 2 consecutive, success →
READY. Poll stops when VM cleared / match stopped; scaffold calls
`viewModel.setForeground(Boolean)` from lifecycle and
`viewModel.onNetworkAvailable()` from ConnectivityManager callback
(DisposableEffect in GameScreenScaffold, owner B). Foreground/network
return → immediate backfill + outbox flush.

### Presence + invite (item 8) — A repo/VM, B UI

`LiveMatchRepository.observeMatchPresence(matchId, partnerId):
Flow<Boolean>` — channel `duoplay-match-presence-<matchId>`, track
{user_id}, same pattern as SupabasePairingRepository.observePartnerOnline
(use `supabase.channel(...)` form from Muhammad's PC fixes).
VM: `partnerInGame: StateFlow<Boolean>`. Scaffold: "Partner is here" /
"Partner away — waiting…" when READY and partner absent.
Home invite: `LiveMatchRepository.observeActiveMatchInvite(pairId):
Flow<ActiveMatchInvite?>` (matches realtime, status='active',
last_activity within 10 minutes, latest one; initial query + changes).
HomeViewModel exposes it; HomeScreen banner "Partner started <Game> —
Join" → nav `game/<gameId>/ONLINE`; dismiss hides for that match id
(session only). No Firebase push: follow-up cost documented in report
(FCM + google-services.json + token table + Edge Function + Play data
safety update; ~half day + Muhammad's Firebase project).

### Server clock (item 9) — A core, B wiring

Pure `domain/engine/ServerClock.kt`: `offsetMs(serverMs, sentAtMs,
receivedAtMs)`, class holding offset, `nowMs(localNowMs)`. VM fetches
serverTimeMs at match start, exposes `serverNowMs(): Long`. B wires
Reaction/DrawAndGuess/Quiz timers to it where the shared start signal
exists; document per-game remaining limits honestly.

### Incremental fold (item 10) — owner B, helper pure

`core/util/OnlineMoveFold.kt`: `fun rangeToApply(appliedCount: Int,
totalCount: Int): IntRange?` (null = nothing; reset when total < applied).
Each screen: `var appliedOnlineCount by remember(onlineMatchId) {
mutableIntStateOf(0) }`, LaunchedEffect(onlineMoves) applies only the new
tail. Screens that rebuild from scratch for correctness (stateSaver
restore) keep full fold on first composition only.

### Chat (item 11) — owner D

`ChatUiMessage(message: ChatMessage, status: Pending|Sent|Failed)`.
Optimistic insert on send; server echo dedupes by id → Sent; send failure
→ Failed with tap-to-retry. Repo: `messagesPage(pairId, beforeEpochMs:
Long?, limit: Int = 50): Result<List<ChatMessage>>`; observeMessages
payload-decode + backfill since last seen (sent_at > lastSeen, dedupe id).
VM pagination: loadOlder() prepends page; screen: auto-scroll only if
near bottom or own message; "load older" on scroll to top.

### Result reads (item 12) — owner D

User-visible list reads return Result and UI shows "Couldn't load —
Retry": chat messages, notes list, recent matches (stats/history),
hearts history, treats list, dares list, themes owned, streak info.
Internal identity reads (myPair, currentProfile) keep current shape —
changing them ripples through every VM; documented as left-as-is.
Local impls return Result.success. Placeholder-id reads: Result.success
(empty) is wrong for configured-but-unpaired; keep guard semantics:
placeholder → success(empty) only when unconfigured/local, else failure?
Decision: placeholder id → Result.failure(IllegalStateException) in
Supabase impls; callers already gate on pairing. D verifies each caller.

### Tests (item 13) — A + D pure, C SQL

FakeLiveMatchRepository (test source) with scriptable failures/delays/
duplicates/reordering; tests for MoveOutbox backoff/order, ServerClock,
OnlineMoveFold, chat merge/optimistic state machine (pure part in
core/util), sync gap/twin regression. Standalone recipe must stay green
and grow beyond 873.

## File ownership

- A: GameViewModel.kt, domain/repository/Repositories.kt (LiveMatch
  section only), data/repository/{Supabase,Local}LiveMatchRepository.kt,
  domain/engine/{MoveOutbox,ServerClock}.kt (new), domain/model additions
  for OnlineMatchInfo/FinishResult/ActiveMatchInvite, tests for A.
- B: presentation/screens/games/*.kt, GameScreenScaffold.kt, HomeScreen.kt,
  HomeViewModel.kt, core/util/OnlineMoveFold.kt, strings.xml additions.
- C: supabase/migration_phase7.sql (new), supabase/schema.sql (phase7
  mirror), supabase/tests_phase7.sql (new). Nothing else.
- D: Chat{Screen,ViewModel}.kt, data/repository/{Supabase,Local}ChatRepository.kt,
  Repositories.kt (Chat + read-Result sections), other Supabase/Local
  repository read signatures + their consuming screens/VMs for error UI,
  core/util chat state machine, docs/TWO_PHONE_TEST.md, docs/TESTING.md
  if compile set changes.
- Coordinator: PHASE2_DESIGN.md, merges, standalone tests, commits.
  Children do NOT commit. Nobody touches local.properties or live DB.
