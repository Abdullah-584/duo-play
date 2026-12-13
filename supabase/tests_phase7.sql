-- DuoPlay — Phase 7 SQL tests (supabase/tests_phase7.sql)
-- =====================================================================
-- Run this in the Supabase Dashboard (SQL Editor -> New query -> paste
-- -> Run) on the LIVE 'duoplay' project AFTER applying, in order:
--   1. supabase/schema.sql (or migration_hearts.sql for older projects)
--   2. supabase/migration_phase2.sql
--   3. supabase/migration_phase3.sql
--   4. supabase/migration_phase4.sql
--   5. supabase/migration_phase5.sql
--   6. supabase/migration_phase6.sql
--   7. supabase/migration_phase7.sql
-- Do NOT run it before step 7: submit_move / start_new_match /
-- finish_match / server_time, matches.last_activity and the
-- select-only moves policy are what these tests exercise.
--
-- How it works: the script creates its OWN test data (A and B paired,
-- C an outsider who is paired with A in a second pair for the
-- pair-mismatch and archived-pair tests), then switches between
-- them with SET ROLE + request.jwt.claims — the same mechanism
-- Supabase Auth uses, so auth.uid() and the RLS policies see the
-- test user. Each test prints "PASS T.." as a NOTICE; the first
-- failure raises an exception naming the test and stops the run, so
-- a clean run ends with no error. The script is safe to run again:
-- the setup deletes any previous run's rows first, and the teardown
-- removes the test data and asserts zero test rows remain.
--
-- HARNESS RULE (from tests_phase3, 2026-12-11): the Supabase SQL
-- Editor runs a pasted script as ONE transaction. set_config(...,
-- true) is transaction-local, so the internal-write flag the setup
-- sets — and every server function sets — stays ON for the rest of
-- the script, which makes the guard triggers permissive and lets
-- forbidden writes through. Every authenticated block therefore
-- starts by resetting the flag to 'off'. The server functions set it
-- themselves when they need it, so the reset never breaks them.
-- (Same one-transaction fact: now() is the transaction start, so
-- T29 compares server_time() against clock_timestamp() with a wide
-- tolerance instead of demanding equality.)
--
-- NOTE: the script uses fixed UUIDs, so it works whenever it is
-- run. It never touches real user data: every row it creates or
-- deletes carries one of the test UUIDs below.

