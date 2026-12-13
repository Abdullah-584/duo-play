-- DuoPlay — Phase 8 SQL tests (supabase/tests_phase8.sql)
-- =====================================================================
-- Run AFTER supabase/migration_phase8.sql (which itself runs after
-- migration_phase7.sql), or on a fresh install from
-- supabase/schema.sql, which carries the same Phase 8 section.
-- Do NOT run it before Phase 8: the anon EXECUTE revokes, the
-- internal-only function grants, the select + constrained-insert
-- matches policies and the economy claim guards (daily date
-- window / exact kind / derived XP, once-per-streak milestone,
-- streak needs a finished match today) are what these tests
-- exercise.
--
-- How it works: the script creates its OWN test data (A and B paired,
-- C an outsider, D waiting in a pair E then joins), then switches
-- between anon / authenticated users with SET ROLE +
-- request.jwt.claims — the same mechanism Supabase Auth uses, so
-- auth.uid() and the RLS policies see the test user. Each test
-- prints "PASS T.." as a NOTICE; the first failure raises an
-- exception naming the test and stops the run, so a clean run ends
-- with no error. The script is safe to run again: the setup deletes
-- any previous run's rows first, and the teardown removes the test
-- data and asserts zero test rows remain.
--
-- HARNESS RULE (from tests_phase3): the SQL Editor runs a pasted
-- script as ONE transaction, so the duoplay.internal_write flag a
-- server function sets stays ON for the rest of the script. Every
-- authenticated/anon block therefore starts by resetting it to
-- 'off'. The server functions set it themselves when they need it.
--
-- NOTE: fixed UUIDs; every row created or deleted carries one of
-- the test UUIDs below. Real user data is never touched.

-- Fixed test identities.
--   A = 81818181-8181-8181-8181-818181818181  (pair member, player one)
--   B = 82828282-8282-8282-8282-828282828282  (pair member, player two)
--   C = 83838383-8383-8383-8383-838383838383  (outsider to pair P)
--   D = 84848484-8484-8484-8484-848484848484  (waiting inviter)
--   E = 85858585-8585-8585-8585-858585858585  (joiner)
--   P = 86868686-8686-8686-8686-868686868686  (the pair A+B)
--   PW = 87878787-8787-8787-8787-878787878787 (waiting pair, D only)
--   MFIN = 88888888-8888-8888-8888-888888888888 (finished, P)
--   MACT = 89898989-8989-8989-8989-898989898989 (active tic_tac_toe, P)

-- ---------------------------------------------------------------------------
-- SETUP (runs as postgres).
-- ---------------------------------------------------------------------------
do $$
declare
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    delete from public.hearts_transactions
     where pair_id in ('86868686-8686-8686-8686-868686868686',
                       '87878787-8787-8787-8787-878787878787');
    delete from public.xp_transactions
     where pair_id in ('86868686-8686-8686-8686-868686868686',
                       '87878787-8787-8787-8787-878787878787');
    delete from public.moves
     where pair_id in ('86868686-8686-8686-8686-868686868686',
                       '87878787-8787-8787-8787-878787878787');
    delete from public.streaks
     where pair_id in ('86868686-8686-8686-8686-868686868686',
                       '87878787-8787-8787-8787-878787878787');
    delete from public.matches
     where pair_id in ('86868686-8686-8686-8686-868686868686',
                       '87878787-8787-8787-8787-878787878787');
    delete from public.pairs
     where id in ('86868686-8686-8686-8686-868686868686',
                  '87878787-8787-8787-8787-878787878787');
    delete from public.profiles
     where id in ('81818181-8181-8181-8181-818181818181',
                  '82828282-8282-8282-8282-828282828282',
                  '83838383-8383-8383-8383-838383838383',
                  '84848484-8484-8484-8484-848484848484',
                  '85858585-8585-8585-8585-858585858585');

    insert into public.profiles (id, display_name, avatar_initials) values
        ('81818181-8181-8181-8181-818181818181', 'Test A', 'TA'),
        ('82828282-8282-8282-8282-828282828282', 'Test B', 'TB'),
        ('83838383-8383-8383-8383-838383838383', 'Test C', 'TC'),
        ('84848484-8484-8484-8484-848484848484', 'Test D', 'TD'),
        ('85858585-8585-8585-8585-858585858585', 'Test E', 'TE');

    insert into public.pairs (id, player_one_id, player_two_id, invite_code, created_at_epoch_ms)
    values
        ('86868686-8686-8686-8686-868686868686',
         '81818181-8181-8181-8181-818181818181',
         '82828282-8282-8282-8282-828282828282', 'PH8TEST', v_now),
        ('87878787-8787-8787-8787-878787878787',
         '84848484-8484-8484-8484-848484848484',
         null, 'PH8WAIT', v_now);

    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values
        ('88888888-8888-8888-8888-888888888888', '86868686-8686-8686-8686-868686868686',
         'chess', '81818181-8181-8181-8181-818181818181', 3, 1, v_now, 'ONLINE', 'finished'),
        ('89898989-8989-8989-8989-898989898989', '86868686-8686-8686-8686-868686868686',
         'tic_tac_toe', null, 0, 0, v_now, 'ONLINE', 'active');

    raise notice 'SETUP done: pair P (A+B), waiting pair PW (D), C outsider, E joiner';
end $$;

-- ---------------------------------------------------------------------------
-- T1: ACL audit — every public function: anon and PUBLIC have no
-- EXECUTE, service_role has it on all, authenticated has it on
-- exactly the 26 client/policy/trigger-helper functions and not on
-- the 9 internal-only ones. The expected signature list also pins
-- the function inventory: a new public function fails this test
-- until its grants are decided here and in migration_phase8.
-- ---------------------------------------------------------------------------
do $$
declare
    v_bad text;
