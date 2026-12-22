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

### Briefings and ongoing work

Activity reads `me/activity/continuity` for Personal by default. A destination
filter or a selected assignment supplies the exact project and assistant, including
both when applicable. The All destinations filter still applies to the underlying
Activity feed. A briefing never combines destinations. Servers without the endpoint
continue to show the existing feed. Opening a briefing leaves the shared checkpoint
unchanged. **Mark reviewed** submits the exact server timestamp and revision from
the visible snapshot and is unavailable while a source is missing.

Planning edits live only in the session ViewModel. A refresh preserves typing
that arrived while the read was in flight. A conflicting draft is displayed
separately from unsaved edits. The owner must resolve the conflict before
submitting any changes. If the original assignment changes while its follow-up
is open, the editor keeps the text and blocks proposal submission. Losing
access clears the editor. Back navigation asks before dropping local changes.
Discarding a staged draft requires confirmation across all destinations.

**Assignment alerts** in Activity and **Where updates appear** in Insight settings
share the same destination preferences. Inbox only is the default. Important adds
decisions, failures and uncertain results. All also includes completions. Push
requires the existing Insights delivery permissions. Named assistants are inbox
only. Project alerts require both source access and project alerts in Insights.
Spoken briefings require an eligible Personal call with Voice offers and spoken
briefings enabled. Outcome learning is opt-in
for future assignments. Turning it off clears learned suggestions and lessons.
A saved routine is a reusable outline with no authority to act.

Data-only `activity.updated` messages use generic text. Android checks the unread
row, exact assignment, current scope and delivery preferences before posting
or following a tap. Each alert is bound to its server and restored OAuth session.
Assignment alerts are independent of the active chat and never record an Insight
episode receipt. The signed-in inbox remains available if validation fails.

An ongoing objective keeps milestones across bounded assignments. Optional target
dates use the end of the chosen local day. Confirming a milestone updates the
objective only. Planning from a goal, routine or eligible assignment creates a
staged draft. A replan displays historical evidence separately from removed steps.
The dependency editor accepts earlier step numbers for read checks and private
preparations. Manual steps, waits and changes run in sequence. Edited text stays
in the session ViewModel, with a new staged plan ID invalidating old edits.
Creating a proposal opens the ordinary assignment review. Only the existing
explicit decision flow can start work. Ambiguous writes are reconciled by reading
the current snapshot without replaying the mutation.

Normal chat and direct calls use the server tool catalog and honor the user's
selected functions. A server may offer `get_briefing`, `plan_next_steps` and
`use_routine` for eligible contexts. These previews cannot approve a tracking
request. Translation does not include tools. The server enforces Fresh exclusions.

### Chat policy and planning

Opening Chat options for a new conversation refreshes the account Fresh default
and the optional work-update capability from `memories/chat-default`. Existing
chats use their returned `fresh` and `workUpdates` values. **Only when I ask**
preserves explicitly requested work lookups. Fresh disables this choice.
When policy is unknown, explicit selections omit
tools for retained work, memory, identity and cross-chat recall. The server
owns the effective defaults and enforces scope and current permissions for
every chat and call.

On servers advertising `contextualPlanning`, **Goals & learning** has time-window
suggestions. Goal pickers include active goals with unfinished steps.
**Explore a change** offers a later start, changed target, busy
interval, step estimate, dependency date or ordering against another active goal.
A dependency date requires an unresolved automatically tracked milestone.
Times use the planning zone, or labeled UTC on devices without that zone.
A skipped or repeated local time must be changed before comparison. The existing
outlook view shows both estimates and evidence. Comparisons have no apply action.
Use the normal goal editor for a real change.

With outcome learning and `contextualAdvice` enabled, **Check past outcomes**
requests advice for an eligible assignment, routine or the current draft steps.
Saved drafts include the reviewed `planId`. New drafts omit it.
Examples can be expanded. **Add check to draft** requires a single build check
with a repository, 40-character lowercase commit ID and check name. It rejects
control characters, line separators and checks for a different or ambiguous commit
before updating the draft locally. **Dismiss** sends only the advice identifier
and the reviewed destination and revision through Activity continuity.
Review, permissions and execution still require their normal decisions.

These requests run on demand. The session ViewModels hold selections across rotation,
clear stale results on refresh and discard incompatible state on scope or revision
changes. There is no new background polling, device content cache or model call.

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


## Interactive chat answers

The personal chat run policy admits `present_ui` only for an opted-in user,
a tool-capable model and a verified `gaia-framework` catalog entry with group
`interactiveAnswers`. Generic tool selections never grant this permission.
The native Compose renderer consumes the portable GAIA result directly.
It accepts completed invocations in assistant history and the reconciled
live transcript. Model-authored protocol operations, code, links, tool
arguments and redacted or collapsed results cannot become UI actions.

Version 1 accepts up to four sections, 24 items and 10 KiB. Version 2
accepts a parent-first tree of 48 nodes, six levels, 130 items and 24 KiB.
Admission stops at four completed calls, 64 sections or nodes, 160 items
or 32 KiB per assistant message. Contiguous independent trees with the
same title can share a card. Each call retains its own inputs and revision.
The local arithmetic grammar permits numeric references, decimal literals,
parentheses and four operators. Unresolvable values display a dash.

Session-scoped chat ViewModels own in-memory edits. The authenticated
interactive-state API uses the conversation, saved message and invocation
IDs and checks the last observed revision on every write. Conflicts require
an explicit reload. Account panels open only on user request. Visible
status panels refresh once per minute until a failure or pagination.
