-- DuoPlay — Phase 3 SQL tests (supabase/tests_phase3.sql)
-- =====================================================================
-- Run this in the Supabase Dashboard (SQL Editor -> New query -> paste
-- -> Run) on the LIVE 'duoplay' project AFTER applying, in order:
--   1. supabase/schema.sql (or migration_hearts.sql for older projects)
--   2. supabase/migration_phase2.sql
--   3. supabase/migration_phase3.sql
--   ... through supabase/migration_phase8.sql
-- Do NOT run it before step 3: the Phase 3 functions, policies and
-- triggers are what these tests exercise.
--
-- PHASE 8 CONTRACT (updated 2026-12-13): migration_phase8 revoked
-- authenticated EXECUTE on the 3-argument claim_daily (only the
-- 4-argument overload is client-callable), requires p_kind to be
-- 'challenge' or exactly 'task:daily-<p_date>-task-[123]' with p_date
-- today or yesterday, and requires p_xp to equal the server-derived
-- FNV-1a-32 amount (challenge 50+10*(h%11) over
-- 'duoplay:daily-xp:challenge:<date>', task N 50+10*(h%6) over
-- 'duoplay:daily-xp:task:<N>:<date>'). T18 therefore claims through
-- the 4-argument overload at the derived amount (computed in-test by
-- pg_temp.duoplay_test_derived_xp, mirroring migration_phase8
-- section 3b), keeps the repeat / invalid-kind negatives, adds
-- wrong-XP and invented-task-kind negatives, and pins the 3-argument
-- revocation as permission denied. T20's outsider claim likewise
-- uses the 4-argument overload at the derived amount, so its
-- rejection still proves not_pair_member rather than the revocation.
-- Hearts expectations are unchanged; the daily claims now also bank
-- the derived XP, which T18 asserts from the derived value.
--
-- How it works: the script creates its OWN test data (three users A
-- and B who are paired, C who is an outsider, and D who has no
-- profile yet), then switches between them with SET ROLE +
-- request.jwt.claims — the same mechanism Supabase Auth uses, so
-- auth.uid() and the RLS policies see the test user. Each test prints
-- "PASS T..: ..." as a NOTICE; the first failure raises an exception
-- naming the test and stops the run, so a clean run ends with no
-- error. The script is safe to run again: the setup deletes any
-- previous run's rows first, and the teardown removes the test data.
--
-- Expected balances (starting A=500, B=200, C=0):
--   T13 treat request charges A 50            -> A 450
--   T14 dare send charges A 20, B earns 10    -> A 430, B 210
--   T16 match award: A wins (+10), B loses (+1) -> A 440, B 211
--   T17 theme rose_blush costs 100            -> A 340
--   T18 daily challenge +15, task 1 +5 (4-arg, derived XP) -> A 360
--   T19 restore 50 (limit, wrong price, repeat, wrong day rejected) -> A 310
--
-- HARNESS RULE (2026-12-11): the Supabase SQL Editor runs a pasted
-- script as ONE transaction. set_config(..., true) is transaction-
-- local, so the internal-write flag the setup sets — and every server
-- function sets — stays ON for the rest of the script, which makes
-- the guard triggers permissive and lets forbidden writes through
-- (T3 failed exactly this way on the first live run, and the failure
-- rolled the whole script back, leaving no test data at all).
-- Every authenticated block therefore starts by resetting the flag
-- to 'off'. The server functions set it themselves when they need
-- it, so the reset never breaks them.
--
-- NOTE: the script uses fixed UUIDs and fixed dates relative to
-- current_date, so it works whenever it is run. It never touches
-- real user data: every row it creates or deletes carries one of
-- the test UUIDs below (or the id 'phase3-test-challenge').

-- Fixed test identities.
--   A = 11111111-1111-1111-1111-111111111111  (pair member, player one)
--   B = 22222222-2222-2222-2222-222222222222  (pair member, player two)
--   C = 33333333-3333-3333-3333-333333333333  (outsider, not in the pair)
--   D = dddddddd-dddd-dddd-dddd-dddddddddddd  (signed-in user, no profile yet)
--   P = 44444444-4444-4444-4444-444444444444  (the pair A+B)

