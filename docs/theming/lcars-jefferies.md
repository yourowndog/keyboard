# LCARS Jefferies

> Status: Canonical for what is implemented; the later phases are plans
> Last verified: 2026-11-10
> Verified against: `FlorisImeUi.kt`, `KeyCode.kt`, `SnyggBox.kt`,
> `FlorisAssetResolver.kt`, `ThemeManager.kt`, `ZipUtils.kt`,
> `TextKeyboardLayout.kt`, `QuickActionButton.kt`, the generated stylesheet
> schema, and the packaged theme assets
>
> **Nothing here has been device-validated.** The theme was authored and
> statically validated in an environment with no Android SDK. Appearance,
> legibility, and touch behavior are unconfirmed.

A theme targeting the design reference in
[`reference/`](reference/README.md). Measured palette and geometry live there;
this document covers how the design maps onto the codebase.

## Why the reference works

Three things do most of the work, and all three are reachable from a
stylesheet.

**Inverted value structure.** Most dark keyboards are dark caps on a dark
field, separated by a few percent of luminance. The reference is a true-black
field with light caps and near-black glyphs, so keys are defined by
figure/ground rather than by outlines. It can then afford to be almost
ornament-free and stay legible.

**A four-step value ladder** encodes function: `#9EA4BA` hint plates, `#6E748C`
ordinary keys, `#52586E` chrome (menu, delete), `#303749` recessed (voice,
shift housing). Glyphs are near-black on every tier except the darkest, where
they flip to `#9EA4BA`.

**Rationed accent.** Coral and cyan together are under 0.5% of the reference,
and only at mode boundaries: delete, voice, language, shift.

## What the theme engine can and cannot express

Verified against the implementation, not inferred.

### Reachable from a stylesheet

Palette, the value ladder, per-key accents, corner radii, the stadium shift and
Enter's asymmetric corner, outlined buttons, popup styling, and bundled custom
typefaces.

**Gutters** are reachable through `key`'s Snygg `margin`. `snyggMargin` applies
to the key's box, but `touchBounds` are computed separately in the keyboard
geometry pipeline, so theme margin shrinks the *visible* cap and leaves the
hitbox where it was. That separation is deliberate, and it is what makes the
reference's wide gutters safe to copy.

**Custom fonts** work for a built-in asset theme. `ThemeManager` loads an
extension through `ZipUtils.unzip`, which for an asset-backed extension calls
`context.assets.copyRecursively` into a real cache directory, and
`FlorisAssetResolver` resolves `flex:/` against that directory.

### Not reachable, and why

- `width`, `height`, `opacity` are not properties. Gradients have no safe value
  path. There is no animation.
- `background-image` on `window` is honored only below API 30
  (`FlorisImeService.kt`, `supportsBackgroundImage = !ATLEAST_API30_R`).
  Keys, hint plates and `keyboard-chassis` do honor it on every API level;
  textured keycaps are a key skin (see [key skins](key-skins.md)).
- There is no themable surface between `window` and `key`. `FlorisImeUi.Root`
  is declared but never queried, and only `window` paints. The reference's
  `#0C1014` bezel around a black field therefore needs a new registered
  element; the theme currently paints the field black and omits the bezel.
- Anything drawn *inside* a key that is not a glyph — the delete grille, the
  spacebar line art and dot run, the shift ring, the smartbar divider rules —
  has no Snygg expression at all.

### Value syntax that the schema rejects

Caught by `tools/theme/validate_stylesheets.py` while authoring:

- `rounded-corner` and `cut-corner` require exactly four values.
  `rounded-corner(5dp)` is invalid.
- `sp` sizes cannot begin with `0`: `0.5sp` is invalid, `1sp` is the minimum.
- `text-max-lines` is a string (`"1"`, `"none"`), not an integer.
- `padding` and `margin` values are space-separated, not comma-separated.
- The root object sets `additionalProperties: false` and allows only
  `$schema`, so no comment or provenance key can be added to a stylesheet.

## Current state

The default Coding board is now [the hull](../keyboard/hull-board.md), which paints its own keys and
smart bar. What follows describes the Text profile and the other board shapes.

The theme is generated from one authored base into five font variants — see
[`tools/theme/README.md`](../../tools/theme/README.md).

Registered as `lcars_jefferies` (Chakra Petch), `_oxanium`, `_saira`,
`_rajdhani` and `_antonio` in the `org.florisboard.themes` extension, so the
typeface can be judged on device by switching themes rather than by rebuilding.
Antonio (added 2026-12-03) is the condensed face closest to the headings of
Sam's LCARS launcher, which is the project's real visual reference.

**Device verdict, 2026-11-11:** Sam approved the first two, Chakra Petch
(`lcars_jefferies`) and Oxanium (`lcars_jefferies_oxanium`). Saira Condensed and
Rajdhani were not approved. The choice between the two approved faces is still
open, and Antonio is waiting on the same comparison.

