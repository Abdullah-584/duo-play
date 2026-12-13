-- DuoPlay — Phase 6 SQL tests (supabase/tests_phase6.sql)
-- =====================================================================
-- Run this in the Supabase Dashboard (SQL Editor -> New query -> paste
-- -> Run) on the LIVE 'duoplay' project AFTER applying, in order:
--   1. supabase/schema.sql (or migration_hearts.sql for older projects)
--   2. supabase/migration_phase2.sql
--   3. supabase/migration_phase3.sql
--   4. supabase/migration_phase4.sql
--   5. supabase/migration_phase5.sql
--   6. supabase/migration_phase6.sql
--   ... through supabase/migration_phase8.sql
-- Do NOT run it before step 6: the Phase 6 functions, the
-- xp_transactions table and the level curve are what these tests
-- exercise.
--
-- PHASE 8 CONTRACT (updated 2026-12-13): migration_phase8 revoked
-- authenticated EXECUTE on the 3-argument claim_daily (only the
-- 4-argument overload is client-callable), requires p_kind to be
-- 'challenge' or exactly 'task:daily-<p_date>-task-[123]' with p_date
-- today or yesterday, requires p_xp to equal the server-derived
-- FNV-1a-32 amount (challenge 50+10*(h%11) over
-- 'duoplay:daily-xp:challenge:<date>', task N 50+10*(h%6) over
-- 'duoplay:daily-xp:task:<N>:<date>'), and counts only the three real
-- task ledger reasons toward claim_all_tasks_bonus. Every successful
-- claim below therefore sends the derived amount computed in-test by
-- pg_temp.duoplay_test_derived_xp (mirroring migration_phase8
-- section 3b), and expected XP totals/levels are recomputed from
-- that derived value instead of hardcoded. Changes, intent kept:
--   * Before T11, A's profile xp is re-staged (test data only, as
--     postgres) from 170 to 200, so the derived challenge amount
--     (50-150) always crosses the level-3 threshold (250) in T11,
--     as the old fixed 120 did.
--   * T13's invalid-amount cases are now wrong-derived-amount
--     (invalid_xp) and invented/out-of-range task kinds
--     (invalid_kind).
--   * T16 pins the 3-argument revocation: B's 3-argument claim is
--     permission denied and banks nothing (B stays 200 hearts).
--   * T17 keeps its exact-boundary assertion by re-staging A's
--     profile xp (test data only, as postgres) to 450 minus today's
--     derived task-2 amount before the claim, so the claim still
--     lands on exactly 450 XP = level 4.
--   * Bonus suite: task claims are 4-argument derived-XP claims of
--     the real daily task ids, so they bank XP as well as hearts;
--     B3 re-stages A's xp to 60 (level 1) after the third task claim
--     so the bonus itself still proves the +50 XP level-2 crossing
--     (60 + 50 = 110) exactly as before. B5/B7 expectations are
--     recomputed from the derived task amounts.
--
-- How it works: the script creates its OWN test data (two users A
-- and B who are paired, C who is an outsider), then switches between
-- them with SET ROLE + request.jwt.claims — the same mechanism
-- Supabase Auth uses, so auth.uid() and the RLS policies see the
-- test user. Each test prints "PASS T..: ..." (or "PASS B..: ..."
-- for the bonus suite) as a NOTICE; the first failure raises an
-- exception naming the test and stops the run, so a clean run ends
-- with no error. The script is safe to run again: the setup deletes
-- any previous run's rows first, and the teardown removes the test
-- data. The bonus suite (B1-B8) runs after the T teardown and has
-- its own setup; it reuses the same test UUIDs sequentially.
--
-- Expected XP (starting A xp=90 level 1, B xp=0 level 1; hearts A=500, B=200;
-- C = today's derived challenge XP, K1/K2 = today's derived task-1/2 XP):
--   T6  match award M1: A wins (+40) -> A 130 L2; B loses (+10) -> B 10 L1
--   T7  repeat M1 pays 0 -> A 130 L2, B 10 L1
--   T8  draw M2: +20 each -> A 150 L2, B 30 L1
--   T9  bot win M3: A +20 -> A 170 L2; B unchanged (30 L1)
--   T11 daily challenge (derived C, xp re-staged to 200 first):
--       A hearts 515, xp 200+C L3
--   T14 daily task 1 (derived K1): A hearts 520, xp 200+C+K1
--   T15 milestone 7-day: A hearts 545, xp 250+C+K1
--   T16 3-arg claim_daily (B, challenge): permission denied, B unchanged
--       (200 hearts, xp 30 L1)
--   T17 daily task 2 (derived K2, xp re-staged to 450-K2 first):
--       A hearts 550, xp 450 L4 (exact boundary)
--
-- Bonus suite B1-B8 (Fix 3, merged from
-- tests_phase6_bonus_fragment.sql; same test UUIDs as the T suite
-- above, reused sequentially — the T teardown runs first, so the B
-- setup starts clean):
--   (K1..K3 = today's derived task XP, Y1..Y3 = yesterday's; task
--   claims bank their derived XP too, B3 re-stages A xp to 60 first)
--   B2  A claims tasks 1-2 (+5 hearts each)        -> A 110, xp 60+K1+K2
--   B3  A claims task 3 (+5), xp re-staged to 60,
--       + bonus (+30/+50)                          -> A 145, xp 110, level 2
--   B5  B claims tasks 1-3 (+5 each)               -> B 115, xp K1+K2+K3
--       (bonus refused: pair already paid)
--   B7  A claims tasks 1-3 for yesterday (+5 each)
--       + yesterday's bonus (+30/+50)              -> A 190, xp 160+Y1+Y2+Y3
--   C stays at 0 hearts / 0 xp throughout.
--
-- HARNESS RULE (from tests_phase3, 2026-12-11): the Supabase SQL
-- Editor runs a pasted script as ONE transaction. set_config(...,
-- true) is transaction-local, so the internal-write flag the setup
-- sets — and every server function sets — stays ON for the rest of
-- the script, which makes the guard triggers permissive and lets
-- forbidden writes through. Every authenticated block therefore
-- starts by resetting the flag to 'off'. The server functions set it
-- themselves when they need it, so the reset never breaks them.
--
-- NOTE: the script uses fixed UUIDs and fixed dates relative to
-- current_date, so it works whenever it is run. It never touches
-- real user data: every row it creates or deletes carries one of
-- the test UUIDs below.