-- Fixed test identities.
--   A  = 17171717-1717-1717-1717-171717171717  (pair member, player one)
--   B  = 27272727-2727-2727-2727-272727272727  (pair member, player two)
--   C  = 37373737-3737-3737-3737-373737373737  (outsider to pair P)
--   P  = 47474747-4747-4747-4747-474747474747  (the pair A+B)
--   P2 = 57575757-5757-5757-5757-575757575757  (second pair A+C)
--   M1 = 67676767-6767-6767-6767-676767676767  (active tic_tac_toe, P)
--   M2 = 76767676-7676-7676-7676-767676767676  (finished chess, P)
--   MX = 86868686-8686-8686-8686-868686868686  (active tic_tac_toe, P2)
--   MF1 = 96969696-9696-9696-9696-969696969696 (active word_duel, P, 1 move)
--   MF2 = a6a6a6a6-a6a6-a6a6-a6a6-a6a6a6a6a6a6 (abandoned sea_battle, P, 1 move)
--   MF3 = b6b6b6b6-b6b6-b6b6-b6b6-b6b6b6b6b6b6 (abandoned four_in_a_row, P, 0 moves)
--   MF4 = c6c6c6c6-c6c6-c6c6-c6c6-c6c6c6c6c6c6 (active rps, P, 0 moves)
--   MV1 = d6d6d6d6-d6d6-d6d6-d6d6-d6d6d6d6d6d6 (A's first submitted move)
--   MV2 = e6e6e6e6-e6e6-e6e6-e6e6-e6e6e6e6e6e6 (B's submitted move)
--   MV3 = f6f6f6f6-f6f6-f6f6-f6f6-f6f6f6f6f6f6 (B's last_activity move)

-- ---------------------------------------------------------------------------
-- SETUP (runs as postgres).
-- ---------------------------------------------------------------------------
do $$
declare
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    -- Rerunnable: clear any previous run's rows first.
    delete from public.moves where pair_id in (
        '47474747-4747-4747-4747-474747474747',
        '57575757-5757-5757-5757-575757575757');
    delete from public.matches where pair_id in (
        '47474747-4747-4747-4747-474747474747',
        '57575757-5757-5757-5757-575757575757');
    delete from public.pairs where id in (
        '47474747-4747-4747-4747-474747474747',
        '57575757-5757-5757-5757-575757575757');
    delete from public.profiles where id in (
        '17171717-1717-1717-1717-171717171717',
        '27272727-2727-2727-2727-272727272727',
        '37373737-3737-3737-3737-373737373737');

    insert into public.profiles (id, display_name, avatar_initials) values
        ('17171717-1717-1717-1717-171717171717', 'Test A', 'TA'),
        ('27272727-2727-2727-2727-272727272727', 'Test B', 'TB'),
        ('37373737-3737-3737-3737-373737373737', 'Test C', 'TC');

    insert into public.pairs (id, player_one_id, player_two_id, invite_code, created_at_epoch_ms)
    values
        ('47474747-4747-4747-4747-474747474747',
         '17171717-1717-1717-1717-171717171717',
         '27272727-2727-2727-2727-272727272727', 'PH7TEST', v_now),
        ('57575757-5757-5757-5757-575757575757',
         '17171717-1717-1717-1717-171717171717',
         '37373737-3737-3737-3737-373737373737', 'PH7TEST2', v_now);

    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values
        ('67676767-6767-6767-6767-676767676767', '47474747-4747-4747-4747-474747474747',
         'tic_tac_toe', null, 0, 0, v_now, 'ONLINE', 'active'),
        ('76767676-7676-7676-7676-767676767676', '47474747-4747-4747-4747-474747474747',
         'chess', '17171717-1717-1717-1717-171717171717', 3, 1, v_now, 'ONLINE', 'finished'),
        ('86868686-8686-8686-8686-868686868686', '57575757-5757-5757-5757-575757575757',
         'tic_tac_toe', null, 0, 0, v_now, 'ONLINE', 'active'),
        ('96969696-9696-9696-9696-969696969696', '47474747-4747-4747-4747-474747474747',
         'word_duel', null, 0, 0, v_now, 'ONLINE', 'active'),
        ('a6a6a6a6-a6a6-a6a6-a6a6-a6a6a6a6a6a6', '47474747-4747-4747-4747-474747474747',
         'sea_battle', null, 0, 0, v_now, 'ONLINE', 'abandoned'),
        ('b6b6b6b6-b6b6-b6b6-b6b6-b6b6b6b6b6b6', '47474747-4747-4747-4747-474747474747',
         'four_in_a_row', null, 0, 0, v_now - 86400000, 'ONLINE', 'abandoned'),
        ('c6c6c6c6-c6c6-c6c6-c6c6-c6c6c6c6c6c6', '47474747-4747-4747-4747-474747474747',
         'rps', null, 0, 0, v_now, 'ONLINE', 'active');

    -- One setup move each in MF1 (by A) and MF2 (by B), so MF1/MF2
    -- "have moves" and T23 can retry MF1's move id after finishing.
    insert into public.moves (id, match_id, pair_id, player_id, move_json, sequence, created_at_epoch_ms)
    values
        ('16161616-1616-1616-1616-161616161616', '96969696-9696-9696-9696-969696969696',
         '47474747-4747-4747-4747-474747474747', '17171717-1717-1717-1717-171717171717',
         '{"word":"apple"}'::jsonb, 0, v_now),
        ('26262626-2626-2626-2626-262626262626', 'a6a6a6a6-a6a6-a6a6-a6a6-a6a6a6a6a6a6',
         '47474747-4747-4747-4747-474747474747', '27272727-2727-2727-2727-272727272727',
         '{"cell":42}'::jsonb, 0, v_now);

    raise notice 'SETUP done: pair P (A+B), pair P2 (A+C), C outsider to P, 7 matches';
end $$;

-- ---------------------------------------------------------------------------
-- T1: submit_move happy path — A submits, row stored with player_id
-- forced to A, sequence and move_json as sent.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_result text;
    v_player uuid;
    v_seq int;
    v_json jsonb;
    v_count int;
begin
    v_result := public.submit_move(
        'd6d6d6d6-d6d6-d6d6-d6d6-d6d6d6d6d6d6',
        '67676767-6767-6767-6767-676767676767',
        '47474747-4747-4747-4747-474747474747',
        '{"cell":4}'::jsonb, 0,
        (extract(epoch from now()) * 1000)::bigint);
    if v_result <> 'inserted' then
        raise exception 'FAIL T1: expected inserted, got %', v_result;
    end if;
    select player_id, sequence, move_json into v_player, v_seq, v_json
    from public.moves where id = 'd6d6d6d6-d6d6-d6d6-d6d6-d6d6d6d6d6d6';
    if v_player <> '17171717-1717-1717-1717-171717171717' then
        raise exception 'FAIL T1: player_id not forced to caller, got %', v_player;
    end if;
    if v_seq <> 0 or v_json <> '{"cell":4}'::jsonb then
        raise exception 'FAIL T1: stored sequence/json wrong: % %', v_seq, v_json;
    end if;
    select count(*) into v_count from public.moves
    where match_id = '67676767-6767-6767-6767-676767676767';
    if v_count <> 1 then
        raise exception 'FAIL T1: expected 1 move in M1, got %', v_count;
    end if;
    raise notice 'PASS T1: submit_move inserted, player_id forced to caller';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T2: duplicate id, same player+match (lost-response retry) returns
-- 'duplicate' and stores no second row.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_result text;
    v_count int;
begin
    v_result := public.submit_move(
        'd6d6d6d6-d6d6-d6d6-d6d6-d6d6d6d6d6d6',
        '67676767-6767-6767-6767-676767676767',
        '47474747-4747-4747-4747-474747474747',
        '{"cell":4}'::jsonb, 0,
        (extract(epoch from now()) * 1000)::bigint);
    if v_result <> 'duplicate' then
        raise exception 'FAIL T2: expected duplicate, got %', v_result;
    end if;
    select count(*) into v_count from public.moves
    where match_id = '67676767-6767-6767-6767-676767676767';
    if v_count <> 1 then
        raise exception 'FAIL T2: expected still 1 move in M1, got %', v_count;
    end if;
    raise notice 'PASS T2: duplicate id same player returns duplicate, no second row';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T3: duplicate id from a DIFFERENT player is a conflict, not a
-- duplicate — B cannot replay A's move id.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"27272727-2727-2727-2727-272727272727","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
    v_count int;
begin
    begin
        perform public.submit_move(
            'd6d6d6d6-d6d6-d6d6-d6d6-d6d6d6d6d6d6',
            '67676767-6767-6767-6767-676767676767',
            '47474747-4747-4747-4747-474747474747',
            '{"cell":4}'::jsonb, 0,
            (extract(epoch from now()) * 1000)::bigint);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL T3: B replaying A''s move id succeeded';
    end if;
    if v_err not like '%submit_move: duplicate_id_conflict%' then
        raise exception 'FAIL T3: wrong error, expected duplicate_id_conflict, got %', v_err;
    end if;
    select count(*) into v_count from public.moves
    where match_id = '67676767-6767-6767-6767-676767676767';
    if v_count <> 1 then
        raise exception 'FAIL T3: expected still 1 move in M1, got %', v_count;
    end if;
    raise notice 'PASS T3: duplicate id different player rejected (duplicate_id_conflict)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T4: the partner can submit their own move to the same match.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"27272727-2727-2727-2727-272727272727","role":"authenticated"}', true);
do $$
declare
    v_result text;
    v_count int;
begin
    v_result := public.submit_move(
        'e6e6e6e6-e6e6-e6e6-e6e6-e6e6e6e6e6e6',
        '67676767-6767-6767-6767-676767676767',
        '47474747-4747-4747-4747-474747474747',
        '{"cell":0}'::jsonb, 1,
        (extract(epoch from now()) * 1000)::bigint);
    if v_result <> 'inserted' then
        raise exception 'FAIL T4: expected inserted, got %', v_result;
    end if;
    select count(*) into v_count from public.moves
    where match_id = '67676767-6767-6767-6767-676767676767';
    if v_count <> 2 then
        raise exception 'FAIL T4: expected 2 moves in M1, got %', v_count;
    end if;
    raise notice 'PASS T4: partner submit_move inserted';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T5: outsider C cannot submit into pair P's match.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"37373737-3737-3737-3737-373737373737","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
begin
    begin
        perform public.submit_move(
            'f6f6f6f6-f6f6-f6f6-f6f6-f6f6f6f6f6f6',
            '67676767-6767-6767-6767-676767676767',
            '47474747-4747-4747-4747-474747474747',
            '{"cell":8}'::jsonb, 2,
            (extract(epoch from now()) * 1000)::bigint);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL T5: outsider submit_move succeeded';
    end if;
    if v_err not like '%submit_move: not_pair_member%' then
        raise exception 'FAIL T5: wrong error, expected not_pair_member, got %', v_err;
    end if;
    raise notice 'PASS T5: outsider submit_move rejected (not_pair_member)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T6: wrong pair_id — A is a member of both pairs, but MX belongs to
-- P2, so submitting it under P is a pair mismatch.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
begin
    begin
        perform public.submit_move(
            'f6f6f6f6-f6f6-f6f6-f6f6-f6f6f6f6f6f6',
            '86868686-8686-8686-8686-868686868686',
            '47474747-4747-4747-4747-474747474747',
            '{"cell":8}'::jsonb, 0,
            (extract(epoch from now()) * 1000)::bigint);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL T6: submit with wrong pair_id succeeded';
    end if;
    if v_err not like '%submit_move: pair_mismatch%' then
        raise exception 'FAIL T6: wrong error, expected pair_mismatch, got %', v_err;
    end if;
    raise notice 'PASS T6: submit with wrong pair_id rejected (pair_mismatch)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T7: submitting a NEW move to a finished match is rejected.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
begin
    begin
        perform public.submit_move(
            'f6f6f6f6-f6f6-f6f6-f6f6-f6f6f6f6f6f6',
            '76767676-7676-7676-7676-767676767676',
            '47474747-4747-4747-4747-474747474747',
            '{"cell":8}'::jsonb, 9,
            (extract(epoch from now()) * 1000)::bigint);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL T7: submit to finished match succeeded';
    end if;
    if v_err not like '%submit_move: match_not_active%' then
        raise exception 'FAIL T7: wrong error, expected match_not_active, got %', v_err;
    end if;
    raise notice 'PASS T7: submit to finished match rejected (match_not_active)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T8: submitting to a match that does not exist is rejected.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
begin
    begin
        perform public.submit_move(
            'f6f6f6f6-f6f6-f6f6-f6f6-f6f6f6f6f6f6',
            '99999999-9999-9999-9999-999999999999',
            '47474747-4747-4747-4747-474747474747',
            '{"cell":8}'::jsonb, 0,
            (extract(epoch from now()) * 1000)::bigint);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL T8: submit to nonexistent match succeeded';
    end if;
    if v_err not like '%submit_move: match_not_found%' then
        raise exception 'FAIL T8: wrong error, expected match_not_found, got %', v_err;
    end if;
    raise notice 'PASS T8: submit to nonexistent match rejected (match_not_found)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T9: unauthenticated (no sub claim) submit is rejected.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
begin
    begin
        perform public.submit_move(
            'f6f6f6f6-f6f6-f6f6-f6f6-f6f6f6f6f6f6',
            '67676767-6767-6767-6767-676767676767',
            '47474747-4747-4747-4747-474747474747',
            '{"cell":8}'::jsonb, 2,
            (extract(epoch from now()) * 1000)::bigint);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL T9: unauthenticated submit_move succeeded';
    end if;
    if v_err not like '%submit_move: not_authenticated%' then
        raise exception 'FAIL T9: wrong error, expected not_authenticated, got %', v_err;
    end if;
    raise notice 'PASS T9: unauthenticated submit_move rejected (not_authenticated)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T10: direct INSERT into moves as a pair member is denied by RLS
-- (no insert policy — submit_move is the only write path).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
begin
    begin
        insert into public.moves (id, match_id, pair_id, player_id, move_json, sequence, created_at_epoch_ms)
        values ('f6f6f6f6-f6f6-f6f6-f6f6-f6f6f6f6f6f6',
                '67676767-6767-6767-6767-676767676767',
                '47474747-4747-4747-4747-474747474747',
                '17171717-1717-1717-1717-171717171717',
                '{"cell":8}'::jsonb, 2,
                (extract(epoch from now()) * 1000)::bigint);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL T10: direct insert into moves succeeded';
    end if;
    if v_err not like '%row-level security%' then
        raise exception 'FAIL T10: wrong error, expected RLS violation, got %', v_err;
    end if;
    raise notice 'PASS T10: direct insert into moves denied by RLS';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T11: direct UPDATE / DELETE on moves affect no rows (no policy),
-- and the stored move is unchanged.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_rows int;
    v_seq int;
begin
    update public.moves set sequence = 99
    where id = 'd6d6d6d6-d6d6-d6d6-d6d6-d6d6d6d6d6d6';
    get diagnostics v_rows = row_count;
    if v_rows <> 0 then
        raise exception 'FAIL T11: direct update touched % rows', v_rows;
    end if;
    delete from public.moves
    where id = 'd6d6d6d6-d6d6-d6d6-d6d6-d6d6d6d6d6d6';
    get diagnostics v_rows = row_count;
    if v_rows <> 0 then
        raise exception 'FAIL T11: direct delete touched % rows', v_rows;
    end if;
    select sequence into v_seq from public.moves
    where id = 'd6d6d6d6-d6d6-d6d6-d6d6-d6d6d6d6d6d6';
    if v_seq is null or v_seq <> 0 then
        raise exception 'FAIL T11: stored move changed, sequence=%', v_seq;
    end if;
    raise notice 'PASS T11: direct update/delete on moves affect 0 rows, move unchanged';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T12: a pair member can still SELECT moves (moves_select policy).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"27272727-2727-2727-2727-272727272727","role":"authenticated"}', true);
do $$
declare
    v_count int;
begin
    select count(*) into v_count from public.moves
    where match_id = '67676767-6767-6767-6767-676767676767';
    if v_count <> 2 then
        raise exception 'FAIL T12: member sees % moves in M1, expected 2', v_count;
    end if;
    raise notice 'PASS T12: pair member can select moves';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T13: an outsider sees no moves.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"37373737-3737-3737-3737-373737373737","role":"authenticated"}', true);
