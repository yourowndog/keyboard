# Emoji screen and emoji predictions

> Status: Canonical  
> Last verified: 2026-12-19

## Data

All emoji text comes from the CLDR annotation files FlorisBoard ships in
`app/src/main/assets/ime/media/emoji/` (`<lang>.txt`: emoji; name; keywords,
skin-tone variants on tab-indented lines). `root.txt` has no names, so the
palette grid uses it for layout and `LoadedEmojiIndex` loads the subtype's
language file (English when that language has none) for words.

`EmojiIndex` (pure, unit tested in `EmojiIndexTest`) does both lookups:

- `search(query)`: every query word must start a word of the emoji's name or a
  keyword. Exact name > name prefix > keyword. Used by emoji search.
- `predict(word)`: whole words only. A small `ChatWords` table goes first for
  chat words CLDR ranks badly or lacks (lol, love, car, ok). Then an emoji
  whose name is the word, then keyword hits, then name words. Plurals fall
  back to the singular. Words under 3 letters and `StopWords` predict nothing
  unless they are in `ChatWords`.

## Emoji screen (`EmojiPaletteView`)

One continuous vertical scroll, top to bottom:

1. Search bar (tap opens search, see below).
2. Suggested: emoji for the last five words before the cursor.
3. Pinned and Recent (emoji history; hidden while the phone is locked).
4. Every category with a header.

The bottom row is ABC, one jump icon per section, Delete. The section in view
lights (`media-emoji-tab:focus`); tapping an icon cuts straight to it.

## Emoji search

Tapping the search bar sets `EmojiSearchState` and returns to the letter board.
While it is on:

- The smart bar shows `EmojiSearchBar`: back arrow, the query, live results
  (pinned and recent when the query is empty). It shows even with the smart bar
  switched off.
- `KeyboardManager.handleEmojiSearchKey` sends letters, digits, space and Delete
  to the query instead of the app. Enter, the back arrow and the emoji key
  return to the emoji screen.
- Touches are not recorded to the harvest (they produce no app text).
- Search ends when the keyboard hides or another field starts input.

## Smart bar predictions

`NlpManager.emojiPrediction` offers one `EmojiPredictionCandidate` for the word
being typed, or the word just finished when the cursor is right after it and
one space. `EmojiPredictionPolicy` puts it in the third strip slot (after any
field-recall entries), so it never takes the typed word's or the top
correction's place and is never auto-committed. Tapping it keeps the word as
typed and adds the emoji after a space (`EditorInstance.commitEmojiPrediction`).

Off when: Settings → Media → "Emoji for typed words" (`emoji__prediction_enabled`)
or emoji suggestions are off, in terminals and other raw-input editors, in
literal fields (email, URL, password), during a selection, and while a
`:query` emoji suggestion is showing. The harvest's suggestion logs only see
word candidates.
