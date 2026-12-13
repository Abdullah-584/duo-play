-- DuoPlay — Phase 8 migration: anon EXECUTE audit, matches policy,
-- economy claim guards (daily window/kind, derived daily XP,
-- once-per-streak milestone, streak needs a finished match today)
-- =========================================================================
-- Run this file in the Supabase Dashboard (SQL Editor -> New query
-- -> paste -> Run) on the LIVE 'duoplay' project, AFTER, in order:
--   1. supabase/schema.sql (or migration_hearts.sql for older projects)
--   2. supabase/migration_phase2.sql
--   3. supabase/migration_phase3.sql
--   4. supabase/migration_phase4.sql
--   5. supabase/migration_phase5.sql
--   6. supabase/migration_phase6.sql
--   7. supabase/migration_phase7.sql
-- Do NOT run it before step 7: the matches_insert policy reads
-- matches.started_by (Phase 7) and the grant list names the Phase 7
-- functions. It is safe to run again: REVOKE/GRANT are idempotent and
-- every policy is DROP POLICY IF EXISTS + CREATE POLICY.
-- supabase/schema.sql carries the same Phase 8 section at the end, so
-- a fresh install gets the identical result without running this file.
--
-- SHIP NOTE (matches): direct UPDATE/DELETE on public.matches stop
-- working for authenticated (no policy + table privilege revoked, so
-- an update raises permission denied instead of silently touching 0
-- rows). The current client never needs them on a reachable path:
--   * LOCAL / BOT results and the ONLINE-without-a-start-row fallback
--     INSERT a finished row (SupabaseMatchRepository.recordMatch,
--     GameViewModel.recordMatch else-branch) — still allowed, now
--     constrained (see section 2).
--   * ONLINE with a start row finishes through finish_match
--     (GameViewModel -> SupabaseLiveMatchRepository.finishOnlineMatch);
--     create/resume/rematch/abandon go through
--     get_or_create_active_match / start_new_match / end_match.
--   * SupabaseMatchRepository.updateMatchResult still contains a
--     direct matches UPDATE (+ end_match) but is unreachable from
--     GameViewModel today: its only caller branch is the else-branch
--     above, where OnlineMatchRecorder.planResult never returns
--     updateExisting=true (that requires ONLINE + a captured match
--     id, which takes the finish_match branch instead). That dead
--     method must be deleted or rerouted to finish_match by the
--     client owners; until then, calling it directly would fail.
--     An OLD app build (pre-finish_match) that still records online
--     results through updateMatchResult would likewise fail to write
--     the result after this migration — apply it only once the
--     finish_match client is the deployed build, exactly as Phase 7
--     required for submit_move.
--
-- SHIP NOTE (daily XP cutover, section 3): claim_daily (4-arg) now
-- derives the exact XP amount server-side (FNV-1a-32, mirroring
-- EconomyServerRules.derivedDailyXpAmount) and rejects any other
-- p_xp as invalid_xp. This MUST land in the same release as the
-- client engine change that displays/sends exactly the derived
-- amount: an old build sending its Kotlin-Random xpReward will fail
-- daily claims with invalid_xp after this migration is applied
-- live, and a new build against the old server would bank the
-- derived amount only if it happens to be in range (it is, by
-- construction) — so apply the migration together with, or
-- immediately after, the derived-XP client release, never before
-- it is the deployed build. The same release constraint covers the
-- claim_daily 3-arg EXECUTE revoke (section 1c): no current app
-- path calls it (HeartsViewModel uses claimDailyWithXp), but a
-- build old enough to claim hearts-only through the 3-arg overload
-- would get permission denied.
--
-- What it changes:
--   1. EXECUTE grants on EVERY public function (35 at Phase 7).
--      Supabase default privileges grant EXECUTE on new public
--      functions to anon, authenticated and service_role explicitly,
--      and Postgres itself grants EXECUTE to PUBLIC when a function
--      is created. The older migrations revoked only PUBLIC, so anon
--      kept an explicit grant on every pre-Phase-7 function; the
--      helpers that never got a revoke (is_pair_member,
--      duoplay_internal_write, the trg_* guards,
--      touch_match_last_activity) still carry PUBLIC as well. The
--      internal auth.uid() checks meant anon calls failed inside the
--      function body; this migration makes them fail at the door
--      with permission denied (defence in depth — a future function
--      that forgets its auth check is no longer anon-callable by
--      accident). NO function keeps anon: nothing in the app calls a
--      public RPC before sign-in (auth itself is Supabase Auth, not
--      a public function; join_pair needs auth.uid(); server_time is
--      fetched by the signed-in live-match repository). Final state:
--        - 26 functions: authenticated + service_role. The 24 client
--          RPCs / pure helpers, plus is_pair_member and
--          duoplay_internal_write, which MUST stay executable by
--          authenticated: RLS policies evaluate is_pair_member as the
--          querying user, and the SECURITY INVOKER guard triggers
--          call duoplay_internal_write() as the writing user
--          (revoking it makes every guarded update fail with
--          permission denied — verified locally).
--        - 9 internal-only functions: service_role only (the
--          SECURITY DEFINER callers run as the owner and are
--          unaffected). claim_daily (3-arg) joins this group: no app
--          path calls it directly (only the 4-arg overload does, as
--          the definer/owner), and leaving it callable let a client
--          bank daily hearts while skipping the XP derivation.
--          apply_xp_gain was documented "intentionally
--          NOT granted to authenticated" but default privileges had
--          granted it to anon AND authenticated anyway; the
--          profiles_guard trigger blocked a direct call from banking
--          XP, but the grant should never have existed. The trg_*
--          guards and touch_match_last_activity are trigger
--          functions: firing a trigger needs no EXECUTE privilege on
--          the trigger function itself, so authenticated loses it.
--      service_role keeps EXECUTE on all 35 (it bypasses RLS and is
--      the server-side admin role; no client holds it).
--   2. matches_all (FOR ALL, pair member) is replaced by
--      matches_select + a constrained matches_insert, and UPDATE /
--      DELETE table privileges are revoked from authenticated (and
--      INSERT / UPDATE / DELETE from anon). A member may still
--      insert the finished result rows the client legitimately
--      writes, but only finished, only LOCAL/BOT/ONLINE, only with
--      non-negative scores, only with a null winner or a winner who
--      is one of the pair's two players, and never with started_by
--      set (only get_or_create_active_match / start_new_match stamp
--      that, as the definer). Directly inserting an 'active' row to
--      squat a pair+game slot or fake a partner invite, rewriting a
--      finished result, or deleting history are all closed.
--      RESIDUAL RISK, unchanged by design: a member can still insert
--      a fabricated FINISHED LOCAL/BOT/ONLINE row for their own pair
--      and collect its hearts/XP — local/bot results are inherently
--      client-reported. Closing that needs a record-result RPC plus
--      select-only matches, i.e. a client change; it is not faked
--      here.
--   3. Economy claim guards (section 3 redefines claim_daily x2,
--      claim_all_tasks_bonus, award_milestone, record_streak_day;
--      the client already enforces all of these, so the honest app
--      flow is unchanged):
--      * claim_daily (3-arg; the 4-arg overload and the bonus
--        inherit it): p_date must be today or yesterday (UTC,
--        current_date) — previously any past date was a fresh
--        once-per-day ledger key, so daily hearts/XP were unbounded
--        by back-dating. p_kind must be 'challenge' or exactly
--        'task:daily-<p_date>-task-[123]' — previously any invented
--        task id was a fresh claim, and three invented ids unlocked
--        the all-tasks bonus. claim_all_tasks_bonus gets the same
--        date window and now counts only the three real task
--        ledger reasons for that date.
--      * claim_daily (4-arg): p_xp must equal the server-derived
--        amount (FNV-1a-32 over 'duoplay:daily-xp:challenge:<date>'
--        -> 50+10*(h%11), 'duoplay:daily-xp:task:<1-3>:<date>' ->
--        50+10*(h%6)), replacing range/step validation that let a
--        client always claim the ceiling. See the ship note above.
--      * award_milestone: once per streak, not once per day.
--        Previously current_days >= 7/30 + played today paid every
--        day from day 7/30 onward. A prior 'streak_<days>:<date>'
--        ledger row for the caller dated on/after the current
--        streak's start (last_played_date - (current_days-1))
--        rejects as already_claimed; a genuinely new streak (old
--        claim before its start) can earn again, and a streak
--        restored across the milestone day still claims on the
--        first played day at/after the threshold.
--      * record_streak_day: requires a finished match for the pair
--        with played_at_epoch_ms today (UTC). GameViewModel writes
--        / finishes the match row before the streak rpc on every
--        path (LOCAL/BOT insert, ONLINE finish_match stamps server
--        time), so honest play is unaffected; calling the rpc
--        daily without playing no longer farms a streak (and with
--        it the milestone). A game finished just before UTC
--        midnight whose streak rpc lands after midnight now fails
--        that day (the client already treats streak failure as
--        non-fatal and retries on the next finished game).

