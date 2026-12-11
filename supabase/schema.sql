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
    last_played_date text
);

create table if not exists public.matches (
    id uuid primary key default gen_random_uuid(),
    pair_id uuid not null references public.pairs (id) on delete cascade,
    game_type text not null,
    winner_id uuid references public.profiles (id) on delete set null,
    score_one int not null default 0,
    score_two int not null default 0,
    played_at_epoch_ms bigint not null,
    mode text not null default 'LOCAL'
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
create policy profiles_insert on public.profiles
    for insert with check (id = auth.uid());

drop policy if exists profiles_update on public.profiles;
create policy profiles_update on public.profiles
    for update using (id = auth.uid()) with check (id = auth.uid());

-- pairs: members can read and delete their pair. Anyone signed in can create
-- a pair as player one. Updating is also allowed on a pair whose second
-- player is still null, so a partner can join with an invite code by
-- setting player_two_id to themselves.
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

drop policy if exists moves_all on public.moves;
create policy moves_all on public.moves
    for all using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

drop policy if exists notes_all on public.notes;
create policy notes_all on public.notes
    for all using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

drop policy if exists messages_all on public.messages;
create policy messages_all on public.messages
    for all using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

drop policy if exists streaks_all on public.streaks;
create policy streaks_all on public.streaks
    for all using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

-- daily_challenges: pair members only (rows without a pair are readable by
-- any signed-in user, for shared/global challenges).
drop policy if exists daily_challenges_all on public.daily_challenges;
create policy daily_challenges_all on public.daily_challenges
    for all using (pair_id is null or public.is_pair_member(pair_id))
    with check (pair_id is null or public.is_pair_member(pair_id));

-- hearts_transactions: a user reads their own rows, or rows of a pair they
-- belong to (so the partner's earnings show up in the pair history).
-- Writes touch only their own profile's rows.
drop policy if exists hearts_transactions_select on public.hearts_transactions;
create policy hearts_transactions_select on public.hearts_transactions
    for select using (
        profile_id = auth.uid()
        or public.is_pair_member(pair_id)
    );

drop policy if exists hearts_transactions_insert on public.hearts_transactions;
create policy hearts_transactions_insert on public.hearts_transactions
    for insert with check (profile_id = auth.uid());

drop policy if exists hearts_transactions_update on public.hearts_transactions;
create policy hearts_transactions_update on public.hearts_transactions
    for update using (profile_id = auth.uid())
    with check (profile_id = auth.uid());

-- themes_owned: a user manages only their own owned themes.
drop policy if exists themes_owned_all on public.themes_owned;
create policy themes_owned_all on public.themes_owned
    for all using (profile_id = auth.uid())
    with check (profile_id = auth.uid());

-- treat_requests, dare_requests, streak_restores: only the two members of
-- the pair the row belongs to, for every operation.
drop policy if exists treat_requests_all on public.treat_requests;
create policy treat_requests_all on public.treat_requests
    for all using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

drop policy if exists dare_requests_all on public.dare_requests;
create policy dare_requests_all on public.dare_requests
    for all using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

drop policy if exists streak_restores_all on public.streak_restores;
create policy streak_restores_all on public.streak_restores
    for all using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

-- ---------------------------------------------------------------------------
-- Realtime: live match moves and chat messages
-- ---------------------------------------------------------------------------

alter publication supabase_realtime add table public.matches;
alter publication supabase_realtime add table public.moves;
alter publication supabase_realtime add table public.messages;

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
