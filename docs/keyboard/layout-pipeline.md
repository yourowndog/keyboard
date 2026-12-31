# Layout Pipeline

> Status: Canonical  
> Last verified: 2026-07-12
> Verified against: `LayoutManager.kt`, `LayoutArrangement.kt`, `KeyData.kt`,
> layout extension assets, subtype assets, and `app/layoutbuilder`

## Bundled extension layouts

1. The active subtype supplies component names for characters, symbols,
   numeric rows, popup mappings, and related layout families.
2. `org.florisboard.layouts/extension.json` registers each layout component.
3. A component without an explicit arrangement file resolves conventionally to
   `layouts/<layout-type>/<component-id>.json`.
4. `LayoutManager` loads and caches the registered layout and popup data.
5. `mergeLayouts()` creates the final rows for the current keyboard mode.

The active subtype registry is:

```text
app/src/main/assets/ime/keyboard/
  org.florisboard.localization/extension.json
```

Bundled layout components and files are under:

```text
app/src/main/assets/ime/keyboard/
  org.florisboard.layouts/
    extension.json
    layouts/
```

## Layout selection settings

> Last verified: 2026-08-05 against `LocalizationScreen.kt`,
> `SubtypeEditorScreen.kt`, `SubtypeManager.kt`, `Routes.kt`, and
> `DevtoolsScreen.kt`.

Settings opens **Languages** (Layout, More) directly onto the subtype list. A subtype binds its
language to the character, symbol, numeric, phone, popup, currency, composer,
punctuation, and NLP components used by the keyboard.

When no subtype is persisted, the runtime uses `Subtype.DEFAULT`. The list
shows that effective subtype as **Default** instead of reporting an empty
configuration. It is a presentation entry only: it is not inserted into
`subtypesFlow` or serialized until the user edits and saves it. Saving follows
the normal add path, assigns a real subtype id, and preserves the rest of the
configured list. The implicit entry cannot be deleted.

Every subtype editor also exposes a permanent **Factory default** recovery
card. Loading it fills the editor with the exact `Subtype.DEFAULT` bindings but
does not save immediately. When editing a configured subtype, the recovery
preserves that subtype's id, so the normal Save action repairs the existing
entry in place instead of appending another subtype.

The persisted `qwerty_wide_full` compatibility id resolves explicitly to the
shipped `qwerty_wide.json` arrangement and `qwerty_wide_mod` modifier. The
explicit arrangement path prevents that selectable compatibility entry from
falling through to a nonexistent `characters/qwerty_wide_full.json` file.

The repair was validated on a physical `SM_S938U` on 2026-08-05 with the
in-place debug upgrade `0.5.0-debug+65dae525`. OmniBoard remained the selected
IME, and both existing subtype records survived the upgrade with the
`qwerty_wide_full` binding intact.

Configured subtypes remain in persisted order. Each row shows the character,
primary-symbol, secondary-symbol, and currency-set binding. Numeric and phone
families remain in the editor because adding all eight slots would turn the
compact list summary into another crowded editor.

The display-language selector, subtype-language key-label switch, and language
pack manager are still backed by their original preferences and route, but are
available from Devtools rather than the primary Layouts screen. Layout Builder
is likewise routed only from Devtools. Its `LayoutPack`, repository, validation,
and application/runtime constructor wiring remain intact.

## Profiles: Text and Coding

> Last verified: 2026-11-12 against `ProfileLayouts.kt` and the bundled assets.

The active keyboard profile (`KeyboardProfile`, persisted as
`keyboard__active_profile_id`) chooses between two boards. LAYOUT on the
smart bar's quick menu picks Text, or Coding with one of its board shapes; the key
code `TOGGLE_KEYBOARD_PROFILE` (`-308`) switches between the two. The first row of
Settings > Layout toggles it too.

- **Coding** uses the subtype's own layouts: `qwerty_wide` letters with its two
  utility rows, and the atom key (`-202`) opens `symbols/western_wide` with
  `#+=` (`-203`) leading to `symbols2/western_wide`.