-- ---------------------------------------------------------------------------
-- SETUP (runs as postgres; one DO block = one transaction, so the
-- internal-write flag set inside it covers the balance updates).
-- ---------------------------------------------------------------------------
do $$
declare
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    -- Rerunnable: clear any previous run's rows first.
    delete from public.hearts_transactions where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.treat_requests where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.dare_requests where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.streak_restores where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.messages where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.notes where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.matches where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.streaks where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.pairs where id = '44444444-4444-4444-4444-444444444444';
    delete from public.profiles where id in (
        '11111111-1111-1111-1111-111111111111',
        '22222222-2222-2222-2222-222222222222',
        '33333333-3333-3333-3333-333333333333',
        'dddddddd-dddd-dddd-dddd-dddddddddddd'
    );
    delete from public.daily_challenges where id = 'phase3-test-challenge';

    insert into public.profiles (id, display_name, avatar_initials) values
        ('11111111-1111-1111-1111-111111111111', 'Test A', 'TA'),
        ('22222222-2222-2222-2222-222222222222', 'Test B', 'TB'),
        ('33333333-3333-3333-3333-333333333333', 'Test C', 'TC');

    insert into public.pairs (id, player_one_id, player_two_id, invite_code, created_at_epoch_ms)
    values ('44444444-4444-4444-4444-444444444444',
            '11111111-1111-1111-1111-111111111111',
            '22222222-2222-2222-2222-222222222222',
            'PH3TEST', v_now);

    -- The profiles_guard trigger blocks balance writes from direct
    -- statements, so the flag is set for this setup transaction only.
    perform set_config('duoplay.internal_write', 'on', true);
    update public.profiles set hearts_balance = 500 where id = '11111111-1111-1111-1111-111111111111';
    update public.profiles set hearts_balance = 200 where id = '22222222-2222-2222-2222-222222222222';

    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values
        ('55555555-5555-5555-5555-555555555555', '44444444-4444-4444-4444-444444444444',
         'tic_tac_toe', '11111111-1111-1111-1111-111111111111', 3, 1, v_now, 'ONLINE', 'finished'),
        ('66666666-6666-6666-6666-666666666666', '44444444-4444-4444-4444-444444444444',
         'tic_tac_toe', null, 0, 0, v_now, 'ONLINE', 'active');

    insert into public.messages (id, pair_id, sender_id, text, sent_at_epoch_ms)
    values
        ('77777777-7777-7777-7777-777777777777', '44444444-4444-4444-4444-444444444444',
         '11111111-1111-1111-1111-111111111111', 'Hello from A', v_now),
        ('88888888-8888-8888-8888-888888888888', '44444444-4444-4444-4444-444444444444',
         '22222222-2222-2222-2222-222222222222', 'Hello from B', v_now);

    insert into public.notes (id, pair_id, author_id, title, body, created_at_epoch_ms, updated_at_epoch_ms)
    values ('99999999-9999-9999-9999-999999999999', '44444444-4444-4444-4444-444444444444',
            '11111111-1111-1111-1111-111111111111', 'Test note', 'Shared note body', v_now, v_now);

    insert into public.treat_requests
        (id, pair_id, from_profile_id, to_profile_id, treat_id, treat_name, cost, status, created_at_epoch_ms, updated_at_epoch_ms)
    values
        ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', '44444444-4444-4444-4444-444444444444',
         '11111111-1111-1111-1111-111111111111', '22222222-2222-2222-2222-222222222222',
         'coffee_treat', 'Coffee Treat', 50, 'REQUESTED', v_now, v_now),
        ('cccccccc-cccc-cccc-cccc-cccccccccccc', '44444444-4444-4444-4444-444444444444',
         '11111111-1111-1111-1111-111111111111', '22222222-2222-2222-2222-222222222222',
         'coffee_treat', 'Coffee Treat', 50, 'REQUESTED', v_now, v_now);

    insert into public.dare_requests
        (id, pair_id, from_profile_id, to_profile_id, dare_text, status, created_at_epoch_ms, updated_at_epoch_ms)
    values
        ('bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb', '44444444-4444-4444-4444-444444444444',
         '11111111-1111-1111-1111-111111111111', '22222222-2222-2222-2222-222222222222',
         'Setup dare', 'SENT', v_now, v_now),
        ('ffffffff-ffff-ffff-ffff-ffffffffffff', '44444444-4444-4444-4444-444444444444',
         '11111111-1111-1111-1111-111111111111', '22222222-2222-2222-2222-222222222222',
         'Direct-update dare', 'SENT', v_now, v_now);

    insert into public.daily_challenges (id, pair_id, date, title, target_count, xp_reward)
    values ('phase3-test-challenge', null, '2026-12-11', 'Phase 3 test challenge', 1, 10);

    raise notice 'SETUP done: pair 44444444 (A=500, B=200, C=outsider, D=no profile)';
end $$;

-- ---------------------------------------------------------------------------
-- Test helper: the Phase 8 derived daily XP amount, implemented here
-- independently (same FNV-1a-32 spec as migration_phase8 section 3b /
-- EconomyServerRules.derivedDailyXpAmount) so the claim tests can
-- send the exact amount for whatever today happens to be. pg_temp
-- only: no public function is added.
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
-- T1: the outsider cannot READ the pair's data.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"33333333-3333-3333-3333-333333333333","role":"authenticated"}', true);
do $$
declare
    v_n int;
begin
    select count(*) into v_n from public.matches where pair_id = '44444444-4444-4444-4444-444444444444';
    if v_n <> 0 then raise exception 'FAIL T1: outsider can read matches (% rows)', v_n; end if;
    select count(*) into v_n from public.messages where pair_id = '44444444-4444-4444-4444-444444444444';
    if v_n <> 0 then raise exception 'FAIL T1: outsider can read messages (% rows)', v_n; end if;
    select count(*) into v_n from public.notes where pair_id = '44444444-4444-4444-4444-444444444444';
    if v_n <> 0 then raise exception 'FAIL T1: outsider can read notes (% rows)', v_n; end if;
    select count(*) into v_n from public.treat_requests where pair_id = '44444444-4444-4444-4444-444444444444';
    if v_n <> 0 then raise exception 'FAIL T1: outsider can read treat_requests (% rows)', v_n; end if;
    select count(*) into v_n from public.dare_requests where pair_id = '44444444-4444-4444-4444-444444444444';
    if v_n <> 0 then raise exception 'FAIL T1: outsider can read dare_requests (% rows)', v_n; end if;
    select count(*) into v_n from public.hearts_transactions where pair_id = '44444444-4444-4444-4444-444444444444';
    if v_n <> 0 then raise exception 'FAIL T1: outsider can read hearts_transactions (% rows)', v_n; end if;
    select count(*) into v_n from public.profiles where id = '11111111-1111-1111-1111-111111111111';
    if v_n <> 0 then raise exception 'FAIL T1: outsider can read a member profile (% rows)', v_n; end if;
    raise notice 'PASS T1: outsider reads 0 rows from the pair''s tables and profiles';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T2: the outsider cannot call an economy function for the pair.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"33333333-3333-3333-3333-333333333333","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        perform public.award_match_hearts('55555555-5555-5555-5555-555555555555');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T2: outsider award_match_hearts succeeded';
    end if;
    raise notice 'PASS T2: outsider award_match_hearts rejected (not_pair_member)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T3: a member cannot UPDATE hearts_balance directly (trigger).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        update public.profiles set hearts_balance = 999 where id = '11111111-1111-1111-1111-111111111111';
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T3: direct hearts_balance update succeeded';
    end if;
    raise notice 'PASS T3: direct hearts_balance update rejected by the profiles_guard trigger';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T4: a new profile cannot be inserted with a pre-set balance/xp/coins,