do $$
declare
    v_count int;
begin
    select count(*) into v_count from public.moves
    where match_id = '67676767-6767-6767-6767-676767676767';
    if v_count <> 0 then
        raise exception 'FAIL T13: outsider sees % moves in M1, expected 0', v_count;
    end if;
    raise notice 'PASS T13: outsider sees no moves';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T14: last_activity trigger — set M1's stamp 2 hours back (as
-- postgres), B submits a move, stamp is fresh again.
-- ---------------------------------------------------------------------------
update public.matches
set last_activity = now() - interval '2 hours'
where id = '67676767-6767-6767-6767-676767676767';

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"27272727-2727-2727-2727-272727272727","role":"authenticated"}', true);
do $$
declare
    v_result text;
    v_activity timestamptz;
begin
    v_result := public.submit_move(
        'f6f6f6f6-f6f6-f6f6-f6f6-f6f6f6f6f6f6',
        '67676767-6767-6767-6767-676767676767',
        '47474747-4747-4747-4747-474747474747',
        '{"cell":8}'::jsonb, 2,
        (extract(epoch from now()) * 1000)::bigint);
    if v_result <> 'inserted' then
        raise exception 'FAIL T14: expected inserted, got %', v_result;
    end if;
    select last_activity into v_activity from public.matches
    where id = '67676767-6767-6767-6767-676767676767';
    if v_activity < now() - interval '1 minute' then
        raise exception 'FAIL T14: last_activity not stamped by move, got %', v_activity;
    end if;
    raise notice 'PASS T14: move insert stamps matches.last_activity';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T15: get_or_create_active_match with no active match (chess has
-- only the finished M2) creates fresh: resumed=false, move_count=0.
-- A then plays 2 moves into it for T16.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_id uuid;
    v_resumed boolean;
    v_count int;
    v_result text;
