-- DuoPlay — Phase 5 SQL tests (supabase/tests_phase5.sql)
-- =====================================================================
-- Run this in the Supabase Dashboard (SQL Editor -> New query -> paste
-- -> Run) on the LIVE 'duoplay' project AFTER applying, in order:
--   1. supabase/schema.sql (or migration_hearts.sql for older projects)
--   2. supabase/migration_phase2.sql
--   3. supabase/migration_phase3.sql
--   4. supabase/migration_phase4.sql
--   5. supabase/migration_phase5.sql
-- Do NOT run it before step 5: delete_my_account() is what these
-- tests exercise.
--
-- How it works: same harness as tests_phase3.sql / tests_phase4.sql —
-- the script creates its OWN test data (users A and B who are paired,
-- C who is alone in a sole-member pair), then switches between them
-- with SET ROLE + request.jwt.claims, so auth.uid() sees the test
-- user. Each test prints "PASS T..: ..." as a NOTICE; the first
-- failure raises an exception naming the test and stops the run, so
-- a clean run ends with no error. The script is safe to run again:
-- the setup deletes any previous run's rows first, and the teardown
-- removes the test data.
--
-- NOTE: it never touches real user data: every row it creates or
-- deletes carries one of the test UUIDs below. The auth.users delete
-- inside delete_my_account() is a no-op here: the test users are
-- profile rows only, with no real auth.users rows.
--
-- HARNESS RULE (fixed 2026-12-11 after T1 failed live): assertions
-- about a SURVIVING user must run AS that user. profiles_select only
-- shows a partner while paired, and notes/messages/matches are
-- pair-member gated — after A deletes their account, A is no longer
-- paired with B, so B's rows are invisible to A and any "B still
-- exists" check run as A fails even when the function is correct.
-- So T1/T2 are split: the deleter's own checks run as the deleter,
-- the survivor's checks run as the survivor.

-- Fixed test identities.
--   A = 44444444-4444-4444-4444-444444444444  (pair member, player one)
--   B = 55555555-5555-5555-5555-555555555555  (pair member, player two)
--   C = 66666666-6666-6666-6666-666666666666  (sole member of pair Q)
--   P = 45454545-4545-4545-4545-454545454545  (the pair A+B)
--   Q = 47474747-4747-4747-4747-474747474747  (the pair C alone)

