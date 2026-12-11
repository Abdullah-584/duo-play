# DuoPlay — Supabase setup

Follow these steps once. No real keys belong in source control: the URL and
anon key live only in `local.properties` on your own machine.

## 1. Create the Supabase project

1. Go to https://supabase.com/dashboard and sign in (or create an account).
2. Click **New project**, pick an organisation, name it `duoplay`, set a
   database password (save it somewhere safe), pick the region closest to
   you, and click **Create new project**.
3. Wait for the project to finish provisioning (about 1-2 minutes).

## 2. Run the schema

1. In the project dashboard, open **SQL Editor** in the left sidebar.
2. Click **New query**.
3. Open `supabase/schema.sql` from this repo, copy the whole file, paste it
   into the query editor, and click **Run**.
4. Confirm there are no errors. The tables created are: `profiles`,
   `pairs`, `matches`, `moves`, `streaks`, `notes`, `daily_challenges`,
   `messages`, `hearts_transactions`, `themes_owned`, `treat_requests`,
   `dare_requests`, `streak_restores`. Row Level Security is enabled on
   every table, and the Realtime publication includes `matches`, `moves`,
   `messages`, `hearts_transactions`, `treat_requests`, `dare_requests`
   and `streak_restores`.

## 2b. Run the Hearts migration (only if you already ran schema.sql before 2026-12-09)

If your project already has the older schema (without the hearts tables),
run the additive migration instead of re-running the whole schema:

1. In the project dashboard, open **SQL Editor** and click **New query**.
2. Open `supabase/migration_hearts.sql` from this repo, copy the whole
   file, paste it into the query editor, and click **Run**.
3. Confirm there are no errors. It adds `profiles.hearts_balance` and the
   five hearts tables (`hearts_transactions`, `themes_owned`,
   `treat_requests`, `dare_requests`, `streak_restores`) with their
   indexes, RLS policies and Realtime entries. It is safe to run again.
   Fresh installs that ran the current `schema.sql` do not need this step.

## 3. Enable Google sign-in (optional, for `signInWithGoogle`)

1. Open **Authentication -> Providers** in the left sidebar.
2. Enable **Google**.
3. In the Google Cloud Console, create OAuth 2.0 credentials for a Web
   application and copy the Client ID and Client Secret into the Supabase
   Google provider settings.
4. Copy the **Callback URL** shown in Supabase into the Google credential's
   authorised redirect URIs.
5. Save. Email sign-in works without this step; Google sign-in needs it.

## 4. Copy the URL and anon key into `local.properties`

1. Open **Project Settings -> API** in the left sidebar.
2. Copy the **Project URL** and the **anon `public` key**. Never use the
   `service_role` key in the app.
3. In the repo root, copy `local.properties.example` to `local.properties`
   (if you do not have one yet) and fill in the values:

```properties
supabase.url=https://YOUR-PROJECT.supabase.co
supabase.anonKey=YOUR-ANON-KEY-HERE
```

4. `local.properties` is git-ignored. Never commit it, and never paste the
   keys into chat, screenshots or a public repo.

## 5. Run the app

Build and run the app from Android Studio. When `SupabaseConfig`
finds both values, the app uses the Supabase repositories; without them
it runs fully offline with the local repositories instead. You can tell
which mode is active by signing in: Supabase mode creates a real account
under **Authentication -> Users** in the dashboard.

## 6. Test pairing with two devices / emulators

1. Install the app on two devices (or two emulators).
2. On both, create an account / sign in with email (email confirmation
   can be disabled under **Authentication -> Providers -> Email** while
   testing, by turning off "Confirm email").
3. On device A, open the pairing screen and tap **Create invite code**.
   A 6-character code appears (letters A-Z and digits 2-9, no O/0/I/1).
4. On device B, open the pairing screen, enter the code, and tap **Join**.
   Both devices should now show the same pair.
5. Play a game on one device, then check **Stats** on the other: the
   match appears once the app reloads it. Send a chat message from one
   device; it arrives on the other (live via Realtime, or on next load).
6. In the Supabase dashboard, check **Table Editor -> pairs**: one row,
   with both user ids filled in; **Table Editor -> matches** shows the
   recorded game.

## Troubleshooting

- **"Supabase is not configured"**: `local.properties` is missing or the
  keys are blank. Check the file is in the project root and rebuild.
- **Invite code not found**: the code was typed with a wrong character.
  Codes never contain O, 0, I or 1. Create a fresh code on device A.
- **Join fails with an RLS error**: re-run `supabase/schema.sql` — the
  `pairs_update` policy is what allows a joiner to set themselves as
  player two on a pair whose second player is still null.
- **Chat messages do not arrive live**: check **Database -> Replication**
  in the dashboard and confirm `messages` is in the `supabase_realtime`
  publication (the schema adds it). Messages still load on next open.
