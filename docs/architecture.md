# Architecture

GAIA Android uses a single activity and a layered, modular MVVM architecture. Navigation 3 owns a serializable, saveable back stack; the shell chooses bottom navigation or an adaptive rail from the current window size.

`app` is the composition root. Feature modules own screen state, typed actions, ViewModels, and Compose UI. `core:domain` owns repository/use-case contracts, `core:model` owns domain models, `core:network` owns wire DTOs and Retrofit/OkHttp transport, and `core:data` maps wire/storage representations to domain models. Provider-specific infrastructure is isolated in `core:auth`, `core:notifications`, and `core:realtime`.

The dependency direction is UI → domain/model ← data/network. Feature ViewModels are checked by `verifyModuleBoundaries` so Android, Compose, DataStore, Retrofit, OkHttp, and Firebase imports cannot leak into business state orchestration.

For text chat, the server uses the conversation's saved **Allow delegation** setting. A conversation without an override inherits its assistant's setting. The server's deployment policy must also permit delegation. Live voice negotiates subagent support separately when configuring a call.

Every cohesive screen exposes immutable `UiState` through `StateFlow` and accepts typed actions. Compose collects lifecycle-aware. Transient visual state stays local and saveable; durable business work is represented by backend state and repositories. Session, environment, navigation, streaming, and realtime work use generation or ownership guards so an older continuation cannot update a newer session.

GAIA content is online-first. There is no Room content cache. Proto DataStore is limited to the encrypted refresh-token envelope and explicit restoration metadata such as account/environment identifiers, settings, cursors, drafts, pending run IDs, and routes. WorkManager carries no content or credentials; it schedules network-constrained recovery from a pending run ID already held by the repository. User-created speech clips and explicitly requested temporary share/export files are the only content files written locally.

## Module groups

- `app` is the Android composition root and owns dependency injection, Navigation 3, App Links, launcher shortcuts, and recovery workers.
- `core:model`, `core:domain`, `core:network`, and `core:data` separate domain objects, contracts/use cases, wire DTOs/transports, and adapter/mapping implementations.
- `core:auth`, `core:notifications`, and `core:realtime` isolate Android/provider infrastructure behind domain contracts.
- `core:designsystem` and `core:ui` provide GAIA tokens and shared Compose presentation without owning business workflows.
- Feature modules own cohesive screen flows and may depend on domain/shared UI contracts, never network/storage/provider implementations.
- `widget` contains content-free Glance quick actions; `benchmark` contains macrobenchmark journeys and baseline-profile generation.

## Private tools and platform resources

`feature:transcription`, account API keys and connected cameras keep their screen
state in session-scoped ViewModels. The app composition root replaces those owners
when the account or environment changes. Audio, transcripts, viewer grants and
new API-key secrets are never saved in navigation or content storage.

The app owns audio import/export, microphone permission and capture, and the native
camera view. Domain ports describe those operations without Android dependencies.
`core:realtime` owns the audio decoder, transcription socket and receive-only
LiveKit viewer. Leaving or backgrounding a private tool releases its active
platform resources. Closing a local camera viewer does not stop its server stream.

Transcription transport uses bounded frames, queues, event buffers and result
accumulation. It configures a session before sending audio and never reconnects by
replaying audio. Explicit cancellation remains distinct from complete finalization.
API-key and camera mutations disable automatic HTTP retries; their ViewModels
guard concurrent writes and reconcile ambiguous outcomes with the server.

Device rules preserve unrecognized union members and metadata in their wire
representation. Typed editors own only recognized fields. The connected-device
API uses explicit JSON nulls for clearing nullable fields; other APIs retain their
existing serialization policy.

## Activity and delegated work

`feature:activity` presents Now, Monitoring and History. A shortcut on Home uses the
owner summary when work is active. Only the device's pin preference is stored locally.
`ActivityRepository` uses the authenticated session client. The server owns the
assignment, its evidence, its permitted actions and its expected revision. The client
does not infer permission from a tool response, remembered preference or conversation
setting. Existing tasks, watchers and executions retain their own controls.