-- ---------------------------------------------------------------------------
-- SETUP (runs as postgres; one DO block = one transaction, so the
-- internal-write flag set inside it covers the balance updates).
-- ---------------------------------------------------------------------------
do $$
declare
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    -- Rerunnable: clear any previous run's rows first.
    delete from public.hearts_transactions where pair_id in (
        '45454545-4545-4545-4545-454545454545', '47474747-4747-4747-4747-474747474747');
    delete from public.streak_restores where pair_id in (
        '45454545-4545-4545-4545-454545454545', '47474747-4747-4747-4747-474747474747');
    delete from public.messages where pair_id in (
        '45454545-4545-4545-4545-454545454545', '47474747-4747-4747-4747-474747474747');
    delete from public.moves where pair_id in (
        '45454545-4545-4545-4545-454545454545', '47474747-4747-4747-4747-474747474747');
    delete from public.matches where pair_id in (
        '45454545-4545-4545-4545-454545454545', '47474747-4747-4747-4747-474747474747');
    delete from public.notes where pair_id in (
        '45454545-4545-4545-4545-454545454545', '47474747-4747-4747-4747-474747474747');
    delete from public.streaks where pair_id in (
        '45454545-4545-4545-4545-454545454545', '47474747-4747-4747-4747-474747474747');
    delete from public.pairs where id in (
        '45454545-4545-4545-4545-454545454545', '47474747-4747-4747-4747-474747474747');
    delete from public.profiles where id in (
        '44444444-4444-4444-4444-444444444444',
        '55555555-5555-5555-5555-555555555555',
        '66666666-6666-6666-6666-666666666666'
    );

    insert into public.profiles (id, display_name, avatar_initials) values
        ('44444444-4444-4444-4444-444444444444', 'Test A', 'TA'),
        ('55555555-5555-5555-5555-555555555555', 'Test B', 'TB'),
        ('66666666-6666-6666-6666-666666666666', 'Test C', 'TC');

    insert into public.pairs (id, player_one_id, player_two_id, invite_code, created_at_epoch_ms)
    values ('45454545-4545-4545-4545-454545454545',
            '44444444-4444-4444-4444-444444444444',
            '55555555-5555-5555-5555-555555555555',
            'PH5TEST', v_now);
    -- C alone: a sole-member pair (player_two_id null).
    insert into public.pairs (id, player_one_id, player_two_id, invite_code, created_at_epoch_ms)
    values ('47474747-4747-4747-4747-474747474747',
            '66666666-6666-6666-6666-666666666666',
            null,
            'PH5SOLO', v_now);

    -- Shared history in P: a finished match won by A, one move each.
    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values ('48484848-4848-4848-4848-484848484848', '45454545-4545-4545-4545-454545454545',
            'tic_tac_toe', '44444444-4444-4444-4444-444444444444', 3, 1, v_now, 'ONLINE', 'finished');
    insert into public.moves (id, match_id, pair_id, player_id, move_json, sequence, created_at_epoch_ms)
    values ('49494949-4949-4949-4949-494949494949', '48484848-4848-4848-4848-484848484848',
            '45454545-4545-4545-4545-454545454545', '44444444-4444-4444-4444-444444444444',
            '{"cell":4}'::jsonb, 0, v_now),
           ('4a4a4a4a-4a4a-4a4a-4a4a-4a4a4a4a4a4a', '48484848-4848-4848-4848-484848484848',
            '45454545-4545-4545-4545-454545454545', '55555555-5555-5555-5555-555555555555',
            '{"cell":0}'::jsonb, 1, v_now);
    -- A match in the sole-member pair Q, won by C.
    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values ('4b4b4b4b-4b4b-4b4b-4b4b-4b4b4b4b4b4b', '47474747-4747-4747-4747-474747474747',
            'tic_tac_toe', '66666666-6666-6666-6666-666666666666', 1, 0, v_now, 'LOCAL', 'finished');

    -- Notes + messages: one from each member of P.
    insert into public.notes (id, pair_id, author_id, title, body, created_at_epoch_ms, updated_at_epoch_ms)
    values ('4c4c4c4c-4c4c-4c4c-4c4c-4c4c4c4c4c4c', '45454545-4545-4545-4545-454545454545',
            '44444444-4444-4444-4444-444444444444', 'A note', 'from A', v_now, v_now),
           ('4d4d4d4d-4d4d-4d4d-4d4d-4d4d4d4d4d4d', '45454545-4545-4545-4545-454545454545',
            '55555555-5555-5555-5555-555555555555', 'B note', 'from B', v_now, v_now);
    insert into public.messages (id, pair_id, sender_id, text, sent_at_epoch_ms)
    values ('4e4e4e4e-4e4e-4e4e-4e4e-4e4e4e4e4e4e', '45454545-4545-4545-4545-454545454545',
            '44444444-4444-4444-4444-444444444444', 'Hello from A', v_now),
           ('4f4f4f4f-4f4f-4f4f-4f4f-4f4f4f4f4f4f', '45454545-4545-4545-4545-454545454545',
            '55555555-5555-5555-5555-555555555555', 'Hello from B', v_now);

    -- Streak rows: P has a 5-day streak, Q a 2-day streak.
    insert into public.streaks (pair_id, current_days, longest_days, last_played_date, last_streak_days)
    values ('45454545-4545-4545-4545-454545454545', 5, 5, to_char(current_date, 'YYYY-MM-DD'), 5),
           ('47474747-4747-4747-4747-474747474747', 2, 2, to_char(current_date, 'YYYY-MM-DD'), 2);

    -- Economy rows for A (balance 500) and B (balance 200).
    perform set_config('duoplay.internal_write', 'on', true);
    update public.profiles set hearts_balance = 500 where id = '44444444-4444-4444-4444-444444444444';
    update public.profiles set hearts_balance = 200 where id = '55555555-5555-5555-5555-555555555555';
    insert into public.hearts_transactions (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values ('44444444-4444-4444-4444-444444444444', '45454545-4545-4545-4545-454545454545',
            10, 'match_win', '48484848-4848-4848-4848-484848484848', v_now),
           ('55555555-5555-5555-5555-555555555555', '45454545-4545-4545-4545-454545454545',
            1, 'match_loss', '48484848-4848-4848-4848-484848484848', v_now);
    insert into public.themes_owned (profile_id, theme_id, purchased_at_epoch_ms)
    values ('44444444-4444-4444-4444-444444444444', 'sunset_gold', v_now);
    insert into public.treat_requests (id, pair_id, from_profile_id, to_profile_id, treat_id, treat_name, cost, status, created_at_epoch_ms, updated_at_epoch_ms)
    values ('50505050-5050-5050-5050-505050505050', '45454545-4545-4545-4545-454545454545',
            '44444444-4444-4444-4444-444444444444', '55555555-5555-5555-5555-555555555555',
            'coffee', 'Coffee', 50, 'REQUESTED', v_now, v_now);
    insert into public.dare_requests (id, pair_id, from_profile_id, to_profile_id, dare_text, status, created_at_epoch_ms, updated_at_epoch_ms)
    values ('51515151-5151-5151-5151-515151515151', '45454545-4545-4545-4545-454545454545',
            '55555555-5555-5555-5555-555555555555', '44444444-4444-4444-4444-444444444444',
            'Sing a song', 'SENT', v_now, v_now);
    insert into public.streak_restores (id, pair_id, profile_id, restored_date, previous_streak_days, cost, month_key, created_at_epoch_ms)
    values ('52525252-5252-5252-5252-525252525252', '45454545-4545-4545-4545-454545454545',
            '44444444-4444-4444-4444-444444444444', to_char(current_date, 'YYYY-MM-DD'), 4, 50,
            to_char(current_date, 'YYYY-MM'), v_now);

    -- Server seed data: must survive any account deletion.
    insert into public.daily_challenges (id, date, title, description, target_count, xp_reward)
    values ('ph5-seed', to_char(current_date, 'YYYY-MM-DD'), 'Phase 5 seed', 'seed row', 1, 0)
    on conflict (id) do nothing;

    raise notice 'SETUP done: pair P (A+B), sole pair Q (C), shared history + economy rows';
end $$;

-- ---------------------------------------------------------------------------
-- T1: A deletes their own account. A's rows go; B's rows and the shared
-- history stay; the pair survives with B promoted to player one.
-- ---------------------------------------------------------------------------
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"44444444-4444-4444-4444-444444444444","role":"authenticated"}', true);
do $$
declare
    v_count int;
    v_one uuid;
    v_two uuid;
