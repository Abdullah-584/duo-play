# DuoPlay — Production Supabase setup

Production guide for the Supabase project behind the Play release. It sits
next to `supabase/SETUP.md` (first-time/dev setup, keystore, privacy pages);
where the two disagree on a production point, this file wins and says why.

Every step that happens in a web dashboard is marked
**[Muhammad does this]**. Nothing in this file was run against any live
project by the author; dashboard facts below were checked against the
official Supabase docs on 2026-12-13 (URLs cited inline), and app facts
were read from the code at HEAD `b709a1b`.

---

## 0. Read first: one blocker and one warning

### BLOCKER — password reset cannot finish in the current app

Verified in code:

- The only deep link the app handles is the pairing invite
  `duoplay://join/CODE` (`AndroidManifest.xml`: scheme `duoplay`, host
  `join`; `JoinDeepLink.kt`, `MainActivity.onCreate/onNewIntent`).
- There is **no auth deep link**: `SupabaseClientProvider` installs
  `install(Auth)` with no scheme/host config, `signUpWith(Email)`,
  `resetPasswordForEmail(email)` and `resendEmail(OtpType.Email.SIGNUP, …)`
  are all called **without a redirect URL**, and there is no `updateUser`
  call anywhere in `app/src/main`. `ResetPasswordScreen` only sends the
  email; its own comment says step 2 (opening the link, setting a new
  password) "belongs to Phase 5" and was never built. Settings →
  change password routes to the same send-email screen.
- Consequence: with no `redirectTo`, Supabase Auth falls back to the
  project's **Site URL** (see §5). A confirmation link still works —
  clicking it verifies the address server-side, then lands on the Site
  URL page, and the user signs in manually in the app. A **reset link
  does not work**: the recovery session arrives in the Site URL page's
  URL fragment and nothing — app or page — lets the user set a new
  password. A user who forgets their password is locked out.

**Decision needed before Play release (recommended: option A):**

