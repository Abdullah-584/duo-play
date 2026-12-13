# DuoPlay — Two-phone realtime test (Phase 2)

Manual verification for the Phase 2 realtime-reliability work:
connection states, move outbox, resume, finish-once, incremental
realtime with backfill, presence + Home invite, server clock,
optimistic chat with pagination, and Result reads with
"Couldn't load — Retry".

None of this can be verified on the build VM (no Gradle, no
emulator, no second device). Run it on two real phones before
calling Phase 2 done. Record pass/fail per case with the build
version; a case that fails is a defect to fix, not a step to skip.

## Setup

1. **Same build on both phones.** Install the identical APK/AAB
   (same versionCode) on Phone A and Phone B. Phase 2 changes the
   online protocol (moves go through `submit_move`, match creation
   returns resumed/move-count), so a mixed pair of builds is not a
   valid test.
2. **Migration first.** Cases marked **[phase7]** need
   `supabase/migration_phase7.sql` applied to the live Supabase
   project before the Phase 2 build is used against it. The client
   and the migration ship together: without the migration, online
   match creation and move submission fail; with the migration, an
   old build can no longer write moves directly. Apply the
   migration, then install the new build on both phones, then run
   this document. (Applying it is Muhammad's call — it is not
   applied by this programme.)
3. **Two accounts, paired.** Sign up / sign in with a different
   account on each phone and pair them (invite code). Confirm both
   phones show the same partner and the pair is not archived.
4. **Baseline sanity.** On each phone: Home loads with no
   "Couldn't load" banner, Chat opens, Hearts balance shows, and a
   quick online Tic Tac Toe game completes end to end with the
   result and hearts landing once. If the baseline fails, stop —
   the cases below assume it passes.
5. **Tools you will need:** airplane mode toggle, the ability to
   background/kill the app (recents swipe), and a way to throttle
   one phone's network (router QoS, a hotspot with a rate limit, or
   Android's network-conditioner / `adb shell` traffic shaping if
   available). Note which method you used for the slow-network
   case.
6. **Roles:** keep "Phone A" and "Phone B" consistent through the
   run, and swap roles for at least the airplane-mode and
   simultaneous-move cases — slot one and slot two take different
   code paths (turn order, result writing).

## Cases

### 1. Airplane mode mid-game — move queued, sends on reconnect **[phase7]**

Steps:
1. Start an online Tic Tac Toe game on both phones; play two moves
   so it is Phone A's turn.
2. Turn airplane mode ON on Phone A.
3. Phone A makes its move. Observe the board and the connection /
   not-sent indicator.
4. Phone B waits 10 seconds. Observe Phone B's board.
5. Turn airplane mode OFF on Phone A. Do not tap anything else.

Expected:
- Phone A's move is drawn immediately and the "Not sent yet…"
  indicator shows; the connection state reads reconnecting/offline,
  not ready.
- Phone B does not see the move while A is offline, and B cannot
  move out of turn.
- Within a few seconds of reconnecting, the indicator clears,
  Phone B's board shows A's move exactly once, it becomes B's
  turn, and both boards are identical. No duplicate mark, no
  stuck "waiting" state on either phone.

### 2. Backgrounding during the partner's move

Steps:
1. Online game in progress, Phone B's turn.
2. Background DuoPlay on Phone A (Home button; do not kill it).
3. Phone B makes its move.
4. Wait 15 seconds, then bring DuoPlay back to the foreground on
   Phone A.

Expected:
- On foreground, Phone A shows B's move (backfill on foreground /
  reconnect) without leaving and re-entering the game, and the
  turn indicator is correct. The move appears once.

### 3. Kill the app and reopen — resume offer **[phase7]**

Steps:
1. Online game in progress with at least 3 moves played.
2. Kill DuoPlay on Phone A (swipe from recents; on some OEMs also
   force-stop from Settings to be sure).
3. Relaunch DuoPlay on Phone A and open the same game online.
4. Choose **Resume**. Play the next move.

Expected:
- A "Resume game in progress? (N moves played)" dialog appears
  with the real move count.
- After Resume, the board matches Phone B exactly, the turn is
  correct, and the next move syncs normally.
- Repeat once choosing **Start new** instead: both phones end up
  in a fresh game (Phone B sees the new game when it next opens
  it / via the Home invite), and the old game does not resurrect.