begin
    select match_id, resumed, move_count into v_id, v_resumed, v_count
    from public.get_or_create_active_match(
        '47474747-4747-4747-4747-474747474747', 'chess');
    if v_id is null or v_id = '76767676-7676-7676-7676-767676767676' then
        raise exception 'FAIL T15: expected a fresh match id, got %', v_id;
    end if;
    if v_resumed or v_count <> 0 then
        raise exception 'FAIL T15: expected resumed=false move_count=0, got % %', v_resumed, v_count;
    end if;
    v_result := public.submit_move(gen_random_uuid(), v_id,
        '47474747-4747-4747-4747-474747474747', '{"from":"e2","to":"e4"}'::jsonb, 0,
        (extract(epoch from now()) * 1000)::bigint);
    if v_result <> 'inserted' then
        raise exception 'FAIL T15: first chess move not inserted: %', v_result;
    end if;
    v_result := public.submit_move(gen_random_uuid(), v_id,
        '47474747-4747-4747-4747-474747474747', '{"from":"e7","to":"e5"}'::jsonb, 1,
        (extract(epoch from now()) * 1000)::bigint);
    if v_result <> 'inserted' then
        raise exception 'FAIL T15: second chess move not inserted: %', v_result;
    end if;
    raise notice 'PASS T15: get_or_create creates fresh (resumed=false, move_count=0)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T16: get_or_create on the fresh active chess match resumes the
