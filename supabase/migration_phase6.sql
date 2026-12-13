-- DuoPlay — Phase 6 migration: server-banked XP + level curve (v1.19, Fix 2)
-- ==========================================================================
-- Run this file in the Supabase Dashboard (SQL Editor -> New query
-- -> paste -> Run) on the LIVE 'duoplay' project, AFTER, in order:
--   1. supabase/schema.sql (or migration_hearts.sql for older projects)
--   2. supabase/migration_phase2.sql
--   3. supabase/migration_phase3.sql
--   4. supabase/migration_phase4.sql
--   5. supabase/migration_phase5.sql
-- Do NOT run it before step 5. It is safe to run again: every
-- statement uses IF NOT EXISTS / CREATE OR REPLACE / DROP ... IF
-- EXISTS, or ON CONFLICT handling. supabase/schema.sql carries the
-- same objects, so a fresh install gets the identical schema without
-- running this file.
--
-- What it adds:
--   1. xp_transactions ledger table (the XP equivalent of
--      hearts_transactions) + idempotency indexes + RLS (select-only
--      for pair members) + REVOKE of direct writes from authenticated.
--   2. The ONE level curve, identical to domain/engine/LevelCurve.kt:
--        XP to REACH level L (cumulative) = 25 * (L-1) * (L+2)
--        (L2=100, L3=250, L4=450, L5=700, L6=1000, L7=1350, L8=1750,
--         L9=2200, L10=2700, then the formula continues).
--        xp_threshold_for_level(L) / level_for_xp(xp) / apply_xp_gain
--        (banks XP and recomputes profiles.level in one UPDATE).
--   3. award_match_xp(p_match_id) — banks XP for BOTH members from
--      the finished match row in one transaction (win 40, draw 20,
--      loss 10, bot win 20), idempotent per match, returns the
--      caller's XP gained + new total + level.
--   4. claim_daily(p_pair_id, p_kind, p_date, p_xp) — a 4-argument
--      OVERLOAD of the Phase 3 claim_daily. The 3-argument function
--      is NOT changed (byte-identical; its tests_phase3 assertions
--      still hold): the overload calls it to bank the hearts, then
--      banks the XP atomically in the same transaction. The XP value
--      cannot be computed server-side — DailyChallengeEngine
--      generates xpReward client-side with Kotlin Random seeded from
--      the date hash (challenge 50-150 step 10, task 50-100 step 10),
--      which Postgres cannot reproduce — so the overload VALIDATES
--      the client-sent amount against those ranges and steps and
--      rejects anything else with 'claim_daily: invalid_xp'. The
--      exposure is bounded: at most 150 XP, once per day per kind,
--      gated by the same once-per-day hearts ledger.
--   5. award_milestone redefined (Phase 4 body + XP): the same
--      milestone now also banks XP in the same transaction (7-day 50,
--      30-day 100). Hearts amounts, the server streak verification
--      and every error code are unchanged.
--   6. claim_all_tasks_bonus(p_pair_id, p_date) — pays +30 Hearts
--      and +50 XP to the CALLER, once per day per pair, only when
--      the caller really has claimed all three daily tasks for that
--      date (verified from the hearts ledger). Idempotent
--      (already_claimed). The XP is banked by the shared
--      apply_xp_gain helper (section 2), so the level comes from the
--      one curve — no inline copy. The hearts ledger row
--      ('daily_all_tasks_bonus:<date>') is the audit trail for the
--      bonus as a whole; unlike the other XP awards it writes no
--      xp_transactions row (see section 6).
--
-- All new/changed functions are SECURITY DEFINER with
-- search_path = public, EXECUTE revoked from public and granted to
-- authenticated (apply_xp_gain is an internal helper: revoked from
-- public and NOT granted — only the SECURITY DEFINER economy
-- functions call it). No Phase 2-5 function changes behaviour:
-- award_match_hearts, the 3-argument claim_daily and the other
-- economy functions are untouched; award_milestone keeps its hearts
-- amount, verification and error codes and only gains the XP write.
--
-- LIVE APPLICATION NOTE: PostgREST resolves the claim_daily overload
-- from the arguments the app sends (4 arguments -> the 4-argument
-- version). supabase/tests_phase6.sql calls the functions directly
-- in SQL; verify the app's rpc call live after applying.

