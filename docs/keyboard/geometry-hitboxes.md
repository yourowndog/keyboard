# Keyboard Geometry and Hitboxes

> Status: Canonical  
> Last verified: 2026-12-03  
> Verified against: `ime/keyboard/geometry/` (`KeyboardGeometryPolicy.kt`,
> `KeyboardGeometrySolver.kt`, `KeyBoundsDerivation.kt`,
> `TextKeyboardGeometryBridge.kt`; test-side `ProfileGeometryConstraints.kt`),
> `FlorisImeSizing.kt`, `TextKeyboardLayout.kt`, `FlorisImeService.kt`, `KeyCustomization.kt`

There is one authority for key geometry and no second arithmetic anywhere. If a
number here disagrees with the code, the code is right and this document is
stale.

## The pipeline

```text
TextKeyboard (arrangement + semantics)
  -> TextKeyboardGeometryBridge.describeRows()   what each row is, what each key declares
  -> KeyboardGeometryPolicy.buildInput()         the one place preferences become inputs
  -> KeyboardGeometrySolver.solve()              structural rectangles: integer, exact
  -> KeyBoundsDerivation                         touch bounds and visible bounds, separately
  -> Compose placement
```

Two consumers enter this pipeline, differing in exactly one argument:

| Consumer | Frame policy | Question it asks |
| --- | --- | --- |
| `FlorisImeSizing.keyboardUiHeight()` | `FramePolicy.Intrinsic` | how tall must the window be? |
| `TextKeyboardLayout` | `FramePolicy.FitToHeight` | given that height, where does each key go? |

Because both build their input through `KeyboardGeometryPolicy` from the same
`GeometryPreferences` value, they cannot disagree about how tall a utility row is
or how many gaps exist. The two legacy authorities — `Keyboard.layout()` and
`KeyboardGeometryArithmetic` — were removed in Stage 03, along with the row
classification that guessed a row's kind from `isAlpha` flags and key code 32.
Rows now state their role (`SemanticRowRole`) and the solver believes them.

## Widths

The alpha region's ten-key row establishes the **alpha unit**: content width
divided by ten. Both nine-key alpha rows consume that same unit and are centred
within the ten-column width; they do not stretch. Shift and Delete are ordinary
one-unit alpha cells that keep their actions and presentation.

The primary action row is `Tab | , | Space | . | Enter`. Tab and Enter are `1.5`
alpha units, comma and period `1.0`. Space is `1.0` **with a grow weight**: it
absorbs whatever the row has left after the fixed items are placed. On a
ten-column grid that remainder is five units, but `5.0` is not written down
anywhere — it is an outcome, not an input, and it stays correct when the alpha
grid changes. The `1.5` values are semantic defaults for this row, not saved
per-key customizations: a 100% per-key override means 100% of the solved
baseline.

Coding utility rows are nine equal structural cells, each row filling the content
width independently. The utility grid is nine columns against alpha's ten, on
purpose: a separate grid, not a misaligned copy of the alpha one. The narrow
navigation keys, `0.8` Undo/Redo, wide Ctrl/Tmux and the Escape/Σ padding trick
are gone; every key action, label, popup and terminal behaviour is unchanged.

A key may instead declare `authoredWidthUnits`. That comes from a Layout Pack,
is used verbatim, and never grows — growth is a decision the pack author did not
make. Everything else goes through `KeyboardGeometryPolicy.canonicalWidthUnits`,
which is the only item-default authority; the old intrinsic table in
`TextKey.compute()` (`2.68`, `1.56`, `1.26`, `5.00`, …) no longer exists.

## Heights

`100%` means one normalized full row (`FlorisImeSizing.keyboardRowBaseHeight`).

| Role | Base | Role adjustment | Result |
| --- | --- | --- | --- |
| Alpha | `1.0` | 100% | one full row |
| Optional number row | `1.0` | 75% by inheritance | follows utility height until made independent |
| Primary action | `1.0` | 100% | one full row |
| Coding utility | `1.0` | 75% | three quarters of a row |
| Other extension | `1.0` | 75% | follows utility height |

The `75%` is a role adjustment applied to a `1.0` base, never a `0.75` base
multiplied by a preference into `56.25%`. Set the utility preference to 100% and
a utility row equals an alpha row exactly — there is a test for that.

Every key-level height factor is `1.0`, Space included. A key never compensates
for its row; the row's role owns the difference. The historical `1.1` spacebar
height factor, its special vertical centring, and the comment claiming it
compensated for `1.33` were evidence of a control that no longer exists.

