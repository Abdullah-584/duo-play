# DuoPlay redesign — UX Pilot reference (v1.18)

Source: `~/workspace/user/files/uxpilot-export-12-11-26.pdf` (19 screens).
Rendered pages for implementers: `docs/uxpilot-ref/pg-01.png` … `pg-19.png`
(one image per PDF page, in order). **Read the images, do not guess the
layout from the text alone.**

Goal: restyle the WHOLE app to look exactly like the reference. This is a
presentation redesign only. All logic stays: the 16 games, Supabase
pairing/live play, Hearts economy, streaks, notes, chat, treats/dares,
themes shop, stats, settings, account deletion. No feature is removed,
no button is left dead, no fake data is invented (timers, counts and
amounts come from the real ViewModels; where the reference shows a
number the app does not have, use the closest real value, never a
hardcoded fake).

## 1. Palette — exact hex, sampled from the reference

Dark-first. These are the SAME hex values as the Phase 6 dark tokens,
so the dark palette does not change — the redesign is layout, navigation
and components on top of it.

- Background: `#1C1433` (deep plum)
- Card / surface: `#241B3A` (plum)
- Card border: subtle, ~`#3A3157` (only where the reference shows a hairline)
- Text (primary): `#F6F4FB` (cool white)
- Text (muted / secondary): `#A9A5B5` approx — use the existing dark muted token
- Player 1 / coral: `#F0533F`; deepened coral for small text/filled buttons: `#BE3A22`
- Player 2 / teal: `#12A594`; deepened teal: `#0B7C6F`
- Reward / gold: `#FFC23D`; dark text on gold: `#241B3A`
- Light board (Tic Tac Toe): white `#FFFFFF` card, cells white, X coral, O teal, empty cell = small gray dot
- Error: coral/red `#F0533F` family (error banner = dark red-tint surface, coral border)

Theme mode: the reference is dark everywhere. **Change the default theme
mode to dark** (PreferencesStore default was `"system"` → make it
`"dark"`). Keep the Light / Dark / System setting in Settings — light
mode keeps the existing light tokens (cool-white background, plum text).
The 8 shop themes keep working exactly as they do now
(`themeColorsFor` supplies paper/line/P1/P2/reward); the base theme
Midnight Navy IS this palette.

Type: Bricolage Grotesque 700/800 for display and headings, Figtree for
body — both already bundled in `res/font/`. Existing type scale stands
(Display 40 / Heading 30/24 / Title 20/16 / Body 16/14 / Label 14/12).

Shapes: cards 24dp radius, hero cards 28dp, buttons 16dp radius,
chips/pills fully rounded, bottom nav = floating pill. Touch targets
≥ 48dp. Icons: use the existing drawable icons only — never emoji as UI
icons. Avatars: the reference uses illustrated photos (Maya/Leo) which
do not exist — use initial avatars (coral rounded-square X for player 1,
teal circle O for player 2), the same PlayerChip approach as Phase 6.
Do NOT generate images.

## 2. Shared components (build/extend in DuoPlayComponents.kt)

- `HeartsPill(balance)`: gold pill, heart icon, dark count text.
- `RefHeader(eyebrow, title, trailing)`: letterspaced muted eyebrow
  (e.g. "LIBRARY", "KEEP IT ALIVE"), big bold title, optional trailing
  (usually the hearts pill or a circle icon button).
- `DuoBottomNav`: floating pill bar, dark surface, 5 items — Home, Games,
  Together, Rewards, Profile. Active item: coral circle with white icon
  + white label; inactive: muted icon + muted label. (See pg-03/09/19.)
- `ChipRow`: pill chips; selected = white pill with dark text, unselected
  = dark surface with muted text.
- `SegmentedControl`: dark pill container; selected segment = filled
  (coral for Treats/Dares, white pill for Week/Month/All time).
- `IconChip(icon, tint)`: tinted rounded-square chip behind an icon
  (coral/teal/gold/white tints, as on the game tiles and task rows).