begin
    with expected(sig, auth_ok) as (values
        ('apply_xp_gain(p_profile_id uuid, p_amount integer)', false),
        ('archive_pair(p_pair_id uuid)', true),
        ('award_match_hearts(p_match_id uuid)', true),
        ('award_match_xp(p_match_id uuid)', true),
        ('award_milestone(p_pair_id uuid, p_days integer)', true),
        ('buy_theme(p_pair_id uuid, p_theme_id text)', true),
        ('claim_all_tasks_bonus(p_pair_id uuid, p_date text)', true),
        ('claim_daily(p_pair_id uuid, p_kind text, p_date text)', false),
        ('claim_daily(p_pair_id uuid, p_kind text, p_date text, p_xp integer)', true),
        ('delete_my_account()', true),
        ('duoplay_internal_write()', true),
        ('end_match(p_match_id uuid, p_status text)', true),
        ('finish_match(p_match_id uuid, p_winner_id uuid, p_score_one integer, p_score_two integer)', true),
        ('get_or_create_active_match(p_pair_id uuid, p_game_type text)', true),
        ('is_pair_member(p_pair_id uuid)', true),
        ('join_pair(p_code text)', true),
        ('level_for_xp(p_xp integer)', true),
        ('record_streak_day(p_pair_id uuid)', true),
        ('request_treat(p_pair_id uuid, p_treat_id text, p_treat_name text, p_cost integer, p_custom_name text)', true),
        ('respond_dare(p_dare_id uuid, p_status text)', true),
        ('respond_treat(p_treat_id uuid, p_status text)', true),
        ('restore_streak(p_pair_id uuid, p_missed_date text, p_previous_days integer, p_cost integer)', true),
        ('send_dare(p_pair_id uuid, p_dare_text text, p_source_card_id integer)', true),
        ('server_time()', true),
        ('spend_hearts(p_pair_id uuid, p_amount integer, p_reason text)', true),
        ('start_new_match(p_pair_id uuid, p_game_type text)', true),
        ('submit_move(p_id uuid, p_match_id uuid, p_pair_id uuid, p_move_json jsonb, p_sequence integer, p_created_at_epoch_ms bigint)', true),
        ('touch_match_last_activity()', false),
        ('trg_dare_requests_guard()', false),
        ('trg_messages_guard()', false),
        ('trg_notes_guard()', false),
        ('trg_pairs_guard()', false),
        ('trg_profiles_guard()', false),
        ('trg_treat_requests_guard()', false),
        ('xp_threshold_for_level(p_level integer)', true)
    ),
    actual as (
        select p.proname || '(' || pg_get_function_identity_arguments(p.oid) || ')' as sig,
               p.oid, p.proacl
        from pg_proc p
        join pg_namespace n on n.oid = p.pronamespace
        where n.nspname = 'public'
          -- rls_auto_enable() is Supabase's own platform event-trigger
          -- function (present on hosted projects, absent on local
          -- Postgres). It is platform-owned, not a DuoPlay function,
          -- so it is excluded from this audit.
          and p.proname <> 'rls_auto_enable'
    )
    select string_agg(problem, '; ') into v_bad
    from (
        select 'unexpected function ' || a.sig as problem
          from actual a left join expected e on e.sig = a.sig
         where e.sig is null
        union all
        select 'missing function ' || e.sig
          from expected e left join actual a on a.sig = e.sig
         where a.sig is null
        union all
        select 'anon can execute ' || a.sig
          from actual a
         where has_function_privilege('anon', a.oid, 'execute')
        union all
        select 'PUBLIC can execute ' || a.sig
          from actual a, aclexplode(a.proacl) x
         where x.grantee = 0 and x.privilege_type = 'EXECUTE'
        union all
        select 'service_role cannot execute ' || a.sig
          from actual a
         where not has_function_privilege('service_role', a.oid, 'execute')
        union all
        select 'authenticated execute mismatch on ' || e.sig
          from expected e join actual a on a.sig = e.sig
         where has_function_privilege('authenticated', a.oid, 'execute') <> e.auth_ok
    ) problems;
    if v_bad is not null then
        raise exception 'FAIL T1: %', v_bad;
    end if;
    raise notice 'PASS T1: ACL audit clean (35 functions, no anon/PUBLIC, 26 authenticated, 9 internal-only)';
end $$;

-- ---------------------------------------------------------------------------
-- T2: anon calls fail with permission denied (42501), not with the
-- functions' internal not_authenticated errors — representative of
-- every category (economy, match, pairing, pure helper, RLS helper,
-- internal helper, trigger guard, account deletion).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role anon;
select set_config('request.jwt.claims', '{"role":"anon"}', true);
do $$
declare
    v_denied int := 0;
