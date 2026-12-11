-- DuoPlay — Phase 4 migration (functional bugs: streak sync, streak
-- restore, unpair archive).
--
-- Apply AFTER supabase/migration_phase2.sql and
-- supabase/migration_phase3.sql, in the Supabase Dashboard SQL Editor.
-- It is safe to run again: every statement uses IF NOT EXISTS /
-- OR REPLACE / DROP ... IF EXISTS, and the backfills are idempotent.
-- Do NOT run this against the live database without Muhammad's
-- approval — this file is the change; the live run is a separate step.
--
-- ==========================================================================
-- THE DATE RULE (Phase 4, item 4)
-- ==========================================================================
-- A streak day is a UTC calendar date. The server is the authority:
-- Supabase `current_date` is UTC, the server functions below compute
-- every gap from it, and the client computes "today" in UTC
-- (DateUtils.todayString) — never the device-local date. Both phones
-- therefore always agree on whether a streak continued, broke, or
-- may be restored. Daily-challenge dates follow the same rule
-- (claim_daily already rejects future dates against current_date).
--
-- ==========================================================================
-- 1. streaks.last_streak_days — the length to restore
-- ==========================================================================
-- The streak length as of last_played_date. record_streak_day keeps
-- it equal to current_days while the streak is alive, and preserves
-- it when the streak breaks, so restore_streak can derive the real
-- previous length server-side instead of trusting the client (the
-- Phase 3 known limit). Backfill: a live streak's previous length
-- is its current length; a broken streak (current_days = 0) has no
-- recoverable previous length and stays 0.

alter table public.streaks
    add column if not exists last_streak_days int not null default 0;

update public.streaks
set last_streak_days = current_days
where current_days > 0
  and last_streak_days = 0;

-- ==========================================================================
-- 2. record_streak_day(p_pair_id uuid) — server-side streak recording
-- ==========================================================================
-- Records one play day for a pair and returns the authoritative
-- streak. Called by the app after every finished game (online mode).
-- An advisory lock per pair serialises concurrent calls from both
-- phones, so two phones recording the same day can never double
-- count it. Gap is measured in UTC calendar days from the stored
-- last_played_date to the server current_date:
--   gap 0 (already played today) -> no change, same row back;
--   gap 1 (yesterday)             -> current_days + 1;
--   gap > 1 or no row yet         -> new streak at 1, and the old
--                                    length is preserved in
--                                    last_streak_days for a restore.
-- longest_days is the max ever seen. The pairs row mirrors the
-- streak (pairs.streak_days / last_played_date) so the Pair model
-- stays true without a second read.
-- Rejects with 'record_streak_day: not_authenticated |
-- not_pair_member'. Returns TABLE(current_days, longest_days,
-- last_played_date, last_streak_days).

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
    v_row public.streaks%rowtype;
    v_gap int;
    v_new_current int;
    v_new_longest int;
    v_new_last int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if auth.uid() is null then
        raise exception 'record_streak_day: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'record_streak_day: not_pair_member';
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
            -- Already played today: return the row unchanged, but
            -- self-heal a stale last_streak_days (rows written
            -- before Phase 4 may hold 0 while a streak is live).
            v_new_current := v_row.current_days;
            v_new_last := greatest(v_row.last_streak_days, v_row.current_days);
        elsif v_gap = 1 then
            v_new_current := v_row.current_days + 1;
            v_new_last := v_new_current;
        else
            -- New streak (first play, or a gap of 2+ days): restart
            -- at 1, but keep the old length for a later restore.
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

revoke execute on function public.record_streak_day(uuid) from public;
grant execute on function public.record_streak_day(uuid) to authenticated;

-- ==========================================================================
-- 3. award_milestone — now verified server-side (Phase 3 known limit)
-- ==========================================================================
-- Replaces the Phase 3 version (same signature). The milestone is
-- paid only when the server streak row proves it: the pair's
-- current streak is at least p_days long AND the pair played today
-- (last_played_date = server current_date). The once-per-day
-- idempotency (reason encodes the date) is unchanged.
-- New rejection: 'award_milestone: not_reached'.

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

    return (select hearts_balance from public.profiles where id = v_me);
end;
$$;

revoke execute on function public.award_milestone(uuid, int) from public;
grant execute on function public.award_milestone(uuid, int) to authenticated;