-- Fixed test identities.
--   A = 10101010-1010-1010-1010-101010101010  (pair member, player one)
--   B = 20202020-2020-2020-2020-202020202020  (pair member, player two)
--   C = 30303030-3030-3030-3030-303030303030  (outsider, not in the pair)
--   P = 40404040-4040-4040-4040-404040404040  (the pair A+B)

-- ---------------------------------------------------------------------------
-- SETUP (runs as postgres; one DO block = one transaction, so the
-- internal-write flag set inside it covers the balance updates).
-- ---------------------------------------------------------------------------
do $$
declare
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    -- Rerunnable: clear any previous run's rows first.
    delete from public.xp_transactions where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.hearts_transactions where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.matches where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.streaks where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.pairs where id = '40404040-4040-4040-4040-404040404040';
    delete from public.profiles where id in (
        '10101010-1010-1010-1010-101010101010',
        '20202020-2020-2020-2020-202020202020',
        '30303030-3030-3030-3030-303030303030'
    );

    insert into public.profiles (id, display_name, avatar_initials) values
        ('10101010-1010-1010-1010-101010101010', 'Test A', 'TA'),
        ('20202020-2020-2020-2020-202020202020', 'Test B', 'TB'),
        ('30303030-3030-3030-3030-303030303030', 'Test C', 'TC');

    insert into public.pairs (id, player_one_id, player_two_id, invite_code, created_at_epoch_ms)
    values ('40404040-4040-4040-4040-404040404040',
            '10101010-1010-1010-1010-101010101010',
            '20202020-2020-2020-2020-202020202020',
            'PH6TEST', v_now);

    -- The profiles_guard trigger blocks balance writes from direct
    -- statements, so the flag is set for this setup transaction only.
    perform set_config('duoplay.internal_write', 'on', true);
    update public.profiles set hearts_balance = 500, xp = 90, level = 1
    where id = '10101010-1010-1010-1010-101010101010';
    update public.profiles set hearts_balance = 200, xp = 0, level = 1
    where id = '20202020-2020-2020-2020-202020202020';

    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values
        ('50505050-5050-5050-5050-505050505050', '40404040-4040-4040-4040-404040404040',
         'tic_tac_toe', '10101010-1010-1010-1010-101010101010', 3, 1, v_now, 'ONLINE', 'finished'),
        ('60606060-6060-6060-6060-606060606060', '40404040-4040-4040-4040-404040404040',
         'tic_tac_toe', null, 0, 0, v_now, 'ONLINE', 'finished'),
        ('70707070-7070-7070-7070-707070707070', '40404040-4040-4040-4040-404040404040',
         'tic_tac_toe', '10101010-1010-1010-1010-101010101010', 3, 0, v_now, 'BOT', 'finished'),
        ('80808080-8080-8080-8080-808080808080', '40404040-4040-4040-4040-404040404040',
         'tic_tac_toe', '10101010-1010-1010-1010-101010101010', 1, 0, v_now, 'ONLINE', 'active');

    -- 7-day streak, played today: award_milestone(7) must succeed.
    insert into public.streaks (pair_id, current_days, longest_days, last_played_date, last_streak_days)
    values ('40404040-4040-4040-4040-404040404040', 7, 7,
            to_char(current_date, 'YYYY-MM-DD'), 6);

    raise notice 'SETUP done: pair 40404040 (A xp=90 L1 hearts=500, B xp=0 L1 hearts=200, C=outsider)';
end $$;

-- ---------------------------------------------------------------------------
-- Test helper: the Phase 8 derived daily XP amount, implemented here
-- independently (same FNV-1a-32 spec as migration_phase8 section 3b /
-- EconomyServerRules.derivedDailyXpAmount) so the claim tests can
-- send the exact amount for whatever today/yesterday happens to be,
-- and recompute expected totals/levels from it. pg_temp only: no
-- public function is added.
-- ---------------------------------------------------------------------------
create or replace function pg_temp.duoplay_test_derived_xp(p_kind text, p_date text)
returns int
language plpgsql
as $$
declare
    v_seed text;
    v_bytes bytea;
    v_hash bigint := 2166136261;
    v_i int;
