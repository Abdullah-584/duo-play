-- DuoPlay — Supabase schema
-- Run this whole file once in the Supabase Dashboard: SQL Editor -> New query -> paste -> Run.
-- It is safe to run again: every statement uses IF NOT EXISTS / OR REPLACE / DROP POLICY IF EXISTS.
--
-- Tables mirror the app's domain models and the column names the repositories use:
--   profiles, pairs, matches, moves, streaks, notes, daily_challenges, messages,
--   hearts_transactions, themes_owned, treat_requests, dare_requests, streak_restores
-- Epoch timestamps are bigint milliseconds; dates such as last_played_date are yyyy-MM-dd text.
-- game_type stores the GameType id (lowercase snake-case, e.g. "tic_tac_toe");
-- mode stores the GameMode name (LOCAL, ONLINE, BOT).
-- A pair's second player is null until someone joins with the invite code; the app
-- represents that as an empty string in the Pair model.
-- Row Level Security is enabled on every table: a user can only touch rows that
-- belong to a pair they are a member of (player_one_id or player_two_id = auth.uid()).

-- ---------------------------------------------------------------------------
-- Tables
-- ---------------------------------------------------------------------------

create table if not exists public.profiles (
    id uuid primary key default gen_random_uuid(),
    display_name text not null,
    avatar_initials text not null default '',
    level int not null default 1,
    xp int not null default 0,
    coins int not null default 0,
    hearts_balance int not null default 0,
    created_at_epoch_ms bigint not null default 0
);

create table if not exists public.pairs (
    id uuid primary key default gen_random_uuid(),
    player_one_id uuid not null references public.profiles (id) on delete cascade,
    player_two_id uuid references public.profiles (id) on delete cascade,
    invite_code text not null unique,
    created_at_epoch_ms bigint not null default 0,
    streak_days int not null default 0,
    last_played_date text,
    -- Phase 4: epoch ms when the pair was archived by unpair (null = active).
    archived_at_epoch_ms bigint
);

create table if not exists public.matches (
    id uuid primary key default gen_random_uuid(),
    pair_id uuid not null references public.pairs (id) on delete cascade,
    game_type text not null,
    winner_id uuid references public.profiles (id) on delete set null,
    score_one int not null default 0,
    score_two int not null default 0,
    played_at_epoch_ms bigint not null,
    mode text not null default 'LOCAL',
    -- Phase 2: lifecycle of an online match. 'active' while the game is
    -- being played (exactly one active match per pair+game, enforced by
    -- idx_matches_one_active_per_pair_game below), 'finished' once a
    -- result is recorded, 'abandoned' when it ends without one. Stats
    -- and history count only 'finished' rows. The CHECK is added in
    -- the Phase 2 section below (DO block) so it also lands on
    -- databases created before this column existed.
    status text not null default 'active'
);

create table if not exists public.moves (
    id uuid primary key default gen_random_uuid(),
    match_id uuid not null references public.matches (id) on delete cascade,
    pair_id uuid not null references public.pairs (id) on delete cascade,
    player_id uuid references public.profiles (id) on delete set null,
    move_json jsonb not null default '{}'::jsonb,
    sequence int not null default 0,
    created_at_epoch_ms bigint not null default 0
);

create table if not exists public.streaks (
    id uuid primary key default gen_random_uuid(),
    pair_id uuid not null unique references public.pairs (id) on delete cascade,
    current_days int not null default 0,
    longest_days int not null default 0,
    last_played_date text,
    -- Phase 4: streak length as of last_played_date; preserved when the
    -- streak breaks so a restore can bring it back.
    last_streak_days int not null default 0,
    freezes_left int not null default 0,
    next_freeze_earns_at int not null default 7
);

create table if not exists public.notes (
    id uuid primary key default gen_random_uuid(),
    pair_id uuid not null references public.pairs (id) on delete cascade,
    author_id uuid references public.profiles (id) on delete set null,
    title text not null default '',
    body text not null default '',
    is_pinned boolean not null default false,
    is_checklist boolean not null default false,
    checklist_items jsonb not null default '[]'::jsonb,
    reminder_epoch_ms bigint,
    created_at_epoch_ms bigint not null default 0,
    updated_at_epoch_ms bigint not null default 0
);

create table if not exists public.daily_challenges (
    id text primary key,
    pair_id uuid references public.pairs (id) on delete cascade,
    date text not null,
    title text not null,
    description text not null default '',
    game_type text,
    target_count int not null,
    progress int not null default 0,
    xp_reward int not null,
    is_done boolean not null default false,
    unique (date, pair_id)
);

create table if not exists public.messages (
    id uuid primary key default gen_random_uuid(),
    pair_id uuid not null references public.pairs (id) on delete cascade,
    sender_id uuid references public.profiles (id) on delete set null,
    text text not null,
    reaction text,
    sent_at_epoch_ms bigint not null
);

-- Hearts economy (see supabase/migration_hearts.sql for the same tables as
-- an additive migration for projects that ran this schema before 2026-12-09).
create table if not exists public.hearts_transactions (
    id uuid primary key default gen_random_uuid(),
    profile_id uuid not null references public.profiles (id) on delete cascade,
    pair_id uuid not null references public.pairs (id) on delete cascade,
    amount int not null,
    reason text not null,
    match_id uuid references public.matches (id) on delete set null,
    created_at_epoch_ms bigint not null default 0
);

create table if not exists public.themes_owned (
    id uuid primary key default gen_random_uuid(),
    profile_id uuid not null references public.profiles (id) on delete cascade,
    theme_id text not null,
    purchased_at_epoch_ms bigint not null default 0,
    unique (profile_id, theme_id)
);

create table if not exists public.treat_requests (
    id uuid primary key default gen_random_uuid(),
    pair_id uuid not null references public.pairs (id) on delete cascade,
    from_profile_id uuid references public.profiles (id) on delete set null,
    to_profile_id uuid references public.profiles (id) on delete set null,
    treat_id text not null,
    treat_name text not null,
    cost int not null,
    custom_name text,
    status text not null default 'REQUESTED',
    created_at_epoch_ms bigint not null default 0,
    updated_at_epoch_ms bigint not null default 0
);

create table if not exists public.dare_requests (
    id uuid primary key default gen_random_uuid(),
    pair_id uuid not null references public.pairs (id) on delete cascade,
    from_profile_id uuid references public.profiles (id) on delete set null,
    to_profile_id uuid references public.profiles (id) on delete set null,
    dare_text text not null,
    source_card_id int,
    status text not null default 'SENT',
    created_at_epoch_ms bigint not null default 0,
    updated_at_epoch_ms bigint not null default 0
);

create table if not exists public.streak_restores (
    id uuid primary key default gen_random_uuid(),
    pair_id uuid not null references public.pairs (id) on delete cascade,
    profile_id uuid references public.profiles (id) on delete set null,
    restored_date text not null,
    previous_streak_days int not null default 0,
    cost int not null,
    month_key text not null,
    created_at_epoch_ms bigint not null default 0
);

-- ---------------------------------------------------------------------------
-- Indexes (the columns the repositories filter and sort on)
-- ---------------------------------------------------------------------------

create index if not exists idx_pairs_invite_code on public.pairs (invite_code);
create index if not exists idx_pairs_player_one on public.pairs (player_one_id);
create index if not exists idx_pairs_player_two on public.pairs (player_two_id);
create index if not exists idx_matches_pair_id on public.matches (pair_id);
create index if not exists idx_matches_played_at on public.matches (played_at_epoch_ms desc);
-- Phase 2: at most one active match per (pair, game). Also the
-- concurrency guard for get_or_create_active_match.
create unique index if not exists idx_matches_one_active_per_pair_game
    on public.matches (pair_id, game_type)
    where status = 'active';
create index if not exists idx_moves_pair_id on public.moves (pair_id);
create index if not exists idx_moves_match_id on public.moves (match_id);
create index if not exists idx_streaks_pair_id on public.streaks (pair_id);
create index if not exists idx_notes_pair_id on public.notes (pair_id);
create index if not exists idx_notes_created_at on public.notes (created_at_epoch_ms desc);
create index if not exists idx_daily_challenges_date on public.daily_challenges (date);
create index if not exists idx_messages_pair_id on public.messages (pair_id);
create index if not exists idx_messages_sent_at on public.messages (sent_at_epoch_ms);
create index if not exists idx_hearts_transactions_profile_id on public.hearts_transactions (profile_id);
create index if not exists idx_hearts_transactions_pair_id on public.hearts_transactions (pair_id);
create index if not exists idx_hearts_transactions_created_at on public.hearts_transactions (created_at_epoch_ms desc);
create index if not exists idx_themes_owned_profile_id on public.themes_owned (profile_id);
create index if not exists idx_treat_requests_pair_id on public.treat_requests (pair_id);
create index if not exists idx_treat_requests_created_at on public.treat_requests (created_at_epoch_ms desc);
create index if not exists idx_dare_requests_pair_id on public.dare_requests (pair_id);
create index if not exists idx_dare_requests_created_at on public.dare_requests (created_at_epoch_ms desc);
create index if not exists idx_streak_restores_pair_id on public.streak_restores (pair_id);
create index if not exists idx_streak_restores_month_key on public.streak_restores (month_key);

-- ---------------------------------------------------------------------------
-- Row Level Security
-- ---------------------------------------------------------------------------

alter table public.profiles enable row level security;
alter table public.pairs enable row level security;
alter table public.matches enable row level security;
alter table public.moves enable row level security;
alter table public.streaks enable row level security;
alter table public.notes enable row level security;
alter table public.daily_challenges enable row level security;
alter table public.messages enable row level security;
alter table public.hearts_transactions enable row level security;
alter table public.themes_owned enable row level security;
alter table public.treat_requests enable row level security;
alter table public.dare_requests enable row level security;
alter table public.streak_restores enable row level security;

-- Helper: true when the signed-in user is a member of the given pair.
-- SECURITY DEFINER so the function can read pairs while RLS is on.
create or replace function public.is_pair_member(p_pair_id uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1 from public.pairs
        where id = p_pair_id
          and (player_one_id = auth.uid() or player_two_id = auth.uid())
    );
$$;

-- ---------------------------------------------------------------------------
-- Phase 2: server pairing + shared online match (mirrors
-- supabase/migration_phase2.sql; the migration is what already-live
-- projects run, this section is what a fresh install gets).
-- ---------------------------------------------------------------------------

-- matches.status on databases created from the pre-Phase-2 schema.
alter table public.matches
    add column if not exists status text not null default 'active';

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

-- Backfill for rows created before Phase 2 (no-op on a fresh install):
-- a row with a result is finished, a never-finished start row is
-- abandoned. Known limit: a finished 0-0 draw is indistinguishable
-- from an unfinished start row and backfills as 'abandoned'.
update public.matches
set status = 'finished'
where status = 'active'
  and played_at_epoch_ms is not null
  and (winner_id is not null or score_one > 0 or score_two > 0);

update public.matches
set status = 'abandoned'
where status = 'active';