-- ==========================================================================
-- Phase 8 (programme v2, Phase 3): anon EXECUTE audit, matches
-- policy, economy claim guards (section 3).
-- Identical in supabase/migration_phase8.sql and at the end of
-- supabase/schema.sql. This section supersedes the matches_all policy
-- created in the policy section above (dropped in section 2 below) and
-- the EXECUTE grants left by every earlier section / migration.
-- ==========================================================================

-- ---------------------------------------------------------------------------
-- 1. EXECUTE grants: no anon, no PUBLIC, on any public function.
-- ---------------------------------------------------------------------------
-- Revoking from PUBLIC alone is not enough (Supabase default
-- privileges grant anon explicitly) and revoking from anon alone is
-- not enough (Postgres grants PUBLIC by default), so every function
-- revokes both. Authenticated is then granted back only where the
-- signed-in client, an RLS policy, or a guard trigger needs it.

-- 1a. Client RPCs and pure helpers: authenticated + service_role.
revoke execute on function public.archive_pair(uuid) from public, anon;
grant execute on function public.archive_pair(uuid) to authenticated, service_role;
revoke execute on function public.award_match_hearts(uuid) from public, anon;
grant execute on function public.award_match_hearts(uuid) to authenticated, service_role;
revoke execute on function public.award_match_xp(uuid) from public, anon;
grant execute on function public.award_match_xp(uuid) to authenticated, service_role;
revoke execute on function public.award_milestone(uuid, int) from public, anon;
grant execute on function public.award_milestone(uuid, int) to authenticated, service_role;
revoke execute on function public.buy_theme(uuid, text) from public, anon;
grant execute on function public.buy_theme(uuid, text) to authenticated, service_role;
revoke execute on function public.claim_all_tasks_bonus(uuid, text) from public, anon;
grant execute on function public.claim_all_tasks_bonus(uuid, text) to authenticated, service_role;
revoke execute on function public.claim_daily(uuid, text, text, int) from public, anon;
grant execute on function public.claim_daily(uuid, text, text, int) to authenticated, service_role;
revoke execute on function public.delete_my_account() from public, anon;
grant execute on function public.delete_my_account() to authenticated, service_role;
revoke execute on function public.end_match(uuid, text) from public, anon;
grant execute on function public.end_match(uuid, text) to authenticated, service_role;
revoke execute on function public.finish_match(uuid, uuid, int, int) from public, anon;
grant execute on function public.finish_match(uuid, uuid, int, int) to authenticated, service_role;
revoke execute on function public.get_or_create_active_match(uuid, text) from public, anon;
grant execute on function public.get_or_create_active_match(uuid, text) to authenticated, service_role;
revoke execute on function public.join_pair(text) from public, anon;
grant execute on function public.join_pair(text) to authenticated, service_role;
revoke execute on function public.level_for_xp(int) from public, anon;
grant execute on function public.level_for_xp(int) to authenticated, service_role;
revoke execute on function public.record_streak_day(uuid) from public, anon;
grant execute on function public.record_streak_day(uuid) to authenticated, service_role;
revoke execute on function public.request_treat(uuid, text, text, int, text) from public, anon;
grant execute on function public.request_treat(uuid, text, text, int, text) to authenticated, service_role;
revoke execute on function public.respond_dare(uuid, text) from public, anon;
grant execute on function public.respond_dare(uuid, text) to authenticated, service_role;
revoke execute on function public.respond_treat(uuid, text) from public, anon;
grant execute on function public.respond_treat(uuid, text) to authenticated, service_role;
revoke execute on function public.restore_streak(uuid, text, int, int) from public, anon;
grant execute on function public.restore_streak(uuid, text, int, int) to authenticated, service_role;
revoke execute on function public.send_dare(uuid, text, int) from public, anon;
grant execute on function public.send_dare(uuid, text, int) to authenticated, service_role;
revoke execute on function public.server_time() from public, anon;
grant execute on function public.server_time() to authenticated, service_role;
revoke execute on function public.spend_hearts(uuid, int, text) from public, anon;
grant execute on function public.spend_hearts(uuid, int, text) to authenticated, service_role;
revoke execute on function public.start_new_match(uuid, text) from public, anon;
grant execute on function public.start_new_match(uuid, text) to authenticated, service_role;
revoke execute on function public.submit_move(uuid, uuid, uuid, jsonb, int, bigint) from public, anon;
grant execute on function public.submit_move(uuid, uuid, uuid, jsonb, int, bigint) to authenticated, service_role;
revoke execute on function public.xp_threshold_for_level(int) from public, anon;
grant execute on function public.xp_threshold_for_level(int) to authenticated, service_role;

