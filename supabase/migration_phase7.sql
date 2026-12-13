-- DuoPlay — Phase 7 migration: realtime reliability (programme v2, Phase 2)
-- =========================================================================
-- Run this file in the Supabase Dashboard (SQL Editor -> New query
-- -> paste -> Run) on the LIVE 'duoplay' project, AFTER, in order:
--   1. supabase/schema.sql (or migration_hearts.sql for older projects)
--   2. supabase/migration_phase2.sql
--   3. supabase/migration_phase3.sql
--   4. supabase/migration_phase4.sql
--   5. supabase/migration_phase5.sql
--   6. supabase/migration_phase6.sql
-- Do NOT run it before step 6. It is safe to run again: every
-- statement uses IF NOT EXISTS / CREATE OR REPLACE / DROP ... IF
-- EXISTS, or ON CONFLICT handling. supabase/schema.sql carries the
-- same objects (Phase 7 section at the end), so a fresh install gets
-- the identical schema without running this file.
--
-- SHIP WITH THE CLIENT: get_or_create_active_match changes its return
-- type (match_id -> match_id + resumed + move_count) and direct
-- INSERTs into moves stop working (submit_move is the only write
-- path), so this migration must land together with the app build
-- that calls submit_move / start_new_match / finish_match. An old
-- build against this schema can read moves but cannot send them.
--
-- What it adds/changes (docs/PHASE2_DESIGN.md, SQL contract):
--   1. matches.last_activity timestamptz not null default now()
--      and matches.started_by uuid (who created the match, so the
--      Home invite never banners your own game back at you),
--      backfilled from played_at_epoch_ms on first add, plus the
--      trg_moves_last_activity trigger (AFTER INSERT ON moves) that
--      stamps it on every move. This is what the 6-hour stale rule
--      and the Home "partner started a game" invite read.
--   2. submit_move(p_id, p_match_id, p_pair_id, p_move_json,
--      p_sequence, p_created_at_epoch_ms) returns text — the ONLY
--      client write path into moves. SECURITY DEFINER; the caller
--      must be authenticated and a member of p_pair_id; the match
--      must exist, belong to p_pair_id and be 'active'; player_id is
--      forced to auth.uid() (never client-sent). Idempotent by move
--      id: an existing p_id from the same match+player returns
--      'duplicate' (a retry after a lost response is success, even
--      if the match has since finished — the duplicate check runs
--      before the status check for exactly that case); an existing
--      p_id from a different match or player raises
--      'submit_move: duplicate_id_conflict'. A fresh insert returns
--      'inserted'. NOTE: deliberately NO unique index on
--      (match_id, sequence) — simultaneous games (RPS, quiz, bingo,
--      reaction) legitimately produce twin sequences.
--   3. Moves policies: moves_all is dropped; only moves_select
--      (pair member) remains. With no INSERT/UPDATE/DELETE policy,
--      direct writes from authenticated are denied by RLS —
--      submit_move (definer) is the only way in.
--   4. get_or_create_active_match(p_pair_id, p_game_type) now
--      returns table(match_id uuid, resumed boolean,
--      move_count int). A fresh active match resumes
--      (resumed=true, move_count = moves so far); an active match
--      whose last_activity is older than 6 hours is set
--      'abandoned' and a fresh one is created (resumed=false,
--      move_count=0). Auth / member / archived checks and error
--      codes are unchanged from Phase 4. The return type changed,
--      so the old function is dropped first (CREATE OR REPLACE
--      cannot change a return type).
--   5. start_new_match(p_pair_id, p_game_type) — same return shape:
--      abandons the current active match for pair+game (if any) and
--      creates a fresh one (resumed=false, move_count=0). This is
--      the resume-dialog "Start new" and unfinished-rematch path.
--      get_or_create_active_match and start_new_match serialise on
--      the same per-pair+game advisory transaction lock, so the two
--      phones cannot interleave abandon/create.
--   6. finish_match(p_match_id, p_winner_id, p_score_one,
--      p_score_two) returns table(status, winner_id, score_one,
--      score_two, already_finished) — result-once from EITHER
--      phone. Advisory transaction lock on the match id; caller
--      must be a member of the match's pair; winner must be null
--      (draw) or one of the pair's two player ids. 'finished'
--      returns the stored result with already_finished=true (the
--      second phone's call is a harmless read); 'active' writes
--      the result, stamps played_at_epoch_ms and sets 'finished'
--      (already_finished=false); 'abandoned' WITH moves does the
--      same (a rematch abandoned it before the result landed);
--      'abandoned' without moves returns the row unchanged with
--      already_finished=true (nothing was played, nothing to
--      record).
--   7. server_time() returns timestamptz — the shared clock source
--      for the timed games (Reaction / Draw and Guess / Quiz).
--
-- All new/changed functions are SECURITY DEFINER with
-- search_path = public (server_time is a plain stable SQL function),
-- EXECUTE revoked from public AND anon and granted to authenticated
-- only. The anon revoke matters: Supabase default privileges grant
-- EXECUTE on new public functions to anon explicitly, so revoking
-- from public alone would leave anon able to call them (the older
-- functions rely on their internal auth.uid() checks instead;
-- server_time has no such check, hence authenticated-only here).
-- end_match is untouched (still used where a plain abandon/finish
-- with no result is wanted).

-- ---------------------------------------------------------------------------
-- 1. matches.last_activity + trigger.
-- ---------------------------------------------------------------------------
-- The column is added (and backfilled from played_at_epoch_ms) only
-- when it does not exist yet, so re-running this file never rewrites
-- live activity stamps. played_at_epoch_ms is the match start time
-- for active rows and the result time for finished rows, which is
-- the closest pre-Phase-7 approximation of "last activity": an
-- active match untouched since before this migration therefore
-- reads as stale and is abandoned by the 6-hour rule on next join,
-- which is the intended behaviour. Rows with played_at_epoch_ms = 0
-- (never stamped) keep the now() default.

do $$
begin
    if not exists (
        select 1 from information_schema.columns
        where table_schema = 'public'
          and table_name = 'matches'
          and column_name = 'last_activity'
    ) then
        alter table public.matches
            add column last_activity timestamptz not null default now();
        update public.matches
        set last_activity = to_timestamp(played_at_epoch_ms / 1000.0)
        where played_at_epoch_ms > 0;
    end if;
end $$;

alter table public.matches
    alter column last_activity set default now();

-- Who created the match (get_or_create_active_match / start_new_match
-- stamp auth.uid()). Null for pre-Phase-7 rows and local/bot rows.
-- The Home invite filters started_by <> auth.uid() so returning Home
-- mid-game does not banner your own game as "Partner started".
alter table public.matches
    add column if not exists started_by uuid
        references public.profiles (id) on delete set null;

-- Home invite reads "latest active match for this pair, activity
-- within 10 minutes"; the partial unique index already covers the
-- pair+game active lookup, this covers pair+status+recency.
create index if not exists idx_matches_pair_status_activity
    on public.matches (pair_id, status, last_activity desc);

create or replace function public.touch_match_last_activity()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
    update public.matches m
    set last_activity = now()
    where m.id = new.match_id;
    return new;
end;
$$;

drop trigger if exists trg_moves_last_activity on public.moves;
create trigger trg_moves_last_activity
    after insert on public.moves
    for each row execute function public.touch_match_last_activity();

-- ---------------------------------------------------------------------------
-- 2. submit_move: the only client write path into moves.
-- ---------------------------------------------------------------------------
-- Rejects with 'submit_move: not_authenticated | not_pair_member |
-- match_not_found | pair_mismatch | duplicate_id_conflict |
-- match_not_active | invalid_id'. The match row is locked
-- (SELECT ... FOR UPDATE) so a submit racing finish_match either
-- lands before the finish (and counts) or sees the finished status
-- (and is rejected, unless it is a duplicate retry). Null
-- move_json / sequence / created_at are coalesced to the column
-- defaults; p_id must be the client-generated UUID (idempotency
-- key), so a null id is rejected rather than generated server-side.

create or replace function public.submit_move(
    p_id uuid,
    p_match_id uuid,
    p_pair_id uuid,
    p_move_json jsonb,
    p_sequence int,
    p_created_at_epoch_ms bigint
)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_match public.matches%rowtype;
    v_existing public.moves%rowtype;
begin
    if v_me is null then
        raise exception 'submit_move: not_authenticated';
    end if;
    if p_id is null then
        raise exception 'submit_move: invalid_id';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'submit_move: not_pair_member';
    end if;

    select m.* into v_match
    from public.matches m
    where m.id = p_match_id
    for update;
    if not found then
        raise exception 'submit_move: match_not_found';
    end if;
    if v_match.pair_id <> p_pair_id then
        raise exception 'submit_move: pair_mismatch';
    end if;

    -- Idempotency before the status check: a retry of an already
    -- stored move is 'duplicate' even if the match has since
    -- finished, so the client outbox can treat it as sent.
    select mv.* into v_existing
    from public.moves mv
    where mv.id = p_id;
    if found then
        if v_existing.match_id = p_match_id
           and v_existing.player_id = v_me then
            return 'duplicate';
        end if;
        raise exception 'submit_move: duplicate_id_conflict';
    end if;

    if v_match.status <> 'active' then
        raise exception 'submit_move: match_not_active';
    end if;

    begin
        insert into public.moves
            (id, match_id, pair_id, player_id, move_json, sequence, created_at_epoch_ms)
        values
            (p_id, p_match_id, p_pair_id, v_me,
             coalesce(p_move_json, '{}'::jsonb),
             coalesce(p_sequence, 0),
             coalesce(p_created_at_epoch_ms,
                      (extract(epoch from now()) * 1000)::bigint));
    exception when unique_violation then
        -- A concurrent submit of the same id won the race between
        -- the check above and this insert; re-read and apply the
        -- same duplicate rule.
        select mv.* into v_existing
        from public.moves mv
        where mv.id = p_id;
        if found
           and v_existing.match_id = p_match_id
           and v_existing.player_id = v_me then
            return 'duplicate';
        end if;
        raise exception 'submit_move: duplicate_id_conflict';
    end;

    return 'inserted';
end;
$$;

revoke execute on function public.submit_move(uuid, uuid, uuid, jsonb, int, bigint) from public, anon;
grant execute on function public.submit_move(uuid, uuid, uuid, jsonb, int, bigint) to authenticated;

-- ---------------------------------------------------------------------------
-- 3. Moves policies: select-only for pair members.
-- ---------------------------------------------------------------------------
-- Dropping moves_all and leaving only moves_select means RLS denies
-- every direct INSERT/UPDATE/DELETE from authenticated (insert
-- raises an RLS violation; update/delete match no visible rows).
-- Realtime still delivers inserts to subscribers under the select
-- policy, and submit_move writes as the definer.

drop policy if exists moves_all on public.moves;
drop policy if exists moves_select on public.moves;
create policy moves_select on public.moves
    for select using (public.is_pair_member(pair_id));

-- ---------------------------------------------------------------------------
-- 4. get_or_create_active_match: resume fresh, abandon stale (>6h).
-- ---------------------------------------------------------------------------
-- Same auth / member / archived checks and error codes as Phase 4
-- ('get_or_create_active_match: not_authenticated |
-- not_pair_member | pair_archived | no_active_match'), new return
-- shape. The per-pair+game advisory lock serialises against
-- start_new_match and against the other phone's get_or_create; the
-- partial unique index + ON CONFLICT re-read from Phase 2/4 is kept
-- as the backstop for writers that do not take the lock (direct
-- matches inserts are still possible under matches_all).

drop function if exists public.get_or_create_active_match(uuid, text);
create function public.get_or_create_active_match(p_pair_id uuid, p_game_type text)
returns table (match_id uuid, resumed boolean, move_count int)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_id uuid;
    v_last_activity timestamptz;
    v_archived bigint;
    v_count int;
begin
    if auth.uid() is null then
        raise exception 'get_or_create_active_match: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'get_or_create_active_match: not_pair_member';
    end if;

    select pr.archived_at_epoch_ms into v_archived
    from public.pairs pr
    where pr.id = p_pair_id;
    if v_archived is not null then
        raise exception 'get_or_create_active_match: pair_archived';
    end if;

    perform pg_advisory_xact_lock(
        hashtextextended(p_pair_id::text || p_game_type, 0));

    select m.id, m.last_activity into v_id, v_last_activity
    from public.matches m
    where m.pair_id = p_pair_id
      and m.game_type = p_game_type
      and m.status = 'active'
    limit 1;

    if v_id is not null
       and v_last_activity >= now() - interval '6 hours' then
        select count(*)::int into v_count
        from public.moves mv
        where mv.match_id = v_id;
        return query select v_id, true, v_count;
        return;
    end if;

    if v_id is not null then
        -- Stale: nobody has moved in over 6 hours. Abandon it so
        -- the fresh insert below does not hit the partial unique
        -- index, and so stats/history never see it as a result.
        update public.matches m
        set status = 'abandoned'
        where m.id = v_id;
        v_id := null;
    end if;

    insert into public.matches
        (pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status, started_by)
    values
        (p_pair_id, p_game_type, null, 0, 0, (extract(epoch from now()) * 1000)::bigint, 'ONLINE', 'active', auth.uid())
    on conflict (pair_id, game_type) where status = 'active' do nothing
    returning id into v_id;

    if v_id is not null then
        return query select v_id, false, 0;
        return;
    end if;

    -- Lost a race against a writer that did not take the advisory
    -- lock: join the active match it created instead of failing.
    select m.id into v_id
    from public.matches m
    where m.pair_id = p_pair_id
      and m.game_type = p_game_type
      and m.status = 'active'
    limit 1;
    if v_id is null then
        raise exception 'get_or_create_active_match: no_active_match';
    end if;

    select count(*)::int into v_count
    from public.moves mv
    where mv.match_id = v_id;
    return query select v_id, true, v_count;
    return;
end;
$$;

revoke execute on function public.get_or_create_active_match(uuid, text) from public, anon;
grant execute on function public.get_or_create_active_match(uuid, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 5. start_new_match: abandon current active, create fresh.
-- ---------------------------------------------------------------------------
-- Rejects with 'start_new_match: not_authenticated |
-- not_pair_member | pair_archived | no_active_match'. Takes the
-- same per-pair+game advisory lock as get_or_create_active_match.
-- The abandon+insert pair retries a few times so a racing writer
-- that does not take the lock (direct matches insert) cannot make
-- it fail or leave its row as the "new" match: each retry abandons
-- whatever active row appeared and inserts again.

create or replace function public.start_new_match(p_pair_id uuid, p_game_type text)
returns table (match_id uuid, resumed boolean, move_count int)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_id uuid;
    v_archived bigint;
    v_attempt int;
begin
    if auth.uid() is null then
        raise exception 'start_new_match: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'start_new_match: not_pair_member';
    end if;

    select pr.archived_at_epoch_ms into v_archived
    from public.pairs pr
    where pr.id = p_pair_id;
    if v_archived is not null then
        raise exception 'start_new_match: pair_archived';
    end if;

    perform pg_advisory_xact_lock(
        hashtextextended(p_pair_id::text || p_game_type, 0));

    for v_attempt in 1..3 loop
        update public.matches m
        set status = 'abandoned'
        where m.pair_id = p_pair_id
          and m.game_type = p_game_type
          and m.status = 'active';

        insert into public.matches
            (pair_id, game_type, winner_id, score_one, score_two, played_at_epoch_ms, mode, status, started_by)
        values
            (p_pair_id, p_game_type, null, 0, 0, (extract(epoch from now()) * 1000)::bigint, 'ONLINE', 'active', auth.uid())
        on conflict (pair_id, game_type) where status = 'active' do nothing
        returning id into v_id;

        exit when v_id is not null;
    end loop;

    if v_id is null then
        raise exception 'start_new_match: no_active_match';
    end if;

    return query select v_id, false, 0;
    return;
end;
$$;

revoke execute on function public.start_new_match(uuid, text) from public, anon;
grant execute on function public.start_new_match(uuid, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 6. finish_match: result-once from either phone.
-- ---------------------------------------------------------------------------
-- Rejects with 'finish_match: not_authenticated | match_not_found |
-- not_pair_member | invalid_winner'. Every table column reference
-- is qualified with the table alias: status / winner_id /
-- score_one / score_two are also this function's OUT column names,
-- so bare references would be ambiguous in PL/pgSQL (error 42702,
-- the Phase 6 claim_all_tasks_bonus bug). The advisory lock on the
-- match id plus SELECT ... FOR UPDATE serialise the two phones'
-- finish calls (and a racing submit_move) so exactly one caller
-- writes the result and sees already_finished=false.

create or replace function public.finish_match(
    p_match_id uuid,
    p_winner_id uuid,
    p_score_one int,
    p_score_two int
)
returns table (
    status text,
    winner_id uuid,
    score_one int,
    score_two int,
    already_finished boolean
)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_match public.matches%rowtype;
    v_player_one uuid;
    v_player_two uuid;
    v_has_moves boolean;
begin
    if auth.uid() is null then
        raise exception 'finish_match: not_authenticated';
    end if;

    perform pg_advisory_xact_lock(
        hashtextextended(p_match_id::text, 0));

    select m.* into v_match
    from public.matches m
    where m.id = p_match_id
    for update;
    if not found then
        raise exception 'finish_match: match_not_found';
    end if;
    if not public.is_pair_member(v_match.pair_id) then
        raise exception 'finish_match: not_pair_member';
    end if;

    select pr.player_one_id, pr.player_two_id
    into v_player_one, v_player_two
    from public.pairs pr
    where pr.id = v_match.pair_id;

    -- Winner must be null (draw) or one of the pair's players.
    -- Written as explicit comparisons, not NOT IN: player_two_id
    -- can be null, and x NOT IN (a, null) is null, not true.
    if p_winner_id is not null
       and p_winner_id <> v_player_one
       and (v_player_two is null or p_winner_id <> v_player_two) then
        raise exception 'finish_match: invalid_winner';
    end if;

    if v_match.status = 'finished' then
        return query select v_match.status, v_match.winner_id,
                            v_match.score_one, v_match.score_two, true;
        return;
    end if;

    if v_match.status = 'abandoned' then
        select exists (
            select 1 from public.moves mv
            where mv.match_id = p_match_id
        ) into v_has_moves;
        if not v_has_moves then
            -- Nothing was played: leave the row exactly as it is.
            return query select v_match.status, v_match.winner_id,
                                v_match.score_one, v_match.score_two, true;
            return;
        end if;
        -- Abandoned with moves falls through and records the
        -- result like an active match (rematch abandoned it before
        -- the result write landed).
    end if;

    update public.matches m
    set winner_id = p_winner_id,
        score_one = coalesce(p_score_one, 0),
        score_two = coalesce(p_score_two, 0),
        played_at_epoch_ms = (extract(epoch from now()) * 1000)::bigint,
        last_activity = now(),
        status = 'finished'
    where m.id = p_match_id
    returning m.* into v_match;

    return query select v_match.status, v_match.winner_id,
                        v_match.score_one, v_match.score_two, false;
    return;
end;
$$;

revoke execute on function public.finish_match(uuid, uuid, int, int) from public, anon;
grant execute on function public.finish_match(uuid, uuid, int, int) to authenticated;

-- ---------------------------------------------------------------------------
-- 7. server_time: shared clock for the timed games.
-- ---------------------------------------------------------------------------

create or replace function public.server_time()
returns timestamptz
language sql
stable
as $$ select now() $$;

revoke execute on function public.server_time() from public, anon;
grant execute on function public.server_time() to authenticated;
