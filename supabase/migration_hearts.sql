-- DuoPlay — Hearts economy migration
-- Run this file ONCE in the Supabase Dashboard (SQL Editor -> New query -> paste -> Run)
-- AFTER you have already run supabase/schema.sql (any version before 2026-12-09).
-- Fresh installs do NOT need this file: supabase/schema.sql already contains
-- everything below. It is safe to run again: every statement uses
-- IF NOT EXISTS / OR REPLACE / DROP POLICY IF EXISTS, and the Realtime adds
-- are wrapped in DO blocks that swallow duplicate_object.
--
-- Adds:
--   profiles.hearts_balance
--   hearts_transactions, themes_owned, treat_requests, dare_requests, streak_restores
-- Row Level Security is enabled on every new table. Reason strings for daily
-- claims encode the date ("daily_challenge:YYYY-MM-DD" /
-- "daily_task:<id>:YYYY-MM-DD") so one claim per (profile, date, kind) is
-- enforced by the app checking for an existing row.

-- ---------------------------------------------------------------------------
-- profiles.hearts_balance
-- ---------------------------------------------------------------------------

alter table public.profiles
    add column if not exists hearts_balance int not null default 0;

-- ---------------------------------------------------------------------------
-- Tables
-- ---------------------------------------------------------------------------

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

alter table public.hearts_transactions enable row level security;
alter table public.themes_owned enable row level security;
alter table public.treat_requests enable row level security;
alter table public.dare_requests enable row level security;
alter table public.streak_restores enable row level security;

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
-- Realtime: live treat/dare requests, streak restores and hearts history
-- ---------------------------------------------------------------------------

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