- **A. Add auth deep-link handling in the app** (code change, not in this
  doc's scope): manifest intent filter for a dedicated link such as
  `duoplay://auth-callback`, Auth plugin scheme/host config, pass that
  URL as the redirect on sign-up/resend/reset, handle the incoming
  session in `MainActivity`, and a "set new password" screen calling
  `updateUser`. Then allow-list that exact URL in the dashboard (§5).
  The exact link name is a code decision — do not put a guessed
  `duoplay://…` auth URL in the dashboard before the code exists.
- **B. Host a web reset page** at the Site URL that reads the recovery
  token from the URL and calls the Auth API to set the new password.
  Works without an app update, but is a small web project of its own
  and must be built carefully (token handling, no logging of fragments).
- **C. Ship as-is** — not recommended: "forgot password" would send an
  email whose link cannot complete, which will read as a broken app in
  reviews and Play review.

Until A or B lands, §5 gives the safest interim dashboard settings.

### WARNING — never re-run the whole `schema.sql` on a live project

`schema.sql`'s header says it is safe to run again. For tables/policies
that is true, but the Phase 2 backfill near the top of the file is not
harmless on a project with real users:

```sql
update public.matches set status = 'finished' where status = 'active' and …;
update public.matches set status = 'abandoned' where status = 'active';
```

Re-running the file marks **every in-progress match abandoned** (any
active match without a result yet). Both partners' live game is killed
mid-play. So:

- Fresh production project: run `schema.sql` once (§3) — fine, no matches.
- Live project: apply only the individual `migration_phaseN.sql` files,
  in order (§3). Do **not** follow the `SETUP.md` troubleshooting line
  that suggests re-running `schema.sql` for a join/RLS error on a
  project with active matches; use the phase migrations instead.

---

## 1. Separate production and development projects

**[Muhammad does this]** Keep two Supabase projects:

| | Development (existing) | Production (new) |
|---|---|---|
| Purpose | Your testing, SQL test suites, two-phone tests | Play users only |
| Data | Throwaway test users/pairs | Real accounts — never run test suites here |
| Auth email | Confirm-email may be off while testing | Confirm-email **on**, custom SMTP (§6) |
| Keys in build | Debug builds on your PC | Release AAB only |

Why: the SQL test files (`tests_phase3.sql` … `tests_phase8.sql`) create
and delete test users; a migration mistake on the only project would hit
real users; and the release build's URL/anon key are baked in at build
time (`BuildConfig` from `local.properties`), so the project a build
points at is decided by which values were in `local.properties` when it
was built. Before building the release AAB, confirm `local.properties`
holds the **production** URL + anon key, and rebuild debug afterwards if
you switch back. (Values are never committed; do not paste them in chat.)

Note the app also runs fully offline with local repositories when no
URL/key are configured — a release build accidentally built without keys
would silently ship the offline mode, with no pairing. Check the built
app signs in against production before uploading.

## 2. Create the production project

**[Muhammad does this]**

1. Supabase Dashboard → **New project**, in the same organisation as the
   dev project (or a new one — your choice; billing is per organisation).
2. Name it something unmistakable, e.g. `duoplay-prod`, so it can never
   be confused with the dev `duoplay` project in the dashboard.
3. Set a strong database password and save it in a password manager.
   It is not used by the app; you need it for direct DB access/`pg_dump`.
4. Pick the region closest to your expected users. Region cannot be
   changed later without a new project + data migration, so choose once.
5. Wait for provisioning, then do §3–§8 in order before pointing any
   build at it.

Plan choice is §8 (backups). Everything else in this guide, including
custom SMTP, works on the Free plan.

## 3. Schema and migration order

### Fresh production project (the normal path)

**[Muhammad does this]** Dashboard → **SQL Editor** → New query → paste
the whole of `supabase/schema.sql` → Run. Once. That is all.

`schema.sql` is the cumulative file: base tables (`profiles`, `pairs`,
`matches`, `moves`, `streaks`, `notes`, `daily_challenges`, `messages`,
`hearts_transactions`, `themes_owned`, `treat_requests`,
`dare_requests`, `streak_restores`, plus `xp_transactions` from Phase 6)
and the Phase 2–8 sections appended in order (server pairing, economy
security, streak sync/unpair, account deletion, XP/levels, realtime
reliability, Phase 8 hardening), with RLS on every table and the
Realtime publication (§4). A fresh install therefore does **not** run
`migration_hearts.sql` or `migration_phase2.sql` … `migration_phase8.sql`
afterwards — they carry the same objects for older projects, and
re-running them adds nothing.

Then verify (§4) and, on the **dev** project only, keep using the test
suites. Do not run `tests_phase*.sql` on production: they create test
auth/profile rows in whatever project they run against.

### Existing/older project (only if production is ever rebuilt from an old base)

Order, from the migration file headers — each file states it must run
after the previous ones, and all are written to be re-runnable:

1. `supabase/schema.sql` (base; skip if the project already has it)
2. `supabase/migration_hearts.sql` — **only** for a project whose schema
   predates 2026-12-09 (no hearts tables). Fresh/current schema already
   includes it.
3. `supabase/migration_phase2.sql` — server pairing, shared active match
4. `supabase/migration_phase3.sql` — Hearts economy security (ship with
   the app build that calls the economy RPCs; older builds lose
   award/spend/theme-buy the moment direct writes are revoked)
5. `supabase/migration_phase4.sql` — server streaks, unpair archive
6. `supabase/migration_phase5.sql` — `delete_my_account()` (ship with
   the build whose Settings delete button calls it)
7. `supabase/migration_phase6.sql` — server-banked XP, level curve,
   all-tasks bonus
8. `supabase/migration_phase7.sql` — realtime reliability
   (`submit_move` becomes the only moves write path; must land with the
   client that calls it — an old build can read moves but not send them)
9. `supabase/migration_phase8.sql` — anon EXECUTE audit, matches policy,
   economy claim guards (daily-XP derivation must land with/after the
   client that sends the derived amount, never before it is deployed)

For future changes: one new `migration_phaseN.sql` per change, applied
to dev first, tested there, then applied to production — and fold the
same objects into `schema.sql` so a fresh project stays one file.

## 4. Realtime publication check

The schema adds nine tables to the `supabase_realtime` publication:
`matches`, `moves`, `messages`, `pairs`, `hearts_transactions`,
`treat_requests`, `dare_requests`, `streak_restores`, `streaks`.
(Partner/match presence uses Realtime presence channels —
`duoplay-presence-<pairId>`, `duoplay-match-presence-<matchId>` — which
need no publication entry.)

**[Muhammad does this]** After §3, verify in Dashboard → **Database →
Replication** that all nine are in `supabase_realtime`, or run in the
SQL Editor:

```sql
select tablename from pg_publication_tables
where pubname = 'supabase_realtime' order by tablename;
```

Expect exactly the nine names above. If one is missing, chat/moves/
hearts updates for that table arrive only on next load instead of live.
RLS still applies to the realtime feed, so a user only receives changes
for their own pair.

## 5. Auth settings and redirect URLs

App facts (verified in code): email + password only; no Google or other
provider (removed in Phase 2 — do not enable providers the app never
calls); sign-up sends display name in user metadata; when confirmation
is required the app shows a "check your email" state with a resend
button (`EmailConfirmationRequired`); resend and reset are real server
calls in online mode and no-ops offline.

**[Muhammad does this]** Dashboard → **Authentication**:

1. **Providers → Email**: enabled. **Confirm email: ON** for production
   (it may be off on dev while testing). With it off, anyone can register
   an address they don't own, including someone else's.
2. **URL Configuration → Site URL**: change it from the default
   `http://localhost:3000` to a real page you host — the same site that
   will host the privacy policy and account-deletion page
   (`docs/account-deletion-page.md`, `AppLinks.kt` placeholders still to
   be replaced). Supabase uses the Site URL as the fallback redirect
   when no allowed redirect URL applies, and the current app passes no
   redirect URL at all, so **every** confirmation and reset link lands
   on this page. The page should at minimum say "Email confirmed — open
   DuoPlay and sign in" (and, until §0 option A/B lands, it cannot
   complete a password reset — see the blocker).
   Docs: https://supabase.com/docs/guides/auth/redirect-urls