-- SAME match with the real move count, from the other phone.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"27272727-2727-2727-2727-272727272727","role":"authenticated"}', true);
do $$
declare
    v_existing uuid;
    v_id uuid;
    v_resumed boolean;
    v_count int;
begin
    select id into v_existing from public.matches
    where pair_id = '47474747-4747-4747-4747-474747474747'
      and game_type = 'chess' and status = 'active';
    select match_id, resumed, move_count into v_id, v_resumed, v_count
    from public.get_or_create_active_match(
        '47474747-4747-4747-4747-474747474747', 'chess');
    if v_id <> v_existing then
        raise exception 'FAIL T16: expected resume of %, got %', v_existing, v_id;
    end if;
    if not v_resumed or v_count <> 2 then
        raise exception 'FAIL T16: expected resumed=true move_count=2, got % %', v_resumed, v_count;
    end if;
    raise notice 'PASS T16: get_or_create resumes fresh active match with move_count';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T17: stale setup — A starts bingo and plays one move; postgres
-- then ages its last_activity past the 6-hour rule.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_id uuid;
    v_resumed boolean;
    v_count int;
    v_result text;
begin
    select match_id, resumed, move_count into v_id, v_resumed, v_count
    from public.get_or_create_active_match(
        '47474747-4747-4747-4747-474747474747', 'bingo');
    if v_resumed or v_count <> 0 then
        raise exception 'FAIL T17: expected fresh bingo, got resumed=% count=%', v_resumed, v_count;
    end if;
    v_result := public.submit_move(gen_random_uuid(), v_id,
        '47474747-4747-4747-4747-474747474747', '{"n":7}'::jsonb, 0,
        (extract(epoch from now()) * 1000)::bigint);
    if v_result <> 'inserted' then
        raise exception 'FAIL T17: bingo move not inserted: %', v_result;
    end if;
    raise notice 'PASS T17: bingo match started with one move (aged next)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

update public.matches
set last_activity = now() - interval '7 hours'
where pair_id = '47474747-4747-4747-4747-474747474747'
  and game_type = 'bingo' and status = 'active';

-- ---------------------------------------------------------------------------
-- T18: get_or_create abandons the stale (>6h) bingo match and
-- creates a fresh one: resumed=false, move_count=0, new id, old row
-- 'abandoned'.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"27272727-2727-2727-2727-272727272727","role":"authenticated"}', true);
do $$
declare
    v_old uuid;
    v_id uuid;
    v_resumed boolean;
    v_count int;
    v_old_status text;
