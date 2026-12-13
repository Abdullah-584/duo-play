# DuoPlay — Google Play listing pack

Everything needed to fill the Play Console store listing, App content
(data safety, content rating, target audience) and store settings for
DuoPlay, checked against the code at HEAD `b709a1b` on 2026-12-13.
Policy/spec facts cite official Google pages; anything not verified
against an official page is marked as such. This is not legal advice —
trademark notes in §8 are risk flags for Muhammad to decide on.

**Blockers before submission (details below):** privacy-policy and
account-deletion pages are still placeholder URLs in `AppLinks.kt`
(§5); the in-app Word Duel mode is labelled "Wordle" (§8); password
reset cannot complete in the app (see `supabase/PRODUCTION.md` §0).

---

## 1. App name

- Play listing name: **DuoPlay - Play Together** (23 characters;
  Play's limit is 30 — limit per Play Console Help preview-assets /
  listing guidance, see §7 sources).
- In-app name is just **DuoPlay** (`app_name` in `strings.xml`,
  `android:label="DuoPlay"` in the manifest). That mismatch is normal
  and allowed; the listing suffix is descriptive, not a different brand.
- Package: `com.duoplay.app`, versionName 1.0.0 / versionCode 1
  (`app/build.gradle.kts`). minSdk 26, targetSdk 36.

## 2. Short description (≤ 80 characters)

> 16 two-player games, streaks, notes and chat — made for you and your partner.

**77 characters** (counted, including spaces and the em dash). No
exaggerated claims, no keyword stuffing, no other app's name.

## 3. Full description (≤ 4,000 characters)

Paste as-is. It only claims what the code does: 16 games, online /
same-phone / bot modes (bot in 13 of 16 — Draw and Guess, Reaction
Race and Who Knows Me Best are two-human games), invite-code/QR/link
pairing, streaks, daily challenges/tasks, hearts/XP/levels, themes,
treats and dares, shared notes, in-pair chat, partner online presence,
stats/achievements, dark/light themes, no ads, no in-app purchases.
Character count is stated after the block.

```text
DuoPlay is a small games room for two people. Pair with your partner
using an invite code, QR code or link, then play 16 classic
two-player games together — on two phones, on one phone passed back
and forth, or against the bot when your partner is busy.

THE 16 GAMES
Tic Tac Toe, Four in a Row, Memory Match, Rock Paper Scissors,
Quiz Duel, Word Duel, Dots and Boxes, Gomoku, Sea Battle, Checkers,
Reversi, Hangman Duel, Bingo Duel, Draw and Guess, Reaction Race and
Who Knows Me Best (a couple quiz with clean Truth or Dare cards).

PLAY YOUR WAY
• Online with your paired partner, with live moves and a simple
  "partner is online" indicator.
• Same-phone two-player for the couch, the train, or anywhere.
• Bot mode with three difficulty levels in 13 of the games, so a
  quick round never has to wait.

MORE THAN THE GAMES
• A shared streak that grows on the days you play together, with a
  restore option if a day slips.
• Daily challenges and daily tasks, hearts and XP for playing, and
  levels and achievements to chase together.
• Spend hearts on app themes, send each other treats, or set a
  friendly dare. Hearts are earned only by playing — they cannot be
  bought and have no cash value.
• Shared notes for lists, reminders and little messages, and a
  private chat that exists only between the two of you.
• Match history and stats, so the running score between you is
  always settled honestly.

PRIVATE BY DESIGN
Your pair is just the two of you: there is no public feed, no
strangers, and no way for anyone else to see your notes, chat or
games. DuoPlay has no ads and no in-app purchases.

You need an account (email and password) to pair and sync between
phones. You can delete your account and its data at any time from
Settings in the app.
```

(**1,763 characters** as written, counted including line breaks — well
under the 4,000 limit. Re-count after any edit; do not add other
apps'/games' brand names, "#1/best" claims, or keyword lists.)

## 4. Category, tags, contact

- **Category: Games → Board** is the closest fit (most of the 16 are
  board/classic games). Alternative: Games → Casual, which is broader
  and more competitive. Recommendation: **Board**, because Tic Tac
  Toe, Four in a Row, Dots and Boxes, Gomoku, Checkers and Reversi
  anchor the library and Board searchers expect exactly this.
  (Category names are Play Console's; pick from the console list at
  submission — not re-verified against a docs page here.)