### 4. Slow network

Steps:
1. Throttle Phone A to a slow link (note the method and rate;
   ~100–300 kbps with added latency is enough).
2. Play a full online game (Tic Tac Toe or Four in a Row) at
   normal tapping speed, including opening the game screen and
   tapping as fast as possible the moment it opens.
3. Send several chat messages from Phone A.

Expected:
- Taps before the connection is READY do not draw phantom moves;
  input is blocked while connecting, then works.
- Moves may lag but arrive in order, exactly once; boards
  converge after every move. The not-sent indicator appears while
  a move is in flight on the slow link and clears after.
- Chat bubbles show "Sending…" then flip to the time; no
  duplicates on Phone B.

### 5. Simultaneous moves (Rock Paper Scissors and Quiz)

Steps:
1. Online Rock Paper Scissors: on a count, both players pick at
   the same moment, for at least 3 rounds.
2. Online Quiz Duel: both answer the same question as fast as
   possible, for at least 3 questions.

Expected:
- Each round resolves once with both picks/answers counted; no
  round is lost, doubled, or stuck waiting for a move that was
  already made. Scores agree on both phones after every round.
- Quiz timing feels fair on both phones (server-clock based): the
  faster answer wins the speed bonus consistently with who
  actually tapped first, even if one phone's clock is set a few
  minutes wrong. (Optionally set Phone B's clock 5 minutes fast
  and repeat one question; the result must not change.)

### 6. Rematch from both phones at once **[phase7]**

Steps:
1. Finish an online game; both phones show the result.
2. Note both hearts balances.
3. On a count, both players tap Rematch at the same moment.
4. Play the rematch to completion. Note balances again.

Expected:
- Exactly one new match starts; both phones land in the same
  game (same board/seed), not two parallel games.
- The finished game's result and hearts/XP were recorded once:
  balances moved by one game's award, not two, and match history
  shows one row per game.

### 7. Leaving mid-game, partner continues **[phase7]**

Steps:
1. Online game in progress, a few moves played.
2. Phone A leaves the game screen back to Home (do not finish).
3. Phone B stays in the game, then also leaves and reopens the
   game a minute later.
4. Phone A reopens the game and resumes.

Expected:
- Leaving does not abandon the game for the partner: no
  "abandoned"/result appears, and the game is still resumable
  with the same board and move count on both phones.
- Play continues normally after resume.

### 8. Resume vs start-new (both choices, both phones) **[phase7]**

Steps:
1. With a game in progress, Phone A reopens it and chooses
   **Start new** while Phone B is sitting in the old game.
2. Phone B makes a move in what it still shows, then leaves and
   reopens the game.

Expected:
- Phone A gets a fresh game. Phone B's move in the abandoned game
  does not corrupt the new game; when B reopens, it joins the new
  game (fresh board or the resume offer for the new game's moves),
  and both boards converge. No crash, no mixed board.

### 9. Stale match older than 6 hours **[phase7]**

A match whose `last_activity` is more than 6 hours old is
abandoned automatically on next open; a fresh game starts instead
of resuming a day-old board.

Steps (pick one):
- **Real wait:** start a game, play one move, leave both phones
  alone for 6+ hours, then open the game. (The honest test.)
- **Time manipulation (faster, needs Supabase access):** in the
  Supabase SQL editor, backdate the row —
  `update public.matches set last_activity = now() - interval '7 hours' where id = '<match id>';`
  — then open the game on either phone. Note in the report that
  the timestamp was manipulated; also confirm a match backdated
  only 5 hours still offers Resume.

Expected:
- No resume offer for the stale game; a fresh game starts
  (move count 0), and the stale row's status is `abandoned` in
  the database. The 5-hour control still resumes.

### 10. Chat offline send and reconnect — exactly once

Steps:
1. Open Chat on both phones. Send one message each way to confirm
   live delivery.
2. Airplane mode ON on Phone A. Send two messages from Phone A.
3. Phone B waits 10 seconds.
4. Airplane mode OFF on Phone A. Wait for delivery.
5. Repeat, but this time kill and reopen DuoPlay on Phone A while
   still offline, then reconnect.

Expected:
- Offline messages show immediately on Phone A as Pending
  ("Sending…"), then Failed ("Couldn't send — tap to retry") if
  the send errors; they are never silently dropped.
- Phone B receives nothing while A is offline.
- After reconnect (tapping retry on a Failed bubble if needed),
  each message arrives on Phone B **exactly once**, in order, and
  Phone A's bubbles flip to Sent with times. No duplicates after
  the kill/reopen variant either; a retried message whose first
  attempt actually landed still appears once.

### 11. Chat pagination

Prerequisite: more than 50 messages in the pair's chat (send
extras from either phone until the history exceeds one page;
note roughly how many there are).