-- join_pair: atomic invite-code join. SELECT ... FOR UPDATE locks the
-- pair row, so two devices racing the same code serialise. Rejects
-- with 'join_pair: <code>' where code is code_not_found,
-- code_already_used, self_join, already_paired (already a member of
-- ANY pair, including the caller's own waiting pair) or
-- not_authenticated. Returns the updated pair row (SETOF pairs).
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

    -- Phase 3: the pairs_guard trigger (Phase 3 section below) lets
    -- this through only because the flag is set: it is the one legal
    -- way to set the second member, and only from empty.
    perform set_config('duoplay.internal_write', 'on', true);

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

-- get_or_create_active_match: both phones get the SAME match id for
-- one pair+game. Fast-path SELECT, else INSERT ... ON CONFLICT on the
-- partial unique index (a racing caller wins, the loser re-reads).
-- Rejects with 'get_or_create_active_match: not_authenticated',
-- 'not_pair_member' or (defensively) 'no_active_match'. Returns
-- TABLE(match_id uuid); the start row is mode 'ONLINE', 0-0, 'active'.
-- Phase 7 (end of file) supersedes this with a wider return type;
-- the DROP keeps a re-run of this whole file working, since CREATE
-- OR REPLACE cannot change a function's return type.
drop function if exists public.get_or_create_active_match(uuid, text);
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

-- end_match: sets an active match to 'finished' or 'abandoned' and
-- returns the resulting status. Only a member of the match's pair may
-- end it. Ending an already finished/abandoned match is a harmless
-- no-op returning its current status, so a double end can never
-- resurrect or re-finish a match. Rejects with 'end_match:
-- not_authenticated | invalid_status | match_not_found |
-- not_pair_member'.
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

-- profiles: a user manages their own row; their partner can read it so the
-- partner's name and avatar show up in the app.
drop policy if exists profiles_select on public.profiles;
create policy profiles_select on public.profiles
    for select using (
        id = auth.uid()
        or exists (
            select 1 from public.pairs
            where (player_one_id = auth.uid() and player_two_id = profiles.id)
               or (player_two_id = auth.uid() and player_one_id = profiles.id)
        )
    );

drop policy if exists profiles_insert on public.profiles;
-- Phase 3: a new profile must start at 0 hearts / 0 xp / 0 coins /
-- level 1, whatever the client sends. Economy columns can only be
-- changed by the Phase 3 server functions (see the profiles_guard
-- trigger below); the policy WITH CHECK is the first layer, the
-- trigger is the second.
create policy profiles_insert on public.profiles
    for insert with check (
        id = auth.uid()
        and coalesce(hearts_balance, 0) = 0
        and coalesce(xp, 0) = 0
        and coalesce(coins, 0) = 0
        and coalesce(level, 1) = 1
    );

drop policy if exists profiles_update on public.profiles;
create policy profiles_update on public.profiles
    for update using (id = auth.uid()) with check (id = auth.uid());

-- pairs: members can read and delete their pair. Anyone signed in can create
-- a pair as player one. Joining goes through the join_pair server
-- function (Phase 2); the pairs_guard trigger (Phase 3) blocks any
-- direct UPDATE of a pair, so neither member can replace the other.
-- The pairs_update policy below is kept as a harmless backstop — the
-- trigger is what actually enforces it.
drop policy if exists pairs_select on public.pairs;
create policy pairs_select on public.pairs
    for select using (player_one_id = auth.uid() or player_two_id = auth.uid());

drop policy if exists pairs_insert on public.pairs;
create policy pairs_insert on public.pairs
    for insert with check (player_one_id = auth.uid());

drop policy if exists pairs_update on public.pairs;
create policy pairs_update on public.pairs
    for update using (
        player_one_id = auth.uid() or player_two_id = auth.uid() or player_two_id is null
    )
    with check (player_one_id = auth.uid() or player_two_id = auth.uid());

drop policy if exists pairs_delete on public.pairs;
create policy pairs_delete on public.pairs
    for delete using (player_one_id = auth.uid() or player_two_id = auth.uid());

-- matches, moves, notes, messages, streaks: only the two members of the
-- pair the row belongs to, for every operation.
drop policy if exists matches_all on public.matches;
create policy matches_all on public.matches
    for all using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

-- Phase 7 (end of file) drops moves_all again and leaves only a
-- select policy: submit_move is the only client write path.
drop policy if exists moves_all on public.moves;
create policy moves_all on public.moves
    for all using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

-- Phase 3: notes — shared editing is intended, but author_id must
-- be the creator on insert and can never change (notes_guard
-- trigger below). Content / pin / reminder fields may be edited by
-- either member of the pair.
drop policy if exists notes_all on public.notes;

drop policy if exists notes_select on public.notes;
create policy notes_select on public.notes
    for select using (public.is_pair_member(pair_id));

drop policy if exists notes_insert on public.notes;
create policy notes_insert on public.notes
    for insert with check (
        author_id = auth.uid()
        and public.is_pair_member(pair_id)
    );

drop policy if exists notes_update on public.notes;
create policy notes_update on public.notes
    for update using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

drop policy if exists notes_delete on public.notes;
create policy notes_delete on public.notes
    for delete using (public.is_pair_member(pair_id));

-- Phase 3: messages — the sender is always the signed-in user, only
-- the sender may delete, and text / sender / pair are immutable
-- (messages_guard trigger below; reactions may still change).
drop policy if exists messages_all on public.messages;

drop policy if exists messages_select on public.messages;
create policy messages_select on public.messages
    for select using (public.is_pair_member(pair_id));

drop policy if exists messages_insert on public.messages;
create policy messages_insert on public.messages
    for insert with check (
        sender_id = auth.uid()
        and public.is_pair_member(pair_id)
    );

drop policy if exists messages_update on public.messages;
create policy messages_update on public.messages
    for update using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

drop policy if exists messages_delete on public.messages;
create policy messages_delete on public.messages
    for delete using (sender_id = auth.uid());

drop policy if exists streaks_all on public.streaks;
create policy streaks_all on public.streaks
    for all using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

-- Phase 3: daily_challenges are server/seed data only — no client
-- writes. Nothing in the app writes this table. Select-only here,
-- plus a REVOKE in the Phase 3 section below.
drop policy if exists daily_challenges_all on public.daily_challenges;
drop policy if exists daily_challenges_select on public.daily_challenges;
create policy daily_challenges_select on public.daily_challenges
    for select using (pair_id is null or public.is_pair_member(pair_id));

-- Phase 3: hearts_transactions is read-only for the client. A user
-- reads their own rows, or rows of a pair they belong to (so the
-- partner's earnings show up in the pair history). The ledger is
-- written only by the Phase 3 server functions (the section 2
-- REVOKE in the Phase 3 section below is the second layer). The old
-- insert/update policies are dropped, not replaced.
drop policy if exists hearts_transactions_select on public.hearts_transactions;
create policy hearts_transactions_select on public.hearts_transactions
    for select using (
        profile_id = auth.uid()
        or public.is_pair_member(pair_id)
    );

drop policy if exists hearts_transactions_insert on public.hearts_transactions;
drop policy if exists hearts_transactions_update on public.hearts_transactions;

-- Phase 3: themes_owned is read-only for the client; themes are
-- bought through buy_theme. Select-only here, plus the REVOKE below.
drop policy if exists themes_owned_all on public.themes_owned;
drop policy if exists themes_owned_select on public.themes_owned;
create policy themes_owned_select on public.themes_owned
    for select using (profile_id = auth.uid());

-- Phase 3: treat_requests, dare_requests, streak_restores are
-- read-only for the client. Rows are created and their status is
-- changed only through the Phase 3 server functions
-- (request_treat / respond_treat / send_dare / respond_dare /
-- restore_streak); the status triggers below are the backstop for
-- direct writes. Select-only here, plus the REVOKE below.
drop policy if exists treat_requests_all on public.treat_requests;
drop policy if exists treat_requests_select on public.treat_requests;
create policy treat_requests_select on public.treat_requests
    for select using (public.is_pair_member(pair_id));

drop policy if exists dare_requests_all on public.dare_requests;
drop policy if exists dare_requests_select on public.dare_requests;
create policy dare_requests_select on public.dare_requests
    for select using (public.is_pair_member(pair_id));

drop policy if exists streak_restores_all on public.streak_restores;
drop policy if exists streak_restores_select on public.streak_restores;
create policy streak_restores_select on public.streak_restores
    for select using (public.is_pair_member(pair_id));

-- ---------------------------------------------------------------------------
-- Realtime: live match moves and chat messages
-- ---------------------------------------------------------------------------

-- Phase 3: these were bare ALTER PUBLICATION statements, which
-- fail with duplicate_object on a second run. DO blocks are
-- no-ops when the tables are already published.
do $$
begin
    alter publication supabase_realtime add table public.matches;
exception when duplicate_object then null;
end $$;

do $$
begin
    alter publication supabase_realtime add table public.moves;
exception when duplicate_object then null;
end $$;

do $$
begin
    alter publication supabase_realtime add table public.messages;
exception when duplicate_object then null;
end $$;

-- Phase 2: the inviter's app subscribes to pairs updates so
-- PairingScreen refreshes the moment the partner joins. RLS still
-- applies to the realtime feed: a user only receives changes for
-- pairs they can SELECT, i.e. their own pair.
do $$
begin
    alter publication supabase_realtime add table public.pairs;
exception when duplicate_object then null;
end $$;

-- Hearts tables (DO blocks so re-running this file does not fail when a
-- table is already in the publication).
do $$
begin
    alter publication supabase_realtime add table public.hearts_transactions;
exception when duplicate_object then null;
end $$;

do $$
begin
    alter publication supabase_realtime add table public.treat_requests;
exception when duplicate_object then null;
end $$;

do $$
begin
    alter publication supabase_realtime add table public.dare_requests;
exception when duplicate_object then null;
end $$;

do $$
begin
    alter publication supabase_realtime add table public.streak_restores;
exception when duplicate_object then null;
end $$;

-- ===========================================================================
-- Phase 3 — database security for the Hearts economy
-- (mirrors supabase/migration_phase3.sql; a fresh install gets the same
-- objects without running the migration. The RLS policy changes for
-- this phase live inline in the policy section above; this section
-- holds the flag helper, idempotency indexes, grants, triggers and
-- the ten SECURITY DEFINER economy functions.)
-- ===========================================================================

-- ---------------------------------------------------------------------------
-- 0. Internal-write flag.
-- ---------------------------------------------------------------------------
-- Server functions set this transaction-local flag before writing
-- protected columns; the triggers below let a write through only
-- when it is set. Direct client statements can never set it
-- (PostgREST exposes no way to set session GUCs), so the triggers
-- are a real backstop, not just documentation. The flag is
-- transaction-local (set_config ..., true), so it never leaks into
-- the next statement.

create or replace function public.duoplay_internal_write()
returns boolean
language sql
stable
as $$
    select current_setting('duoplay.internal_write', true) = 'on';
$$;

-- ---------------------------------------------------------------------------
-- 1. Idempotency indexes.
-- ---------------------------------------------------------------------------
-- A player is paid for one match at most once, whatever the client
-- reports. A daily/milestone reward is paid at most once per player
-- per day (the reason encodes the date). A missed day is restored at
-- most once per pair. The dedupe DELETEs first collapse any doubles
-- the old client-side code already wrote (both phones awarding the
-- same game, a double-tapped daily claim), keeping the earliest row;
-- on a re-run there are no doubles left and the DELETEs match
-- nothing.

delete from public.hearts_transactions a
using public.hearts_transactions b
where a.match_id is not null
  and a.profile_id = b.profile_id
  and a.match_id = b.match_id
  and (a.created_at_epoch_ms, a.id) > (b.created_at_epoch_ms, b.id);

create unique index if not exists idx_hearts_tx_one_match_award
    on public.hearts_transactions (profile_id, match_id)
    where match_id is not null;

delete from public.hearts_transactions a
using public.hearts_transactions b
where (a.reason like 'daily\_%' or a.reason like 'streak\_%')
  and a.profile_id = b.profile_id
  and a.reason = b.reason
  and (a.created_at_epoch_ms, a.id) > (b.created_at_epoch_ms, b.id);

create unique index if not exists idx_hearts_tx_one_daily_or_milestone
    on public.hearts_transactions (profile_id, reason)
    where reason like 'daily\_%' or reason like 'streak\_%';

delete from public.streak_restores a
using public.streak_restores b
where a.pair_id = b.pair_id
  and a.restored_date = b.restored_date
  and (a.created_at_epoch_ms, a.id) > (b.created_at_epoch_ms, b.id);

create unique index if not exists idx_streak_restores_one_per_day
    on public.streak_restores (pair_id, restored_date);

-- ---------------------------------------------------------------------------
-- 2. Grants: no direct economy writes from the client.
-- ---------------------------------------------------------------------------
-- REVOKE is idempotent (revoking a privilege that is not held only
-- warns). Reads are untouched: SELECT grants stay, and the SELECT
-- policies below still apply. The SECURITY DEFINER functions in
-- section 10 run as the table owner and are unaffected.

revoke insert, update, delete on public.hearts_transactions from authenticated;
revoke insert, update, delete on public.themes_owned from authenticated;
revoke insert, update, delete on public.treat_requests from authenticated;
revoke insert, update, delete on public.dare_requests from authenticated;
revoke insert, update, delete on public.streak_restores from authenticated;
revoke insert, update, delete on public.daily_challenges from authenticated;


-- Phase 3 triggers (the matching policies live in the policy section
-- above). Each guard lets a write through only when the server
-- function has set the duoplay.internal_write flag (section 0).

create or replace function public.trg_profiles_guard()
returns trigger
language plpgsql
as $$
begin
    if public.duoplay_internal_write() then
        return new;
    end if;
    if old.hearts_balance is distinct from new.hearts_balance
        or old.xp is distinct from new.xp
        or old.coins is distinct from new.coins
        or old.level is distinct from new.level
        or old.id is distinct from new.id then
        raise exception 'profiles: hearts_balance, xp, coins and level are server-managed';
    end if;
    return new;
end;
$$;

drop trigger if exists profiles_guard on public.profiles;
create trigger profiles_guard
    before update on public.profiles
    for each row execute function public.trg_profiles_guard();


create or replace function public.trg_messages_guard()
returns trigger
language plpgsql
as $$
begin
    if public.duoplay_internal_write() then
        return new;
    end if;
    if old.text is distinct from new.text
        or old.sender_id is distinct from new.sender_id
        or old.pair_id is distinct from new.pair_id
        or old.sent_at_epoch_ms is distinct from new.sent_at_epoch_ms then
        raise exception 'messages: text, sender and pair are immutable';
    end if;
    return new;
end;
$$;

drop trigger if exists messages_guard on public.messages;
create trigger messages_guard
    before update on public.messages
    for each row execute function public.trg_messages_guard();


create or replace function public.trg_notes_guard()
returns trigger
language plpgsql
as $$
begin
    if public.duoplay_internal_write() then
        return new;
    end if;
    if old.author_id is distinct from new.author_id
        or old.pair_id is distinct from new.pair_id
        or old.id is distinct from new.id then
        raise exception 'notes: author and pair are immutable';
    end if;
    return new;
end;
$$;

drop trigger if exists notes_guard on public.notes;
create trigger notes_guard
    before update on public.notes
    for each row execute function public.trg_notes_guard();


create or replace function public.trg_treat_requests_guard()
returns trigger
language plpgsql
as $$
begin
    if public.duoplay_internal_write() then
        return new;
    end if;
    -- Only status (and its timestamp) may change, never who, what
    -- or how much the treat costs.
    if old.pair_id is distinct from new.pair_id
        or old.from_profile_id is distinct from new.from_profile_id
        or old.to_profile_id is distinct from new.to_profile_id
        or old.treat_id is distinct from new.treat_id
        or old.treat_name is distinct from new.treat_name
        or old.cost is distinct from new.cost
        or old.custom_name is distinct from new.custom_name
        or old.created_at_epoch_ms is distinct from new.created_at_epoch_ms then
        raise exception 'treat_requests: only the status may change';
    end if;
    -- Only the recipient may change the status (the sender cannot
    -- accept their own treat).
    if auth.uid() is distinct from old.to_profile_id then
        raise exception 'treat_requests: only the recipient may change the status';
    end if;
    -- REQUESTED -> ACCEPTED / DECLINED, ACCEPTED -> DONE / DECLINED.
    if not (
        (old.status = 'REQUESTED' and new.status in ('ACCEPTED', 'DECLINED'))
        or (old.status = 'ACCEPTED' and new.status in ('DONE', 'DECLINED'))
    ) then
        raise exception 'treat_requests: invalid status transition';
    end if;
    return new;
end;
$$;

drop trigger if exists treat_requests_guard on public.treat_requests;
create trigger treat_requests_guard
    before update on public.treat_requests
    for each row execute function public.trg_treat_requests_guard();

create or replace function public.trg_dare_requests_guard()
returns trigger
language plpgsql
as $$
begin
    if public.duoplay_internal_write() then
        return new;
    end if;
    if old.pair_id is distinct from new.pair_id
        or old.from_profile_id is distinct from new.from_profile_id
        or old.to_profile_id is distinct from new.to_profile_id
        or old.dare_text is distinct from new.dare_text
        or old.source_card_id is distinct from new.source_card_id
        or old.created_at_epoch_ms is distinct from new.created_at_epoch_ms then
        raise exception 'dare_requests: only the status may change';
    end if;
    if auth.uid() is distinct from old.to_profile_id then
        raise exception 'dare_requests: only the recipient may change the status';
    end if;
    -- SENT -> ACCEPTED / DECLINED, ACCEPTED -> COMPLETED / DECLINED.
    if not (
        (old.status = 'SENT' and new.status in ('ACCEPTED', 'DECLINED'))
        or (old.status = 'ACCEPTED' and new.status in ('COMPLETED', 'DECLINED'))
    ) then
        raise exception 'dare_requests: invalid status transition';
    end if;
    return new;
end;
$$;

drop trigger if exists dare_requests_guard on public.dare_requests;
create trigger dare_requests_guard
    before update on public.dare_requests
    for each row execute function public.trg_dare_requests_guard();


-- ---------------------------------------------------------------------------
-- 8. pairs: members may only be set by join_pair.
-- ---------------------------------------------------------------------------
-- No client code updates pairs directly (create inserts, join goes
-- through join_pair, unpair deletes — the delete policy is unchanged).
-- The trigger blocks any direct UPDATE, so neither member can
-- replace the other, swap player one/two, or steal an invite code.
-- join_pair sets the internal flag (section 0) before its update.

create or replace function public.trg_pairs_guard()
returns trigger
language plpgsql
as $$
begin
    if public.duoplay_internal_write() then
        return new;
    end if;
    raise exception 'pairs: pair members may only be set by join_pair';
end;
$$;

drop trigger if exists pairs_guard on public.pairs;
create trigger pairs_guard
    before update on public.pairs
    for each row execute function public.trg_pairs_guard();


-- ---------------------------------------------------------------------------
-- 10. Server functions for the Hearts economy.
-- ---------------------------------------------------------------------------
-- Shared conventions: every function starts with the auth check
-- (auth.uid() is null -> '<name>: not_authenticated') and the pair
-- membership check where a pair is involved. Every function sets
-- search_path = public. Balances are updated only inside the same
-- transaction as the ledger row, so a failure anywhere rolls both
-- back. Amounts are computed server-side from the stored rows, never
-- taken from the caller, except spend_hearts (which only ever
-- decreases the caller's own balance) and restore_streak's cost
-- (which is checked against the server-computed price).
-- All timestamps are epoch milliseconds from the server clock.

-- ---------------------------------------------------------------------------
-- 10a. award_match_hearts(p_match_id uuid) -> int (caller's balance)
-- ---------------------------------------------------------------------------
-- Pays BOTH members of the pair for one finished match, from the
-- stored match row: winner 10 (5 vs the bot), draw 3 each, loss 1.
-- In BOT mode only the caller (the human) is paid — the "partner"
-- slot is the bot. Verifies the match exists, is 'finished', and
-- belongs to the caller's pair. Idempotent: the
-- idx_hearts_tx_one_match_award index plus ON CONFLICT DO NOTHING
-- makes a second call for the same match a no-op (the client calls
-- this once per player per game; the second call pays nobody again).
-- Rejects with 'award_match_hearts: not_authenticated |
-- match_not_found | match_not_finished | not_pair_member'.

create or replace function public.award_match_hearts(p_match_id uuid)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_match public.matches%rowtype;
    v_pair public.pairs%rowtype;
    v_player uuid;
    v_amount int;
    v_reason text;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'award_match_hearts: not_authenticated';
    end if;

    select * into v_match from public.matches where id = p_match_id;
    if not found then
        raise exception 'award_match_hearts: match_not_found';
    end if;
    if v_match.status <> 'finished' then
        raise exception 'award_match_hearts: match_not_finished';
    end if;
    if not public.is_pair_member(v_match.pair_id) then
        raise exception 'award_match_hearts: not_pair_member';
    end if;
    select * into v_pair from public.pairs where id = v_match.pair_id;

    perform set_config('duoplay.internal_write', 'on', true);

    for v_player in
        select p from (values (v_pair.player_one_id), (v_pair.player_two_id)) as t(p)
        where p is not null
          and (v_match.mode <> 'BOT' or p = v_me)
    loop
        if v_match.winner_id is null then
            v_amount := 3;
            v_reason := 'match_draw';
        elsif v_match.winner_id = v_player then
            v_amount := case when v_match.mode = 'BOT' then 5 else 10 end;
            v_reason := case when v_match.mode = 'BOT' then 'bot_win' else 'match_win' end;
        else
            v_amount := 1;
            v_reason := 'match_loss';
        end if;

        insert into public.hearts_transactions
            (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
        values
            (v_player, v_match.pair_id, v_amount, v_reason, p_match_id, v_now)
        on conflict (profile_id, match_id) where match_id is not null do nothing;

        if found then
            update public.profiles
            set hearts_balance = hearts_balance + v_amount
            where id = v_player;
        end if;
    end loop;

    return (select hearts_balance from public.profiles where id = v_me);
end;
$$;

revoke execute on function public.award_match_hearts(uuid) from public;
grant execute on function public.award_match_hearts(uuid) to authenticated;

-- ---------------------------------------------------------------------------
-- 10b. claim_daily(p_pair_id uuid, p_kind text, p_date text) -> int
-- ---------------------------------------------------------------------------
-- Pays a daily reward once per player per day: kind 'challenge'
-- pays 15 (reason 'daily_challenge:YYYY-MM-DD'), kind 'task:<id>'
-- pays 5 (reason 'daily_task:<id>:YYYY-MM-DD'). The caller's
-- profile row is locked first, so two concurrent claims cannot
-- both pass the existence check; the unique index is the backstop.
-- The date must be a valid yyyy-MM-dd date not in the future.
-- Rejects with 'claim_daily: not_authenticated | not_pair_member |
-- invalid_date | invalid_kind | already_claimed'.

create or replace function public.claim_daily(p_pair_id uuid, p_kind text, p_date text)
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
begin
    if v_me is null then
        raise exception 'claim_daily: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'claim_daily: not_pair_member';
    end if;
    if p_date !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
        or p_date > to_char(current_date, 'YYYY-MM-DD') then
        raise exception 'claim_daily: invalid_date';
    end if;

    if p_kind = 'challenge' then
        v_amount := 15;
        v_reason := 'daily_challenge:' || p_date;
    elsif p_kind ~ '^task:[A-Za-z0-9_-]+$' then
        v_amount := 5;
        v_reason := 'daily_task:' || substring(p_kind from 6) || ':' || p_date;
    else
        raise exception 'claim_daily: invalid_kind';
    end if;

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
        raise exception 'claim_daily: already_claimed';
    end if;

    update public.profiles
    set hearts_balance = hearts_balance + v_amount
    where id = v_me;

    return (select hearts_balance from public.profiles where id = v_me);
end;
$$;

revoke execute on function public.claim_daily(uuid, text, text) from public;
grant execute on function public.claim_daily(uuid, text, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 10c. award_milestone(p_pair_id uuid, p_days int) -> int
-- ---------------------------------------------------------------------------
-- Streak milestone bonus: 7 days pays 25, 30 days pays 100. The
-- reason encodes the server date ('streak_7:YYYY-MM-DD'), so a
-- milestone pays at most once per day. KNOWN LIMIT: the server
-- cannot verify the streak length yet — streaks still live locally
-- in the app until Phase 4 syncs them — so this trusts the client's
-- report that the milestone was reached, capped to 7/30 and to once
-- per day per milestone.
-- Rejects with 'award_milestone: not_authenticated |
-- not_pair_member | invalid_days | already_claimed'.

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

-- ---------------------------------------------------------------------------
-- 10d. spend_hearts(p_pair_id uuid, p_amount int, p_reason text) -> int
-- ---------------------------------------------------------------------------
-- Generic spend of the caller's own hearts (1-10000, reason is a
-- short slug). Only ever decreases the caller's balance; the caller
-- cannot spend anyone else's hearts, because the balance updated is
-- always auth.uid()'s. Rejects with 'spend_hearts:
-- not_authenticated | not_pair_member | invalid_amount |
-- invalid_reason | profile_not_found | insufficient_hearts'.

create or replace function public.spend_hearts(p_pair_id uuid, p_amount int, p_reason text)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_bal int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'spend_hearts: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'spend_hearts: not_pair_member';
    end if;
    if p_amount is null or p_amount <= 0 or p_amount > 10000 then
        raise exception 'spend_hearts: invalid_amount';
    end if;
    if p_reason is null or length(trim(p_reason)) = 0
        or length(p_reason) > 64
        or p_reason !~ '^[a-z0-9_:.-]+$' then
        raise exception 'spend_hearts: invalid_reason';
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    select hearts_balance into v_bal
    from public.profiles where id = v_me for update;
    if not found then
        raise exception 'spend_hearts: profile_not_found';
    end if;
    if v_bal < p_amount then
        raise exception 'spend_hearts: insufficient_hearts';
    end if;

    update public.profiles
    set hearts_balance = hearts_balance - p_amount
    where id = v_me;

    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, -p_amount, p_reason, null, v_now);

    return (select hearts_balance from public.profiles where id = v_me);
end;
$$;

revoke execute on function public.spend_hearts(uuid, int, text) from public;
grant execute on function public.spend_hearts(uuid, int, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 10e. buy_theme(p_pair_id uuid, p_theme_id text) -> text
-- ---------------------------------------------------------------------------
-- Buys a theme at the server-side price (the client never sends a
-- price). The default theme is owned by everyone and cannot be
-- "bought". The themes_owned insert races safely on its unique
-- index: the second of two concurrent buys sees the row and fails
-- with already_owned instead of charging twice.
-- Rejects with 'buy_theme: not_authenticated | not_pair_member |
-- unknown_theme | already_owned | insufficient_hearts'.

create or replace function public.buy_theme(p_pair_id uuid, p_theme_id text)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_price int;
    v_bal int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'buy_theme: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'buy_theme: not_pair_member';
    end if;

    v_price := case p_theme_id
        when 'midnight_navy' then 0
        when 'rose_blush' then 100
        when 'ocean_teal' then 150
        when 'forest_green' then 200
        when 'sunset_gold' then 250
        when 'lavender_dream' then 300
        when 'crimson_love' then 400
        when 'emerald_luxe' then 500
        else null
    end;
    if v_price is null then
        raise exception 'buy_theme: unknown_theme';
    end if;
    if p_theme_id = 'midnight_navy' then
        raise exception 'buy_theme: already_owned';
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    select hearts_balance into v_bal
    from public.profiles where id = v_me for update;
    if not found then
        raise exception 'buy_theme: profile_not_found';
    end if;
    if exists (
        select 1 from public.themes_owned
        where profile_id = v_me and theme_id = p_theme_id
    ) then
        raise exception 'buy_theme: already_owned';
    end if;
    if v_bal < v_price then
        raise exception 'buy_theme: insufficient_hearts';
    end if;

    insert into public.themes_owned (profile_id, theme_id, purchased_at_epoch_ms)
    values (v_me, p_theme_id, v_now)
    on conflict (profile_id, theme_id) do nothing;
    if not found then
        raise exception 'buy_theme: already_owned';
    end if;

    update public.profiles
    set hearts_balance = hearts_balance - v_price
    where id = v_me;

    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, -v_price, 'theme_purchase', null, v_now);

    return p_theme_id;
end;
$$;

revoke execute on function public.buy_theme(uuid, text) from public;
grant execute on function public.buy_theme(uuid, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 10f. request_treat(p_pair_id, p_treat_id, p_treat_name, p_cost,
--       p_custom_name) -> TABLE (request_id uuid)
-- ---------------------------------------------------------------------------
-- Charges the caller and creates the treat request in one
-- transaction. The recipient is derived server-side (the other
-- member of the pair) — the client cannot address a treat to a
-- stranger. Catalogue treats are validated against the server-side
-- name + price; a custom treat needs a name and a cost of 30-300.
-- Rejects with 'request_treat: not_authenticated | not_pair_member |
-- not_paired | unknown_treat | invalid_treat | invalid_cost |
-- insufficient_hearts'.

create or replace function public.request_treat(
    p_pair_id uuid, p_treat_id text, p_treat_name text, p_cost int, p_custom_name text
)
returns table (request_id uuid)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_pair public.pairs%rowtype;
    v_to uuid;
    v_name text;
    v_price int;
    v_bal int;
    v_id uuid;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'request_treat: not_authenticated';
    end if;
    select * into v_pair from public.pairs where id = p_pair_id;
    if not found or not public.is_pair_member(p_pair_id) then
        raise exception 'request_treat: not_pair_member';
    end if;
    v_to := case when v_pair.player_one_id = v_me then v_pair.player_two_id else v_pair.player_one_id end;
    if v_to is null then
        raise exception 'request_treat: not_paired';
    end if;

    if p_treat_id = 'custom' then
        if p_custom_name is null or length(trim(p_custom_name)) = 0
            or length(p_custom_name) > 100 then
            raise exception 'request_treat: invalid_treat';
        end if;
        if p_cost is null or p_cost < 30 or p_cost > 300 then
            raise exception 'request_treat: invalid_cost';
        end if;
        v_name := trim(p_custom_name);
    else
        select name, price into v_name, v_price
        from (values
            ('coffee_treat', 'Coffee Treat', 50),
            ('dessert_treat', 'Dessert Treat', 60),
            ('movie_night', 'Movie Night', 100),
            ('favourite_meal', 'Favourite Meal', 120),
            ('relax_treat', 'Relax Treat', 150),
            ('surprise_date', 'Surprise Date', 200)
        ) as catalogue(id, name, price)
        where id = p_treat_id;
        if not found then
            raise exception 'request_treat: unknown_treat';
        end if;
        if p_treat_name is distinct from v_name or p_cost is distinct from v_price then
            raise exception 'request_treat: invalid_cost';
        end if;
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    select hearts_balance into v_bal
    from public.profiles where id = v_me for update;
    if not found then
        raise exception 'request_treat: profile_not_found';
    end if;
    if v_bal < p_cost then
        raise exception 'request_treat: insufficient_hearts';
    end if;

    update public.profiles
    set hearts_balance = hearts_balance - p_cost
    where id = v_me;

    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, -p_cost, 'treat', null, v_now);

    insert into public.treat_requests
        (pair_id, from_profile_id, to_profile_id, treat_id, treat_name, cost,
         custom_name, status, created_at_epoch_ms, updated_at_epoch_ms)
    values
        (p_pair_id, v_me, v_to, p_treat_id, v_name, p_cost,
         case when p_treat_id = 'custom' then v_name else null end,
         'REQUESTED', v_now, v_now)
    returning id into v_id;

    return query select v_id;
    return;
end;
$$;

revoke execute on function public.request_treat(uuid, text, text, int, text) from public;
grant execute on function public.request_treat(uuid, text, text, int, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 10g. respond_treat(p_treat_id uuid, p_status text) -> text
-- ---------------------------------------------------------------------------
-- Only the recipient may change a treat's status, and only along
-- REQUESTED -> ACCEPTED / DECLINED, ACCEPTED -> DONE / DECLINED.
-- Accepting/completing is a social promise, not a second payment.
-- Rejects with 'respond_treat: not_authenticated | not_found |
-- not_pair_member | not_recipient | invalid_status |
-- invalid_transition'.

create or replace function public.respond_treat(p_treat_id uuid, p_status text)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_row public.treat_requests%rowtype;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'respond_treat: not_authenticated';
    end if;
    select * into v_row from public.treat_requests where id = p_treat_id;
    if not found then
        raise exception 'respond_treat: not_found';
    end if;
    if not public.is_pair_member(v_row.pair_id) then
        raise exception 'respond_treat: not_pair_member';
    end if;
    if v_row.to_profile_id is distinct from v_me then
        raise exception 'respond_treat: not_recipient';
    end if;
    if p_status not in ('ACCEPTED', 'DECLINED', 'DONE') then
        raise exception 'respond_treat: invalid_status';
    end if;
    if not (
        (v_row.status = 'REQUESTED' and p_status in ('ACCEPTED', 'DECLINED'))
        or (v_row.status = 'ACCEPTED' and p_status in ('DONE', 'DECLINED'))
    ) then
        raise exception 'respond_treat: invalid_transition';
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    update public.treat_requests
    set status = p_status, updated_at_epoch_ms = v_now
    where id = p_treat_id;

    return p_status;
end;
$$;

revoke execute on function public.respond_treat(uuid, text) from public;
grant execute on function public.respond_treat(uuid, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 10h. send_dare(p_pair_id, p_dare_text, p_source_card_id)
--       -> TABLE (request_id uuid)
-- ---------------------------------------------------------------------------
-- Charges the sender 20 hearts and creates the dare in one
-- transaction. The recipient is derived server-side. The cost is
-- not refunded when the dare is declined (documented app behaviour).
-- Rejects with 'send_dare: not_authenticated | not_pair_member |
-- not_paired | invalid_dare | insufficient_hearts'.

create or replace function public.send_dare(
    p_pair_id uuid, p_dare_text text, p_source_card_id int
)
returns table (request_id uuid)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_pair public.pairs%rowtype;
    v_to uuid;
    v_text text;
    v_bal int;
    v_id uuid;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'send_dare: not_authenticated';
    end if;
    select * into v_pair from public.pairs where id = p_pair_id;
    if not found or not public.is_pair_member(p_pair_id) then
        raise exception 'send_dare: not_pair_member';
    end if;
    v_to := case when v_pair.player_one_id = v_me then v_pair.player_two_id else v_pair.player_one_id end;
    if v_to is null then
        raise exception 'send_dare: not_paired';
    end if;

    v_text := trim(coalesce(p_dare_text, ''));
    if length(v_text) = 0 or length(v_text) > 500 then
        raise exception 'send_dare: invalid_dare';
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    select hearts_balance into v_bal
    from public.profiles where id = v_me for update;
    if not found then
        raise exception 'send_dare: profile_not_found';
    end if;
    if v_bal < 20 then
        raise exception 'send_dare: insufficient_hearts';
    end if;

    update public.profiles
    set hearts_balance = hearts_balance - 20
    where id = v_me;

    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, -20, 'dare_send', null, v_now);

    insert into public.dare_requests
        (pair_id, from_profile_id, to_profile_id, dare_text, source_card_id,
         status, created_at_epoch_ms, updated_at_epoch_ms)
    values
        (p_pair_id, v_me, v_to, v_text, p_source_card_id,
         'SENT', v_now, v_now)
    returning id into v_id;

    return query select v_id;
    return;
end;
$$;

revoke execute on function public.send_dare(uuid, text, int) from public;
grant execute on function public.send_dare(uuid, text, int) to authenticated;

-- ---------------------------------------------------------------------------
-- 10i. respond_dare(p_dare_id uuid, p_status text) -> text
-- ---------------------------------------------------------------------------
-- Only the recipient may change a dare's status, and only along
-- SENT -> ACCEPTED / DECLINED, ACCEPTED -> COMPLETED / DECLINED.
-- Completing an accepted dare pays the recipient 10 hearts in the
-- SAME transaction — and because the status guard lets the
-- ACCEPTED -> COMPLETED transition happen exactly once, the reward
-- can never be paid twice.
-- Rejects with 'respond_dare: not_authenticated | not_found |
-- not_pair_member | not_recipient | invalid_status |
-- invalid_transition'.

create or replace function public.respond_dare(p_dare_id uuid, p_status text)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_row public.dare_requests%rowtype;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'respond_dare: not_authenticated';
    end if;
    select * into v_row from public.dare_requests where id = p_dare_id;
    if not found then
        raise exception 'respond_dare: not_found';
    end if;
    if not public.is_pair_member(v_row.pair_id) then
        raise exception 'respond_dare: not_pair_member';
    end if;
    if v_row.to_profile_id is distinct from v_me then
        raise exception 'respond_dare: not_recipient';
    end if;
    if p_status not in ('ACCEPTED', 'DECLINED', 'COMPLETED') then
        raise exception 'respond_dare: invalid_status';
    end if;
    if not (
        (v_row.status = 'SENT' and p_status in ('ACCEPTED', 'DECLINED'))
        or (v_row.status = 'ACCEPTED' and p_status in ('COMPLETED', 'DECLINED'))
    ) then
        raise exception 'respond_dare: invalid_transition';
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    update public.dare_requests
    set status = p_status, updated_at_epoch_ms = v_now
    where id = p_dare_id;

    if p_status = 'COMPLETED' then
        insert into public.hearts_transactions
            (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
        values
            (v_me, v_row.pair_id, 10, 'dare_reward', null, v_now);

        update public.profiles
        set hearts_balance = hearts_balance + 10
        where id = v_me;
    end if;

    return p_status;
end;
$$;

revoke execute on function public.respond_dare(uuid, text) from public;
grant execute on function public.respond_dare(uuid, text) to authenticated;

-- ---------------------------------------------------------------------------
-- 10j. restore_streak(p_pair_id, p_missed_date, p_previous_days,
--       p_cost) -> int (caller's balance)
-- ---------------------------------------------------------------------------
-- Charges for a streak restore and records it atomically. The price
-- is computed server-side from the restores already used this month
-- (50 first, 100 second, at most 2) — a client-reported cost that
-- does not match is rejected. The month key comes from the server
-- date, never the client. An advisory lock per pair serialises
-- concurrent restores so the monthly count cannot be overrun. The
-- same missed day can be restored at most once (unique index).
-- The server streaks row is updated too (last_played_date =
-- missed day, current_days = previous length); the app still reads
-- its local streak until Phase 4 syncs streaks through the
-- database, so this row is the server-side record for now.
-- KNOWN LIMIT: the exactly-one-day-missed eligibility is still
-- enforced client-side (StreakRestoreEngine) — the server has no
-- authoritative streak history yet.
-- Rejects with 'restore_streak: not_authenticated | not_pair_member |
-- invalid_date | limit_reached | wrong_cost |
-- already_restored | insufficient_hearts'.
-- (2026-12-11: 'invalid_days' was removed in Phase 4 — the
-- client-reported previous length is ignored, so it is not validated.)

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
begin
    if v_me is null then
        raise exception 'restore_streak: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'restore_streak: not_pair_member';
    end if;
    if p_missed_date !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
        or p_missed_date >= to_char(current_date, 'YYYY-MM-DD') then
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
    if exists (
        select 1 from public.streak_restores
        where pair_id = p_pair_id and restored_date = p_missed_date
    ) then
        raise exception 'restore_streak: already_restored';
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
        (p_pair_id, v_me, p_missed_date, p_previous_days, p_cost,
         v_month_key, v_now);

    insert into public.streaks (pair_id, current_days, longest_days, last_played_date)
    values (p_pair_id, p_previous_days, p_previous_days, p_missed_date)
    on conflict (pair_id) do update set
        current_days = excluded.current_days,
        last_played_date = excluded.last_played_date,
        longest_days = greatest(public.streaks.longest_days, excluded.current_days);

    return (select hearts_balance from public.profiles where id = v_me);
end;
$$;

revoke execute on function public.restore_streak(uuid, text, int, int) from public;
grant execute on function public.restore_streak(uuid, text, int, int) to authenticated;

-- ===========================================================================
-- Phase 4 — streak sync, streak restore, unpair archive
-- (mirrors supabase/migration_phase4.sql; a fresh install gets the same
-- objects without running the migration. The new columns above are
-- already in the CREATE TABLEs; the ALTERs below are no-ops there and
-- land the columns on databases created from the older schema.)
-- ===========================================================================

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

-- ==========================================================================
-- 7. Phase 5 (release readiness): account deletion.
-- ==========================================================================
-- delete_my_account(): see supabase/migration_phase5.sql for the full
-- scope decision. In short: the caller's own rows (profile, hearts,
-- themes, treats, dares, restores, own notes/messages) and the auth
-- user are deleted; shared matches/moves and a surviving pair (with
-- the partner promoted to player one) are kept; a sole-member pair
-- is deleted with its history.

-- ---------------------------------------------------------------------------
-- delete_my_account(): delete the caller's own data, then the auth user.
-- ---------------------------------------------------------------------------
create or replace function public.delete_my_account()
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_pair record;
begin
    if v_me is null then
        raise exception 'delete_my_account: not_authenticated';
    end if;

    -- The pairs_guard trigger lets this through only with the flag
    -- set (same pattern as join_pair / archive_pair).
    perform set_config('duoplay.internal_write', 'on', true);

    -- 1. Pairs: transfer or delete, BEFORE the profile row goes.
    for v_pair in
        select id, player_one_id, player_two_id
        from public.pairs
        where player_one_id = v_me or player_two_id = v_me
    loop
        if v_pair.player_two_id is null then
            -- Sole member: the pair (and, by cascade, its matches,
            -- moves and streak row) goes with the account.
            delete from public.pairs where id = v_pair.id;
        elsif v_pair.player_two_id = v_me then
            update public.pairs
            set player_two_id = null
            where id = v_pair.id;
        else
            -- Caller is player one and a partner remains: promote
            -- the partner so the pair (and its history) survives.
            update public.pairs
            set player_one_id = v_pair.player_two_id,
                player_two_id = null
            where id = v_pair.id;
        end if;
    end loop;

    -- 2. The caller's own rows. (The profile delete in step 3 would
    -- cascade most of these anyway; deleting explicitly keeps the
    -- intent readable and covers the SET NULL cases.)
    delete from public.hearts_transactions where profile_id = v_me;
    delete from public.themes_owned where profile_id = v_me;
    delete from public.treat_requests where from_profile_id = v_me or to_profile_id = v_me;
    delete from public.dare_requests where from_profile_id = v_me or to_profile_id = v_me;
    delete from public.streak_restores where profile_id = v_me;
    delete from public.notes where author_id = v_me;
    delete from public.messages where sender_id = v_me;

    -- 3. The profile row. Remaining references (matches.winner_id,
    -- moves.player_id, notes.author_id, treat/dare from/to) are
    -- ON DELETE SET NULL and become NULL; pairs were already handled.
    delete from public.profiles where id = v_me;

    -- 4. The auth user itself. No-op when the id has no auth row
    -- (e.g. the SQL-test users, which are profile rows only).
    delete from auth.users where id = v_me;
    return;
end;
$$;

revoke execute on function public.delete_my_account() from public;
grant execute on function public.delete_my_account() to authenticated;

-- ==========================================================================
-- Phase 6 (v1.19, Fixes 2 + 3): server-banked XP + level curve,
-- all-tasks bonus.
-- Identical to supabase/migration_phase6.sql (same objects, same order);
-- a fresh install gets them from this file, a live project from the
-- migration. See the migration file for the full documentation.
-- ==========================================================================

-- ---------------------------------------------------------------------------
-- 1. xp_transactions ledger.
-- ---------------------------------------------------------------------------
-- Mirrors hearts_transactions: one row per XP award, with the same
-- idempotency keys (one match award per player per match; one daily /
-- milestone XP award per player per reason). profiles.xp / level are
-- the balances; this table is the audit trail. ON DELETE CASCADE on
-- profile_id / pair_id: deleting a profile (delete_my_account) or a
-- pair removes its XP rows with it, so no extra step is needed there.

create table if not exists public.xp_transactions (
    id uuid primary key default gen_random_uuid(),
    profile_id uuid not null references public.profiles (id) on delete cascade,
    pair_id uuid not null references public.pairs (id) on delete cascade,
    amount int not null,
    reason text not null,
    match_id uuid references public.matches (id) on delete set null,
    created_at_epoch_ms bigint not null default 0
);

create index if not exists idx_xp_transactions_profile_id on public.xp_transactions (profile_id);
create index if not exists idx_xp_transactions_pair_id on public.xp_transactions (pair_id);
create index if not exists idx_xp_transactions_created_at on public.xp_transactions (created_at_epoch_ms desc);

alter table public.xp_transactions enable row level security;

-- A player is paid XP for one match at most once, whatever the client
-- reports. A daily / milestone XP reward is paid at most once per
-- player per reason (the reason encodes the date).
create unique index if not exists idx_xp_tx_one_match_award
    on public.xp_transactions (profile_id, match_id)
    where match_id is not null;

create unique index if not exists idx_xp_tx_one_daily_or_milestone
    on public.xp_transactions (profile_id, reason)
    where reason like 'xp\_daily\_%' or reason like 'xp\_streak\_%';

-- Reads only: a pair member may read the pair's XP rows (the same
-- rule as hearts_transactions); writes are revoked below and happen
-- only in the server functions in sections 3-5.
drop policy if exists xp_transactions_select on public.xp_transactions;
create policy xp_transactions_select on public.xp_transactions
    for select using (public.is_pair_member(pair_id));

revoke insert, update, delete on public.xp_transactions from authenticated;

-- ---------------------------------------------------------------------------
-- 2. The level curve.
-- ---------------------------------------------------------------------------
-- ONE formula, implemented identically in Kotlin
-- (domain/engine/LevelCurve.kt) and here. XP needed to REACH level L
-- (cumulative) = 25 * (L-1) * (L+2). level_for_xp inverts it by
-- solving 25*(k^2+3k) <= xp for k = L-1, then corrects any float
-- rounding at exact boundaries with integer threshold checks, so a
-- boundary value (100, 250, ..., 2700) always lands on the higher
-- level. apply_xp_gain is the single writer of profiles.xp/level:
-- it adds the XP and recomputes the level from the new total in one
-- UPDATE, so xp and level can never disagree. It runs under the
-- caller's SECURITY DEFINER function (which sets the internal-write
-- flag first, so the profiles_guard trigger lets it through).

create or replace function public.xp_threshold_for_level(p_level int)
returns bigint
language sql
immutable
as $$
    select case
        when p_level is null or p_level <= 1 then 0::bigint
        else 25::bigint * (p_level - 1) * (p_level + 2)
    end;
$$;

create or replace function public.level_for_xp(p_xp int)
returns int
language plpgsql
immutable
as $$
declare
    v_xp int := greatest(coalesce(p_xp, 0), 0);
    v_level int;
begin
    -- Invert 25*(k^2+3k) <= xp with k = L-1:
    -- k = (-3 + sqrt(9 + 4*xp/25)) / 2, level = k + 1.
    v_level := 1 + floor((-3 + sqrt(9 + 4 * v_xp::double precision / 25)) / 2)::int;
    -- Correct any float rounding at exact boundaries with integer
    -- threshold checks (threshold(L+1) = 25*L*(L+3)).
    while 25::bigint * v_level * (v_level + 3) <= v_xp loop
        v_level := v_level + 1;
    end loop;
    while v_level > 1 and 25::bigint * (v_level - 1) * (v_level + 2) > v_xp loop
        v_level := v_level - 1;
    end loop;
    return v_level;
end;
$$;

create or replace function public.apply_xp_gain(p_profile_id uuid, p_amount int)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_new int;
begin
    update public.profiles
    set xp = xp + p_amount,
        level = public.level_for_xp(xp + p_amount)
    where id = p_profile_id
    returning xp into v_new;
    return v_new;
end;
$$;

revoke execute on function public.xp_threshold_for_level(int) from public;
grant execute on function public.xp_threshold_for_level(int) to authenticated;
revoke execute on function public.level_for_xp(int) from public;
grant execute on function public.level_for_xp(int) to authenticated;
revoke execute on function public.apply_xp_gain(uuid, int) from public;
-- apply_xp_gain is intentionally NOT granted to authenticated: it is
-- an internal helper, called only by the SECURITY DEFINER economy
-- functions below (which run as the table owner).

-- ---------------------------------------------------------------------------
-- 3. award_match_xp(p_match_id uuid)
--    -> TABLE (xp_gained int, total_xp int, level int)
-- ---------------------------------------------------------------------------
-- Banks XP for BOTH members of the pair for one finished match, from
-- the stored match row: winner 40 (20 vs the bot), draw 20 each,
-- loss 10. In BOT mode only the caller (the human) is paid — the
-- "partner" slot is the bot. Verifies the match exists, is
-- 'finished', and belongs to the caller's pair. Idempotent: the
-- idx_xp_tx_one_match_award index plus ON CONFLICT DO NOTHING makes
-- a second call for the same match pay 0 (it returns xp_gained 0
-- with the caller's current total and level). Each player's level is
-- recomputed from their new xp in the same transaction.
-- Rejects with 'award_match_xp: not_authenticated |
-- match_not_found | match_not_finished | not_pair_member'.

create or replace function public.award_match_xp(p_match_id uuid)
returns table (xp_gained int, total_xp int, level int)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_match public.matches%rowtype;
    v_pair public.pairs%rowtype;
    v_player uuid;
    v_amount int;
    v_reason text;
    v_my_gained int := 0;
    v_my_total int := 0;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'award_match_xp: not_authenticated';
    end if;

    select * into v_match from public.matches where id = p_match_id;
    if not found then
        raise exception 'award_match_xp: match_not_found';
    end if;
    if v_match.status <> 'finished' then
        raise exception 'award_match_xp: match_not_finished';
    end if;
    if not public.is_pair_member(v_match.pair_id) then
        raise exception 'award_match_xp: not_pair_member';
    end if;
    select * into v_pair from public.pairs where id = v_match.pair_id;

    perform set_config('duoplay.internal_write', 'on', true);

    for v_player in
        select p from (values (v_pair.player_one_id), (v_pair.player_two_id)) as t(p)
        where p is not null
          and (v_match.mode <> 'BOT' or p = v_me)
    loop
        if v_match.winner_id is null then
            v_amount := 20;
            v_reason := 'xp_match_draw';
        elsif v_match.winner_id = v_player then
            v_amount := case when v_match.mode = 'BOT' then 20 else 40 end;
            v_reason := case when v_match.mode = 'BOT' then 'xp_bot_win' else 'xp_match_win' end;
        else
            v_amount := 10;
            v_reason := 'xp_match_loss';
        end if;

        insert into public.xp_transactions
            (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
        values
            (v_player, v_match.pair_id, v_amount, v_reason, p_match_id, v_now)
        on conflict (profile_id, match_id) where match_id is not null do nothing;

        if found then
            if v_player = v_me then
                v_my_gained := v_amount;
                v_my_total := public.apply_xp_gain(v_player, v_amount);
            else
                perform public.apply_xp_gain(v_player, v_amount);
            end if;
        end if;
    end loop;

    -- A repeat call pays nobody, so v_my_total is still 0: read the
    -- caller's current total back instead of reporting 0.
    if v_my_total = 0 then
        select xp into v_my_total from public.profiles where id = v_me;
        v_my_total := coalesce(v_my_total, 0);
    end if;

    return query select v_my_gained, v_my_total, public.level_for_xp(v_my_total);
    return;
end;
$$;

revoke execute on function public.award_match_xp(uuid) from public;
grant execute on function public.award_match_xp(uuid) to authenticated;

-- ---------------------------------------------------------------------------
-- 4. claim_daily(p_pair_id uuid, p_kind text, p_date text, p_xp int)
--    -> TABLE (hearts_balance int, xp_gained int, total_xp int, level int)
-- ---------------------------------------------------------------------------
-- 4-argument OVERLOAD of the Phase 3 claim_daily. The 3-argument
-- function is NOT redefined here — it keeps its exact behaviour
-- (hearts 15 challenge / 5 task, once per day, same error codes) and
-- its tests_phase3 assertions still hold. This overload calls it to
-- bank the hearts, then banks the XP atomically in the same
-- transaction: a failure anywhere (already claimed, invalid XP)
-- rolls both back, so hearts can never land without their XP.
--
-- Why the XP amount comes from the caller: DailyChallengeEngine
-- generates xpReward client-side with Kotlin Random seeded from the
-- date hash (challenge 50-150 step 10, task 50-100 step 10), which
-- Postgres cannot reproduce. The overload therefore VALIDATES the
-- amount (range + step of 10) before any write and rejects anything
-- else with 'claim_daily: invalid_xp'. The trust is bounded: at most
-- 150 XP, once per day per kind, and the claim itself is still gated
-- by the once-per-day hearts ledger.
-- Rejects with 'claim_daily: not_authenticated | not_pair_member |
-- invalid_date | invalid_kind | invalid_xp | already_claimed'
-- (the first five come from the 3-argument function it calls).

create or replace function public.claim_daily(p_pair_id uuid, p_kind text, p_date text, p_xp int)
returns table (hearts_balance int, xp_gained int, total_xp int, level int)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_balance int;
    v_reason text;
    v_total_xp int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'claim_daily: not_authenticated';
    end if;

    -- Validate the XP BEFORE any write: an invalid amount must not
    -- bank hearts and then fail.
    if p_kind = 'challenge' then
        if p_xp is null or p_xp < 50 or p_xp > 150 or p_xp % 10 <> 0 then
            raise exception 'claim_daily: invalid_xp';
        end if;
        v_reason := 'xp_daily_challenge:' || p_date;
    elsif p_kind ~ '^task:[A-Za-z0-9_-]+$' then
        if p_xp is null or p_xp < 50 or p_xp > 100 or p_xp % 10 <> 0 then
            raise exception 'claim_daily: invalid_xp';
        end if;
        v_reason := 'xp_daily_task:' || substring(p_kind from 6) || ':' || p_date;
    else
        raise exception 'claim_daily: invalid_kind';
    end if;

    -- The Phase 3 3-argument claim_daily banks the hearts and
    -- enforces once-per-day (raising already_claimed on a repeat);
    -- it also checks membership and the date. Same transaction, so
    -- the XP insert below rolls back with it on any failure.
    v_balance := public.claim_daily(p_pair_id, p_kind, p_date);

    insert into public.xp_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, p_xp, v_reason, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'xp\_daily\_%' or reason like 'xp\_streak\_%'
        do nothing;

    if not found then
        -- Unreachable on a first claim (the hearts insert just
        -- succeeded, so this reason is fresh) — but if the XP row
        -- ever did exist, the hearts must not stay banked without
        -- the XP: raising rolls the whole transaction back.
        raise exception 'claim_daily: already_claimed';
    end if;

    v_total_xp := public.apply_xp_gain(v_me, p_xp);

    return query select v_balance, p_xp, v_total_xp, public.level_for_xp(v_total_xp);
    return;
end;
$$;

revoke execute on function public.claim_daily(uuid, text, text, int) from public;
grant execute on function public.claim_daily(uuid, text, text, int) to authenticated;

-- ---------------------------------------------------------------------------
-- 5. award_milestone — Phase 4 body + XP (v1.19)
-- ---------------------------------------------------------------------------
-- Redefines the Phase 4 version (same signature, same return). The
-- hearts amount (7-day 25, 30-day 100), the server streak
-- verification (current_days >= p_days AND played today) and every
-- error code (not_authenticated / not_pair_member / invalid_days /
-- not_reached / already_claimed) are UNCHANGED. The only addition:
-- the same milestone also banks XP in the same transaction (7-day
-- 50 XP, 30-day 100 XP), with its own once-per-day ledger reason
-- ('xp_streak_7:YYYY-MM-DD' / 'xp_streak_30:YYYY-MM-DD'), and the
-- level is recomputed from the new total.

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
    v_xp_amount int;
    v_xp_reason text;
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
    v_xp_amount := case when p_days = 7 then 50 else 100 end;
    v_xp_reason := 'xp_streak_' || p_days || ':' || to_char(current_date, 'YYYY-MM-DD');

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

    -- v1.19: bank the milestone XP in the same transaction. The XP
    -- ledger reason encodes the date, so the XP pays at most once
    -- per day per milestone — and the hearts insert above already
    -- raised already_claimed on a repeat, so the XP can never pay
    -- twice either.
    insert into public.xp_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, v_xp_amount, v_xp_reason, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'xp\_daily\_%' or reason like 'xp\_streak\_%'
        do nothing;

    if found then
        perform public.apply_xp_gain(v_me, v_xp_amount);
    end if;

    return (select hearts_balance from public.profiles where id = v_me);
end;
$$;

revoke execute on function public.award_milestone(uuid, int) from public;
grant execute on function public.award_milestone(uuid, int) to authenticated;

-- ---------------------------------------------------------------------------
-- 6. claim_all_tasks_bonus(p_pair_id uuid, p_date text)
--    -> TABLE (hearts_balance int, xp int)
-- (Fix 3, v1.19 — merged from migration_phase6_bonus_fragment.sql;
-- the fragment file is deleted, this is the only live copy.)
-- ---------------------------------------------------------------------------

-- Pays +30 Hearts and +50 XP to the CALLER, once per day per pair,
-- and only when the caller really has claimed all three daily tasks
-- for that date. The Hearts and the XP land in the same transaction.
--
-- Rules (same hardening as phases 2-5):
--   * SECURITY DEFINER, search_path = public, EXECUTE revoked from
--     public / granted to authenticated.
--   * Auth + pair-membership checks first, then the date check
--     (yyyy-MM-dd, not in the future) — same as claim_daily.
--   * The server verifies the three task claims from the ledger
--     itself: it counts the DISTINCT task ids in hearts_transactions
--     rows with reason 'daily_task:<id>:<date>' for the caller. The
--     client never reports which tasks are claimed; a caller with
--     fewer than 3 distinct claimed task ids for that date is refused
--     with 'not_all_tasks_claimed'. (Bare 'daily_task' rows written by
--     old offline clients carry no id/date and never count.)
--   * Once per day per pair: a hearts_transactions row with reason
--     'daily_all_tasks_bonus:<date>' for the pair means the bonus is
--     already paid, whoever claimed it — a second claim (by either
--     member) is refused with 'already_claimed'. An advisory lock per
--     pair serialises concurrent claims from both members, and the
--     per-profile unique index idx_hearts_tx_one_daily_or_milestone
--     (reason like 'daily_%') is the backstop via ON CONFLICT
--     DO NOTHING.
--   * Amounts are computed server-side, never taken from the caller.
--   * The profiles_guard trigger blocks xp/hearts/level writes from
--     direct client statements; this function sets the internal-write
--     flag (section 0 of migration_phase3.sql) before writing, like
--     every other economy function.
--   * Level is recomputed from the new xp in the same transaction
--     by the shared apply_xp_gain helper (section 2 of
--     migration_phase6.sql) — the one level curve
--     (FIXES_UXPILOT_GAPS.md section 2: XP to reach level L =
--     25 * (L-1) * (L+2)); no inline copy of the formula lives here.
--   * The bonus writes no xp_transactions row: the hearts ledger row
--     ('daily_all_tasks_bonus:<date>', +30) is the audit trail for
--     the bonus as a whole, and the +50 XP is fixed, so the payout is
--     reconstructible from it. (Adding an XP row would need the
--     partial unique index in section 1 widened, which would also
--     change the ON CONFLICT arbiters in claim_daily and
--     award_milestone — not worth the risk for a fixed-amount payout.)
--
-- This function does NOT change claim_daily or any phase 2-5
-- function: their Hearts amounts and error codes stay identical.
-- claim_daily pays no XP; the +50 XP here is the bonus's own payout.
--
-- Rejects with 'claim_all_tasks_bonus: not_authenticated |
-- not_pair_member | invalid_date | already_claimed |
-- not_all_tasks_claimed'.
--
-- The app calls it through PostgREST rpc from
-- SupabaseHeartsRepository.claimAllTasksBonus; the bonus card on the
-- Challenges screen shows the claim button only when all three tasks
-- are claimed for the day, and shows the real payout on success.

create or replace function public.claim_all_tasks_bonus(p_pair_id uuid, p_date text)
returns table (hearts_balance int, xp int)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_claimed_tasks int;
    v_xp int;
    v_new_xp int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'claim_all_tasks_bonus: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'claim_all_tasks_bonus: not_pair_member';
    end if;
    if p_date !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$'
        or p_date > to_char(current_date, 'YYYY-MM-DD') then
        raise exception 'claim_all_tasks_bonus: invalid_date';
    end if;

    -- Serialise bonus claims for this pair so two members claiming
    -- at the same moment cannot both pass the already-paid check
    -- below (same pattern as restore_streak's advisory lock).
    perform pg_advisory_xact_lock(hashtext('duoplay:bonus:' || p_pair_id::text));

    -- Once per day per pair: whoever claimed it first, the pair is
    -- paid. The second claim pays 0.
    if exists (
        select 1 from public.hearts_transactions
        where pair_id = p_pair_id
          and reason = 'daily_all_tasks_bonus:' || p_date
    ) then
        raise exception 'claim_all_tasks_bonus: already_claimed';
    end if;

    -- The caller must really have claimed all three daily tasks for
    -- this date. Task ids are [A-Za-z0-9_-]+ (claim_daily enforces
    -- this), so split_part on ':' is unambiguous: 'daily_task',
    -- '<id>', '<date>'.
    select count(distinct split_part(reason, ':', 2))
    into v_claimed_tasks
    from public.hearts_transactions
    where profile_id = v_me
      and split_part(reason, ':', 1) = 'daily_task'
      and split_part(reason, ':', 3) = p_date;

    if v_claimed_tasks < 3 then
        raise exception 'claim_all_tasks_bonus: not_all_tasks_claimed';
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    -- Qualified with the table alias: xp and hearts_balance are also
    -- this function's OUT column names, so bare references are
    -- ambiguous in PL/pgSQL (error 42702, caught live by test B3).
    select p.xp into v_xp
    from public.profiles p where p.id = v_me for update;
    if not found then
        raise exception 'claim_all_tasks_bonus: profile_not_found';
    end if;
    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, 30, 'daily_all_tasks_bonus:' || p_date, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'daily\_%' or reason like 'streak\_%'
        do nothing;

    if not found then
        raise exception 'claim_all_tasks_bonus: already_claimed';
    end if;

    -- Hearts (+30) land with the ledger row above; the XP (+50) is
    -- banked by the shared apply_xp_gain helper (section 2), which
    -- adds the XP and recomputes profiles.level from the new total
    -- in one UPDATE — the one level curve, no inline copy. Both land
    -- in the same transaction as the ledger row.
    update public.profiles p
    set hearts_balance = p.hearts_balance + 30
    where p.id = v_me;

    v_new_xp := public.apply_xp_gain(v_me, 50);

    return query
        select p.hearts_balance, p.xp
        from public.profiles p
        where p.id = v_me;
    return;
end;
$$;

revoke execute on function public.claim_all_tasks_bonus(uuid, text) from public;
grant execute on function public.claim_all_tasks_bonus(uuid, text) to authenticated;

-- ==========================================================================
-- Phase 7 (programme v2, Phase 2): realtime reliability — last_activity,
-- submit_move (only moves write path), select-only moves policy,
-- get_or_create_active_match resume/stale-abandon, start_new_match,
-- finish_match, server_time.
-- Identical to supabase/migration_phase7.sql (same objects, same order);
-- a fresh install gets them from this file, a live project from the
-- migration. See the migration file for the full documentation. This
-- section supersedes the Phase 2/4 get_or_create_active_match above
-- (return type changed, hence the DROP) and the moves_all policy in
-- the policy section above (dropped in section 3 below).
-- ==========================================================================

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

-- ==========================================================================
-- Phase 8 (programme v2, Phase 3): anon EXECUTE audit, matches
-- policy, economy claim guards (section 3).
-- Identical in supabase/migration_phase8.sql and at the end of
-- supabase/schema.sql. This section supersedes the matches_all policy
-- created in the policy section above (dropped in section 2 below) and
-- the EXECUTE grants left by every earlier section / migration.
-- ==========================================================================

-- ---------------------------------------------------------------------------
-- 1. EXECUTE grants: no anon, no PUBLIC, on any public function.
-- ---------------------------------------------------------------------------
-- Revoking from PUBLIC alone is not enough (Supabase default
-- privileges grant anon explicitly) and revoking from anon alone is
-- not enough (Postgres grants PUBLIC by default), so every function
-- revokes both. Authenticated is then granted back only where the
-- signed-in client, an RLS policy, or a guard trigger needs it.

-- 1a. Client RPCs and pure helpers: authenticated + service_role.
revoke execute on function public.archive_pair(uuid) from public, anon;
grant execute on function public.archive_pair(uuid) to authenticated, service_role;
revoke execute on function public.award_match_hearts(uuid) from public, anon;
grant execute on function public.award_match_hearts(uuid) to authenticated, service_role;
revoke execute on function public.award_match_xp(uuid) from public, anon;
grant execute on function public.award_match_xp(uuid) to authenticated, service_role;
revoke execute on function public.award_milestone(uuid, int) from public, anon;
grant execute on function public.award_milestone(uuid, int) to authenticated, service_role;
revoke execute on function public.buy_theme(uuid, text) from public, anon;
grant execute on function public.buy_theme(uuid, text) to authenticated, service_role;
revoke execute on function public.claim_all_tasks_bonus(uuid, text) from public, anon;
grant execute on function public.claim_all_tasks_bonus(uuid, text) to authenticated, service_role;
revoke execute on function public.claim_daily(uuid, text, text, int) from public, anon;
grant execute on function public.claim_daily(uuid, text, text, int) to authenticated, service_role;
revoke execute on function public.delete_my_account() from public, anon;
grant execute on function public.delete_my_account() to authenticated, service_role;
revoke execute on function public.end_match(uuid, text) from public, anon;
grant execute on function public.end_match(uuid, text) to authenticated, service_role;
revoke execute on function public.finish_match(uuid, uuid, int, int) from public, anon;
grant execute on function public.finish_match(uuid, uuid, int, int) to authenticated, service_role;
revoke execute on function public.get_or_create_active_match(uuid, text) from public, anon;
grant execute on function public.get_or_create_active_match(uuid, text) to authenticated, service_role;
revoke execute on function public.join_pair(text) from public, anon;
grant execute on function public.join_pair(text) to authenticated, service_role;
revoke execute on function public.level_for_xp(int) from public, anon;
grant execute on function public.level_for_xp(int) to authenticated, service_role;
revoke execute on function public.record_streak_day(uuid) from public, anon;
grant execute on function public.record_streak_day(uuid) to authenticated, service_role;
revoke execute on function public.request_treat(uuid, text, text, int, text) from public, anon;
grant execute on function public.request_treat(uuid, text, text, int, text) to authenticated, service_role;
revoke execute on function public.respond_dare(uuid, text) from public, anon;
grant execute on function public.respond_dare(uuid, text) to authenticated, service_role;
revoke execute on function public.respond_treat(uuid, text) from public, anon;
grant execute on function public.respond_treat(uuid, text) to authenticated, service_role;
revoke execute on function public.restore_streak(uuid, text, int, int) from public, anon;
grant execute on function public.restore_streak(uuid, text, int, int) to authenticated, service_role;
revoke execute on function public.send_dare(uuid, text, int) from public, anon;
grant execute on function public.send_dare(uuid, text, int) to authenticated, service_role;
revoke execute on function public.server_time() from public, anon;
grant execute on function public.server_time() to authenticated, service_role;
revoke execute on function public.spend_hearts(uuid, int, text) from public, anon;
grant execute on function public.spend_hearts(uuid, int, text) to authenticated, service_role;
revoke execute on function public.start_new_match(uuid, text) from public, anon;
grant execute on function public.start_new_match(uuid, text) to authenticated, service_role;
revoke execute on function public.submit_move(uuid, uuid, uuid, jsonb, int, bigint) from public, anon;
grant execute on function public.submit_move(uuid, uuid, uuid, jsonb, int, bigint) to authenticated, service_role;
revoke execute on function public.xp_threshold_for_level(int) from public, anon;
grant execute on function public.xp_threshold_for_level(int) to authenticated, service_role;

-- 1b. Helpers evaluated as the signed-in user: is_pair_member runs
-- inside RLS policies for the querying user, duoplay_internal_write
-- is called by the SECURITY INVOKER guard triggers as the writing
-- user. Both must stay executable by authenticated (and service_role,
-- whose writes fire the same triggers); neither is needed pre-auth.
revoke execute on function public.duoplay_internal_write() from public, anon;
grant execute on function public.duoplay_internal_write() to authenticated, service_role;
revoke execute on function public.is_pair_member(uuid) from public, anon;
grant execute on function public.is_pair_member(uuid) to authenticated, service_role;

-- 1c. Internal-only: no client role at all. apply_xp_gain and
-- claim_daily (3-arg) are called only by SECURITY DEFINER economy
-- functions (owner context — the 4-arg claim_daily overload calls
-- the 3-arg one); the rest are trigger functions, and firing a
-- trigger does not need EXECUTE on the trigger function.
-- service_role keeps EXECUTE for server-side administration.
revoke execute on function public.claim_daily(uuid, text, text) from public, anon, authenticated;
grant execute on function public.claim_daily(uuid, text, text) to service_role;
revoke execute on function public.apply_xp_gain(uuid, int) from public, anon, authenticated;
grant execute on function public.apply_xp_gain(uuid, int) to service_role;
revoke execute on function public.touch_match_last_activity() from public, anon, authenticated;
grant execute on function public.touch_match_last_activity() to service_role;
revoke execute on function public.trg_dare_requests_guard() from public, anon, authenticated;
grant execute on function public.trg_dare_requests_guard() to service_role;
revoke execute on function public.trg_messages_guard() from public, anon, authenticated;
grant execute on function public.trg_messages_guard() to service_role;
revoke execute on function public.trg_notes_guard() from public, anon, authenticated;
grant execute on function public.trg_notes_guard() to service_role;
revoke execute on function public.trg_pairs_guard() from public, anon, authenticated;
grant execute on function public.trg_pairs_guard() to service_role;
revoke execute on function public.trg_profiles_guard() from public, anon, authenticated;
grant execute on function public.trg_profiles_guard() to service_role;
revoke execute on function public.trg_treat_requests_guard() from public, anon, authenticated;
grant execute on function public.trg_treat_requests_guard() to service_role;

-- ---------------------------------------------------------------------------
-- 2. matches: select + constrained finished-result insert only.
-- ---------------------------------------------------------------------------
-- Replaces matches_all (FOR ALL). The client paths that must keep
-- working insert a FINISHED row for their own pair (LOCAL/BOT result,
-- ONLINE result whose start row was never created); every other
-- write goes through a SECURITY DEFINER function
-- (get_or_create_active_match / start_new_match create the active
-- row and stamp started_by, finish_match writes the result,
-- end_match abandons). No UPDATE/DELETE policy remains, and the
-- table privileges are revoked too, so a direct update/delete fails
-- loudly with permission denied instead of matching 0 rows (the
-- Phase 3 economy-table pattern; definer functions run as the owner
-- and are unaffected). Anon loses all write privileges on the table;
-- its SELECT grant is left in place but the select policy calls
-- is_pair_member, which anon can no longer execute, so anon reads
-- fail with permission denied rather than returning rows.

drop policy if exists matches_all on public.matches;
drop policy if exists matches_select on public.matches;
create policy matches_select on public.matches
    for select using (public.is_pair_member(pair_id));

drop policy if exists matches_insert on public.matches;
create policy matches_insert on public.matches
    for insert with check (
        public.is_pair_member(pair_id)
        and status = 'finished'
        and mode in ('LOCAL', 'BOT', 'ONLINE')
        and score_one >= 0
        and score_two >= 0
        and started_by is null
        and (
            winner_id is null
            or exists (
                select 1 from public.pairs pr
                where pr.id = pair_id
                  and (pr.player_one_id = winner_id
                       or pr.player_two_id = winner_id)
            )
        )
    );

drop policy if exists matches_update on public.matches;
drop policy if exists matches_delete on public.matches;

grant select, insert on public.matches to authenticated;
revoke update, delete on public.matches from public, authenticated;
revoke insert, update, delete on public.matches from anon;
grant select, insert, update, delete on public.matches to service_role;

-- ---------------------------------------------------------------------------
-- 3. Economy claim guards.
-- ---------------------------------------------------------------------------
-- Redefinitions of the Phase 3/4/6 functions with the claim holes
-- closed. Bodies are otherwise identical to the versions they
-- replace (amounts, ledger reasons, error codes, idempotency
-- indexes). CREATE OR REPLACE preserves the ACLs set in section 1;
-- the revoke/grant after each function re-asserts them anyway so
-- this section is safe to run on its own.

-- 3a. claim_daily (3-arg): date window + exact daily kind.
-- p_date must be today or yesterday (UTC current_date; yesterday is
-- the midnight grace the client allows), and p_kind must name a
-- real daily item for that date. Internal-only after section 1c:
-- the 4-arg overload below is the client entry point.
create or replace function public.claim_daily(p_pair_id uuid, p_kind text, p_date text)
returns int
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_amount int;
    v_reason text;
    v_date date;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'claim_daily: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'claim_daily: not_pair_member';
    end if;
    if p_date !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' then
        raise exception 'claim_daily: invalid_date';
    end if;
    begin
        v_date := p_date::date;
    exception when others then
        raise exception 'claim_daily: invalid_date';
    end;
    if v_date < current_date - 1 or v_date > current_date then
        raise exception 'claim_daily: invalid_date';
    end if;

    if p_kind = 'challenge' then
        v_amount := 15;
        v_reason := 'daily_challenge:' || p_date;
    elsif p_kind ~ ('^task:daily-' || p_date || '-task-[123]$') then
        v_amount := 5;
        v_reason := 'daily_task:' || substring(p_kind from 6) || ':' || p_date;
    else
        raise exception 'claim_daily: invalid_kind';
    end if;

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
        raise exception 'claim_daily: already_claimed';
    end if;

    update public.profiles
    set hearts_balance = hearts_balance + v_amount
    where id = v_me;

    return (select hearts_balance from public.profiles where id = v_me);
end;
$$;

revoke execute on function public.claim_daily(uuid, text, text) from public, anon, authenticated;
grant execute on function public.claim_daily(uuid, text, text) to service_role;

-- 3b. claim_daily (4-arg): exact derived XP.
-- The amount is derived server-side with FNV-1a-32, mirroring
-- EconomyServerRules.derivedDailyXpAmount in the client:
--   challenge: 50 + 10 * (h % 11), h = fnv1a32(
--       'duoplay:daily-xp:challenge:' || p_date)
--   task N:    50 + 10 * (h % 6),  h = fnv1a32(
--       'duoplay:daily-xp:task:' || N || ':' || p_date)
-- Pinned vectors (2026-12-13): challenge 150, tasks 50 / 100 / 90.
-- Membership is checked before the derivation so an outsider gets
-- not_pair_member, not an XP oracle; the date window itself is
-- enforced by the 3-arg function this calls (so a correct-amount
-- claim for an out-of-window date fails invalid_date, a wrong
-- amount fails invalid_xp first). SHIP TOGETHER with the client
-- engine cutover to the derived amount — see the header ship note.
create or replace function public.claim_daily(p_pair_id uuid, p_kind text, p_date text, p_xp int)
returns table (hearts_balance int, xp_gained int, total_xp int, level int)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_balance int;
    v_reason text;
    v_seed text;
    v_bytes bytea;
    v_hash bigint;
    v_i int;
    v_expected int;
    v_total_xp int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'claim_daily: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'claim_daily: not_pair_member';
    end if;

    if p_kind = 'challenge' then
        v_seed := 'duoplay:daily-xp:challenge:' || p_date;
        v_reason := 'xp_daily_challenge:' || p_date;
    elsif p_kind ~ ('^task:daily-' || p_date || '-task-[123]$') then
        v_seed := 'duoplay:daily-xp:task:'
            || substring(p_kind from length(p_kind)) || ':' || p_date;
        v_reason := 'xp_daily_task:' || substring(p_kind from 6) || ':' || p_date;
    else
        raise exception 'claim_daily: invalid_kind';
    end if;

    -- FNV-1a-32 over the seed's UTF-8 bytes (the seed is ASCII).
    -- bigint arithmetic: the multiply peaks below 2^32 * 16777619,
    -- far inside bigint range; the mask keeps the low 32 bits,
    -- exactly like the client's Long mask.
    v_bytes := convert_to(v_seed, 'UTF8');
    v_hash := 2166136261;
    for v_i in 0 .. length(v_bytes) - 1 loop
        v_hash := ((v_hash # get_byte(v_bytes, v_i)::bigint) * 16777619)
            & 4294967295;
    end loop;
    v_expected := case when p_kind = 'challenge'
        then 50 + 10 * (v_hash % 11)::int
        else 50 + 10 * (v_hash % 6)::int
    end;
    if p_xp is distinct from v_expected then
        raise exception 'claim_daily: invalid_xp';
    end if;

    -- The 3-arg claim_daily banks the hearts and enforces the date
    -- window, the exact kind and once-per-day (raising
    -- invalid_date / invalid_kind / already_claimed). Same
    -- transaction, so the XP insert below rolls back with it on any
    -- failure. This call runs as the definer/owner, which is why
    -- revoking authenticated EXECUTE on the 3-arg overload (1c)
    -- does not break it.
    v_balance := public.claim_daily(p_pair_id, p_kind, p_date);

    insert into public.xp_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, p_xp, v_reason, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'xp\_daily\_%' or reason like 'xp\_streak\_%'
        do nothing;

    if not found then
        raise exception 'claim_daily: already_claimed';
    end if;

    v_total_xp := public.apply_xp_gain(v_me, p_xp);

    return query select v_balance, p_xp, v_total_xp, public.level_for_xp(v_total_xp);
    return;
end;
$$;

revoke execute on function public.claim_daily(uuid, text, text, int) from public, anon;
grant execute on function public.claim_daily(uuid, text, text, int) to authenticated, service_role;

-- 3c. claim_all_tasks_bonus: same date window as claim_daily, and
-- only the three real task ledger reasons for that date count
-- (invented task ids can no longer be claimed at all after 3a, and
-- any such rows farmed before this migration no longer unlock the
-- bonus).
create or replace function public.claim_all_tasks_bonus(p_pair_id uuid, p_date text)
returns table (hearts_balance int, xp int)
language plpgsql
security definer
set search_path = public
as $$
declare
    v_me uuid := auth.uid();
    v_date date;
    v_claimed_tasks int;
    v_xp int;
    v_new_xp int;
    v_now bigint := (extract(epoch from now()) * 1000)::bigint;
begin
    if v_me is null then
        raise exception 'claim_all_tasks_bonus: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'claim_all_tasks_bonus: not_pair_member';
    end if;
    if p_date !~ '^[0-9]{4}-[0-9]{2}-[0-9]{2}$' then
        raise exception 'claim_all_tasks_bonus: invalid_date';
    end if;
    begin
        v_date := p_date::date;
    exception when others then
        raise exception 'claim_all_tasks_bonus: invalid_date';
    end;
    if v_date < current_date - 1 or v_date > current_date then
        raise exception 'claim_all_tasks_bonus: invalid_date';
    end if;

    perform pg_advisory_xact_lock(hashtext('duoplay:bonus:' || p_pair_id::text));

    if exists (
        select 1 from public.hearts_transactions
        where pair_id = p_pair_id
          and reason = 'daily_all_tasks_bonus:' || p_date
    ) then
        raise exception 'claim_all_tasks_bonus: already_claimed';
    end if;

    select count(distinct reason)
    into v_claimed_tasks
    from public.hearts_transactions
    where profile_id = v_me
      and reason in (
          'daily_task:daily-' || p_date || '-task-1:' || p_date,
          'daily_task:daily-' || p_date || '-task-2:' || p_date,
          'daily_task:daily-' || p_date || '-task-3:' || p_date
      );

    if v_claimed_tasks < 3 then
        raise exception 'claim_all_tasks_bonus: not_all_tasks_claimed';
    end if;

    perform set_config('duoplay.internal_write', 'on', true);

    select p.xp into v_xp
    from public.profiles p where p.id = v_me for update;
    if not found then
        raise exception 'claim_all_tasks_bonus: profile_not_found';
    end if;
    insert into public.hearts_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, 30, 'daily_all_tasks_bonus:' || p_date, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'daily\_%' or reason like 'streak\_%'
        do nothing;

    if not found then
        raise exception 'claim_all_tasks_bonus: already_claimed';
    end if;

    update public.profiles p
    set hearts_balance = p.hearts_balance + 30
    where p.id = v_me;

    v_new_xp := public.apply_xp_gain(v_me, 50);

    return query
        select p.hearts_balance, p.xp
        from public.profiles p
        where p.id = v_me;
    return;
end;
$$;

revoke execute on function public.claim_all_tasks_bonus(uuid, text) from public, anon;
grant execute on function public.claim_all_tasks_bonus(uuid, text) to authenticated, service_role;

-- 3d. award_milestone: once per streak.
-- The streak's start is last_played_date - (current_days - 1). A
-- prior milestone ledger row for the caller dated on/after that
-- start means this streak already paid the milestone, however many
-- days past the threshold the streak now is. A claim from a
-- previous, broken streak predates the new streak's start and does
-- not block re-earning. Restore case: a streak restored across the
-- missed day and then played today has current_days counting the
-- restored day, so the computed start is one day later than the
-- true first played day — still before any possible milestone
-- claim date in this streak (the earliest claim is at the
-- threshold day), and a first claim on the restore-jump day itself
-- has no prior row in the window, so it pays.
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
    v_streak_start date;
    v_xp_amount int;
    v_xp_reason text;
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
    v_xp_amount := case when p_days = 7 then 50 else 100 end;
    v_xp_reason := 'xp_streak_' || p_days || ':' || to_char(current_date, 'YYYY-MM-DD');
    v_streak_start := v_streak.last_played_date::date - (v_streak.current_days - 1);

    perform set_config('duoplay.internal_write', 'on', true);

    -- Lock the caller's profile before the once-per-streak check so
    -- two concurrent claims from the same caller serialise and the
    -- second sees the first's ledger row.
    perform 1 from public.profiles where id = v_me for update;

    if exists (
        select 1 from public.hearts_transactions
        where profile_id = v_me
          and reason ~ ('^streak_' || p_days || ':[0-9]{4}-[0-9]{2}-[0-9]{2}$')
          and split_part(reason, ':', 2)::date >= v_streak_start
    ) then
        raise exception 'award_milestone: already_claimed';
    end if;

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

    insert into public.xp_transactions
        (profile_id, pair_id, amount, reason, match_id, created_at_epoch_ms)
    values
        (v_me, p_pair_id, v_xp_amount, v_xp_reason, null, v_now)
    on conflict (profile_id, reason)
        where reason like 'xp\_daily\_%' or reason like 'xp\_streak\_%'
        do nothing;

    if found then
        perform public.apply_xp_gain(v_me, v_xp_amount);
    end if;

    return (select hearts_balance from public.profiles where id = v_me);
end;
$$;

revoke execute on function public.award_milestone(uuid, int) from public, anon;
grant execute on function public.award_milestone(uuid, int) to authenticated, service_role;

-- 3e. record_streak_day: a streak day must be backed by a finished
-- match today. Ordering is safe on every client path:
-- GameViewModel.recordMatch writes/finishes the match row first
-- (LOCAL/BOT insert with played_at_epoch_ms = finish time, ONLINE
-- finish_match stamps server time, ONLINE-no-start-row insert) and
-- only then calls the streak rpc, so the finished row is already
-- committed when this runs. Rejects with
-- 'record_streak_day: no_finished_match_today' when the pair has no
-- finished match with played_at_epoch_ms in today's UTC window.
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
    v_today_start_ms bigint :=
        (extract(epoch from (current_date::timestamp at time zone 'UTC')) * 1000)::bigint;
    v_row public.streaks%rowtype;
    v_gap int;
    v_new_current int;
    v_new_longest int;
    v_new_last int;
begin
    if auth.uid() is null then
        raise exception 'record_streak_day: not_authenticated';
    end if;
    if not public.is_pair_member(p_pair_id) then
        raise exception 'record_streak_day: not_pair_member';
    end if;
    if not exists (
        select 1 from public.matches
        where pair_id = p_pair_id
          and status = 'finished'
          and played_at_epoch_ms >= v_today_start_ms
          and played_at_epoch_ms < v_today_start_ms + 86400000
    ) then
        raise exception 'record_streak_day: no_finished_match_today';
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
            v_new_current := v_row.current_days;
            v_new_last := greatest(v_row.last_streak_days, v_row.current_days);
        elsif v_gap = 1 then
            v_new_current := v_row.current_days + 1;
            v_new_last := v_new_current;
        else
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

    -- The pairs_guard trigger blocks direct pairs updates; this
    -- definer function is a legal writer, so set the flag first.
    -- (The Phase 4 original omitted this and only ever worked in
    -- the one-transaction test harness, where an earlier server
    -- function had left the flag on; a real PostgREST call, flag
    -- off, failed at this update.)
    perform set_config('duoplay.internal_write', 'on', true);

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

revoke execute on function public.record_streak_day(uuid) from public, anon;
grant execute on function public.record_streak_day(uuid) to authenticated, service_role;
