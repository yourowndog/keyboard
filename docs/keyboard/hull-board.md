# The Hull Board

> Status: Canonical
> Last verified: 2026-12-31

The hull draws the Coding board in every `BoardShape`; the default, `DECK`, is drawn after a picture of Sam's
and has rules of its own ([The command deck](#the-command-deck)); the rest of this page is about the others. Letters there are type on a plain field, with no key caps; each one
still owns its whole tile. Everything else is one flat silhouette, the frame, that runs from the app's
name down the left side, round the corner under Tab, and along the bottom. The first mockup is
<https://claude.ai/artifact/LoP22AUPQko8UNCDgvHEXD>; the second pass (colour code, tabs, dock signs,
number pad) and the third (looks, drawn signs, own arrows and Delete) went in on the same day. The board with key caps before it is in git history.

The Text profile and other alphabets keep the ordinary boards. So does a Coding board whose rows
do not match the hull (terminal rows hidden, developer row shown, a layout pack): `HullGeometry.place`
returns null and the theme draws the keys as usual.

## Shapes

| Shape | Rows | Under the space bar |
| --- | --- | --- |
| Command deck (`DECK`, default) | 3 + space + 2 | `123 : « ▲ » - ' CTRL` over `MOD @ ◀ ▼ ▶ / paste`; CTRL is as tall as both rows |
| Two rows (`CLASSIC`) | 3 + space + 2 | `ESC emoji : ◀ ▶ - ' ?` over `123 @ / paste CTRL`; the arrows are as tall as both rows |
| One row (`HULL`) | 3 + space + 1 | both rows' signs in one: `123 emoji @ : ◀ ▶ - / ' paste CTRL` |
| Number row + joystick (`FIVE_ROW_JOYSTICK`) | numbers + 3 + space | nothing; the frame closes with a narrow foot, MOD and 123 stand beside space |
| Centered band (`CENTER_BAND`) | 3 + space + 1 | `ESC MOD 123 « ◀ ▲ ▼ ▶ » paste ' CTRL` |

The two rows are the ones Sam typed on from March to December 2026: nine columns, every sign in its old one. In a terminal MOD joins
123, and the pipe takes the place of `?`. Of Sam's taps on that board (December 18 to 22), moved onto the two rows by
their distance from the bottom of the screen, all marks and signs land on the same key. For letters the height
decides: 87% at a height of 100, 98% at 120; the one row at 100 has 70%. All shapes and all their pages go through
`HullTest`.

## The command deck

Sam sent a picture on 2026-12-31 with "recreate this exactly images and all for the buttons". That picture is the design:
it decides places, sizes, colours, signs and drawings, and it wins over the drawing rules below. It has key caps and it has
Up and Down. Don't tidy it up; compare a change with the picture. One thing differs on Sam's word: the letter rows (slim plates, below).

- **Places** (`DeckGeometry`) were measured in the picture, on the same sheet 475 units wide. Apart from the letter rows, the board equals the picture on
  Sam's phone with: height 69, letter rows 100%, bottom rows 75%, space row not independent, inset and all gaps 0, key
  spacing 2 dp. Those are not the defaults: after using it Sam asked for the sizes they had set by then (2027-01-02) as the new zero point:
  height 75, bottom rows 50%, space row 65% by itself, key spacing 3.5 dp.
- **Slim plates** (2027-01-02): Sam found the board too tall and the letters too small. In the picture the plates took a third of every
  letter row, and of 488 recorded taps on letters only 4% came down on one. Now a plate is 14 units high instead of 26 and a row 68
  instead of 77, which at the delivered sizes makes the letters 11% taller and the board 7% shorter. Sam chose this over the signs in the corners of the keys.
- **A letter is a face with a plate over it**, one key together. The plate shows what a hold types (`HullHints.Deck`). Taps that come
  down on the upper half of the next row's plate still count for the letter above it (`REACH`), because thumbs land low.
- **Holds:** the plate's sign. On the top row, sliding inwards takes the digit, and with Shift the plates turn to digits. The full stop has `?` and `!`,
  the dash `~` and `_`, the comma `;`. With Ctrl latched the plates name the chords.
- **Colours** (`DeckPaint`) are the picture's, whatever look is chosen; looks have no swatches here. A key skin is worn over the caps.
- **Drawings** (`DeckArt`): Shift's rings fill for one capital and for caps lock; Delete's lights count the repeat; the grille of the space
  bar follows the typing rhythm, a delete swipe or a cursor slide; its two stops turn coral when space will change the word. The word on it is
  `spaceStatus` (field, app or latched modifier), and SECURE when there is none.
- **Smart bar** (`DeckBar`): ESC; MENU (tap: quick menu, again: overflow panel; hold: Text or Code); EMOJI (hold: clipboard); the window
  with three suggestions, or the quick menu as signs while there are none; VOICE (hold: history). While voice runs, ESC and VOICE become CANCEL and SEND
  and the wave has the whole window.
- Terminals get the same board: MOD and ESC are always there.

## Where things are

Everything is in `ime/text/keyboard/hull/`.

| File | Holds |
| --- | --- |
| `HullGeometry.kt` | The table of visible and touch boxes, on a sheet 475 units wide (about 1 unit = 1 dp on Sam's phone), and the size settings as sizes on it (`HullSizes`) |
| `HullBoard.kt` | The frame's outline (`HullFrame`) and the drawing of every key |
| `HullLook.kt` | The looks: paint and typefaces of each, and which one is on |
| `HullArt.kt` | Paths, text, and the signs drawn by hand (`HullSigns`) |
| `HullSkin.kt` | Which keys wear a key skin, and how it is drawn |
| `HullHints.kt` | What holding each letter types |
| `HullHold.kt` | The tab of a held letter, and what the smart bar and the board tell each other |
| `HullSmartbar.kt` | App name, three suggestions, VOICE; the same bar while voice runs (`HullVoiceBar`) |
| `HullDock.kt` | The bar with its window shut: one arm cut into the quick menu's keys |
| `DeckGeometry.kt`, `DeckArt.kt`, `DeckBoard.kt`, `DeckBar.kt` | The command deck: places, drawings, board and smart bar |
| `HullSuggestions.kt` | Which suggestion goes where |
| `AppKeys.kt` | `TerminalSelector` for the dock, the last plate, and commands per app (not placed on this board yet) |

Layout files: `qwerty_wide_mod_{deck,two,hull,joystick,band}` for the letters, and for the two symbol pages `western_wide_hull`
with `western_wide_mod_{deck,two,hull,joystick,band}`. `BoardShapeLayouts` swaps them in.

## Writing the smart bar

A `for` loop that is a branch of an `if` or `when` in a composable needs braces of its own. Two bare ones in one chain made the Compose
compiler mix up what they remember, and the keyboard crashed whenever the bar went from selected text to the quick menu (2026-12-31).
`ComposableLoopTest` fails on them.

## Drawing rules

- **Curves only on the inside.** An IME window cannot be see-through in every app, so a rounded outer
  corner shows as a black notch. The frame's outer edge is square to the screen and every curve faces
  the board's own field.
- Opaque paint only. The field is plain, so the hull has no backdrop.
- The frame changes thickness at its corners, and nothing crosses the letters.
- Colour says what a thing gives you, by role (`HullPaint`), and the roles are the same in every look:
  one colour for numbers, one for signs, a few tones for the frame's commands, `on` under a finger,
  `latch` for a latched Shift. **`live`** is Enter, and "space will change this word": the line over the
  suggestions, the word and the stops of the space bar light together and go dark together. Nothing else
  at rest may have that colour (`HullTest`).
- Every sign the letters, the pad and the dock show is drawn, in one hand for all looks; only letters,
  digits and words are set in the look's face. F and J have no marks: Sam asked what they were for.
- The arrows are the board's own: a nose and a bar on each side of the cursor, cut like Delete's head.
- Never draw keys in the same graphics layer as `boardLight`: every light frame would redraw them all.

## Geometry

The row solver cannot express this board, so `HullGeometry.applyTo` replaces the bounds it wrote. `place` finds
the rows by their keys and makes a `HullPlan`: a sheet (`HullSheet`) with the tops and bottoms of all rows, and a
visible and a touch box per key. The frame, the scenes' safe zones and the labels all take their places from it.

The size settings are sizes on that sheet (`HullSizes.of`):

| Setting | On this board |
| --- | --- |
| Height | the size of a unit downwards, smart bar included (`BAR_PER_ROW`) |
| Letter row, space row, bottom rows | heights; 100% is 75 units. The space row follows the letters at 58 to 75 unless it is independent |
| Gaps above, within and below | room between the rows; it belongs to the touch boxes of the space row and the dock |
| Space row inset | Tab and Enter stand in; the touch boxes still reach the edges |
| Key spacing | the seams between caps. Letters have no caps: there it narrows what lights up |
| Key widths | letters or dock drawn together towards the middle; the outer keys keep the rest as touch area |
| A key's own size | its width in its row, the neighbours make room; and its height and offset (`applyCustomizations`) |

The sliders show the distance from the default, which reads 0, and can go both ways from it: height 30 to 150 (default 75), letter
rows 40 to 160 (100), bottom rows 20 to 120 (50), space row 20 to 150 (65). The other shapes stop at 60 for the letters and 40 for the rows below. The limits of `HullSizes` are where they end, so no step does
nothing. Widths end at 100%, which is the whole board.

Every size has a limit below which a sign would not fit, so no setting can break the board (`HullTest` runs all shapes at the
smallest and the largest).

The scenes are drawn on the first design's 390 units and stretched to the board's height (`HullBoardArt.sceneScale`).

Letters sit on a 47.5 pitch. Touch boxes meet without gaps and run to the edges. `HullTest` checks
that every point lands on a key for all three pages.

The page behind 123 is a dial pad: three columns, each one and a half letters wide, with 0 in the
space row and signs on the left. Its MORE key opens the second page, with every sign the letters and
the pad do not have (`HullTest` checks that all of ASCII is reachable).

## What the parts do

- **Quick menu** (`ime/smartbar/QuickMenu.kt`, drawn by `HullDock`). While the bar has nothing to say its window is shut:
  the frame's top is one solid arm cut into cells, like the ALL APPS / UTILITIES / REC dock of Sam's launcher. Sam rejected
  words set in the window (2026-12-31): the bar must be part of the frame, not hold a list. Cells are CLIP, LAYOUT, HOTSPOT,
  DEV and the voice provider, each at least 51 units (44 dp) wide. HOTSPOT has a lamp and a black opening that says ON or
  OFF; the provider lies against VOICE in the colour for "in use" (`HullPaint.current`), and a tap goes to the next one. The thin line cut through the arm is where
  the window opens; it goes on down the spine (`HullLink.isDocked`). The bar is shut in an
  empty field, in a terminal, and after 0.7 seconds without a suggestion between words. A plate, an autofill chip, a copied
  text or an agent's question goes first. LAYOUT cuts the arm into every `BoardShape` and the Text board, the one in use lit;
  it stays until CLOSE or the next key.
- **Every other board** (Text, and pages without a hull) has the same bar, always in the Ops colours and with round ends,
  because no frame goes on below it.
- **Looks.** Open the panel (tap the app's name with the quick menu showing): the window at the top shows a swatch of each look. Tapping one paints the board
  and closes the panel, but the swatches stay so that looks can be tried; the right-hand end names the look
  and steps to the next, and DONE brings the suggestions back. Also in settings: Look, "Code board look".
- **App name.** Mid-sentence a tap brings the quick menu (typing puts it away). With the quick menu showing a tap opens the
  overflow panel over the letters, which repeats nothing from the bar. Hold to switch Text and Code. Says AGENT, in the live
  colour, while an agent waits for an answer; a tap then opens the question.
- **Suggestions.** The middle one is always the word space will commit (`HullSuggestions`). The live
  colour means space will change what was typed; a quieter one means a prediction for the next word.
- **Selected text** cuts the arm into COPY, CUT, PASTE and ALL.
- **VOICE.** Tap to talk, hold for voice history. While voice runs the frame's two round ends stay and
  light up, in one colour while listening and another while transcribing, with the wave between them. Left
  cancels, right sends, the wave pauses, and the provider's name switches provider.
- **Holding a letter** types the digit or sign beside it, and nothing else: no accents, no strip of
  extras. After 130 ms (99 of 100 of Sam's taps are shorter) the other letters step back and a tab
  shows the character with a gauge that fills until the hold counts; then the tab floods with colour.
  Shift, pressed by hand, swaps the digits for `!@#$%^&*()` and the brackets in.
- **123.** A tap opens the number page and leaves it open; space or ABC goes back. Holding 123 while the
  other thumb types, and sliding from 123 onto a key, go back on release (`MomentarySymbols`).
- **Shift** lights up and says CAPS, CTRL or ALT for what is latched. Hold still turns the dial.
- **Delete** has a head with a cross and two bars behind it, which light up one by one as the repeat runs or a delete swipe grows.
- **Space** shows dots during a delete swipe or a cursor slide. Holding it does nothing more: on the
  other boards it hides the modifier rows, and this board is not a hull without its dock.
- **Two characters on one hold.** Q, the full stop and the dash have a second one (`HullHints.second`): the tab has two
  halves, and sliding inwards while holding takes the other. Q gives `1`, slid right `!`. The full stop gives `?`, slid left
  `!`, which is where Sam's thumb went for both on the classic board. The dash gives `~`, slid left `_`. The hints
  on the key stand in the order of the slide.
- **Marks.** Left of the space bar the comma (hold for `;`), right of it the full stop.
- **Dock of two rows** (`isLow`, `BAND_GAP`): drawn after the dock at the foot of Sam's launcher, a dark band over a light one, both turning
  the same corner. Each band is one piece: hairlines between its keys, a wide gap between the bands. The upper band ends in round
  corners on the right; CTRL stands in a window cut out of the lower one, like the launcher's REC. The arrows are a step
  over both bands. Its dash shows only the `~`; sliding left while holding still gives `_`.
- **Dock of one row:** 123, Emoji, `@`, `:`, left, right, `-`, `/`, `'` (hold for `"`), Paste, CTRL. Holding Emoji or Paste opens the
  clipboard. Paste is dark when the clipboard is empty. In a terminal (raw input, or Termux) MOD joins 123 and ESC takes
  Emoji's place. Elsewhere hold Shift and slide it left for Escape.
- **Why the marks are where they are.** The classic board (`qwerty_wide_mod`) had two rows under the space bar, and Sam's
  hands know it. The dock is both in one row: each sign has the column it had there. Of Sam's taps on that board, September to
  December 2026, moved onto this one: comma 99%, full stop 99%, `/` 99%, `'` 97%, `@` 98% land on the same sign. `-` and `:`
  stood above `/` and `@`, so they had to move aside. Check with `HullTest` before moving any of them.

Never put a key under the space bar that can delete or select text. Most stray space taps land
there, and SEL ALL in that place cost Sam text. `HullTest` guards it.

## Looks

`HullLook` has six. A look is paint, typefaces, a dress and a scene; places, sizes and touch are shared.
Sam types on this at the bank, and also wants people to stop and say wow. The rule that serves both: rich
**material**, quiet **behavior**. Nothing performs by itself; the light moves because the phone does. No
fireworks, no props, nothing a grown-up would hide, and nothing plain either.

| Look | What it is | Behind the letters |
|---|---|---|
| Ops | the launcher's slate, coral, cyan | a globe etched into the black, and a ruler that marks the tapped column |
| Pulsar | greys and one red | the plot of a pulsar, line under line, and a red trace that rises with typing speed |
| Matrix | terminal in green phosphor, letters that glow | a huge カ that a machine can no longer show, cut into slabs, some slipped far aside |
| Brimstone | black iron with red-hot edges; tough, but no devils and no flames | a crown of black blades, rendered, with fire behind it that burns higher with typing |
| Noir | black on black on black, Enter in champagne, the only metal | fluted lacquer, a letter on the middle of a flute, and one line of light across it |
| Vapor | a flooded colonnade in a dream, frame in its tiles | a lone door in the sea before a moon far too large |

- **Scene** (`HullScene`, `HullScenes.kt`): the only layer that is redrawn per frame. Frame and keys are
  textures above it, with the field's colour in their seams.
- **Tap**: no key uses the older coloured ripple; instead a crosshair that closes on the key, the same in every look but Matrix (`HullScene.crosshair`). Its arms stay clear
  of the letters beside it, and in the live colour, so that they do not read as hyphens.
- **Tilt** (`HullTilt`): the gravity sensor, 30 times a second, only while the scene's clock runs. `HullSheen` is
  how a look's frame answers: polished, satin, only its edges, edges and faces, or glazed tiles. It breaks at the joints and
  goes out under labels. Color dodge only makes paint lighter, so black seams and dark type stay as they are.
- **Pictures** (`lit`): Brimstone's `looks/blades0..2.webp` are one place lit from the left round to the right, faded
  into each other by the tilt, and `fire` is added to them. Vapor's (`DreamScene`) are layers instead: the sky moves
  against the hall. The sources are in `tools/looks`. They are dark enough by themselves: letters have no outline.
- **Drawn** scenes (Ops, Pulsar, Noir) have no pictures. Pulsar's lines pass under a soft shade where `LETTERS` and
  `HINTS` are, so those two tables must follow the keys.
- **Wreck** (`MatrixScene`): Sam asked for glitch instead of rain. One huge character, computed once at 2.5 units to a pixel
  and cut at `CUTS`; some of the slabs stand far aside, the others hardly. It is put together again only when one moves
  (`pose`), and then its outline is left out beside every letter and sign, where it would look like a stroke of it. Two bright smears, both in the gaps
  between the rows, and wrong pixels over the space bar; nothing below that. Every 5 seconds one slab may slip, in three
  steps of 110 ms, and the slabs follow the tilt by whole pixels. One big shape and few big slips read as glitch; many
  small ones read as moss.
- **Decrypting** (`MatrixScene.drawOver`): Matrix's answer to a tap, instead of the crosshair. The pressed letter flashes
  white and torn, shows wrong shapes for 125 ms each, and is itself again, at once, after 0.62 seconds, while the picture within
  70 units jumps apart and lights up for 0.36 (`jolt`). All letters do it when the board opens (`SceneStir`), 210 ms a
  shape, for up to 1.3 seconds; at rest none does. Sam found 55 ms too fast and distracting. Only dense characters,
  none that look like a sign.
- **Dress** (`HullDress`): a rim of phosphor, red light along the frame's inside, a satin edge, or tiles.
- **Clock** (`SceneClock`): about 20 frames a second, 30 while typing. It stops 45 seconds after the last
  key, while the keyboard is hidden, and when Board motion or the system's animations are off.
- **Glitch** (`HullGlitch`, Matrix only): every 18 to 34 seconds, not within 1.5 seconds of a key, and any key ends it.
  Rows of text move 2 units at most, the gaps between them 12.

Faces differ in how large they look, so `HullType` scales each to the board's sizes. To add a look, add an
entry with its scene, its fonts with their licences in the theme's `fonts` folder, and a name in
`EnumDisplayEntries`; `HullTest` checks its contrast. A renamed look needs a line in `HullLook.renamed`.

**Key skins** (`HullSkin`, chosen in Settings → Look → Key skin) stand over a look: the letters, digits and signs on the
field get the skin's texture, and with a whole pack Delete, space and Enter too, which bring their own signs. Shift, Tab, 123 and
the dock are the frame, so they keep the look's paint. Labels take the colour that reads on the texture; the stops of the space
bar appear only when space will change the word. Under a skin Matrix's letters do not decrypt, and Delete has no bars to light.

Snygg rules do not reach the hull's keys, and MENU, emoji and clipboard keep the theme's
colours. Of the ordinary popups only Enter's strip is used. Board motion's opening sweep and the board
light still apply. `rememberHullField` paints the strip behind the system's navigation bar to match.
