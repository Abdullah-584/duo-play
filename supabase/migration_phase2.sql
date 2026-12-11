-- DuoPlay — Phase 2 migration: server pairing + shared online match
-- =====================================================================
-- Run this file ONCE in the Supabase Dashboard (SQL Editor -> New query
-- -> paste -> Run) on the LIVE 'duoplay' project, BEFORE shipping the
-- app build that calls these functions. The app's Supabase repositories
-- call join_pair / get_or_create_active_match / end_match through
-- PostgREST rpc, and filter matches on status = 'finished'; without
-- this migration those calls fail and stats come back empty.
--
-- It is safe to run again: every statement uses IF NOT EXISTS /
-- CREATE OR REPLACE / DROP ... IF EXISTS, or a DO block that checks
-- first. supabase/schema.sql carries the same objects, so a fresh
-- install gets the identical schema without running this file.
--
-- What it adds:
--   1. matches.status ('active' | 'finished' | 'abandoned') + CHECK +
--      partial unique index: at most ONE active match per (pair, game).
--   2. join_pair(p_code) — atomic invite-code join (row lock, so two
--      joiners racing the same code cannot both get in).
--   3. get_or_create_active_match(p_pair_id, p_game_type) — both phones
--      get the SAME match id for one pair+game.
--   4. end_match(p_match_id, p_status) — finishes/abandons an active
--      match; a no-op on a match that is already finished/abandoned.
--   5. public.pairs joins the supabase_realtime publication, so the
--      inviter's app learns the moment the partner joins.
--
-- Backfill rule (step 1c): a pre-existing row is 'finished' when it
-- already carries a result — winner_id set, or either score above 0
-- (played_at_epoch_ms is NOT NULL, so it is always set; the
-- winner/scores are the real signal). Every other row was a start row
-- created by the old client-side createOnlineMatch and never finished,
-- so it becomes 'abandoned'. KNOWN LIMIT: a finished 0-0 draw (null
-- winner, 0-0) is indistinguishable from an unfinished start row, so
-- it is backfilled as 'abandoned' and drops out of stats. That only
-- affects games finished before this migration ran.

-- ---------------------------------------------------------------------------
-- 1a. matches.status
-- ---------------------------------------------------------------------------

alter table public.matches
    add column if not exists status text not null default 'active';

-- ---------------------------------------------------------------------------
-- 1b. CHECK constraint on status (DO block so re-running is a no-op).
-- ---------------------------------------------------------------------------

do $$
begin
    if not exists (
        select 1 from pg_constraint
        where conname = 'matches_status_check'
          and conrelid = 'public.matches'::regclass
    ) then
        alter table public.matches
            add constraint matches_status_check
            check (status in ('active', 'finished', 'abandoned'));
    end if;
end $$;

-- ---------------------------------------------------------------------------
-- 1c. Backfill: rows with a result are finished, the rest abandoned.
--     Runs on every execution, but after the first run every row is
--     already 'finished' or 'abandoned', so the UPDATE matches nothing.
-- ---------------------------------------------------------------------------

update public.matches
set status = 'finished'
where status = 'active'
  and played_at_epoch_ms is not null
  and (winner_id is not null or score_one > 0 or score_two > 0);

update public.matches
set status = 'abandoned'
where status = 'active';

-- ---------------------------------------------------------------------------
-- 1d. At most one active match per (pair, game). This index is also the
--     concurrency guard for get_or_create_active_match: two phones
--     racing to create the same match collide on it, and the loser
--     reads the winner's row instead of creating a second match.
-- ---------------------------------------------------------------------------

create unique index if not exists idx_matches_one_active_per_pair_game
    on public.matches (pair_id, game_type)
    where status = 'active';

-- ---------------------------------------------------------------------------
-- 2. join_pair(p_code text) -> SETOF public.pairs
-- ---------------------------------------------------------------------------
-- Atomically joins the pair that owns an invite code. The row is locked
-- (SELECT ... FOR UPDATE), so two devices racing the same code
-- serialise: the second sees player_two_id already set and fails.
-- Rejects, with a distinct RAISE message the app maps to a user-facing
-- string (the text after 'join_pair: ' is the stable error code):
--   code_not_found  — no pair has this invite code
--   code_already_used — player_two_id is already set
--   self_join       — the caller is player one of this pair
--   already_paired  — the caller is already a member of ANY pair
--                     (as player one or player two; that includes the
--                     caller's own waiting pair, whose player_two is
--                     still null — they are still already paired)
--   not_authenticated — no signed-in user (auth.uid() is null)
-- On success player_two_id is set to the caller and the updated pair
-- row is returned. SECURITY DEFINER so it runs past the pairs_update
-- RLS policy (the policy still allows a plain client-side update on a
-- pair with player_two null, but that path is racy and no longer used
-- by the app). Returns SETOF so PostgREST serialises it as a JSON
-- array of rows; the app decodes the single row. The read policy on
-- pairs is NOT widened: nothing here changes who can SELECT pairs.
-- ---------------------------------------------------------------------------

