-- DuoPlay — Phase 3 migration: database security for the Hearts economy
-- =====================================================================
-- Run this file in the Supabase Dashboard (SQL Editor -> New query
-- -> paste -> Run) on the LIVE 'duoplay' project, AFTER
-- supabase/schema.sql (or migration_hearts.sql) and
-- supabase/migration_phase2.sql, and BEFORE shipping the app build
-- that calls these functions. The app's SupabaseHeartsRepository calls
-- the functions below through PostgREST rpc; direct table writes from
-- the client are revoked/blocked by this migration, so an older app
-- build loses the ability to award, spend or buy themes the moment
-- this file is applied. Ship the app build and this migration together.
--
-- It is safe to run again: every statement uses IF NOT EXISTS /
-- CREATE OR REPLACE / DROP ... IF EXISTS, DO blocks that check first,
-- or ON CONFLICT handling. supabase/schema.sql carries the same
-- objects, so a fresh install gets the identical schema without
-- running this file.
--
-- What it adds:
--   1. Idempotency indexes (one match award per player per match, one
--      daily/milestone claim per player per day, one streak restore
--      per pair per missed day) + dedupe of any pre-existing doubles.
--   2. REVOKE of direct INSERT/UPDATE/DELETE on the economy tables
--      and daily_challenges from the authenticated role.
--   3. profiles: insert policy forces hearts_balance/xp/coins = 0 and
--      level = 1; a trigger blocks changes to those columns except
--      from the server functions below.
--   4. messages: split policies (only the sender may delete; only the
--      signed-in user may insert as sender) + a trigger that makes
--      text/sender/pair immutable (reactions may still change).
--   5. notes: split policies (author_id must be the creator) + a
--      trigger that makes author_id/pair_id immutable.
--   6. daily_challenges: select-only (server/seed data only).
--   7. treat_requests / dare_requests: select-only policies + triggers
--      that allow only legal status transitions, only by the recipient.
--   8. pairs: a trigger that blocks any direct change to the members
--      (only join_pair may set player_two_id), plus a redefinition
--      of join_pair itself that sets the internal-write flag before
--      its UPDATE, so joining still works with the trigger in place.
--   9. Idempotent ALTER PUBLICATION statements (matches/moves/
--      messages were bare statements in schema.sql and failed on a
--      second run).
--  10. Ten SECURITY DEFINER economy functions (all
--      set search_path = public, all REVOKE FROM public + GRANT TO
--      authenticated, all atomic — one transaction per call):
--        award_match_hearts, claim_daily, award_milestone,
--        spend_hearts, buy_theme, request_treat, respond_treat,
--        send_dare, respond_dare, restore_streak.
--
-- Amounts (must match domain/engine/HeartsEngine, ThemeShop,
-- DareEngine and StreakRestoreEngine in the app — the server is the
-- authority and never trusts an amount sent by the client):
--   match win vs partner 10, draw 3, loss 1, win vs bot 5,
--   daily challenge 15, daily task 5, streak 7-day 25, 30-day 100,
--   dare send 20, dare complete reward 10,
--   streak restore 50 (first in a month) / 100 (second).
-- Theme prices (must match ThemeShop): rose_blush 100, ocean_teal
-- 150, forest_green 200, sunset_gold 250, lavender_dream 300,
-- crimson_love 400, emerald_luxe 500 (midnight_navy is free/default).
-- Treat prices (must match TreatCatalog): coffee_treat 50,
-- dessert_treat 60, movie_night 100, favourite_meal 120,
-- relax_treat 150, surprise_date 200; custom treats 30-300.
--
-- Known limits (see README "Phase 3"):
--   * award_milestone cannot verify the streak length server-side
--     (streaks still live locally in the app until Phase 4 syncs
--     them); it caps the award to 7/30 days and pays at most once
--     per day per milestone.
--   * restore_streak re-checks the monthly count and the price
--     server-side, but the exactly-one-day-missed eligibility is
--     still enforced client-side (StreakRestoreEngine) until
--     Phase 4 syncs streaks; the server stores the previous length
--     the client reports (Phase 4 makes the client report the real
--     broken length instead of 1).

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