begin
    select id into v_old from public.matches
    where pair_id = '47474747-4747-4747-4747-474747474747'
      and game_type = 'bingo' and status = 'active';
    select match_id, resumed, move_count into v_id, v_resumed, v_count
    from public.get_or_create_active_match(
        '47474747-4747-4747-4747-474747474747', 'bingo');
    if v_id = v_old then
        raise exception 'FAIL T18: stale match was resumed instead of abandoned';
    end if;
    if v_resumed or v_count <> 0 then
        raise exception 'FAIL T18: expected resumed=false move_count=0, got % %', v_resumed, v_count;
    end if;
    select status into v_old_status from public.matches where id = v_old;
    if v_old_status <> 'abandoned' then
        raise exception 'FAIL T18: stale match status %, expected abandoned', v_old_status;
    end if;
    raise notice 'PASS T18: stale active match abandoned, fresh match created';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T19: start_new_match abandons the current active chess match and
-- creates a fresh one.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_old uuid;
    v_id uuid;
    v_resumed boolean;
    v_count int;
    v_old_status text;
begin
    select id into v_old from public.matches
    where pair_id = '47474747-4747-4747-4747-474747474747'
      and game_type = 'chess' and status = 'active';
    select match_id, resumed, move_count into v_id, v_resumed, v_count
    from public.start_new_match(
        '47474747-4747-4747-4747-474747474747', 'chess');
    if v_id = v_old then
        raise exception 'FAIL T19: start_new_match returned the old match';
    end if;
    if v_resumed or v_count <> 0 then
        raise exception 'FAIL T19: expected resumed=false move_count=0, got % %', v_resumed, v_count;
    end if;
    select status into v_old_status from public.matches where id = v_old;
    if v_old_status <> 'abandoned' then
        raise exception 'FAIL T19: old chess status %, expected abandoned', v_old_status;
    end if;
    raise notice 'PASS T19: start_new_match abandons current and creates fresh';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T20: start_new_match with no active match just creates one.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"27272727-2727-2727-2727-272727272727","role":"authenticated"}', true);
do $$
declare
    v_id uuid;
    v_resumed boolean;
    v_count int;
begin
    select match_id, resumed, move_count into v_id, v_resumed, v_count
    from public.start_new_match(
        '47474747-4747-4747-4747-474747474747', 'reaction');
    if v_id is null or v_resumed or v_count <> 0 then
        raise exception 'FAIL T20: expected fresh reaction match, got % % %', v_id, v_resumed, v_count;
    end if;
    raise notice 'PASS T20: start_new_match with no active match creates fresh';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T21: finish_match on an active match writes the result once:
-- already_finished=false, stored winner/scores, played_at stamped.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_status text;
    v_winner uuid;
    v_s1 int;
    v_s2 int;
    v_already boolean;
    v_played bigint;
begin
    select status, winner_id, score_one, score_two, already_finished
    into v_status, v_winner, v_s1, v_s2, v_already
    from public.finish_match(
        '96969696-9696-9696-9696-969696969696',
        '17171717-1717-1717-1717-171717171717', 5, 3);
    if v_status <> 'finished' or v_already then
        raise exception 'FAIL T21: expected finished/false, got %/%', v_status, v_already;
    end if;
    if v_winner <> '17171717-1717-1717-1717-171717171717' or v_s1 <> 5 or v_s2 <> 3 then
        raise exception 'FAIL T21: stored result wrong: % %-%', v_winner, v_s1, v_s2;
    end if;
    select played_at_epoch_ms into v_played from public.matches
    where id = '96969696-9696-9696-9696-969696969696';
    if v_played < (extract(epoch from now()) * 1000)::bigint - 60000 then
        raise exception 'FAIL T21: played_at_epoch_ms not stamped, got %', v_played;
    end if;
    raise notice 'PASS T21: finish_match records result on active match';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T22: the other phone finishing the same match gets the stored
-- result with already_finished=true, unchanged even though it sends
-- a different winner and scores.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"27272727-2727-2727-2727-272727272727","role":"authenticated"}', true);
do $$
declare
    v_status text;
    v_winner uuid;
    v_s1 int;
    v_s2 int;
    v_already boolean;
begin
    select status, winner_id, score_one, score_two, already_finished
    into v_status, v_winner, v_s1, v_s2, v_already
    from public.finish_match(
        '96969696-9696-9696-9696-969696969696',
        '27272727-2727-2727-2727-272727272727', 0, 9);
    if v_status <> 'finished' or not v_already then
        raise exception 'FAIL T22: expected finished/true, got %/%', v_status, v_already;
    end if;
    if v_winner <> '17171717-1717-1717-1717-171717171717' or v_s1 <> 5 or v_s2 <> 3 then
        raise exception 'FAIL T22: stored result changed: % %-%', v_winner, v_s1, v_s2;
    end if;
    raise notice 'PASS T22: second finish returns stored result, already_finished=true';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T23: a duplicate-move retry that lands AFTER the match finished
