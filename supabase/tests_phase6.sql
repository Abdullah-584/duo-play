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
-- Do NOT run it before step 6: the Phase 6 functions, the
-- xp_transactions table and the level curve are what these tests
-- exercise. It also re-checks that the Phase 3 3-argument claim_daily
-- still behaves identically (T16) after the 4-argument overload was
-- added — if any Phase 3 daily assertion regressed, this file fails.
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
-- Expected XP (starting A xp=90 level 1, B xp=0 level 1; hearts A=500, B=200):
--   T6  match award M1: A wins (+40) -> A 130 L2; B loses (+10) -> B 10 L1
--   T7  repeat M1 pays 0 -> A 130 L2, B 10 L1
--   T8  draw M2: +20 each -> A 150 L2, B 30 L1
--   T9  bot win M3: A +20 -> A 170 L2; B unchanged (30 L1)
--   T11 daily challenge (xp 120): A hearts 515, xp 290 L3
--   T14 daily task task-1 (xp 50): A hearts 520, xp 340 L3
--   T15 milestone 7-day: A hearts 545, xp 390 L3
--   T16 3-arg claim_daily (B, challenge): B hearts 215, xp unchanged (30 L1)
--   T17 daily task task-2 (xp 60): A hearts 550, xp 450 L4 (exact boundary)
--
-- Bonus suite B1-B8 (Fix 3, merged from
-- tests_phase6_bonus_fragment.sql; same test UUIDs as the T suite
-- above, reused sequentially — the T teardown runs first, so the B
-- setup starts clean):
--   B2  A claims 2 tasks (+5 each)                 -> A 110
--   B3  A claims 3rd task (+5) + bonus (+30/+50)   -> A 145, xp 110, level 2
--   B5  B claims 3 tasks (+5 each)                 -> B 115 (bonus refused: pair already paid)
--   B7  A claims 3 tasks for yesterday (+5 each)
--       + yesterday's bonus (+30/+50)              -> A 190, xp 160, level 2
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
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today, 100);
    exception when others then
        v_failed := true;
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
-- T11: daily challenge via the 4-argument claim_daily (xp 120):
-- hearts +15 AND xp +120 atomically; A crosses L3 (170+120=290).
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
    v_xp int;
    v_lvl int;
    v_bal int;
begin
    select hearts_balance, xp_gained, total_xp, level into v_hearts, v_gained, v_total, v_level
    from public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today, 120);
    if v_hearts <> 515 or v_gained <> 120 or v_total <> 290 or v_level <> 3 then
        raise exception 'FAIL T11: claim returned hearts=%, gained=%, total=%, level=% (expected 515, 120, 290, 3)', v_hearts, v_gained, v_total, v_level;
    end if;
    select xp, level, hearts_balance into v_xp, v_lvl, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> 290 or v_lvl <> 3 or v_bal <> 515 then
        raise exception 'FAIL T11: A profile xp=%, level=%, hearts=% (expected 290, 3, 515)', v_xp, v_lvl, v_bal;
    end if;
    raise notice 'PASS T11: challenge claim banks 15 hearts + 120 XP atomically (A 290, L3)';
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
begin
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today, 120);
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T12: repeat challenge claim succeeded';
    end if;
    select xp, hearts_balance into v_xp, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> 290 or v_bal <> 515 then
        raise exception 'FAIL T12: A xp=% hearts=% after repeat claim (expected 290, 515)', v_xp, v_bal;
    end if;
    raise notice 'PASS T12: repeat challenge claim rejected, nothing banked twice';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T13: invalid XP amounts are rejected with no state change.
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
begin
    -- Challenge XP must be 50-150 in steps of 10.
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today, 55);
    exception when others then v_failed := true; end;
    if not v_failed then raise exception 'FAIL T13: challenge xp 55 accepted'; end if;

    v_failed := false;
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today, 160);
    exception when others then v_failed := true; end;
    if not v_failed then raise exception 'FAIL T13: challenge xp 160 accepted'; end if;

    -- Task XP must be 50-100 in steps of 10 (use a fresh task id so
    -- the rejection is about the amount, not already_claimed).
    v_failed := false;
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:task-9', v_today, 110);
    exception when others then v_failed := true; end;
    if not v_failed then raise exception 'FAIL T13: task xp 110 accepted'; end if;

    v_failed := false;
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:task-9', v_today, 45);
    exception when others then v_failed := true; end;
    if not v_failed then raise exception 'FAIL T13: task xp 45 accepted'; end if;

    -- Unknown kind is rejected too.
    v_failed := false;
    begin
        perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'bogus', v_today, 100);
    exception when others then v_failed := true; end;
    if not v_failed then raise exception 'FAIL T13: bogus kind accepted'; end if;

    select xp, hearts_balance into v_xp, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> 290 or v_bal <> 515 then
        raise exception 'FAIL T13: A xp=% hearts=% after invalid claims (expected 290, 515)', v_xp, v_bal;
    end if;
    raise notice 'PASS T13: invalid XP amounts and kinds rejected, nothing banked';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T14: daily task via the 4-argument claim_daily (xp 50):