begin
    perform public.delete_my_account();

    -- A is gone entirely.
    select count(*) into v_count from public.profiles where id = '44444444-4444-4444-4444-444444444444';
    if v_count <> 0 then raise exception 'FAIL T1: A profile still exists'; end if;
    select count(*) into v_count from public.hearts_transactions where profile_id = '44444444-4444-4444-4444-444444444444';
    if v_count <> 0 then raise exception 'FAIL T1: A hearts_transactions still exist'; end if;
    select count(*) into v_count from public.themes_owned where profile_id = '44444444-4444-4444-4444-444444444444';
    if v_count <> 0 then raise exception 'FAIL T1: A themes_owned still exist'; end if;
    select count(*) into v_count from public.treat_requests where from_profile_id = '44444444-4444-4444-4444-444444444444' or to_profile_id = '44444444-4444-4444-4444-444444444444';
    if v_count <> 0 then raise exception 'FAIL T1: treat involving A still exists'; end if;
    select count(*) into v_count from public.dare_requests where from_profile_id = '44444444-4444-4444-4444-444444444444' or to_profile_id = '44444444-4444-4444-4444-444444444444';
    if v_count <> 0 then raise exception 'FAIL T1: dare involving A still exists'; end if;
    select count(*) into v_count from public.streak_restores where profile_id = '44444444-4444-4444-4444-444444444444';
    if v_count <> 0 then raise exception 'FAIL T1: A streak_restores still exist'; end if;
    select count(*) into v_count from public.notes where author_id = '44444444-4444-4444-4444-444444444444';
    if v_count <> 0 then raise exception 'FAIL T1: A notes still exist'; end if;
    select count(*) into v_count from public.messages where sender_id = '44444444-4444-4444-4444-444444444444';
    if v_count <> 0 then raise exception 'FAIL T1: A messages still exist'; end if;

    raise notice 'PASS T1a: A deleted own data (run as A)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- T1b runs as B: B must still see their own data, the promoted pair