- `GoldHeroCard` / `DarkCard`: the two hero treatments (gold solid card
  with dark text; dark surface card).
- `PrimaryButton`: coral, dark text, 16dp radius. `GhostButton`: dark
  surface with border, white text. `DarkPillButton`: dark surface pill
  (e.g. "Mark done", "View").
- `StatMiniCard`: dark card, small label + big value.
- `ModeRow`: dark card with icon chip, title, subtitle, radio circle
  on the right; selected = coral border + coral filled check circle.
- `ScoreCard(player, score, isActive)`: the game score card — active
  player gets the coral border, avatar, big score, "● Your turn" coral;
  inactive is muted with "Waiting". (See pg-05/06/07.)
- `HintBar(text, subtext)`: dark pill with bold hint + muted subtext.
  NO timer is shown unless the game already has a real one — do not
  invent a countdown.

## 3. Navigation (DuoPlayNav.kt + MainActivity)

Five tabs, floating pill bottom nav, shown only on tab screens:

| Tab | Route (landing) | Active on |
|---|---|---|
| Home | `home` | Home |
| Games | `games` (NEW GamesLibraryScreen) | Games library, Game details (lobby) |
| Together | `notes` | Notes, Chat, Treats |
| Rewards | `challenges` (NEW ChallengesScreen) | Challenges, Streak, Hearts (`hearts`, NEW), Themes (`shop`) |
| Profile | `profile` | Profile, Stats, Settings |

New routes: `games`, `challenges`, `hearts`. The Lobby route becomes
the Game details screen (same route, restyled — see §4.4). Tab
navigation uses `launchSingleTop` + `popUpTo` so the back stack does not
grow. Game / Lobby / Result / Pairing / Auth / Onboarding / ResetPassword
hide the bottom nav (as now).

Section switchers (keep the reference screens clean — the switcher lives
only on the tab landing screen, other screens in the section use the
back button):
- Together landing = Notes, with a switcher row (Notes / Chat / Treats)
  under the header that navigates to the three routes.
- Rewards landing = Daily challenges, with a switcher row
  (Challenges / Streak / Hearts / Themes) under the header.