-- ---------------------------------------------------------------------------
-- 1. xp_transactions ledger.
-- ---------------------------------------------------------------------------
-- Mirrors hearts_transactions: one row per XP award, with the same
-- idempotency keys (one match award per player per match; one daily /
-- milestone XP award per player per reason). profiles.xp / level are
-- the balances; this table is the audit trail. ON DELETE CASCADE on
-- profile_id / pair_id: deleting a profile (delete_my_account) or a
-- pair removes its XP rows with it, so no extra step is needed there.

create table if not exists public.xp_transactions (
    id uuid primary key default gen_random_uuid(),
    profile_id uuid not null references public.profiles (id) on delete cascade,
    pair_id uuid not null references public.pairs (id) on delete cascade,
    amount int not null,
    reason text not null,
    match_id uuid references public.matches (id) on delete set null,
    created_at_epoch_ms bigint not null default 0
);

create index if not exists idx_xp_transactions_profile_id on public.xp_transactions (profile_id);
create index if not exists idx_xp_transactions_pair_id on public.xp_transactions (pair_id);
create index if not exists idx_xp_transactions_created_at on public.xp_transactions (created_at_epoch_ms desc);

alter table public.xp_transactions enable row level security;

-- A player is paid XP for one match at most once, whatever the client
-- reports. A daily / milestone XP reward is paid at most once per
-- player per reason (the reason encodes the date).
create unique index if not exists idx_xp_tx_one_match_award
    on public.xp_transactions (profile_id, match_id)
    where match_id is not null;

create unique index if not exists idx_xp_tx_one_daily_or_milestone
    on public.xp_transactions (profile_id, reason)
    where reason like 'xp\_daily\_%' or reason like 'xp\_streak\_%';

-- Reads only: a pair member may read the pair's XP rows (the same
-- rule as hearts_transactions); writes are revoked below and happen
-- only in the server functions in sections 3-5.
drop policy if exists xp_transactions_select on public.xp_transactions;
create policy xp_transactions_select on public.xp_transactions
    for select using (public.is_pair_member(pair_id));

revoke insert, update, delete on public.xp_transactions from authenticated;

-- ---------------------------------------------------------------------------
-- 2. The level curve.
-- ---------------------------------------------------------------------------
-- ONE formula, implemented identically in Kotlin
-- (domain/engine/LevelCurve.kt) and here. XP needed to REACH level L
-- (cumulative) = 25 * (L-1) * (L+2). level_for_xp inverts it by
-- solving 25*(k^2+3k) <= xp for k = L-1, then corrects any float
-- rounding at exact boundaries with integer threshold checks, so a
-- boundary value (100, 250, ..., 2700) always lands on the higher
-- level. apply_xp_gain is the single writer of profiles.xp/level:
-- it adds the XP and recomputes the level from the new total in one
-- UPDATE, so xp and level can never disagree. It runs under the
-- caller's SECURITY DEFINER function (which sets the internal-write
-- flag first, so the profiles_guard trigger lets it through).

create or replace function public.xp_threshold_for_level(p_level int)
returns bigint
language sql
immutable
as $$
    select case
        when p_level is null or p_level <= 1 then 0::bigint
        else 25::bigint * (p_level - 1) * (p_level + 2)
    end;
$$;

create or replace function public.level_for_xp(p_xp int)
returns int
language plpgsql
immutable
as $$
declare
    v_xp int := greatest(coalesce(p_xp, 0), 0);
    v_level int;
