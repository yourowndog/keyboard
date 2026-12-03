# OmniBoard Fleet Reconciliation Record (December 2026)

> Status: Canonical reconciliation ledger  
> Baseline anchor: `0bdbc9e8726a71d8eb54fe9d29b3402834b5abea` (PR #99, `main`)  
> Evidence basis: `OMNI-MAP-01`..`05` reconnaissance reports (2026-12-03), Git ancestry/patch-id/diff audits across `hannibal`, `sisyphus`, and read-only `sleeper`, and live Sisyphus verification.

This document records the disposition of historical OmniBoard branches, retired worktree bundles, uncommitted fleet leads, and architectural debt evaluated during the December 2026 architectural maturation.

Private typing/harvest payloads and internal cluster-private documents are excluded by policy; custody of retired archives remains on their respective hosts.

---

## Disposition summary

| Area / Source | Ref / Commit SHA | Disposition | Action & Technical Rationale |
|---|---|---|---|
| **KeyGeo Stage 07** (Responsive customization) | `6e20730d9` / `a46c3e1fa` (`sleeper` `wt/t_8fcd24fe`, `wt/t_f42a98bc`) | **ADAPTED** | Upgraded `KeyCustomization.kt` to schema v2 layered customization (`Structural`, `Touch`, `Visual`, `CustomizationTarget`) with lossless v1 migration; fixed historical pre-solve unit overflow via `effectiveTotalWidthUnits` in `KeyboardGeometrySolver.kt`; added strict clamping in `TextKeyboardGeometryBridge.applyTo(...)` so visual insets never invert rects or alter `touchBounds`; removed post-solve `visibleBounds` mutation loop from `TextKeyboardLayout.kt`; switched `onTouchMoveInternal` boundary check from `visibleBounds` to `touchBounds`. |
| **KeyGeo Stage 08** (Text profile constraints) | `3650a0045`, `b8aa82656`, `7c8035e4c` (`sleeper` `wt/t_f0f4098b`) | **ADAPTED** | `ProfileLayouts`, `qwerty_text`, `western_text`, and `TOGGLE_KEYBOARD_PROFILE` (`-308`) were already `PRESENT`. Adapted responsive constraints into pure `ProfileGeometryConstraints.kt` evaluated directly over real `SolvedGeometry` across breakpoints (`NARROW_COMPACT`, `STANDARD_PHONE`, `LANDSCAPE_MEDIUM`, `WIDE_FOLDABLE`) without introducing a second hardcoded layout authority. |
| **KeyGeo Stage 09** (Legacy cleanup) | `2ad7738c8`, `6a816713f` (`sleeper` `wt/t_8fcd24fe`) | **RECOVERED / FIXED** | Removed deprecated `bottomModRowCount` from `TextKeyboard`, `Keyboard`, `LayoutManager`, and test fixtures. Renamed `TextKey.isAlpha` -> `TextKey.isHintable`. **Fixed historical regression**: preserved `isHintable = false` on spliced modifier keys and kept `if (!key.isHintable) continue` in `LayoutManager.addRowHints()` so mod-row keys never receive polluted symbol hints (`ModifierKeyHintTest`). |
| **KeyGeo Stages 03–06** | `597562b4d`, `cf2b25c9`, `e22ecfce4`, `29fa4414d`, `26ee9f1e1` | **PRESENT** | Already landed in `0bdbc9e8`; verified intact. |
| **LCARS C1 analytic chassis math** | `7f6332f67` (PR #99), `d2da35d95`, `67fb857c7`, `d6abe5718` | **PRESENT / SUPERSEDED** | Superseding C1 geometry math (`LcarsChassisGeometry`) and tests landed in PR #99; earlier C1 branches (`67fb857c7`, `d6abe5718`) superseded and not replayed. |
| **LCARS chassis runtime wiring** | `2cca09067` (`sleeper` `archive/lcars-chassis-uncommitted-20261111`) | **ADAPTED (capability-gated)** | Registered `SmartbarChassisRailPrimary` (`smartbar-chassis-rail-primary`) and `SmartbarChassisRailSecondary` (`smartbar-chassis-rail-secondary`) in `FlorisImeUi.kt` + `strings.xml`. Fixed `snapChannelsToPixels` no-op bug in `LcarsChassisRenderer.kt`, added `LcarsChassisPathCache` (zero per-frame `Path` allocations), and wired `TextInputLayout.kt` strictly behind `rememberLcarsChassisCapability()` so non-chassis themes (including `lcars_jefferies*`) and `KeyboardBackdrop` stay 100% untouched. Rejected historical theme-ID substring matching. |
| **LCARS transparent rails** | `85c4c7cd0` (`sleeper` `work/lcars-transparent-rails`) | **SUPERSEDED / PRESERVED** | Inspected against current `SnyggBox.kt`: current `backgroundOverride` parameter already renders before `.snyggPadding(style)` while leaving `snyggBackground`/`AsyncImage`/keyskins intact. No change needed to `SnyggBox.kt`. |
| **Voice visualizer & capture cadence** | `d2c6b485c` (`fix/voice-visualizer-smoothness`) & `1da444794` (`fix/voice-smartbar-regression-stable-base`) | **ADAPTED & RECOVERED** | Hardened `Recorder.kt` (`@Volatile isPaused`, `minBuffer * 8` ring buffer with 20ms read frames, `Thread.NORM_PRIORITY`, `RecordingIncompleteException` error propagation). Extracted `VoiceSessionCoordinator`, `VoiceSessionState`, and `VoiceTranscriptFormatter` out of `KeyboardManager.kt` with off-main-thread `stop()`, 16ms meter polling decoupled from duration watchdog, and editor generation fencing. Recovered 3-lane `MULTI_LANE` visualizer (45ms smooth, 180ms listening→processing collapse) inside `VoiceVisualizerRegistry` alongside `CLASSIC_WAVE` and `LCARS_BARS`, mounted continuously in `WhisperBar`. Added 1-tap provider picker in `WhisperBar` and `Voice Inbox` tile in `QuickActionsOverflowPanel`. |
| **Lossless voice & durable inbox** | `1f15ef1b8`, `be8881a8e`, `b7e821e0c`, `a0fcf4a3c` | **PRESENT / SUPERSEDED** | Ancestor lossless WAV & durable Room inbox already present in `0bdbc9e8`. |
| **Retired Sisyphus bundles** (`~/backups/clean-workshop-keyboard-20261130`) | `kb-autocorrect` (`68982b7a`), `kb-keyskins` (`769bef1c`), `kb-settings` (`7b3681f9`), `keyboard-special-keys` (`cefef330`), `kb-keylog` (`ac540f3d`) | **PRESENT** | First four are strict ancestors of `0bdbc9e8`; `kb-keylog` (`ac540f3d`) privacy & pipeline files (`privacy.py`, `build_dataset.py`, `HarvestPrivacy.kt`, `73209426`, `e5a56db1`) verified equivalent in `0bdbc9e8`. |
| **Remote Claude thread branches** | `vrn9r3` (`ac540f3d`), `90oxap` (`43f09b29`), `ge7uj5` (`e7c05817`) | **PRESENT** | Squash/PR-merged equivalents verified in `main` (`#83`, `#85`, `#88`, `#89`, `#90`, `#94`, `#96`, `#98`, `ProfileLayouts`/`western_wide` symbol layers). |
| **Native swipe guard & FUTO assets** | `d5b830d4a` / `05a33c531`, `7d09cd792` | **PRESENT** | Native guard and pretrained FUTO assets already present in `0bdbc9e8`. Hardened `GlideTypingManager` with `GlideGestureFence`, serialized decode thread, and `FieldPolicy.isLiteral` exclusion. |
| **Clipboard Room DB safety** | `ClipboardDatabase.kt` (`0bdbc9e8`) | **FIXED** | Removed `.fallbackToDestructiveMigration()` from `ClipboardHistoryDatabase` (v4) and `ClipboardFilesDatabase` (v2) to prevent silent history/media loss. |
| **Startup cache & JNI residue** | `FlorisApplication.kt` (`0bdbc9e8`) | **FIXED** | Removed `dummyAdd(3, 4)` `flogError` startup log and moved `cleanDisposableCache` to `Dispatchers.IO`, preserving `voice_recordings/` for fallback take recovery. |
| **Editor / NLP / Glide / Ctrl-lock / AI races** | `AbstractEditorInstance`, `EditorInstance`, `NlpManager`, `GlideTypingManager`, `KeyboardManager` | **FIXED** | Added `EditorSessionFence` (`sessionGeneration`), `SuggestionStateFence` (monotonic sequence + phrase sync + composing/session auto-commit fence), `GlideGestureFence`, commit-failure rollback + commit-success gating, `ModifierChordPolicy` (fixes Ctrl lock clearing after first chord), and typed `AgentActionContract` (`AgentActionRegistry` + `GemmaAgentActionAdapter` with explicit clipboard scope). |
| **NeuroSwipe weight promotion & personal decoder Phase 4** | `365d55f49`, `d5a0255e8`, `d593d954b`, `547cd047c` (PR #90) | **DEFERRED** | Training scripts and Phase 4 roadmap preserved in `research/` and `docs/autocorrect/roadmap.md`; no trained NeuroSwipe checkpoints promoted; deferred pending held-out accuracy/latency/memory validation. |
| **SmolLM candidate reranking** | `SmolLMClient.kt` | **DEFERRED** | Dormant loopback experiment; kept out of live ranking path. |
| **Host-local WIP & private records** | Sleeper `f09328716`/`433702352`; Titan dirty `tools/voice_corpus/*` & legacy layouts; Pyrrhus `archive/pyrrhus-*` (`8e5dea4b`, `c9d70884`, `5bea0835`) & stashes (`3a869dc9`, `5287a921`, `632d1b9a`) | **PRIVATE-ONLY / DEFERRED** | Sleeper `f09328716` holds internal-only cluster links gated from public repo. Titan/Pyrrhus custody remains preserved on source hosts for separate review; excluded from blind merge. |

---

## Architectural improvements added beyond historical recovery

1. **Pure, JVM-testable architectural seams**:
   - `VoiceSessionCoordinator` + injected ports (`VoiceRecorderPort`, `VoiceTranscriberPort`, `VoiceArchivePort`, `VoiceEditorDeliveryPort`, `VoiceSessionStorePort`)
   - `VoiceVisualizerRegistry` (`MULTI_LANE`, `CLASSIC_WAVE`, `LCARS_BARS`)
   - `EditorSessionFence`, `SuggestionStateFence`, `GlideGestureFence`
   - `ModifierChordPolicy`
   - `ProfileGeometryConstraints`
   - `AgentActionContract` (`AgentActionRegistry`, `AgentContextScope`, `GemmaAgentActionAdapter`)
2. **Paused Claude visual redesign boundary**:
   - Capability-gated chassis seam + registered `FlorisImeUi` elements + continuous `VoiceVisualizer` mount + unchanged `SmartbarCommandStrip` weights allow visual iteration purely via stylesheets, renderers, and visualizer styles without touching input/geometry contracts.

---

## Follow-up review (2026-12-03)

Review of the merged reconciliation against the product, with emulator A/B runs of
`0bdbc9e8` and `4a0d8265` on icarion's own settings.

| Finding | Resolution |
|---|---|
| Shift dial vs `ModifierChordPolicy`: the dial wrote `KeyboardState` directly and synthesized Ctrl key events; the policy owned Ctrl-key latch/lock separately. On the Text profile both builds behaved the same; on the Coding profile (icarion's active profile) holding Shift locked caps instead of turning the dial. | One lean policy (`onCtrlKey`, `onShiftHold`, `onDialSlide`, `afterKeyUp`) for both gestures, called through `KeyboardManager.onShiftDialHold`/`onShiftDialSlide`. The dial now works on every board; caps lock is a double tap of Shift. Unused policy surface (timestamp overload, `preserveLatch`, `consumedWhileHeld`, `isShiftLocked`) removed. Shift's release no longer spends a Ctrl latch. |
| Three Material `DropdownMenu`s for the transcription provider; the coordinator pinned the provider at capture start while the bar showed the live selection. | One inline provider chip in `WhisperBar` (no popup window: a focusable popup takes window focus from the editor, observed on the emulator as `mCurrentFocus=Pop-Up Window`). A take uses the provider selected when it stops. The third selector in the shared/extended smartbar layouts is gone; the voice bar is where the choice applies. |
| `ProfileGeometryConstraints` had only test callers. | Moved to `app/src/test`: it is a geometry oracle, not runtime code. |
| LCARS chassis seam not activated by packaged themes; layered customization exceeds the settings UI; `AgentActionContract` is broad for one key. | Left as is here. The chassis belongs to the visual redesign; the customization UI and agent seam wait for a product need. |