- **Tags** (choose up to 5 from Play's tag list; exact tag names are
  console-side): two-player / multiplayer, board games, couples,
  casual, offline-capable same-phone play — pick the nearest matches
  the console offers; do not pick tags the app doesn't satisfy
  (e.g. nothing "online multiplayer" in the strangers-matchmaking
  sense — pairing is invite-only, so prefer "2 player" style tags).
- **Contact email**: a real, monitored address (required for the
  listing and the deletion page). The placeholder
  `duoplay@example.com` in `docs/account-deletion-page.md` must be
  replaced everywhere it appears.
- **Privacy policy URL + account-deletion URL**: §5 — both must be
  live, public pages before submission.

## 5. Data safety form answers

Basis (verified in code): dependencies are AndroidX/Compose/Room/
Hilt/WorkManager, supabase-kt (postgrest/auth/realtime/storage
plugins), Ktor/OkHttp, ZXing. **No ads SDK, no analytics, no crash
reporting, no Firebase, no Play Billing** — AdMob was removed
2026-12-11 and nothing replaced it. Manifest permissions are only
INTERNET, ACCESS_NETWORK_STATE, VIBRATE, POST_NOTIFICATIONS (local
reminders via WorkManager; no push service, no FCM token). No
location, contacts, camera, microphone, photos or advertising-ID
permission. All server traffic is HTTPS/WSS to Supabase
(`SupabaseConfig` refuses non-https URLs).

Google's definitions that decide the answers — "collect" = transmit
off-device (including via SDKs); transfers to a **service provider**
processing on the developer's behalf, and transfers from a
**user-initiated action** the user reasonably expects, do not need to
be disclosed as "sharing":
https://support.google.com/googleplay/android-developer/answer/10787469?hl=en-IN
That page also confirms: every published app (closed/open/production
tracks) must complete the form and link a privacy policy; the
developer alone is responsible for accuracy.

### Form-level answers

| Question | Answer |
|---|---|
| Does the app collect or share required user data types? | **Yes** (collects; see table) |
| Is all collected data encrypted in transit? | **Yes** (HTTPS/WSS to Supabase) |
| Can users request data deletion? | **Yes** — in-app (Settings → Delete account, type DELETE) and via the web deletion page |
| Account creation | **Yes — email + password** (username/password-style account) |
| Account deletion URL | The hosted deletion page (below) |
| Data shared with third parties? | **No** — Supabase is a service provider/processor; the paired partner receives chat/notes/game data only through the user's own pairing action. No data is sold. |
| Advertising ID collected? | **No** (no ads SDK, no AD_ID permission) |

Account deletion is a hard Play requirement, in-app **and** via a web
link entered in Play Console, with associated data actually deleted
(freezing/deactivation does not count):
https://support.google.com/googleplay/android-developer/answer/10144311?hl=en-GB
DuoPlay's in-app path exists (`delete_my_account()` server function:
profile, hearts/XP, themes, treats, dares, restores, own notes and
messages and the auth user are deleted; shared match history stays
for the partner with the deleted user's identity removed — the
deletion page draft in `docs/account-deletion-page.md` already says
this and must match the form + privacy policy word-for-word in
substance). **Still to do [Muhammad]:** host the privacy policy and
deletion pages, replace the `https://example.com/duoplay/…`
placeholders in `AppLinks.kt` and the placeholder support email,
enter both URLs in Play Console. A placeholder URL will fail review.

### Per-data-type answers

Purpose key: **Account management** and **App functionality** only.
Nothing is collected for analytics, advertising/marketing,
personalisation or developer communications. Nothing is processed
ephemerally except partner presence (note under the table).