begin
    -- Invert 25*(k^2+3k) <= xp with k = L-1:
    -- k = (-3 + sqrt(9 + 4*xp/25)) / 2, level = k + 1.
    v_level := 1 + floor((-3 + sqrt(9 + 4 * v_xp::double precision / 25)) / 2)::int;
    -- Correct any float rounding at exact boundaries with integer
    -- threshold checks (threshold(L+1) = 25*L*(L+3)).
    while 25::bigint * v_level * (v_level + 3) <= v_xp loop
        v_level := v_level + 1;
    end loop;
    while v_level > 1 and 25::bigint * (v_level - 1) * (v_level + 2) > v_xp loop
        v_level := v_level - 1;
    end loop;
    return v_level;
end;
$$;

create or replace function public.apply_xp_gain(p_profile_id uuid, p_amount int)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_new int;
begin
    update public.profiles
    set xp = xp + p_amount,
        level = public.level_for_xp(xp + p_amount)
    where id = p_profile_id
    returning xp into v_new;
    return v_new;
end;
$$;

revoke execute on function public.xp_threshold_for_level(int) from public;
grant execute on function public.xp_threshold_for_level(int) to authenticated;
revoke execute on function public.level_for_xp(int) from public;
grant execute on function public.level_for_xp(int) to authenticated;
revoke execute on function public.apply_xp_gain(uuid, int) from public;
-- apply_xp_gain is intentionally NOT granted to authenticated: it is
-- an internal helper, called only by the SECURITY DEFINER economy
-- functions below (which run as the table owner).