begin
    begin perform public.award_match_hearts('88888888-8888-8888-8888-888888888888');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform * from public.claim_daily('86868686-8686-8686-8686-868686868686', 'challenge', '2026-01-01', 100);
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform * from public.join_pair('PH8WAIT');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform * from public.get_or_create_active_match('86868686-8686-8686-8686-868686868686', 'chess');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform * from public.finish_match('89898989-8989-8989-8989-898989898989', null, 0, 0);
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform public.delete_my_account();
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform public.server_time();
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform public.level_for_xp(100);
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform public.is_pair_member('86868686-8686-8686-8686-868686868686');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform public.duoplay_internal_write();
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform public.apply_xp_gain('81818181-8181-8181-8181-818181818181', 1000);
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform public.trg_profiles_guard();
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    if v_denied <> 12 then
        raise exception 'FAIL T2: only % of 12 anon calls denied with permission error', v_denied;
    end if;
    raise notice 'PASS T2: 12 representative anon calls all permission-denied';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T3: authenticated helpers still work — is_pair_member (RLS policy
-- evaluation), duoplay_internal_write (guard triggers), the pure
-- level helpers and server_time.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
begin
    if not public.is_pair_member('86868686-8686-8686-8686-868686868686') then
        raise exception 'FAIL T3: is_pair_member false for member A';
    end if;
    if public.duoplay_internal_write() then
        raise exception 'FAIL T3: internal-write flag unexpectedly on';
    end if;
    if public.level_for_xp(100) <> 2 or public.xp_threshold_for_level(2) <> 100 then
        raise exception 'FAIL T3: level helpers wrong';
    end if;
    if public.server_time() is null then
        raise exception 'FAIL T3: server_time null';
    end if;
    raise notice 'PASS T3: authenticated helpers (is_pair_member, internal flag, level, server_time) work';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T4: authenticated cannot call the internal-only functions
-- directly — apply_xp_gain above all (it was executable by
-- authenticated through default privileges before Phase 8), and
-- claim_daily (3-arg), which only the 4-arg overload may call as
-- the definer/owner (proved by the successful 4-arg claims in
-- T13-T16 below).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare
    v_denied int := 0;
    v_xp int;
begin
    begin perform public.apply_xp_gain('81818181-8181-8181-8181-818181818181', 100000);
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform public.touch_match_last_activity();
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform public.trg_profiles_guard();
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform public.trg_pairs_guard();
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin perform public.claim_daily('86868686-8686-8686-8686-868686868686', 'challenge', to_char(current_date, 'YYYY-MM-DD'));
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    if v_denied <> 5 then
        raise exception 'FAIL T4: only % of 5 internal calls denied', v_denied;
    end if;
    select xp into v_xp from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    if v_xp <> 0 then
        raise exception 'FAIL T4: xp changed to %', v_xp;
    end if;
    raise notice 'PASS T4: internal-only functions permission-denied for authenticated, xp untouched';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T5: join_pair still works for a signed-in joiner (E joins D's
-- waiting pair) — the anon revoke did not break pairing.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"85858585-8585-8585-8585-858585858585","role":"authenticated"}', true);
do $$
declare
    v_two uuid;
begin
    select player_two_id into v_two from public.join_pair('PH8WAIT');
    if v_two <> '85858585-8585-8585-8585-858585858585' then
        raise exception 'FAIL T5: join_pair returned player_two %', v_two;
    end if;
    raise notice 'PASS T5: authenticated join_pair still joins';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T6: matches select — member sees the pair's rows, outsider sees
-- none (matches_select policy).
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"82828282-8282-8282-8282-828282828282","role":"authenticated"}', true);
do $$
declare v_count int;
begin
    select count(*) into v_count from public.matches
     where pair_id = '86868686-8686-8686-8686-868686868686';
    if v_count <> 2 then
        raise exception 'FAIL T6: member B sees % matches, expected 2', v_count;
    end if;
    raise notice 'PASS T6a: pair member can select matches';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"83838383-8383-8383-8383-838383838383","role":"authenticated"}', true);
do $$
declare v_count int;
begin
    select count(*) into v_count from public.matches
     where pair_id = '86868686-8686-8686-8686-868686868686';
    if v_count <> 0 then
        raise exception 'FAIL T6: outsider C sees % matches, expected 0', v_count;
    end if;
    raise notice 'PASS T6b: outsider sees no matches';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T7: anon matches access — select fails (is_pair_member is no
-- longer anon-executable) and insert fails (write privilege
-- revoked), both permission denied.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role anon;
select set_config('request.jwt.claims', '{"role":"anon"}', true);
do $$
declare
    v_denied int := 0;
    v_count int;
begin
    begin
        select count(*) into v_count from public.matches;
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin
        insert into public.matches (pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
        values ('86868686-8686-8686-8686-868686868686', 'chess', null, 0, 0, 1, 'LOCAL', 'finished');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    if v_denied <> 2 then
        raise exception 'FAIL T7: only % of 2 anon matches accesses denied', v_denied;
    end if;
    raise notice 'PASS T7: anon matches select and insert permission-denied';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T8: the legitimate direct inserts still work — LOCAL finished
-- (winner A), BOT finished (winner in the player-two seat, as the
-- client sends a bot win), ONLINE finished draw (the
-- no-start-row fallback), and a partner-inserted LOCAL row.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values ('a1a1a1a1-a1a1-a1a1-a1a1-a1a1a1a1a1a1', '86868686-8686-8686-8686-868686868686',
            'tic_tac_toe', '81818181-8181-8181-8181-818181818181', 2, 0, v_now, 'LOCAL', 'finished');
    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values ('a2a2a2a2-a2a2-a2a2-a2a2-a2a2a2a2a2a2', '86868686-8686-8686-8686-868686868686',
            'gomoku', '82828282-8282-8282-8282-828282828282', 0, 5, v_now, 'BOT', 'finished');
    raise notice 'PASS T8a: member inserts LOCAL and BOT finished results';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"82828282-8282-8282-8282-828282828282","role":"authenticated"}', true);
do $$
declare v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values ('a3a3a3a3-a3a3-a3a3-a3a3-a3a3a3a3a3a3', '86868686-8686-8686-8686-868686868686',
            'bingo', null, 4, 4, v_now, 'ONLINE', 'finished');
    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values ('a4a4a4a4-a4a4-a4a4-a4a4-a4a4a4a4a4a4', '86868686-8686-8686-8686-868686868686',
            'chess', '82828282-8282-8282-8282-828282828282', 1, 3, v_now, 'LOCAL', 'finished');
    raise notice 'PASS T8b: partner inserts ONLINE draw fallback and LOCAL finished results';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T9: constrained inserts are denied — active/abandoned status,
