-- DuoPlay — Phase 5 migration: account deletion (supabase/migration_phase5.sql)
-- ==========================================================================
-- Run this in the Supabase Dashboard (SQL Editor -> New query -> paste
-- -> Run) on the LIVE 'duoplay' project AFTER, in order:
--   1. supabase/schema.sql (or migration_hearts.sql for older projects)
--   2. supabase/migration_phase2.sql
--   3. supabase/migration_phase3.sql
--   4. supabase/migration_phase4.sql
-- Do NOT run it before step 4. It is safe to run again
-- (CREATE OR REPLACE / REVOKE+GRANT).
--
-- What it adds: one SECURITY DEFINER function, `delete_my_account()`,
-- called by the app (AuthRepository.deleteAccount) from Settings after
-- the user types DELETE to confirm. It takes NO arguments, so a caller
-- can only ever delete their own account — there is no user id to
-- spoof — and it is granted to `authenticated` only.
--
-- Deletion scope (decided in code, Phase 7 brief item 3):
--   DELETED (the caller's own rows):
--     profiles row, hearts_transactions, themes_owned,
--     treat_requests (from or to), dare_requests (from or to),
--     streak_restores, notes authored by the caller, messages sent
--     by the caller, and finally the auth.users row itself.
--   KEPT (shared history, Phase 4 archived-pair rule):
--     matches and moves stay — they are the pair's shared history,
--     and the partner keeps them. The caller's winner_id / player_id
--     on those rows goes NULL via the existing ON DELETE SET NULL
--     foreign keys. Moves are never deleted: deleting one would leave
--     a gap in the per-match sequence numbers, which the live-play
--     sync state machine treats as a missing move and buffers on
--     forever. A move row holds no personal data (game payload only).
--     The pair's streak row also stays when the pair survives — the
--     streak belongs to the pair, and the partner keeps playing it.
--     daily_challenges are server seed data, never per-user.
--   PAIRS: when the caller is the SOLE member (player_two_id is
--     null), the pair row is deleted and its matches / moves /
--     streaks go with it through the existing ON DELETE CASCADE keys
--     — those games were the caller's alone. When a partner remains,
--     the pair survives: if the caller was player two, player_two_id
--     is set NULL; if the caller was player one, the partner is
--     promoted (player_one_id = player_two_id, player_two_id =
--     NULL), because player_one_id is NOT NULL. The partner keeps
--     the shared history either way.
--   ORDER matters: pairs are detached FIRST, because
--   pairs.player_one_id references profiles ON DELETE CASCADE —
--   deleting the profile first would cascade-delete every pair the
--   caller started, including the partner's history. The
--   duoplay.internal_write flag is set first so the pairs_guard
--   trigger (BEFORE UPDATE) lets the transfer through, exactly as
--   join_pair does.
--
-- After the function returns, the app signs the user out and wipes
-- local storage. The auth.users delete is last: the function runs as
-- its SECURITY DEFINER owner (postgres), which can delete from
-- auth.users. Test users in tests_phase5.sql are profile rows only
-- (no real auth.users rows), so that delete is a no-op there.
--
-- No client change besides the deleteAccount() call: the app never
-- deletes these tables directly (Phase 3 revokes already forbid it).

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