-- 1b. Helpers evaluated as the signed-in user: is_pair_member runs
-- inside RLS policies for the querying user, duoplay_internal_write
-- is called by the SECURITY INVOKER guard triggers as the writing
-- user. Both must stay executable by authenticated (and service_role,
-- whose writes fire the same triggers); neither is needed pre-auth.
revoke execute on function public.duoplay_internal_write() from public, anon;
grant execute on function public.duoplay_internal_write() to authenticated, service_role;
revoke execute on function public.is_pair_member(uuid) from public, anon;
grant execute on function public.is_pair_member(uuid) to authenticated, service_role;

-- 1c. Internal-only: no client role at all. apply_xp_gain and
-- claim_daily (3-arg) are called only by SECURITY DEFINER economy
-- functions (owner context — the 4-arg claim_daily overload calls
-- the 3-arg one); the rest are trigger functions, and firing a
-- trigger does not need EXECUTE on the trigger function.
-- service_role keeps EXECUTE for server-side administration.
revoke execute on function public.claim_daily(uuid, text, text) from public, anon, authenticated;
grant execute on function public.claim_daily(uuid, text, text) to service_role;
revoke execute on function public.apply_xp_gain(uuid, int) from public, anon, authenticated;
grant execute on function public.apply_xp_gain(uuid, int) to service_role;
revoke execute on function public.touch_match_last_activity() from public, anon, authenticated;
grant execute on function public.touch_match_last_activity() to service_role;
revoke execute on function public.trg_dare_requests_guard() from public, anon, authenticated;
grant execute on function public.trg_dare_requests_guard() to service_role;
revoke execute on function public.trg_messages_guard() from public, anon, authenticated;
grant execute on function public.trg_messages_guard() to service_role;
revoke execute on function public.trg_notes_guard() from public, anon, authenticated;
grant execute on function public.trg_notes_guard() to service_role;
revoke execute on function public.trg_pairs_guard() from public, anon, authenticated;
grant execute on function public.trg_pairs_guard() to service_role;
revoke execute on function public.trg_profiles_guard() from public, anon, authenticated;
grant execute on function public.trg_profiles_guard() to service_role;
revoke execute on function public.trg_treat_requests_guard() from public, anon, authenticated;
grant execute on function public.trg_treat_requests_guard() to service_role;