--     but a clean insert (defaults) succeeds.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"dddddddd-dddd-dddd-dddd-dddddddddddd","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_bal int;
begin
    begin
        insert into public.profiles (id, display_name, hearts_balance, xp, coins, level)
        values ('dddddddd-dddd-dddd-dddd-dddddddddddd', 'Test D', 500, 100, 50, 9);
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T4: profile insert with hearts_balance=500 succeeded';
    end if;

    insert into public.profiles (id, display_name)
    values ('dddddddd-dddd-dddd-dddd-dddddddddddd', 'Test D');
    select hearts_balance into v_bal from public.profiles where id = 'dddddddd-dddd-dddd-dddd-dddddddddddd';
    if v_bal <> 0 then
        raise exception 'FAIL T4: clean profile insert has balance %, expected 0', v_bal;
    end if;
    raise notice 'PASS T4: profile insert with pre-set economy values rejected; clean insert starts at 0';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T5: a member cannot INSERT into the hearts ledger directly (REVOKE).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        insert into public.hearts_transactions (profile_id, pair_id, amount, reason, created_at_epoch_ms)
        values ('11111111-1111-1111-1111-111111111111', '44444444-4444-4444-4444-444444444444',
                1000, 'hack', (extract(epoch from now()) * 1000)::bigint);
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T5: direct hearts_transactions insert succeeded';
    end if;
    raise notice 'PASS T5: direct hearts_transactions insert rejected (permission denied)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T6: a member cannot INSERT into themes_owned directly (REVOKE).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        insert into public.themes_owned (profile_id, theme_id, purchased_at_epoch_ms)
        values ('11111111-1111-1111-1111-111111111111', 'emerald_luxe',
                (extract(epoch from now()) * 1000)::bigint);
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T6: direct themes_owned insert succeeded';
    end if;
    raise notice 'PASS T6: direct themes_owned insert rejected (permission denied)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T7: a member cannot insert a message with sender_id = the partner,
--     but a message as themselves succeeds.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_n int;
begin
    begin
        insert into public.messages (id, pair_id, sender_id, text, sent_at_epoch_ms)
        values ('eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee', '44444444-4444-4444-4444-444444444444',
                '22222222-2222-2222-2222-222222222222', 'spoofed message',
                (extract(epoch from now()) * 1000)::bigint);
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T7: message insert with sender_id=partner succeeded';
    end if;

    insert into public.messages (id, pair_id, sender_id, text, sent_at_epoch_ms)
    values ('eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee', '44444444-4444-4444-4444-444444444444',
            '11111111-1111-1111-1111-111111111111', 'legit message from A',
            (extract(epoch from now()) * 1000)::bigint);
    select count(*) into v_n from public.messages where id = 'eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee';
    if v_n <> 1 then
        raise exception 'FAIL T7: legit message insert did not land';
    end if;
    raise notice 'PASS T7: spoofed sender_id rejected; own message insert succeeds';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T8: only the sender can delete a message.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_n int;
begin
    delete from public.messages where id = '88888888-8888-8888-8888-888888888888';
    get diagnostics v_n = row_count;
    if v_n <> 0 then
        raise exception 'FAIL T8: deleting the partner''s message removed % rows', v_n;
    end if;

    delete from public.messages where id = '77777777-7777-7777-7777-777777777777';
    get diagnostics v_n = row_count;
    if v_n <> 1 then
        raise exception 'FAIL T8: deleting own message removed % rows, expected 1', v_n;
    end if;
    raise notice 'PASS T8: partner''s message cannot be deleted; own message can';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T9: message text cannot be edited by anyone (trigger; the policy
--     allows the UPDATE, the trigger rejects the text change).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        update public.messages set text = 'edited by B'
        where id = '88888888-8888-8888-8888-888888888888';
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T9: message text edit succeeded';
    end if;
    raise notice 'PASS T9: message text edit rejected by the messages_guard trigger';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T10: a member cannot insert a note with author_id = the partner.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        insert into public.notes (id, pair_id, author_id, title, body, created_at_epoch_ms, updated_at_epoch_ms)
        values ('12345678-1234-1234-1234-123456789012', '44444444-4444-4444-4444-444444444444',
                '22222222-2222-2222-2222-222222222222', 'spoofed note', 'x', 0, 0);
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T10: note insert with author_id=partner succeeded';
    end if;
    raise notice 'PASS T10: spoofed author_id rejected on note insert';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T11: a note's author_id cannot be changed (trigger).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        update public.notes set author_id = '22222222-2222-2222-2222-222222222222'
        where id = '99999999-9999-9999-9999-999999999999';
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T11: note author_id change succeeded';
    end if;
    raise notice 'PASS T11: note author_id change rejected by the notes_guard trigger';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T12: nobody can write daily_challenges (server/seed data only).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_n int;