-- and the shared history. (Run as A these rows are invisible after
-- the delete — see the harness rule at the top of this file.)
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"55555555-5555-5555-5555-555555555555","role":"authenticated"}', true);
do $$
declare
    v_count int;
    v_one uuid;
    v_two uuid;
begin
    -- B is untouched: profile, balance, ledger, note, message.
    select count(*) into v_count from public.profiles where id = '55555555-5555-5555-5555-555555555555';
    if v_count <> 1 then raise exception 'FAIL T1: B profile missing'; end if;
    select hearts_balance into v_count from public.profiles where id = '55555555-5555-5555-5555-555555555555';
    if v_count <> 200 then raise exception 'FAIL T1: B balance changed to %', v_count; end if;
    select count(*) into v_count from public.hearts_transactions where profile_id = '55555555-5555-5555-5555-555555555555';
    if v_count <> 1 then raise exception 'FAIL T1: B ledger row missing'; end if;
    select count(*) into v_count from public.notes where author_id = '55555555-5555-5555-5555-555555555555';
    if v_count <> 1 then raise exception 'FAIL T1: B note missing'; end if;
    select count(*) into v_count from public.messages where sender_id = '55555555-5555-5555-5555-555555555555';
    if v_count <> 1 then raise exception 'FAIL T1: B message missing'; end if;

    -- Pair P survives with B promoted to player one, player two null.
    select player_one_id, player_two_id into v_one, v_two from public.pairs where id = '45454545-4545-4545-4545-454545454545';
    if v_one is distinct from '55555555-5555-5555-5555-555555555555' or v_two is not null then
        raise exception 'FAIL T1: pair P not transferred to B (one=%, two=%)', v_one, v_two;
    end if;

    -- Shared history survives: the match stays (winner NULLed), both
    -- moves stay (A's player_id NULLed), the pair streak stays.
    select count(*) into v_count from public.matches where id = '48484848-4848-4848-4848-484848484848';
    if v_count <> 1 then raise exception 'FAIL T1: shared match deleted'; end if;
    select winner_id into v_one from public.matches where id = '48484848-4848-4848-4848-484848484848';
    if v_one is not null then raise exception 'FAIL T1: match winner not NULLed'; end if;
    select count(*) into v_count from public.moves where match_id = '48484848-4848-4848-4848-484848484848';
    if v_count <> 2 then raise exception 'FAIL T1: expected 2 moves kept, got %', v_count; end if;
    select count(*) into v_count from public.streaks where pair_id = '45454545-4545-4545-4545-454545454545' and current_days = 5;
    if v_count <> 1 then raise exception 'FAIL T1: pair streak row missing'; end if;

    -- Server seed data survives.
    select count(*) into v_count from public.daily_challenges where id = 'ph5-seed';
    if v_count <> 1 then raise exception 'FAIL T1: daily_challenges seed row deleted'; end if;

    raise notice 'PASS T1b: B + shared history + pair (B promoted) survive (run as B)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T2: C deletes their own account. C's data goes AND the sole-member
-- pair Q goes with its match and streak — but B's data (from T1) is
-- untouched, proving a caller can never delete another user's data.
-- ---------------------------------------------------------------------------
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"66666666-6666-6666-6666-666666666666","role":"authenticated"}', true);
do $$
declare
    v_count int;