### LCARS shape and paint (2026-12-03)

Sam's launcher, not the keyboard mockup, is the reference for look and motion,
and its palette is black, three slates, coral and cyan with no amber or lilac.
The rules the stylesheet now follows:

- **Flat paint.** No gradients, glows, shadows or bevels; popups have no
  elevation. A pressed key or plate swaps to `--plate-lit` (near white) and
  back: in LCARS, light is a colour change.
- **Three shapes.** Keys and plates are hard rectangles (`--radius` is
  `rectangle()`). The first and last key of every row get a pill end
  (`--pill-start`, `--pill-end`), so a row reads as one segmented LCARS bar.
  Enter keeps its one large elbow corner.
- **Labels, not buttons.** Hint plates are dark slate (`--recess`) with ink
  text set at their right end, so they read as labels on the panel and the
  letter caps stay the loudest thing on the board.

The pill ends come from the `edge` attribute (`start`, `end`, `both`, `none`),
computed per row in `TextKeyboardLayout.rowEdges` and available on `key` and
`key-plate`: `key[edge=`start`]` and so on. Snygg sorts rules by attribute count
and then attribute name, so an `edge` rule beats a one-attribute `code` rule of
the same selector; `key[code=10][edge=`end`]` keeps Enter's elbow.

**Long-press alternates** are a strip of separate square cells on a black
panel (`key-popup-box[popup=`strip`]`), each a full key cap tall with a 2dp gap,
and the selected cell is coral. They stay on one row while they fit across the
board (up to eight, `PopupGeometry.singleRowCount`); a second row stacked on the
number row and plates read as overlapping keys. The preview pill
(`popup=`preview``) is hidden while the strip shows.

**Panels** (emoji, clipboard) slide in from the left as one block with a coral
leading edge (`LcarsMotion`). The slide waits for the panel's first two frames:
Compose times a transition from the frame it starts in, and the emoji panel's
slow first frame used to swallow the whole slide.

**The space bar is a status readout** (`spaceStatus` in `KeyOrnaments.kt`): a
latched CTRL / ALT on a flat cyan block, CAPS on coral, otherwise the field kind
when it matters (EMAIL, URL, SECURE, NUMBER), otherwise the app for the ones Sam
uses most (TERMUX, SLACK, SAMSARA, MESSENGER, SMS, GMAIL, WEB, CLAUDE, CHATGPT).

### Stacked hint plates

Letter keys in the character layout draw as a two-plate stack when the theme
gives the `key-plate` element a background: a plate showing the key's hint
(`TextKey.hintedLabel`, the symbol its long press types) above the cap. The
split is 39% plate to 61% cap of the key's existing visible bounds, from the
reference's 42px plate over a 66px cap; the gap is the two elements' margins.

This is render-only. Rows are not resized and touch bounds are unchanged, so a
tap anywhere on the plate or cap types the letter and a long press types the
plate symbol, exactly as before. Themes without a `key-plate` background keep
the corner `key-hint`. Raise the keyboard's row height if the caps feel short.

The hint is computed whenever symbol or number hints are enabled. The hidden
`keyboard__key_hints_visible` pref (no settings switch, default off) only
controls the classic corner hint. It used to gate the computation itself, which
left every plate empty on a default install.
Code: `TextKeyButton` and `isPlateCandidate` in `TextKeyboardLayout.kt`.

### Key proportions (Text profile)

The theme can only paint inside the bounds the geometry gives it, so the
reference's proportions come from the Text profile's geometry defaults in
`AppPrefs.Profile`: height 100%, alpha rows 135%, key spacing 16.5dp vertical
and 5dp horizontal. Coding keeps the stock defaults, and any value set in
Keyboard geometry settings wins. Measured with `tools/visual/measure.py` as
shares of the column pitch (reference / Text profile on the 1440px emulator):

| | reference | Text |
|---|---|---|
| keycap width, gap | 0.83, 0.17 | 0.83, 0.17 |
| plate / cap | 0.53 / 0.84 | 0.52 / 0.85 |
| row gap | 0.41 | 0.42 |
| row pitch | 1.86 | 1.86 |
| key height / width | 1.74 | 1.75 |

Before this the Text profile ran the stock 80% height, which made keys 1.12
times as tall as wide with a row gap a quarter of the reference's. Spacing is
visible gap only; touch bounds still meet, so a tap in a gap reaches a key.

### Ornament layer

`KeyOrnaments.kt` draws line art inside four keys' caps: the shift dial, the
delete grille, the spacebar dot run, and the Enter corner. A theme opts in
per key code by giving `key-ornament` a foreground. That foreground is the
accent, and `key-ornament`'s background is the structure colour, both
resolved through Snygg, so the art re-themes and no hex lives in Kotlin.

