# Architecture

GAIA Android uses a single activity and a layered, modular MVVM architecture. Navigation 3 owns a serializable, saveable back stack; the shell chooses bottom navigation or an adaptive rail from the current window size.

`app` is the composition root. Feature modules own screen state, typed actions, ViewModels, and Compose UI. `core:domain` owns repository/use-case contracts, `core:model` owns domain models, `core:network` owns wire DTOs and Retrofit/OkHttp transport, and `core:data` maps wire/storage representations to domain models. Provider-specific infrastructure is isolated in `core:auth`, `core:notifications`, and `core:realtime`.

The dependency direction is UI → domain/model ← data/network. Feature ViewModels are checked by `verifyModuleBoundaries` so Android, Compose, DataStore, Retrofit, OkHttp, and Firebase imports cannot leak into business state orchestration.

For text chat, the server uses the conversation's saved **Allow delegation** setting. A conversation without an override inherits its assistant's setting. The server's deployment policy must also permit delegation. Live voice negotiates subagent support separately when configuring a call.

Every cohesive screen exposes immutable `UiState` through `StateFlow` and accepts typed actions. Compose collects lifecycle-aware. Transient visual state stays local and saveable; durable business work is represented by backend state and repositories. Session, environment, navigation, streaming, and realtime work use generation or ownership guards so an older continuation cannot update a newer session.

GAIA content is online-first. There is no Room content cache. Proto DataStore is limited to the encrypted refresh-token envelope and explicit restoration metadata such as account/environment identifiers, settings, cursors, drafts, pending run IDs, and routes. WorkManager carries no content or credentials; it schedules network-constrained recovery from a pending run ID already held by the repository. User-created speech clips and explicitly requested temporary share/export files are the only content files written locally.

## Code pilot

In a personal Assistant conversation, **Delegate to Code** opens a task
editor and two separate tool controls. **Suggest coding tasks** offers
drafts. **Manage tasks in chat** lets the Assistant find repositories,
start, continue and stop tasks, and inspect results. The server advertises
these controls independently through `chatDelegation` and `chatTasks`.
The sheet explains whether server policy requires confirmation. Only a
chat that opts into automatic actions sends the `_automatic` variants of
start, continue and stop. A change of policy requires a new opt-in. The
controls are held in memory and reset when changing chats or assistants,
even before the first message has a conversation ID. Settings and custom
assistant tool lists exclude both variants. The personal controls are
unavailable in projects and chats bound to a custom assistant.

When confirmation is required, Android compares the displayed arguments
with the server’s requested action. Approval stays disabled if a field is
hidden, missing or changed. Starting a task shows the target and access
mode. Continuing shows the session and version. Stopping identifies the
running attempt. Reading results does not grant permission to change a task.

Turn on **Manage tasks in chat** before sending a first message to
request work immediately. The shortcut reports when automatic actions
are on. During dispatch and active work the chat checks for updates
every 2.5 seconds while visible. Inactive chats use a slower interval.

Tap the card above the composer for linked tasks, with active work first.
Select a task to see checks, review the diff, send a follow-up or stop
the task in the sheet. The app supplies Code's native detail view through
the chat navigation contract. It checks the selected ID against the
current conversation's session list and never opens a global list in the
sheet. The card arrow opens the full Code page. Back returns directly to
the chat. Expand **Tools for this chat** to change permissions.
On the Code page, the session list keeps search, project and archive
filters together. Task details show pending approvals and replies above
the review, with a handoff to the paired app when needed.

The chat uses the signed-in Assistant transport. It accepts a suggestion
only from a completed `gaiaCodeDelegation.prepare_code_task` result on
the latest Assistant turn. The user edits the instructions and selects
one repository. A reviewed draft uses `draft-<id>` as the request ID.
Manual submissions retain their request ID across retries until edited.
Each start sends the conversation ID as `origin` and explicitly excludes
other repositories. The editor never sends the transcript.

The card refreshes while the chat is visible. It uses the paginated
`code/sessions?origin=…` response, checks each row’s binding and suppresses
drafts already started on any device. Open a row to review the diff or
continue or stop a task. The sheet also offers the signed GAIA Code app
handoff or its configured web fallback. **Manage GitHub** uses Assistant’s
existing Integrations screen, with **Return to Code** after setup.

In `feature/code`, `CodeScreen` and `CodeViewModel` own navigation and state.
The `connection`, `projects`, `session` and `review` packages render pairing,
project actions, task details and diffs. Only the active detail retains review
data. Session summaries use a fixed list of navigation fields.

