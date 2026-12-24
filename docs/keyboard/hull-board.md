# The Hull Board

> Status: Canonical
> Last verified: 2026-12-24

`BoardShape.HULL` is the default Coding board. Letters are type on black, with no key caps; each one
still owns its whole tile. Everything else is one flat silhouette, the frame, that runs from the app's
name down the left side, round the corner under Tab, and along the bottom. The approved mockup is
<https://claude.ai/artifact/LoP22AUPQko8UNCDgvHEXD>. The board it replaced (key caps cut from a
chassis, 2026-12-22) is in git history before this one.

The Text profile and other alphabets keep the ordinary boards. So does a Coding board whose rows
do not match the hull (terminal rows hidden, developer row shown, a layout pack): `HullGeometry.place`
returns null and the theme draws the keys as usual.

## Where things are

Everything is in `ime/text/keyboard/hull/`.

| File | Holds |
| --- | --- |
| `HullGeometry.kt` | The table of visible and touch boxes, on a 475 by 390 sheet (about 1 unit = 1 dp on Sam's phone) |
| `HullBoard.kt` | The frame's outline (`HullFrame`) and the drawing of every key |
| `HullArt.kt` | Palette, paths, text |
| `HullSmartbar.kt` | App name, three suggestions, VOICE; the same bar while voice runs (`HullVoiceBar`) |
| `HullSuggestions.kt` | Which suggestion goes where |
| `AppKeys.kt` | Commands per app (not placed on this board yet) and the last plate |

Layout files: `qwerty_wide_mod_hull` for the letters and `western_wide_mod_hull` for both symbol
pages. `BoardShapeLayouts` swaps them in.

## Drawing rules

- **Curves only on the inside.** An IME window cannot be see-through in every app, so a rounded outer
  corner shows as a black notch. The frame's outer edge is square to the screen and every curve faces
  the board's own black.
- Opaque paint only. The sheet is black, so the hull has no backdrop.
- The frame changes thickness at its corners, and nothing crosses the letters.
- One solid coral mass: Enter. Peach means "space will change this word" or, on Paste, "there is
  something to paste". Cyan means on.
- Never draw keys in the same graphics layer as `boardLight`: every light frame would redraw them all.

## Geometry

The row solver cannot express this board, so `HullGeometry.applyTo` replaces the bounds it wrote. The
window is as tall as the sheet's proportions say (`KEYS_PER_BAR`, `BAR_PER_ROW`), scaled by the height
preference. Row, width, spacing and per-key size customizations have no effect here.

Letters sit on a 47.5 pitch. Touch boxes meet without gaps and run to the edges. `HullTest` checks
that every point lands on a key for all three pages.

The first symbol page has four rows of characters where the letters have three, so its top three
share the room of two.

## What the parts do

- **App name.** Tap for MENU, hold to switch Text and Code. Says AGENT, in coral, while an agent
  waits for an answer; a tap then opens the question. Hotspot and Dev options are in MENU.
- **Suggestions.** The middle one is always the word space will commit (`HullSuggestions`). Peach
  means space will change what was typed; grey means a prediction for the next word.
- **VOICE.** Tap to talk, hold for voice history. While voice runs the frame's two round ends stay and
  light up, cyan while listening and peach while transcribing, with the wave between them. Left
  cancels, right sends, the wave pauses, and the provider's name switches provider.
- **Shift** turns cyan and says CAPS, CTRL or ALT for what is latched. Hold still turns the dial.
- **Delete bars** fill coral as the repeat runs or a delete swipe grows.
- **Space** shows dots during a delete swipe or a cursor slide.
- **Dock:** MOD, ESC, 123, left, right, EMOJI (hold for the clipboard), PASTE, CTRL. PASTE is dim when
  the clipboard is empty.

Never put a key under the space bar that can delete or select text. Most stray space taps land
there, and SEL ALL in that place cost Sam text. `HullTest` guards it.

## Theme

The hull paints itself with `HullColors`, so Snygg rules and key skins do not reach its keys. Popups,
board motion's opening sweep and the board light still apply.