-- unknown mode, outsider winner, negative score, started_by set,
-- and an outsider inserting into the pair. Each must raise
-- permission denied (RLS WITH CHECK) and leave no row.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare
    v_denied int := 0;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    begin
        insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
        values ('b1b1b1b1-b1b1-b1b1-b1b1-b1b1b1b1b1b1', '86868686-8686-8686-8686-868686868686',
                'reversi', null, 0, 0, v_now, 'ONLINE', 'active');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin
        insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
        values ('b2b2b2b2-b2b2-b2b2-b2b2-b2b2b2b2b2b2', '86868686-8686-8686-8686-868686868686',
                'reversi', null, 0, 0, v_now, 'ONLINE', 'abandoned');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin
        insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
        values ('b3b3b3b3-b3b3-b3b3-b3b3-b3b3b3b3b3b3', '86868686-8686-8686-8686-868686868686',
                'reversi', '81818181-8181-8181-8181-818181818181', 1, 0, v_now, 'CHEAT', 'finished');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin
        insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
        values ('b4b4b4b4-b4b4-b4b4-b4b4-b4b4b4b4b4b4', '86868686-8686-8686-8686-868686868686',
                'reversi', '83838383-8383-8383-8383-838383838383', 1, 0, v_now, 'LOCAL', 'finished');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin
        insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
        values ('b5b5b5b5-b5b5-b5b5-b5b5-b5b5b5b5b5b5', '86868686-8686-8686-8686-868686868686',
                'reversi', '81818181-8181-8181-8181-818181818181', -1, 0, v_now, 'LOCAL', 'finished');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin
        insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status, started_by)
        values ('b6b6b6b6-b6b6-b6b6-b6b6-b6b6b6b6b6b6', '86868686-8686-8686-8686-868686868686',
                'reversi', '81818181-8181-8181-8181-818181818181', 1, 0, v_now, 'LOCAL', 'finished',
                '82828282-8282-8282-8282-828282828282');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    if v_denied <> 6 then
        raise exception 'FAIL T9: only % of 6 constrained member inserts denied', v_denied;
    end if;
    raise notice 'PASS T9a: active/abandoned/mode/outsider-winner/negative/started_by inserts denied';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"83838383-8383-8383-8383-838383838383","role":"authenticated"}', true);
do $$
declare v_denied int := 0;
begin
    begin
        insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
        values ('b7b7b7b7-b7b7-b7b7-b7b7-b7b7b7b7b7b7', '86868686-8686-8686-8686-868686868686',
                'chess', '83838383-8383-8383-8383-838383838383', 9, 0, 1, 'LOCAL', 'finished');
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    if v_denied <> 1 then
        raise exception 'FAIL T9: outsider insert into pair not denied';
    end if;
    raise notice 'PASS T9b: outsider insert into pair denied';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T10: direct UPDATE/DELETE on matches are permission-denied for a
-- member (table privilege revoked — loud failure, not 0 rows) and
-- the finished row is unchanged.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare
    v_denied int := 0;
    v_winner uuid;
    v_score int;
begin
    begin
        update public.matches set winner_id = '82828282-8282-8282-8282-828282828282', score_one = 0, score_two = 99
         where id = '88888888-8888-8888-8888-888888888888';
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    begin
        delete from public.matches
         where id = '88888888-8888-8888-8888-888888888888';
    exception when insufficient_privilege then v_denied := v_denied + 1; end;
    if v_denied <> 2 then
        raise exception 'FAIL T10: only % of 2 direct update/delete denied', v_denied;
    end if;
    select winner_id, score_two into v_winner, v_score from public.matches
     where id = '88888888-8888-8888-8888-888888888888';
    if v_winner <> '81818181-8181-8181-8181-818181818181' or v_score <> 1 then
        raise exception 'FAIL T10: finished row changed (winner %, score_two %)', v_winner, v_score;
    end if;
    raise notice 'PASS T10: direct matches update/delete permission-denied, row unchanged';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T11: SECURITY DEFINER match lifecycle still writes despite the
-- revoked table privileges — get_or_create creates, submit_move
-- inserts (touch trigger fires), start_new abandons + recreates,
-- finish_match records the result, hearts/XP awards pay from it,
-- end_match abandons the setup active row.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare
    v_first uuid;
    v_second uuid;
    v_status text;
    v_hearts int;
    v_xp_gained int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    select match_id into v_first
      from public.get_or_create_active_match('86868686-8686-8686-8686-868686868686', 'checkers');
    if public.submit_move('c1c1c1c1-c1c1-c1c1-c1c1-c1c1c1c1c1c1', v_first,
            '86868686-8686-8686-8686-868686868686', '{"cell":1}'::jsonb, 0, v_now) <> 'inserted' then
        raise exception 'FAIL T11: submit_move not inserted';
    end if;
    select match_id into v_second
      from public.start_new_match('86868686-8686-8686-8686-868686868686', 'checkers');
    if v_second = v_first then
        raise exception 'FAIL T11: start_new_match returned the old match';
    end if;
    select status into v_status from public.matches where id = v_first;
    if v_status <> 'abandoned' then
        raise exception 'FAIL T11: old match status %, expected abandoned', v_status;
    end if;
    if public.submit_move('c2c2c2c2-c2c2-c2c2-c2c2-c2c2c2c2c2c2', v_second,
            '86868686-8686-8686-8686-868686868686', '{"cell":2}'::jsonb, 0, v_now) <> 'inserted' then
        raise exception 'FAIL T11: submit_move into new match not inserted';
    end if;
    select status into v_status
      from public.finish_match(v_second, '81818181-8181-8181-8181-818181818181', 3, 1);
    if v_status <> 'finished' then
        raise exception 'FAIL T11: finish_match status %', v_status;
    end if;
    v_hearts := public.award_match_hearts(v_second);
    if v_hearts <= 0 then
        raise exception 'FAIL T11: award_match_hearts balance %', v_hearts;
    end if;
    select xp_gained into v_xp_gained from public.award_match_xp(v_second);
    if v_xp_gained <> 40 then
        raise exception 'FAIL T11: award_match_xp gained %, expected 40 (win)', v_xp_gained;
    end if;
    if public.end_match('89898989-8989-8989-8989-898989898989', 'abandoned') <> 'abandoned' then
        raise exception 'FAIL T11: end_match did not abandon';
    end if;
    raise notice 'PASS T11: definer lifecycle (create/move/start_new/finish/awards/end) still writes';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T12: guard triggers still fire for authenticated writes after the