begin
    if p_kind = 'challenge' then
        v_seed := 'duoplay:daily-xp:challenge:' || p_date;
    else
        v_seed := 'duoplay:daily-xp:task:'
            || substring(p_kind from length(p_kind)) || ':' || p_date;
    end if;
    v_bytes := convert_to(v_seed, 'UTF8');
    for v_i in 0 .. length(v_bytes) - 1 loop
        v_hash := ((v_hash # get_byte(v_bytes, v_i)::bigint) * 16777619)
            & 4294967295;
    end loop;
    return case when p_kind = 'challenge'
        then 50 + 10 * (v_hash % 11)::int
        else 50 + 10 * (v_hash % 6)::int
    end;
end;
$$;

-- ---------------------------------------------------------------------------
-- T1: the level curve — thresholds and boundaries, direct function calls.
-- ---------------------------------------------------------------------------
do $$
begin
    -- Thresholds: 25 * (L-1) * (L+2), pinned one by one.
    if public.xp_threshold_for_level(1) <> 0 then raise exception 'FAIL T1: threshold L1'; end if;
    if public.xp_threshold_for_level(2) <> 100 then raise exception 'FAIL T1: threshold L2'; end if;
    if public.xp_threshold_for_level(3) <> 250 then raise exception 'FAIL T1: threshold L3'; end if;
    if public.xp_threshold_for_level(4) <> 450 then raise exception 'FAIL T1: threshold L4'; end if;
    if public.xp_threshold_for_level(5) <> 700 then raise exception 'FAIL T1: threshold L5'; end if;
    if public.xp_threshold_for_level(6) <> 1000 then raise exception 'FAIL T1: threshold L6'; end if;
    if public.xp_threshold_for_level(7) <> 1350 then raise exception 'FAIL T1: threshold L7'; end if;
    if public.xp_threshold_for_level(8) <> 1750 then raise exception 'FAIL T1: threshold L8'; end if;
    if public.xp_threshold_for_level(9) <> 2200 then raise exception 'FAIL T1: threshold L9'; end if;
    if public.xp_threshold_for_level(10) <> 2700 then raise exception 'FAIL T1: threshold L10'; end if;
    if public.xp_threshold_for_level(11) <> 3250 then raise exception 'FAIL T1: threshold L11'; end if;
    if public.xp_threshold_for_level(20) <> 10450 then raise exception 'FAIL T1: threshold L20'; end if;

    if public.level_for_xp(0) <> 1 then raise exception 'FAIL T1: level 0xp'; end if;
    if public.level_for_xp(99) <> 1 then raise exception 'FAIL T1: level 99xp'; end if;
    if public.level_for_xp(100) <> 2 then raise exception 'FAIL T1: level 100xp'; end if;
    if public.level_for_xp(249) <> 2 then raise exception 'FAIL T1: level 249xp'; end if;
    if public.level_for_xp(250) <> 3 then raise exception 'FAIL T1: level 250xp'; end if;
    if public.level_for_xp(450) <> 4 then raise exception 'FAIL T1: level 450xp'; end if;
    if public.level_for_xp(700) <> 5 then raise exception 'FAIL T1: level 700xp'; end if;
    if public.level_for_xp(1000) <> 6 then raise exception 'FAIL T1: level 1000xp'; end if;
    if public.level_for_xp(1350) <> 7 then raise exception 'FAIL T1: level 1350xp'; end if;
    if public.level_for_xp(1750) <> 8 then raise exception 'FAIL T1: level 1750xp'; end if;
    if public.level_for_xp(2200) <> 9 then raise exception 'FAIL T1: level 2200xp'; end if;
    if public.level_for_xp(2699) <> 9 then raise exception 'FAIL T1: level 2699xp'; end if;
    if public.level_for_xp(2700) <> 10 then raise exception 'FAIL T1: level 2700xp'; end if;
    if public.level_for_xp(3249) <> 10 then raise exception 'FAIL T1: level 3249xp'; end if;
    if public.level_for_xp(3250) <> 11 then raise exception 'FAIL T1: level 3250xp'; end if;
    raise notice 'PASS T1: level curve thresholds L1-L11/L20 and level_for_xp boundaries exact';
end $$;

-- ---------------------------------------------------------------------------
-- T2: the outsider cannot call award_match_xp.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"30303030-3030-3030-3030-303030303030","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        perform public.award_match_xp('50505050-5050-5050-5050-505050505050');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T2: outsider award_match_xp succeeded';
    end if;
    raise notice 'PASS T2: outsider award_match_xp rejected (not_pair_member)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T3: the outsider cannot call the 4-argument claim_daily, and cannot
-- call award_milestone either.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"30303030-3030-3030-3030-303030303030","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    -- Derived amount, so the rejection proves not_pair_member
    -- (membership is checked before the XP derivation).
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today,
            pg_temp.duoplay_test_derived_xp('challenge', v_today));
    exception when others then
        v_failed := true;
        if sqlerrm not like '%not_pair_member%' then
            raise exception 'FAIL T3: outsider claim_daily(4-arg) rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T3: outsider claim_daily(4-arg) succeeded';
    end if;

    v_failed := false;
    begin
        perform public.award_milestone('40404040-4040-4040-4040-404040404040', 7);
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T3: outsider award_milestone succeeded';
    end if;
    raise notice 'PASS T3: outsider claim_daily(4-arg) and award_milestone rejected';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T4: the outsider cannot READ the pair's xp_transactions.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"30303030-3030-3030-3030-303030303030","role":"authenticated"}', true);
do $$
declare
    v_n int;
begin
    select count(*) into v_n from public.xp_transactions where pair_id = '40404040-4040-4040-4040-404040404040';
    if v_n <> 0 then raise exception 'FAIL T4: outsider can read xp_transactions (% rows)', v_n; end if;
    raise notice 'PASS T4: outsider reads 0 rows from xp_transactions';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T5: a member cannot UPDATE profiles.xp / level directly (trigger).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        update public.profiles set xp = xp + 100 where id = '10101010-1010-1010-1010-101010101010';
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T5: direct xp update succeeded';
    end if;
    raise notice 'PASS T5: direct profiles.xp update blocked by the guard trigger';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T6: match XP — A wins M1 (+40), B loses (+10); A crosses L2 (90+40=130).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_gained int;
    v_total int;
    v_level int;
    v_xp int;
    v_lvl int;
begin
    select xp_gained, total_xp, level into v_gained, v_total, v_level
    from public.award_match_xp('50505050-5050-5050-5050-505050505050');
    if v_gained <> 40 or v_total <> 130 or v_level <> 2 then
        raise exception 'FAIL T6: A award returned gained=%, total=%, level=% (expected 40, 130, 2)', v_gained, v_total, v_level;
    end if;
    select xp, level into v_xp, v_lvl from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> 130 or v_lvl <> 2 then
        raise exception 'FAIL T6: A profile xp=%, level=% (expected 130, 2)', v_xp, v_lvl;
    end if;
    select xp, level into v_xp, v_lvl from public.profiles where id = '20202020-2020-2020-2020-202020202020';
    if v_xp <> 10 or v_lvl <> 1 then
        raise exception 'FAIL T6: B profile xp=%, level=% (expected 10, 1)', v_xp, v_lvl;
    end if;
    select count(*) into v_xp from public.xp_transactions
    where match_id = '50505050-5050-5050-5050-505050505050';
    if v_xp <> 2 then
        raise exception 'FAIL T6: % xp rows for M1 (expected 2)', v_xp;
    end if;
    raise notice 'PASS T6: A +40 xp (130, L2), B +10 xp (10, L1), 2 ledger rows';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T7: idempotency — a second award_match_xp for M1 pays 0.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_gained int;
    v_total int;
    v_level int;
    v_xp int;
begin
    select xp_gained, total_xp, level into v_gained, v_total, v_level
    from public.award_match_xp('50505050-5050-5050-5050-505050505050');
    if v_gained <> 0 or v_total <> 130 or v_level <> 2 then
        raise exception 'FAIL T7: repeat award returned gained=%, total=%, level=% (expected 0, 130, 2)', v_gained, v_total, v_level;
    end if;
    select count(*) into v_xp from public.xp_transactions
    where match_id = '50505050-5050-5050-5050-505050505050';
    if v_xp <> 2 then
        raise exception 'FAIL T7: % xp rows for M1 after repeat (expected 2)', v_xp;
    end if;
    raise notice 'PASS T7: repeat award_match_xp pays 0, totals unchanged';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T8: draw M2 pays +20 to each (called by B this time).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"20202020-2020-2020-2020-202020202020","role":"authenticated"}', true);