-- still returns 'duplicate' (outbox can treat it as sent), while a
-- new move would be match_not_active (T7).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_result text;
begin
    v_result := public.submit_move(
        '16161616-1616-1616-1616-161616161616',
        '96969696-9696-9696-9696-969696969696',
        '47474747-4747-4747-4747-474747474747',
        '{"word":"apple"}'::jsonb, 0,
        (extract(epoch from now()) * 1000)::bigint);
    if v_result <> 'duplicate' then
        raise exception 'FAIL T23: expected duplicate after finish, got %', v_result;
    end if;
    raise notice 'PASS T23: duplicate retry after finish returns duplicate';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T24: finish_match on an abandoned match WITH moves records the
-- result (rematch abandoned it before the result landed).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"27272727-2727-2727-2727-272727272727","role":"authenticated"}', true);
do $$
declare
    v_status text;
    v_winner uuid;
    v_s1 int;
    v_s2 int;
    v_already boolean;
begin
    select status, winner_id, score_one, score_two, already_finished
    into v_status, v_winner, v_s1, v_s2, v_already
    from public.finish_match(
        'a6a6a6a6-a6a6-a6a6-a6a6-a6a6a6a6a6a6',
        '27272727-2727-2727-2727-272727272727', 2, 1);
    if v_status <> 'finished' or v_already then
        raise exception 'FAIL T24: expected finished/false, got %/%', v_status, v_already;
    end if;
    if v_winner <> '27272727-2727-2727-2727-272727272727' or v_s1 <> 2 or v_s2 <> 1 then
        raise exception 'FAIL T24: stored result wrong: % %-%', v_winner, v_s1, v_s2;
    end if;
    raise notice 'PASS T24: finish_match records result on abandoned-with-moves match';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T25: finish_match on an abandoned match WITHOUT moves returns the
-- row unchanged with already_finished=true (nothing was played).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_status text;
    v_winner uuid;
    v_s1 int;
    v_s2 int;
    v_already boolean;
begin
    select status, winner_id, score_one, score_two, already_finished
    into v_status, v_winner, v_s1, v_s2, v_already
    from public.finish_match(
        'b6b6b6b6-b6b6-b6b6-b6b6-b6b6b6b6b6b6',
        '17171717-1717-1717-1717-171717171717', 7, 0);
    if v_status <> 'abandoned' or not v_already then
        raise exception 'FAIL T25: expected abandoned/true, got %/%', v_status, v_already;
    end if;
    if v_winner is not null or v_s1 <> 0 or v_s2 <> 0 then
        raise exception 'FAIL T25: row changed: % %-%', v_winner, v_s1, v_s2;
    end if;
    raise notice 'PASS T25: finish on abandoned-no-moves returns row unchanged';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T26: an outsider cannot finish pair P's match.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"37373737-3737-3737-3737-373737373737","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
begin
    begin
        perform public.finish_match(
            'c6c6c6c6-c6c6-c6c6-c6c6-c6c6c6c6c6c6',
            '37373737-3737-3737-3737-373737373737', 9, 0);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL T26: outsider finish_match succeeded';
    end if;
    if v_err not like '%finish_match: not_pair_member%' then
        raise exception 'FAIL T26: wrong error, expected not_pair_member, got %', v_err;
    end if;
    raise notice 'PASS T26: outsider finish_match rejected (not_pair_member)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T27: a winner who is not one of the pair's players is rejected,
-- and the match stays active.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
    v_status text;
begin
    begin
        perform public.finish_match(
            'c6c6c6c6-c6c6-c6c6-c6c6-c6c6c6c6c6c6',
            '37373737-3737-3737-3737-373737373737', 9, 0);
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL T27: finish with outsider winner succeeded';
    end if;
    if v_err not like '%finish_match: invalid_winner%' then
        raise exception 'FAIL T27: wrong error, expected invalid_winner, got %', v_err;
    end if;
    select status into v_status from public.matches
    where id = 'c6c6c6c6-c6c6-c6c6-c6c6-c6c6c6c6c6c6';
    if v_status <> 'active' then
        raise exception 'FAIL T27: match status %, expected still active', v_status;
    end if;
    raise notice 'PASS T27: invalid winner rejected (invalid_winner), match still active';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T28: a draw (winner null) finishes normally.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"27272727-2727-2727-2727-272727272727","role":"authenticated"}', true);
do $$
declare
    v_status text;
    v_winner uuid;
    v_s1 int;
    v_s2 int;
    v_already boolean;