The screen refetches on foreground, reconnection and `activity.changed` hints.
A decision compares its reviewed snapshot with a fresh read and sends an idempotency
key and revision. Unknown actions are omitted. Approval requires both the corresponding
deployment capability and an unfrozen account. A conflict reloads the authoritative
assignment. An ambiguous response keeps the decision disabled until reconciliation.
Pressing Back or closing a notification does not stop any work.

With the optional `selectedReminders` capability, **One reminder** appears on new
Personal plans. It authorizes one specific final reminder after any preceding checks
or confirmations. Review shows the message, target time and expiry. Only an explicit
`authorize` command grants this permission. A pause or account freeze invalidates
the grant, and resuming a plan cannot restore it. Scheduling a reminder and delivering
its notification are separate events.

**Activity controls** can reduce the server's daily change limit. Clearing an
override sends explicit JSON null. Freeze-only requests omit both optional controls.
Turning off selected context disables handoffs and links on all devices under the
same account. A stale policy revision requires a new decision.

Changing a draft’s permission preserves its change limit, including a zero limit.
Read-only proposals omit it. Revisions of paused plans start with the unused
portion of the budget, which the owner can edit before reviewing the new plan.

The appointment picker requests seven days of authorized personal calendar events
only when opened. Choosing one inserts its opaque reference and original start.
Titles stay in memory until dismissal or backgrounding. Dependency prefixes survive
plan revision. A verified private patch is available in the authorized detail view,
with explicit sensitive clipboard copy. Audit and feedback actions require matching
server actions and the current revision. Follow-up checks are read-only.

The scope picker defaults to Personal. Selecting another destination clears the draft.
Drafts and reviews stay in the session ViewModel across rotation. Process recreation
restores the section and opaque assignment reference, then reads the server again.
Sensitive drafts, pending approvals and handoff codes are deliberately excluded from
saved state. The only device-local preference is whether to pin Activity on Home.

Explicit GitHub shares accept a canonical pull-request or release URL and strip query
and fragment data. The client asks before looking up the reference. Link and plan
selections are single-use and expire in a minute. A preview supplies editable steps
without inheriting any authorization. Cross-device codes can reopen the assignment,
never approve it. The Android presence heartbeat reports only the last actual user
interaction. Chat and voice resolve tools under backend destination and Fresh policy.

## Text presentation

`core:ui` provides `GaiaMarkdown` for full message, reasoning, progress and expanded
notification content, including Live task prose. It uses Multiplatform Markdown Renderer with Material 3
colors and typography, native selection, asynchronous parsing and retained content
during streaming updates. Reasoning uses a shared, collapsed-by-default disclosure
in saved/streaming chat and Live task details. Each block owns its expansion flag;
text updates preserve the chosen state. Headings use sizes appropriate for message cards. Web
links pass through `MarkdownLinkPolicy` and the existing navigation handler;
intent, executable, local-file and credential-bearing URLs remain inert. Markdown
does not fetch remote images; structured media keeps its existing rendering path.

The renderer version is pinned in the version catalog. Check the Kotlin compiler
requirement of a newer release before updating it, and don't bypass compiler
metadata checks.

`core:common` provides a parser-based plain-text projection for short notification
previews. Presentation never replaces the original Markdown used by Copy message.
Tool arguments and results retain their structured, selectable JSON presentation.

Shared and feature-owned labels use Android string resources. Formatted resources
keep dynamic values separate from wording; quantity resources handle attachment,
image, media and recovery-code counts. Backend identifiers, user content and tool
payloads are not translated or rewritten.

Dynamic system colors remain enabled. If a system primary/on-primary pair falls
below 4.5:1 text contrast, the theme preserves the accent and substitutes readable
black or white foreground content. Palettes that already pass remain unchanged.