do $$
declare
    v_gained int;
    v_total int;
    v_level int;
    v_xp int;
    v_lvl int;
begin
    select xp_gained, total_xp, level into v_gained, v_total, v_level
    from public.award_match_xp('60606060-6060-6060-6060-606060606060');
    if v_gained <> 20 or v_total <> 30 or v_level <> 1 then
        raise exception 'FAIL T8: B award returned gained=%, total=%, level=% (expected 20, 30, 1)', v_gained, v_total, v_level;
    end if;
    select xp, level into v_xp, v_lvl from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> 150 or v_lvl <> 2 then
        raise exception 'FAIL T8: A profile xp=%, level=% (expected 150, 2)', v_xp, v_lvl;
    end if;
    raise notice 'PASS T8: draw pays +20 each (A 150 L2, B 30 L1)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T9: bot win M3 pays only the caller (+20); the partner gets nothing.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_gained int;
    v_total int;
    v_level int;
    v_xp int;
begin
    select xp_gained, total_xp, level into v_gained, v_total, v_level
    from public.award_match_xp('70707070-7070-7070-7070-707070707070');
    if v_gained <> 20 or v_total <> 170 or v_level <> 2 then
        raise exception 'FAIL T9: A bot-win award returned gained=%, total=%, level=% (expected 20, 170, 2)', v_gained, v_total, v_level;
    end if;
    select count(*) into v_xp from public.xp_transactions
    where match_id = '70707070-7070-7070-7070-707070707070';
    if v_xp <> 1 then
        raise exception 'FAIL T9: % xp rows for bot match M3 (expected 1)', v_xp;
    end if;
    select xp into v_xp from public.profiles where id = '20202020-2020-2020-2020-202020202020';
    if v_xp <> 30 then
        raise exception 'FAIL T9: B xp=% after bot match (expected 30)', v_xp;
    end if;
    raise notice 'PASS T9: bot win pays +20 to the caller only (A 170 L2, B still 30)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T10: unfinished and missing matches are rejected.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        perform public.award_match_xp('80808080-8080-8080-8080-808080808080');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T10: award_match_xp succeeded on an active match';
    end if;

    v_failed := false;
    begin
        perform public.award_match_xp('90909090-9090-9090-9090-909090909090');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T10: award_match_xp succeeded on a missing match';
    end if;
    raise notice 'PASS T10: active and missing matches rejected';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T11: daily challenge via the 4-argument claim_daily at today's
-- derived XP amount: hearts +15 AND xp +derived atomically; A
-- crosses L3. A's xp is first re-staged 170 -> 200 (test data only,
-- as postgres) so the derived amount (50-150) always crosses the
-- 250 threshold, as the old fixed 120 did from 170.
-- ---------------------------------------------------------------------------
do $$
begin
    perform set_config('duoplay.internal_write', 'on', true);
    update public.profiles set xp = 200, level = 2
    where id = '10101010-1010-1010-1010-101010101010';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_hearts int;
    v_gained int;
    v_total int;
    v_level int;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_xp int;
    v_lvl int;
    v_bal int;
    v_derived int := pg_temp.duoplay_test_derived_xp('challenge', to_char(current_date, 'YYYY-MM-DD'));
    v_expected int;
begin
    v_expected := 200 + v_derived;
    select hearts_balance, xp_gained, total_xp, level into v_hearts, v_gained, v_total, v_level
    from public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today, v_derived);
    if v_hearts <> 515 or v_gained <> v_derived or v_total <> v_expected or v_level <> 3 then
        raise exception 'FAIL T11: claim returned hearts=%, gained=%, total=%, level=% (expected 515, %, %, 3)', v_hearts, v_gained, v_total, v_level, v_derived, v_expected;
    end if;
    select xp, level, hearts_balance into v_xp, v_lvl, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> v_expected or v_lvl <> 3 or v_bal <> 515 then
        raise exception 'FAIL T11: A profile xp=%, level=%, hearts=% (expected %, 3, 515)', v_xp, v_lvl, v_bal, v_expected;
    end if;
    raise notice 'PASS T11: challenge claim banks 15 hearts + % derived XP atomically (A %, L3)', v_derived, v_expected;
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T12: a second challenge claim the same day is already_claimed, and
-- banks neither hearts nor XP.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_xp int;
    v_bal int;
    v_expected int := 200 + pg_temp.duoplay_test_derived_xp('challenge', to_char(current_date, 'YYYY-MM-DD'));
begin
    -- Repeat at the correct derived amount, so the rejection is
    -- already_claimed, not invalid_xp.
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today,
            pg_temp.duoplay_test_derived_xp('challenge', v_today));
    exception when others then
        v_failed := true;
        if sqlerrm not like '%already_claimed%' then
            raise exception 'FAIL T12: repeat challenge claim rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T12: repeat challenge claim succeeded';
    end if;
    select xp, hearts_balance into v_xp, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> v_expected or v_bal <> 515 then
        raise exception 'FAIL T12: A xp=% hearts=% after repeat claim (expected %, 515)', v_xp, v_bal, v_expected;
    end if;
    raise notice 'PASS T12: repeat challenge claim rejected, nothing banked twice';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T13: wrong XP amounts (anything but the derived amount) and
-- invalid kinds are rejected with no state change.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_task1 text := 'task:daily-' || to_char(current_date, 'YYYY-MM-DD') || '-task-1';
    v_xp int;
    v_bal int;
    v_expected int := 200 + pg_temp.duoplay_test_derived_xp('challenge', to_char(current_date, 'YYYY-MM-DD'));
    v_wrong int;
