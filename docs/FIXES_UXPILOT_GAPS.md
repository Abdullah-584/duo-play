# DuoPlay v1.19 — fix the missing bits (online status, XP, bonus, achievements)

User instruction (2026-12-12): "Fix the missing bits — online status, XP,
bonus, achievements". These are the four honest gaps the v1.18 redesign
report listed. Fix all four properly — no fake data, no hardcoded
pretend values. Every number on screen must come from real state.

Current version: v1.18 (redesign). Target: v1.19.

## Ground facts (verified 2026-12-12 before writing this spec)

- `profiles` has `hearts_balance`, `xp`, `coins`, `level` — all
  server-managed (a trigger blocks direct client writes; only SECURITY
  DEFINER server functions with the internal-write flag may change
  them). Level is stored but NO XP→level curve exists anywhere yet.
- `award_match_hearts` (migration_phase3) pays Hearts from a finished
  match row, idempotent via unique index. It pays NO xp.
- `claim_daily(p_pair_id, p_kind, p_date)` (migration_phase3) pays
  Hearts for daily challenge/tasks, once per day. It pays NO xp.
  `DailyChallengeEngine` (app) computes `xpEarned` from
  `challenge.xpReward` / task `xpReward` — computed, never banked.
- Milestones: 7 real ones built by `StatsViewModel.buildMilestones`
  (from head-to-head + per-game stats). Profile/Stats show "N of 24"
  in the reference but the app only has 7.
- Supabase Kotlin SDK 3.8.0 (BOM). The app already uses Realtime
  channels (matches/moves/messages) — follow those patterns.
- No partner-online presence exists anywhere. No per-match XP exists.
  No all-tasks bonus payout exists in the economy.

## 1. Partner online status (presence)

- Implement REAL presence. First choice: Supabase Realtime presence on
  a per-pair channel (verify the API against supabase-kt 3.8.0 —
  `RealtimeChannel` presence `track`/`untrack`/`presenceState`; check
  the official docs for 3.8.0 before writing code). The app already
  subscribes to Realtime channels; follow the existing subscribe /
  15s-timeout / unsubscribe-in-finally patterns.
- Fallback ONLY if Realtime presence is not viable in 3.8.0: a
  `profiles.last_seen_at_epoch_ms` heartbeat (client updates its own
  row while foregrounded + on start; partner is "online" if seen
  within 2 minutes). That fallback needs a migration (column + policy
  allowing a user to update only their own row). Document which
  approach was used and why.
- Expose it as a flow (e.g. `partnerOnline: Flow<Boolean>` from the
  pairing/presence repository) consumed by HomeViewModel and
  ChatViewModel. UI, all real:
  - Home hero pill: teal "● {partner} is online" when online, muted
    "Offline" when not. Never claim online without presence data.
  - Chat header: "Online · Private space" teal when online, "Offline"
    muted when not.
- Home bell unread dot: derive unread partner messages since the last
  time Chat was opened. Check the messages model / ChatViewModel FIRST
  for existing read tracking and prefer it if present. If none exists,
  track a client-side last-read timestamp per pair in DataStore (no
  migration). Show the dot ONLY when there really are unread partner
  messages; otherwise no dot. The bell navigates to Chat (as in v1.18).

## 2. Per-match XP, banked server-side (+ level curve)

- Define ONE level curve, implemented identically in Kotlin (domain)
  and SQL, unit-tested at the boundaries, documented in README:
  XP needed to REACH level L (cumulative) = `25 * (L-1) * (L+2)`.
  So L2=100, L3=250, L4=450, L5=700, L6=1000, L7=1350, L8=1750,
  L9=2200, L10=2700, then the formula continues. Progress inside a
  level = xp − threshold(level); next level at threshold(level+1).
- New server function `award_match_xp(p_match_id uuid)` (in the new
  migration_phase6.sql): reads the finished match row, banks XP for
  BOTH members in one transaction — win 40, draw 20, loss 10, bot
  win 20 — idempotent (a second call for the same match pays 0; use
  the same idempotency pattern as `award_match_hearts`). Recompute
  each player's `level` from their new `xp` in the same transaction.
  Return the XP gained + new total + level so the app can show it.
  Do NOT change `award_match_hearts` behaviour (its tests must stay
  green).
- App: after a match result is recorded (same result-writer rule as
  Hearts — slot-ONE phone writes), call `award_match_xp`. Win screen
  shows the REAL banked value: "+N XP gained" (teal star card).
  Profile "Level N · X XP", Stats level card ("X / Y XP" + progress
  bar) and the XP progress all read the real `profiles.xp` /
  `profiles.level`.