- **Shift housing:** a half stadium, `rounded-corner(50%,0%,0%,50%)`: round on
  the outer edge, straight on the inner edge facing Z, as in the reference.
- **Shift dial:** an empty ring when off, a half arc for one capital, and a
  full ring with a solid core for caps lock. It replaces the shift icon, so the
  Jefferies shift key does not turn solid when pressed or in caps lock; the
  dial carries the state instead. While Ctrl is latched a caret replaces the
  core (see [Ctrl reveal](#ctrl-reveal)).
- **Delete grille:** a coral rule over a recessed grille in the top band, in
  line with the letter plates. The cells light when pressed, and the glyph moves
  to the lower right.
- **Spacebar:** machinery line art with a run of eight cyan dots. It replaces
  the language label. During a precise delete swipe (swipe left from delete)
  the run becomes a deletion gauge: dots light in the delete key's ornament
  accent (coral) from the right end toward the left, one per character (or
  word) selected, and past eight the bar and slab light too. Each step keeps
  the existing moving-swipe tick; filling the run adds one firmer detent.
  `DeleteSwipeReadout` carries the level from the touch controller to the
  spacebar, and it resets when the delete pointer lifts or cancels.
  A forward delete from Shift (tap Shift and drag right) fills the same gauge
  from the left end instead, and for the length of the drag Shift wears the
  Delete key's pressed surface (coral flood). While the spacebar slides the
  cursor, one dot lights at full cyan and walks with the cursor, wrapping past
  either end (`DeleteSwipeReadout.cursorTravel`, `cursorTravelDot`).
- **Enter:** an inner line with one oversized rounded corner, as in the
  reference. The label moves to the upper right.

Ornaments never change bounds or touch behavior. Their motion is described
under Board motion below.

### Board motion

The mockup's motion, redone in the LCARS grammar: blocks switch between flat
colours in a sweep, and nothing fades, grows, flips or bounces. Code is
`ime/theme/lcars/BoardMotion.kt`. Every step uses the theme's own `:pressed`
colours, so the theme decides what "lit" looks like. Settings → Look → Keys →
**Board motion** turns all of it off, and so does Android's "Remove animations".

- **Opening sweep:** when the keyboard window opens, keys appear and flash lit
  in turn, row by row from the top left, finishing in about half a second.
  Touch works throughout; only the paint waits.
- **Text/Code changeover:** on the profile switch every hint plate goes blank,
  flashes lit and shows its new symbol, left to right, like a departure board
  (about a quarter of a second across a row).
- **Delete grille:** the sixteen cells fill one per auto-repeat while delete is
  held, in reading order, then drain one every 45 ms once the repeats stop. A
  plain press lights the first cell.
- **Typing rhythm:** the spacebar dot run lights from the left with typing
  speed (quick bursts climb faster) and loses half a dot every 260 ms once
  typing stops. A delete swipe or cursor slide takes the run over while it runs.

The mockup's caps-lock glow, plate flap rotation and breathing dots are left
out on purpose: they are glow, rotation and fades, which the grammar rules out.

### Board light

Sam asked on 2026-12-19 for the board to feel alive: a shimmer when it loads
and an occasional subtle pulse. Light is the one place the board uses soft
edges, and it is painted onto each key's own pixels only (the key is composited
offscreen and the light drawn `SrcAtop`), so gaps and the backdrop never light.
Code is `ime/theme/lcars/BoardLight.kt`; one frame clock drives every key and
it stops when no light is on the board.

- **Shimmer:** about 0.4 s after the window opens (once the opening sweep has
  revealed the keys) a soft white band (launcher ink-bright, 42% at its centre,
  128 dp wide) glints across the board from the left, slanted down to the
  right, in 0.9 s. Follows the **Board motion** switch.
- **Idle pulse:** when nothing has been typed for 6 s, a faint cyan ring
  (launcher cyan, at most 26%) spreads from the spacebar to the board's edges
  in 1.7 s and fades as it goes. The first comes about 9 s after opening, then
  every 18 to 32 s while idle; any keystroke pushes it back. Settings → Look →
  Keys → **Idle pulse**.

Both honour Android's "Remove animations".

### Colour grammar

Each accent colour means one job, and no other key uses it, so special keys can
be found by peripheral vision rather than by reading glyphs. Enter and Delete,
the pair that must never be confused, differ in brightness as well as hue.

| Colour | Job | Keys |
|---|---|---|
| slate (`--cap`) | type a character | letters, digits, `,` `.`, the space bar |
| coral (`--act`) | commit | Enter: the only coral filled key |
| coral (`--coral`) | remove | Delete (dark body, coral glyph and grille), the delete-swipe gauge |
| cyan (`--cyan`, `--cyan-lit`) | change the board | 123, ABC and the other view switches (`-201`..`-207`), TEXT/CODE |
| cyan (`--mod`, `--mod-lit`) | hold a state | the shift dial, CTRL, Ctrl's revealed plates |

Coral fills only Enter; Delete shows coral as a glyph on a dark body, so the
two differ in brightness. Cyan is the launcher's "on": a latched Ctrl is
`--mod`, a locked one the deeper teal `--mod-lit`.

### Ctrl reveal

While Ctrl is latched, the letter plates show what Ctrl plus that letter does
instead of the letter's symbol: A `ALL`, C `COPY`, X `CUT`, V `PASTE`, Z `UNDO`.
Other letters' plates go blank; their chords still send. The plates are styled
by `key-plate[ctrlstate=`active`]` and `[ctrlstate=`locked`]`. As the reveal
lands, each chord plate blinks lit for 70 ms in order from left to right (LCARS
panel chatter, about 120 ms across the board), then settles; nothing moves or
grows. The words are in
`CtrlReveal.kt`; the chord itself is the existing Ctrl path in
`KeyboardManager.sendCtrlChordIfNeeded`.

Holding Shift latches Ctrl on every board, Text and Coding alike, and the
shift key fills cyan with a caret in its dial. Double-tapping Shift locks caps.
Holding Shift again before typing drops the latch (or the Alt latch below). A
Coding board's CTRL key turns the same latch: tap to latch, double tap to lock,
tap again to release.

While still holding after the latch, slide to pick another modifier
(`ShiftDial`): right latches Alt instead (one shot, a right chevron in the dial,
the next letter goes out as Alt+letter), left sends Escape and drops Ctrl, and up
keeps Ctrl. The first slide decides; lifting ends it.

Both gestures go through `ModifierChordPolicy`, the one set of transitions for
the Ctrl latch, the Ctrl lock and the Alt latch
(`KeyboardManager.onShiftDialHold`, `onShiftDialSlide`, `handleCtrlDown`). The
next key that is not a modifier spends a latch; a lock survives every chord.

### Command strip smartbar

`SmartbarLayout.COMMAND_STRIP` ("Command strip" in Smartbar settings) is the
reference's fixed strip: `MENU | EMOJI | LANG ... VOICE`. It is a layout choice,
not a theme setting, so pick it in Settings, Smartbar, Layout.

- MENU opens the actions overflow (`TOGGLE_ACTIONS_OVERFLOW`), EMOJI the media
  panel, the third key (LANG in the reference) reads TEXT or CODE and switches
  between the Text and Coding profiles (`-308`, styled with the `-227` cyan
  rules; see `docs/keyboard/layout-pipeline.md`), VOICE starts voice input.
  Long-pressing the TEXT/CODE key switches language; long-pressing VOICE still
  opens voice history.
- CLIP (`-213`, clipboard history) sits after TEXT/CODE while the strip is idle
  and gives its room to suggestions while typing; holding EMOJI also opens the
  clipboard, so it stays one gesture away mid-sentence.
- While text is selected the middle shows the selection strip instead of
  suggestions: COPY, CUT, PASTE and ALL (`SelectionCommand` in
  `SmartbarCommandStrip.kt`), cyan like Ctrl's revealed plates and styled by
  `smartbar-action-key[code=-31,-32,-33,-35]`. A delete swipe's growing
  selection does not trigger it.
- While there are suggestions or inline autofill, they take TEXT/CODE's place
  and the free middle up to the cyan rule. MENU, EMOJI and VOICE stay where they
  are, so the emoji panel is reachable mid-sentence and a tap aimed at EMOJI
  never lands on a suggestion.
- Command widths are shares of the whole bar (MENU 14%, EMOJI and TEXT/CODE 15%,
  VOICE 14%); the free middle takes exactly what is left. Labels are single
  line, 14sp, tracked 1sp (`smartbar-action-key`).
- Check visual changes here with the emulator loop in `tools/visual/`
  (`round.sh`) before installing on the phone; each round is compared with the
  reference and the previous round and added to the trajectory.
- Voice mode shows the existing `WhisperBar` and `VoiceVisualizer` unchanged.
- The buttons are ordinary quick actions drawn wide with text labels
  (`QuickActionButton(square = false, label = ...)`), styled by
  `smartbar-action-key[code=...]`. The coral and cyan bars and the half-stadium
  cap are `smartbar-command-rule` and `smartbar-command-cap`, each keyed by the
  `code` of the command they sit beside.
- Code: `SmartbarCommandStrip.kt`.

## Remaining phases

Tracked in `ROADMAP.md`. In short: stacked hint plates (a new `key-plate`
element plus row-height budgeting), an ornament layer for the artwork Snygg
cannot express, the smartbar relayout, and motion. Board motion has landed
(see above).
