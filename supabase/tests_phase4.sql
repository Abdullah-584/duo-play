-- DuoPlay — Phase 4 SQL tests (supabase/tests_phase4.sql)
-- =====================================================================
-- Run this in the Supabase Dashboard (SQL Editor -> New query -> paste
-- -> Run) on the LIVE 'duoplay' project AFTER applying, in order:
--   1. supabase/schema.sql (or migration_hearts.sql for older projects)
--   2. supabase/migration_phase2.sql
--   3. supabase/migration_phase3.sql
--   4. supabase/migration_phase4.sql
-- Do NOT run it before step 4: the Phase 4 functions and columns are
-- what these tests exercise.
--
-- How it works: same harness as tests_phase3.sql — the script creates
-- its OWN test data (users A and B who are paired, C who is an
-- outsider), then switches between them with SET ROLE +
-- request.jwt.claims, so auth.uid() and the RLS policies see the test
-- user. Each test prints "PASS T..: ..." as a NOTICE; the first
-- failure raises an exception naming the test and stops the run, so
-- a clean run ends with no error. The script is safe to run again:
-- the setup deletes any previous run's rows first, and the teardown
-- removes the test data.
--
-- Dates are relative to current_date (the server UTC date), so the
-- script works whenever it is run. Days are simulated by updating
-- the stored last_played_date directly (as postgres) between calls.
--
-- Expected balances (starting A=500, B=200, C=0):
--   T5 milestone 7 pays A 25            -> A 525
--   T6 restore #1 costs A 50            -> A 475
--
-- NOTE: it never touches real user data: every row it creates or
-- deletes carries one of the test UUIDs below.

-- Fixed test identities.
--   A = 11111111-1111-1111-1111-111111111111  (pair member, player one)
--   B = 22222222-2222-2222-2222-222222222222  (pair member, player two)
--   C = 33333333-3333-3333-3333-333333333333  (outsider, not in the pair)
--   P = 12121212-1212-1212-1212-121212121212  (the pair A+B)

-- ---------------------------------------------------------------------------
-- SETUP (runs as postgres; one DO block = one transaction, so the
-- internal-write flag set inside it covers the balance updates).
-- ---------------------------------------------------------------------------
do $$
declare
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    -- Rerunnable: clear any previous run's rows first.
    delete from public.hearts_transactions where pair_id = '12121212-1212-1212-1212-121212121212';
    delete from public.streak_restores where pair_id = '12121212-1212-1212-1212-121212121212';
    delete from public.messages where pair_id = '12121212-1212-1212-1212-121212121212';
    delete from public.matches where pair_id = '12121212-1212-1212-1212-121212121212';
    delete from public.streaks where pair_id = '12121212-1212-1212-1212-121212121212';
    delete from public.pairs where id = '12121212-1212-1212-1212-121212121212';
    delete from public.profiles where id in (
        '11111111-1111-1111-1111-111111111111',
        '22222222-2222-2222-2222-222222222222',
        '33333333-3333-3333-3333-333333333333'
    );

    insert into public.profiles (id, display_name, avatar_initials) values
        ('11111111-1111-1111-1111-111111111111', 'Test A', 'TA'),
        ('22222222-2222-2222-2222-222222222222', 'Test B', 'TB'),
        ('33333333-3333-3333-3333-333333333333', 'Test C', 'TC');

    insert into public.pairs (id, player_one_id, player_two_id, invite_code, created_at_epoch_ms)
    values ('12121212-1212-1212-1212-121212121212',
            '11111111-1111-1111-1111-111111111111',
            '22222222-2222-2222-2222-222222222222',
            'PH4TEST', v_now);

    -- A finished match + a message, so the archive test can prove
    -- history stays readable after unpair.
    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values ('13131313-1313-1313-1313-131313131313', '12121212-1212-1212-1212-121212121212',
            'tic_tac_toe', '11111111-1111-1111-1111-111111111111', 3, 1, v_now, 'ONLINE', 'finished');
    insert into public.messages (id, pair_id, sender_id, text, sent_at_epoch_ms)
    values ('14141414-1414-1414-1414-141414141414', '12121212-1212-1212-1212-121212121212',
            '11111111-1111-1111-1111-111111111111', 'Hello from A', v_now);

    -- The profiles_guard trigger blocks balance writes from direct
    -- statements, so the flag is set for this setup transaction only.
    perform set_config('duoplay.internal_write', 'on', true);
    update public.profiles set hearts_balance = 500 where id = '11111111-1111-1111-1111-111111111111';
    update public.profiles set hearts_balance = 200 where id = '22222222-2222-2222-2222-222222222222';

    raise notice 'SETUP done: pair 12121212 (A=500, B=200, C=outsider)';