The Assistant’s **Code** screen keeps the task list and detail side by side
at 800 dp of usable width. Smaller windows switch between them while keeping
the list position and search. Repository selection stays inline for up to
three authorized targets. Larger catalogs open in a lazy, scrollable picker
so the prompt stays within reach. The composer and the picker share the same
session-scoped ViewModel and send the selected target ID.

The `sdk/code` sources group related Kotlin files and tests under the same
feature directories. Public declarations retain their original package names
so existing SDK imports, extension functions and serialized types stay stable.

The Code composer reads `reasoningEfforts` from capabilities, keyed by exact
model ID. No advertised levels means no selector. The SDK sends the selected
wire value on create, follow-up or queue. An untouched follow-up inherits the
same model’s level. Choosing Auto clears a previous override with an explicit
JSON null. The absence of a field keeps older servers compatible. A session’s
current, historical and queued settings are separate from public reasoning
summaries. Refreshing after a transient read failure keeps the draft and never
replays the original write.

The model picker searches the authorized catalog locally by provider
and model. The effort section belongs to the current selection and hides
when search excludes it. A pending Code tool approval is distinct from an agent question.
The active task flags pending actions, unanswered questions or both. The
embedded view directs users to GAIA Code to review and respond. Session
rows never retain the underlying prompts or approval data.
The SDK validates the exact proposal on an active task before sending the
approval ID and explicit decision. A failed write requires a fresh read.

Paired clients can submit explicit session permissions for a supported
checkout. The embedded Assistant has no session permission controls.
The SDK omits grants by default and never attaches them to queued prompts.
Immediate revocation sends the session version with both permissions disabled.
Servers can limit automatic approval to named tools on a specific target.

The embedded task history uses individual lazy rows for turns and checkpoints.
The detail view gates history on review access even during active work.
Each turn can reveal its own public reasoning summaries in sequence with
progress updates. Unknown event kinds and tool internals remain out of this view.

Turn activity, progress summaries and token counts are optional. Last-request
context includes a usable input budget, output reserve and accuracy. It is
independent of cumulative tokens. Tool captures are separate reads. The SDK
requires an advertised entry with a UUID in the selected session before
requesting its patch or output. Keep captures out of persistent storage. Clients
may display public reasoning summaries supplied by the Code API. The SDK
binds each queued follow-up to the current attempt and rejects submissions
when a follow-up is already present. Stop requests carry the attempt when
available.

The standalone Kotlin Code SDK exposes optional question and context compaction
metadata in both the task list and detail. A reply or skip uses the outstanding
question ID. When the server also advertises `groupedQuestions`, an optional
`items` list carries independent prompts with stable IDs, choices and any
spoken drafts. The SDK accepts a single ordered response to the entire group,
requiring an answer or explicit skip for each item. It rejects mixed, stale
or incomplete responses before dispatch. Tool approval remains separate.
A rename carries the title observed before editing. Clients should
refresh after a lost confirmation without automatically repeating the request.
These operations require the corresponding server capability. Older servers
retain their existing task and review behavior.

The More screen checks Code v1 capabilities with the existing session-scoped
Retrofit client. Sign-in does not depend on this check. No Code entry appears for
unavailable, denied, disabled or unknown versions. The private feature store
clears its ViewModel when the signed-in generation changes. Only the Code
destination marker can enter the saved navigation stack.

The standalone GAIA Code Android app includes `sdk/code` as a Gradle
composite. Its standalone settings reuse the Android version catalog.
The Assistant uses the same sources directly as a subproject. This
keeps the two applications’ builds and generated outputs separate.

The `:sdk:code` Kotlin/JVM module supplies the CodeSessions interface and v1
models through `:core:domain`. It handles decoding, safe path segments, opaque
request IDs and expected versions. The `:core:network` adapter injects the
existing authenticated transport and disables automatic connection retries.
For Code POST requests it also removes the HTTP 503 retry hint before
OkHttp can repeat the command. A 401 still uses the session authenticator.
The SDK checks the starting branch as well as the task branch and access
mode when accepting a new workspace with explicit choices.
Credentials, sign-in UI and server selection stay in the host. The SDK keeps no
account or content cache. The Android application retains drafts, snapshots and
uncertain requests only in the active sign-in's memory.