Alpha, optional-number, primary-action (the space row), and coding-utility
heights have separate profile controls. The number row follows utility height
until its independent switch is enabled; the space row similarly follows alpha
height. These inheritance defaults preserve an upgrading user's tuned geometry.
After either switch is enabled, changing that row changes no other role. Both
frame sizing and inner layout consume the same role adjustment from the solver.

The number row has its own `NUMBER_ROW` semantic role. The developer row remains
`EXTENSION`, so resizing the digits never resizes that separate tool row. The
Keyboard settings landing page keeps common behavior controls visible, while
the detailed sliders are grouped on **Size, rows and spacing** by overall,
letter, number, space, utility, and positioning concerns.

### Bottom offset and IME insets

Portrait and landscape bottom offset are different from structural gaps, and
remain outside solved row geometry — the solver never sees the offset, so it
cannot leak into row heights. The offset is bottom padding inside the Snygg
`window` box in `FlorisImeService.ImeUi()`, so the window background covers it
and the measured input height includes it. `onComputeInsets()` uses that measured
height for the visible, content, and touchable IME region. It is not an
intentionally transparent or touch-through gap.

On API 30 and newer, changing the offset also resizes the separate RGBA surface
used behind Compose and inline-autofill content. See
[Transparency and the IME surface](../theming/hard-won-lessons.md#transparency-and-the-ime-surface)
before diagnosing a briefly see-through offset as geometry or theme alpha.

## Spacing and bounds

One preference pair, `keySpacingHorizontal` / `keySpacingVertical`, in dp:

- visible gap between adjacent keycaps: the preference (2dp by default)
- visible outer margin at the left and right of a full-width row: half of it (1dp)

`KeyBoundsDerivation.visibleBounds` insets each structural rectangle by **half**
the spacing on every side, so the two keycaps sharing a gap contribute half each
and the total is the preference, once. Applying the whole preference to both
sides is what turned a value of `2` into a 4dp gap. The per-region
`alphaSpacing*` / `modSpacing*` sliders were removed: they no longer controlled
anything.

The primary-action row is the deliberate exception: an opt-in horizontal and
vertical spacing pair supports a visually distinct space-row treatment. Until
enabled, it follows the global pair so existing custom spacing does not change
on upgrade. It also has a symmetric side inset that narrows the row's structural
band, not merely its painted keycaps. The fixed action keys keep the shared alpha
unit while Space absorbs the remainder inside that narrower band. A zero inset
is exactly the historical full-width solution.

The three layers are derived, never guessed:

- **structural** (`SolvedItem.bounds`) — integer rectangles partitioning the row
  conservatively. Adjacent items share an edge and never overlap; rounding is
  edge-based and centralized, so row widths conserve exactly.
- **touch** (`KeyBoundsDerivation.touchBounds`) — the whole structural
  allocation, so no dead strips exist between keys, plus the bottom-edge
  extension on the last row (`BOTTOM_EDGE_TOUCH_EXTENSION_ROWS`) that keeps the
  bottom row hitable at the screen edge.
- **visible** (`KeyBoundsDerivation.visibleBounds`) — the structural allocation
  inset as above. Always inside the touch bounds.

A visually narrow key still retains a forgiving touch target; that separation is
intentional and is now a property of the derivation rather than an ad-hoc
expansion applied to alpha keys only.

Structural semantic boundary gaps (`RoleBlockGaps`) are a separate concept from
keycap spacing. Coding utility has above/within/below controls; the primary-action
row has independent above/below controls. Because gaps belong to semantic role
blocks, hiding utility rows leaves no orphaned utility gap and Numeric, Phone and
Symbols receive none at all. This replaced the positional "row N-2 / N-1"
mutation, which shifted whichever rows happened to sit at those indices.

## Per-key customization (Stage 07 layered model)

`keyboard__key_customizations` stores a versioned `KeyCustomizationDocument`
(schema v2, losslessly migrating legacy v1 `{keyCode: KeyCustomization}` JSON)
with three orthogonal layers resolved through `TextKeyboardGeometryBridge` and
`KeyboardGeometrySolver` (with zero post-solve mutation in `TextKeyboardLayout`):

1. **Structural (`StructuralCustomization`)**: `widthMultiplier`, `growWeightDelta`,
   `heightMultiplier` resolved **pre-solve** via `GeometryOverrides` so resizing
   a key cleanly reflows neighboring keys without overlap or row overflow.
2. **Touch (`TouchCustomization`)**: horizontal/vertical touch margins applied
   to `touchBounds` inside `TextKeyboardGeometryBridge.applyTo(...)`, clamped to
   preserve minimum usable hit targets. `TextKeyboardLayoutController` uses
   `touchBounds` (never `visibleBounds`) for drag/retarget thresholds.
3. **Visual (`VisualCustomization`)**: padding and visual scale factors applied
   exclusively to `visibleBounds`, clamped strictly (`>= 1f`) so visual changes
   never invert rectangles or alter touch hit-testing.

Entries target scopes cleanly via `CustomizationTarget` (`profileId`, `layoutId`,
`rowId`, `itemInstanceId`, or legacy `keyCode` fallback), disambiguating keys
that share a `KeyCode`.

"Restore per-key defaults" on the key customization screen writes
`KeyCustomizationManager.NO_CUSTOMIZATIONS` (`{}`) to that one preference and
touches nothing else — not row heights, spacing, boundary gaps, utility-row
visibility, layout, subtype, theme, bottom offset, language, or key actions.

## Profile geometry constraints (Stage 08) & legacy cleanup (Stage 09)

- `ProfileGeometryConstraints` (a test-side oracle in `app/src/test`, not shipped
  in the APK: nothing at runtime needs it) evaluates real `SolvedGeometry` outputs against
  responsive budgets across `GeometryBreakpoint`s (`NARROW_COMPACT`,
  `STANDARD_PHONE`, `LANDSCAPE_MEDIUM`, `WIDE_FOLDABLE`) — verifying alpha width
  floors, Shift/Delete symmetry, spacebar share, and containment without defining
  a second hardcoded layout authority.
- Legacy `bottomModRowCount` was removed in Stage 09, and `TextKey.isAlpha` was
  renamed to `TextKey.isHintable` while preserving `isHintable = false` on
  spliced modifier keys.

## Popups

Popup size and anchoring derive from
`TextKeyboardGeometryBridge.referenceCell` — a real solved alpha cell run
through the same visible-bounds derivation as everything else — so popups move
with the solved geometry instead of drifting from an independently guessed
rectangle.

`PopupGeometry` turns that cell into the popup shapes. The preview is a
horizontal pill 1.7 cells wide and 0.62 cells tall (about a cap without its
hint plate), centred 3dp above the pressed key and shifted inward at the layout
edges. The long-press strip replaces the pill in place, with alternates 1.1 key
widths wide. Nothing starts higher than the smartbar's top edge: the IME window
clips anything drawn above it, which is what cut the old 2.5-key-tall preview in
half on the top letter row. A popup that would cross that line slides down over
its key instead.

## Robustness

`GeometryPreferences.sanitized()` clamps at the preference boundary: percentages
to 10–300, spacing to 0–64dp, gaps to 0–256dp, row base height to a finite
positive value. Non-finite values fall back to the shipped default.

If a solve is still unsatisfiable, `TextKeyboardGeometryBridge.solve` retries
once at the canonical baseline and returns `Result.Fallback` with diagnostics. If
even that fails it returns `Result.Unavailable` and **nothing is written** — keys
keep the coherent bounds they last had. No path produces partially rendered
geometry.

## Safe debugging method

1. Read the diagnostics. Both consumers log every `Result.diagnostics` entry
   under `LogTopic.TEXT_KEYBOARD_VIEW`.
2. Identify the row's `SemanticRowRole` and whether the key declares
   `authoredWidthUnits`. Those two facts determine its width entirely.
3. Reproduce on the JVM. `TextKeyboardGeometryBridge` is pure — no Compose, no
   `Context`, no logging — so any question about placement can be asked in a unit
   test against `GeometryFixtures`. See `NormalizedGeometryTest`.

   One purity rule is load-bearing: the bridge reads *no Compose snapshot state*.
   Key visibility is consumed through the plain, non-Compose
   `Key.isVisibleProjection` mirror rather than the Compose `isVisible` snapshot
   state. Recomposition (`KeyboardManager.updateActiveEvaluators`) writes key
   visibility on a background coroutine; reading the Compose state from a layout
   pass can then throw `IllegalStateException: Reading a state that was created
   after the snapshot was taken or in a snapshot that has not yet been applied`
   (crash observed on `SM-S938U`, 2026-10-03). Writers keep the pair in lockstep
   via `Key.applyVisibility`; covered by `KeyVisibilityProjectionTest`.
4. Compare touch and visible bounds using the developer overlay.
5. Change the policy, not the pixels. If a key is the wrong size, the answer is
   in `KeyboardGeometryPolicy` or in the row's declared role — not a local
   adjustment where it looked wrong. Local adjustments are how the compensation
   layers this pipeline replaced came to exist.
6. Test edge and neighbour touches on device before accepting the change.