end $$;

-- ---------------------------------------------------------------------------
-- T1: record_streak_day starts a streak at 1 and is idempotent per day.
-- ---------------------------------------------------------------------------
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    r record;
begin
    select * into r from public.record_streak_day('12121212-1212-1212-1212-121212121212');
    if r.current_days <> 1 or r.longest_days <> 1 or r.last_streak_days <> 1 then
        raise exception 'FAIL T1: first record expected (1,1,1), got (%,%,%)', r.current_days, r.longest_days, r.last_streak_days;
    end if;
    if r.last_played_date is distinct from to_char(current_date, 'YYYY-MM-DD') then
        raise exception 'FAIL T1: last_played_date is not today (%)', r.last_played_date;
    end if;
    -- Same day again: no change (no double count).
    select * into r from public.record_streak_day('12121212-1212-1212-1212-121212121212');
    if r.current_days <> 1 then
        raise exception 'FAIL T1: second record same day changed current_days to %', r.current_days;
    end if;
    raise notice 'PASS T1: record_streak_day starts at 1 and is idempotent per day';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T2: the outsider cannot record a streak day for the pair.
-- ---------------------------------------------------------------------------
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"33333333-3333-3333-3333-333333333333","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        perform public.record_streak_day('12121212-1212-1212-1212-121212121212');
    exception when others then
        v_failed := true;
        if sqlerrm not like '%not_pair_member%' then
            raise exception 'FAIL T2: outsider rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T2: outsider recorded a streak day';
    end if;
    raise notice 'PASS T2: outsider record_streak_day rejected (not_pair_member)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T3: next day continues the streak (+1); a gap restarts at 1 but
-- preserves the old length in last_streak_days.
-- ---------------------------------------------------------------------------
-- Simulate yesterday: last played was yesterday, streak was 1.
do $$
begin
    update public.streaks
    set last_played_date = to_char(current_date - 1, 'YYYY-MM-DD')
    where pair_id = '12121212-1212-1212-1212-121212121212';
end $$;
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    r record;
begin
    -- B records today (the day after): streak continues to 2.
    select * into r from public.record_streak_day('12121212-1212-1212-1212-121212121212');
    if r.current_days <> 2 or r.last_streak_days <> 2 then
        raise exception 'FAIL T3: next-day record expected (2,2), got (%,%)', r.current_days, r.last_streak_days;
    end if;
    raise notice 'PASS T3a: next-day record continues the streak to 2';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- Simulate a 3-day gap: last played 3 days ago, streak was 2.
do $$
begin
    update public.streaks
    set last_played_date = to_char(current_date - 3, 'YYYY-MM-DD'),
        current_days = 2,
        last_streak_days = 2
    where pair_id = '12121212-1212-1212-1212-121212121212';
end $$;
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    r record;
begin
    select * into r from public.record_streak_day('12121212-1212-1212-1212-121212121212');
    if r.current_days <> 1 then
        raise exception 'FAIL T3: gap record expected current_days 1, got %', r.current_days;
    end if;
    if r.last_streak_days <> 2 then
        raise exception 'FAIL T3: gap record expected last_streak_days 2 (preserved), got %', r.last_streak_days;
    end if;
    raise notice 'PASS T3b: gap restarts at 1 and preserves the old length (2) for restore';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T4: award_milestone is verified server-side — a 1-day streak cannot