begin
    -- A non-step amount can never be the derived amount. (The
    -- amount check runs before already_claimed, so reusing the
    -- claimed challenge still proves invalid_xp.)
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today, 55);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%invalid_xp%' then
            raise exception 'FAIL T13: challenge xp 55 rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then raise exception 'FAIL T13: challenge xp 55 accepted'; end if;

    -- An in-range, on-step amount that is not today's derived
    -- amount is rejected too — the ceiling can no longer be claimed
    -- at will.
    v_wrong := case when pg_temp.duoplay_test_derived_xp('challenge', v_today) >= 100
        then pg_temp.duoplay_test_derived_xp('challenge', v_today) - 10
        else pg_temp.duoplay_test_derived_xp('challenge', v_today) + 10 end;
    v_failed := false;
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today, v_wrong);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%invalid_xp%' then
            raise exception 'FAIL T13: challenge xp % rejected with the wrong error: %', v_wrong, sqlerrm;
        end if;
    end;
    if not v_failed then raise exception 'FAIL T13: challenge xp % (wrong derived amount) accepted', v_wrong; end if;

    -- Wrong amount on a fresh real task (so the rejection is about
    -- the amount, not already_claimed).
    v_wrong := case when pg_temp.duoplay_test_derived_xp(v_task1, v_today) >= 100
        then pg_temp.duoplay_test_derived_xp(v_task1, v_today) - 10
        else pg_temp.duoplay_test_derived_xp(v_task1, v_today) + 10 end;
    v_failed := false;
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', v_task1, v_today, v_wrong);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%invalid_xp%' then
            raise exception 'FAIL T13: task xp % rejected with the wrong error: %', v_wrong, sqlerrm;
        end if;
    end;
    if not v_failed then raise exception 'FAIL T13: task xp % (wrong derived amount) accepted', v_wrong; end if;

    -- Invented task ids and out-of-range task numbers are
    -- invalid_kind, however plausible the amount.
    v_failed := false;
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:task-9', v_today, 110);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%invalid_kind%' then
            raise exception 'FAIL T13: invented task kind rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then raise exception 'FAIL T13: invented kind task:task-9 accepted'; end if;

    v_failed := false;
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040',
            'task:daily-' || v_today || '-task-9', v_today, 50);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%invalid_kind%' then
            raise exception 'FAIL T13: task-9 kind rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then raise exception 'FAIL T13: out-of-range task-9 kind accepted'; end if;

    -- Unknown kind is rejected too.
    v_failed := false;
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'bogus', v_today, 100);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%invalid_kind%' then
            raise exception 'FAIL T13: bogus kind rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then raise exception 'FAIL T13: bogus kind accepted'; end if;

    select xp, hearts_balance into v_xp, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> v_expected or v_bal <> 515 then
        raise exception 'FAIL T13: A xp=% hearts=% after invalid claims (expected %, 515)', v_xp, v_bal, v_expected;
    end if;
    raise notice 'PASS T13: wrong XP amounts (invalid_xp) and invalid kinds rejected, nothing banked';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T14: daily task 1 via the 4-argument claim_daily at today's
-- derived XP amount: hearts +5 AND xp +derived atomically.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_hearts int;
    v_gained int;
    v_total int;
    v_level int;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_task1 text := 'task:daily-' || to_char(current_date, 'YYYY-MM-DD') || '-task-1';
    v_xp int;
    v_lvl int;
    v_bal int;
    v_derived int;
    v_expected int;
    v_expected_level int;
begin
    v_derived := pg_temp.duoplay_test_derived_xp(v_task1, v_today);
    v_expected := 200 + pg_temp.duoplay_test_derived_xp('challenge', v_today) + v_derived;
    v_expected_level := public.level_for_xp(v_expected);
    select hearts_balance, xp_gained, total_xp, level into v_hearts, v_gained, v_total, v_level
    from public.claim_daily('40404040-4040-4040-4040-404040404040', v_task1, v_today, v_derived);
    if v_hearts <> 520 or v_gained <> v_derived or v_total <> v_expected or v_level <> v_expected_level then
        raise exception 'FAIL T14: task claim returned hearts=%, gained=%, total=%, level=% (expected 520, %, %, %)', v_hearts, v_gained, v_total, v_level, v_derived, v_expected, v_expected_level;
    end if;
    select xp, level, hearts_balance into v_xp, v_lvl, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> v_expected or v_lvl <> v_expected_level or v_bal <> 520 then
        raise exception 'FAIL T14: A profile xp=%, level=%, hearts=% (expected %, %, 520)', v_xp, v_lvl, v_bal, v_expected, v_expected_level;
    end if;
    raise notice 'PASS T14: task 1 claim banks 5 hearts + % derived XP atomically (A %, L%)', v_derived, v_expected, v_expected_level;
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T15: milestone 7-day banks hearts +25 AND XP +50; a repeat the
-- same day is already_claimed (once per streak since Phase 8).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_bal int;
    v_xp int;
    v_lvl int;
    v_failed boolean := false;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_expected int;
    v_expected_level int;
begin
    v_expected := 250 + pg_temp.duoplay_test_derived_xp('challenge', v_today)
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-1', v_today);
    v_expected_level := public.level_for_xp(v_expected);
    v_bal := public.award_milestone('40404040-4040-4040-4040-404040404040', 7);
    if v_bal <> 545 then
        raise exception 'FAIL T15: milestone returned hearts=% (expected 545)', v_bal;
    end if;
    select xp, level, hearts_balance into v_xp, v_lvl, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> v_expected or v_lvl <> v_expected_level or v_bal <> 545 then
        raise exception 'FAIL T15: A profile xp=%, level=%, hearts=% (expected %, %, 545)', v_xp, v_lvl, v_bal, v_expected, v_expected_level;
    end if;

    begin
        perform public.award_milestone('40404040-4040-4040-4040-404040404040', 7);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%already_claimed%' then
            raise exception 'FAIL T15: repeat milestone rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T15: repeat milestone succeeded';
    end if;
    select xp, hearts_balance into v_xp, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> v_expected or v_bal <> 545 then
        raise exception 'FAIL T15: A xp=% hearts=% after repeat milestone (expected %, 545)', v_xp, v_bal, v_expected;
    end if;
    raise notice 'PASS T15: 7-day milestone banks 25 hearts + 50 XP (A %, L%); repeat rejected', v_expected, v_expected_level;
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T16: PHASE 8 REVOCATION — the Phase 3 3-argument claim_daily is
-- internal-only: B claiming the challenge the old way is permission
-- denied (authenticated EXECUTE revoked) and banks nothing, so B
-- stays at 200 hearts / 30 xp. Daily hearts can no longer be banked
-- while skipping the XP derivation; the 4-argument overload (T11,
-- T14, T17) is the only client entry point.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"20202020-2020-2020-2020-202020202020","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_bal int;
    v_xp int;
    v_lvl int;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%permission denied%' then
            raise exception 'FAIL T16: 3-arg claim_daily rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T16: 3-arg claim_daily as authenticated succeeded';
    end if;
    select xp, level, hearts_balance into v_xp, v_lvl, v_bal from public.profiles where id = '20202020-2020-2020-2020-202020202020';
    if v_xp <> 30 or v_lvl <> 1 or v_bal <> 200 then
        raise exception 'FAIL T16: B profile xp=%, level=%, hearts=% (expected 30, 1, 200)', v_xp, v_lvl, v_bal;
    end if;
    raise notice 'PASS T16: 3-arg claim_daily permission denied for authenticated (B unchanged, 200 hearts, xp 30)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T17: exact level boundary — A claims task 2 at today's derived