-- hearts +5 AND xp +50; A 340, still L3.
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
    v_xp int;
    v_lvl int;
    v_bal int;
begin
    select hearts_balance, xp_gained, total_xp, level into v_hearts, v_gained, v_total, v_level
    from public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:task-1', v_today, 50);
    if v_hearts <> 520 or v_gained <> 50 or v_total <> 340 or v_level <> 3 then
        raise exception 'FAIL T14: task claim returned hearts=%, gained=%, total=%, level=% (expected 520, 50, 340, 3)', v_hearts, v_gained, v_total, v_level;
    end if;
    select xp, level, hearts_balance into v_xp, v_lvl, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> 340 or v_lvl <> 3 or v_bal <> 520 then
        raise exception 'FAIL T14: A profile xp=%, level=%, hearts=% (expected 340, 3, 520)', v_xp, v_lvl, v_bal;
    end if;
    raise notice 'PASS T14: task claim banks 5 hearts + 50 XP atomically (A 340, L3)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T15: milestone 7-day banks hearts +25 AND XP +50 (A 390, L3);
-- a repeat the same day is already_claimed.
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
begin
    v_bal := public.award_milestone('40404040-4040-4040-4040-404040404040', 7);
    if v_bal <> 545 then
        raise exception 'FAIL T15: milestone returned hearts=% (expected 545)', v_bal;
    end if;
    select xp, level, hearts_balance into v_xp, v_lvl, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> 390 or v_lvl <> 3 or v_bal <> 545 then
        raise exception 'FAIL T15: A profile xp=%, level=%, hearts=% (expected 390, 3, 545)', v_xp, v_lvl, v_bal;
    end if;

    begin
        perform public.award_milestone('40404040-4040-4040-4040-404040404040', 7);
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T15: repeat milestone succeeded';
    end if;
    select xp, hearts_balance into v_xp, v_bal from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> 390 or v_bal <> 545 then
        raise exception 'FAIL T15: A xp=% hearts=% after repeat milestone (expected 390, 545)', v_xp, v_bal;
    end if;
    raise notice 'PASS T15: 7-day milestone banks 25 hearts + 50 XP (A 390, L3); repeat rejected';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T16: REGRESSION — the Phase 3 3-argument claim_daily is unchanged:
-- B claims the challenge the old way and gets 15 hearts, no XP.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"20202020-2020-2020-2020-202020202020","role":"authenticated"}', true);
do $$
declare
    v_bal int;
    v_xp int;
    v_lvl int;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    v_bal := public.claim_daily('40404040-4040-4040-4040-404040404040', 'challenge', v_today);
    if v_bal <> 215 then
        raise exception 'FAIL T16: 3-arg claim returned hearts=% (expected 215)', v_bal;
    end if;
    select xp, level, hearts_balance into v_xp, v_lvl, v_bal from public.profiles where id = '20202020-2020-2020-2020-202020202020';
    if v_xp <> 30 or v_lvl <> 1 or v_bal <> 215 then
        raise exception 'FAIL T16: B profile xp=%, level=%, hearts=% (expected 30, 1, 215)', v_xp, v_lvl, v_bal;
    end if;
    raise notice 'PASS T16: 3-arg claim_daily unchanged (B +15 hearts, xp still 30)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T17: exact level boundary — A claims task-2 with xp 60 and lands on
