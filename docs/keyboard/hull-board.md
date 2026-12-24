# The Hull Board

> Status: Canonical
> Last verified: 2026-12-24

`BoardShape.HULL` is the default Coding board. Letters are type on black, with no key caps; each one
still owns its whole tile. Everything else is one flat silhouette, the frame, that runs from the app's
name down the left side, round the corner under Tab, and along the bottom. The first mockup is
<https://claude.ai/artifact/LoP22AUPQko8UNCDgvHEXD>; the second pass (colour code, tabs, dock signs,
number pad) went in on the same day. The board with key caps before it is in git history.

The Text profile and other alphabets keep the ordinary boards. So does a Coding board whose rows
do not match the hull (terminal rows hidden, developer row shown, a layout pack): `HullGeometry.place`
returns null and the theme draws the keys as usual.

## Where things are

Everything is in `ime/text/keyboard/hull/`.

| File | Holds |
| --- | --- |
| `HullGeometry.kt` | The table of visible and touch boxes, on a 475 by 390 sheet (about 1 unit = 1 dp on Sam's phone) |
| `HullBoard.kt` | The frame's outline (`HullFrame`) and the drawing of every key |
| `HullArt.kt` | Palette, paths, text, and the signs drawn by hand (`HullSigns`) |
| `HullHints.kt` | What holding each letter types |
| `HullHold.kt` | The tab of a held letter, and what the smart bar and the board tell each other |
| `HullSmartbar.kt` | App name, three suggestions, VOICE; the same bar while voice runs (`HullVoiceBar`) |
| `HullSuggestions.kt` | Which suggestion goes where |
| `AppKeys.kt` | `TerminalSelector` for the dock, the last plate, and commands per app (not placed on this board yet) |

Layout files: `qwerty_wide_mod_hull` for the letters, and for the two symbol pages `western_wide_hull`
with `western_wide_mod_hull`. `BoardShapeLayouts` swaps them in.

## Drawing rules

- **Curves only on the inside.** An IME window cannot be see-through in every app, so a rounded outer
  corner shows as a black notch. The frame's outer edge is square to the screen and every curve faces
  the board's own black.
- Opaque paint only. The sheet is black, so the hull has no backdrop.
- The frame changes thickness at its corners, and nothing crosses the letters.
- Colour says what a thing gives you. **Cyan** is numbers, **peach** is signs, **slate** is commands,
  **white** is on or pressed. **Coral** is Enter, and "space will change this word": the line over the
  suggestions, the word and the stops of the space bar light together and go dark together.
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

- **App name.** Tap for MENU, hold to switch Text and Code. Says AGENT, in coral, while an agent
  waits for an answer; a tap then opens the question. Hotspot and Dev options are in MENU.
- **Suggestions.** The middle one is always the word space will commit (`HullSuggestions`). Coral
  means space will change what was typed; grey means a prediction for the next word.
- **VOICE.** Tap to talk, hold for voice history. While voice runs the frame's two round ends stay and
  light up, cyan while listening and peach while transcribing, with the wave between them. Left
  cancels, right sends, the wave pauses, and the provider's name switches provider.
- **Holding a letter** types the digit or sign beside it, and nothing else: no accents, no strip of
  extras. After 130 ms (99 of 100 of Sam's taps are shorter) the other letters step back and a tab
  shows the character with a gauge that fills until the hold counts; then the tab floods with colour.
  Shift, pressed by hand, swaps the digits for `!@#$%^&*()` and the brackets in.
- **123.** A tap opens the number page and leaves it open; space or ABC goes back. Holding 123 while the
  other thumb types, and sliding from 123 onto a key, go back on release (`MomentarySymbols`).
- **Shift** turns white and says CAPS, CTRL or ALT for what is latched. Hold still turns the dial.
- **Delete bars** fill coral as the repeat runs or a delete swipe grows.
- **Space** shows dots during a delete swipe or a cursor slide. Holding it does nothing more: on the
  other boards it hides the modifier rows, and this board is not a hull without its dock.
- **Dock:** 123, `/`, `@`, left, right, `:`, EMOJI, PASTE. Holding EMOJI or PASTE opens the clipboard.
  PASTE is dark when the clipboard is empty. In a terminal (raw input, or Termux) MOD joins 123, and
  ESC and CTRL take EMOJI's place. Elsewhere hold Shift for Ctrl and slide it left for Escape.

Never put a key under the space bar that can delete or select text. Most stray space taps land
there, and SEL ALL in that place cost Sam text. `HullTest` guards it.

## Theme

The hull paints itself with `HullColors`, so Snygg rules and key skins do not reach its keys. Of the
ordinary popups only Enter's strip is used. Board motion's opening sweep and the board light still apply.