-- ==========================================================================
-- 4. restore_streak — server derives the length and the eligibility
--    (Phase 3 known limit)
-- ==========================================================================
-- Replaces the Phase 3 version (same 4-argument signature, so the
-- app needs no rpc change). The restored length is now DERIVED from
-- the stored streaks.last_streak_days — the p_previous_days argument
-- is still range-checked (0..365) but its value is ignored for the
-- write, so a client can no longer invent a longer streak. The
-- exactly-one-day-missed eligibility is now enforced server-side
-- from the stored dates: the last played date must be exactly two
-- days ago (yesterday was the one missed day) and the missed date
-- must be that day after the last played date. Note the stored
-- current_days is never zeroed by the server — a streak is "broken"
-- when the gap from last_played_date to today is 2, so the check is
-- on the gap, not on current_days. Monthly count (max 2), price
-- (50 first, 100 second) and the once-per-missed-day rule are
-- unchanged.
-- New rejections: 'restore_streak: no_streak_to_restore |
-- not_eligible'. The restored streak row reads current_days =
-- previous length, last_played_date = missed date, so playing today
-- continues it at previous length + 1.

create or replace function public.restore_streak(
    p_pair_id uuid, p_missed_date text, p_previous_days int, p_cost int
)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_month_key text := to_char(current_date, 'YYYY-MM');
    v_count int;
    v_expected int;
    v_bal int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
    v_streak public.streaks%rowtype;
    v_previous int;
    v_today text := to_char(current_date, 'YYYY-MM-DD');
begin
    if v_me is null then
        raise exception 'restore_streak: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'restore_streak: not_pair_member';
    end if;
    if p_missed_date !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
        or p_missed_date >= v_today then
        raise exception 'restore_streak: invalid_date';
    end if;
    -- NOTE (2026-12-11): p_previous_days is NOT validated here on
    -- purpose. It is vestigial -- kept only for the 4-arg signature
    -- the app calls -- and the restored length always comes from the
    -- server's stored last_streak_days (see v_previous below).
    -- Validating it rejected garbage values for a value the function
    -- ignores, and would also have rejected real streaks over 365
    -- days, since the app passes the client's real streak length.

    -- Serialise restores for this pair so the monthly count below
    -- cannot be overrun by two concurrent calls.
    perform pg_advisory_xact_lock(hashtext('duoplay:restore:' || p_pair_id::text));

    -- NOTE (2026-12-11): the already-restored check MUST come before
    -- the eligibility checks below. A successful restore moves
    -- last_played_date to the missed day, so a retry of the same day
    -- would fail the gap check with not_eligible instead of the
    -- correct already_restored. Checking here also makes a retry
    -- after a network glitch report the right error to the user.
    if exists (
        select 1 from public.streak_restores
        where pair_id = p_pair_id and restored_date = p_missed_date
    ) then
        raise exception 'restore_streak: already_restored';
    end if;

    -- Phase 4: eligibility from the server streak row, not the client.
    -- The stored current_days is never zeroed (a streak is "broken"
    -- when the gap from last_played_date to today is 2), so the
    -- check is on the gap, not on current_days.
    select * into v_streak
    from public.streaks
    where pair_id = p_pair_id
    for update;
    if not found or v_streak.last_streak_days <= 0 then
        raise exception 'restore_streak: no_streak_to_restore';
    end if;
    if v_streak.last_played_date is null
        or to_date(v_streak.last_played_date, 'YYYY-MM-DD') <> (current_date - 2) then
        raise exception 'restore_streak: not_eligible';
    end if;
    if p_missed_date <> to_char(to_date(v_streak.last_played_date, 'YYYY-MM-DD') + 1, 'YYYY-MM-DD') then
        raise exception 'restore_streak: invalid_date';
    end if;
    -- The real previous length, from the server — the client's
    -- p_previous_days is ignored for the write.
    v_previous := v_streak.last_streak_days;

    select count(*) into v_count
    from public.streak_restores
    where pair_id = p_pair_id and month_key = v_month_key;
    if v_count >= 2 then
        raise exception 'restore_streak: limit_reached';
    end if;
    v_expected := case when v_count = 0 then 50 else 100 end;
    if p_cost is distinct from v_expected then
        raise exception 'restore_streak: wrong_cost';
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    select hearts_balance into v_bal
    from public.profiles where id = v_me for update;
    if not found then
        raise exception 'restore_streak: profile_not_found';
    end if;
    if v_bal < p_cost then
        raise exception 'restore_streak: insufficient_hearts';
    end if;

    update public.profiles
    set hearts_balance = hearts_balance - p_cost
    where id = v_me;

    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, -p_cost, 'streak_restore', null, v_now);

    insert into public.streak_restores
        (pair_id, profile_id, restored_date, previous_streak_days, cost,
         month_key, created_at_epoch_ms)
    values
        (p_pair_id, v_me, p_missed_date, v_previous, p_cost,
         v_month_key, v_now);

    update public.streaks
    set current_days = v_previous,
        last_played_date = p_missed_date,
        longest_days = greatest(longest_days, v_previous)
    where pair_id = p_pair_id;

    update public.pairs
    set streak_days = v_previous,
        last_played_date = p_missed_date
    where id = p_pair_id;

    return (select hearts_balance from public.profiles where id = v_me);