begin
    perform public.delete_my_account();

    select count(*) into v_count from public.profiles where id = '66666666-6666-6666-6666-666666666666';
    if v_count <> 0 then raise exception 'FAIL T2: C profile still exists'; end if;
    select count(*) into v_count from public.pairs where id = '47474747-4747-4747-4747-474747474747';
    if v_count <> 0 then raise exception 'FAIL T2: sole-member pair Q still exists'; end if;
    select count(*) into v_count from public.matches where pair_id = '47474747-4747-4747-4747-474747474747';
    if v_count <> 0 then raise exception 'FAIL T2: Q match survived the pair delete'; end if;
    select count(*) into v_count from public.streaks where pair_id = '47474747-4747-4747-4747-474747474747';
    if v_count <> 0 then raise exception 'FAIL T2: Q streak survived the pair delete'; end if;

    raise notice 'PASS T2a: C deleted own data + sole pair Q (run as C)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- T2b runs as B: B must be completely untouched by C's deletion.
-- (Same harness rule as T1b — run as C, B's rows are invisible.)
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"55555555-5555-5555-5555-555555555555","role":"authenticated"}', true);
do $$
declare
    v_count int;
begin
    -- B (the other user) is completely untouched by C's deletion.
    select count(*) into v_count from public.profiles where id = '55555555-5555-5555-5555-555555555555';
    if v_count <> 1 then raise exception 'FAIL T2: C deletion removed B profile'; end if;
    select count(*) into v_count from public.pairs where id = '45454545-4545-4545-4545-454545454545';
    if v_count <> 1 then raise exception 'FAIL T2: C deletion removed pair P'; end if;
    select count(*) into v_count from public.messages where sender_id = '55555555-5555-5555-5555-555555555555';
    if v_count <> 1 then raise exception 'FAIL T2: C deletion removed B message'; end if;

    raise notice 'PASS T2b: B untouched by C deletion, no cross-user delete (run as B)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T3: unauthenticated call fails (no jwt claims -> auth.uid() is null).
-- ---------------------------------------------------------------------------
set role authenticated;
do $$
declare
    v_failed boolean := false;
begin
    begin
        perform public.delete_my_account();
    exception when others then
        v_failed := true;
        if sqlerrm not like '%not_authenticated%' then
            raise exception 'FAIL T3: unauthenticated call rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T3: unauthenticated delete_my_account succeeded';
    end if;
    raise notice 'PASS T3: unauthenticated delete_my_account rejected (not_authenticated)';
end $$;
reset role;

-- ---------------------------------------------------------------------------
-- T4: deleting twice is safe — a second call by an already-deleted
-- user (A) is a no-op success, not an error.
-- ---------------------------------------------------------------------------
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"44444444-4444-4444-4444-444444444444","role":"authenticated"}', true);
do $$
begin
    perform public.delete_my_account();
    raise notice 'PASS T4: second delete_my_account by an already-deleted user is a no-op success';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- TEARDOWN (runs as postgres): remove all test data.
-- ---------------------------------------------------------------------------
do $$
begin
    delete from public.hearts_transactions where pair_id = '45454545-4545-4545-4545-454545454545';
    delete from public.messages where pair_id = '45454545-4545-4545-4545-454545454545';
    delete from public.moves where pair_id = '45454545-4545-4545-4545-454545454545';
    delete from public.matches where pair_id = '45454545-4545-4545-4545-454545454545';
    delete from public.notes where pair_id = '45454545-4545-4545-4545-454545454545';
    delete from public.streaks where pair_id = '45454545-4545-4545-4545-454545454545';
    delete from public.pairs where id = '45454545-4545-4545-4545-454545454545';
    delete from public.profiles where id = '55555555-5555-5555-5555-555555555555';
    delete from public.daily_challenges where id = 'ph5-seed';
    raise notice 'TEARDOWN done: Phase 5 test data removed';
end $$;
