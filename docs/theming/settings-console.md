# Settings console

The settings app is laid out by job and drawn as an LCARS console, so it reads
as part of the same device as the keyboard. The plan and the critique that
led to it are in the
[settings overhaul doc](https://claude.ai/artifact/X87AfgoGzXhrkD3YenAuH1).

## The map

Home shows nine panels, each named for a job. Route objects and deep-link paths
kept their FlorisBoard names, so old links still land on the right panel:

| Panel | Route (deep link) | Holds |
| --- | --- | --- |
| Look | `Settings.Theme` (`settings/theme`) | Code board look, day/night theme, backdrop, key skin, motion, label size, pop-up, background strength; links to the theme picker, which links to the theme files |
| Layout | `Settings.Keyboard` (`settings/keyboard`) | Text/Code switch, board shape, symbols on keys, space bar label; links to size and spacing, single keys, languages |
| Smart bar | `Settings.Smartbar` (`settings/smartbar`) | bar on/off, phrase row, suggestion columns, bar layout |
| Typing | `Settings.Typing` (`settings/typing`) | suggestions, autocorrect, incognito, capitals and punctuation, spell check; links to the personal dictionary |
| Swipes & holds | `Settings.Gestures` (`settings/gestures`) | hold time, space bar and Delete gestures, glide typing |
| Sound & touch | `Settings.InputFeedback` (`settings/keyboard/input-feedback`) | key sounds, vibration |
| Clipboard | `Settings.Clipboard` (`settings/clipboard`) | history, offering what was just copied |
| Emoji | `Settings.Media` (`settings/media`) | skin tone, suggestions, recent and pinned |
| System | `Settings.Other` (`settings/other`) | backup, physical keyboard, diagnostics, developer tools, version and licences |

Rules for adding or moving a setting:

- **One place.** Every control appears on exactly one screen; `SettingsMapTest`
  fails when it is added to a second one. Move a setting rather than copy it.
- **Only what works.** A control with no runtime effect does not get a row, and
  one that does not apply right now is hidden with `visibleIf`, not greyed out.
  The utility key, shared-actions auto-expand and label-language preferences
  still exist because runtime code reads them, but have no row for that reason.
- **More.** Controls that are set once or never go in `MoreSettings { }` at the
  end of the page they belong to, not on a page of their own.
- **Search finds everything.** Home searches `SettingsSearchIndex`, and
  `SettingsMapTest` fails when a page has a control the index does not name.
  `more(...)` entries open the page with More unfolded; a control that only
  shows once another is set goes in that one's `covers`, so searching for it
  finds the control that brings it up.

Autocorrect (`correction__auto_correct`) is one switch shared by Typing and the
Autocorrect tile in MENU. Off, `NlpManager` never auto-commits and marks no
suggestion as the one space would take; the words are still offered.

## The console look

`app/console/Lcars.kt` owns the palette (Sam's LCARS launcher palette, from
the style bible sampled off its screenshots: black field, three slates, coral
for headings, alerts and the current selection, cyan for on and active; no
amber or lilac), the type (Chakra Petch for names,
Oxanium for values, loaded from the theme assets) and the frame:

- `FlorisAppTheme` always applies the LCARS colour scheme; there is no settings
  theme, accent or language preference.
- `FlorisScreen` draws `ConsoleHeader` (elbow, bar, title, end cap) and
  `ConsoleRail` instead of a Material top app bar. A screen picks its colour
  with `panel = ConsolePanel.X`; sub-screens use their panel's colour. A
  custom `navigationIcon` is drawn inside the elbow; otherwise the elbow is the
  back button.
- Home uses `ConsoleStatus` for the input-method state, the search field and
  `ConsoleTile` blocks for the panels.

## Live keyboard

Screens that change what the keyboard looks or feels like set
`dockKeyboard = true`: Look, Swipes & holds, Sound & touch,
Layout, size and spacing, and single keys. On entry the preview field takes focus, so the real
keyboard opens under the controls and every change shows on it at once. This
is the fallback from the plan; rendering the keyboard inside the settings
activity without the IME was not attempted.

## MENU on the keyboard

MENU on the command strip brings the quick menu into the bar (`QuickMenu`): clipboard,
layouts, hotspot, Developer options and voice provider. The same key then reads MORE
(on the hull board MORE is a key of its own) and opens `QuickActionsOverflowPanel`,
which holds only what is not on the bar, in three fixed bands of quick-action tiles (`MenuConsoleBands`):

- EDIT: select all, copy, cut, paste, undo, redo
- CONSOLE: one-handed, autocorrect, incognito, language, Escape, hide keyboard
- SYSTEM: voice inbox, settings

MENU draws as pressed while the panel is open. Tiles are ordinary quick
actions themed by the `smartbar-action-tile` rules; band titles use the
`smartbar-actions-overflow-customize-button` text style. A quick action with
no display name falls back to its key label instead of "!! invalid !!".

## Not done yet

Galleries for theme, font and sound pack (key skins already have one, see
[key skins](key-skins.md)) (sound needs SoundPool
playback, see [LCARS assets](lcars-assets.md)), inline sliders instead of
slider dialogs, changed-from-default markers, and per-band customisation of
MENU.
