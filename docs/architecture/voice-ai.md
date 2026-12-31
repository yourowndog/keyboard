# Voice and AI Integrations

> Status: Canonical  
> Last verified: 2026-12-03  
> Verified against: `FlorisImeService.kt`, `KeyboardManager.kt`, `VoiceSessionCoordinator.kt`,
> `VoiceSessionState.kt`, `VoiceTranscriptFormatter.kt`, `VoiceManager.kt`,
> `VoiceTranscriptionInputLayout.kt`, `Recorder.kt`, `VoiceDatabase.kt`,
> `VoiceWavRecovery.kt`, `WhisperClient.kt`, `Smartbar.kt`, `QuickActionsOverflowPanel.kt`,
> `ime/voice/visualizer/`, `AgentActionContract.kt`, `GemmaClient.kt`, `SmolLMClient.kt`

OmniBoard currently has three distinct AI-related mechanisms. They must not be
described as one architecture.

## Voice transcription

The voice key starts/stops recording through `KeyboardManager`, which delegates
to the application-scoped `VoiceSessionCoordinator` (`ime/voice/VoiceSessionCoordinator.kt`)
using explicit `VoiceSessionState` transitions (`Idle`, `Capturing(isPaused)`,
`Finalizing`, `Transcribing`, `Error`) and clean ports (`VoiceRecorderPort`,
`VoiceTranscriberPort`, `VoiceArchivePort`, `VoiceEditorDeliveryPort`,
`VoiceSessionStorePort`).

- **Capture cadence & audio integrity (`Recorder.kt`)**: keeps the `minBuffer * 8`
  `AudioRecord` hardware ring buffer to prevent dropouts while reading in 20 ms
  meter frames on `Thread.NORM_PRIORITY` with `@Volatile isPaused`. `stop()` halts
  `AudioRecord` before `readerThread.join(2000)` and throws `RecordingIncompleteException`
  (carrying salvaged audio) if read/write/header finalization fails.
- **Off-main-thread finalization & session fencing**: stopping or cancelling
  transitions the Smartbar immediately while `Recorder.stop()` finishes on IO.
  Each stop snapshots `(audioFile, provider, captureMetadata, deliverToEditor,
  editorGeneration)`. On transcription completion, `VoiceEditorDeliveryPort`
  commits through `EditorInstance.commitTextIfSessionMatches(...)` only if the
  captured `editorGeneration` matches the active editor session; detached or stale
  takes remain in Voice Inbox without inserting into an unrelated field.
- **Provider selection & Voice Inbox access**: `WhisperBar` has one provider
  control, a chip naming the provider (beside Submit while recording, beside
  Retry when idle). Tapping it opens **OpenAI**, **Titan** and **Weakling** in
  place across the bar; picking one closes them. It opens no popup window: a
  Material menu is a focusable window, which in an IME takes focus from the
  editor being typed into. A take goes to the provider selected when it stops,
  so switching mid-take retargets that take and the chip never disagrees with
  where the audio goes. Voice Inbox (`ImeUiMode.VOICE_HISTORY`) is reachable via
  long-pressing `VOICE` or from `MENU` (`QuickActionsOverflowPanel` System band).
- **Pluggable visualizer registry (`ime/voice/visualizer/`)**: `VoiceVisualizerRegistry`
  provides three renderers persisted per user in `VoiceManager` (`MULTI_LANE`
  3-lane 96-point waveform, `CLASSIC_WAVE` 200-point waveform, and `LCARS_BARS`
  segmented meters), sharing a single mounted `VoiceVisualizer` across recording
  and transcribing states for an uninterrupted 180 ms transition.

`WhisperClient` sends the constrained provider selection, the WAV, and the
`verbose_json` word/segment request to the authenticated Brokentooth relay on
weakling; the APK contains only its endpoint-scoped relay credential.

OpenAI Cloud remains the fallback and receives the allowlisted request fields.
Titan Local is forwarded over Tailscale to the private CrisperWhisper adapter
on Titan. The adapter runs `transcribe_dual()` and returns OpenAI-compatible
`verbose_json`: clean intended text and its `words`/`segments`, plus
`verbatim_text` and `verbatim_words` extensions. The keyboard stores both
transcripts and writes the full response to the Schema 2 sidecar, so filler
words and their timestamps survive in the corpus. The persisted Cleaned versus
Verbatim preference controls foreground auto-insertion. Either version can be
copied or explicitly inserted from Voice Inbox.