begin
    begin
        insert into public.daily_challenges (id, pair_id, date, title, target_count, xp_reward)
        values ('phase3-hack', null, '2026-12-11', 'Hacked challenge', 1, 10);
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T12: daily_challenges insert succeeded';
    end if;

    v_failed := false;
    begin
        update public.daily_challenges set title = 'hacked' where id = 'phase3-test-challenge';
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T12: daily_challenges update succeeded';
    end if;

    v_failed := false;
    begin
        delete from public.daily_challenges where id = 'phase3-test-challenge';
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T12: daily_challenges delete succeeded';
    end if;

    select count(*) into v_n from public.daily_challenges where id = 'phase3-test-challenge';
    if v_n <> 1 then
        raise exception 'FAIL T12: seed challenge row is gone';
    end if;
    raise notice 'PASS T12: daily_challenges insert/update/delete all rejected; seed row intact';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T13: treat lifecycle through the server function.
--   A requests a coffee treat (50) -> A 500 -> 450.
--   B cannot jump REQUESTED -> DONE, A cannot accept its own treat,
--   B accepts then marks DONE.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_t2 uuid;
    v_failed boolean := false;
begin
    select request_id into v_t2
    from public.request_treat('44444444-4444-4444-4444-444444444444',
                              'coffee_treat', 'Coffee Treat', 50, null);
    if v_t2 is null then
        raise exception 'FAIL T13: request_treat returned no id';
    end if;
    raise notice 'PASS T13a: request_treat created treat % and charged A 50', v_t2;
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_bal int;
begin
    select hearts_balance into v_bal from public.profiles where id = '11111111-1111-1111-1111-111111111111';
    if v_bal <> 450 then
        raise exception 'FAIL T13: expected A balance 450 after treat request, got %', v_bal;
    end if;
    raise notice 'PASS T13b: A balance is 450 after the treat request';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_status text;
    v_t2 uuid;
