# Changelog

All notable changes to GAIA for Android are recorded here. Versions follow
[Semantic Versioning](https://semver.org/).

## Unreleased

## v1.20.0 - 2027-01-02

- In Code, filter recent sessions by attention, progress or review. Search
  results and counts use the latest version of each task and exclude
  archived work.
- Inspect retained changes after a failure. On supported servers, retry a
  check without repeating the prompt, or acknowledge that failure across
  your devices. Undo the acknowledgment to bring its alert back.

- In **Code → Pair → Paired devices**, match a new device’s number, approve
  its sign-in, verify access again, or remove a single device. Servers that
  allow it offer an explicit **Stay signed in until removed** choice.

## v1.19.0 - 2026-12-31

- Check that a new Code task uses the requested starting branch. Avoid
  sending a second command when a busy server asks for an immediate retry.
- Delegate work from a personal Assistant chat. Review a suggested task,
  choose a repository and model, and track the task through completion.
  Open changes in Code or manage the linked GitHub integration.
- Find linked tasks above the chat controls. The Code page groups the
  task status, repository and model in one place, with clearer prompts
  when a task needs approval or a reply.
- Review changes, inspect tests, send follow-ups and stop running tasks
  without leaving chat. The shortcut shows when automatic task management
  is on. Opening a task in Code now returns directly to the chat on Back.
- Code tool permissions reset when starting another unsent chat or switching
  assistants. Confirmation requests now show the exact target, task version
  or running attempt before approval.

- Add Code SDK support for GitHub repository search and Managed Docker
  imports, refreshes and removal.

- Start a Code chat without a repository on supported servers, then attach a
  repository on a later turn. Open a session in the official Android Code
  app or the Code web client configured by your server.

- Choose a task branch in Code and review optional GitHub push, draft,
  ready-for-review and merge decisions on supported hosts.
- Find guidance for opening a Code session on a paired device when the
  Assistant cannot open the Code app directly.

- Find coding tasks under **Code**. Search sessions, see the current selection
  beside the task on tablets and choose from larger repository lists without
  scrolling past every target to reach the prompt. Task details distinguish
  pending replies from approvals and direct you to GAIA Code for each.

- Reject Code task acknowledgements that change the selected workspace.

- Keep linked check requests and check batches off the Code smoke-test
  device. Run the bridge, Kotlin SDK and development app tests in CI.

- Clear queued media, browser activity and pending prompts from the Code
  preview when review access ends. Reuse filtered sessions while editing.

- Add shared browser discovery, tab selection, interaction and control handoff to the Kotlin Code SDK.

- Add paged public agent transcripts and support for shared workspaces,
  separate worktrees and advice-only agents in the Kotlin Code SDK.

- Add media inputs, streamed upload and download, saved attachment references
  and optional task delegation with per-agent context to the Kotlin Code SDK.

- Reduce memory allocations during GAIA Code session searches and project filtering.

- Support grouped GAIA Code clarifications and voice drafts in the Kotlin SDK,
  with one validated submission for all answers and explicit skips.

- Support windowed GAIA Code history, direct turn lookup and paging through saved voice messages in the Kotlin SDK.

- Search Code models by provider or model name. Reasoning settings follow
  the selected model. The Kotlin SDK supports explicit paired session
  permissions, per-target automatic approval lists and immediate revocation.
- Inspect public reasoning summaries from Code task history during active
  and completed turns, with accessible expand and collapse controls.

- The Kotlin Code SDK decodes optional tool metadata and last-request context
  alongside per-turn activity and token totals. Consumers can fetch a saved
  patch or command output on demand. Queued follow-ups and stop requests
  target the active run.

- The Kotlin Code SDK exposes optional agent questions, context compaction
  progress and session renaming. Replies and skips target a single question.

- The Kotlin Code SDK now supports bounded keyboard, scroll, history and
  reload actions when a running Chromium adapter advertises `browserInput`.
  Compatible `browserViewport` guests also support adaptive launch dimensions
  and resizing with bounds checks against the active viewport.

- The Kotlin Code SDK supports server-provided debugger catalogs, launch and test modes,
  conditional breakpoints, stack and thread selection, expandable variables, watches
  and browser controls on managed shells. The SDK accepts browser evidence
  and explicit debugging consent for individual tasks and follow-ups.
- Managed branches can preview a rebase, carry conflict choices forward and explicitly apply an approved plan.
- Approved Code routines show their prerequisite checks and wait for a passing result before enabling **Run once**.
- The Kotlin Code SDK supports managed revision comparisons, bound merge previews and approved workspace extensions with browser reports.

- The Kotlin Code SDK now recognizes routine runs and queued instructions so linked task clients can block conflicting requests.
- Paired clients can save or forget a check pair and resume matching reviews with the original server request IDs.

- Added **More → Code preview** for supported accounts. Start a task on an approved repository,
  monitor it, stop active work, inspect history, checkpoints, changes and test results,
  and send follow-up instructions.
  Supported servers can also enable line comments, reruns, separately confirmed commits and
  pushes, and short-lived pairing codes for GAIA Code.
- Added a local, versioned Kotlin Code SDK and an independent consumer test.
- Added optional Code projects, pinned and recent sessions, Git review scopes,
  file folding and paired line numbers for patch review.

- Fix the Android conversation repository so callers can save and clear
  chat instructions without changing other chat settings.
- Keep a saved speech clip available for retry when Android cannot delete
  the file. The layer editor now uses a native output for status updates.

## v1.18.0 - 2026-12-23

### Agent Teams

- Save roles and task plans from Create → Agent Teams, choose a coordination
  strategy and pin a team revision to a workflow step on compatible servers.
- On compatible servers, choose ordered fallback models per saved role, set
  shared read or exclusive resource access and opt a project team into
  reusing accepted findings. Inspect prior evidence and fallback reasons.
- Review task dependencies, threaded peer messages and workspace revisions.
  Check required findings and artifact evidence against the current attempt
  before accepting a result.

## v1.17.0 - 2026-12-23

### Agent Teams

- Choose Agent Teams in chat, a saved assistant or a compatible Live call.
  Create teams from saved assistants, edit roles, and review each assignment
  alongside its acceptance criteria and evidence.
- Start a plan while a team run is active. Link follow-ups to several prerequisites, start independent reviews with a
  fresh worker, and open the exact attempt behind a peer message or tool approval.
- Open **Agent teams** in conversation inspection to compare team turns. Inspect
  dependencies, parallel attempts, review history, approval waits, peer retrieval,
  worker and revision costs, and remaining allowances for a run.

### Images

- Prepare layers from saved images with Ideogram 4.6, choose objects or editable
  text, and open prepared layers directly in chat. Nano Banana 3 images still
  default to their original editor.
- Compare the original, undo changes, save a draft, or export PNG and SVG from
  native Android controls in the layer editor.

### Chats

- Pin and unpin chats from **Conversation options** on supported servers. Search includes pinned chats and Home keeps its activity order.
- Read long histories in pages, open cited messages directly and jump to the latest messages. Loading a page alone no longer marks it read.
- Return to the latest messages when a chat or Live call accepts typed input. Failed sends keep your place.
- Preview earlier discussions from supported chat and call replies without leaving your current conversation. Fresh chats keep their existing privacy rules.

## v1.16.0 - 2026-12-22

### Desk

- Open **Desk** from Activity, Integrations, chat or a call. Mail, People and Files group pending reviews separately and remember your place when you return.
- **Ask GAIA** opens a regular chat, even if Fresh is your default. Fresh chats and calls exclude Desk tools that retain data. The tool shortcut opens Settings with **Desk** in the search field. Clear it to search all tools.
- Choose a specific contact address for a private email draft. Keep private nicknames, dates and relationships, with separate permissions for each Google or Microsoft account. Losing access to a linked address book closes the send confirmation.
- Review or revise an email, save a proposed send as a draft, check a mailbox draft for outside changes and open the original in Gmail or Outlook. Gmail replies keep the original sender visible. Outlook replies retain selected attachments.
- Verify addresses when preparing mail and tracking replies. Moving an address between To, Cc and Bcc or selecting it again after changing threads preserves its verification.
- Opt into daily or weekday unread counts and track replies to individual sent messages through Insights. Check the mailbox, recipient or schedule before approving a stop request in chat or voice.
- Review exact files and destinations, compare document revisions and start a draft with the saved file. Desk explains which Google Docs text will change and where to edit Microsoft contacts.
- Chat and voice decisions apply only to the request reviewed. Expired reviews close, and failed refreshes or conflicting edits lock stale actions. Desk checks receipts, rechecks the active session before private document export and avoids automatically retrying submitted changes. Existing account settings still work on servers without Desk.

### Interactive answers

- Choose **More → Settings → Tools → Interactive answers** to enable native charts, forms and checklists. The default is **Off**. Resume private selections and compare revised replies.
- Adjust sliders with the keyboard or accessible step controls. Changing only a slider’s label preserves its selected value.

### Conversation and run inspection

- On supported servers, open **Inspect conversation** on a phone or tablet to compare turn costs and revision changes. Open a turn to inspect timing, tool and approval history, subagent usage and available versions. Rate a result or export a sanitized evaluation sample.
- When enabled by the server, Android samples chat and native audio playback timing and can report grouped counts of measurements started, discarded and dropped. These reports exclude message text, audio and run identifiers.

### Remote desktop

- Only the Android app can establish the remote desktop viewer’s connection. The viewer ignores connection requests from the page itself.

## v1.15.0 - 2026-12-19

- New OpenAI calls default to GPT Live 1.2 when available. Saved model choices and Azure defaults stay unchanged.
- Share H.264 video during GPT Live 1.2 calls on supported servers. The full-screen camera keeps captions and call controls in reach. Back stops sharing without ending the call.

## v1.14.0 - 2026-12-18

- Select Meta Muse Realtime Voice on supported servers and choose tool handling for Live models that offer both modes.
- Choose Gemini Live 1 or Gemini Live Duplex 1 for voice calls on compatible servers. Share your camera during a call with explicit consent and follow overlapping captions.
- Choose **Only when I ask** in Chat options to keep memory available without unsolicited work updates. Fresh takes precedence.
- Ask what fits a time window in Insights, compare a temporary change to a goal, and review past outcomes when drafting plans or using routines.
- Stop interrupted Realtime audio promptly and confirm playback only after the device finishes the queued audio.

## v1.13.0 - 2026-12-17

- Explain unavailable voice modes before asking for microphone access. Keep regular calls available when translation is unavailable.

- Keep invalid routine inputs visible for correction before saving or staging.
- Search voice providers, models and voices in the same picker used in chat. Live captions now distinguish each speaker.
- Navigate Activity with labeled rows and review routine versions, draft inputs and limits on revised plans before applying changes.
- Keep configured Live voice models available even when legacy Realtime provider defaults are missing.
- Review planning preferences, suggested revisions and outcome evidence in Activity. Link an objective to an Insights goal, inspect recent assignments, preview defaults before restoring a version and review routine inputs before staging a draft.
- Label how an update relates to an Insights goal and review changed evidence before using it again.

## v1.12.0 - 2026-12-16

- Review your top three updates in **Activity**, choose assignment alerts under **Insight settings**, and plan follow-up work from an outcome or a saved routine. Track ongoing objectives, edit dependencies and opt into lessons for the selected destination.

- Create music in the Media Library on supported servers. Start with a prompt or an instrumental, edit eligible songs, and play tracks generated in chat.

- Review or reject a read-only tracking request during a direct voice call with an attached conversation.

- Link release tags, drafts, publication and npm provenance checks to earlier verified merges. Set a change limit for each assignment and review delivery and outcome counts in Activity.

- Review exact GitHub release targets and dependency changes in Activity. On supporting servers, authorize the listed release actions once or approve each change separately.

- Open **Activity** in **More** to review background work, evidence and decisions. Pin it to Home or use the shortcut while work is active.
- Preview scoped assignments, revise paused plans, control approvals across devices and continue work with a single-use handoff. Choose supported GitHub links and Insights goals or meetings explicitly.
- Authorize one personal reminder after checks complete. Pause the plan or freeze account changes to require approval again.
- Pick a personal appointment, review a private dependency patch and schedule read-only follow-up checks. Set a daily limit, disable context handoffs or report inaccurate results from Activity.
- Record actual device interactions separately from connection heartbeats.

## v1.11.0 - 2026-12-15

- Set working hours, including overnight shifts, and search for an Insights time zone. Preview how it compares with your device clock before updating your goals, quiet hours and scheduled briefings.

- Set a goal target and estimate milestone effort. Review the updated forecast, evidence and risks in **Situations**.
- Review feedback trends by destination, and optionally hear personal briefings in supported live calls after you agree each time.
- Retry companion startup once and respect partial captions and quiet gaps so AI reactions can finish.

- Open evidence by tapping an insight card. Find sources by name or type in larger lists and use the grouped settings shortcuts.

- Keep delivery changes in sync in **Since my last visit**. If an insight or setting changed elsewhere, Android shows the latest version before you try the edit again.

- Set up your private Insights inbox with separate source, topic and alert choices. Android checks the notification channel before recording push delivery.

- See ongoing situations under **Insights → Goals & learning**. Review evidence, plans, investigations and history, correct a suggested link or restore an exclusion, and set a daily background check limit.

- Get earlier deadline alerts within your existing notification limit. Learn from repeated activity only when you opt in, review and reset that feedback, or move routine updates to a daily briefing.

- Customize Insights priorities, project alerts, critical follow-ups, reminders and planning. Review delivery history, protect a deadline, acknowledge an alert or provide feedback from the insight.

- Track goals and release milestones in each Insights destination. Opt into grouped updates, feedback memory, background investigations and periodic behavior reviews in **Goals & learning**.

- Preview Insights silently, pause alerts with Focus, and choose whether GAIA waits for availability or prepares feedback reflections.
- Set daily limits within server caps and choose reminder times before reviewing a separate approval in chat.
- Old Insights notifications no longer reopen after activity recreation or a change of server or sign-in session.

- The private Insights inbox now explains where updates appear. Jump directly to delivery, sources, schedule or topics, and withdraw existing permissions even when the server disables Insights.
- Discuss an active insight in a new regular chat after editing the preview and confirming. Set a daily Insights model limit on supported servers.
- Opt into inline questions for commitments missing a day in regular chats and calls on supported servers.

- Added a private Insights inbox with briefings, evidence, feedback, action previews and optional voice offers during eligible live calls.
- Owners can choose individual past commitments for the inbox, inspect background activity, and control sources, investigation permissions, schedules and notification channels.
- Android now shows when the server pauses alerts or voice offers and lets owners withdraw those permissions while paused.
- Review scoped updates since your last visit across devices without changing unread status. Open an insight to see its change history.
- See why GAIA was quiet, then preview different delivery settings without saving them or sending alerts.

## v1.10.0 - 2026-12-13

- End minimized Live calls when their chat is deleted here or on another device and reflect actual LiveKit assistant playback.
- Restore live conversation updates when a device has no saved event cursor.
- Keep Expressive permission scoped to new messages and recheck it after uploads and before requesting a reaction.
- Prioritize pending approvals and paused runs, preserve unseen results briefly and retire completed tool activity.
- Discard expired microphone retries when a delayed writer has already recovered.

- Keep in-flight Live reactions through caption revisions within a turn and cancel them on interruption.
- Prepare the laptop shader during companion startup to reduce pauses on the first typing gesture.
- Align the chat companion with the reply and restore the normal run status above the answer after completion.
- Add an optional AI Companion for voice calls, text chat progress and background task updates. Choose how it moves, or turn it off in Settings.
- Keep companion cards off the current chat, reopen the same chat on repeated taps and avoid repeating completion notices already shown.
- Limit Live reactions to input received after enabling AI Companion. Stop gestures when playback is interrupted and clear stale task activity.
- Fix GPT-Live calls getting stuck on Reconnecting when the connected server uses a prefixed API path.
- Allow GPT-Live to recover from brief upload and playback stalls. Show a retry message if the audio device cannot keep up.
- Stop refreshing saved call details after hangup once recordings and task links settle or the server rejects access.
- Use backend readiness for System status and keep proxy pages and raw network errors out of Settings.

## v1.9.0 - 2026-12-12

- Resume interrupted audio and video uploads to the private Media Library. Review whole clips or time ranges on supported models.
- Choose how supported models process videos and opt in to higher-cost Fast mode in Chat options.
- Select multiple videos or audio files and see the attachment limit for the current chat model. Switching to a lower limit keeps the draft intact.
- Attach audio files or record a microphone clip for models that accept audio. Play clips in the draft or conversation.

- Expand the workflow designer into an optional immersive canvas with floating controls and a step inspector that opens from the bottom.
- Separate the full-screen workflow title and step counts from the toolbar. Keep the inspector toggle within reach on narrow screens.
- Keep steps under the pointer when their captions wrap during a drag, and reuse visible step cards across long pans.
- Reuse workflow diagram layers during small pans, including at 70% zoom, and fit long graphs below 1% zoom.
- Preview template files and enter replacement values in small batches. Identify successful imports even if the next read fails.
- Clear run input when switching workflows.
- Open large workflows at a readable scale, jump back to the entry step, and search for connection destinations by name or ID.
- Browse workflow step counts and publication status, search from the keyboard, and filter Watchers by status.

- Create images and videos from the Media Library, upload named reference images, and edit layers on supported images. Generated videos play in chat. Library cards show a prompt-based video title, and create dialogs put the prompt first.

- Control conversation history alongside other memory preferences. Review cited and supporting messages, preview removals, and see the scope of each memory. Search saved memories from the keyboard and clear the search in one tap. The confirmation for clearing all memories explains that it removes both saved and learned entries.

- Find chat, voice and camera shortcuts in a layout that adapts to text size. Browse clearer catalogs and tap anywhere on a General or Notifications switch row in Settings to change its value.

## v1.8.0 - 2026-12-11

- Review adaptive identity separately for GAIA and named Assistants, including reflection settings, journal entries, source evidence, linked experiences, action receipts and revision history.

## v1.7.0 - 2026-12-10

- Memory settings group chat preferences, project organization, learned evidence, and saved items. Saved dates use local time, and forgetting a learned memory asks for confirmation.

- Memory settings explain that opt-in learning includes caller speech in regular chats.

- Choose Fresh for an individual chat or as the account default. Fresh chats keep their own history and skip memory, cross-chat recall and background learning.

## v1.6.0 - 2026-12-08

- Large workflow diagrams reuse their connection routes when zooming between detailed cards and the overview.

- Search the workflow group member picker by step name or ID. The picker keeps selections across searches and loads rows as you scroll.

- If the connection drops after GAIA accepts a run, Refresh connection reopens that execution without starting another one.

- A paused run opened from a workflow or notification keeps checking its status even when chat history finished loading first.

- Removing a step or its selected outcome cancels an unfinished connection. Switching workflows or archiving the draft also clears it.

- Choose published child workflows and versions by name in the workflow designer, including independent parallel branches. Step and trigger forms offer authorized resources, and the canvas supports mouse panning and directional connectors.

- Create workflows on a native touch canvas, inspect and connect steps, bind account or device slots, compare and restore published versions, and manage trigger bindings from More. Review execution history, exact approvals and recovery actions. Filter the catalog by status and archive workflows while retaining access to their histories and published templates.

- File transcripts can show individual word timings when the server returns them.

## v1.5.0 - 2026-12-06

- Watcher notifications retry loading their check history after reconnecting. Match options respond to taps on their labels, and action failures stay visible in the detail view.

- Watcher history distinguishes matches, quiet checks, and delivery. Unavailable history has a retry action, and deletion is under More actions.

- Choose **Watch again** on a completed watcher to create a separate watcher with a fresh baseline.

- Manage watchers from More, search function names and descriptions, and edit completed watchers while retaining their history.

## v1.4.0 - 2026-12-05

- After publication, GitHub Actions opens or reuses a pull request to bring the released commit back into develop. The caller pins the organization's shared workflow to a full commit SHA.

## v1.3.0 - 2026-12-05

- Watch the [Friday rehearsal walkthrough](docs/android-demo.md) from the README.

- Project rows use the same themed cards and navigation chevrons as connected devices.
- Choose assistant models and tools from the server catalog. Open connected-device cameras beside Refresh in the fleet and device headers.

## v1.2.0 - 2026-12-05

- Centered the add and send controls beside multiline chat drafts.

- Play chat videos in-app. Choose a computer from the + menu, see the selection above the input, and expand drafts of three or more lines.

- Attach MP4 videos in chat when the selected model supports video. A model switch preserves the clip and prompt until you choose a compatible model or remove the clip.

## v1.1.0 - 2026-12-04

- Paint a region on a saved image, choose a compatible editor, and review the selection on the original chat message.
- Removed the legacy subagent capability header from chat runs. The server continues to apply the saved conversation or assistant setting.
- Saved images now show an error when a download times out. Reopening the conversation retries the download.

## v1.0.0 - 2026-12-03

The first public release of GAIA for Android: a native client for GAIA servers,
including self-hosted ones.

### Servers and accounts

- Connect to the hosted GAIA service or any HTTPS GAIA server after reviewing and confirming the discovered server.
- Sign in through the server's hosted login with OAuth Authorization Code and PKCE. Access tokens stay in memory, and refresh tokens are encrypted with an Android Keystore key.
- A native Account screen with passkeys, multi-factor authentication and recovery codes, linked sign-in providers, and personal API keys whose secret is shown once.

### Chats and assistants

- Streaming chats with Markdown, collapsible reasoning, View sources, image attachments, recovery of interrupted Runs and tool approvals.
- Per-conversation model and reasoning effort, defaults for new chats, and tool-function selection.
- Assistants, projects, prompts and memory.
- Computers, with a desktop viewer for taking control of a Computer during a chat.

### Voice and media

- GPT-Live calls, standalone or from a conversation, with an Activity view for tasks, approvals and clarification questions, plus opt-in call recording.
- Speech generation with saved clips and sharing, and audio transcription from files or the microphone.
- A media library with saved images and recordings.

### Tools and devices

- Scheduled reminder and AI tasks that run on the server.
- Connected devices, device rules and connected cameras with a receive-only viewer.
- Integrations with hosted provider authorization and downloads saved through the system document picker.
- Push notifications through Firebase Cloud Messaging for the official build, a notification inbox and a home-screen widget with quick actions.

### Platform

- Jetpack Compose and Material 3 Adaptive layouts for phones and tablets, following the system light or dark theme with dynamic color.
- Android 8.0 (API 26) and later, targeting API 37.
- `development`, `production` and `selfHosted` build flavors, and source-only releases built and verified by GitHub Actions.
