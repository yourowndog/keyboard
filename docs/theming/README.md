# Snygg Theming

> Status: Canonical entry point  
> Last verified: 2026-12-03

Snygg styles the IME's rendered surfaces. It does not define keyboard rows,
dispatch key actions, or replace the geometry calculated by the keyboard
runtime.

Use these sources in order:

1. `lib/snygg/schemas/stylesheet.schema.json` for valid properties and values.
2. `lib/snygg/.../SnyggRule.kt` for selector grammar.
3. `app/.../ime/theme/FlorisImeUi.kt` for element and attribute names queried
   by the current IME.
4. Current packaged stylesheets for working examples.
5. [Hard-won lessons](hard-won-lessons.md) for operational and design knowledge.

Older `SNYGG/`, `SNYGG_REALITY/`, agent-workflow, and theme-skill documents were
evidence to mine, not independent authorities. They disagree on properties,
key codes, selector support, and UI coverage.

Read [engine and selectors](engine-selectors.md) before editing or generating a
stylesheet.

- [Theme authoring](theme-authoring.md)
- [Coverage checklist](coverage-checklist.md)
- [Hard-won lessons](hard-won-lessons.md)
- [LCARS Jefferies](lcars-jefferies.md): the current design target, and a
  verified account of what Snygg can and cannot express for it.
- [Key skins](key-skins.md): textures per key slot over a fixed layout that
  always draws its own labels.
- [Keyboard backdrops](backdrops.md): a user-chosen image or loop behind the
  key field, independent of the theme.
- [Settings console](settings-console.md): the seven-panel settings map, the
  LCARS console frame, the docked live keyboard and the MENU console bands.
- [LCARS assets](lcars-assets.md): how Sam's licensed LCARS material reaches
  personal builds through the gitignored `private-assets/` folder, and the plan
  per asset kind.
- [Design references](reference/README.md): source imagery and measurements.

## Packaging

All built-in themes live in the single `org.florisboard.themes` extension.
A second extension, `com.brokentooth.lcars`, used to carry diverged copies of
the LCARS stylesheets; it was removed and its two unique themes
(`neon_synthwave`, `vaporwave`) moved into the canonical extension under the
same component ids. `extCoreTheme()` hard-codes `org.florisboard.themes`, so
that is the extension a built-in theme belongs in.

Validate any stylesheet edit with `tools/theme/validate_stylesheets.py`; it
catches dead elements, schema-invalid values, and unknown key codes.

## Paint layering & capability-gated LCARS chassis

Rendering follows a strict 7-layer paint order (`window` → `keyboard-chassis` /
capability-gated `LcarsChassisRenderer` → `KeyboardBackdrop` →
`IncognitoModeIndicator` → `key` / `KeySkin` → `key-plate` / `key-ornament` →
popups / `GlideTrail` / `Smartbar`), decoupled from geometry and `touchBounds`.

`TextInputLayout` enables analytic vector chassis rendering (`drawLcarsChassis`
with `LcarsChassisPathCache` and pixel-snapped channel spacing) **only** when
the active stylesheet explicitly declares a non-transparent `smartbar-chassis-rail-primary`
background (never via theme-ID substrings). All classic themes and
`lcars_jefferies*` stylesheets continue painting untouched through `SnyggBox`
and `KeyboardBackdrop`, preserving a clean seam for Claude's visual redesign.