-- ---------------------------------------------------------------------------
-- 3. profiles: no pre-set economy values on insert; no changes after.
-- ---------------------------------------------------------------------------
-- The insert policy forces a new profile to start at 0 hearts / 0 xp /
-- 0 coins / level 1, whatever the client sends. The trigger below
-- blocks any later change to those columns from a direct client
-- UPDATE (display_name / avatar_initials may still change — that is
-- what ensureProfile updates). Server functions set the internal
-- flag (section 0) before writing, so they are unaffected.

drop policy if exists profiles_insert on public.profiles;
create policy profiles_insert on public.profiles
    for insert with check (
        id = auth.uid()
        and coalesce(hearts_balance, 0) = 0
        and coalesce(xp, 0) = 0
        and coalesce(coins, 0) = 0
        and coalesce(level, 1) = 1
    );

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

-- ---------------------------------------------------------------------------
-- 4. messages: sender is always the signed-in user; only the sender
--    deletes; text is immutable.
-- ---------------------------------------------------------------------------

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

-- UPDATE is allowed by policy (a reaction may change) but the
-- trigger below rejects any change to text / sender / pair.
drop policy if exists messages_update on public.messages;
create policy messages_update on public.messages
    for update using (public.is_pair_member(pair_id))
    with check (public.is_pair_member(pair_id));

drop policy if exists messages_delete on public.messages;
create policy messages_delete on public.messages
    for delete using (sender_id = auth.uid());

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

-- ---------------------------------------------------------------------------
-- 5. notes: author_id is the creator and can never change.
-- ---------------------------------------------------------------------------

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

-- ---------------------------------------------------------------------------
-- 6. daily_challenges: server/seed data only — no client writes.
-- ---------------------------------------------------------------------------
-- Nothing in the app writes this table (LocalDailyRepository is
-- local-only); the old FOR ALL policy let any pair member insert,
-- update or delete global rows. Now select-only; the section 2
-- REVOKE is the second layer.

drop policy if exists daily_challenges_all on public.daily_challenges;
drop policy if exists daily_challenges_select on public.daily_challenges;
create policy daily_challenges_select on public.daily_challenges
    for select using (pair_id is null or public.is_pair_member(pair_id));

-- ---------------------------------------------------------------------------
-- 7. treat_requests / dare_requests: select-only policies + status
--    triggers. Direct status changes are allowed only along the
--    state machine and only by the recipient; the money movement
--    (charge on send, reward on dare completion) happens only in
--    the server functions in section 10, so a direct status change
--    can never mint hearts.
-- ---------------------------------------------------------------------------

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

-- hearts_transactions / themes_owned: reads only (writes are revoked
-- in section 2 and happen only in the section 10 functions).
drop policy if exists hearts_transactions_insert on public.hearts_transactions;
drop policy if exists hearts_transactions_update on public.hearts_transactions;

drop policy if exists themes_owned_all on public.themes_owned;
drop policy if exists themes_owned_select on public.themes_owned;
create policy themes_owned_select on public.themes_owned
    for select using (profile_id = auth.uid());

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
-- 8b. join_pair: redefined so it still works with the trigger above.
-- ---------------------------------------------------------------------------
-- Phase 2's join_pair updates pairs.player_two_id, which the
-- pairs_guard trigger in section 8 now blocks for direct client
-- statements. This redefinition is byte-identical to Phase 2's
-- except for one line: it sets the internal-write flag (section 0)
-- before its UPDATE, so the trigger lets the function's own write
-- through. CREATE OR REPLACE is safe to run again and upgrades the
-- live function in place; the grants are re-applied for clarity.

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

    -- The pairs_guard trigger (section 8) lets this through only
    -- because the flag is set: it is the one legal way to set the
    -- second member, and only from empty.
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

-- ---------------------------------------------------------------------------
-- 9. Realtime publication: make the adds idempotent.
-- ---------------------------------------------------------------------------
-- schema.sql added matches / moves / messages with bare ALTER
-- PUBLICATION statements, which fail with duplicate_object on a
-- second run. These DO blocks are no-ops when the tables are
-- already published.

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
-- invalid_date | invalid_days | limit_reached | wrong_cost |
-- already_restored | insufficient_hearts'.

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
    if p_previous_days is null or p_previous_days < 0 or p_previous_days > 365 then
        raise exception 'restore_streak: invalid_days';
    end if;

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
