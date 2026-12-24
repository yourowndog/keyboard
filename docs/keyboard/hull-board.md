# The Hull Board

> Status: Canonical
> Last verified: 2026-12-24

`BoardShape.HULL` is the default Coding board. It is drawn as one chassis: special keys are cut
from a hull that runs down the left side, and depth comes from overlap and black seams, not from
gradients. The approved mockup is <https://claude.ai/artifact/DHtCjhP7jT7r31jpSAtj1b>.

The Text profile and other alphabets keep the ordinary boards. So does a Coding board whose rows
do not match the hull (terminal rows hidden, developer row shown, a layout pack): `HullGeometry.place`
returns null and the theme draws the keys as usual.

## Where things are

Everything is in `ime/text/keyboard/hull/`.

| File | Holds |
| --- | --- |
| `HullGeometry.kt` | The table of visible and touch boxes, on a 475 by 390 sheet (about 1 unit = 1 dp on Sam's phone) |
| `HullBoard.kt` | Outlines and drawing of the keys, the commit line and the instruments |
| `HullArt.kt` | Palette, rounded outlines, text |
| `HullSmartbar.kt` | App cap, three suggestions, MENU |
| `HullReadout.kt` | Which suggestion goes where; typing speed, rhythm, tap drift |
| `AppKeys.kt` | What the three app keys do in each app; the last plate |

Layout files: `qwerty_wide_mod_hull` for the letters and `western_wide_mod_hull` for both symbol
pages. `BoardShapeLayouts` swaps them in.

## Geometry

The row solver cannot express this board: Ctrl is two rows tall, the arrows share a ring, and Enter
bends into the dock. The solver still decides the window's height, so height preferences work.
`HullGeometry.applyTo` then replaces the bounds the solver wrote. Width, spacing and per-key
size customizations have no effect here.

Touch boxes meet without gaps and run to the edges. `HullTest` checks that every point lands on a
key for all three pages. The order of the dock keys in the layout files matters: up and down come
before left and right, because their boxes overlap in the ring.

The first symbol page has four rows of characters where the letters have three, so its top three
share the room of two.

## What the parts say

- **Commit line.** Runs from the middle suggestion to the window in the space bar. The middle
  suggestion is always the word space will commit (`HullSuggestions`). Coral means space will change
  the typed word.
- **Telemetry strip.** Words per minute, whether a fix is coming, and where the last tap landed on
  its key. A held modifier or caps lock takes the last label's place.
- **Rhythm dots** left of A: the last eight characters, quicker lights more.
- **Status lights** right of L: ADB (USB or wireless debugging is on), HOT (hotspot), LAN (the phone
  is on Wi-Fi, Ethernet or a VPN).
- **Shift dial.** Coral for one capital, a closed ring for caps lock. Hold still turns it (Ctrl, Alt, Esc).
- **Delete fins.** Fill as the repeat runs or a delete swipe grows.

## Keys that changed

- Home, End and the pipe key are gone. `|` is still a hold on V and on the symbol page.
- Emoji and Voice moved from the smart bar to the dock. Hold Emoji for the clipboard, hold Voice for
  voice history.
- The app cap switches between Text and Code; hold it to switch language.
- Hotspot and Dev are `TOGGLE_HOTSPOT` and `DEV_SETTINGS`.
- The app keys are SPACE, UNDO and PASTE; in Termux `~/`, CTRL R and CTRL C; in Samsara LAST PLATE,
  TODAY and CAPS. The last plate is kept in memory only.
- The first app key sits right below the space bar, where most space taps landed on the board before
  this one. It was SEL ALL, which cost Sam text. Never put a key there that can delete or select text.

## Theme

The hull paints itself with `HullColors`, so Snygg rules and key skins do not reach its keys. The
backdrop, popups, board motion's opening sweep and the board light still apply.
