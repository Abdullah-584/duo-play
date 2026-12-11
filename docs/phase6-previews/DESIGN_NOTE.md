# DuoPlay Phase 6 — Design note (previews for approval)

**Status: PREVIEWS ONLY. No app screen has been changed.** These three previews
are the design to approve before any implementation. Fonts in the previews are
the real Bricolage Grotesque and Figtree (WOFF2 files downloaded from Google
Fonts, in `fonts/` next to the mockup HTML in `html/`).

Previews (1080×1920, light mode):
- `home-preview.png` — Home: couple + streak first, featured game, library grouped by type.
- `game-board-preview.png` — Tic Tac Toe board: paper card, coral X vs teal O, winning diagonal.
- `win-screen-preview.png` — Win screen: full-screen celebration, score, hearts, streak, Rematch/Home.

## The look: a warm game box for two

Two motifs carry the whole app. The **plum lid** — a deep plum header block on
Home — is the lid of the game box. The **paper card** (`#FFFDF8`, soft shadow,
28 dp corners) is the board/table everything is played on. No purple-blue
gradients, no glass effects, no emoji as icons, no stock illustrations, no grid
of identical rounded cards: Home mixes one wide featured tile, two medium duel
tiles, and list rows, so each section has its own shape.

## Colour tokens

| Token | Light | Use |
|---|---|---|
| Background | `#F6F4FB` cool white | Screen background |
| Ink (text) | `#241B3A` plum | Headings, body — 14.89:1 on background |
| Player One | `#F0533F` coral | P1 pieces, fills, large graphics |
| Player One text | `#BE3A22` deepened coral | P1 small/bold text — 5.04:1 on background |
| Player Two | `#12A594` teal | P2 pieces, fills, large graphics |
| Player Two text | `#0B7C6F` deepened teal | P2 small/bold text — 4.67:1 on background |
| Reward | `#FFC23D` marigold | Hearts, streak, trophy — always with plum text (10.08:1) |
| Paper | `#FFFDF8` | Boards, score cards |
| Line | `#E7E1F0` | Borders |
| Body text | `#5B5470` | Secondary text — 6.53:1 |
| Section label | `#6E6884` | Eyebrows — 4.84:1 |

The brief says "adjust shades where contrast requires it": that is why small
text and filled buttons use the deepened coral/teal instead of the pure
player colours. Pure coral on light is only 3.20:1 and pure teal only 2.82:1 —
fine for large headings and filled shapes, not for body-size text. Filled
primary buttons use deepened coral `#BE3A22` with white text (5.50:1); the
pure coral still appears in the pieces, the score bar and the turn pill.
Marigold is never used for text on light (1.48:1); it is a fill with plum text.

**One fix to apply in implementation:** the inactive bottom-nav labels in the
preview use `#8A84A0` (3.27:1 — fails AA at 12 sp). They will use `#6E6884`
(4.84:1) in the build.

## Two players, never colour alone

Player One is always **coral + rounded-square avatar + X / crosses**; Player Two
is always **teal + circular avatar + O / rings**. The shape difference (square
vs circle, X vs O) is present in avatars, score chips, turn pills, boards and
win screens, so the players are told apart even without colour. In Tic Tac Toe
this is already the game's own language; every other board gets the same
treatment (e.g. Four in a Row: coral discs vs teal discs with different face
marks; Checkers: coral square pieces vs teal round pieces; Reversi: coral
filled discs vs teal ringed discs).

## Typography

- **Bricolage Grotesque** (700/800) for headings, scores, player names, buttons.
- **Figtree** (400–800) for body, labels, captions.
- Both are SIL Open Font License — bundle the TTF/OTF files in `res/font/`
  with their licence files, replacing the current system-font-only `Type.kt`.

## Dark mode (designed separately, not just inverted)

- Background: deepened plum `#1C1433` (not black, so the player colours keep working).
- Surfaces: `#241B3A` plum, elevated `#2A2144`. Text `#F6F4FB` (16.08:1).
- In dark mode the **pure** player colours pass for text: coral `#F0533F`
  5.02:1, teal `#12A594` 5.71:1, marigold 10.89:1 — so dark mode uses the pure
  colours for text, while light mode uses the deepened variants. That is the
  deliberate asymmetry: same identity, different text shades per mode.
- Paper cards become `#2A2144` with plum text-on-dark; the plum lid becomes
  the screen background, so Home's header inverts (light text block on dark,
  with a marigold eyebrow). Shop themes restyle boards and pieces as well as
  colours: a theme supplies its own paper, line, P1/P2 accent pair and reward
  colour, and the board components read those tokens instead of hardcoding
  coral/teal.

## Shared tokens and components (implementation plan, not yet built)

- `core/theme/DuoPlayTokens.kt` — colours (light + dark + per-theme overrides),
  type scale (Display 40, Heading 30/24, Title 20/16, Body 16/14, Label 14/12),
  spacing (4/8/12/16/20/24/32), shapes (sheet 28, card 24, chip pill,
  avatar-square 16, avatar-circle 50%).
- `core/theme/DuoPlayComponents.kt` — `DuoButton` (primary/ghost), `PlayerChip`,
  `TurnPill`, `GameTile` (featured/medium/row variants), `ScoreCard`,
  `RewardPill`, `EmptyState`, `DuoDialog`. No hardcoded colours, sizes or type
  in screens; screens compose tokens only.
- Each game gets its own board component (not one shared grid style): the
  Tic Tac Toe paper board in the preview is the pattern — board surface,
  grid, and pieces drawn for that game.

## The 16 game icons (one style, drawn as vector drawables)