Weakling Local is forwarded to `weakling-whisper.service`, a loopback-bound
faster-whisper (`large-v3-turbo-ct2`) adapter on the relay host itself. It is
the always-on utility path: it runs on CPU, so it answers without competing for
Titan's GPU, but it produces no verbatim transcript. Its `verbose_json` carries
the clean text with real `words`/`segments` and confidence fields, and no
`verbatim_text`. Takes transcribed this way therefore fall back to the cleaned
text when the Verbatim preference is active, and their sidecars record a clean
transcript only, so they do not contribute verbatim labels to the corpus.

Each WAV receives a `VoiceTake` row in the local Room `voice_takes.db` as soon
as capture starts. The row progresses through Recording, Saved, Transcribing,
Ready, or Failed independently of the Compose view. Automatic pending recovery
retains the provider selected for the original failed take and runs sequentially
so recovery cannot fan out into many simultaneous Titan requests. A manual
Voice Inbox Retry instead uses the provider currently selected in the voice UI,
which makes an explicit switch from a creditless or unavailable provider useful.

A single take's transcription is bounded by a watchdog. `WhisperClient` already
caps each HTTP call (connect 10 s / read 180 s / call 240 s), but a take can hold
the transcription mutex across several chunked calls plus their rate-limit retry
delays, so a relay that is merely slow or rate-limited could stall the whole voice
pipeline for tens of minutes. `VoiceSessionCoordinator` fails the take after a
10-minute wall-clock cap on that mutex, marks it Failed (recoverable from Voice
Inbox), and lets the queue move on. The automatic pending drain likewise skips a
take that cannot be transcribed by either its pinned provider or the
currently-selected provider on that pass; the take stays pending for the next
drain trigger instead of holding the takes queued behind it hostage.

Voice capture is owned by the application-scoped `VoiceSessionCoordinator`
(inside `KeyboardManager`), not by a Compose view. A non-finishing input-view
restart can therefore reattach to the same recording/transcription state after
rotation. If the input session, window, or IME service actually goes away, the
lifecycle callback finalizes the WAV cleanly and registers it in the durable
pending transcription queue before any network request. That background result is
saved to Voice Inbox and never inserted into a later, unrelated editor.
`FlorisApplication`'s async startup cache cleanup preserves `cacheDir/voice_recordings/`
so fallback recordings survive until recovery runs. The recorder also refuses a
second `start()` while live, so a UI-state mismatch cannot replace the active
file or writer-thread handles.

On startup, existing Schema 2 sidecars are imported into Voice Inbox and
untranscribed WAVs in `Recordings/Whisper_Vault` are queued for Titan. A WAV
whose recorder placeholder header is still all zeroes can be repaired from its
intact PCM length; recovery rewrites only the first 44 bytes and refuses unknown
nonzero headers. The phone downscales a WAV to mono PCM16/16 kHz and sends it as
one request whenever it fits the relay's safe 25 MiB envelope (about 13.6
minutes). Only a still-larger prepared WAV is divided into phone-side
macrochunks at quiet PCM windows.

For Titan Local, the private adapter normalizes each received recording and
splits it server-side at quiet boundaries into at-most-20-second inference
chunks with a small acoustic-context overlap. It transcribes those chunks
sequentially under one model lock, removes overlap-only words, restores absolute
timestamps, and returns one merged response. Weakling maintains independent
Titan and paid-cloud rate budgets and includes `Retry-After` on a 429;
`WhisperClient` honors that delay with bounded retries. If phone-side
macrochunking was necessary, its timestamps are also shifted back to the source
timeline and every underlying response remains in the Schema 2 sidecar.

The Titan adapter treats a CUDA illegal-memory-access as process-fatal. It
flushes a `503`, exits nonzero, and lets the system service's
`Restart=on-failure` policy create a clean CUDA context; otherwise the process
would remain alive while every later request failed. Its tracked source is
`/opt/brokentooth-relay/crisperwhisper_service.py` on weakling and its deployed
copy is the same path on Titan.

Successful takes enter the existing Titan archive queue. Phone audio is
retained until Titan returns the matching checksum and the existing 24-hour
grace period expires; Voice Inbox does not manually delete recordings.

## Watch dictation receiver