-- claim the 7-day bonus, but a real 7-day streak can (once).
-- ---------------------------------------------------------------------------
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        perform public.award_milestone('12121212-1212-1212-1212-121212121212', 7);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%not_reached%' then
            raise exception 'FAIL T4: milestone rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T4: 1-day streak claimed the 7-day milestone';
    end if;
    raise notice 'PASS T4a: 1-day streak cannot claim the 7-day milestone (not_reached)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- Simulate a real 7-day streak played today, then claim twice.
do $$
begin
    update public.streaks
    set current_days = 7, longest_days = 7,
        last_played_date = to_char(current_date, 'YYYY-MM-DD'),
        last_streak_days = 7
    where pair_id = '12121212-1212-1212-1212-121212121212';
end $$;
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_bal int;
    v_failed boolean := false;
begin
    perform public.award_milestone('12121212-1212-1212-1212-121212121212', 7);
    select hearts_balance into v_bal from public.profiles where id = '11111111-1111-1111-1111-111111111111';
    if v_bal <> 525 then
        raise exception 'FAIL T4: milestone paid wrong balance, expected 525 got %', v_bal;
    end if;
    begin
        perform public.award_milestone('12121212-1212-1212-1212-121212121212', 7);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%already_claimed%' then
            raise exception 'FAIL T4: second claim rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T4: milestone paid twice in one day';
    end if;
    raise notice 'PASS T4b: 7-day streak claims +25 once (balance 525)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T5: restore_streak derives the previous length server-side and
-- enforces the exactly-one-day-missed rule.
-- ---------------------------------------------------------------------------
-- Set up a broken 5-day streak: last played 2 days ago (yesterday
-- was the one missed day), current still 5 in the row, last 5.
do $$
begin
    update public.streaks
    set current_days = 5, longest_days = 7,
        last_played_date = to_char(current_date - 2, 'YYYY-MM-DD'),
        last_streak_days = 5
    where pair_id = '12121212-1212-1212-1212-121212121212';
end $$;
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_bal int;
    r record;
    v_failed boolean := false;
begin
    -- The client reports a WRONG previous length (999): the server
    -- must ignore it and restore the stored 5, charging 50.
    perform public.restore_streak(
        '12121212-1212-1212-1212-121212121212',
        to_char(current_date - 1, 'YYYY-MM-DD'), 999, 50);
    select hearts_balance into v_bal from public.profiles where id = '11111111-1111-1111-1111-111111111111';
    if v_bal <> 475 then
        raise exception 'FAIL T5: restore charged wrong balance, expected 475 got %', v_bal;
    end if;
    select * into r from public.streaks where pair_id = '12121212-1212-1212-1212-121212121212';
    if r.current_days <> 5 then
        raise exception 'FAIL T5: restored streak expected current_days 5, got %', r.current_days;
    end if;
    if r.last_played_date is distinct from to_char(current_date - 1, 'YYYY-MM-DD') then
        raise exception 'FAIL T5: restored last_played_date is not the missed day (%)', r.last_played_date;
    end if;
    select previous_streak_days into r from public.streak_restores
    where pair_id = '12121212-1212-1212-1212-121212121212';
    if r.previous_streak_days <> 5 then
        raise exception 'FAIL T5: restore row recorded previous_streak_days %, expected 5', r.previous_streak_days;
    end if;
    -- Same missed day again: already restored.
    begin
        perform public.restore_streak(
            '12121212-1212-1212-1212-121212121212',
            to_char(current_date - 1, 'YYYY-MM-DD'), 5, 100);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%already_restored%' then
            raise exception 'FAIL T5: second restore rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T5: same missed day restored twice';
    end if;
    raise notice 'PASS T5: restore brings back the stored 5 (not the client-reported 999), charges 50, once only';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- Two days missed (last played 3 days ago): not eligible.