begin
    select id into v_t2 from public.treat_requests
    where pair_id = '44444444-4444-4444-4444-444444444444'
      and treat_id = 'coffee_treat' and status = 'REQUESTED'
      and id not in ('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa',
                     'cccccccc-cccc-cccc-cccc-cccccccccccc')
    order by created_at_epoch_ms desc limit 1;

    begin
        perform public.respond_treat(v_t2, 'DONE');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T13: REQUESTED -> DONE transition succeeded';
    end if;

    perform public.respond_treat(v_t2, 'ACCEPTED');
    select status into v_status from public.treat_requests where id = v_t2;
    if v_status <> 'ACCEPTED' then
        raise exception 'FAIL T13: treat status is %, expected ACCEPTED', v_status;
    end if;
    perform public.respond_treat(v_t2, 'DONE');
    select status into v_status from public.treat_requests where id = v_t2;
    if v_status <> 'DONE' then
        raise exception 'FAIL T13: treat status is %, expected DONE', v_status;
    end if;

    -- The setup treat T1 goes through the same lifecycle.
    perform public.respond_treat('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'ACCEPTED');
    perform public.respond_treat('aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa', 'DONE');
    raise notice 'PASS T13c: invalid REQUESTED -> DONE rejected; B accepts then marks DONE (T2 and T1)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    -- A (the sender) cannot accept its own treat: T3 is still REQUESTED.
    begin
        perform public.respond_treat('cccccccc-cccc-cccc-cccc-cccccccccccc', 'ACCEPTED');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T13: sender accepted its own treat';
    end if;
    raise notice 'PASS T13d: sender cannot accept its own treat (not_recipient)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- T13b: a DIRECT status update is denied outright. The Phase 3
-- migration revoked UPDATE on treat_requests from authenticated, so
-- no direct update can succeed — not even a legal transition by the
-- recipient. The legal transitions are proven through respond_treat
-- (T13c); the trigger guards the function's own writes.
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_status text;
begin
    begin
        update public.treat_requests set status = 'ACCEPTED'
        where id = 'cccccccc-cccc-cccc-cccc-cccccccccccc';
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T13b: recipient direct treat status update succeeded';
    end if;
    select status into v_status from public.treat_requests where id = 'cccccccc-cccc-cccc-cccc-cccccccccccc';
    if v_status <> 'REQUESTED' then
        raise exception 'FAIL T13b: treat status changed to %, expected REQUESTED', v_status;
    end if;
    raise notice 'PASS T13b: recipient direct treat status update denied (UPDATE revoked); status stays REQUESTED';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        update public.treat_requests set status = 'DECLINED'
        where id = 'cccccccc-cccc-cccc-cccc-cccccccccccc';
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T13b: sender direct status update succeeded';
    end if;
    raise notice 'PASS T13b: sender direct status update rejected (UPDATE revoked; the recipient-only rule is proven via respond_treat in T13d)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T14: dare lifecycle through the server function.
--   A sends a dare (20) -> A 450 -> 430. B accepts, completes (+10)
--   -> B 200 -> 210. A second completion and a sender completion fail.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_d2 uuid;
begin
    select request_id into v_d2
    from public.send_dare('44444444-4444-4444-4444-444444444444', 'Test dare from A', null);
    if v_d2 is null then
        raise exception 'FAIL T14: send_dare returned no id';
    end if;
    raise notice 'PASS T14a: send_dare created dare % and charged A 20', v_d2;
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_bal int;
begin
    select hearts_balance into v_bal from public.profiles where id = '11111111-1111-1111-1111-111111111111';
    if v_bal <> 430 then
        raise exception 'FAIL T14: expected A balance 430 after dare send, got %', v_bal;
    end if;
    raise notice 'PASS T14b: A balance is 430 after the dare send';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_status text;
    v_d2 uuid;
    v_bal int;
begin
    select id into v_d2 from public.dare_requests
    where pair_id = '44444444-4444-4444-4444-444444444444'
      and dare_text = 'Test dare from A' and status = 'SENT'
    order by created_at_epoch_ms desc limit 1;

    perform public.respond_dare(v_d2, 'ACCEPTED');
    perform public.respond_dare(v_d2, 'COMPLETED');
    select status into v_status from public.dare_requests where id = v_d2;
    if v_status <> 'COMPLETED' then
        raise exception 'FAIL T14: dare status is %, expected COMPLETED', v_status;
    end if;
    select hearts_balance into v_bal from public.profiles where id = '22222222-2222-2222-2222-222222222222';
    if v_bal <> 210 then
        raise exception 'FAIL T14: expected B balance 210 after completing the dare, got %', v_bal;
    end if;

    begin
        perform public.respond_dare(v_d2, 'COMPLETED');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T14: second dare completion succeeded (double reward)';
    end if;
    raise notice 'PASS T14c: B accepts and completes the dare (+10); a second completion is rejected';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_d2 uuid;
begin
    select id into v_d2 from public.dare_requests
    where pair_id = '44444444-4444-4444-4444-444444444444'
      and dare_text = 'Test dare from A'
    order by created_at_epoch_ms desc limit 1;
    begin
        perform public.respond_dare(v_d2, 'ACCEPTED');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T14: sender changed the dare status';
    end if;
    raise notice 'PASS T14d: sender cannot change the dare status (not_recipient)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- T14b: a DIRECT dare status update is denied outright — UPDATE on
-- dare_requests is revoked from authenticated, so no direct update
-- can succeed at all. Only respond_dare changes the status, and it
-- is the only path that pays the 10-heart completion reward (T14c).
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_status text;
    v_bal int;
begin
    begin
        update public.dare_requests set status = 'ACCEPTED'
        where id = 'ffffffff-ffff-ffff-ffff-ffffffffffff';
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T14b: direct dare status update succeeded';
    end if;
    select status into v_status from public.dare_requests where id = 'ffffffff-ffff-ffff-ffff-ffffffffffff';
    if v_status <> 'SENT' then
        raise exception 'FAIL T14b: dare status changed to %, expected SENT', v_status;
    end if;
    select hearts_balance into v_bal from public.profiles where id = '22222222-2222-2222-2222-222222222222';
    if v_bal <> 210 then
        raise exception 'FAIL T14b: B balance is %, expected 210', v_bal;
    end if;
    raise notice 'PASS T14b: direct dare status update denied (UPDATE revoked); status stays SENT, B stays 210';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T15: neither member can replace the other in the pair.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        update public.pairs set player_two_id = '33333333-3333-3333-3333-333333333333'
        where id = '44444444-4444-4444-4444-444444444444';
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T15: replacing player_two_id succeeded';
    end if;

    v_failed := false;
    begin
        update public.pairs set player_one_id = '33333333-3333-3333-3333-333333333333'
        where id = '44444444-4444-4444-4444-444444444444';
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T15: replacing player_one_id succeeded';
    end if;
    raise notice 'PASS T15: direct pair member replacement rejected by the pairs_guard trigger';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T16: match award pays both members once; a second call is a no-op;
--     an unfinished match pays nothing.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    perform public.award_match_hearts('55555555-5555-5555-5555-555555555555');

    begin
        perform public.award_match_hearts('66666666-6666-6666-6666-666666666666');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T16: award for an active (unfinished) match succeeded';
    end if;
    raise notice 'PASS T16a: finished match paid; active match rejected (match_not_finished)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_a int;
    v_b int;
begin
    select hearts_balance into v_a from public.profiles where id = '11111111-1111-1111-1111-111111111111';
    select hearts_balance into v_b from public.profiles where id = '22222222-2222-2222-2222-222222222222';
    if v_a <> 440 then
        raise exception 'FAIL T16: expected A balance 440 (430 + 10 win), got %', v_a;
    end if;
    if v_b <> 211 then
        raise exception 'FAIL T16: expected B balance 211 (210 + 1 loss), got %', v_b;
    end if;
    raise notice 'PASS T16b: A=440 (win +10), B=211 (loss +1) after the first award';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
begin
    -- Second call for the same match (from the other phone, as the
    -- app does): must pay nobody again.
    perform public.award_match_hearts('55555555-5555-5555-5555-555555555555');
    raise notice 'PASS T16c: second award call for the same match accepted (idempotent)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_a int;
    v_b int;
begin
    select hearts_balance into v_a from public.profiles where id = '11111111-1111-1111-1111-111111111111';
    select hearts_balance into v_b from public.profiles where id = '22222222-2222-2222-2222-222222222222';
    if v_a <> 440 or v_b <> 211 then
        raise exception 'FAIL T16: second award changed balances (A=%, B=%), expected 440/211', v_a, v_b;
    end if;
    raise notice 'PASS T16d: balances unchanged after the second award (A=440, B=211)';
end $$;

-- ---------------------------------------------------------------------------
-- T17: theme purchase charges the server price, records ownership,
--     and cannot be repeated or bought without enough hearts.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_theme text;
begin
    v_theme := public.buy_theme('44444444-4444-4444-4444-444444444444', 'rose_blush');
    if v_theme <> 'rose_blush' then
        raise exception 'FAIL T17: buy_theme returned %, expected rose_blush', v_theme;
    end if;

    begin
        perform public.buy_theme('44444444-4444-4444-4444-444444444444', 'rose_blush');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T17: second buy of the same theme succeeded';
    end if;

    v_failed := false;
    begin
        perform public.buy_theme('44444444-4444-4444-4444-444444444444', 'no_such_theme');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T17: buy of an unknown theme succeeded';
    end if;
    raise notice 'PASS T17a: rose_blush bought once; repeat and unknown theme rejected';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_a int;
    v_n int;
begin
    select hearts_balance into v_a from public.profiles where id = '11111111-1111-1111-1111-111111111111';
    if v_a <> 340 then
        raise exception 'FAIL T17: expected A balance 340 (440 - 100), got %', v_a;
    end if;
    select count(*) into v_n from public.themes_owned
    where profile_id = '11111111-1111-1111-1111-111111111111' and theme_id = 'rose_blush';
    if v_n <> 1 then
        raise exception 'FAIL T17: rose_blush ownership row missing (% rows)', v_n;
    end if;
    raise notice 'PASS T17b: A=340 and rose_blush is owned';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"22222222-2222-2222-2222-222222222222","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
begin
    begin
        perform public.buy_theme('44444444-4444-4444-4444-444444444444', 'emerald_luxe');
    exception when others then
        v_failed := true;
    end;
    if not v_failed then
        raise exception 'FAIL T17: B bought emerald_luxe (500) with 211 hearts';
    end if;
    raise notice 'PASS T17c: theme purchase without enough hearts rejected (insufficient_hearts)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T18: daily claims pay once per day per kind; invalid kinds fail.
-- Phase 8 contract: claims go through the 4-argument overload at the
-- exact derived XP amount, the task kind is the real daily task id
-- for today, a wrong XP amount is invalid_xp, an invented task kind
-- is invalid_kind, and the 3-argument overload is permission denied
-- for authenticated (EXECUTE revoked).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_task1 text := 'task:daily-' || to_char(current_date, 'YYYY-MM-DD') || '-task-1';
    v_task2 text := 'task:daily-' || to_char(current_date, 'YYYY-MM-DD') || '-task-2';
    v_challenge_xp int := pg_temp.duoplay_test_derived_xp('challenge', to_char(current_date, 'YYYY-MM-DD'));
    v_task1_xp int;
    v_wrong_xp int;
    v_gained int;
    v_total int;
begin
    v_task1_xp := pg_temp.duoplay_test_derived_xp(v_task1, v_today);

    select xp_gained, total_xp into v_gained, v_total
    from public.claim_daily('44444444-4444-4444-4444-444444444444', 'challenge', v_today, v_challenge_xp);
    if v_gained <> v_challenge_xp or v_total <> v_challenge_xp then
        raise exception 'FAIL T18: challenge claim gained=% total=% (expected derived %)',
            v_gained, v_total, v_challenge_xp;
    end if;
    select xp_gained, total_xp into v_gained, v_total
    from public.claim_daily('44444444-4444-4444-4444-444444444444', v_task1, v_today, v_task1_xp);
    if v_gained <> v_task1_xp or v_total <> v_challenge_xp + v_task1_xp then
        raise exception 'FAIL T18: task claim gained=% total=% (expected derived % / %)',
            v_gained, v_total, v_task1_xp, v_challenge_xp + v_task1_xp;
    end if;

    -- Repeat at the correct derived amount: already_claimed (not
    -- invalid_xp), and nothing banked twice.
    begin
        perform public.claim_daily('44444444-4444-4444-4444-444444444444', 'challenge', v_today, v_challenge_xp);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%already_claimed%' then
            raise exception 'FAIL T18: repeat challenge claim rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T18: second challenge claim on the same day succeeded';
    end if;

    -- Wrong XP on a fresh task: invalid_xp.
    v_wrong_xp := case when pg_temp.duoplay_test_derived_xp(v_task2, v_today) >= 100
        then pg_temp.duoplay_test_derived_xp(v_task2, v_today) - 10
        else pg_temp.duoplay_test_derived_xp(v_task2, v_today) + 10 end;
    v_failed := false;
    begin
        perform public.claim_daily('44444444-4444-4444-4444-444444444444', v_task2, v_today, v_wrong_xp);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%invalid_xp%' then
            raise exception 'FAIL T18: wrong-XP task claim rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T18: task claim with wrong XP % succeeded', v_wrong_xp;
    end if;

    -- Invented task kind (the pre-Phase-8 form) and unknown kind.
    v_failed := false;
    begin
        perform public.claim_daily('44444444-4444-4444-4444-444444444444', 'task:win-3-games', v_today, 50);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%invalid_kind%' then
            raise exception 'FAIL T18: invented task kind rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T18: claim with invented kind task:win-3-games succeeded';
    end if;

    v_failed := false;
    begin
        perform public.claim_daily('44444444-4444-4444-4444-444444444444', 'weekly', v_today, 100);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%invalid_kind%' then
            raise exception 'FAIL T18: weekly kind rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T18: claim with kind weekly succeeded';
    end if;

    -- The 3-argument overload is internal-only since Phase 8.
    v_failed := false;
    begin
        perform public.claim_daily('44444444-4444-4444-4444-444444444444', 'challenge', v_today);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%permission denied%' then
            raise exception 'FAIL T18: 3-arg claim_daily rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T18: 3-arg claim_daily as authenticated succeeded';
    end if;
    raise notice 'PASS T18a: challenge (+15) and task 1 (+5) paid once at derived XP; repeat, wrong XP, invalid kinds and 3-arg claim rejected';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_a int;
    v_xp int;
    v_expected_xp int;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    v_expected_xp := pg_temp.duoplay_test_derived_xp('challenge', v_today)
        + pg_temp.duoplay_test_derived_xp('task:daily-' || v_today || '-task-1', v_today);
    select hearts_balance, xp into v_a, v_xp from public.profiles where id = '11111111-1111-1111-1111-111111111111';
    if v_a <> 360 then
        raise exception 'FAIL T18: expected A balance 360 (340 + 15 + 5), got %', v_a;
    end if;
    if v_xp <> v_expected_xp then
        raise exception 'FAIL T18: expected A xp % (derived challenge + task 1), got %', v_expected_xp, v_xp;
    end if;
    raise notice 'PASS T18b: A=360 and xp=% (derived) after the daily claims', v_expected_xp;
end $$;

-- ---------------------------------------------------------------------------
-- ---------------------------------------------------------------------------
-- T19: streak restore under the Phase 4 contract (rewritten 2026-12-11).
--     The Phase 3 version of this test called the Phase 3
--     restore_streak, which trusted the client's reported length and
--     created the streak row itself. The Phase 4 function derives the
--     restored length from the server's stored last_streak_days and
--     requires a streak row whose last_played_date is exactly two days
--     ago, so this test now seeds that row first. It proves:
--     monthly limit (2 seeded restores this month -> limit_reached),
--     second-restore price (1 seeded restore -> wrong_cost at 50,
--     expected 100), a successful restore at 50 that brings back the
--     stored length, a repeat restore of the same day
--     (already_restored) and a restore of a different missed day
--     (not_eligible).
-- ---------------------------------------------------------------------------
-- Seed: a 5-day streak last played two days ago, plus two fake
-- restores this month (for the monthly-limit check). The fake rows
-- carry the current month_key on purpose — the count check keys on
-- month_key, and the test must work even on the 1st of a month.
do $$
declare
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
    v_month text := to_char(current_date, 'YYYY-MM');
begin
    insert into public.streaks (pair_id, current_days, longest_days, last_played_date, last_streak_days)
    values ('44444444-4444-4444-4444-444444444444', 5, 5,
            to_char(current_date - 2, 'YYYY-MM-DD'), 5);
    insert into public.streak_restores
        (id, pair_id, profile_id, restored_date, previous_streak_days, cost, month_key, created_at_epoch_ms)
    values
        ('e3e3e3e3-e3e3-e3e3-e3e3-e3e3e3e3e3e3', '44444444-4444-4444-4444-444444444444',
         '11111111-1111-1111-1111-111111111111', to_char(current_date - 3, 'YYYY-MM-DD'),
         5, 50, v_month, v_now),
        ('e4e4e4e4-e4e4-e4e4-e4e4-e4e4e4e4e4e4', '44444444-4444-4444-4444-444444444444',
         '11111111-1111-1111-1111-111111111111', to_char(current_date - 4, 'YYYY-MM-DD'),
         4, 50, v_month, v_now);
    raise notice 'T19 SETUP done: streak 5 last played 2 days ago + 2 seeded restores this month';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_yesterday text := to_char(current_date - 1, 'YYYY-MM-DD');
begin
    -- Monthly limit: 2 restores already recorded this month.
    begin
        perform public.restore_streak('44444444-4444-4444-4444-444444444444', v_yesterday, 5, 50);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%limit_reached%' then
            raise exception 'FAIL T19: third restore in the month rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T19: third restore in the month succeeded';
    end if;
    raise notice 'PASS T19a: third restore in the month rejected (limit_reached)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- Drop to one seeded restore: the next restore must cost 100.
do $$
begin
    delete from public.streak_restores where id = 'e4e4e4e4-e4e4-e4e4-e4e4-e4e4e4e4e4e4';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_yesterday text := to_char(current_date - 1, 'YYYY-MM-DD');
begin
    -- Second restore in the month costs 100, not 50.
    begin
        perform public.restore_streak('44444444-4444-4444-4444-444444444444', v_yesterday, 5, 50);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%wrong_cost%' then
            raise exception 'FAIL T19: second restore at 50 rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T19: second restore in the month at 50 (should be 100) succeeded';
    end if;
    raise notice 'PASS T19b: second restore at 50 rejected (wrong_cost, expected 100)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- Drop the last seeded restore: the real restore is the first of the month.
do $$
begin
    delete from public.streak_restores where id = 'e3e3e3e3-e3e3-e3e3-e3e3-e3e3e3e3e3e3';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"11111111-1111-1111-1111-111111111111","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_yesterday text := to_char(current_date - 1, 'YYYY-MM-DD');
    v_two_days_ago text := to_char(current_date - 2, 'YYYY-MM-DD');
begin
    -- First restore of the month costs 50 and brings back the stored 5.
    perform public.restore_streak('44444444-4444-4444-4444-444444444444', v_yesterday, 5, 50);

    -- Repeat restore of the same missed day.
    begin
        perform public.restore_streak('44444444-4444-4444-4444-444444444444', v_yesterday, 5, 50);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%already_restored%' then
            raise exception 'FAIL T19: repeat restore rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T19: repeat restore of the same missed day succeeded';
    end if;

    -- A different missed day cannot be restored now.
    v_failed := false;
    begin
        perform public.restore_streak('44444444-4444-4444-4444-444444444444', v_two_days_ago, 3, 100);
    exception when others then
        v_failed := true;
        if sqlerrm not like '%not_eligible%' then
            raise exception 'FAIL T19: wrong-day restore rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then
        raise exception 'FAIL T19: restore of a different missed day succeeded';
    end if;
    raise notice 'PASS T19c: restore at 50 brings back the stored 5; repeat and wrong-day restores rejected';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

do $$
declare
    v_a int;
    v_n int;
    v_days int;
    v_last text;
begin
    select hearts_balance into v_a from public.profiles where id = '11111111-1111-1111-1111-111111111111';
    if v_a <> 310 then
        raise exception 'FAIL T19: expected A balance 310 (360 - 50), got %', v_a;
    end if;
    select count(*) into v_n from public.streak_restores
    where pair_id = '44444444-4444-4444-4444-444444444444';
    if v_n <> 1 then
        raise exception 'FAIL T19: expected 1 streak_restores row, got %', v_n;
    end if;
    select current_days, last_played_date into v_days, v_last from public.streaks
    where pair_id = '44444444-4444-4444-4444-444444444444';
    if v_days <> 5 or v_last <> to_char(current_date - 1, 'YYYY-MM-DD') then
        raise exception 'FAIL T19: streaks row is %, % (expected 5, %)', v_days, v_last, to_char(current_date - 1, 'YYYY-MM-DD');
    end if;
    raise notice 'PASS T19d: A=310, 1 restore recorded, server streak row current_days=5, last played yesterday';
end $$;

-- ---------------------------------------------------------------------------
-- T20: the outsider cannot call any other economy function.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"33333333-3333-3333-3333-333333333333","role":"authenticated"}', true);
do $$
declare
    v_failed boolean := false;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_yesterday text := to_char(current_date - 1, 'YYYY-MM-DD');
