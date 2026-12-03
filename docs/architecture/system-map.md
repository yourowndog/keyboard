# OmniBoard System Map

> Status: Canonical  
> Last verified: 2026-12-03  
> Verified against: `settings.gradle.kts`, `FlorisApplication.kt`, `FlorisImeService.kt`,
> `TextInputLayout.kt`, `KeyboardManager.kt`, `ime/keyboard/geometry/`, `ime/editor/`,
> `ime/nlp/`, `ime/text/gestures/`, `ime/voice/`, `ime/clipboard/`, `ime/agent/`,
> `ime/theme/`, and `lib/snygg/`

OmniBoard is a personal Android input method derived from FlorisBoard. Package and
some class names retain the FlorisBoard name; the matured architecture, layouts,
geometry solver, themes, voice pipeline, and agent seams are OmniBoard.

## Gradle modules

| Module | Responsibility |
|---|---|
| `:app` | Android application, IME service, settings console, keyboard runtime, editor, NLP, voice, media, clipboard, extensions, and agent action seams |
| `:lib:android` | Android platform wrappers and helpers |
| `:lib:color` | Color models and generated schemes |
| `:lib:compose` | Shared Compose components and modifiers |
| `:lib:kotlin` | Platform-independent Kotlin utilities |
| `:lib:native` | JNI/native bridge and Rust build |
| `:lib:snygg` | Snygg stylesheet parser, schema, values, and themed UI primitives |

`benchmark/`, `tools/`, `training/`, and `research/` are outside the main Gradle app
build. See [Repository organization](../development/repository-organization.md).

## Runtime spine

```text
FlorisApplication
  -> initializes preferences/extensions, async disposable cache cleanup
     (preserving fallback `voice_recordings/`), and lazy singletons

FlorisImeService
  -> owns InputMethodService lifecycle and window/insets management
  -> wires editor attachment, voice lifecycle hooks, and theme surface

TextInputLayout (Compose IME root)
  -> 7-layer paint stack: window -> KeyboardChassis (or capability-gated
     LcarsChassisRenderer) -> KeyboardBackdrop -> Incognito indicator ->
     Key/KeySkin -> KeyPlate/KeyOrnaments -> Popups, GlideTrail, Smartbar

KeyboardManager
  -> coordinator for layout packs/evaluators, key dispatch, ModifierChordPolicy,
     and thin delegations to VoiceSessionCoordinator & AgentActionRegistry

EditorInstance / AbstractEditorInstance
  -> owns EditorSessionFence (monotonic sessionGeneration), InputConnection
     mutations, raw terminal buffers, composing state, and commit-failure rollback

NlpManager
  -> coordinates SuggestionStateFence (monotonic request ordering + phrase sync),
     LatinLanguageProvider, NeuralScorer, PhraseTable, BigramTable

GlideTypingManager
  -> coordinates GlideGestureFence, serialized decodeDispatcher, FieldPolicy
     literal guard, and FutoGlideTypingClassifier

VoiceSessionCoordinator
  -> owns VoiceSessionState machine (Idle/Capturing/Finalizing/Transcribing/Error),
     Recorder 20ms frame capture, WhisperClient watchdog, and durable Voice Inbox
```

## Subsystem map

| Concern | Primary implementation | Supporting data/UI |
|---|---|---|
| Layout composition & packs | `ime/keyboard/LayoutManager.kt`, `ime/keyboard/ProfileLayouts.kt`, `ime/keyboard/pack/` | Subtype JSON, Layout Builder v2 packs, `isHintable` guard |
| Single geometry authority | `ime/keyboard/geometry/` (`TextKeyboardGeometryBridge`, `KeyboardGeometryPolicy`, `KeyboardGeometrySolver`, `KeyBoundsDerivation`; `ProfileGeometryConstraints` is a test oracle) | `KeyCustomization.kt` (v2 layered structural/touch/visual), `FlorisImeSizing.kt` |
| Key programming & chords | `ime/keyboard/KeyboardManager.kt`, `ModifierChordPolicy.kt`, `CtrlReveal.kt`, `ShiftDial.kt` | `KeyCode.kt`, `TextKeyData.kt`, `InputEventDispatcher.kt` |
| Editor & session fencing | `ime/editor/AbstractEditorInstance.kt`, `EditorInstance.kt`, `FieldPolicy.kt` | `EditorSessionFence`, `commitTextIfSessionMatches` |
| Styling & LCARS chassis | `ime/theme/FlorisImeUi.kt`, `ime/theme/lcars/` (`LcarsChassisGeometry`, `LcarsChassisRenderer`, `LcarsChassisPathCache`), `lib/snygg/` | Packaged themes in `org.florisboard.themes`, `KeyboardBackdrop`, `KeySkinStore` |
| Smartbar & voice visuals | `ime/smartbar/Smartbar.kt`, `SmartbarCommandStrip.kt`, `QuickActionsOverflowPanel.kt`, `ime/voice/visualizer/` | `VoiceVisualizerRegistry` (`MULTI_LANE`, `CLASSIC_WAVE`, `LCARS_BARS`), MENU console |
| Voice capture & inbox | `audio/Recorder.kt`, `ime/voice/VoiceSessionCoordinator.kt`, `VoiceSessionState.kt`, `VoiceTranscriptFormatter.kt`, `VoiceManager.kt`, `VoiceDatabase.kt` | `net/WhisperClient.kt`, `VoiceTranscriptionInputLayout.kt`, `ArchiveQueue.kt` |
| Autocorrect & prediction | `ime/nlp/NlpManager.kt`, `SuggestionStateFence.kt`, `SymSpellManager.kt`, `SuggestionEngine.kt`, `shared/CandidateScorer.kt`, `NeuralScorer.kt` | Dictionaries, `PhraseTable`, `BigramTable`, `autocorrect_v1.int8.onnx` |
| Harvest & privacy | `ime/nlp/HarvestManager.kt`, `HarvestPrivacy.kt`, `HarvestV4State.kt`, `FieldPolicy.kt` | `tools/keylog_archive/` |
| Glide typing | `ime/text/gestures/GlideTypingManager.kt`, `GlideGestureFence.kt`, `FutoGlideTypingClassifier.kt` | `app/src/main/assets/futo/` (shelved experimentally; guarded against literal fields) |
| Clipboard | `ime/clipboard/` (`ClipboardManager.kt`, `ClipboardDatabase.kt`, `ClipboardInputLayout.kt`) | Room history v4 + files v2 (destructive migration fallback removed) |
| Agent / SOMA seam | `ime/agent/AgentActionContract.kt` (`AgentActionRegistry`, `AgentActionRequest`, `AgentContextScope`, `GemmaAgentActionAdapter`) | `ime/nlp/GemmaClient.kt`, `AI_GENERATE` dispatch |
| Settings console | `app/settings/` (`HomeScreen.kt`, `SettingsSearchIndex.kt`, `app/console/Lcars.kt`) | `SettingsMapTest.kt` (unique per-screen + intra-file ownership checks) |