-- trg_* EXECUTE revoke — a display_name update works (the trigger
-- calls duoplay_internal_write as the writer, hence its retained
-- grant) and an economy-column update is still blocked by the guard.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare
    v_blocked boolean := false;
    v_name text;
begin
    update public.profiles set display_name = 'Test A2'
     where id = '81818181-8181-8181-8181-818181818181';
    select display_name into v_name from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    if v_name <> 'Test A2' then
        raise exception 'FAIL T12: display_name update lost (%)', v_name;
    end if;
    begin
        update public.profiles set hearts_balance = 999999
         where id = '81818181-8181-8181-8181-818181818181';
    exception when others then
        if sqlerrm like '%server-managed%' then
            v_blocked := true;
        else
            raise;
        end if;
    end;
    if not v_blocked then
        raise exception 'FAIL T12: hearts_balance direct update not blocked by guard';
    end if;
    raise notice 'PASS T12: guard trigger fires (profile rename ok, economy write blocked)';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- Test helper: the derived daily XP amount, implemented here
-- independently (same FNV-1a-32 spec as EconomyServerRules.
-- derivedDailyXpAmount) so the claim tests can send the exact
-- amount for whatever today/yesterday happens to be. pg_temp only:
-- no public function is added, so the T1 inventory still holds.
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
-- T13: derived-XP pinned vectors (run as B, so that on 2026-12-13
-- itself the successful pinned claims do not consume A's T15/T16
-- claims; the bonus in T16 is per-pair but B never claims it) for 2026-12-13 (challenge 150,
-- tasks 50/100/90). The amount check runs before the date-window
-- check inside claim_daily, so on any run date the pinned amount
-- must NOT fail invalid_xp (it may succeed, or fail invalid_date /
-- already_claimed when 2026-12-13 is outside the claim window or
-- already claimed), while a wrong amount must fail invalid_xp.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"82828282-8282-8282-8282-828282828282","role":"authenticated"}', true);
do $$
declare
    v_case record;
    v_wrong int;
    v_rejected int := 0;
begin
    for v_case in
        select * from (values
            ('challenge', 150),
            ('task:daily-2026-12-13-task-1', 50),
            ('task:daily-2026-12-13-task-2', 100),
            ('task:daily-2026-12-13-task-3', 90)
        ) as t(kind, xp)
    loop
        if pg_temp.duoplay_test_derived_xp(v_case.kind, '2026-12-13') <> v_case.xp then
            raise exception 'FAIL T13: test helper derived % for %, expected pinned %',
                pg_temp.duoplay_test_derived_xp(v_case.kind, '2026-12-13'),
                v_case.kind, v_case.xp;
        end if;
        begin
            perform * from public.claim_daily(
                '86868686-8686-8686-8686-868686868686', v_case.kind, '2026-12-13', v_case.xp);
        exception when others then
            if sqlerrm like '%invalid_xp%' then
                raise exception 'FAIL T13: pinned amount % for % rejected invalid_xp',
                    v_case.xp, v_case.kind;
            elsif sqlerrm like '%invalid_date%' or sqlerrm like '%already_claimed%' then
                null; -- amount accepted; date window / repeat stopped it
            else
                raise;
            end if;
        end;
        v_wrong := case when v_case.xp >= 100 then v_case.xp - 10 else v_case.xp + 10 end;
        begin
            perform * from public.claim_daily(
                '86868686-8686-8686-8686-868686868686', v_case.kind, '2026-12-13', v_wrong);
        exception when others then
            if sqlerrm like '%invalid_xp%' then
                v_rejected := v_rejected + 1;
            else
                raise;
            end if;
        end;
    end loop;
    if v_rejected <> 4 then
        raise exception 'FAIL T13: only % of 4 wrong pinned amounts rejected', v_rejected;
    end if;
    raise notice 'PASS T13: derived XP pinned vectors 2026-12-13 (150/50/100/90) accepted, wrong amounts invalid_xp';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T14: date window + exact kind — a claim for two days ago (with
-- the correct derived amount) is invalid_date, a future claim is
-- invalid_date, and invented / out-of-range / date-mismatched task
-- kinds are invalid_kind. No hearts bank on any of them.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_old text := to_char(current_date - 2, 'YYYY-MM-DD');
    v_future text := to_char(current_date + 1, 'YYYY-MM-DD');
    v_date_rejected int := 0;
    v_kind_rejected int := 0;
    v_hearts_before int;
    v_hearts_after int;