| Data type (Play's list) | Collected? | Shared? | Required/optional | Purpose | What it is in DuoPlay |
|---|---|---|---|---|---|
| Personal info → Email address | Yes | No | Required | Account management, App functionality | Sign-in identity; confirmation/reset mail |
| Personal info → Name | Yes | No | Required | Account management, App functionality | Display name shown to partner |
| Personal info → User IDs | Yes | No | Required | Account management, App functionality | Auth user id = profile id; pair/match ids |
| Messages → Other in-app messages | Yes | No | Optional (user chooses to write) | App functionality | Chat messages + reactions, visible only to the pair |
| App activity → Other user-generated content | Yes | No | Optional | App functionality | Shared notes; custom treat/dare text; Draw and Guess drawings/words |
| App activity → Other actions | Yes | No | Required for online play | App functionality | Gameplay: matches, moves, scores; hearts/XP transactions, streaks, daily claims, themes owned, treat/dare requests, achievements inputs |

Everything else on Play's list is **not collected**: location
(approximate/precise), address, phone, race/ethnicity, political or
religious beliefs, sexual orientation, other personal info; all
financial info (hearts are earned in-app only, never bought, no
payment data, no purchase history — do not declare financial types
for a non-purchasable virtual currency); health/fitness; emails/SMS
as message content; photos/videos; audio; files/docs; calendar;
contacts; app interactions/search history/installed apps (no
analytics); web browsing; crash logs/diagnostics/performance (no
crash SDK); device or other IDs (no advertising ID, no device
identifiers collected by the app).

Notes and judgement calls:

- **Presence**: the app joins a Realtime presence channel carrying the
  user id so each partner sees the other online. It is transmitted
  off-device but not stored; Google's guidance says ephemeral
  processing still goes in the form but is not shown on the listing if
  it meets the ephemeral standard (memory-only, no longer than needed
  for the request). User IDs are already declared above, so no extra
  type is needed; if the form asks per-type "processed ephemerally",
  the honest answer for User IDs overall is **No** (the account id is
  stored), with presence covered by the privacy policy text.
- **IP addresses**: like any internet service, Supabase's servers see
  connecting IPs (auth rate limiting is IP-based). The app itself
  collects no location and no IP-derived location. Whether server
  logs make "approximate location (inferred via IP)" declarable is a
  judgement call Google's page flags ("must be disclosed" if
  collected) — recommendation: do **not** declare location (the app
  does not collect or use it), but do mention in the privacy policy
  that the hosting provider processes connection data to run and
  secure the service. Flagged as unverified interpretation, §9.
- **Offline/local data** (Room cache, preferences, same-phone games
  before sync) never leaves the device and is out of scope for the
  form per Google's on-device-processing exclusion.
- If any SDK is added later (ads, analytics, crash reporting, push),
  this table must be redone before that release ships.

## 6. Content rating (IARC questionnaire) and target audience

Answer the questionnaire truthfully; expected shape:

- **User-generated content: Yes** — chat messages, shared notes,
  drawings and custom treat/dare text. But scope it correctly in the
  follow-ups: UGC is **private between two paired users only** (invite
  code/QR/link), never public, no feed, no discovery, no strangers,
  no public profiles. Users **can communicate** with each other
  (in-pair chat) — answer yes where asked; do not claim "no
  communication" to get a lower rating.
- **No** violence/gore (Sea Battle, Checkers etc. are abstract board
  games), no sexual content (Who Knows Me Best / Truth or Dare deck
  is written clean), no profanity in app content, no drugs/alcohol,
  no horror, no discrimination content.
- **Gambling: No.** Bingo Duel and Rock Paper Scissors are games of
  chance in the casual sense, but there is no wagering, no prizes,
  nothing of value staked or won; hearts cannot be bought, sold or
  cashed out (no IAP anywhere in the code — verified: no billing
  dependency or purchase flow). Answer "simulated gambling" questions
  honestly if the questionnaire separates them: no casino-style
  wagering mechanics exist; Bingo is a number-card game against your
  partner for hearts.
- **In-app purchases: No. Ads: No.** (Both also set in store
  settings; they must match.)
- **Location sharing: No.** No location is collected or shown.
- **Target audience**: adults / older teens, **not children** — it is
  a couples/partner app with private chat. Do not opt into the
  Families programme. Exact age bands are a console decision for
  Muhammad; recommendation: declare 18+ if the console allows a
  clean adult target without extra policy burden, otherwise the
  highest teen band — but never a child band, which would trigger
  Families policy the app is not built for (chat UGC).