-- ---------------------------------------------------------------------------
-- 2. matches: select + constrained finished-result insert only.
-- ---------------------------------------------------------------------------
-- Replaces matches_all (FOR ALL). The client paths that must keep
-- working insert a FINISHED row for their own pair (LOCAL/BOT result,
-- ONLINE result whose start row was never created); every other
-- write goes through a SECURITY DEFINER function
-- (get_or_create_active_match / start_new_match create the active
-- row and stamp started_by, finish_match writes the result,
-- end_match abandons). No UPDATE/DELETE policy remains, and the
-- table privileges are revoked too, so a direct update/delete fails
-- loudly with permission denied instead of matching 0 rows (the
-- Phase 3 economy-table pattern; definer functions run as the owner
-- and are unaffected). Anon loses all write privileges on the table;
-- its SELECT grant is left in place but the select policy calls
-- is_pair_member, which anon can no longer execute, so anon reads
-- fail with permission denied rather than returning rows.

drop policy if exists matches_all on public.matches;
drop policy if exists matches_select on public.matches;
create policy matches_select on public.matches
    for select using (public.is_pair_member(pair_id));

drop policy if exists matches_insert on public.matches;
create policy matches_insert on public.matches
    for insert with check (
        public.is_pair_member(pair_id)
        and status = 'finished'
        and mode in ('LOCAL', 'BOT', 'ONLINE')
        and score_one >= 0
        and score_two >= 0
        and started_by is null
        and (
            winner_id is null
            or exists (
                select 1 from public.pairs pr
                where pr.id = pair_id
                  and (pr.player_one_id = winner_id
                       or pr.player_two_id = winner_id)
            )
        )
    );