begin
    select hearts_balance into v_hearts_before from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    begin
        perform * from public.claim_daily('86868686-8686-8686-8686-868686868686',
            'challenge', v_old, pg_temp.duoplay_test_derived_xp('challenge', v_old));
    exception when others then
        if sqlerrm like '%invalid_date%' then v_date_rejected := v_date_rejected + 1; else raise; end if;
    end;
    begin
        perform * from public.claim_daily('86868686-8686-8686-8686-868686868686',
            'challenge', v_future, pg_temp.duoplay_test_derived_xp('challenge', v_future));
    exception when others then
        if sqlerrm like '%invalid_date%' then v_date_rejected := v_date_rejected + 1; else raise; end if;
    end;
    begin
        perform * from public.claim_daily('86868686-8686-8686-8686-868686868686',
            'task:win-3-games', v_today, 50);
    exception when others then
        if sqlerrm like '%invalid_kind%' then v_kind_rejected := v_kind_rejected + 1; else raise; end if;
    end;
    begin
        perform * from public.claim_daily('86868686-8686-8686-8686-868686868686',
            'task:daily-' || v_today || '-task-4', v_today, 50);
    exception when others then
        if sqlerrm like '%invalid_kind%' then v_kind_rejected := v_kind_rejected + 1; else raise; end if;
    end;
    begin
        perform * from public.claim_daily('86868686-8686-8686-8686-868686868686',
            'task:daily-' || v_old || '-task-1', v_today, 50);
    exception when others then
        if sqlerrm like '%invalid_kind%' then v_kind_rejected := v_kind_rejected + 1; else raise; end if;
    end;
    if v_date_rejected <> 2 or v_kind_rejected <> 3 then
        raise exception 'FAIL T14: date rejected %, kind rejected % (expected 2 and 3)',
            v_date_rejected, v_kind_rejected;
    end if;
    select hearts_balance into v_hearts_after from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    if v_hearts_after <> v_hearts_before then
        raise exception 'FAIL T14: hearts moved on rejected claims (% -> %)',
            v_hearts_before, v_hearts_after;
    end if;
    raise notice 'PASS T14: past/future dates invalid_date, invented task kinds invalid_kind, no hearts banked';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T15: the honest flow still works — yesterday's challenge (the
-- midnight grace) and today's task 1 claim at their derived
-- amounts, banking hearts + XP; a repeat is already_claimed and a
-- wrong amount for today's challenge is invalid_xp.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_yesterday text := to_char(current_date - 1, 'YYYY-MM-DD');
    v_kind text;
    v_expected int;
    v_gained int;
    v_repeat boolean := false;
    v_wrong_rejected boolean := false;
begin
    v_expected := pg_temp.duoplay_test_derived_xp('challenge', v_yesterday);
    select xp_gained into v_gained from public.claim_daily(
        '86868686-8686-8686-8686-868686868686', 'challenge', v_yesterday, v_expected);
    if v_gained <> v_expected then
        raise exception 'FAIL T15: yesterday challenge gained %, expected derived %',
            v_gained, v_expected;
    end if;
    v_kind := 'task:daily-' || v_today || '-task-1';
    v_expected := pg_temp.duoplay_test_derived_xp(v_kind, v_today);
    select xp_gained into v_gained from public.claim_daily(
        '86868686-8686-8686-8686-868686868686', v_kind, v_today, v_expected);
    if v_gained <> v_expected then
        raise exception 'FAIL T15: today task-1 gained %, expected derived %',
            v_gained, v_expected;
    end if;
    begin
        perform * from public.claim_daily(
            '86868686-8686-8686-8686-868686868686', v_kind, v_today, v_expected);
    exception when others then
        if sqlerrm like '%already_claimed%' then v_repeat := true; else raise; end if;
    end;
    if not v_repeat then
        raise exception 'FAIL T15: repeat task claim not already_claimed';
    end if;
    v_expected := pg_temp.duoplay_test_derived_xp('challenge', v_today);
    begin
        perform * from public.claim_daily('86868686-8686-8686-8686-868686868686',
            'challenge', v_today,
            case when v_expected >= 100 then v_expected - 10 else v_expected + 10 end);
    exception when others then
        if sqlerrm like '%invalid_xp%' then v_wrong_rejected := true; else raise; end if;
    end;
    if not v_wrong_rejected then
        raise exception 'FAIL T15: wrong challenge amount not invalid_xp';
    end if;
    raise notice 'PASS T15: yesterday grace + today task claim at derived XP, repeat already_claimed, wrong amount invalid_xp';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T16: all-tasks bonus — past date is invalid_date; invented task
-- ledger rows (staged as postgres, as farmed before Phase 8) do
-- not unlock it; claiming the real tasks 2 and 3 (task 1 was T15)
-- does, paying +30 hearts / +50 XP once.
-- ---------------------------------------------------------------------------
do $$
declare v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        ('81818181-8181-8181-8181-818181818181', '86868686-8686-8686-8686-868686868686',
         5, 'daily_task:invented-1:' || v_today, null, 1),
        ('81818181-8181-8181-8181-818181818181', '86868686-8686-8686-8686-868686868686',
         5, 'daily_task:invented-2:' || v_today, null, 1),
        ('81818181-8181-8181-8181-818181818181', '86868686-8686-8686-8686-868686868686',
         5, 'daily_task:invented-3:' || v_today, null, 1);
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare
    v_today text := to_char(current_date, 'YYYY-MM-DD');
    v_old text := to_char(current_date - 2, 'YYYY-MM-DD');
    v_kind text;
    v_hearts_before int;
    v_hearts_after int;
    v_xp_before int;
    v_xp_after int;
    v_past_rejected boolean := false;
    v_invented_rejected boolean := false;
    v_repeat boolean := false;