begin
    select status, winner_id, score_one, score_two, already_finished
    into v_status, v_winner, v_s1, v_s2, v_already
    from public.finish_match(
        'c6c6c6c6-c6c6-c6c6-c6c6-c6c6c6c6c6c6', null, 2, 2);
    if v_status <> 'finished' or v_already then
        raise exception 'FAIL T28: expected finished/false, got %/%', v_status, v_already;
    end if;
    if v_winner is not null or v_s1 <> 2 or v_s2 <> 2 then
        raise exception 'FAIL T28: draw stored wrong: % %-%', v_winner, v_s1, v_s2;
    end if;
    raise notice 'PASS T28: finish_match draw (winner null) recorded';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T29: server_time returns (approximately) now. Wide tolerance:
-- now() is the transaction start and this script runs as one
-- transaction in the SQL Editor, while clock_timestamp() advances.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_server timestamptz;
    v_skew double precision;
begin
    v_server := public.server_time();
    v_skew := abs(extract(epoch from (v_server - clock_timestamp())));
    if v_skew > 300 then
        raise exception 'FAIL T29: server_time skew % seconds', v_skew;
    end if;
    raise notice 'PASS T29: server_time returns ~now (skew %s)', round(v_skew::numeric, 3);
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T30: an archived pair cannot start games through either entry
-- point (Phase 4 rule kept by both Phase 7 functions). P2 is
-- archived as postgres with the internal-write flag, the way
-- archive_pair does it.
-- ---------------------------------------------------------------------------
do $$
begin
    perform set_config('duoplay.internal_write', 'on', true);
    update public.pairs
    set archived_at_epoch_ms = (extract(epoch from now()) * 1000)::bigint
    where id = '57575757-5757-5757-5757-575757575757';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"17171717-1717-1717-1717-171717171717","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_err text := '';
begin
    begin
        perform public.get_or_create_active_match(
            '57575757-5757-5757-5757-575757575757', 'chess');
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL T30: get_or_create on archived pair succeeded';
    end if;
    if v_err not like '%get_or_create_active_match: pair_archived%' then
        raise exception 'FAIL T30: wrong error, expected pair_archived, got %', v_err;
    end if;

    v_failed := false;
    v_err := '';
    begin
        perform public.start_new_match(
            '57575757-5757-5757-5757-575757575757', 'chess');
    exception when others then
        v_failed := true;
        v_err := sqlerrm;
    end;
    if not v_failed then
        raise exception 'FAIL T30: start_new_match on archived pair succeeded';
    end if;
    if v_err not like '%start_new_match: pair_archived%' then
        raise exception 'FAIL T30: wrong error, expected pair_archived, got %', v_err;
    end if;
    raise notice 'PASS T30: archived pair rejected by get_or_create and start_new_match';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T31: started_by is stamped with the creator by both entry points
-- (Home invite filters it so your own game is never bannered back).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"27272727-2727-2727-2727-272727272727","role":"authenticated"}', true);
do $$
declare
    v_id uuid;
    v_started uuid;
begin
    select match_id into v_id from public.start_new_match(
        '47474747-4747-4747-4747-474747474747', 'gomoku');
    select m.started_by into v_started from public.matches m where m.id = v_id;
    if v_started <> '27272727-2727-2727-2727-272727272727' then
        raise exception 'FAIL T31: start_new_match started_by wrong, got %', v_started;
    end if;
    raise notice 'PASS T31: started_by stamped with the match creator';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- TEARDOWN (optional — removes all test data; safe to run on its own).
-- Asserts zero test rows remain.
-- ---------------------------------------------------------------------------
do $$
declare
    v_left int;
begin
    delete from public.moves where pair_id in (
        '47474747-4747-4747-4747-474747474747',
        '57575757-5757-5757-5757-575757575757');
    delete from public.matches where pair_id in (
        '47474747-4747-4747-4747-474747474747',
        '57575757-5757-5757-5757-575757575757');
    delete from public.pairs where id in (
        '47474747-4747-4747-4747-474747474747',
        '57575757-5757-5757-5757-575757575757');
    delete from public.profiles where id in (
        '17171717-1717-1717-1717-171717171717',
        '27272727-2727-2727-2727-272727272727',
        '37373737-3737-3737-3737-373737373737');

    select
        (select count(*) from public.moves where pair_id in (
            '47474747-4747-4747-4747-474747474747',
            '57575757-5757-5757-5757-575757575757'))
      + (select count(*) from public.matches where pair_id in (
            '47474747-4747-4747-4747-474747474747',
            '57575757-5757-5757-5757-575757575757'))
      + (select count(*) from public.pairs where id in (
            '47474747-4747-4747-4747-474747474747',
            '57575757-5757-5757-5757-575757575757'))
      + (select count(*) from public.profiles where id in (
            '17171717-1717-1717-1717-171717171717',
            '27272727-2727-2727-2727-272727272727',
            '37373737-3737-3737-3737-373737373737'))
    into v_left;
    if v_left <> 0 then
        raise exception 'FAIL TEARDOWN: % test rows remain', v_left;
    end if;
    raise notice 'TEARDOWN done: all Phase 7 test data removed, 0 test rows remain';
end $$;