- **UGC moderation gap to decide on:** there is currently **no
  report/block flow** in the app (verified: no report/block UI;
  unpairing/archiving the pair exists and cuts off the partner).
  Play's UGC expectations are aimed mainly at public UGC; a private
  two-person space entered by invite is the lowest-risk shape, and
  unpair + account deletion are real exits. Residual risk remains
  that review asks how abuse is handled — cheapest mitigations, in
  order: (1) support email in listing + deletion/privacy pages as
  the report channel, stated in the privacy policy; (2) a small
  in-app "report / unpair" affordance in a later release. Decision
  for Muhammad (§9); do not claim moderation features that don't
  exist in the questionnaire or listing.

Expected rating outcome is the lowest or near-lowest band with a
"users can interact / share content" descriptor — the questionnaire
decides, not this doc; do not pre-print a rating in the description.

## 7. Screenshots and graphics

Official asset rules live in Play Console Help, "Add preview assets
to showcase your app":
https://support.google.com/googleplay/android-developer/answer/9866151?hl=en-my
The numeric specs below (2–8 phone screenshots, JPEG/24-bit PNG
without alpha, each side 320–3,840 px, long side at most twice the
short side, at least four ≥1080 px screenshots for large-format
promotion eligibility — three for games; icon 512×512; feature
graphic 1024×500; name ≤30 / short ≤80 / full ≤4,000 characters) are
the widely published Play specs but were **not all re-read on the
official page in this pass** — treat the console's own validation at
upload as authoritative and check the page above before producing
final assets (§9).

Practical plan for DuoPlay (portrait phone, 1080×1920 canvas):

- Shoot on a real phone/emulator at 1080×1920 (crop/resize raw
  20:9 captures, which are too tall for the 2:1 rule), PNG, no alpha.
- **8 screenshots, in this order** (first 3 carry the listing):
  1. Home — pair card, streak, partner online (dark theme, brand look)
  2. Games library — all 16 games visible/scrolled to top
  3. A live board mid-game — Four in a Row or Gomoku (colourful, readable)
  4. Sea Battle or Checkers mid-game (shows depth beyond mini-games)
  5. Win screen — hearts/XP gained
  6. Together — shared notes or chat (fake-but-plausible content,
     no real personal data, no real names/photos)
  7. Challenges/hearts — daily tasks, hearts balance, themes
  8. Pairing — invite code/QR (shows how the second person joins);
     blur/replace the actual code so a screenshot code can't be used
- Mix themes deliberately: mostly the default dark brand theme, with
  1–2 light-theme shots (e.g. notes/chat in light) so both looks are
  represented; the app supports light/dark/system plus unlockable
  colour themes — one shot in a bought theme (Shop/themes) can swap
  with #7 if it looks better.
- Captions: short benefit text burned into a top band is allowed
  within Play's preview-asset content guidelines; keep the real UI
  dominant and legible, no fake UI, no other apps' logos, no
  "#1/best/free" claims, no pricing. Screenshots must show the real
  app — do not mock up features that don't exist.
- Feature graphic 1024×500: DuoPlay wordmark + two-player motif on
  brand navy/gold, no screenshot collage, no text that duplicates
  claims. Icon 512×512 from the launcher icon artwork.
- Tablet screenshots: optional at launch; add 7"/10" sets only if
  the layout is checked on those sizes first — a stretched phone UI
  hurts more than no tablet shots.
- Preview video: optional; skip for v1 unless a clean 30s capture
  exists.

## 8. Trademark check — app name and the 16 game names

Not legal advice; a naming-risk review so Muhammad can decide what to
rename before it is printed on a store listing. "Generic" = the
ordinary name of a traditional game, used descriptively — generally
low risk. Risk rises when a name is a coined brand for a specific
commercial game, or when marketing copy borrows that brand.

First, a correction: the names in the code (`GameTypes.kt`) differ
slightly from the brief — **Memory Match** (not "Memory Match Duel"),
**Reaction Race** (not "Reaction Tap Race"), **Who Knows Me Best**
(not "Couple Quiz"; "couple quiz" is its description). The listing in
§3 uses the code names. Trademark notes cover both forms.