create or replace function public.join_pair(p_code text)
returns setof public.pairs
language plpgsql
security definer
set search_path = public
as $$
declare
    v_pair public.pairs%rowtype;
    v_me uuid := auth.uid();
begin
    if v_me is null then
        raise exception 'join_pair: not_authenticated';
    end if;

    select * into v_pair
    from public.pairs
    where invite_code = upper(trim(p_code))
    for update;

    if not found then
        raise exception 'join_pair: code_not_found';
    end if;
    if v_pair.player_two_id is not null then
        raise exception 'join_pair: code_already_used';
    end if;
    if v_pair.player_one_id = v_me then
        raise exception 'join_pair: self_join';
    end if;
    if exists (
        select 1 from public.pairs
        where player_one_id = v_me or player_two_id = v_me
    ) then
        raise exception 'join_pair: already_paired';
    end if;

    update public.pairs
    set player_two_id = v_me
    where id = v_pair.id
    returning * into v_pair;

    return next v_pair;
    return;
end;
$$;

revoke execute on function public.join_pair(text) from public;
grant execute on function public.join_pair(text) to authenticated;

-- ---------------------------------------------------------------------------
-- 3. get_or_create_active_match(p_pair_id uuid, p_game_type text)
--    -> TABLE (match_id uuid)
-- ---------------------------------------------------------------------------
-- Returns the id of the active match for (pair, game), creating it when
-- there is none. Both phones calling this for the same pair+game get
-- the SAME id — that is the whole fix for the old client-side flow,
-- where each phone generated its own UUID and the two devices played
-- in two different matches, never seeing each other's moves.
-- Concurrency: a fast-path SELECT returns the existing active match;
-- otherwise INSERT ... ON CONFLICT on the partial unique index
-- (idx_matches_one_active_per_pair_game) makes exactly one of two
-- racing inserts win, and the loser re-reads the winner's row.
-- Rejects with a distinct RAISE message:
--   not_authenticated — no signed-in user
--   not_pair_member   — the caller is not player one/two of the pair
--   no_active_match   — defensive: the insert conflicted but no active
--                       row could be read back (should not happen)
-- The returned row shape is TABLE(match_id uuid): PostgREST returns
-- [{"match_id": "<uuid>"}] and the app decodes the single row. The
-- start row is mode 'ONLINE', 0-0, no winner, status 'active'; the
-- finished result is written into the same row later.
-- ---------------------------------------------------------------------------

create or replace function public.get_or_create_active_match(p_pair_id uuid, p_game_type text)
returns table (match_id uuid)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_id uuid;
begin
    if auth.uid() is null then
        raise exception 'get_or_create_active_match: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'get_or_create_active_match: not_pair_member';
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
        -- A racing caller won the insert; read the row they created.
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

-- ---------------------------------------------------------------------------
-- 4. end_match(p_match_id uuid, p_status text) -> text
-- ---------------------------------------------------------------------------
-- Sets an active match to 'finished' or 'abandoned' and returns the
-- resulting status. Only a member of the match's pair may end it.
-- Only 'active' rows change: ending a match that is already finished
-- or abandoned is a harmless no-op returning its current status, so a
-- rematch racing an in-flight stop, or a result recorded after a stop,
-- can never resurrect a match or re-finish one. (A client can never
-- re-finish a finished match through this function: end_match never
-- writes winner/scores — the result itself is written by
-- MatchRepository.updateMatchResult, which calls this function to flip
-- the status after the upsert.)
-- Rejects with a distinct RAISE message:
--   not_authenticated — no signed-in user
--   invalid_status    — p_status is not 'finished' / 'abandoned'
--   match_not_found   — no match with this id
--   not_pair_member   — the caller is not a member of the match's pair
-- ---------------------------------------------------------------------------

create or replace function public.end_match(p_match_id uuid, p_status text)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
    v_pair_id uuid;
    v_status text;
begin
    if auth.uid() is null then
        raise exception 'end_match: not_authenticated';
    end if;
    if p_status not in ('finished', 'abandoned') then
        raise exception 'end_match: invalid_status';
    end if;

    select pair_id, status into v_pair_id, v_status
    from public.matches
    where id = p_match_id;
    if not found then
        raise exception 'end_match: match_not_found';
    end if;
    if not public.is_pair_member(v_pair_id) then
        raise exception 'end_match: not_pair_member';
    end if;

    if v_status = 'active' then
        update public.matches set status = p_status where id = p_match_id;
        return p_status;
    end if;
    return v_status;
end;
$$;

revoke execute on function public.end_match(uuid, text) from public;
grant execute on function public.end_match(uuid, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 5. Realtime: the inviter's app subscribes to pairs updates so
--    PairingScreen refreshes the moment the partner joins (no pull).
--    RLS still applies to the realtime feed: a user only receives
--    changes for pairs they can SELECT, i.e. their own pair.
-- ---------------------------------------------------------------------------

do $$
begin
    alter publication supabase_realtime add table public.pairs;
exception when duplicate_object then null;
end $$;