-- XP amount and lands on exactly 450 XP = level 4. A's profile xp
-- is first re-staged (test data only, as postgres) to 450 minus the
-- derived amount, so the boundary assertion holds on any date; the
-- earlier totals were already asserted in T11/T14/T15.
-- ---------------------------------------------------------------------------
do $$
declare
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_derived int;
begin
    v_derived := pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-2', v_today);
    perform set_config('duoplay.internal_write', 'on', true);
    update public.profiles set xp = 450 - v_derived, level = public.level_for_xp(450 - v_derived)
    where id = '10101010-1010-1010-1010-101010101010';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_hearts int;
    v_gained int;
    v_total int;
    v_level int;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_task2 text := 'task:daily-' || to_char(current_date, 'YYYY-MM-DD') || '-task-2';
    v_derived int;
    v_xp int;
    v_lvl int;
begin
    v_derived := pg_temp.duoplay_test_derived_xp(v_task2, v_today);
    select hearts_balance, xp_gained, total_xp, level into v_hearts, v_gained, v_total, v_level
    from public.claim_daily('40404040-4040-4040-4040-404040404040', v_task2, v_today, v_derived);
    if v_hearts <> 550 or v_gained <> v_derived or v_total <> 450 or v_level <> 4 then
        raise exception 'FAIL T17: task claim returned hearts=%, gained=%, total=%, level=% (expected 550, %, 450, 4)', v_hearts, v_gained, v_total, v_level, v_derived;
    end if;
    select xp, level into v_xp, v_lvl from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> 450 or v_lvl <> 4 then
        raise exception 'FAIL T17: A profile xp=%, level=% (expected 450, 4)', v_xp, v_lvl;
    end if;
    raise notice 'PASS T17: A lands on exactly 450 XP = level 4 (derived task 2 XP %)', v_derived;
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ==========================================================================
-- BONUS SUITE B1-B8 (Fix 3): claim_all_tasks_bonus
-- ==========================================================================
-- Merged from tests_phase6_bonus_fragment.sql (fragment deleted).
-- Runs after the T-suite teardown above, with its own setup; it
-- reuses the same test UUIDs sequentially (A/B/C/P), so the setup
-- below deletes every row those UUIDs could own, including any
-- xp_transactions / matches / streaks rows.
-- ---------------------------------------------------------------------------
-- SETUP (runs as postgres; one DO block = one transaction, so the
-- internal-write flag set inside it covers the balance updates).
-- ---------------------------------------------------------------------------
do $$
declare
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    -- Rerunnable: clear any previous run's rows first.
    delete from public.xp_transactions where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.hearts_transactions where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.matches where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.streaks where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.pairs where id = '40404040-4040-4040-4040-404040404040';
    delete from public.profiles where id in (
        '10101010-1010-1010-1010-101010101010',
        '20202020-2020-2020-2020-202020202020',
        '30303030-3030-3030-3030-303030303030'
    );

    insert into public.profiles (id, display_name, avatar_initials) values
        ('10101010-1010-1010-1010-101010101010', 'Bonus A', 'BA'),
        ('20202020-2020-2020-2020-202020202020', 'Bonus B', 'BB'),
        ('30303030-3030-3030-3030-303030303030', 'Bonus C', 'BC');

    insert into public.pairs (id, player_one_id, player_two_id, invite_code, created_at_epoch_ms)
    values ('40404040-4040-4040-4040-404040404040',
            '10101010-1010-1010-1010-101010101010',
            '20202020-2020-2020-2020-202020202020',
            'PH6BONUS', v_now);

    -- The profiles_guard trigger blocks balance/xp writes from direct
    -- statements, so the flag is set for this setup transaction only.
    -- A starts at xp 60. The task claims bank derived XP too
    -- (Phase 8), so B3 re-stages A back to xp 60 before the bonus
    -- claim, keeping the +50 bonus crossing the level-2 threshold
    -- (100 XP): 60 + 50 = 110 -> level 2.
    perform set_config('duoplay.internal_write', 'on', true);
    update public.profiles set hearts_balance = 100, xp = 60
    where id = '10101010-1010-1010-1010-101010101010';
    update public.profiles set hearts_balance = 100, xp = 0
    where id = '20202020-2020-2020-2020-202020202020';

    raise notice 'SETUP done: pair 40404040 (A hearts=100 xp=60, B hearts=100 xp=0, C=outsider)';
end $$;

-- ---------------------------------------------------------------------------
-- B1: with 0 of 3 tasks claimed, the bonus is refused and pays nothing.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    begin
        perform public.claim_all_tasks_bonus('40404040-4040-4040-4040-404040404040', v_today);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL B1: bonus paid with 0 of 3 tasks claimed';
    end if;
    if v_err not like '%claim_all_tasks_bonus: not_all_tasks_claimed%' then
        raise exception 'FAIL B1: wrong error, expected not_all_tasks_claimed, got %', v_err;
    end if;
    raise notice 'PASS B1: bonus refused with 0/3 tasks (not_all_tasks_claimed)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_a int;
    v_xp int;
begin
    select hearts_balance, xp into v_a, v_xp from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_a <> 100 or v_xp <> 60 then
        raise exception 'FAIL B1: expected A hearts=100 xp=60 after refused bonus, got hearts=% xp=%', v_a, v_xp;
    end if;
    raise notice 'PASS B1b: A unchanged (hearts=100, xp=60) after refused bonus';
end $$;