-- exactly 450 XP = level 4.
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
    v_xp int;
    v_lvl int;
begin
    select hearts_balance, xp_gained, total_xp, level into v_hearts, v_gained, v_total, v_level
    from public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:task-2', v_today, 60);
    if v_hearts <> 550 or v_gained <> 60 or v_total <> 450 or v_level <> 4 then
        raise exception 'FAIL T17: task claim returned hearts=%, gained=%, total=%, level=% (expected 550, 60, 450, 4)', v_hearts, v_gained, v_total, v_level;
    end if;
    select xp, level into v_xp, v_lvl from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_xp <> 450 or v_lvl <> 4 then
        raise exception 'FAIL T17: A profile xp=%, level=% (expected 450, 4)', v_xp, v_lvl;
    end if;
    raise notice 'PASS T17: A lands on exactly 450 XP = level 4';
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
    -- A starts at xp 60 so the +50 bonus crosses the level-2
    -- threshold (100 XP): 60 + 50 = 110 -> level 2.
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
    perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:bonus-alpha', v_today);
    perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:bonus-beta', v_today);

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
begin
    select hearts_balance into v_a from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_a <> 110 then
        raise exception 'FAIL B2: expected A hearts=110 (100 + 2 tasks x 5), got %', v_a;
    end if;
    raise notice 'PASS B2b: A=110 after the two task claims, bonus paid nothing';
end $$;

-- ---------------------------------------------------------------------------
-- B3: with 3 of 3 tasks claimed, the bonus pays exactly +30 Hearts
-- and +50 XP, returns the new totals, and recomputes the level
-- (xp 60 + 50 = 110 crosses the level-2 threshold of 100).
-- ---------------------------------------------------------------------------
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
    perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:bonus-gamma', v_today);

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
    perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:bonus-alpha', v_today);
    perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:bonus-beta', v_today);
    perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:bonus-gamma', v_today);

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
begin
    select hearts_balance, xp into v_b, v_xp from public.profiles where id = '20202020-2020-2020-2020-202020202020';
    if v_b <> 115 or v_xp <> 0 then
        raise exception 'FAIL B5: expected B hearts=115 (100 + 3 tasks x 5) xp=0, got hearts=% xp=%', v_b, v_xp;
    end if;
    raise notice 'PASS B5b: B=115 xp=0 — only the three task claims paid, no bonus';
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
begin
    perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:y-alpha', v_yesterday);
    perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:y-beta', v_yesterday);
    perform public.claim_daily('40404040-4040-4040-4040-404040404040', 'task:y-gamma', v_yesterday);

    select hearts_balance, xp into v_h, v_x
    from public.claim_all_tasks_bonus('40404040-4040-4040-4040-404040404040', v_yesterday);
    -- A was 145/110; +15 for the three yesterday tasks, +30/+50 bonus.
    if v_h <> 190 or v_x <> 160 then
        raise exception 'FAIL B7: yesterday bonus returned hearts=% xp=% (expected 190 / 160)', v_h, v_x;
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
begin
    select hearts_balance, xp, level into v_a, v_xp, v_level
    from public.profiles where id = '10101010-1010-1010-1010-101010101010';
    if v_a <> 190 or v_xp <> 160 or v_level <> 2 then
        raise exception 'FAIL B7: expected A hearts=190 xp=160 level=2, got hearts=% xp=% level=%', v_a, v_xp, v_level;
    end if;
    raise notice 'PASS B7b: A hearts=190, xp=160, level=2 after yesterday''s bonus';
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