begin
    begin
        perform * from public.claim_all_tasks_bonus(
            '86868686-8686-8686-8686-868686868686', v_old);
    exception when others then
        if sqlerrm like '%invalid_date%' then v_past_rejected := true; else raise; end if;
    end;
    if not v_past_rejected then
        raise exception 'FAIL T16: bonus for two days ago not invalid_date';
    end if;
    begin
        perform * from public.claim_all_tasks_bonus(
            '86868686-8686-8686-8686-868686868686', v_today);
    exception when others then
        if sqlerrm like '%not_all_tasks_claimed%' then v_invented_rejected := true; else raise; end if;
    end;
    if not v_invented_rejected then
        raise exception 'FAIL T16: invented task rows unlocked the bonus';
    end if;
    foreach v_kind in array array[
        'task:daily-' || v_today || '-task-2',
        'task:daily-' || v_today || '-task-3']
    loop
        perform * from public.claim_daily('86868686-8686-8686-8686-868686868686',
            v_kind, v_today, pg_temp.duoplay_test_derived_xp(v_kind, v_today));
    end loop;
    select hearts_balance, xp into v_hearts_before, v_xp_before from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    perform * from public.claim_all_tasks_bonus(
        '86868686-8686-8686-8686-868686868686', v_today);
    select hearts_balance, xp into v_hearts_after, v_xp_after from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    if v_hearts_after - v_hearts_before <> 30 or v_xp_after - v_xp_before <> 50 then
        raise exception 'FAIL T16: bonus paid % hearts / % xp, expected 30/50',
            v_hearts_after - v_hearts_before, v_xp_after - v_xp_before;
    end if;
    begin
        perform * from public.claim_all_tasks_bonus(
            '86868686-8686-8686-8686-868686868686', v_today);
    exception when others then
        if sqlerrm like '%already_claimed%' then v_repeat := true; else raise; end if;
    end;
    if not v_repeat then
        raise exception 'FAIL T16: repeat bonus not already_claimed';
    end if;
    raise notice 'PASS T16: bonus past-date invalid_date, invented tasks do not unlock, real 3 tasks pay +30/+50 once';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T17: award_milestone once per streak. Stage a 7-day streak
-- played today: claim pays. Then simulate day 8 of the same streak
-- (streak row advanced, yesterday's claim row staged as postgres):
-- re-claim is already_claimed and pays nothing. Then simulate a
-- genuinely new 7-day streak whose start is after the old claim:
-- re-earn pays again.
-- ---------------------------------------------------------------------------
do $$
begin
    insert into public.streaks
        (pair_id, current_days, longest_days, last_played_date, last_streak_days)
    values ('86868686-8686-8686-8686-868686868686', 7, 7,
            to_char(current_date, 'YYYY-MM-DD'), 7)
    on conflict (pair_id) do update
        set current_days = 7, longest_days = 7,
            last_played_date = to_char(current_date, 'YYYY-MM-DD'),
            last_streak_days = 7;
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare
    v_before int;
    v_after int;
begin
    select hearts_balance into v_before from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    perform public.award_milestone('86868686-8686-8686-8686-868686868686', 7);
    select hearts_balance into v_after from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    if v_after - v_before <> 25 then
        raise exception 'FAIL T17: day-7 milestone paid %, expected 25', v_after - v_before;
    end if;
    raise notice 'PASS T17a: 7-day streak milestone pays +25 on the threshold day';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- Simulate day 8: the streak is one day longer, and yesterday's
-- claim row is the one staged below (today's row from T17a is
-- removed so the unique same-day index is not what stops the
-- re-claim — the once-per-streak guard must be).
do $$
begin
    delete from public.hearts_transactions
     where profile_id = '81818181-8181-8181-8181-818181818181'
       and reason = 'streak_7:' || to_char(current_date, 'YYYY-MM-DD');
    delete from public.xp_transactions
     where profile_id = '81818181-8181-8181-8181-818181818181'
       and reason = 'xp_streak_7:' || to_char(current_date, 'YYYY-MM-DD');
    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values ('81818181-8181-8181-8181-818181818181',
            '86868686-8686-8686-8686-868686868686', 25,
            'streak_7:' || to_char(current_date - 1, 'YYYY-MM-DD'), null, 1);
    update public.streaks
       set current_days = 8, longest_days = 8, last_streak_days = 8
     where pair_id = '86868686-8686-8686-8686-868686868686';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare
    v_before int;
    v_after int;
    v_rejected boolean := false;
begin
    select hearts_balance into v_before from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    begin
        perform public.award_milestone('86868686-8686-8686-8686-868686868686', 7);
    exception when others then
        if sqlerrm like '%already_claimed%' then v_rejected := true; else raise; end if;
    end;
    if not v_rejected then
        raise exception 'FAIL T17: day-8 re-claim of the same streak paid again';
    end if;
    select hearts_balance into v_after from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    if v_after <> v_before then
        raise exception 'FAIL T17: hearts moved on day-8 re-claim (% -> %)', v_before, v_after;
    end if;
    raise notice 'PASS T17b: day-8 re-claim of the same streak already_claimed, nothing paid';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- Simulate a new streak: the old claim is moved before the new
-- streak's start (a broken streak's claim), and the streak row is
-- a fresh 7 days ending today. Re-earning must pay.
do $$
begin
    update public.hearts_transactions
       set reason = 'streak_7:' || to_char(current_date - 10, 'YYYY-MM-DD')
     where profile_id = '81818181-8181-8181-8181-818181818181'
       and reason = 'streak_7:' || to_char(current_date - 1, 'YYYY-MM-DD');
    update public.streaks
       set current_days = 7, last_streak_days = 7
     where pair_id = '86868686-8686-8686-8686-868686868686';