-- ---------------------------------------------------------------------------
-- B2: with 2 of 3 tasks claimed, the bonus is still refused.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    perform public.claim_daily('40404040-4040-4040-4040-404040404040',
        'task:daily-' || v_today || '-task-1', v_today,
        pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-1', v_today));
    perform public.claim_daily('40404040-4040-4040-4040-404040404040',
        'task:daily-' || v_today || '-task-2', v_today,
        pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-2', v_today));

    begin
        perform public.claim_all_tasks_bonus('40404040-4040-4040-4040-404040404040', v_today);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL B2: bonus paid with 2 of 3 tasks claimed';
    end if;
    if v_err not like '%claim_all_tasks_bonus: not_all_tasks_claimed%' then
        raise exception 'FAIL B2: wrong error, expected not_all_tasks_claimed, got %', v_err;
    end if;
    raise notice 'PASS B2: bonus refused with 2/3 tasks (not_all_tasks_claimed)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_a int;
    v_xp int;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_expected_xp int;
begin
    v_expected_xp := 60
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-1', v_today)
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-2', v_today);
    select hearts_balance, xp into v_a, v_xp from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_a <> 110 then
        raise exception 'FAIL B2: expected A hearts=110 (100 + 2 tasks x 5), got %', v_a;
    end if;
    if v_xp <> v_expected_xp then
        raise exception 'FAIL B2: expected A xp=% (60 + derived task 1/2 XP), got %', v_expected_xp, v_xp;
    end if;
    raise notice 'PASS B2b: A=110 xp=% after the two task claims, bonus paid nothing', v_expected_xp;
end $$;

-- ---------------------------------------------------------------------------
-- B3: with 3 of 3 tasks claimed, the bonus pays exactly +30 Hearts
-- and +50 XP, returns the new totals, and recomputes the level
-- (xp 60 + 50 = 110 crosses the level-2 threshold of 100). The
-- task claims bank derived XP (Phase 8), so after the third task
-- claim A's xp is re-staged to 60 / level 1 (test data only, as
-- postgres) to keep the bonus itself proving the crossing.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    perform public.claim_daily('40404040-4040-4040-4040-404040404040',
        'task:daily-' || v_today || '-task-3', v_today,
        pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-3', v_today));
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
begin
    perform set_config('duoplay.internal_write', 'on', true);
    update public.profiles set xp = 60, level = 1
    where id = '10101010-1010-1010-1010-101010101010';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_h int;
    v_x int;
    v_n int;
begin
    select hearts_balance, xp into v_h, v_x
    from public.claim_all_tasks_bonus('40404040-4040-4040-4040-404040404040', v_today);
    if v_h <> 145 or v_x <> 110 then
        raise exception 'FAIL B3: bonus returned hearts=% xp=% (expected 145 / 110)', v_h, v_x;
    end if;

    select count(*) into v_n from public.hearts_transactions
    where profile_id = '10101010-1010-1010-1010-101010101010'
      and pair_id = '40404040-4040-4040-4040-404040404040'
      and reason = 'daily_all_tasks_bonus:' || v_today
      and amount = 30;
    if v_n <> 1 then
        raise exception 'FAIL B3: expected exactly 1 bonus ledger row (+30), found %', v_n;
    end if;
    raise notice 'PASS B3: bonus paid +30 Hearts / +50 XP, returned hearts=145 xp=110, ledger row present';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_a int;
    v_xp int;
    v_level int;
begin
    select hearts_balance, xp, level into v_a, v_xp, v_level
    from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_a <> 145 or v_xp <> 110 or v_level <> 2 then
        raise exception 'FAIL B3: expected A hearts=145 xp=110 level=2, got hearts=% xp=% level=%', v_a, v_xp, v_level;
    end if;
    raise notice 'PASS B3b: A hearts=145, xp=110, level=2 after the bonus';
end $$;

-- ---------------------------------------------------------------------------
-- B4: a second bonus claim for the same day pays 0 (already_claimed).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    begin
        perform public.claim_all_tasks_bonus('40404040-4040-4040-4040-404040404040', v_today);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL B4: second bonus claim for the same day succeeded';
    end if;
    if v_err not like '%claim_all_tasks_bonus: already_claimed%' then
        raise exception 'FAIL B4: wrong error, expected already_claimed, got %', v_err;
    end if;
    raise notice 'PASS B4: second bonus claim refused (already_claimed)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_a int;
    v_xp int;
    v_n int;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    select hearts_balance, xp into v_a, v_xp from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_a <> 145 or v_xp <> 110 then
        raise exception 'FAIL B4: expected A hearts=145 xp=110 after repeat claim, got hearts=% xp=%', v_a, v_xp;
    end if;
    select count(*) into v_n from public.hearts_transactions
    where pair_id = '40404040-4040-4040-4040-404040404040'
      and reason = 'daily_all_tasks_bonus:' || v_today;
    if v_n <> 1 then
        raise exception 'FAIL B4: expected exactly 1 bonus ledger row for today, found %', v_n;
    end if;
    raise notice 'PASS B4b: A unchanged (145/110) and still exactly 1 bonus row for today';
end $$;

-- ---------------------------------------------------------------------------
-- B5: once per day per pair — the partner, with their own 3 of 3
-- tasks claimed, is still refused because the pair already got the
-- bonus today.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"20202020-2020-2020-2020-202020202020","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    perform public.claim_daily('40404040-4040-4040-4040-404040404040',
        'task:daily-' || v_today || '-task-1', v_today,
        pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-1', v_today));
    perform public.claim_daily('40404040-4040-4040-4040-404040404040',
        'task:daily-' || v_today || '-task-2', v_today,
        pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-2', v_today));
    perform public.claim_daily('40404040-4040-4040-4040-404040404040',
        'task:daily-' || v_today || '-task-3', v_today,
        pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-3', v_today));

    begin
        perform public.claim_all_tasks_bonus('40404040-4040-4040-4040-404040404040', v_today);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL B5: partner claimed the bonus after the pair was already paid';
    end if;
    if v_err not like '%claim_all_tasks_bonus: already_claimed%' then
        raise exception 'FAIL B5: wrong error, expected already_claimed, got %', v_err;
    end if;
    raise notice 'PASS B5: partner refused (already_claimed) — bonus is once per day per pair';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_b int;
    v_xp int;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_expected_xp int;
begin
    -- B's xp is exactly the three derived task amounts: the task
    -- claims paid, the +50 bonus XP did not.
    v_expected_xp := pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-1', v_today)
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-2', v_today)
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-3', v_today);
    select hearts_balance, xp into v_b, v_xp from public.profiles where id = '20202020-2020-2020-2020-202020202020';
    if v_b <> 115 or v_xp <> v_expected_xp then
        raise exception 'FAIL B5: expected B hearts=115 (100 + 3 tasks x 5) xp=% (derived tasks only), got hearts=% xp=%', v_expected_xp, v_b, v_xp;
    end if;
    raise notice 'PASS B5b: B=115 xp=% — only the three task claims paid, no bonus', v_expected_xp;
end $$;

-- ---------------------------------------------------------------------------
-- B6: an outsider (not a member of the pair) cannot call the function.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"30303030-3030-3030-3030-303030303030","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    begin
        perform public.claim_all_tasks_bonus('40404040-4040-4040-4040-404040404040', v_today);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL B6: outsider called the bonus function';
    end if;
    if v_err not like '%claim_all_tasks_bonus: not_pair_member%' then
        raise exception 'FAIL B6: wrong error, expected not_pair_member, got %', v_err;
    end if;
    raise notice 'PASS B6: outsider refused (not_pair_member)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_c int;
    v_xp int;
begin
    select hearts_balance, xp into v_c, v_xp from public.profiles where id = '30303030-3030-3030-3030-303030303030';
    if v_c <> 0 or v_xp <> 0 then
        raise exception 'FAIL B6: expected C hearts=0 xp=0, got hearts=% xp=%', v_c, v_xp;
    end if;
    raise notice 'PASS B6b: C unchanged (0/0)';
end $$;

-- ---------------------------------------------------------------------------
-- B7: the bonus is once per DAY, not once ever — yesterday's date
-- (3 tasks claimed yesterday) pays again, and its repeat is refused.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
    v_yesterday text := to_char(current_date - 1, 'YYYY-MM-DD');
    v_h int;
    v_x int;
    v_expected_xp int;
begin
    perform public.claim_daily('40404040-4040-4040-4040-404040404040',
        'task:daily-' || v_yesterday || '-task-1', v_yesterday,
        pg_temp.duoplay_test_derived_xp('task:daily-' || v_yesterday || '-task-1', v_yesterday));
    perform public.claim_daily('40404040-4040-4040-4040-404040404040',
        'task:daily-' || v_yesterday || '-task-2', v_yesterday,
        pg_temp.duoplay_test_derived_xp('task:daily-' || v_yesterday || '-task-2', v_yesterday));
    perform public.claim_daily('40404040-4040-4040-4040-404040404040',
        'task:daily-' || v_yesterday || '-task-3', v_yesterday,
        pg_temp.duoplay_test_derived_xp('task:daily-' || v_yesterday || '-task-3', v_yesterday));

    select hearts_balance, xp into v_h, v_x
    from public.claim_all_tasks_bonus('40404040-4040-4040-4040-404040404040', v_yesterday);
    -- A was 145 hearts / 110 xp; +15 hearts and the derived XP for
    -- the three yesterday tasks, +30/+50 bonus.
    v_expected_xp := 160
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_yesterday || '-task-1', v_yesterday)
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_yesterday || '-task-2', v_yesterday)
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_yesterday || '-task-3', v_yesterday);
    if v_h <> 190 or v_x <> v_expected_xp then
        raise exception 'FAIL B7: yesterday bonus returned hearts=% xp=% (expected 190 / %)', v_h, v_x, v_expected_xp;
    end if;

    begin
        perform public.claim_all_tasks_bonus('40404040-4040-4040-4040-404040404040', v_yesterday);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL B7: second bonus claim for yesterday succeeded';
    end if;
    if v_err not like '%claim_all_tasks_bonus: already_claimed%' then
        raise exception 'FAIL B7: wrong error, expected already_claimed, got %', v_err;
    end if;
    raise notice 'PASS B7: yesterday''s bonus paid (+30/+50) and its repeat refused (already_claimed)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_a int;
    v_xp int;
    v_level int;
    v_yesterday text := to_char(current_date - 1, 'YYYY-MM-DD');
    v_expected_xp int;
    v_expected_level int;
begin
    v_expected_xp := 160
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_yesterday || '-task-1', v_yesterday)
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_yesterday || '-task-2', v_yesterday)
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_yesterday || '-task-3', v_yesterday);
    v_expected_level := public.level_for_xp(v_expected_xp);
    select hearts_balance, xp, level into v_a, v_xp, v_level
    from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_a <> 190 or v_xp <> v_expected_xp or v_level <> v_expected_level then
        raise exception 'FAIL B7: expected A hearts=190 xp=% level=%, got hearts=% xp=% level=%', v_expected_xp, v_expected_level, v_a, v_xp, v_level;
    end if;
    raise notice 'PASS B7b: A hearts=190, xp=%, level=% after yesterday''s bonus', v_expected_xp, v_expected_level;