-- ---------------------------------------------------------------------------
-- 3. award_match_xp(p_match_id uuid)
--    -> TABLE (xp_gained int, total_xp int, level int)
-- ---------------------------------------------------------------------------
-- Banks XP for BOTH members of the pair for one finished match, from
-- the stored match row: winner 40 (20 vs the bot), draw 20 each,
-- loss 10. In BOT mode only the caller (the human) is paid — the
-- "partner" slot is the bot. Verifies the match exists, is
-- 'finished', and belongs to the caller's pair. Idempotent: the
-- idx_xp_tx_one_match_award index plus ON CONFLICT DO NOTHING makes
-- a second call for the same match pay 0 (it returns xp_gained 0
-- with the caller's current total and level). Each player's level is
-- recomputed from their new xp in the same transaction.
-- Rejects with 'award_match_xp: not_authenticated |
-- match_not_found | match_not_finished | not_pair_member'.

create or replace function public.award_match_xp(p_match_id uuid)
returns table (xp_gained int, total_xp int, level int)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_match public.matches%rowtype;
    v_pair public.pairs%rowtype;
    v_player uuid;
    v_amount int;
    v_reason text;
    v_my_gained int := 0;
    v_my_total int := 0;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'award_match_xp: not_authenticated';
    end if;

    select * into v_match from public.matches where id = p_match_id;
    if not found then
        raise exception 'award_match_xp: match_not_found';
    end if;
    if v_match.status <> 'finished' then
        raise exception 'award_match_xp: match_not_finished';
    end if;
    if not public.is_pair_member(v_match.pair_id) then
        raise exception 'award_match_xp: not_pair_member';
    end if;
    select * into v_pair from public.pairs where id = v_match.pair_id;

    perform set_config('duoplay.internal_write', 'on', true);

    for v_player in
        select p from (values (v_pair.player_one_id), (v_pair.player_two_id)) as t(p)
        where p is not null
          and (v_match.mode <> 'BOT' or p = v_me)
    loop
        if v_match.winner_id is null then
            v_amount := 20;
            v_reason := 'xp_match_draw';
        elsif v_match.winner_id = v_player then
            v_amount := case when v_match.mode = 'BOT' then 20 else 40 end;
            v_reason := case when v_match.mode = 'BOT' then 'xp_bot_win' else 'xp_match_win' end;
        else
            v_amount := 10;
            v_reason := 'xp_match_loss';
        end if;

        insert into public.xp_transactions
            (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
        values
            (v_player, v_match.pair_id, v_amount, v_reason, p_match_id, v_now)
        on conflict (profile_id, match_id) where match_id is not null do nothing;

        if found then
            if v_player = v_me then
                v_my_gained := v_amount;
                v_my_total := public.apply_xp_gain(v_player, v_amount);
            else
                perform public.apply_xp_gain(v_player, v_amount);
            end if;
        end if;
    end loop;

    -- A repeat call pays nobody, so v_my_total is still 0: read the
    -- caller's current total back instead of reporting 0.
    if v_my_total = 0 then
        select xp into v_my_total from public.profiles where id = v_me;
        v_my_total := coalesce(v_my_total, 0);
    end if;

    return query select v_my_gained, v_my_total, public.level_for_xp(v_my_total);
    return;
end;
$$;

revoke execute on function public.award_match_xp(uuid) from public;
grant execute on function public.award_match_xp(uuid) to authenticated;

-- ---------------------------------------------------------------------------
-- 4. claim_daily(p_pair_id uuid, p_kind text, p_date text, p_xp int)
--    -> TABLE (hearts_balance int, xp_gained int, total_xp int, level int)
-- ---------------------------------------------------------------------------
-- 4-argument OVERLOAD of the Phase 3 claim_daily. The 3-argument
-- function is NOT redefined here — it keeps its exact behaviour
-- (hearts 15 challenge / 5 task, once per day, same error codes) and
-- its tests_phase3 assertions still hold. This overload calls it to
-- bank the hearts, then banks the XP atomically in the same
-- transaction: a failure anywhere (already claimed, invalid XP)
-- rolls both back, so hearts can never land without their XP.
--
-- Why the XP amount comes from the caller: DailyChallengeEngine
-- generates xpReward client-side with Kotlin Random seeded from the
-- date hash (challenge 50-150 step 10, task 50-100 step 10), which
-- Postgres cannot reproduce. The overload therefore VALIDATES the
-- amount (range + step of 10) before any write and rejects anything
-- else with 'claim_daily: invalid_xp'. The trust is bounded: at most
-- 150 XP, once per day per kind, and the claim itself is still gated
-- by the once-per-day hearts ledger.
-- Rejects with 'claim_daily: not_authenticated | not_pair_member |
-- invalid_date | invalid_kind | invalid_xp | already_claimed'
-- (the first five come from the 3-argument function it calls).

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
    v_total_xp int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'claim_daily: not_authenticated';
    end if;

    -- Validate the XP BEFORE any write: an invalid amount must not
    -- bank hearts and then fail.
    if p_kind = 'challenge' then
        if p_xp is null or p_xp < 50 or p_xp > 150 or p_xp % 10 <> 0 then
            raise exception 'claim_daily: invalid_xp';
        end if;
        v_reason := 'xp_daily_challenge:' || p_date;
    elsif p_kind ~ '^task:[A-Za-z0-9_-]+$' then
        if p_xp is null or p_xp < 50 or p_xp > 100 or p_xp % 10 <> 0 then
            raise exception 'claim_daily: invalid_xp';
        end if;
        v_reason := 'xp_daily_task:' || substring(p_kind from 6) || ':' || p_date;
    else
        raise exception 'claim_daily: invalid_kind';
    end if;

    -- The Phase 3 3-argument claim_daily banks the hearts and
    -- enforces once-per-day (raising already_claimed on a repeat);
    -- it also checks membership and the date. Same transaction, so
    -- the XP insert below rolls back with it on any failure.
    v_balance := public.claim_daily(p_pair_id, p_kind, p_date);

    insert into public.xp_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, p_xp, v_reason, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'xp\_daily\_%' or reason like 'xp\_streak\_%'
        do nothing;

    if not found then
        -- Unreachable on a first claim (the hearts insert just
        -- succeeded, so this reason is fresh) — but if the XP row
        -- ever did exist, the hearts must not stay banked without
        -- the XP: raising rolls the whole transaction back.
        raise exception 'claim_daily: already_claimed';
    end if;

    v_total_xp := public.apply_xp_gain(v_me, p_xp);

    return query select v_balance, p_xp, v_total_xp, public.level_for_xp(v_total_xp);
    return;
end;
$$;

revoke execute on function public.claim_daily(uuid, text, text, int) from public;
grant execute on function public.claim_daily(uuid, text, text, int) to authenticated;

-- ---------------------------------------------------------------------------
-- 5. award_milestone — Phase 4 body + XP (v1.19)
-- ---------------------------------------------------------------------------
-- Redefines the Phase 4 version (same signature, same return). The
-- hearts amount (7-day 25, 30-day 100), the server streak
-- verification (current_days >= p_days AND played today) and every
-- error code (not_authenticated / not_pair_member / invalid_days /
-- not_reached / already_claimed) are UNCHANGED. The only addition:
-- the same milestone also banks XP in the same transaction (7-day
-- 50 XP, 30-day 100 XP), with its own once-per-day ledger reason
-- ('xp_streak_7:YYYY-MM-DD' / 'xp_streak_30:YYYY-MM-DD'), and the
-- level is recomputed from the new total.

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

    -- Phase 4: verify the milestone against the server streak row
    -- instead of trusting the client's report.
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
        raise exception 'award_milestone: already_claimed';
    end if;

    update public.profiles
    set hearts_balance = hearts_balance + v_amount
    where id = v_me;

    -- v1.19: bank the milestone XP in the same transaction. The XP
    -- ledger reason encodes the date, so the XP pays at most once
    -- per day per milestone — and the hearts insert above already
    -- raised already_claimed on a repeat, so the XP can never pay
    -- twice either.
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

revoke execute on function public.award_milestone(uuid, int) from public;
grant execute on function public.award_milestone(uuid, int) to authenticated;

-- ---------------------------------------------------------------------------
-- 6. claim_all_tasks_bonus(p_pair_id uuid, p_date text)
--    -> TABLE (hearts_balance int, xp int)
-- (Fix 3, v1.19 — merged from migration_phase6_bonus_fragment.sql;
-- the fragment file is deleted, this is the only live copy.)
-- ---------------------------------------------------------------------------

-- Pays +30 Hearts and +50 XP to the CALLER, once per day per pair,
-- and only when the caller really has claimed all three daily tasks
-- for that date. The Hearts and the XP land in the same transaction.
--
-- Rules (same hardening as phases 2-5):
--   * SECURITY DEFINER, search_path = public, EXECUTE revoked from
--     public / granted to authenticated.
--   * Auth + pair-membership checks first, then the date check
--     (yyyy-MM-dd, not in the future) — same as claim_daily.
--   * The server verifies the three task claims from the ledger
--     itself: it counts the DISTINCT task ids in hearts_transactions
--     rows with reason 'daily_task:<id>:<date>' for the caller. The
--     client never reports which tasks are claimed; a caller with
--     fewer than 3 distinct claimed task ids for that date is refused
--     with 'not_all_tasks_claimed'. (Bare 'daily_task' rows written by
--     old offline clients carry no id/date and never count.)
--   * Once per day per pair: a hearts_transactions row with reason
--     'daily_all_tasks_bonus:<date>' for the pair means the bonus is
--     already paid, whoever claimed it — a second claim (by either
--     member) is refused with 'already_claimed'. An advisory lock per
--     pair serialises concurrent claims from both members, and the
--     per-profile unique index idx_hearts_tx_one_daily_or_milestone
--     (reason like 'daily_%') is the backstop via ON CONFLICT
--     DO NOTHING.
--   * Amounts are computed server-side, never taken from the caller.
--   * The profiles_guard trigger blocks xp/hearts/level writes from
--     direct client statements; this function sets the internal-write
--     flag (section 0 of migration_phase3.sql) before writing, like
--     every other economy function.
--   * Level is recomputed from the new xp in the same transaction
--     by the shared apply_xp_gain helper (section 2 of
--     migration_phase6.sql) — the one level curve
--     (FIXES_UXPILOT_GAPS.md section 2: XP to reach level L =
--     25 * (L-1) * (L+2)); no inline copy of the formula lives here.
--   * The bonus writes no xp_transactions row: the hearts ledger row
--     ('daily_all_tasks_bonus:<date>', +30) is the audit trail for
--     the bonus as a whole, and the +50 XP is fixed, so the payout is
--     reconstructible from it. (Adding an XP row would need the
--     partial unique index in section 1 widened, which would also
--     change the ON CONFLICT arbiters in claim_daily and
--     award_milestone — not worth the risk for a fixed-amount payout.)
--
-- This function does NOT change claim_daily or any phase 2-5
-- function: their Hearts amounts and error codes stay identical.
-- claim_daily pays no XP; the +50 XP here is the bonus's own payout.
--
-- Rejects with 'claim_all_tasks_bonus: not_authenticated |
-- not_pair_member | invalid_date | already_claimed |
-- not_all_tasks_claimed'.
--
-- The app calls it through PostgREST rpc from
-- SupabaseHeartsRepository.claimAllTasksBonus; the bonus card on the
-- Challenges screen shows the claim button only when all three tasks
-- are claimed for the day, and shows the real payout on success.

create or replace function public.claim_all_tasks_bonus(p_pair_id uuid, p_date text)
returns table (hearts_balance int, xp int)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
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
    if p_date !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
        or p_date > to_char(current_date, 'YYYY-MM-DD') then
        raise exception 'claim_all_tasks_bonus: invalid_date';
    end if;

    -- Serialise bonus claims for this pair so two members claiming
    -- at the same moment cannot both pass the already-paid check
    -- below (same pattern as restore_streak's advisory lock).
    perform pg_advisory_xact_lock(hashtext('duoplay:bonus:' || p_pair_id::text));

    -- Once per day per pair: whoever claimed it first, the pair is
    -- paid. The second claim pays 0.
    if exists (
        select 1 from public.hearts_transactions
        where pair_id = p_pair_id
          and reason = 'daily_all_tasks_bonus:' || p_date
    ) then
        raise exception 'claim_all_tasks_bonus: already_claimed';
    end if;

    -- The caller must really have claimed all three daily tasks for
    -- this date. Task ids are [A-Za-z0-9_-]+ (claim_daily enforces
    -- this), so split_part on ':' is unambiguous: 'daily_task',
    -- '<id>', '<date>'.
    select count(distinct split_part(reason, ':', 2))
    into v_claimed_tasks
    from public.hearts_transactions
    where profile_id = v_me
      and split_part(reason, ':', 1) = 'daily_task'
      and split_part(reason, ':', 3) = p_date;

    if v_claimed_tasks < 3 then
        raise exception 'claim_all_tasks_bonus: not_all_tasks_claimed';
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    -- Qualified with the table alias: xp and hearts_balance are also
    -- this function's OUT column names, so bare references are
    -- ambiguous in PL/pgSQL (error 42702, caught live by test B3).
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

    -- Hearts (+30) land with the ledger row above; the XP (+50) is
    -- banked by the shared apply_xp_gain helper (section 2), which
    -- adds the XP and recomputes profiles.level from the new total
    -- in one UPDATE — the one level curve, no inline copy. Both land
    -- in the same transaction as the ledger row.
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

revoke execute on function public.claim_all_tasks_bonus(uuid, text) from public;
grant execute on function public.claim_all_tasks_bonus(uuid, text) to authenticated;