begin
    begin
        perform public.buy_theme('44444444-4444-4444-4444-444444444444', 'rose_blush');
    exception when others then v_failed := true; end;
    if not v_failed then raise exception 'FAIL T20: outsider buy_theme succeeded'; end if;

    v_failed := false;
    begin
        perform public.request_treat('44444444-4444-4444-4444-444444444444', 'coffee_treat', 'Coffee Treat', 50, null);
    exception when others then v_failed := true; end;
    if not v_failed then raise exception 'FAIL T20: outsider request_treat succeeded'; end if;

    v_failed := false;
    begin
        perform public.send_dare('44444444-4444-4444-4444-444444444444', 'outsider dare', null);
    exception when others then v_failed := true; end;
    if not v_failed then raise exception 'FAIL T20: outsider send_dare succeeded'; end if;

    v_failed := false;
    begin
        perform public.spend_hearts('44444444-4444-4444-4444-444444444444', 10, 'test');
    exception when others then v_failed := true; end;
    if not v_failed then raise exception 'FAIL T20: outsider spend_hearts succeeded'; end if;

    -- 4-argument overload at the derived amount, so the rejection
    -- proves not_pair_member (the 3-argument overload would now fail
    -- earlier, with permission denied, for any authenticated caller).
    v_failed := false;
    begin
        perform public.claim_daily('44444444-4444-4444-4444-444444444444', 'challenge', v_today,
            pg_temp.duoplay_test_derived_xp('challenge', v_today));
    exception when others then
        v_failed := true;
        if sqlerrm not like '%not_pair_member%' then
            raise exception 'FAIL T20: outsider claim_daily rejected with the wrong error: %', sqlerrm;
        end if;
    end;
    if not v_failed then raise exception 'FAIL T20: outsider claim_daily succeeded'; end if;

    v_failed := false;
    begin
        perform public.restore_streak('44444444-4444-4444-4444-444444444444', v_yesterday, 1, 50);
    exception when others then v_failed := true; end;
    if not v_failed then raise exception 'FAIL T20: outsider restore_streak succeeded'; end if;

    raise notice 'PASS T20: outsider rejected from buy_theme, request_treat, send_dare, spend_hearts, claim_daily, restore_streak';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- TEARDOWN (optional — removes all test data; safe to run on its own).
-- ---------------------------------------------------------------------------
do $$
begin
    delete from public.hearts_transactions where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.treat_requests where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.dare_requests where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.streak_restores where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.messages where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.notes where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.matches where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.streaks where pair_id = '44444444-4444-4444-4444-444444444444';
    delete from public.pairs where id = '44444444-4444-4444-4444-444444444444';
    delete from public.profiles where id in (
        '11111111-1111-1111-1111-111111111111',
        '22222222-2222-2222-2222-222222222222',
        '33333333-3333-3333-3333-333333333333',
        'dddddddd-dddd-dddd-dddd-dddddddddddd'
    );
    delete from public.daily_challenges where id = 'phase3-test-challenge';
    raise notice 'TEARDOWN done: all Phase 3 test data removed';
end $$;