drop policy if exists matches_update on public.matches;
drop policy if exists matches_delete on public.matches;

grant select, insert on public.matches to authenticated;
revoke update, delete on public.matches from public, authenticated;
revoke insert, update, delete on public.matches from anon;
grant select, insert, update, delete on public.matches to service_role;

-- ---------------------------------------------------------------------------
-- 3. Economy claim guards.
-- ---------------------------------------------------------------------------
-- Redefinitions of the Phase 3/4/6 functions with the claim holes
-- closed. Bodies are otherwise identical to the versions they
-- replace (amounts, ledger reasons, error codes, idempotency
-- indexes). CREATE OR REPLACE preserves the ACLs set in section 1;
-- the revoke/grant after each function re-asserts them anyway so
-- this section is safe to run on its own.

-- 3a. claim_daily (3-arg): date window + exact daily kind.
-- p_date must be today or yesterday (UTC current_date; yesterday is
-- the midnight grace the client allows), and p_kind must name a
-- real daily item for that date. Internal-only after section 1c:
-- the 4-arg overload below is the client entry point.
create or replace function public.claim_daily(p_pair_id uuid, p_kind text, p_date text)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_amount int;
    v_reason text;
    v_date date;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'claim_daily: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'claim_daily: not_pair_member';
    end if;
    if p_date !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' then
        raise exception 'claim_daily: invalid_date';
    end if;
    begin
        v_date := p_date::date;
    exception when others then
        raise exception 'claim_daily: invalid_date';
    end;
    if v_date < current_date - 1 or v_date > current_date then
        raise exception 'claim_daily: invalid_date';
    end if;

    if p_kind = 'challenge' then
        v_amount := 15;
        v_reason := 'daily_challenge:' || p_date;
    elsif p_kind ~ ('^task:daily-' || p_date || '-task-[123]$') then
        v_amount := 5;
        v_reason := 'daily_task:' || substring(p_kind from 6) || ':' || p_date;
    else
        raise exception 'claim_daily: invalid_kind';
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    perform 1 from public.profiles where id = v_me for update;

    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, v_amount, v_reason, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'daily\_%' or reason like 'streak\_%'
        do nothing;

    if not found then
        raise exception 'claim_daily: already_claimed';
    end if;

    update public.profiles
    set hearts_balance = hearts_balance + v_amount
    where id = v_me;

    return (select hearts_balance from public.profiles where id = v_me);
end;
$$;

revoke execute on function public.claim_daily(uuid, text, text) from public, anon, authenticated;
grant execute on function public.claim_daily(uuid, text, text) to service_role;

