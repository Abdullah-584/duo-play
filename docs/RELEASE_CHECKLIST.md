# DuoPlay — Play release checklist

Programme v2 (Phases 1–4) is complete in code. Everything below is what
remains between this tree and a Google Play submission. Every item says
who does it: **[Muhammad]**, **[Jolly]**, **[CI]** or **[Phone test]**.
Check items off in this file as they are done.

## Blockers found in Phase 4 — decide first

- [ ] **[Muhammad] Password reset cannot complete in the app today.**
  The only deep link is `duoplay://join/CODE`; there is no auth deep
  link and no set-new-password screen, so reset emails land on the
  Supabase Site URL with a token nothing consumes. Options and interim
  dashboard settings: `supabase/PRODUCTION.md` §0. Recommended: build
  the auth deep-link flow (Jolly) before launch. Do not allow-list
  `duoplay://join/**` as a redirect URL.
- [ ] **[Muhammad] Custom SMTP for Supabase Auth.** The built-in sender
  only emails project team members, 2/hour. Without custom SMTP, real
  users cannot confirm sign-up. See `supabase/PRODUCTION.md`.
- [ ] **[Muhammad] Confirm the contact email** used in the privacy
  policy, deletion page and listing: `chabdullah1472@gmail.com`
  (your public GitHub contact). Change it in `docs/privacy-policy.html`,
  `docs/account-deletion.html` and `docs/PLAY_LISTING.md` if you want a
  different one.
- [ ] **[Muhammad] DuoPlay name risk (medium).** Descriptive coinage;
  others may use/register it for games. Clearance search (Play, USPTO,
  EUIPO, IPO Pakistan) recommended before brand investment — see
  `docs/PLAY_LISTING.md`. The in-app "Wordle" label was renamed to
  "5-Letter" in Phase 4.
- [ ] **[Muhammad] Bot-farmable achievements (from Phase 3).** Decide
  whether achievements/head-to-head should exclude bot games entirely
  or keep current behaviour; see Phase 3 report notes in VERSION.txt.

## Code, CI and hosting

- [ ] **[Muhammad/Jolly] Push programme v2 to GitHub**
  (`Abdullah-584/duo-play`, main). Connector push was blocked by app
  access (403); either fix the Muse GitHub App repository access or
  push from your PC. This also lands the `.idea/` + debug-APK deletions
  and the gradlew execute bit.
- [ ] **[CI] First CI run green**: assembleDebug, unit tests, lint,
  assembleRelease, SQL suites (`.github/workflows/ci.yml`). Default
  lint may fail on real findings first run — fix from the uploaded
  report, do not disable lint.
- [ ] **[Muhammad] Enable GitHub Pages** for the policy pages:
  repo Settings → Pages → Deploy from branch `main`, folder `/docs`.
  Then verify both URLs load:
  `https://abdullah-584.github.io/duo-play/privacy-policy.html` and
  `https://abdullah-584.github.io/duo-play/account-deletion.html`.
  Until then the in-app Privacy policy link 404s.
- [ ] **[Jolly] Apply migration_phase8 live** (main agent, via Supabase
  connector) and run tests_phase8 live. migration_phase7 is already
  live. Never re-run whole `schema.sql` on the live project — its
  backfill abandons active matches.

## Signing and PC builds

- [ ] **[Muhammad] Create the upload keystore** with the keytool command
  in README "Release signing" (let keytool prompt for passwords; never
  put `-storepass` on the command line). Back it up offline in two
  places. It is the Play upload key only — enrol in Play App Signing so
  it can be reset if lost.
- [ ] **[Muhammad] Fill `release.*`** in `D:\duoplay\local.properties`
  (storeFile, storePassword, keyAlias, keyPassword) plus
  `supabase.url` / `supabase.anonKey` / `sdk.dir`. Never commit it.
- [ ] **[Muhammad] PC build, in order** (delete `D:\duoplay` fully
  before extracting a new zip; never extract over it):
  `gradlew.bat testDebugUnitTest`, `gradlew.bat lint`,
  `gradlew.bat assembleDebug`, then the Play bundle with the signing
  guard on: `gradlew.bat bundleRelease -Pduoplay.requireReleaseSigning=true`.
  The guard fails the build if no keystore is configured, so a
  debug-signed bundle can never be uploaded by mistake. Plain
  `assembleRelease` without the guard stays green for CI.