Steps:
1. Open Chat. Confirm it lands at the newest message.
2. Scroll to the top. Observe the loading indicator and the
   older messages arriving; check your scroll position.
3. Keep scrolling to the very beginning of the history.
4. While scrolled up reading history, have Phone B send a new
   message. Then tap the "New messages" pill.

Expected:
- Older pages load 50 at a time, prepend without duplicates or
  gaps, and the message you were reading stays in place (no jump
  to the top or bottom).
- At the true beginning, loading stops (no endless spinner, no
  repeated first page).
- The partner's new message does not yank the list down; the
  "New messages" pill appears, and tapping it scrolls to the
  newest message. Sending a message yourself always scrolls to
  the bottom.

### 12. Partner presence — here / away

Steps:
1. Both phones on Home: check the partner online/offline pill.
2. Phone B backgrounds DuoPlay, then kills it. Watch Phone A's
   pill. Reopen on B and watch again.
3. Start an online game on both phones. Phone B leaves the game
   screen (stays in the app); watch Phone A's in-game presence
   line. B re-enters the game.
4. Open Chat on A; kill DuoPlay on B; watch the Chat header.

Expected:
- Presence follows reality within a few seconds in each place:
  Home pill, in-game "Partner is here" / "Partner away —
  waiting…", and the Chat header ("Online · Private space" vs
  "Offline"). It never claims online for a killed app, and never
  stays stuck offline after the partner returns.

### 13. Home invite — partner started a game **[phase7]**

Steps:
1. Phone A sits on Home. Phone B starts an online game (any
   game) and waits in it.
2. Watch Phone A's Home. Tap **Join**.
3. Repeat, but dismiss the invite on A instead; then leave and
   return to Home.

Expected:
- A banner appears on A: "Partner started <Game> — Join", naming
  the right game, within a few seconds and without refreshing.
- Join lands A in B's game, ready to play.
- Dismiss hides the banner for that match (it does not reappear
  on returning to Home), and a later new game from B invites
  again.

### 14. Connecting-state input block (tap fast on open)

Steps:
1. From Home, open an online game and tap cells/buttons as fast
   as possible the instant the screen appears — before any
   "connecting" state clears. Repeat 5 times, including once on
   the throttled connection from case 4 and once with airplane
   mode already on.

Expected:
- No move is drawn before the connection is READY; early taps are
  ignored (or queued and sent once, in order — never drawn
  locally and lost). With airplane mode on, the screen shows the
  connecting/error state with a retry affordance, and no phantom
  board state survives into the reconnected game. Boards agree
  with the partner after every attempt.

### 15. Failed result save — retry **[phase7]**

Steps:
1. Play an online game to one move from finishing, Phone A's
   move to win.
2. Airplane mode ON on Phone A. Make the winning move.
3. Observe the result screen / error state on A. Note hearts
   balances on both phones.
4. Airplane mode OFF on Phone A and use the retry affordance (or
   reopen the game if that is the offered path).
5. Check history and balances on both phones.

Expected:
- The failure is shown honestly (result not saved / retry), not
  presented as saved.
- After retry, the result is recorded **once**: one finished row
  in history, hearts/XP awarded once per player, streak counted
  once — even though both phones attempt the finish. Phone B's
  view of the result matches A's.

### 16. Result reads — "Couldn't load — Retry"

Steps:
1. Airplane mode ON on Phone A. Open, in turn: Chat, Notes,
   Stats, Hearts, Treats/Dares, Shop (themes), Streak.
2. Airplane mode OFF and tap Retry on each banner.

Expected:
- Each screen shows "Couldn't load — Retry" (Chat may show it in
  place of the empty state) instead of an empty list, zero
  balance, or zero streak presented as real. Values already on
  screen before going offline are kept, not zeroed.