24×24 grid, 2.2 stroke, round caps and joins, coral + teal on a tinted tile
(coral tint `#FDE9E5`, teal tint `#E2F4F1`, gold tint `#FDF3D7`). One
recognisable object per game, clear at 48 dp. Files:
`res/drawable/ic_game_<id>.xml`.

| Game | Icon |
|---|---|
| Tic Tac Toe | 3×3 grid, coral X top-left, teal O bottom-right |
| Four in a Row | Frame with four discs in a row — three coral, one teal dropping in |
| Memory Match | Two overlapping rounded cards, front card with a star |
| Rock Paper Scissors | Scissors — two rings and crossing blades |
| Quiz Duel | Rounded speech bubble with "?" |
| Word Duel | Letter tile with "A" and a small corner "1" |
| Dots and Boxes | 3×3 dot grid with one box claimed in coral |
| Gomoku | Mini grid with five dots in a row, fifth teal |
| Sea Battle | Ship — hull, mast and flag — over two wave lines |
| Checkers | 2×2 board squares with one crowned coral disc |
| Reversi | Two overlapping discs — coral filled over a teal ring (the flip) |
| Hangman Duel | Gallows with head circle and body line |
| Bingo Duel | Ball circle with "7" |
| Draw and Guess | Diagonal pencil with tip |
| Reaction Race | Lightning bolt |
| Who Knows Me Best | Heart outline with "?" inside |

Also: matching adaptive + themed app icon (coral rounded-square X over a teal
ring on plum, same line weight), splash screen (plum lid, wordmark, X/O mark),
simple achievement icons (same line style, marigold) and treat icons
(coffee cup, film, gift — same style).

## Title rename check (all 16)

- **Connect Four → Four in a Row** (Hasbro trademark) — renamed in preview.
- **Battleship → Sea Battle** (Hasbro trademark) — renamed in preview.
- **Reversi — kept.** "Reversi" is the public-domain name of the game; the
  trademarked variant is "Othello", which we do not use.
- **Word Duel — kept.** Does not use the "Wordle" trademark.
- **Draw and Guess — kept.** Does not use the "Pictionary" trademark.
- Tic Tac Toe, Memory Match, Rock Paper Scissors, Quiz Duel, Dots and Boxes,
  Gomoku, Checkers, Hangman Duel, Bingo Duel, Reaction Race, Who Knows Me
  Best, Truth or Dare — all generic names, kept as-is.

## Accessibility

- Contrast measured with a script (numbers above); all body text ≥ 4.5:1,
  all large text and graphics ≥ 3:1, in both modes.
- Touch targets ≥ 48 dp: buttons are 48–56 dp, board cells are ~150 dp on a
  452 dp board, nav items are full-width columns.
- Players distinguished by shape + label as well as colour (see above);
  turn is also stated in words ("Muhammad to move"), never by colour alone.
- Motion: placing a piece (quick scale pop, ~120 ms), flipping (short
  rotation), turn change (chip border), streak growth (count-up), one short
  win celebration (confetti burst, ~900 ms, plays once). All of it is gated
  on the system's "Remove animations" setting (animator duration scale 0)
  and the win celebration is a single burst, not a loop. Haptics stay on the
  existing settings-gated helper (off = no vibration anywhere).
- Content descriptions on every icon-only control; large-font scaling must be
  checked on the small/large phone screenshot pass (see below).

## Decisions where the brief was silent

1. **Win screen is a full screen, not a dialog.** The current app shows an
   `AlertDialog`; the brief says "win screen", and a full screen fits the
   celebration, the score card, the hearts/streak rewards and the Rematch/Home
   actions without cramping. (The interstitial gate that used to sit
   on the Rematch/Home exits was removed with the ads, 2026-12-11.)
2. **"Partner" is a placeholder name** in the previews. The app shows the real
   display name (or "Player Two" label online) — nothing in the design depends
   on a specific name.
3. **Button fills use deepened coral** (`#BE3A22`) for AA white text; pure
   coral is kept for large shapes and pieces (see contrast section).
4. **Featured game on Home rotates** — most-played / daily pick. The preview
   shows Tic Tac Toe as most-played; the slot is data-driven, not a fixed ad.
5. **Dark background is deepened plum, not black** (see dark mode section).

## What gets built first once approved

1. Tokens + fonts: `DuoPlayTokens.kt`, bundle Bricolage Grotesque + Figtree
   in `res/font/` with OFL licences, replace `Type.kt` system fonts.
2. The 16 vector icons + app icon + splash + achievement/treat icons.
3. Shared components (`DuoPlayComponents.kt`): buttons, PlayerChip, TurnPill,
   tiles, ScoreCard, RewardPill, EmptyState, DuoDialog.
4. Home (lid, featured, duels, rows, nav) with real data.
5. `GameScreenScaffold` + Tic Tac Toe board in the new style.
6. Full-screen win screen (replacing `EndGameDialog`).
7. Remaining 15 boards, each with its own tactile board/pieces.
8. Shop themes restyling boards and pieces via tokens.
9. Screenshot pass: small + large phones, light + dark, fix clipping,
   spacing and alignment.

## Files

- `home-preview.png`, `game-board-preview.png`, `win-screen-preview.png`
- `DESIGN_NOTE.md` (this file)
- `html/home.html`, `html/game-board.html`, `html/win-screen.html` (mockup
  sources, kept so the previews can be re-rendered after feedback)
- `fonts/bricolage-latin.woff2`, `fonts/figtree-latin.woff2` (preview fonts only;
  the app build will bundle the OFL TTF/OTF files instead)