| Name | Risk | Reasoning |
|---|---|---|
| DuoPlay (app) | **Medium — check before investing in the brand** | "Duo" + "Play" is descriptive/suggestive for two-player games, which helps, but it is also an obvious coinage others may have registered or be using for games/apps (there are existing "DuoPlay"-style products in app stores and gaming). No clearance search was run for this doc. Before printing it everywhere: search Play Store, USPTO TESS, EUIPO and Pakistan IPO for DUOPLAY in games/software, and check domain/social availability. The listing suffix "- Play Together" does not cure a conflict if one exists. If a live games mark turns up, rename early — it is far cheaper now than after launch. |
| Tic Tac Toe | Low | Generic traditional game name. |
| Four in a Row | Low | Descriptive; notably avoids "Connect Four", which is a Hasbro brand. Keep avoiding it in copy/screenshots (internal class names like `ConnectFourScreen` are not user-visible and don't matter). |
| Memory Match (Duel) | Low | Generic description of matching-pairs games. Avoid "Memory" alone as a brand claim (Ravensburger's game) — "Memory Match" descriptively is fine. |
| Rock Paper Scissors | Low | Generic. |
| Quiz Duel | Low | Descriptive coinage of generic words; many unrelated uses. Don't copy any specific quiz show's branding/questions. |
| Word Duel | Low for the name; **High for current in-app copy** | The name is generic. But the app labels a mode **"Wordle"** on screen (`WordDuelScreen` tab label) and the tagline says "Wordle-style rounds" — Wordle is The New York Times' mark, actively enforced against clones. Rename the visible mode label (e.g. "5-Letter" / "Guess the Word") and drop "Wordle-style" from the tagline before release. Internal identifiers/comments are not user-visible. §3 copy already avoids the word. |
| Dots and Boxes | Low | Generic traditional game. |
| Gomoku | Low | Generic traditional game name. |
| Sea Battle | Low | Descriptive; correctly avoids "Battleship" (Hasbro brand) in user-visible text — keep it that way in copy/screenshots. |
| Checkers | Low | Generic (draughts). |
| Reversi | Low–medium | Reversi is the traditional name (19th century) and widely used generically; "Othello" is the registered brand for the same game — the app correctly uses Reversi. Keep avoiding "Othello". |
| Hangman Duel | Low | Generic game + descriptive suffix. |
| Bingo Duel | Low (trademark) | Bingo is generic. Separate from trademark: gambling-policy optics handled in §6 — no wagering/prizes. |
| Draw and Guess | Low | Descriptive; avoids "Pictionary" (brand). Keep avoiding it. |
| Reaction Race / Reaction Tap Race | Low | Descriptive coinage. |
| Who Knows Me Best / Couple Quiz | Low | Descriptive phrases. "Truth or Dare" in the tagline is a generic party-game name; keep the deck clean as written and don't borrow any branded card game's text/art. |

General rules for all listing copy, screenshots and future updates:
never use Connect Four, Battleship, Othello, Pictionary, Wordle,
Scrabble or similar brands to describe DuoPlay's games, even as
"X-style" comparisons; describe the mechanic instead ("drop discs
and connect four", "place ships in secret", "guess the 5-letter
word"). Game mechanics/rules of traditional games are not the issue —
names, artwork and copied question/word content are. Quiz/word/couple
content in the app is written in-house (`QuizBank`, `WordList`,
`CoupleQuizBank`, `TruthDareDeck`); keep it that way.

## 9. Decisions for Muhammad / unverified items

Decisions:

1. Host privacy policy + account-deletion pages; real support email;
   replace `AppLinks.kt` placeholders (blocks submission).
2. Rename the visible "Wordle" mode label + tagline before release.
3. DuoPlay clearance search (Play/USPTO/EUIPO/IPO-Pakistan) or accept
   the rename-later risk knowingly.
4. Category Board vs Casual; target-audience age band; UGC
   report-channel approach (§6).
5. Password-reset completion (PRODUCTION.md §0) — affects review
   experience and user trust, not just Supabase settings.

Unverified / check-at-submission:

- Exact screenshot/graphic numeric specs and category/tag names:
  confirm on the official preview-assets page and in Play Console
  (console validation is authoritative); §7 numbers are the standard
  published specs, not all re-read officially in this pass.
- IP-address/approximate-location data-safety interpretation (§5).
- Content-rating outcome: the IARC questionnaire decides; §6 is how
  to answer, not a promised rating.
- No trademark register was searched for any name in §8.