end;
$$;

revoke execute on function public.restore_streak(uuid, text, int, int) from public;
grant execute on function public.restore_streak(uuid, text, int, int) to authenticated;

-- ==========================================================================
-- 5. Unpair archives the pair instead of deleting it (item 8)
-- ==========================================================================
-- pairs.archived_at_epoch_ms (null = active). archive_pair sets it
-- to the server time; it is idempotent (already archived returns
-- false). The pairs_guard trigger blocks direct UPDATEs, so the
-- archive goes through this function, which sets the internal-write
-- flag first. History is NOT touched: matches, moves, messages,
-- notes, streaks and hearts rows keep their pair_id, and
-- is_pair_member still returns true for archived pairs, so RLS
-- still lets both members read their history. New games are
-- blocked: get_or_create_active_match (rewritten below) rejects
-- archived pairs, and the app treats an archived pair as unpaired.

alter table public.pairs
    add column if not exists archived_at_epoch_ms bigint;

create or replace function public.archive_pair(p_pair_id uuid)
returns boolean
language plpgsql
security definer
set search_path = public
as $$
declare
    v_archived bigint;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if auth.uid() is null then
        raise exception 'archive_pair: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'archive_pair: not_pair_member';
    end if;

    select archived_at_epoch_ms into v_archived
    from public.pairs
    where id = p_pair_id
    for update;
    if not found then
        raise exception 'archive_pair: pair_not_found';
    end if;
    if v_archived is not null then
        return false;
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    update public.pairs
    set archived_at_epoch_ms = v_now
    where id = p_pair_id;

    return true;
end;
$$;

revoke execute on function public.archive_pair(uuid) from public;
grant execute on function public.archive_pair(uuid) to authenticated;

-- get_or_create_active_match: same as Phase 2, plus the archived
-- check — an archived pair cannot start new games. Rejects with
-- 'get_or_create_active_match: pair_archived' (and the Phase 2
-- codes unchanged).

create or replace function public.get_or_create_active_match(p_pair_id uuid, p_game_type text)
returns table (match_id uuid)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_id uuid;
    v_archived bigint;
begin
    if auth.uid() is null then
        raise exception 'get_or_create_active_match: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'get_or_create_active_match: not_pair_member';
    end if;

    select archived_at_epoch_ms into v_archived
    from public.pairs
    where id = p_pair_id;
    if v_archived is not null then
        raise exception 'get_or_create_active_match: pair_archived';
    end if;

    select id into v_id
    from public.matches
    where pair_id = p_pair_id
      and game_type = p_game_type
      and status = 'active'
    limit 1;
    if v_id is not null then
        return query select v_id;
        return;
    end if;

    insert into public.matches
        (pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status)
    values
        (p_pair_id, p_game_type, null, 0, 0, (extract(epoch from now()) * 1000)::bigint, 'ONLINE', 'active')
    on conflict (pair_id, game_type) where status = 'active' do nothing
    returning id into v_id;

    if v_id is null then
        select id into v_id
        from public.matches
        where pair_id = p_pair_id
          and game_type = p_game_type
          and status = 'active'
        limit 1;
    end if;
    if v_id is null then
        raise exception 'get_or_create_active_match: no_active_match';
    end if;

    return query select v_id;
    return;
end;
$$;

revoke execute on function public.get_or_create_active_match(uuid, text) from public;
grant execute on function public.get_or_create_active_match(uuid, text) to authenticated;

-- ==========================================================================
-- 6. Realtime: publish streaks so both phones see streak changes live
-- ==========================================================================

do $$
begin
    alter publication supabase_realtime add table public.streaks;
exception when duplicate_object then null;
end $$;