The standalone Code client can also send `BrowserInput` through a running
browser debugger lease. The runtime must advertise `browserInput`, and the
snapshot may explicitly disable it on an older guest. The SDK checks text,
keys, viewport coordinates and wheel distances before serializing a request.
Adapters advertising `browserViewport` may receive a requested launch size.
A guest acknowledging the actual dimensions can be resized with
`BrowserInput.Resize`. The SDK checks coordinates against the acknowledged
frame. Older guests default to a 1280 × 720 viewport.
Each action carries the current lease ID and sequence. Session retries and
arbitrary script or URL submission are outside this input API.

While resumed, the Assistant polls an open running session every three seconds
and a review every fifteen seconds. A delayed poll cannot overwrite a later
Stop or user navigation. Follow-up history and checkpoint references are
read-only and visible only with review access. A command with uncertain
delivery can be retried with the original request ID.
Version conflicts refresh the snapshot and ask the user to review before
another command. A user may choose to check sessions instead. After process death,
inspect server state before submitting the same request again.

A server may advertise `actions` on Code v1 capabilities. The SDK and UI check
these grants, a known review state, review visibility and an exact revision.
File comments use paths from the changed-file list and optional positive line
numbers. Commit and push each require a separate confirmation. Partial diffs
cannot be published. Push also requires a reported commit SHA and destination.
The request carries the expected version and revision. The server resolves
and verifies the actual destination. A changed snapshot invalidates an open
decision. There is no direct Git transport on Android.

With `routines`, the Assistant shows server-approved routines for known
targets. Review the exact repository, branch, host, prompt and model before
starting a run. Checks use the configured checks without a model. Assistant
users may confirm a schedule of 1–30 runs every 60–10,080 minutes, or cancel
the remaining runs by schedule ID. Clients submit the ID, revision and
request ID. They never supply replacement instructions. Scheduling requires
Assistant authority on the server. No routine automatically publishes work.

When `ci` and review access are available, **GitHub checks** fetches a
read-only snapshot for a pushed session. The client rejects mismatched
SHAs, labels incomplete check lists and identifies checks for an older push.
Refreshing the snapshot does not rerun the workflow.

When `repositoryOptional` is enabled, a new session starts as text chat
unless you choose a repository. An unbound chat has no checkout, branch,
or checks. Choosing a repository and selecting **Attach and send** binds
the next turn to that target and keeps the existing conversation.
Suggestions never select a repository on your behalf.

When the server advertises `managedRepositories`, the shared Code SDK
uses `code/github/repositories` to list and manage imports through the
account’s existing GitHub connection. GAIA Code sends the GitHub owner,
name and repository ID for imports. Refresh and removal bind the managed
target ID to its current revision. GitHub credentials stay on the server.

**Open in GAIA Code** uses an explicit Android component. When the apps
share a signer, a signature-protected activity receives the session ID and
a digest of the Assistant API address. For the official separately signed
Code release, the Assistant verifies the Code APK certificate before
sending `gaia-code://session/<id>` to the Code package. The installed
version must support the link. Code uses its own pairing and checks fresh
account membership before opening the session. Neither route sends an
access token, prompt, or approval.

If the native route is unavailable, **Open GAIA Code on the web** uses
the server's advertised HTTPS `webOrigin` with `/?session=<id>`. If the
server has no valid Code web origin, **How to open in GAIA Code** gives
pairing and search instructions.

With `canPair`, a user can explicitly request a short-lived code for a trusted
GAIA Code client. The secure dialog drops the code on expiry, dismissal or
backgrounding. It does not copy a token, log a code, or save either in app state.

**More → Code → Pair → Paired devices** opens the signed-in account’s
device list without issuing another code. Verify the server, account,
device name and matching six digits on both screens. Approve only a
request you initiated. Choose **Stay signed in until removed** only for a
device you control, when your server allows it. Otherwise the server’s
inactivity policy applies. After approval, return to the Code client to
finish connecting.

For a sensitive action, sign in to Assistant again if requested and use
**Verify again** on the trusted device. Reconnect in Code and review the
action before submitting it. **Remove** works for offline devices too.
Signing out of Assistant revokes devices linked to that session. Server
tasks continue independently. Use **Stop** on the task to stop a run.

The Kotlin SDK keeps enrollment, action-specific verification and removal
separate. The Assistant screen uses the current session transport for
`code/devices` and `code/devices/approve`. The standalone app creates
its own installation key and signs a fresh, device-bound challenge.
Neither app persists the six-digit code.