- Daily challenge/task XP: bank the engine's `xpReward` values too.
  Read `DailyChallengeEngine`'s actual xpReward constants first and
  use THOSE numbers. Either extend `claim_daily` to bank XP atomically
  with the Hearts (preferred for atomicity — but then re-verify the
  tests_phase3 daily assertions still hold) or add a separate
  idempotent `award_daily_xp` called right after a successful claim
  (retry-safe). Document the choice. Never double-pay.
- Optional, only if trivial: bank XP in `award_milestone` too
  (7-day 50, 30-day 100). If it complicates the migration, leave
  milestones as Hearts-only and say so in the report.

## 3. All-tasks bonus (real payout)

- When all three daily tasks are claimed for the day, the bonus card
  on the Challenges screen becomes claimable. Payout: **+30 Hearts
  and +50 XP**, once per day per pair.
- Server: new function (e.g. `claim_daily` kind `'all_tasks_bonus'`
  or a dedicated `claim_all_tasks_bonus(p_pair_id, p_date)`) —
  verifies all three tasks really are claimed for that date before
  paying, idempotent (second claim pays 0 / returns
  `already_claimed`). The Hearts and XP land in the same transaction.
- App: the bonus card shows the claim button only when all three are
  claimed; tapping it calls the function and shows the real payout.
  Before that it shows "Unlocks when all three tasks are claimed"
  with the real N/3 count. Never display a bonus amount that is not
  paid by the server.

## 4. Achievements: 7 → 24, all real

- Define EXACTLY 24 achievements, all unlockable from stats the app
  already computes (wins, draws, games played, per-game wins, streak
  days, hearts earned total, daily-task completions, treats/dares).
  Keep the existing 7 milestone names where they fit (First Win,
  5 Day Streak, Draw Master, 14 Day …). Write the list as a table in
  this file's implementation notes / README (id, name, rule,
  progress text) BEFORE coding it.
- Implement in `StatsViewModel` (extend/replace `buildMilestones`):
  each achievement has locked/unlocked state and progress text
  (e.g. "5 of 7"). Profile shows the real "N of 24". Stats level
  card shows the achievement chips from the same list. No
  achievement may claim progress the stats do not support.

## 5. Database work

- New `supabase/migration_phase6.sql` (rerunnable, `CREATE OR REPLACE`,
  SECURITY DEFINER, `search_path = public`, EXECUTE revoked from
  public / granted to authenticated — same hardening as phases 2–5).
  Update `supabase/schema.sql` identically.
- New `supabase/tests_phase6.sql` following the tests_phase3/4/5
  pattern (test identities, seed balances, assert exact balances +
  xp + level after each award, assert idempotency — second award pays
  0 — assert outsider cannot call the functions, teardown removes
  all test data).
- Do NOT change the behaviour of any phase 2–5 function. If
  `claim_daily` is extended, its hearts amounts and error codes stay
  identical.
- **Live SQL is NOT done by the coordinator.** Prepare the migration
  + tests, and report them as READY FOR LIVE APPLICATION. The main
  agent applies them live in the user's Chrome (device browser) after
  your handoff, runs tests_phase6 live, and re-runs the affected
  tests_phase3 daily assertions to prove no regression.

## 6. Rules (same as the redesign)

- No dead buttons, no fake values, no AdMob, no new dependencies.
- New strings in `strings.xml`. Accessibility as before.
- Do not weaken or delete tests. Standalone total will grow past
  819 — report the exact new total.
- Defect sweep before delivery: TODO/FIXME/XXX none; `!!` audit in
  touched presentation code (each one provably safe or removed);
  every new route registered and reachable; bottom nav state correct.

## 7. Verification and delivery

- Standalone test recipe from `docs/TESTING.md`. Target: all PASS
  (report the exact count).
- Bump `VERSION.txt` (v1.19 entry: the four fixes, migration_phase6
  note, tests total) + README section + `~/MEMORY.md` DuoPlay entry.
- Rebuild the zip exactly as before (from `~/workspace`, exclude
  local.properties / .gradle / build / keystore; copy to
  `duoplay-kotlin-source-v1.19.zip`). Verify with `unzip -l` /
  `unzip -p` (VERSION.txt v1.19; new migration + tests present; no
  local.properties / keystore / build dirs).
- Report back: the four fixes with the exact amounts/curve/achievement
  count, test output, zip path, migration files ready for live
  application, and anything not done. Do NOT claim release-ready —
  the Gradle build / lint / APK / two-phone test still need the
  user's PC, as before.