- [ ] **[Phone test] R8 release build smoke test**: install the release
  APK; sign in; session survives restart; load notes/chat/hearts (list
  decoding); buy a theme; open existing offline data; reminders fire;
  deep link `duoplay://join/CODE` cold/warm/signed-out; every tab +
  one full game. Upload the mapping file to Play Console.

## Phone testing

- [ ] **[Phone test] Two-phone test** per `docs/TWO_PHONE_TEST.md`
  (16 cases: airplane mode mid-game, backgrounding, kill app, slow
  network, simultaneous moves, rematch from both phones, leave/resume,
  chat offline). Items marked [phase7] need the live migration — done.
- [ ] **[Phone test] Accessibility spot checks**: large font 1.3× and
  360dp width (Home tiles, segmented controls, Auth/Pairing buttons,
  game headers, Draw brush row), dark mode, TalkBack (bottom nav tabs,
  chip/segmented selection, brush colours, back circles, board cells).
- [ ] **[Phone test] Screenshots** per `docs/PLAY_LISTING.md` list
  (8 shots, 1080×1920, dark/light mix) + feature graphic + icon check.

## Supabase production

- [ ] **[Muhammad] Production settings** per `supabase/PRODUCTION.md`:
  custom SMTP + raised email rate limit, Confirm email ON, Site URL
  off localhost, redirect allow-list correct for the reset decision
  above, password minimum (app currently 6 — raise app + dashboard
  together to 8+ or keep 6, never dashboard alone), CAPTCHA stays OFF
  (app sends no token), auth rate limits reviewed.
- [ ] **[Muhammad] Plan/backup decision**: Pro recommended for daily
  backups (7 days); Free has no backups — manual `db dump` routine if
  staying Free. PITR not justified pre-revenue.
- [ ] **[Muhammad] Separate production project** from development
  before public launch; release build bakes URL/anon key from
  local.properties — blank keys silently mean offline mode, check them.

## Play Console

- [ ] **[Muhammad] Create the app** in Play Console (name, default
  language, app/game, free), enrol in Play App Signing, upload the
  signed AAB to internal testing first.
- [ ] **[Muhammad] Store listing** from `docs/PLAY_LISTING.md`: short
  description (77/80 chars), full description, screenshots, feature
  graphic, category (Board, alt Casual), contact email, privacy policy
  URL (Pages link above).
- [ ] **[Muhammad] Data safety form** from `docs/PLAY_LISTING.md`
  answers: email/name/user IDs/messages/UGC/actions collected, not
  shared, encrypted in transit, deletion available, no advertising ID,
  no ads.
- [ ] **[Muhammad] Content rating questionnaire**: users can communicate
  (private paired chat/notes), UGC yes but not public, no gambling,
  hearts not purchasable, not for children/Families. Note: no
  report/block flow exists — unpair is the exit; see listing doc.
- [ ] **[Muhammad] Account deletion URL** in Play Console:
  `https://abdullah-584.github.io/duo-play/account-deletion.html`
  (must be live before review).
- [ ] **[Muhammad] Target audience, ads declaration (no ads), app
  access instructions for reviewers** (test account email/password so
  review can sign in and pair).
- [ ] **[Muhammad] Internal test track** with two real phones, then
  closed/open testing as required for new personal accounts, then
  production rollout.

## Known honest limits (not blockers, do not over-claim)

- No Gradle build, lint or R8 run has happened on the build VM (Java
  network blocked); CI + PC build are the proof. Compose screens are
  verified by reading + standalone tests (978/978 pure-Kotlin).
- ViewModel error strings (~90) are still hardcoded English; UI strings
  are extracted. Localisation would need an architecture change.
- Timing games use server-clock offset but the anchor is signal arrival
  per device; Reaction fairness is approximate.
- Engine-replay games still refold O(n) on new moves (no-op skips only).
- No Firebase push: partner invites are in-app only.