do $$
begin
    update public.streaks
    set current_days = 5, longest_days = 7,
        last_played_date = to_char(current_date - 3, 'YYYY-MM-DD'),
        last_streak_days = 5
    where pair_id = '12121212-1212-1212-1212-121212121212';
    delete from public.streak_restores where pair_id = '12121212-1212-1212-1212-121212121212';
end $$;
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        perform public.restore_streak(
            '12121212-1212-1212-1212-121212121212',
            to_char(current_date - 1, 'YYYY-MM-DD'), 5, 50);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%not_eligible%' then
            raise exception 'FAIL T5b: two-days-missed restore rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T5b: restore allowed after two missed days';
    end if;
    raise notice 'PASS T5b: two missed days cannot be restored (not_eligible)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T6: archive_pair archives instead of deleting — history stays
-- readable, new games are blocked, archiving twice is a no-op.
-- ---------------------------------------------------------------------------
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    v_first boolean;
    v_second boolean;
    v_n int;
    v_failed boolean := false;
begin
    v_first := public.archive_pair('12121212-1212-1212-1212-121212121212');
    if not v_first then
        raise exception 'FAIL T6: first archive_pair returned false';
    end if;
    v_second := public.archive_pair('12121212-1212-1212-1212-121212121212');
    if v_second then
        raise exception 'FAIL T6: second archive_pair returned true (must be idempotent)';
    end if;
    -- History is still readable by the member.
    select count(*) into v_n from public.matches where pair_id = '12121212-1212-1212-1212-121212121212';
    if v_n <> 1 then
        raise exception 'FAIL T6: archived pair lost its matches (% rows)', v_n;
    end if;
    select count(*) into v_n from public.messages where pair_id = '12121212-1212-1212-1212-121212121212';
    if v_n <> 1 then
        raise exception 'FAIL T6: archived pair lost its messages (% rows)', v_n;
    end if;
    -- But no new games: the shared-match function rejects the pair.
    begin
        perform public.get_or_create_active_match('12121212-1212-1212-1212-121212121212', 'tic_tac_toe');
    exception when others then
        v_failed := true;
        if sqlerrm not like '%pair_archived%' then
            raise exception 'FAIL T6: new match on archived pair rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T6: archived pair could still start a match';
    end if;
    raise notice 'PASS T6: archive is idempotent, history stays readable, new games blocked (pair_archived)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- Outsider cannot archive the pair.
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"33333333-3333-3333-3333-333333333333","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        perform public.archive_pair('12121212-1212-1212-1212-121212121212');
    exception when others then
        v_failed := true;
        if sqlerrm not like '%not_pair_member%' then
            raise exception 'FAIL T6b: outsider archive rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T6b: outsider archived the pair';
    end if;
    raise notice 'PASS T6b: outsider cannot archive the pair (not_pair_member)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- TEARDOWN (runs as postgres): remove all test data.
-- ---------------------------------------------------------------------------
do $$
begin
    delete from public.hearts_transactions where pair_id = '12121212-1212-1212-1212-121212121212';
    delete from public.streak_restores where pair_id = '12121212-1212-1212-1212-121212121212';
    delete from public.messages where pair_id = '12121212-1212-1212-1212-121212121212';
    delete from public.matches where pair_id = '12121212-1212-1212-1212-121212121212';
    delete from public.streaks where pair_id = '12121212-1212-1212-1212-121212121212';
    delete from public.pairs where id = '12121212-1212-1212-1212-121212121212';
    delete from public.profiles where id in (
        '11111111-1111-1111-1111-111111111111',
        '22222222-2222-2222-2222-222222222222',
        '33333333-3333-3333-3333-333333333333'
    );
    raise notice 'TEARDOWN done: Phase 4 test data removed';
end $$;