`ime/editor/CommitTextReceiver.kt` lets the Wrist Bridge app drive voice from a
watch. It is an exported broadcast receiver guarded by the signature permission
`com.brokentooth.omniboard.permission.COMMIT_TEXT`, so only an app signed with
the same key can call it. Debug builds are signed with the build host's debug
key, so Wrist Bridge and OmniBoard must be signed with the same one.

| Action | Does | Result (ordered broadcast) |
|---|---|---|
| `com.brokentooth.omniboard.action.COMMIT_TEXT` | commits the `text` extra into the focused field through `commitTextIfSessionMatches` (route `VOICE`) | 1 `ok`, 2 `no_field`, 3 `error` |
| `com.brokentooth.omniboard.action.VOICE_TOGGLE` | runs the mic key's path (`KeyboardManager.toggleVoiceFromExternal`) | 1 plus the voice state after the toggle; 2 with no focused field |
| `com.brokentooth.omniboard.action.VOICE_STATUS` | reads the voice state only | 1 plus the voice state |

The commit is rejected if the field session changes between receipt and commit.
The voice state machine is not touched by `COMMIT_TEXT`.

## ONNX autocorrect scorer

The packaged `autocorrect_v1.int8.onnx` model runs in-process through ONNX
Runtime. It evaluates correction candidates and can gate automatic commits. It
does not generate prose and does not use the Gemma sidecar.

See `docs/autocorrect/neural-scorer.md`.

## Agent & Gemma sidecar actions (OmniBoard ↔ SOMA seam)

`ime/agent/AgentActionContract.kt` defines the typed extension seam for AI and
automation actions (`AgentActionId`, `AgentContextScope`, `AgentActionRequest`,
`AgentActionResult`, `AgentActionHandler`, `AgentActionRegistry`):

- **Context isolation**: `AgentContextScope` gates whether selection or clipboard
  context is exposed (`NONE`, `SELECTION_ONLY`, `EXPLICIT_CLIPBOARD`). Clipboard
  text is attached only when a user-initiated action explicitly requires it
  (e.g., blank-field `REPLY`), never during `REWRITE` or `CONTINUE`.
- **Session-fenced plain text delivery**: `GemmaAgentActionAdapter` posts to the
  local loopback HTTP service at `127.0.0.1:8081` (using `assets/ime/nlp/gemma_persona.txt`)
  and commits results via `AgentEditorCommitPort.commitTextIfSessionMatches(...)`
  (never via swipe-word `commitGesture`).
- **Boundary with SOMA**: OmniBoard owns editor state, generation fencing, and
  explicit context scoping; SOMA owns broader Android automation and plugs in by
  registering `AgentActionHandler`s without direct access to IME internals.

End-to-end sidecar availability and current device usage still require live
verification.

## Agents waiting for an answer

When Claude Code on sleeper needs a permission, its hook posts the question to
the attention broker (`wrist-attention.service`, watch-cockpit
`scripts/attention/broker.py`), which already shows it on Sam's watch.
`ime/agent/attention/` makes the keyboard a second place to answer it.

- `AgentAttentionController` runs only while the keyboard is on screen. It
  long-polls the broker for new questions and rechecks open ones every four
  seconds, so one answered on the watch disappears here too.
- An idle command strip shows who asks and what. While Sam types, MENU reads
  AGENT instead, so suggestions keep their width; holding it still opens the overflow panel.
  Tapping either opens `AgentAttentionPanel` with the command and the choices.
- An answer can be undone for five seconds; the broker releases it to the agent
  after six. Silence is never an answer.
- The question on screen is not replaced while it is open, and taps in the first
  0.7 s after a question appears are ignored, so an ALLOW cannot land on a
  question that just slid in.
- The hook posts permission questions only while the broker's route is on
  (`attention away`). With it off (`attention here`), neither the watch nor the
  keyboard is asked.
- Questions contain shell commands: they are never logged or stored.

## SmolLM experiment

`SmolLMClient` targets a loopback service at port 8080 and contains sentence
scoring/reranking logic. The call from `LatinLanguageProvider` is commented out,
so this is not part of live candidate ranking.

## Historical MediaPipe design

Older documents describe an on-device Gemma `.task` file and MediaPipe GenAI.
The current application dependency set does not contain that integration and
the referenced bridge class is absent. Preserve it only as architecture history.