-- 3b. claim_daily (4-arg): exact derived XP.
-- The amount is derived server-side with FNV-1a-32, mirroring
-- EconomyServerRules.derivedDailyXpAmount in the client:
--   challenge: 50 + 10 * (h % 11), h = fnv1a32(
--       'duoplay:daily-xp:challenge:' || p_date)
--   task N:    50 + 10 * (h % 6),  h = fnv1a32(
--       'duoplay:daily-xp:task:' || N || ':' || p_date)
-- Pinned vectors (2026-12-13): challenge 150, tasks 50 / 100 / 90.
-- Membership is checked before the derivation so an outsider gets
-- not_pair_member, not an XP oracle; the date window itself is
-- enforced by the 3-arg function this calls (so a correct-amount
-- claim for an out-of-window date fails invalid_date, a wrong
-- amount fails invalid_xp first). SHIP TOGETHER with the client
-- engine cutover to the derived amount — see the header ship note.
create or replace function public.claim_daily(p_pair_id uuid, p_kind text, p_date text, p_xp int)
returns table (hearts_balance int, xp_gained int, total_xp int, level int)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_balance int;
    v_reason text;
    v_seed text;
    v_bytes bytea;
    v_hash bigint;
    v_i int;
    v_expected int;
    v_total_xp int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'claim_daily: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'claim_daily: not_pair_member';
    end if;

    if p_kind = 'challenge' then
        v_seed := 'duoplay:daily-xp:challenge:' || p_date;
        v_reason := 'xp_daily_challenge:' || p_date;
    elsif p_kind ~ ('^task:daily-' || p_date || '-task-[123]$') then
        v_seed := 'duoplay:daily-xp:task:'
            || substring(p_kind from length(p_kind)) || ':' || p_date;
        v_reason := 'xp_daily_task:' || substring(p_kind from 6) || ':' || p_date;
    else
        raise exception 'claim_daily: invalid_kind';
    end if;

    -- FNV-1a-32 over the seed's UTF-8 bytes (the seed is ASCII).
    -- bigint arithmetic: the multiply peaks below 2^32 * 16777619,
    -- far inside bigint range; the mask keeps the low 32 bits,
    -- exactly like the client's Long mask.
    v_bytes := convert_to(v_seed, 'UTF8');
    v_hash := 2166136261;
    for v_i in 0 .. length(v_bytes) - 1 loop
        v_hash := ((v_hash # get_byte(v_bytes, v_i)::bigint) * 16777619)
            & 4294967295;
    end loop;
    v_expected := case when p_kind = 'challenge'
        then 50 + 10 * (v_hash % 11)::int
        else 50 + 10 * (v_hash % 6)::int
    end;
    if p_xp is distinct from v_expected then
        raise exception 'claim_daily: invalid_xp';
    end if;

    -- The 3-arg claim_daily banks the hearts and enforces the date
    -- window, the exact kind and once-per-day (raising
    -- invalid_date / invalid_kind / already_claimed). Same
    -- transaction, so the XP insert below rolls back with it on any
    -- failure. This call runs as the definer/owner, which is why
    -- revoking authenticated EXECUTE on the 3-arg overload (1c)
    -- does not break it.
    v_balance := public.claim_daily(p_pair_id, p_kind, p_date);

    insert into public.xp_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, p_xp, v_reason, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'xp\_daily\_%' or reason like 'xp\_streak\_%'
        do nothing;

    if not found then
        raise exception 'claim_daily: already_claimed';
    end if;

    v_total_xp := public.apply_xp_gain(v_me, p_xp);

    return query select v_balance, p_xp, v_total_xp, public.level_for_xp(v_total_xp);
    return;
end;
$$;

revoke execute on function public.claim_daily(uuid, text, text, int) from public, anon;
grant execute on function public.claim_daily(uuid, text, text, int) to authenticated, service_role;

-- 3c. claim_all_tasks_bonus: same date window as claim_daily, and
-- only the three real task ledger reasons for that date count
-- (invented task ids can no longer be claimed at all after 3a, and
-- any such rows farmed before this migration no longer unlock the
-- bonus).
create or replace function public.claim_all_tasks_bonus(p_pair_id uuid, p_date text)
returns table (hearts_balance int, xp int)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_date date;
    v_claimed_tasks int;
    v_xp int;
    v_new_xp int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'claim_all_tasks_bonus: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'claim_all_tasks_bonus: not_pair_member';
    end if;
    if p_date !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' then
        raise exception 'claim_all_tasks_bonus: invalid_date';
    end if;
    begin
        v_date := p_date::date;
    exception when others then
        raise exception 'claim_all_tasks_bonus: invalid_date';
    end;
    if v_date < current_date - 1 or v_date > current_date then
        raise exception 'claim_all_tasks_bonus: invalid_date';
    end if;

    perform pg_advisory_xact_lock(hashtext('duoplay:bonus:' || p_pair_id::text));

    if exists (
        select 1 from public.hearts_transactions
        where pair_id = p_pair_id
          and reason = 'daily_all_tasks_bonus:' || p_date
    ) then
        raise exception 'claim_all_tasks_bonus: already_claimed';
    end if;

    select count(distinct reason)
    into v_claimed_tasks
    from public.hearts_transactions
    where profile_id = v_me
      and reason in (
          'daily_task:daily-' || p_date || '-task-1:' || p_date,
          'daily_task:daily-' || p_date || '-task-2:' || p_date,
          'daily_task:daily-' || p_date || '-task-3:' || p_date
      );

    if v_claimed_tasks < 3 then
        raise exception 'claim_all_tasks_bonus: not_all_tasks_claimed';
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    select p.xp into v_xp
    from public.profiles p where p.id = v_me for update;
    if not found then
        raise exception 'claim_all_tasks_bonus: profile_not_found';
    end if;
    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, 30, 'daily_all_tasks_bonus:' || p_date, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'daily\_%' or reason like 'streak\_%'
        do nothing;

    if not found then
        raise exception 'claim_all_tasks_bonus: already_claimed';
    end if;

    update public.profiles p
    set hearts_balance = p.hearts_balance + 30
    where p.id = v_me;

    v_new_xp := public.apply_xp_gain(v_me, 50);

    return query
        select p.hearts_balance, p.xp
        from public.profiles p
        where p.id = v_me;
    return;
end;
$$;

revoke execute on function public.claim_all_tasks_bonus(uuid, text) from public, anon;
grant execute on function public.claim_all_tasks_bonus(uuid, text) to authenticated, service_role;

-- 3d. award_milestone: once per streak.
-- The streak's start is last_played_date - (current_days - 1). A
-- prior milestone ledger row for the caller dated on/after that
-- start means this streak already paid the milestone, however many
-- days past the threshold the streak now is. A claim from a
-- previous, broken streak predates the new streak's start and does
-- not block re-earning. Restore case: a streak restored across the
-- missed day and then played today has current_days counting the
-- restored day, so the computed start is one day later than the
-- true first played day — still before any possible milestone
-- claim date in this streak (the earliest claim is at the
-- threshold day), and a first claim on the restore-jump day itself
-- has no prior row in the window, so it pays.
create or replace function public.award_milestone(p_pair_id uuid, p_days int)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_amount int;
    v_reason text;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
    v_streak public.streaks%rowtype;
    v_streak_start date;
    v_xp_amount int;
    v_xp_reason text;
begin
    if v_me is null then
        raise exception 'award_milestone: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'award_milestone: not_pair_member';
    end if;
    if p_days not in (7, 30) then
        raise exception 'award_milestone: invalid_days';
    end if;

    select * into v_streak
    from public.streaks
    where pair_id = p_pair_id;
    if not found
        or v_streak.current_days < p_days
        or v_streak.last_played_date is distinct from to_char(current_date, 'YYYY-MM-DD') then
        raise exception 'award_milestone: not_reached';
    end if;

    v_amount := case when p_days = 7 then 25 else 100 end;
    v_reason := 'streak_' || p_days || ':' || to_char(current_date, 'YYYY-MM-DD');
    v_xp_amount := case when p_days = 7 then 50 else 100 end;
    v_xp_reason := 'xp_streak_' || p_days || ':' || to_char(current_date, 'YYYY-MM-DD');
    v_streak_start := v_streak.last_played_date::date - (v_streak.current_days - 1);

    perform set_config('duoplay.internal_write', 'on', true);

    -- Lock the caller's profile before the once-per-streak check so
    -- two concurrent claims from the same caller serialise and the
    -- second sees the first's ledger row.
    perform 1 from public.profiles where id = v_me for update;

    if exists (
        select 1 from public.hearts_transactions
        where profile_id = v_me
          and reason ~ ('^streak_' || p_days || ':[0-9]{4}-[0-9]{2}-[0-9]{2}$')
          and split_part(reason, ':', 2)::date >= v_streak_start
    ) then
        raise exception 'award_milestone: already_claimed';
    end if;

    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, v_amount, v_reason, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'daily\_%' or reason like 'streak\_%'
        do nothing;

    if not found then
        raise exception 'award_milestone: already_claimed';
    end if;

    update public.profiles
    set hearts_balance = hearts_balance + v_amount
    where id = v_me;

    insert into public.xp_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, v_xp_amount, v_xp_reason, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'xp\_daily\_%' or reason like 'xp\_streak\_%'
        do nothing;

    if found then
        perform public.apply_xp_gain(v_me, v_xp_amount);
    end if;

    return (select hearts_balance from public.profiles where id = v_me);
end;
$$;

revoke execute on function public.award_milestone(uuid, int) from public, anon;
grant execute on function public.award_milestone(uuid, int) to authenticated, service_role;

-- 3e. record_streak_day: a streak day must be backed by a finished
-- match today. Ordering is safe on every client path:
-- GameViewModel.recordMatch writes/finishes the match row first
-- (LOCAL/BOT insert with played_at_epoch_ms = finish time, ONLINE
-- finish_match stamps server time, ONLINE-no-start-row insert) and
-- only then calls the streak rpc, so the finished row is already
-- committed when this runs. Rejects with
-- 'record_streak_day: no_finished_match_today' when the pair has no
-- finished match with played_at_epoch_ms in today's UTC window.
create or replace function public.record_streak_day(p_pair_id uuid)
returns table (
    current_days int,
    longest_days int,
    last_played_date text,
    last_streak_days int
)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_today_start_ms bigint :=
        (extract(epoch from (current_date::timestamp at time zone 'UTC')) * 1000)::bigint;
    v_row public.streaks%rowtype;
    v_gap int;
    v_new_current int;
    v_new_longest int;
    v_new_last int;
begin
    if auth.uid() is null then
        raise exception 'record_streak_day: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'record_streak_day: not_pair_member';
    end if;
    if not exists (
        select 1 from public.matches
        where pair_id = p_pair_id
          and status = 'finished'
          and played_at_epoch_ms >= v_today_start_ms
          and played_at_epoch_ms < v_today_start_ms + 86400000
    ) then
        raise exception 'record_streak_day: no_finished_match_today';
    end if;

    perform pg_advisory_xact_lock(hashtext('duoplay:streak:' || p_pair_id::text));

    select * into v_row
    from public.streaks
    where pair_id = p_pair_id
    for update;

    if not found then
        insert into public.streaks
            (pair_id, current_days, longest_days, last_played_date, last_streak_days)
        values
            (p_pair_id, 1, 1, v_today, 1)
        returning * into v_row;
    else
        if v_row.last_played_date is null then
            v_gap := null;
        else
            v_gap := (to_date(v_today, 'YYYY-MM-DD') - to_date(v_row.last_played_date, 'YYYY-MM-DD'))::int;
        end if;

        if v_gap = 0 then
            v_new_current := v_row.current_days;
            v_new_last := greatest(v_row.last_streak_days, v_row.current_days);
        elsif v_gap = 1 then
            v_new_current := v_row.current_days + 1;
            v_new_last := v_new_current;
        else
            v_new_current := 1;
            v_new_last := v_row.current_days;
        end if;
        v_new_longest := greatest(v_row.longest_days, v_new_current);

        update public.streaks
        set current_days = v_new_current,
            longest_days = v_new_longest,
            last_played_date = v_today,
            last_streak_days = v_new_last
        where pair_id = p_pair_id
        returning * into v_row;
    end if;

    -- The pairs_guard trigger blocks direct pairs updates; this
    -- definer function is a legal writer, so set the flag first.
    -- (The Phase 4 original omitted this and only ever worked in
    -- the one-transaction test harness, where an earlier server
    -- function had left the flag on; a real PostgREST call, flag
    -- off, failed at this update.)
    perform set_config('duoplay.internal_write', 'on', true);

    update public.pairs
    set streak_days = v_row.current_days,
        last_played_date = v_row.last_played_date
    where id = p_pair_id;

    return query select
        v_row.current_days,
        v_row.longest_days,
        v_row.last_played_date,
        v_row.last_streak_days;
    return;
end;
$$;

revoke execute on function public.record_streak_day(uuid) from public, anon;
grant execute on function public.record_streak_day(uuid) to authenticated, service_role;