- **Text** is the conventional board from the LCARS Jefferies mockup. For a
  subtype in the Coding family (`qwerty_wide`, `qwerty_wide_full`,
  `qwerty_wide_swipe`) `ProfileLayouts` swaps in `characters/qwerty_text`
  (shift, letters, delete; `123`, comma, space, period, enter) and the
  `western_text` symbol pages. Other alphabets keep their own layouts.

Each profile's symbol pages are also its hint plates (see Hints below), and
the plates are bottom-aligned, so a symbol layout with a row more than the letters
keeps its top row off the plates. Text shows `1-0`, `@#$&*-+()`, `!"':;/?`, as
in the mockup.

Coding is the daily board (Sam uses it for texting and Termux alike, 2026-12-03).
It has no number row (retired 2026-12-19 at Sam's request): tapping Shift swaps the
`qwertyuiop` plates to `1234567890`, and a long press then types the digit. Unshifted, the
plates carry everyday symbols rather than code operators: the shifted digits
`!@#$%^&*()` on `qwertyuiop`, `'":;-+=_~` on `asdfghjkl`, and `?/\|<>` plus the backtick
on `zxcvbnm`. The `symbols/western_wide` page is those rows at full size under a row of
digits; `#+=` (`symbols2/western_wide`) holds brackets, currency and math signs.

### Board shapes

`prefs.keyboard.boardShape` (Settings > Layout > Board shape) picks how the daily board
arranges its terminal keys. `BoardShapeLayouts` swaps only the `qwerty_wide_mod` modifier
(and the symbol pages, what holding a letter types and, for the five-row shape, the number row); the letters never change, and
the Text profile and other alphabets are untouched. [The hull](hull-board.md) places and draws all of them, by the size settings.

| Shape | Modifier | Rows outside the letters |
| --- | --- | --- |
| `DECK` (default) | `qwerty_wide_mod_deck` | `⇥ , space . ↵`, two rows as in Sam's picture: see [the hull board](hull-board.md#the-command-deck) |
| `CLASSIC` | `qwerty_wide_mod_two` | `⇥ , space . ↵`, two rows in Sam's old columns |
| `HULL` | `qwerty_wide_mod_hull` | `⇥ , space . ↵` and a one-row dock |
| `FIVE_ROW_JOYSTICK` | `qwerty_wide_mod_joystick` | `numericRow/western_arabic_terminal` (`⎋ #+= 1…0 CTRL`, always shown), `⇥ MOD , space . ◎ ↵` |
| `CENTER_BAND` | `qwerty_wide_mod_band` | `⇥ , space . ↵`, one band `⎋ MOD #+= « ← ↑ ↓ → » paste ' CTRL` |

Sam's fixed points hold in every shape and are pinned by `BoardShapeTest` and `HullTest`: Tab first on
the space-bar row, equal width units either side of Space, and the arrow cluster centred.
In the five-row shape Space is 3 units instead of 5, because MOD and the joystick take a
unit each side.

The joystick (`KeyCode.CURSOR_JOYSTICK`, `CursorJoystick`) types nothing. Dragging it moves
the cursor one character per swipe unit sideways (the space-bar rate) and one line per
three units vertically. A tap with no drag goes to the start of the line on its left half
and the end of the line on its right half.

## Row families

- `characters/`: main character rows.
- `charactersMod/`: character modifier and utility rows.
- `symbols/` and `symbols2/`: symbol modes and character hint sources.
- `symbolsMod/` and `symbols2Mod/`: symbol-mode modifier rows.
- `numericRow/`: optional number or developer rows inserted at the top.
- `numeric/`, `numericAdvanced/`, `phone/`, `phone2/`: specialized modes.

Directory names retain upstream mixed casing. Do not create a second spelling
without checking how `LayoutType` resolves paths.

## Merge behavior

Optional extension rows are added first. Main rows are then merged with the
modifier layout:

- Every main row except the last is copied as an alpha row.
- Modifier row zero is walked key by key.
- A `TextKeyData` entry with code `0` splices in the last main alpha row.
- Other keys in modifier row zero remain non-alpha keys.
- Modifier rows after row zero are appended as extra non-alpha rows.

This placeholder behavior is structural. Removing the placeholder can replace
the last alpha row rather than decorating it.

When modifier rows are hidden, extra modifier rows are skipped unless the row
contains `SPACE` or `CJK_SPACE`. The merge result records the count of modifier
rows that remain visible because geometry uses that count.

## Number and developer rows

For character mode, enabled number and developer rows are loaded as extension
layouts before the main layout. They are not part of the character JSON itself.
The symbols page does not add the number row: its own first row is the digits.

The number row is retired on both profiles (2026-12-19). Its Σ toggle key (-305) is gone
from the `qwerty_wide` modifiers (a `|` key with `\` and `&` popups holds its slot so the
arrow cluster stays centred), the settings switch is gone, `TOGGLE_NUMBER_ROW` does nothing,
and `FlorisPreferenceModel.migrate` resets a stored `keyboard__<profile>__number_row`. The
five-row shape's terminal row is separate and still shows, since it carries Esc and Ctrl.

## Hints

After row assembly, the symbols keyboard is computed and aligned with character
rows:

- Numeric hints may come from the first symbol row.
- Symbol hints are aligned from the bottom using the difference in row counts.
- Shift hints (`HintRowPairing.Pairing.shiftHint`): when bottom alignment leaves the
  symbol layer's digit row off the top letters (Coding), those digits become each top
  letter's `computedShiftHint`. While Shift is pressed or caps-locked (not auto-capitalised),
  `TextKey` uses it in place of the symbol hint, so the plate shows the digit and a long
  press types it.
- `addRowHints()` only assigns hints to keys marked `isHintable` (spliced
  modifier keys keep `isHintable = false` so symbol hints never pollute mod rows).
- Popup mappings and inline popup declarations are merged later when each
  `TextKey` is evaluated.

The active QWERTY Wide modifier layout declares the period key's inline popup
set as single quote, double quote, exclamation mark, and question mark. Its
modifier row replaces the last row of the main QWERTY Wide layout, so editing
the period popup in the main character file does not change this active key.

## Layout Builder packs

Layout Builder packs are read as versioned `LayoutPackDocument`s by
`ime/keyboard/pack/LayoutPackCodec.kt`, validated, resolved into semantic rows,
then enter `LayoutManager.computeKeyboardFromLayoutPack()`.

Important differences from bundled JSON:

- Currently supported only for character mode.
- Rows marked `enabled = false` are skipped.
- Schema version 2 requires stable pack and row IDs plus an explicit semantic
  role for every row. Historical row IDs are interpreted only by the schema-1
  compatibility mapping.
- Keys and spacers are separate element kinds with finite positive fractional
  `widthUnits`; spacers occupy geometry but do not receive touch handling.
- Internal key labels, aliases, single Unicode code points, and numeric key
  codes can be resolved.
- `visibleWhen` is a closed vocabulary evaluated against the active profile's
  modifier-, number-, and developer-row preferences. The schema-1
  `showIfSetting` field was inert and is dropped during migration so an existing
  row does not become newly conditional.
- Unknown schema-2 fields and unsupported newer schema versions are refused
  rather than ignored. Missing, corrupt, invalid, newer, or deleted selected
  packs fall back to bundled composition.
- The selected pack ID is persisted separately from subtype and profile. Startup
  restores it from `files/layouts/user/packs/<packId>.json`; the historical
  fixed user file is preserved during idempotent compatibility import.
- Optional row policy overrides are serialized and validated; layered per-item
  structural/touch/visual customization (Stage 07) applies through
  `KeyCustomizationDocument` and `TextKeyboardGeometryBridge`.

## Debug order

1. Confirm the active subtype.
2. Confirm the registered component and modifier.
3. Resolve the exact main, modifier, and extension files.
4. Inspect placeholder placement and row classification.
5. Determine whether a Layout Builder pack overrides the bundled character
   layout.
6. Check evaluated key data and visibility.
7. Only then debug geometry, rendering, or touch dispatch.