The Assistant shows interrupted session state and any retained changes. It can
issue a fresh pairing code while viewing an interrupted task. Only a paired
GAIA Code client can request a retained snapshot or confirm recovery.

The Assistant keeps developer tools out of its build. The independent
`gaia-code-android` app consumes the same local SDK and pairs separately.
Only that app sends file edits and terminal input. The Assistant can use
`projects` to group and pin Code sessions. Project commands carry their own
catalog version and leave session approvals untouched. Both Android apps
follow session cursors and keep the newest version of each task. When
`archive` is enabled, an inactive task can be archived or restored from
its menu. A change in the task version returns it to the active list.
The session browser retains filters in memory across navigation. It lists pinned
tasks once, then projects and unassigned tasks. A follow-up can specify a model
when `turnModels` is enabled and multiple models are advertised. Both clients
omit unchanged overrides and display the model returned in each history entry.
With `worktreeStatus`, local reviews check the checkout against the saved
version on open, refresh and polling. Stale or offline reviews block publication.
New typed and voice tasks may include `branchName` when `customBranches`
is advertised. Omit it for the generated `gaia/<task ID>` branch. The SDK
rejects a create acknowledgement that changes a requested branch.

### Failure recovery and attention

In the Code screen, **Needs attention**, **In progress** and **Ready for
review** use the same recent sessions as **All sessions**. A task can
match multiple filters. Search and project selection constrain the counts
and visible rows together. **Archived** has its own count and lets you
restore inactive sessions. A newer version or active session reappears in
Recent. A server advertising archive support must supply the project
catalog before the first list is shown. Refresh reads the sessions and
catalog together and retains the last complete pair if a read fails.

**View changes** opens the retained diff. **Continue** focuses the
same task's editor. Sending new instructions starts a new turn. Open the
standalone app to answer an outstanding question or approve an action.
An interrupted verification with current revision evidence can offer
**Retry check**. A completed failing check retains its output and the
usual **Rerun checks** action where permitted. The SDK sends the task
version, revision, failure identity and request ID for an interrupted
check. It leaves out the prompt. Unknown outcomes require inspection.

With `failureRecovery` and `projects`, **Acknowledge failure** changes
the signed-in user's alert for that occurrence. It preserves the work,
history, verdict and status. Select **Undo acknowledgment** on the card
or in the session menu to restore it. A new failure, unanswered question,
approval or blocker can still need attention. An organization version
conflict reloads the snapshot for the user's next decision. Older servers
continue to support their existing review and follow-up actions.

Both Managed Docker and Local Agent can expose optional GitHub publication.
The SDK intersects `capabilities.actions` with the session's `githubActions`
and requires passed checks for the reviewed revision. An empty list denies
all hosted actions. With the field absent, only the older Assistant flow for
managed targets remains available. Push, opening a draft with a title,
marking it ready and merging each require separate confirmation. A draft
requires the current commit to have been pushed. Merge also requires a
ready pull request and the exact task branch as typed confirmation. Each
decision includes the session version, revision and request ID. The server
owns all repository credentials and checks GitHub policy.
Rerunning checks on changed files produces a fresh review.

Code review and attention notifications open the Assistant's Code section.
Only an exact `open_url` action with `/code?session=<opaque ID>` is accepted.
Android treats a Firebase data message as a wake-up. It checks the signed-in
account, inbox, server capabilities and current task before posting a generic
alert hidden from the lock screen. The single-use tap carries the notification
ID and a binding to the installation and authorization session. The app
revalidates these on tap, including unread and unarchived status. A task
must also belong to the current session list before its detail can open.
Opening an alert never reruns checks, approves a change or changes a schedule.

An approved routine can include its five most recent runs. Both apps display
the saved check outcome separately from the task state. Choosing a run
refreshes access and opens the original session without submitting a new one.

When `reviewScopes` is enabled, review can compare the last turn, working tree, index and commits.
Only Branch enables review actions. Diff files fold independently, with
separate old and new line numbers for mixed patches. A full-file addition
or deletion shows just its populated gutter. Omission markers remain visible.
The target picker displays the authorized host, branch and reasoning model.
A local agent target follows the same server policy and uses its target ID.
A `local: true` target can offer configured checks, review and commits.
Publishing also requires explicit GitHub actions on that session.
GAIA Code excludes terminal access and checkpoint restores for that target.
See [the SDK and client checks](testing.md#code-pilot).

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
