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

## 2c. Run the Phase 2, 3, 4 and 5 migrations (live projects)

If your project was created from an earlier `schema.sql`, run these
migrations **in order**, in the SQL Editor, after step 2b:

1. `supabase/migration_phase2.sql` — server pairing (`join_pair`),
   one shared active match per pair+game
   (`get_or_create_active_match`, `end_match`), `matches.status`.
2. `supabase/migration_phase3.sql` — database security for the Hearts
   economy: ten SECURITY DEFINER server functions
   (`award_match_hearts`, `claim_daily`, `award_milestone`,
   `spend_hearts`, `buy_theme`, `request_treat`, `respond_treat`,
   `send_dare`, `respond_dare`, `restore_streak`), direct economy
   writes revoked, sender/author/status/member guards (triggers +
   policies), idempotent Realtime publication statements, and a
   redefinition of `join_pair` so joining still works with the new
   pairs trigger. Both files are safe to run again.
3. `supabase/migration_phase4.sql` — server streaks
   (`record_streak_day`, `streaks.last_streak_days`), unpair by
   archiving (`archive_pair`, `pairs.archived_at_epoch_ms`),
   server-verified streak restore, archived-pair rejection in
   `get_or_create_active_match`. Safe to run again.
4. `supabase/migration_phase5.sql` — account deletion
   (`delete_my_account`): deletes the caller's own rows (profile,
   hearts, themes, treats, dares, restores, own notes/messages) and
   then the auth user. Shared matches/moves and a surviving pair
   are kept (partner promoted to player one); only a sole-member
   pair is deleted with its history. Safe to run again.
5. Recommended: run the SQL test files next, in order:
   `supabase/tests_phase3.sql`, `supabase/tests_phase4.sql`,
   `supabase/tests_phase5.sql`. Each creates its own test
   users/pair, proves the allowed and forbidden actions, then
   removes its test data. A clean run prints only `PASS` notices.
   Fresh installs that ran the current `schema.sql` do not need
   steps 1-4 (the schema carries the same objects), but the tests
   are still worth running once. None of this was run against the
   live database from the build machine — run it here, in the
   dashboard, before shipping.

Important: apply migration_phase3.sql together with the app build
that calls these functions. An older app build loses the ability to
award, spend or buy themes the moment the migration is applied,
because direct table writes are revoked. Apply
migration_phase5.sql together with the v1.13 app build, or the
Settings "Delete account" button will fail (the rpc does not exist
yet).

REMOVED in Phase 2: auth is email-only now. Google sign-in was
removed from the app (`signInWithGoogle` is gone from the interface,
both repositories and every call site), so there is nothing to set up
here. Do NOT enable the Google provider — it would do nothing. If your
project still has Google enabled from an earlier setup, you can leave
it or turn it off; the app never uses it.

For email sign-in, keep the defaults: **Authentication -> Providers
-> Email** enabled. While testing you can turn off "Confirm email"
so sign-up does not need the confirmation link; turn it back ON
before release (the app handles the unconfirmed-email state with a
"check your email" screen and a resend button).

## 4. Copy the URL and anon key into `local.properties`

1. Open **Project Settings -> API** in the left sidebar.
2. Copy the **Project URL** and the **anon `public` key**. Never use the
   `service_role` key in the app.
3. In the repo root, copy `local.properties.example` to `local.properties`
   (if you do not have one yet) and fill in the values:

```properties
supabase.url=https://YOUR-PROJECT.supabase.co
supabase.anonKey=YOUR-ANON-KEY-HERE
# Release signing (Phase 7, see step 7):
# release.storeFile=duoplay-release.keystore
# release.storePassword=YOUR-STORE-PASSWORD
# release.keyAlias=duoplay
# release.keyPassword=YOUR-KEY-PASSWORD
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

## 7. Release keystore (Phase 7)

Create your own keystore ONCE on your PC, in the project root:

```bat
keytool -genkeypair -v -keystore duoplay-release.keystore -alias duoplay -keyalg RSA -keysize 2048 -validity 10000
```

Then fill in the four `release.*` properties in `local.properties`
(see step 4). No keystore was created on the build machine and none
is committed (`*.jks` / `*.keystore` are git-ignored). Without these
properties the release build signs with the debug key and prints a
warning — it still builds, so Play App Signing can sign the AAB
server-side instead. Back up the keystore file AND its passwords
somewhere safe (password manager / USB): losing them means you can
never update the app under the same listing. Build the release with:

```bat
gradlew.bat assembleRelease
gradlew.bat bundleRelease
```

Upload the AAB (`app/build/outputs/bundle/release/app-release.aab`)
to Play. Test the minified release APK on a phone first (R8 is on):
sign in, play a game, buy a theme (proves the Supabase rpc calls
survived minification). There are no ads in the app any more
(AdMob removed 2026-12-11), so nothing ad-related needs checking.

## 8. Privacy policy + account deletion (Phase 7, required for Play)

1. Host a privacy policy page and an account-deletion page. Draft
   text for the deletion page is in `docs/account-deletion-page.md`
   (it tells users how to delete in-app and by email, what is
   deleted, and what is kept). Replace the placeholder support email
   (`duoplay@example.com`) with your real one.
2. Replace the placeholder URLs in
   `app/src/main/java/com/duoplay/app/core/util/AppLinks.kt`
   (`PRIVACY_POLICY_URL`, `ACCOUNT_DELETION_URL`) with the real
   hosted URLs, and put both URLs in the Play Console store listing
   (privacy policy URL, and data-deletion URL).
3. In the Play Console **Data safety** form, declare: email + display
   name (account), chat messages + notes (user content, shared with
   the pair only), match history (app activity), hearts/transactions
   (in-app virtual currency only — no real-money payments in the
   app). The app shows no ads and collects no advertising ID
   (AdMob removed 2026-12-11). Data is
   encrypted in transit; users can delete it in-app (Settings ->
   Delete account, type DELETE) and via the web deletion page. The
   app does NOT collect location, contacts, photos or precise device
   identifiers, and does NOT sell data. The form must match the
   hosted privacy policy — check both say the same thing before
   submitting.

## Troubleshooting

- **"Supabase is not configured"**: `local.properties` is missing or the
  keys are blank. Check the file is in the project root and rebuild.
- **Invite code not found**: the code was typed with a wrong character.
  Codes never contain O, 0, I or 1. Create a fresh code on device A.
- **Join fails with an RLS error**: re-run `supabase/schema.sql` (or
  `supabase/migration_phase2.sql` + `supabase/migration_phase3.sql` on a
  live project) — joining goes through the `join_pair` server function,
  not a direct table update; the Phase 3 `pairs_guard` trigger blocks
  direct member changes, so an old `join_pair` without the internal-write
  flag cannot join. The current `join_pair` (Phase 3) sets the flag.
- **Chat messages do not arrive live**: check **Database -> Replication**
  in the dashboard and confirm `messages` is in the `supabase_realtime`
  publication (the schema adds it). Messages still load on next open.