end $$;

-- ---------------------------------------------------------------------------
-- B8: invalid dates are rejected (future date, malformed date).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"10101010-1010-1010-1010-101010101010","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
    v_tomorrow text := to_char(current_date + 1, 'YYYY-MM-DD');
begin
    begin
        perform public.claim_all_tasks_bonus('40404040-4040-4040-4040-404040404040', v_tomorrow);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL B8: bonus paid for a future date';
    end if;
    if v_err not like '%claim_all_tasks_bonus: invalid_date%' then
        raise exception 'FAIL B8: wrong error for future date, expected invalid_date, got %', v_err;
    end if;

    v_failed := false;
    v_err := '';
    begin
        perform public.claim_all_tasks_bonus('40404040-4040-4040-4040-404040404040', '12/12/2026');
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL B8: bonus paid for a malformed date';
    end if;
    if v_err not like '%claim_all_tasks_bonus: invalid_date%' then
        raise exception 'FAIL B8: wrong error for malformed date, expected invalid_date, got %', v_err;
    end if;
    raise notice 'PASS B8: future and malformed dates rejected (invalid_date)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- TEARDOWN (optional — removes all test data; safe to run on its own).
-- ---------------------------------------------------------------------------
do $$
begin
    delete from public.xp_transactions where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.hearts_transactions where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.matches where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.streaks where pair_id = '40404040-4040-4040-4040-404040404040';
    delete from public.pairs where id = '40404040-4040-4040-4040-404040404040';
    delete from public.profiles where id in (
        '10101010-1010-1010-1010-101010101010',
        '20202020-2020-2020-2020-202020202020',
        '30303030-3030-3030-3030-303030303030'
    );
    raise notice 'TEARDOWN done: all Phase 6 test data removed';
end $$;