3. **URL Configuration → Redirect URLs (allow list)**: leave empty for
   the current build — nothing in the app sends a `redirectTo`, so no
   entry would ever match. In particular do **not** add
   `duoplay://join/**`: that link is the pairing invite, the app parses
   it only as an invite code, and auth tokens arriving on it would be
   ignored. When §0 option A is built, add exactly the new auth link
   (exact match preferred; wildcards exist but a broad `duoplay://**`
   would allow-list links the app doesn't handle).
4. **Password rules** (Auth settings): the app validates locally at
   **minimum 6 characters** (`AuthValidation.MIN_PASSWORD_LENGTH`) and
   gives no character-class hints. Supabase recommends a minimum of at
   least 8 and offers required-character options and leaked-password
   (HaveIBeenPwned) rejection:
   https://supabase.com/docs/guides/auth/password-security
   **Decision:** either (i) keep the dashboard minimum at 6 to match
   this build — weaker, but sign-up never fails on a password the app
   just accepted; or (ii) raise dashboard **and** app validation to 8+
   in the same release (recommended; small code change). Do not raise
   the dashboard alone: a 6–7 character password passes the app, then
   fails server-side with an error the sign-up screen wasn't designed
   around. Note existing users keep signing in with an old password
   even after rules are strengthened; they get a `WeakPasswordError`
   surfaced on sign-in per the docs above. Whether leaked-password
   protection needs a paid plan was **not** stated on the docs page
   checked — look at the toggle in your dashboard; if it is
   plan-gated it will say so there.
5. **CAPTCHA / bot protection: leave OFF.** The app sends no captcha
   token (the only mention in code is a comment). Enabling CAPTCHA in
   the dashboard would break sign-up/sign-in/reset for every user until
   the app is changed to supply tokens. Supabase recommends CAPTCHA
   against sign-up abuse once email is live
   (https://supabase.com/docs/guides/auth/auth-smtp) — treat it as a
   future app+dashboard change together, not a dashboard-only switch.
6. Email templates (Authentication → Emails): the defaults work. If you
   customise, keep them short, unbranded-marketing-free, and keep the
   confirmation/reset link variable intact; test both flows end-to-end
   after any template change. Sender name/address come from custom
   SMTP (§6), not the template.

## 6. Custom SMTP — required for production

Verified from https://supabase.com/docs/guides/auth/auth-smtp
(updated 2026-12-08, checked 2026-12-13): Supabase's built-in email
sender is **not for production** —

- it only delivers to addresses on the project's team; everyone else
  fails with "Email address not authorized";
- it is limited to **2 messages per hour** for the whole project
  (confirmations + resets + resends share the budget), the same on
  every plan, and the limit "can change without notice";
- no delivery/uptime SLA, best-effort only.

Without custom SMTP, the third person to sign up in an hour — actually
the first non-team person — cannot confirm their account. This is a
launch blocker, not a nicety.

**[Muhammad does this]**

1. Pick an email sending service with SMTP (Supabase lists Resend, AWS
   SES, Postmark, Twilio SendGrid, ZeptoMail, Brevo; any SMTP provider
   works, and custom SMTP works on the Free plan). You need a domain
   you control for the From address (e.g. `no-reply@<your-domain>`);
   the same domain can host the privacy/deletion/Site-URL pages.
2. At the provider: verify the domain and set up **SPF, DKIM and
   DMARC** DNS records as the provider instructs — Supabase calls this
   out as the main deliverability lever. Use a sender dedicated to auth
   mail, not shared with any marketing mail.
3. Dashboard → **Authentication** settings → **SMTP Settings**: enable
   custom SMTP, enter host, port, username, password, From address and
   sender name (e.g. "DuoPlay"), save. (Dashboard path names move
   occasionally; the docs page above links the current settings page.)
4. Enabling custom SMTP in the dashboard raises the project email rate
   limit to **30 messages/hour** automatically (via the Management API
   it stays at 2 until set — another reason to use the dashboard).
   Then **[Muhammad does this]** Authentication → **Rate Limits**:
   raise the email limit to a number your provider plan allows and
   your launch needs (30/hour = one sign-up every two minutes; a small
   launch spike exhausts it). Keep it finite — it is also your abuse
   brake if bots start signing up addresses.
5. Test with an address that is **not** on the project team: sign up in
   the app → confirmation arrives → link lands on the Site URL page →
   sign in works. Then test resend and forgot-password delivery
   (delivery only — reset completion is §0).

## 7. Auth rate limits (defaults to keep)

Verified from https://supabase.com/docs/guides/auth/rate-limits
(updated 2026-12-04, checked 2026-12-13). Defaults relevant to DuoPlay:

| Limit | Default | Counted by |
|---|---|---|
| Auth emails sent | 2/hour built-in sender → 30/hour after dashboard custom SMTP, then configurable | whole project |
| Sign-ups / sign-ins / recover / resend requests | 30 per 5 minutes, bursts up to 30 | IP address |
| New confirmation / reset / OTP for the same user | 1 per 60 seconds | user |
| Verification requests (`/auth/v1/verify`) | 30 per 5 minutes, bursts up to 30 | IP address |
| Token endpoint (password sign-in, refresh) | 150 per 5 minutes, bursts up to 30 | IP address |

Exceeding a limit returns HTTP 429. **[Muhammad does this]** Keep these
defaults at launch except the email limit (§6 step 4). Two practical
notes: the 60-second per-user window means the app's resend button will
fail if tapped twice quickly — that is the server working as intended,
not a bug; and IP-based limits are per source IP, so many users behind
one NAT (campus, office) share a bucket — only revisit if real users
hit 429s. Anonymous sign-ins, SMS, MFA and Web3 limits don't apply:
the app uses none of them.

## 8. Backups and plan

Verified from https://supabase.com/docs/guides/platform/backups
(updated 2026-11-12, checked 2026-12-13):

- **Free plan: no automatic backups you can restore from.** Supabase
  recommends free projects regularly export with the Supabase CLI
  `db dump` and keep off-site copies.
- **Pro**: daily automatic backups, last **7 days** accessible.
  **Team**: 14 days. **Enterprise**: up to 30 days. Restoring makes
  the project inaccessible during the restore (downtime scales with
  database size); worst case you lose up to a day of writes.
- **Point-in-Time Recovery (PITR)** is a paid add-on on top of a paid
  plan: restore to any second in a 7/14/28-day window at roughly
  **$100 / $200 / $400 per month per project** (hourly billing:
  $0.137 / $0.274 / $0.55). WAL archiving every two minutes by default
  gives a worst-case recovery point of about two minutes. The docs
  page checked does not state a minimum compute size for PITR — if the
  dashboard asks for a compute upgrade when enabling it, that is the
  current requirement; do not assume either way from this file.

**Recommendation / decision for Muhammad:** launch on **Pro** so daily
backups exist from the first real user (a couples app's data is the
product; "sorry, everyone's streaks and notes are gone" is not
recoverable reputationally). PITR at ~$100/month is hard to justify
pre-revenue; revisit if/when paying users or serious scale arrive —
daily backups bound the loss to a day. If you stay on Free to start,
**[Muhammad does this]** schedule a manual `db dump` export (CLI or
`pg_dump` with the database password from §2) at least weekly and keep
copies off the machine, knowing a failure between exports loses
everything since the last one. Either way, test that you can find
**Database → Backups** in the dashboard before launch, not during an
incident. Note database backups cover the Postgres database (including
auth users and all app tables); DuoPlay stores no user files in
Supabase Storage (the Storage plugin is installed but unused), so there
is nothing else to back up.

## 9. Keys: anon in the app, service_role nowhere near it

- The app uses exactly two values, from `local.properties` into
  `BuildConfig`: project URL (`supabase.url`, must start `https://`)
  and the **anon (public) key** (`supabase.anonKey`). RLS + the
  SECURITY DEFINER economy functions are what make shipping the anon
  key in the APK safe; it identifies the project, it does not grant
  data access by itself.
- **[Muhammad does this]** Copy URL + anon key from Dashboard →
  **Project Settings → API** of the **production** project into
  `local.properties` for the release build (§1). Never commit
  `local.properties` (git-ignored), never paste keys into chat,
  screenshots or the Play listing.
- The **service_role / secret key bypasses RLS entirely**. It must
  never be in the app, the repo, or any client. DuoPlay needs it for
  nothing at runtime — the only place it could ever appear is a
  server-side script you run yourself (e.g. manual account-deletion
  requests from the web page, if you automate those). If it ever
  leaks, rotate it in the dashboard immediately; rotating the anon key
  instead would require a new app release, since it is baked into
  installed builds.
- The database password (§2) is likewise dashboard/CLI-only.

## 10. Pre-launch checklist (production project)

**[Muhammad does this]** — all of it, in order:

- [ ] §0 decision made (reset flow A or B) — or launch knowingly without it
- [ ] Production project created, named distinctly, region chosen, DB password saved
- [ ] Plan decided (§8); if Free, manual export routine in place
- [ ] `schema.sql` run once on the fresh project; no errors
- [ ] Realtime publication verified: the nine tables (§4)
- [ ] Email provider on, Confirm email ON, no unused providers enabled
- [ ] Site URL = hosted page (not localhost); redirect allow list empty
      (or exactly the new auth link, once §0-A exists)
- [ ] Password minimum decided (§5.4) and matching the shipped app
- [ ] CAPTCHA left off (until the app supports tokens)
- [ ] Custom SMTP live with SPF/DKIM/DMARC; email rate limit raised (§6)
- [ ] Non-team test: sign-up → confirm → sign-in; resend; reset email arrives
- [ ] Release build points at production URL + anon key; installed
      release build signs in and pairs two phones against production
- [ ] Privacy policy + deletion pages hosted; `AppLinks.kt` placeholders
      replaced (code change) and URLs entered in Play Console