end $$;

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare
    v_before int;
    v_after int;
begin
    select hearts_balance into v_before from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    perform public.award_milestone('86868686-8686-8686-8686-868686868686', 7);
    select hearts_balance into v_after from public.profiles
     where id = '81818181-8181-8181-8181-818181818181';
    if v_after - v_before <> 25 then
        raise exception 'FAIL T17: new-streak re-earn paid %, expected 25', v_after - v_before;
    end if;
    raise notice 'PASS T17c: a genuinely new streak re-earns the milestone';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

-- ---------------------------------------------------------------------------
-- T18: record_streak_day needs a finished match today. Pair PW
-- (D+E, joined in T5) has none: the rpc is rejected. After D
-- records a finished LOCAL result (the legitimate direct insert),
-- the rpc succeeds and starts the streak at 1. Pair P, with
-- finished matches today from T8/T11, records fine too.
-- ---------------------------------------------------------------------------
select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"84848484-8484-8484-8484-848484848484","role":"authenticated"}', true);
do $$
declare
    v_rejected boolean := false;
    v_days int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    begin
        perform * from public.record_streak_day('87878787-8787-8787-8787-878787878787');
    exception when others then
        if sqlerrm like '%no_finished_match_today%' then v_rejected := true; else raise; end if;
    end;
    if not v_rejected then
        raise exception 'FAIL T18: streak recorded with no finished match today';
    end if;
    insert into public.matches (id, pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values ('d1d1d1d1-d1d1-d1d1-d1d1-d1d1d1d1d1d1', '87878787-8787-8787-8787-878787878787',
            'tic_tac_toe', '84848484-8484-8484-8484-848484848484', 2, 0, v_now, 'LOCAL', 'finished');
    select current_days into v_days
      from public.record_streak_day('87878787-8787-8787-8787-878787878787');
    if v_days <> 1 then
        raise exception 'FAIL T18: streak after finished match is %, expected 1', v_days;
    end if;
    raise notice 'PASS T18a: record_streak_day rejected without a finished match today, succeeds after one';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);

select set_config('duoplay.internal_write', 'off', true);
set role authenticated;
select set_config('request.jwt.claims', '{"sub":"81818181-8181-8181-8181-818181818181","role":"authenticated"}', true);
do $$
declare v_days int;
begin
    select current_days into v_days
      from public.record_streak_day('86868686-8686-8686-8686-868686868686');
    if v_days is null or v_days < 1 then
        raise exception 'FAIL T18: pair P streak record returned %', v_days;
    end if;
    raise notice 'PASS T18b: record_streak_day succeeds for a pair with finished matches today';
end $$;
reset role;
select set_config('request.jwt.claims', null, true);


-- ---------------------------------------------------------------------------
-- TEARDOWN (runs as postgres): remove every test row, assert none
-- remain.
-- ---------------------------------------------------------------------------
do $$
declare
    v_left int;
begin
    delete from public.hearts_transactions
     where pair_id in ('86868686-8686-8686-8686-868686868686',
                       '87878787-8787-8787-8787-878787878787');
    delete from public.xp_transactions
     where pair_id in ('86868686-8686-8686-8686-868686868686',
                       '87878787-8787-8787-8787-878787878787');
    delete from public.moves
     where pair_id in ('86868686-8686-8686-8686-868686868686',
                       '87878787-8787-8787-8787-878787878787');
    delete from public.streaks
     where pair_id in ('86868686-8686-8686-8686-868686868686',
                       '87878787-8787-8787-8787-878787878787');
    delete from public.matches
     where pair_id in ('86868686-8686-8686-8686-868686868686',
                       '87878787-8787-8787-8787-878787878787');
    delete from public.pairs
     where id in ('86868686-8686-8686-8686-868686868686',
                  '87878787-8787-8787-8787-878787878787');
    delete from public.profiles
     where id in ('81818181-8181-8181-8181-818181818181',
                  '82828282-8282-8282-8282-828282828282',
                  '83838383-8383-8383-8383-838383838383',
                  '84848484-8484-8484-8484-848484848484',
                  '85858585-8585-8585-8585-858585858585');

    select
        (select count(*) from public.hearts_transactions
          where pair_id in ('86868686-8686-8686-8686-868686868686',
                            '87878787-8787-8787-8787-878787878787'))
      + (select count(*) from public.xp_transactions
          where pair_id in ('86868686-8686-8686-8686-868686868686',
                            '87878787-8787-8787-8787-878787878787'))
      + (select count(*) from public.moves
          where pair_id in ('86868686-8686-8686-8686-868686868686',
                            '87878787-8787-8787-8787-878787878787'))
      + (select count(*) from public.streaks
          where pair_id in ('86868686-8686-8686-8686-868686868686',
                            '87878787-8787-8787-8787-878787878787'))
      + (select count(*) from public.matches
          where pair_id in ('86868686-8686-8686-8686-868686868686',
                            '87878787-8787-8787-8787-878787878787'))
      + (select count(*) from public.pairs
          where id in ('86868686-8686-8686-8686-868686868686',
                       '87878787-8787-8787-8787-878787878787'))
      + (select count(*) from public.profiles
          where id in ('81818181-8181-8181-8181-818181818181',
                       '82828282-8282-8282-8282-828282828282',
                       '83838383-8383-8383-8383-838383838383',
                       '84848484-8484-8484-8484-848484848484',
                       '85858585-8585-8585-8585-858585858585'))
    into v_left;
    if v_left <> 0 then
        raise exception 'FAIL TEARDOWN: % test rows remain', v_left;
    end if;
    raise notice 'TEARDOWN done: all Phase 8 test data removed, 0 test rows remain';
end $$;