- Retry after reconnecting loads the real data and clears the
  banner. No screen crashes or spins forever.

### 17. Account switch on the same phone — no stale data **[phase7]**

Setup: Phone A signed in as user 1, paired with Phone B. On A, make
sure there is data to leak: a shared note with a reminder set for
~5 minutes from now, chat messages, hearts balance above 0, a
non-default equipped theme, a display-name override (Profile → Edit),
and visit several tabs (Home, Games, Together/Notes, Rewards,
Profile) so tab state is saved. Note the invite code / partner name
shown on Home.

Steps:
1. On A: Settings → Sign out. Confirm.
2. Wait past the note-reminder time. Check the notification shade.
3. Sign in on A as a DIFFERENT account (user 2, unpaired). Walk
   every tab, including tapping each bottom-nav tab.
4. Sign out and back in as user 1.

Expected:
- After sign-out, back cannot return to any signed-in screen.
- The note reminder from user 1's pair does NOT fire after sign-out
  (its text carried the note title/body). The generic 8pm daily
  reminder may still fire — it is a device setting and survives.
- As user 2: no partner name, no invite code, no notes/chat from
  user 1's pair, hearts balance is user 2's own (not user 1's),
  equipped theme is the default (not user 1's purchased theme),
  display name is user 2's (no override from user 1), and no tab
  restores user 1's screens. Home shows the pairing prompt.
- Theme mode (light/dark), notifications/haptics toggles and the
  8pm reminder setting are unchanged (device preferences).
- Back as user 1, their server data (pair, notes, chat, hearts)
  loads again — sign-out cleared only this phone's copies.

### 18. Account deletion — local wipe **[phase7]**

Setup: a throwaway account on Phone A with a note reminder set a
few minutes ahead, non-default theme mode and equipped theme.
Repeat once on an offline build (no Supabase keys) with local
notes/chat/matches present.

Steps:
1. Settings → Delete account, type the confirmation word, confirm.
2. Wait past the note-reminder time; check notifications.
3. Create a fresh account (or local profile) and walk every tab.
   Check Settings values.

Expected:
- Deletion succeeds (offline too — it must not error) and lands on
  the auth screen with no way back into signed-in screens.
- No note reminder and no daily reminder fires afterwards.
- The fresh account sees onboarding again, default theme mode and
  equipped theme, no partner/notes/chat/hearts/streak from the
  deleted account, on every tab.

### 19. Unpair — history kept, live pair state cleared **[phase7]**

Setup: A paired with B; shared note with a reminder ~5 minutes
ahead; unread chat on A (B sends a message, A does not open Chat —
bell dot showing on A's Home).

Steps:
1. On A: Pairing → Unpair, confirm. Wait past the reminder time.
2. Check Home, Notes and Chat on A. Then pair A with a new partner
   (or re-pair) and check Home/Notes/Chat again.
3. Repeat with B unpairing while A's app is closed; then open A.

Expected:
- The note reminder does NOT fire after unpair (either direction).
- Home shows "unpaired" with the pairing prompt, no partner-online
  pill, no unread bell dot; own profile, theme and hearts are
  unchanged.
- The archived pair's notes/chat/match history is still readable.
- After pairing again, the new pair starts clean: no old partner
  name, no unread dot from the old pair's messages, new notes/chat
  under the new pair only.

### 20. Offline sign-out — shared local bucket does not leak

Setup: offline build (no Supabase keys). Create a local profile,
add a partner by name, play a local game, add a note (with a
reminder a few minutes ahead) and a chat message. Also play one
game while unpaired so the shared local history bucket has data.

Steps:
1. Settings → Sign out. Wait past the reminder time.
2. Sign in with a different name/email. Walk Home, Notes, Chat,
   Stats, Hearts, Profile.

Expected:
- The note reminder does not fire after sign-out.
- The new profile shows no partner, no notes, no chat, no match
  history/stats and no hearts from the previous local user —
  including the unpaired local-bucket data.
- Device preferences (theme mode, toggles) survive as in case 17.

## Reporting

For each case record: pass/fail, phones/build, and for failures
the exact step, what each phone showed, and whether boards/
balances/history agreed afterwards. Cases 1, 3, 6, 7, 8, 9, 13
and 15 are only meaningful with migration_phase7 applied (see
Setup step 2); if they were run without it, say so rather than
marking them failed.