## Architectural boundaries

### 1. Seven-layer paint & visual redesign boundary (Claude UI alignment)
Rendering is organized cleanly into composable layers with **zero geometry authority**:
1. **Host / Window**: `FlorisImeService.ImeUi` and Snygg `window` (bottom offset, opacity).
2. **Chassis**: `SnyggBox(KeyboardChassis)` in `TextInputLayout`, optionally delegating via `backgroundOverride` to `LcarsChassisRenderer.drawLcarsChassis` **only** when `smartbar-chassis-rail-primary` is explicitly declared by the active theme.
3. **Backdrop**: `KeyboardBackdrop` (built-in images, animated GIFs, non-destructive hue shift).
4. **Incognito underlay**: `IncognitoModeIndicator`.
5. **Keycap surface**: `TextKeyButton` `SnyggBox` + optional `KeySkin` foreground texture via `backgroundOverride`.
6. **Cap details**: stacked `KeyPlate` (`isHintable` + `CtrlReveal`) and static `KeyOrnaments`.
7. **Overlays & Smartbar**: `Smartbar`, `SmartbarCommandStrip`, `WhisperBar` (`VoiceVisualizer`), `PopupUi`, `GlideTrail`.

Themes without `smartbar-chassis-rail-primary` (including `lcars_jefferies*` and standard themes) incur zero analytic chassis overhead. Future visual redesign work operates purely through Snygg stylesheets, `FlorisImeUi` roles, `VoiceVisualizerRegistry`, and capability-gated `SmartbarChassisRailPrimary`/`Secondary` without altering geometry, `touchBounds`, or `SmartbarCommandStrip` weights.

### 2. OmniBoard ↔ SOMA / AI boundary
- **OmniBoard owns**: editor focus/selection/prefix state, `EditorSessionFence` generation tokens, explicit privacy context scoping (`AgentContextScope`: `NONE`, `SELECTION_ONLY`, `EXPLICIT_CLIPBOARD`), and session-fenced `commitText` delivery (`AgentEditorCommitPort`).
- **SOMA owns**: broader Android automation, cross-app workflows, and external service orchestration.
- **Seam**: `AgentActionContract` (`AgentActionId`, `AgentActionRequest`, `AgentActionResult`, `AgentActionHandler`, `AgentActionRegistry`). Any SOMA bridge registers an `AgentActionHandler` with explicit context scope; agent prose never routes through `commitGesture` and never attaches clipboard content implicitly.

## Active, experimental, and shelved distinctions

- **Voice dictation & inbox**: active, decoupled into `VoiceSessionCoordinator` with 20ms capture frames, off-main-thread WAV finalization, durable Room queue, and three pluggable visualizers (`MULTI_LANE`, `CLASSIC_WAVE`, `LCARS_BARS`).
- **ONNX autocorrect scorer**: active (`autocorrect_v1.int8.onnx`), shadow mode default on; live neural gating controlled by preference.
- **Glide typing**: code hardened with `GlideGestureFence`, serialized decode thread, and literal-field exclusion, but remains operationally shelved pending device-side aspect-ratio/vocabulary validation.
- **`GemmaClient`**: wrapped behind `GemmaAgentActionAdapter` and `AgentActionRegistry` on loopback `127.0.0.1:8081`; requires local server availability on device.
- **`SmolLMClient`**: dormant experiment (loopback `8080`, call commented out in `LatinLanguageProvider.kt`).
- **MediaPipe `.task` LLM bridge**: removed/historical only.
