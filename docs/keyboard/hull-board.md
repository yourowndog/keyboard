# The Hull Board

> Status: Canonical
> Last verified: 2026-12-31

`BoardShape.HULL` is the default Coding board. Letters are type on a plain field, with no key caps; each one
still owns its whole tile. Everything else is one flat silhouette, the frame, that runs from the app's
name down the left side, round the corner under Tab, and along the bottom. The first mockup is
<https://claude.ai/artifact/LoP22AUPQko8UNCDgvHEXD>; the second pass (colour code, tabs, dock signs,
number pad) and the third (looks, drawn signs, own arrows and Delete) went in on the same day. The board with key caps before it is in git history.

The Text profile and other alphabets keep the ordinary boards. So does a Coding board whose rows
do not match the hull (terminal rows hidden, developer row shown, a layout pack): `HullGeometry.place`
returns null and the theme draws the keys as usual.

## Where things are

Everything is in `ime/text/keyboard/hull/`.

| File | Holds |
| --- | --- |
| `HullGeometry.kt` | The table of visible and touch boxes, on a 475 by 390 sheet (about 1 unit = 1 dp on Sam's phone) |
| `HullBoard.kt` | The frame's outline (`HullFrame`) and the drawing of every key |
| `HullLook.kt` | The looks: paint and typefaces of each, and which one is on |
| `HullArt.kt` | Paths, text, and the signs drawn by hand (`HullSigns`) |
| `HullSkin.kt` | Which keys wear a key skin, and how it is drawn |
| `HullHints.kt` | What holding each letter types |
| `HullHold.kt` | The tab of a held letter, and what the smart bar and the board tell each other |
| `HullSmartbar.kt` | App name, three suggestions or the quick menu, VOICE; the same bar while voice runs (`HullVoiceBar`) |
| `HullSuggestions.kt` | Which suggestion goes where |
| `AppKeys.kt` | `TerminalSelector` for the dock, the last plate, and commands per app (not placed on this board yet) |

Layout files: `qwerty_wide_mod_hull` for the letters, and for the two symbol pages `western_wide_hull`
with `western_wide_mod_hull`. `BoardShapeLayouts` swaps them in.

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

The row solver cannot express this board, so `HullGeometry.applyTo` replaces the bounds it wrote. The
window is as tall as the sheet's proportions say (`KEYS_PER_BAR`, `BAR_PER_ROW`), scaled by the height
preference. Row, width, spacing and per-key size customizations have no effect here.

Letters sit on a 47.5 pitch. Touch boxes meet without gaps and run to the edges. `HullTest` checks
that every point lands on a key for all three pages.

The page behind 123 is a dial pad: three columns, each one and a half letters wide, with 0 in the
space row and signs on the left. Its MORE key opens the second page, with every sign the letters and
the pad do not have (`HullTest` checks that all of ASCII is reachable).

## What the parts do

- **Quick menu** (`ime/smartbar/QuickMenu.kt`). While the bar has nothing to say, its window holds MORE, CLIP, LAYOUT,
  HOTSPOT, DEV and the voice provider, so they are one tap away and the letters stay in view. That is the case in an
  empty field, in a terminal, and after 0.7 seconds without a suggestion between words. A plate, an autofill chip, a copied
  text or an agent's question goes first. LAYOUT turns the window into a picker of every `BoardShape` and the Text board; it
  stays open until DONE or the next key. HOTSPOT and the layout in use are solid blocks while on. The provider's name
  moves on to the next provider. MORE opens the panel over the letters (MENU), which repeats nothing from the bar.
- **Looks.** Open MORE: the window at the top shows a swatch of each look. Tapping one paints the board
  and closes the panel, but the swatches stay so that looks can be tried; the right-hand end names the look
  and steps to the next, and DONE brings the suggestions back. Also in settings, under Keyboard.
- **App name.** Tap to bring the quick menu into the window mid-sentence, or to put it away (typing does too); hold to switch Text and Code. Says AGENT, in the live colour, while an agent
  waits for an answer; a tap then opens the question.
- **Suggestions.** The middle one is always the word space will commit (`HullSuggestions`). The live
  colour means space will change what was typed; a quieter one means a prediction for the next word.
- **Selected text** puts COPY, CUT, PASTE and ALL in the window.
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
- **Dock:** 123, Emoji, `@`, `:`, left, right, `-`, `/`, `'` (hold for `"`), Paste, CTRL. Holding Emoji or Paste opens the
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

**Key skins** (`HullSkin`, chosen in Settings → Theme → Key skin) stand over a look: the letters, digits and signs on the
field get the skin's texture, and with a whole pack Delete, space and Enter too, which bring their own signs. Shift, Tab, 123 and
the dock are the frame, so they keep the look's paint. Labels take the colour that reads on the texture; the stops of the space
bar appear only when space will change the word. Under a skin Matrix's letters do not decrypt, and Delete has no bars to light.

Snygg rules do not reach the hull's keys, and MENU, emoji and clipboard keep the theme's
colours. Of the ordinary popups only Enter's strip is used. Board motion's opening sweep and the board
light still apply. `rememberHullField` paints the strip behind the system's navigation bar to match.