- Stats stays under Profile (reached from Profile and from the Win
  screen's "Head-to-head statistics" link, as now).

## 4. Screens (reference page → target)

### 4.1 Welcome / Onboarding — pg-01 (OnboardingScreen)
Dark bg. Logo mark: coral rounded-square X overlapping a teal circle O,
small gold star badge top-right. "DuoPlay" huge bold white.
"Play Together. Grow Together." muted. Three pills: gamepad "16 games",
flame "Daily streaks", heart "Shared Hearts". Coral "Create account"
button → auth sign-up. Dark ghost "I already have an account" → auth
sign-in. Small muted "By continuing you agree to the Terms and Privacy
Policy." Keep the existing onboarding completion wiring.

### 4.2 Sign in / Sign up — pg-02 (AuthScreen, ResetPasswordScreen same language)
Back circle top-left. Small logo mark + "DuoPlay" centered. "Welcome
back" huge bold. "Sign in to keep your streak going with {partner}."
muted. Error banner when sign-in fails: dark red-tint surface, coral
border, red "!" icon, bold title + message. Field labels letterspaced
muted ("EMAIL", "PASSWORD"). Fields: dark surface, rounded, leading
icon (mail / lock), password has an eye toggle and a coral border in
the error state. "Forgot password?" coral link, right-aligned. Coral
"Sign in" button. Bottom: "New to DuoPlay? Create account" with
"Create account" in gold. Sign-up variant: same styling, adds the
display-name field and a "Create account" button. Keep all existing
AuthViewModel wiring (errors, loading, forgot password, email
confirmation). Reset password follows the same auth styling.

### 4.3 Games library — pg-03 (NEW GamesLibraryScreen, route `games`)
Header: eyebrow "LIBRARY", title "Games", hearts pill + avatar on the
right (avatar → Profile). Search field: dark, rounded, search icon,
"Search 16 games" — filters the grid by title. Chips: All / Strategy /
Words / Quiz / Quick (selected = white pill). Map each GameType to one
of these categories (use the existing game metadata; the Home library
already groups by type — reuse that mapping). Featured card: teal hero
card, "Featured this week" pill, big title, two-line description, white
"▶ Play" pill button (→ that game's details), big game icon in a lighter
teal rounded square on the right. Featured game = the existing Home
featured-game pick (`HomeGamePicker`). "All games" + "16 games" count.
Two-column grid of game tiles: dark card, tinted icon chip, bold title,
category label in the category colour, uppercase, muted description.
Tap a tile → Game details. Bottom nav: Games active.

### 4.4 Game details — pg-04 (restyle GameLobbyScreen, route `lobby/{gameId}`)
Top bar: back circle, "Game details" centered, share circle (shares the
game's invite/play text via the existing share intent — wire it, do not
leave it dead). Hero card in the game's accent colour (coral for Tic Tac
Toe; use the game's existing accent/category colour): "Strategy" dark
pill top-left, game icon in a dark rounded square top-right, big dark
title + dark subtitle bottom-left. Three stat mini-cards below: players
("2 players"), turns ("Strict turns" or the game's turn style), duration
("~3 min" — use the game's existing duration metadata or the value the
lobby already shows). Description paragraph (existing game description).
"Choose a mode" heading. Mode rows: Online with {partner} (subtitle "●
{partner} is online" in teal when the partner is online, else "Invite
your partner"), Local on this phone ("Pass the phone, one board"),
Practice vs bot ("Choose a difficulty" + Easy/Medium/Hard pills inside
the row when selected, Easy = gold filled). Selected row: coral border
+ coral check circle. Keep the existing best-of choice (compact chip
row under the modes). Bottom: coral button "▶ Start online match"
(label follows the selected mode). Keep the existing
`onPlay(mode, difficulty, bestOf)` wiring exactly.

### 4.5 Game screens — pg-05/06/07 (GameScreenScaffold + all 16 boards)
Scaffold, identical for every game: top bar (X close circle, title +
"Round X · Best of Y" subtitle, refresh circle that does the existing
refresh/reconnect action); live pill under it (teal dot "Live ·
{partner} connected" when online and connected; gold dot
"Reconnecting to {partner}…" when reconnecting; hidden or
mode-appropriate for local/bot — use the existing connection state,
do not invent one); the two ScoreCards side by side; the board;
HintBar with the game's real hint/status text; bottom row: "Exit
match" dark button + "Rematch" dark button (enabled per existing
logic — Rematch stays disabled until the existing logic allows it).
Boards (mechanics unchanged, only colours/layout):
- Tic Tac Toe (pg-05): LIGHT paper board — white rounded card, white
  cells, X coral, O teal, empty cell = small gray dot.
- Four in a Row (pg-06): DARK board card, dark holes, discs coral/teal
  with X/O marks, small column chevrons above, dashed coral circle as
  the drop preview.
- Memory Match (pg-07): dark board container; cards are dark rounded
  rectangles; matched pairs show their icon in the owning player's
  colour + a small X/O badge; the currently selected card gets a gold
  border + gold-tinted background; face-down cards stay plain dark.
- The other 13 boards: same scaffold; board colours follow the two
  families (light paper for grid/tile boards — Gomoku, Dots and Boxes,
  Bingo, Word Duel tiles, Quiz options; dark for disc boards — Reversi,
  Checkers; the rest keep their existing board structure restyled to
  the tokens). Pieces always use the theme's P1/P2 colours so shop
  themes still restyle the boards.

### 4.6 Match complete — pg-08 (WinScreen)
"Match complete" gold pill top-center, X close top-left. Gold trophy
badge: dark gold ring circle with a gold trophy icon, small static
confetti dots (coral/teal/gold) around it. "{Winner} wins!" huge bold.
"{Game} · Round X with {partner}" muted. Score card: winner avatar
with a gold crown badge, "N—M" huge, "FINAL SCORE" letterspaced,
loser avatar. Three stat mini-cards: "+N Hearts earned" (coral heart),
"N Day streak" (gold flame), "+N XP gained" (teal star) — all from the
real WinViewModel values (XP shown is the computed XP, as now).
Rewards breakdown card: rows "Match win +N Hearts" / "Match
participation +N Hearts" in gold, from the real hearts breakdown.
Coral "↻ Rematch {partner}" button, dark "Return home" button, gold
link "Head-to-head statistics →" (existing onStats). Draw and bot-loss
states keep their existing copy, restyled the same way.

### 4.7 Daily challenges — pg-09 (NEW ChallengesScreen, route `challenges`)
Header: eyebrow "RESETS IN {real reset time}" + "Daily challenges" +
hearts pill. Rewards switcher row under the header (Challenges /
Streak / Hearts / Themes). Summary card: "N of 3 tasks complete
today", gold ring with the real %, a 3-segment progress bar, bonus row
inside (gold gift icon chip, "Finish all three for a bonus" +
"Bonus Hearts and XP added to your totals"). "Today's tasks" heading.
Task cards from the real daily challenge/tasks state (HomeViewModel,
`claimChallengeReward`): icon chip, title, "x of y complete", status
pill (Claimed = teal pill, Ready = gold pill, In progress = dark
pill), progress bar in the matching colour, "Reward: +N Hearts · +M
XP", and on the ready card a coral "Claim reward" button (gift icon,
no emoji) — the ready card gets a gold border. Dashed-border bonus
card at the bottom: "All tasks completed bonus", "Unlocks when all
three tasks are claimed", "N/3" on the right. Bottom nav: Rewards
active.

### 4.8 Streak — pg-10 (StreakScreen)
Header: eyebrow "KEEP IT ALIVE" + "Streak" + hearts pill. Gold hero
card: dark flame icon chip top-left, "Best: N days" dark pill
top-right, giant number in dark, "day streak" bold dark, "Complete
today to make it N." dark. Calendar card: month navigation (chevron
circles, "Month Year" bold center), weekday headers muted, day cells —
completed = gold fill with dark number, missed = dark ring with muted
number, today = coral ring with white number, future = muted number.
Legend: gold dot Completed, ring Missed, coral ring Today. "This week"
row card ("N of 7 days" + gold progress bar). "Milestones" heading:
three cards (3 / 7 / 30 days) — earned = gold medal icon + "EARNED"
gold + gold border; in progress = "N OF 7"; locked = lock icon +
"LOCKED". Restore card: coral restore icon chip, "Restore your streak",
real subtext, "Eligible · You have N Hearts" + coral "Restore" button
wired to the existing restore flow. Keep all existing StreakScreen
data and wiring; only the layout/colours change.

### 4.9 Chat — pg-11 (ChatScreen)
Top bar: back circle, partner avatar with teal online dot, "{Partner}"
bold + "Online · Private space" teal (or "Offline" muted when the
partner is offline — use the real presence state), "..." circle (opens
the existing overflow actions, if any — otherwise omit it). "TODAY"
date pill centered. Partner bubbles: dark surface, left, avatar
below-left + time. Own bubbles: coral, right, "time · Read" below.
Challenge card (only when a challenge message exists, as now):
"CHALLENGE SENT" letterspaced, coral game icon chip, game title,
"Best of 5 · Online", white "Accept challenge" pill wired to the
existing challenge accept flow. Reaction chip ("♥ 1") under a message
only when the message really has reactions. Quick-reaction row above
the input: five tinted circles (heart, flame, smile, hand, gamepad)
— each sends the corresponding quick message via the existing
`sendMessage` path. Input: dark pill field "Message {partner}" +
attach icon + coral send circle. Keep all existing ChatViewModel
wiring (live messages, send, retry, pairing prompt when unpaired).

### 4.10 Shared notes — pg-12 (NotesScreen, Together landing)
Header: eyebrow "TOGETHER" + "Shared notes" + search circle (filters
notes by text). Together switcher row under the header (Notes / Chat /
Treats). Chips: All / Checklists / Reminders (the existing note
filters). "📌 PINNED" section label (pin icon, no emoji): the pinned
love note as a GOLD card — dark "Love note" pill top-left, coral heart
top-right, big bold dark quote, "From {name} · Edited {time}" dark,
dark "✎ Edit" pill button. "RECENT": checklist cards — icon chip,
title, "Checklist · x of y done", progress bar in the card's accent,
checklist rows with coral checked boxes + strikethrough for done items
and empty boxes for open ones (tapping toggles, as now); reminder rows
with gold bell icon, title, "Note · Shared with {partner}", gold
"Tomorrow 8 PM" pill (real reminder time). Coral FAB "+ New note"
bottom-right above the nav bar. Keep all existing NotesViewModel
wiring (create/edit/pin/checklist/reminders/delete).

### 4.11 Hearts — pg-13 (NEW HeartsScreen, route `hearts`)
Header: eyebrow "VIRTUAL BALANCE" + "Hearts" + history circle (→ the
full ledger, i.e. the Recent activity list expanded — if no separate
ledger screen exists, the history button scrolls to Recent activity).
Rewards switcher row under the header. Gold hero card: dark heart
icon chip top-left, "Shared with {partner}" dark pill top-right, giant
balance in dark, "Hearts available", two inner boxes: "EARNED THIS
MONTH +N" / "SPENT THIS MONTH -N" (from the real hearts ledger;
monthly sums computed from the ledger's dated rows). "How to earn
Hearts" heading: one dark card with divided rows — icon chip, title,
subtext, gold "+N" on the right — using the REAL economy amounts
(win 10 / draw 3 / loss 1 / bot win 5 / daily challenge 15 / daily
task 5 / streak milestone 25 / 100; see `EconomyServerRules`).
"Recent activity" + "See all" coral link: rows from the real ledger
(title, time, gold "+N" for earned / white "-N" for spent). Data from
HeartsViewModel.

### 4.12 Themes — pg-14 (ShopScreen)
Top bar: back circle, "Themes" centered, hearts pill right. Current
theme card: swatch icon (P1 square + P2 circle), "CURRENT THEME"
eyebrow, theme name bold, "✓ Applied" teal pill. Preview card for the
SELECTED theme, in that theme's paper colour: dark pill with the theme
name top-left, "♥ price" top-right, three preview tiles (X tile, O
tile, trophy tile), bold title + description, colour dots, buy button
in the theme's dark colour ("♥ Buy for N Hearts" / "Apply" when owned).
"All themes" + "8 themes": two-column grid of dark cards — coloured
header swatch (theme paper with P1 square + P2 circle), theme name,
"♥ N Hearts" gold or "Owned · Applied" teal; the current theme's card
gets a teal border. Keep the existing ShopScreen buy/apply wiring and
the 8 themes exactly.

### 4.13 Treats & Dares — pg-15 (TreatsScreen)
Header: eyebrow "TOGETHER" + "Treats & Dares" + history circle.
Segmented control: Treats (coral filled) / Dares. Incoming request
card (gold border): "● INCOMING REQUEST" gold letterspaced + time
ago, gold icon chip, title, subtext, "Decline" dark button + "✓
Accept" coral button — wired to the existing respond flow. "Send a
treat" heading: two-column grid of dark tiles — icon chip, title,
subtext; Custom Treat tile has a dashed border and opens the existing
custom-treat flow. "Request history": dark card with rows (status
icon, "Title · sent to {partner} / status · time", "Mark done" dark
pill when applicable). Dares tab: same layout with the dare items
(send costs 20 Hearts, completion earns the partner 10 — real
amounts). Keep all existing TreatsScreen wiring.

### 4.14 Statistics — pg-16 (StatsScreen)
Header: eyebrow "YOUR RECORD" + "Statistics" + hearts pill.
Segmented control: Week / Month / All time (selected = white pill).
Two stat cards in a row: dark card "TOTAL GAMES N / Across X games"
+ coral card "WIN RATE N% / {Name}, all time" (dark text). Head-to-
head card: "Head-to-head" + "♛ {Leader} leads" gold; big numbers
coral (you) / white (draws) / teal (partner); split progress bar.
Win-rate chart card: "{Name} win rate" + "Last 6 weeks", coral line
chart drawn with Canvas from the existing weekly data, W1–W6 labels.
Last 10 matches card: W/L/D letter chips (coral W, teal L, gray D) +
legend "● {You} win ● {Partner} win ● Draw". Per-game card: rows with
name, "N – M", and a coral/teal split bar. Level card: "LEVEL N",
"X / Y XP" + gold pill "♥ N Hearts this month", gold XP progress bar,
achievement chips (medal / flame / star icons + names). Keep all
existing StatsViewModel data. Bottom nav: Profile active.

### 4.15 Profile — pg-17 (ProfileScreen)
"Profile" title + gear circle top-right (→ Settings). Profile card:
avatar with coral X badge, name bold, "Player 1 · email" muted,
"Level N · X XP" muted, "✎ Edit profile" dark pill full width
(opens the existing edit-profile flow). Partner card: partner avatar
with teal O badge, "Partner: {name}", "● Connected since {date}" teal,
"View" dark pill (→ Pairing). Three stat mini-cards: Games / Win rate
(coral) / Day streak. "Achievements" + "N of 24": horizontal scrolling
row of achievement tiles (gold/coral/teal/muted icon circles + names).
Current theme card: swatch icon, "CURRENT THEME / {name}", coral
"Change" button (→ Themes). Bottom nav: Profile active.

### 4.16 Settings — pg-18 (SettingsScreen)
Back circle + "Settings" title. "APPEARANCE" eyebrow: segmented
Light / Dark / System (selected = lighter pill). "NOTIFICATIONS"
eyebrow: rows with icon chip, title, subtext, coral toggle switch —
Notifications, Daily 8 PM reminder, Haptics (keep the existing
SettingsViewModel wiring + permission flow). "ACCOUNT": email row,
Change password, Account management (existing delete-account flow),
Privacy policy row (kept). "Supabase connected / Last synced …" card
(real state). "Sign out" coral-outline button. "DuoPlay 1.0.0" muted
at the bottom. Sign-out dialog: dark card, coral logout icon chip,
"Sign out of DuoPlay?" bold, the existing explanation text, "Cancel"
dark button + "Sign out" coral button (existing sign-out wiring).

### 4.17 Home — pg-19 (HomeScreen)
Top bar: logo mark + "DuoPlay" bold left; hearts pill, bell circle,
avatar circle right. Bell → Chat (partner messages); show the red dot
only when the chat really has unread messages, otherwise no dot.
Avatar → Profile. Hero card (dark): "Good evening, {Name}"
(time-aware greeting) + "{Partner} is online" teal pill (or muted
"offline" when not online); avatars left/right with "N—M" huge centre
+ "HEAD-TO-HEAD" letterspaced; "Name / Player 1 · X" and "{Partner} /
Player 2 · O" under the avatars; coral "↻ Rematch {partner}" button
(→ the featured/most-played game's details, as the current Home
rematch does) + dark chat icon button (→ Chat); "♛ {Leader} leads by N
across M matches" gold, centered. Three stat tiles: gold card "🔥 N
day streak" (→ Streak), dark card "♥ +N Hearts this week" (→ Hearts),
dark card with a teal progress ring "N/3 Daily tasks · +N Hearts left"
(→ Challenges). Weekly activity card: "Weekly activity" + "N matches",
M–S bars (teal, today gold and taller, future muted). "Featured" +
"All 16 games" coral link (→ Games): horizontal scrolling featured
cards — coral card for the featured game ("Strategy · Featured" pill,
icon chip, big dark title, description, mini white board preview,
dark "▶ Play with {partner}" button) and a teal card for the second
featured game. "Library" + "16 games": chips All / Strategy / Words /
Quiz / Quick (same categories as the Games screen) and the two-column
game tiles. Unpaired state: keep the existing pairing prompt, restyled
in this language (the reference assumes a pair; the prompt replaces
the hero card when unpaired). Bottom nav: Home active.

### 4.18 Pairing — no reference page (PairingScreen)
Restyle in this language (dark bg, header, dark cards, coral primary
button, QR in a light card). KEEP THE v1.17 FIX: the paired check must
be `pair != null && pair.archivedAtEpochMs == null` — never
`pair?.archivedAtEpochMs == null` on its own (it is true when there is
no pair at all and crashes the screen). Do not reintroduce that bug.

## 5. Rules

- Presentation only. Do NOT change ViewModels, repositories, engines,
  domain models, Supabase SQL, or the Hearts economy amounts. New
  screens reuse existing ViewModels (HomeViewModel for challenges,
  HeartsViewModel for Hearts, etc.). If a screen needs data its
  ViewModel does not expose, add the smallest read-only exposure in
  that ViewModel — no behaviour change.
- No dead buttons: every button navigates, opens a real flow, or is
  removed. No fake timers, counts, or amounts.
- Keep every feature: all 16 games, bot/local/online modes, rematch,
  reconnect, chat, notes, rewards, streak restore, unpair, account
  deletion, privacy policy link, deep links.
- Strings: new copy goes in `strings.xml` (do not hardcode user-facing
  text in composables where a string resource already exists for it).
- Accessibility: every Icon has a contentDescription (decorative =
  explicit null), touch targets ≥ 48dp, keep the existing contrast
  bar (worst text pairing ≥ 4.5:1).
- No AdMob anywhere (removed in v1.15). No new dependencies.
- `DuoPlayTokensTest` contrast assertions: the dark palette is
  unchanged, so they should still pass. If a token value must change
  for the redesign, update the test expectation honestly and note it
  in the report — do not weaken a test to hide a real regression.

## 6. Verification and delivery

- Run the standalone test recipe from `docs/TESTING.md` (kotlinc 2.0.21
  + JDK 17 in `~/.tt-tools/`, JUnit 4.13.2). Target: 818/818 PASS.
  (Compose screens are not covered by the standalone run; review them
  by reading the code.)
- Grep for leftovers: no `colorScheme` usage in game screens (boards
  read the tokens directly), no old light-theme home/library layouts.
- Bump `VERSION.txt` (v1.18 entry: UX Pilot redesign, what changed,
  tests 818/818, no APK built on this machine) and add a short
  "Phase 8 — UX Pilot redesign (2026-12-11, v1.18)" section to
  README.md. Update the DuoPlay entry in `~/MEMORY.md`.
- Rebuild the zip exactly as before, from `~/workspace`:
  `zip -rq your_files/duoplay/duoplay-kotlin-source.zip duoplay -x
  "duoplay/local.properties" "duoplay/.gradle/*" "duoplay/build/*"
  "duoplay/app/build/*" "duoplay/*.keystore"`, copy to
  `duoplay-kotlin-source-v1.18.zip`. Verify with `unzip -l` (no
  local.properties / keystore / build dirs; 370 files expected, +2 new
  screens ≈ 372) and `unzip -p` (VERSION.txt v1.18, no `monetization/`
  entries). Do NOT present the v1.17 copies as current.
- Report back: what changed per screen, test output, zip path, and
  anything that could not be done (e.g. the Gradle build on this
  machine is still blocked by the Java-network sandbox rule — the user
  builds on his PC, as before).
