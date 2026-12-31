# Testing

## Code pilot

`ChatDispatchTest` covers scoped cursors, draft request IDs and response
binding. `ChatCodeControllerTest` checks tool selection, draft provenance,
duplicate suppression, late replies, access restrictions and manual retry.
`ChatCodeAcceptanceTest` drives the chat UI against a synthetic Code
transport, including repository and model selection, automatic completion
and the navigation callback. It does not sign in or contact a real host.

```powershell
.\gradlew.bat :sdk:code:test :feature:chats:testDebugUnitTest :feature:chats:assembleDebugAndroidTest
adb -s $serial install -r feature/chats/build/outputs/apk/androidTest/debug/chats-debug-androidTest.apk
adb -s $serial shell am instrument -w -e class com.gaiaframework.gaia.feature.chats.ChatCodeAcceptanceTest com.gaiaframework.gaia.feature.chats.test/androidx.test.runner.AndroidJUnitRunner
```

Use a disposable emulator. Add `-e codeScreenshots true` to save six
synthetic screenshots under the instrumentation app’s cache directory.
The sheet test checks the full-row switches, policy notice and task links.
Run `CodeAcceptanceTest` in `:feature:code` to check repository setup,
search and filter resets, task details, checks, and the review controls
on the same isolated device. Both suites use simulated responses.
Separately verify a real host by creating a task from a personal chat,
returning after completion and opening its exact diff. Check linked
GitHub access through Integrations using a disposable installation.

Android CI runs the Kotlin SDK and development app tests explicitly because
`testDebugUnitTest` only covers the unflavored Android modules. CI also
compiles the Code feature's instrumentation tests and runs
`node --test scripts/code/session-bridge.test.ts` with Node.js 24.
The bridge tests use synthetic responses and require no device.

The SDK tests include `CodeAttachmentsTest` for bounded chunk transfer,
references and legacy text requests. `AgentDelegationTest` verifies optional
task and voice delegation, capability filtering and independent worker
context. `AgentTranscriptTest` checks the assignment-scoped transcript routes,
cursor handling, workspace metadata and opt-in parallel editing. Run them
alongside the Assistant integration tests below.

Build the Kotlin SDK and verify the Assistant integration. Use a disposable
emulator for the device checks. The instrumentation test uses a sanitized
Calendar run snapshot as an Android test asset. It drives synthetic requests
through the real client and Compose UI. It does not use production credentials.

```powershell
.\gradlew.bat :sdk:code:test :sdk:code:publishPilotPublicationToPilotRepository
.\gradlew.bat :core:network:testDebugUnitTest --tests "*AssistantCodeTest" :feature:code:testDebugUnitTest
.\gradlew.bat :feature:code:connectedDebugAndroidTest
.\gradlew.bat :core:notifications:testDebugUnitTest :app:testDevelopmentDebugUnitTest --tests "*CodeRouteTest"
```

The notification tests use synthetic data messages. They check redaction,
invalid links, stale or archived alerts, account access and task state.
The Compose tests cover navigation from an authorized notification and
recent routine history. To check the push channel itself, use a configured
test Firebase installation, verify the generic alert after a Code review,
then verify it cannot reopen the task after switching accounts.

For Android's system notification and tap handling without Firebase, install
the development debug APK and its Android test APK on a disposable emulator.
Run `InsightNotificationEntryTest` with `-e gaiaNotificationFixture true`.
This grants notification permission to the disposable app. The Code cases
post a local data message twice, open the single notification from the shade,
and recreate the activity. They verify one read and one navigation, restore
the selected review, and reject a different account or a changed task.

Verify independent dependency resolution with a fresh consumer outside the
checkout. The Gradle wrapper launches the build, and the sample resolves
`com.gaiaframework:gaia-code-sdk:0.1.0-local` only from the file repository.

`CodeClientTest` rejects task replies that change the selected target or
lose a known target. Legacy sessions can still omit it. The suite also
covers optional routine references and queued instructions
on session snapshots. Linked task clients use these fields to prevent a
second turn on an occupied task and to keep routine runs out of handoff
destinations. Older responses without either field remain readable.
It also checks the link and unlink payloads and rejects saved check IDs
when the task, version or review revision no longer matches.

`SessionBrowserTest` checks search across all six session fields and verifies
project filters, archive rules, pinning and row order with 10,000 synthetic
sessions. Run it with the standalone SDK from the Android checkout.

```powershell
.\gradlew.bat -p sdk/code test --tests "*SessionBrowserTest"
```

`ManagedWorkspaceTest` verifies saved revision pairs, matching extension
commands, guest browser evidence, conflict markers and explicit merge saves
bound to both the reviewed file and the target branch tip. For approved
routines, a missing or failed prerequisite result must disable **Run once**
while history and schedule management remain available. Reopen the catalog
after the required checks pass.

`DebuggerTest` checks structured action payloads, runtime and path checks,
breakpoint limits and pause-state controls. `AdvancedDebuggerTest` checks that only
advertised adapters can launch, breakpoint conditions stay aligned with their
lines, paused selections refer to the current snapshot and browser clicks stay
within the guest viewport. `CodeClientTest` covers per-turn debugger consent,
rejection of consent with a queued prompt and optional browser evidence. No
runtime tools ship in the Assistant APK.
`RebaseTest` exercises successive
conflict previews, rejects stale target tips and excludes dirty or published
branches. The standalone Code app owns device tests for both workflows.
Use a disposable unpublished task for the live rebase preview and cancel
at the final confirmation.

```powershell
$repo = (Resolve-Path sdk/code/build/repository).Path
$sample = Join-Path $env:TEMP ("gaia-code-consumer-" + [Guid]::NewGuid())
Copy-Item samples/code-consumer -Destination $sample -Recurse
.\gradlew.bat -p $sample "-PpilotRepo=$repo" run
```

The sample's in-memory login exercises transport ownership, creating a task,
reconnecting from a second client and issuing a second turn. It does not
authenticate against a live identity provider. Never reuse an Assistant token
for a separate Code app.

The optional live test uses an explicitly selected disposable emulator whose
AVD name starts with `GaiaCode`. Build the instrumentation APK first. Supply
a local, untracked QA JSON file outside this checkout with `endpoint` set to
`http://127.0.0.1:24562/api/v1`, a disposable Code-scoped `token`, and a
`sessionId` that is ready for review. Keep the token off the command line.
The Node.js 24 helper opens a temporary ADB reverse socket, filters the session
and project lists, drops linked check requests and check batches, and forwards
requests to that one session with the credential kept on the host.
It accepts no publication requests. The first command after assembly is
read-only. The last adds a review comment and reruns checks once.

```powershell
.\gradlew.bat :feature:code:assembleDebugAndroidTest
node scripts/code/device-smoke.ts emulator-5582 ../android-qa.json
node scripts/code/device-smoke.ts emulator-5582 ../android-qa.json --mutate
```

To test the host helper’s access rules without ADB, a server or credentials,
run `node --test scripts/code/session-bridge.test.ts`. Node runs these
TypeScript modules directly. `scripts/code/package.json` selects ESM for
these scripts. They use only built-in modules and need no install step.

For a server test, sign in to an approved pilot server and open **More → Code
preview**. Check the target branch and host, then create a task. Close and
reopen the app while the task runs. Reopen the session, review the diff and
check output, send a follow-up and stop it. Sign out and verify no prior details
appear in a second account. A server without Code must retain the normal More
menu and all other Assistant workflows.

## Agent Teams

Run `:core:network:testDebugUnitTest` and `:feature:chats:testDebugUnitTest`,
as well as `:feature:tasks:testDebugUnitTest`. Run `AgentTeamAcceptanceTest`
and `TeamCoordinationAcceptanceTest` in the chats instrumentation suite.
The API 26 pull request job includes both classes.

On a server advertising coordination version 1, open **Create → Agent Teams**
and save a task plan with dependencies. Pin it to an agent step in a workflow.
Confirm that editing the team requires choosing the new revision explicitly.
Export and reimport the template. Pick the destination project and saved
team by name. Changing projects must reset both team fields, keep unrelated
replacement values, and require choosing a valid revision again.
Check the dependency map, peer replies and workspace history. A review must
reject incomplete evidence and must exclude artifacts from earlier attempts.

On a server with coordination version 2, edit the team from a project chat.
Add two tool-capable fallback models, reorder them, limit the team to the
project and enable **Reuse project knowledge**. Save and reopen to verify
the order and scope. Removing the project restriction must clear consent.
Confirm a subsequent run of the same project team shows only accepted
findings from successful runs in **Workspace → Project knowledge**, with
the source run and linked artifact version. In Hybrid or Automatic mode,
check that a transient provider
failure before any action records the actual model and fallback reason
on the attempt. Confirm other projects do not expose that team.

Give two tasks shared read access to the same resource and a third
exclusive access. Both readers may run together. The writer must wait
until both release their locks, including across runtimes and renewals.
The editor must reject entering one name in both lists on a single task.
A version 1 server must keep task editing and workflow selection, without
the new permission, shared read controls or fallback model pickers.

For provider testing, use a disposable chat with Agent Teams enabled on the
server. Select **Agent delegation** in chat settings, choose **Agent Teams**,
and create a saved team with two assistant roles.
Open **Agent Team** from the chat or the subagent inspector in a Live call.
Check that **Plan** shows why a dependent task waits, that **Agents** opens
the selected attempt and that
**Activity** shows ordered decisions and peer messages. An acceptance
decision must leave unrelated tool approvals untouched. Switch accounts and
confirm that the previous owner's plan is unavailable. Repeat with Teams
disabled and check ordinary delegation.

Repeat with a saved assistant and a new Live call. A missing, disabled or
unreachable team catalog must leave standard delegation usable. On a server
with Teams enabled, choose a preset and confirm its saved roles appear on the
next call. Verify a second preset with a removed assistant prompts for a
replacement. In the editor, simulate a lost save response, retry, and confirm
the team is created only once.

In an active team run with no workers, open **Agent Team** and select
**Start a plan**. Enter the objective, first role, instructions and criteria.
If the lead creates a plan first, check that its tasks are preserved.

For a follow-up, select two prerequisites and a fresh worker. Confirm that
editing a blocked task excludes itself and its dependents, and that the
combined dependency count stays within the server limit. Verify a result
with multiple findings. Select a file from the exact child result. Add a ready
file from another page of the Media Library, then remove it and check that
the result stays selected. Processing files should be hidden. In Activity,
open an earlier attempt for a reused worker and check that a pending approval
from a newer attempt cannot be granted there. Peer messages require two
active assignments with messaging enabled. Tap the peer message count on
the plan and verify that it opens Activity. If the connection drops while
saving, the retry action should appear only on the affected plan.

To replay responses from a disposable provider run in the Kotlin decoder, set
`GAIA_ANDROID_TEAM_FIXTURE` to the absolute path of a local JSON array and run
`:core:network:testDebugUnitTest --tests "*AgentTeamsClientTest"` with
`--rerun-tasks`. Each sample contains the raw `board`, its first accepted
`task` and a complete `events` page, all from the same completed run. Keep
fixtures outside the repository and exclude credentials or personal data.
The replay test skips when the variable is unset.

Compilation is not feature acceptance. Pull requests should say which checks ran:
automated tests, emulator or device tests, and any live checks against a
development server.

## Local checks

Run `IntegrationExportFilesTest`, `PrivateMediaExportsTest` and `SpeechAudioTest`
to check expired grants, failed cleanup, cancellation and retrying a deletion.
A failed delete of an existing saved clip must preserve its history entry.
Deleting a missing clip should still remove its stale entry. Verify the layer
editor with `MediaStudioAcceptanceTest` after changing its embedded styles or
script. The content security policy hashes must match the inline blocks.

Set `JAVA_HOME` to a JDK 21+ installation and `ANDROID_HOME` to the Android SDK,
then run the same gates as the required CI job:

```powershell
.\gradlew.bat verifyModuleBoundaries ktlintCheck detekt :app:lintDevelopmentDebug testDebugUnitTest :app:compileDevelopmentDebugAndroidTestKotlin :benchmark:compileBenchmarkReleaseKotlin
```

The Ktlint Gradle tasks don't discover AGP 9's built-in Kotlin sources, so CI also
runs ktlint directly on the Kotlin files changed since the base commit:

```powershell
.\gradlew.bat -I scripts/changed-sources-ktlint.init.gradle "-PchangedSourcesLintBase=origin/develop" changedSourcesLint
```

Use `changedSourcesFormat` with the same arguments to fix those files.

To check the APKs CI builds:

```powershell
.\gradlew.bat :app:assembleDevelopmentDebug :app:assembleProductionRelease
bash scripts/ci/verify-proto-r8-contract.sh
```

Production assembly needs syntactically valid Firebase public-app values even when
the APK is unsigned. CI and the release workflow supply non-routable placeholders;
see [release](release.md#building-a-release-apk-yourself).

## Instrumented tests

### Signed-in client contracts

Run `NativeClientContractsTest` with `nativeContractsBridge` set to an explicitly
reversed disposable `NativeAcceptanceConnection` loopback bridge and
`nativeContractsModel` set to a configured chat model ID. It reads account,
device, activity, notification, integration and media catalogs. It also
creates one empty chat, verifies policy changes and deletes it in a finally
block. The test saves instructions and clears them with an empty string
through the conversation repository. It reads back the chat after each
update to check the title, model, generation settings, Fresh and work
updates. Use a synthetic account with the corresponding capabilities enabled.
It never sends a prompt, places a call or starts a device operation.

### Conversation continuity

Run `ConversationContinuityPresentationTest`, `ConversationOrganizationTest`
and `ChatScrollPresentationTest` with the development instrumentation runner.
The first fixture checks the pin menu and restored section state, an
anchored history window, jump to latest, source previews at standard
and doubled font sizes, and Fresh isolation.
Pass `-e continuityScreenshots true` to capture synthetic examples in the
debug app cache as `continuity-*.png`. These fixtures use controlled state.
They do not authenticate to a hosted server or connect to a voice provider.

For the opt-in server case, configure a local disposable fixture with an
unpinned **Android testing** chat and an **Atlas release journal** chat
containing exactly 100,000 messages. Pass a private reverse-forwarded
`NativeAcceptanceConnection` bridge URL as `continuityBridge` and the
stable message ID for sequence 50,000 as `continuityAnchor`. Allow only
the conversation list, the journal’s page route and pin changes for the
Android test chat. This case confirms the pin through a fresh list, reads
older, newer and anchored pages, then restores the unpinned state. It
does not send a message or mark the journal read. Remove the port
reverse and dispose of the fixture session afterward.

For shared-device verification, run only
`ConversationContinuityPresentationTest#sharedServerReleaseChats`.
Pass `continuitySharedBridge` and `pinnedRelease` (true or false).
It reads the signed-in conversation list, searches for the two “Release”
rows and checks their grouping without mutating the account.

For the reverse direction, use `CrossDeviceContinuityTest` with a private
`crossDeviceBridge` session on a disposable loopback server. Select each
step explicitly through `crossDeviceStep`. The **send** and **recall** steps can incur
provider charges. Never run these steps against a retained account.

1. `create` makes one ordinary, unpinned Launch chat. Read the resulting ID
   from the debug app cache file `cross-device-create.json`.
2. Populate that chat with 49,998 synthetic messages outside Android.
   Pass the ID as `androidId` and run `send` once. The test checks the
   sequence and scope, sends a single Windows launch decision with no
   tools, waits for the answer and reads back the last page.
3. Add `shortId` for a nonempty chat with up to 50 messages. Run `time`
   for alternating reads. `cross-device-time.json` contains the first
   request and ten subsequent samples per conversation in microseconds.
   These measure SDK page retrieval and decoding, excluding rendering.
4. Reuse `sharedServerReleaseChats` with `sharedTitle=Launch`, both IDs,
   the bridge and the expected pin state of the short chat. The fixture
   checks both ordinary IDs, plus any same-title project or Fresh rows.
   Use `showSharedHistory` with `historyBridge`, `androidId` and
   `midpointId` for message 25,000. This opens the original turn and
   jumps to the latest page without marking either read.

To check cross-language retrieval, seed an ordinary English conversation
where the user first picks teal for winter workshop badges, then changes
the decision to violet. Pass the conversation as `ownerChatId` and the
correction as `ownerMessageId`. Run the `recall` step to ask in Spanish from
a new chat with only the three read-only conversation tools enabled.
The test checks for violet and requires the correction as the only source.
The new chat ID is in `cross-device-recall.json` in the debug app cache.

Use `ConversationEvidenceAcceptanceTest#openOriginalOwnerStatement` to
check a source on the latest page of an ordinary synthetic chat after a
voice or multilingual exchange. Pass the disposable loopback bridge as
`evidenceBridge`, the answering chat as `answerChatId`, and the original
owner statement as `ownerChatId`, `ownerMessageId` and `ownerSequence`.
The latest assistant reply is checked by default. To check an earlier
reply on the same page, supply its precise `answerMessageId`.
Supply all expected statement IDs in `expectedMessageIds` separated by
commas to reject missing, duplicated or unrelated links in that answer.
The test expands the source list, taps the matching citation, verifies the
owner statement through the server's scoped preview and returns to the
answer. Repeat for each expected statement. Set `dark=true` for dark mode.
Enable `continuityScreenshots=true` only for synthetic data. Pull the
`evidence-answer.png` and `evidence-preview.png` files from the debug
app cache, then remove them.

The separately opted-in `NativeVoiceContinuityTest` can incur provider
charges. Use a disposable loopback server, an isolated test account and
synthetic inputs only. Supply `continuityVoiceBridge`,
`nativeVoiceInterruption=true` and a configured `nativeVoiceModelId`
whose preferred transport is WebSocket. Never grant microphone permission
for this fixture. It replaces the audio device with an in-memory sink and
disables the room transport. The call still uses the app’s Voice screen,
voice engine, socket protocol and session repository.

The private bridge supplies the ordinary `NativeAcceptanceConnection`
session, a conversation UUID at `GET /conversation`, and two mono 24 kHz
PCM16LE utterances at `GET /pcm` and `GET /continue`. The first is at
most ten seconds. Return empty bytes for the second to run one turn.
Each turn must produce new, final caller and assistant captions as well
as speech output. Previous captions cannot satisfy the next turn.
For multi-turn retrieval, set `firstAnswerTerms` to comma-separated
synthetic terms expected in the first spoken answer. This waits for
finalized assistant captions containing all the terms before the second
utterance, so an acknowledgement alone cannot trigger an interruption.
It receives the two raw replies at `POST /response1` and `/response2`,
synthetic screen captures at `/screen1` and `/screen2`, and numeric
call diagnostics at `/result`. Transcribe the replies independently,
check the authorized retrieval trace, and compare the two topics with
the seeded decision. Repeat in Fresh and with recall disabled. A passing
transport assertion alone cannot establish a grounded answer. Keep the
fixture path, credentials and media private. Revoke the temporary
session and remove the reverse ports after testing.

On a managed connection or turn timeout, inspect the test bridge's
`/result` or pull `cache/voice-continuity-failure.json` from the debug app
and remove that file afterwards. The failure report contains only phase,
connection state, timing and counts. Compare remaining input bytes,
nonzero frames accepted by the local socket, final caption counts and
output bytes for each turn. A local socket write alone cannot establish
provider receipt. The original assertion remains authoritative even when
the diagnostic upload fails. Run `NativeVoiceTurnDiagnosticsTest` without
a backend to check the counters and failure handling.

`ConversationContinuityContractTest` runs Retrofit against a loopback server
and checks pin requests, cursor encoding, preview scope and failure behavior.
`ConversationContinuityTest` traverses 100,000 generated rows in 50-message
pages and checks retention, stable IDs, read receipts, source isolation and
pin conflicts. On a disposable signed-in device also open an earlier message,
background and kill the app process, then resume the task from Recents.
Verify the same message is visible with the draft intact and the source
preview did not clear an unread badge.

Run the connected suite on an emulator or device you have selected, and the API 26
suite on the Gradle-managed `api26Phone` device:

```powershell
.\gradlew.bat :app:connectedDevelopmentDebugAndroidTest
.\gradlew.bat :app:api26PhoneDevelopmentDebugAndroidTest
.\gradlew.bat :core:ui:connectedDebugAndroidTest
```

To run one class, add
`'-Pandroid.testInstrumentationRunnerArguments.class=com.gaiaframework.gaia.TasksPresentationTest'`.
When you call `adb` directly, pass `-s <serial>` so tests never run on a device you
didn't choose. Install with `adb install -r` to keep existing app data.

Device coverage targets API 26 and API 37 phones and API 37 tablets. Check process
recreation, App Links, hosted sign-in, token refresh and revocation, offline recovery,
streaming interruption and recovery, notification routing, camera and photo
permissions, the microphone foreground service, light and dark dynamic themes, large
fonts, TalkBack, keyboard insets, rotation and widget actions.

`NativeImageMediaAcceptanceTest#systemShareDeliversOriginalBytesToSeparateTestApp`
shares a WebP through the Android Sharesheet. On a tablet or Android 17 phone,
the first row may contain only suggested apps. The test expands the sheet when
needed, selects the receiver in the separate test APK, and verifies a fresh
receipt with the original MIME type and SHA-256 digest. A chooser preview alone
doesn't verify that the receiving app can read the image.

`NativeRunRecoveryAcceptanceTest` exercises a paused chat run after its event stream closes.
The fixture acknowledges cancellation, then reports a terminal status through the HTTP API.
The chat must reopen the composer and keep the partial response without sending a second cancellation.

### Run inspector

`NativeRunInspectionTest#inspectTeamRunFromConversation` opens a team through
conversation inspection, checks multiple prerequisites, repeated reviews,
pre-assignment decisions, usage by worker, task and revision, allowances,
peer retrieval and the worker timeline. It opens the
original child despite a later revision, navigates back and checks the
repository's sanitized evaluation JSON. The default uses an isolated HTTP
fixture. Run the same test with `teamInspectionBridge` and
`teamInspectionConversation` for read-only checks against a disposable
loopback bridge. Supply `teamInspectionTask` and `teamInspectionAttempt`
for a retained child on the first team turn (defaults `draft` and `1`).
Supply `teamInspectionReviewTask` to open an accepted task with review history.
Only use `nativeScreenshotPrefix` with synthetic data on a disposable
emulator. Check both compact and wide layouts.

`TeamInspectionTransportTest` compares conversation, parent, child and
evaluation responses using the Android Retrofit interface. It runs against
the same offline fixture by default. For a direct read-only check, reverse
an isolated loopback port serving just those four GET requests. Supply
`teamInspectionPort`, `teamInspectionConversation` and `teamInspectionRun`.
Use a completed synthetic turn with its first child retained. No account
credentials are sent by this test.

`NativeRunInspectionTest` uses a local HTTP fixture by default. Check both the
phone sheet and the two-pane dialog at 840 dp or wider. For a live check, supply
`runInspectionBridge` pointing at a disposable reversed loopback acceptance
bridge. The test posts one synthetic message and feedback. Use only an isolated
account and synthetic model. Pass a saved fixture ID in
`runInspectionConversation` to inspect existing history without generating a
reply or rating it. Set `runInspectionApproval` to `synthetic_check` only
when using the synthetic model with its matching no-argument test tool. For a
manual check of Android's file picker, set `runInspectionExport` to `true` and
choose a local destination on a disposable emulator within one minute.

The default fixture also tests **Inspect conversation**, older and newer pages,
drilling into a turn, expanding **Versions** and returning to the same list.
For the live variant add `-e inspectConversation true` when the test server
offers conversation inspection and the synthetic turn has revision metadata.
Verify per-page totals against the inspection endpoint. Coverage tests use
a monotonic clock and synthetic events, including abandoned sends, replayed
approval prompts, delayed render after a starts-only batch, missing playout
and a full buffer. Verify that no identifiers appear in telemetry and that
legacy servers receive the original payload.

Client timing tests use a monotonic clock. Check that initial visible chat
activity, text and terminal reply are measured from send, and approval display
from challenge reception. Approval resumption ends on observed progress, an
active or completed recovery snapshot, or the next distinct approval request.
Redelivery of the same challenge does not count as progress.
Catch-up measures recovery to local state reconciliation. Foreground draws are
required for display measurements. PCM playback is the first observed playback
head crossing a nonzero sample after queueing, including polling latency. It is
not proof of audible output. No substitute is reported for an unobserved
playback head, silent or discarded audio, or an RTC path without PCM evidence.

### Interactive answer acceptance

`InteractiveAnswerPresentationTest` exercises the transition from a running
tool to a checklist with diagnostics hidden. The offline cases also verify
checklist and choice states in **Text view**, recalculated chart values,
keyboard slider steps, two-value slider buttons, tab changes, table sort
direction and accordion state. Run them on a narrow
phone with enlarged text as well as a standard phone.

The live cases require synthetic data on an explicitly reversed loopback fixture.
Supply `answerBridgePort` and the conversation IDs `plannerChat`, `overflowChat`,
`controlsChat`, `chartChat` and `dashboardChat` to replay the fixtures named in
the tests. The bridge must expose only those histories and allow changes
only to the dedicated planner's private selections. Set `answerReadPanels=true`
to include read-only access to synthetic tasks, devices, media, workflows
and pending approvals. Keep credentials on the host.
`answerScreens=true` optionally captures synthetic views in the
development app's private cache.

The separate `livePersonalChatSend` case uses `answerSendPort` and
`answerModel` with the existing native acceptance session bridge. It creates
one personal chat and sends a short checklist request. This calls a real
provider and should use a disposable QA account. It does not send suggested
follow-ups, approve tools or schedule reminders.

### Managed voice models

Run `VoiceSetupPresentationTest` with normal and enlarged text. With only an Azure Live catalog, verify that a regular call is available while translation explains that OpenAI Realtime is unavailable. Without a model, no call should request microphone access. In **Advanced call options**, enter a conversation ID to enable the inline call. Clearing the ID should disable it again. Add `-e gaiaVoiceScreenshots true` to save synthetic setup captures in the debug cache.

With **Provider default** selected for OpenAI, verify that both standalone and
inline calls show GPT Live 1.2 when offered. Save GPT Live 1.1 or Realtime,
reopen the app and verify that both call screens keep your choice.

The native Live acceptance tests pin `openai:gpt-live-1.1` for compatibility. Pass
`-e nativeVoiceModelId openai:gpt-live-1.2` or
`-e nativeVoiceModelId azure:gpt-live-1.1` alongside the existing disposable
fixture arguments. The test requires that exact configured catalog entry and stops
before placing a call if the requested provider is unavailable.

Run `LiveCameraAcceptanceTest` on a disposable emulator with synthetic rear
and front cameras. Add `-e liveCameraFixture true` to check frame capture,
switching cameras and stopping on pause or reconnect without a provider call.
Check both portrait and landscape. Confirm that Back and **Stop sharing** return
to the same voice call, that mute and speaker toggles leave the preview visible,
and that **End call** also turns off the camera.
The synthetic streaming test reports preview and H.264 frame counts over four
seconds under the `GaiaCameraFixture` tag. It requests 30 fps by default.
Repeat with `-e cameraFps 60` to test rate negotiation. GPT Live 1.2 requires
H.264, so a missing encoder must stop sharing without sending JPEGs. For codec
inspection on a synthetic emulator only, add `-e exportSyntheticAvc true`
to write the test clip to `cache/test-camera.h264` in the debug app.
Switching between GPT Live 1.2 and 1.1 should update the camera hint before a call.

For a paid WebSocket camera check, launch that emulator with
`-camera-back imagefile:<path>` pointing to a synthetic test card. Verify
the preview before testing. Run `NativeVoiceCameraAcceptanceTest` with
`nativeVoiceBridge` set to the disposable loopback bridge,
`-e nativeVoiceModelId openai:gpt-live-1.2 -e nativeVoiceInterruption true`
and `-e nativeVoiceCameraMarker blue` for a blue object. The synthetic caller
should ask about the object's color without naming it. The test waits for
two video frames before speaking and checks that frames stop after opt-out.

Run `NativeVoiceCadenceAcceptanceTest` before a paid Live test. Pass
`-e nativeVoiceCadenceBridge http://127.0.0.1:<port>` to an isolated loopback
fixture serving synthetic 24 kHz mono PCM16 at `GET /pcm` and accepting metrics
at `POST /result`. This check opens no provider connection. It verifies the
utterance plays once, restart does not replay it, capture age stays below
200 ms, and successive frames remain at least 37 ms apart. A failure here
indicates a local timing or audio issue, even if provider checks also fail.

Android Realtime uses GAIA's WebSocket gateway. Managed Live can use GAIA's
WebSocket or a configured LiveKit room. A passing LiveKit test establishes
the managed media path only.

For a WebSocket call, run `NativeVoiceGoalRecoveryTest` with
`-e nativeVoiceGoalBridge http://127.0.0.1:<port>` and
`-e nativeVoiceInterruption true`. Use a disposable account with two active
goals, Android first and Windows second. Leave CI status unknown for both.
Reverse the bridge and isolated
backend ports to the emulator. Serve a temporary in-memory login at
`GET /session` and an existing quiet conversation UUID at `GET /conversation`.
Provide three raw 24 kHz mono PCM16 clips at `GET /pcm` (ask for the two
goals in deadline order), `GET /clarify` (ask whether the Android checks
passed) and `GET /resume` (ask to continue). Accept metrics at `POST /result`.
The test uses the app's actual capture timing, voice settings and session,
limits the call to the read-only situation tool and checks that resuming
reaches Windows without a second lookup. Verify the answer against the
fixture evidence separately. Avoid running builds during the call, and
remove both reverse mappings when it finishes.

For a spoken lookup and recovery check, use an isolated emulator and a
disposable managed Live catalog with WebRTC preferred and WebSocket fallback
disabled. Reverse the signaling and acceptance bridge ports, and verify that
the advertised LiveKit media address is reachable from the emulator. Run
`NativeVoiceRtcLookupTest` with the model argument above and these additional
instrumentation arguments.

```text
-e nativeVoiceRtcLookupBridge http://127.0.0.1:<port>
-e nativeVoiceInterruption true
-e nativeVoiceSyntheticCapture true
```

The disposable bridge serves the usual isolated `/session` and `/pcm` fixtures.
`GET /work` returns just the UUID of a new regular conversation for the same
owner. Seed one active tracking assignment with a unique name and a manual
step waiting for confirmation. The synthetic speech should ask Find Work which
step needs confirmation. The test injects PCM through the official SDK capture
callback, reconnects the same call, asks for a second spoken phrase and hangs
up. Check the host for the exact assignment ID, unchanged revision and steps,
a new media generation and a closed session. Independently transcribe
`cache/native-rtc-synthetic-input.wav` and `cache/native-rtc-output.wav`
from the test application. Confirm both answers and inspect
`cache/native-rtc-output.json` for truncation. The SDK audio callbacks do
not prove physical speaker output.

Repeat with `-e nativeVoiceFreshLookup true` and the same synthetic speech.
Have the bridge return the UUID of a new Fresh conversation from
`GET /work?fresh=true`. Check the server for zero work lookups during this
call, and verify the response contains no private step details or status.

Use a test catalog with OpenAI and Azure entries for the same model name.
Select Azure in both the call setup and the chat call picker. Confirm that
`azure:gpt-live-1.1` uses the server's Live protocol version 1 and `/live`.
Repeat with the legacy Realtime provider endpoint unavailable. A compatible,
configured Live model remains selectable. Translation still requires a supported
OpenAI provider. A Live call must preserve existing Realtime preferences.
`VoiceViewModelTest` and `ChatVoiceDefaultsTest` exercise these decisions locally.
They do not establish deployment availability or validate an Azure credential.

### Activity planning

On servers supporting **Activity → Planning preferences**, save a change in one destination and reload it. Confirm that another destination has its own preferences. Inspect the outcome counts when available. Choose an active Insights goal when creating an objective and confirm that its milestones stay independent. Check that a recommendation stages a draft and asks before replacing an existing draft.

In **Routines & learning**, save a completed assignment, edit its name and defaults, disable and re-enable it, then restore an earlier version. Override a value for a single use. Confirm the saved version stays unchanged and missing parameters fall back to manual review. No permission should carry over to the proposal. With an older server, check that the original **Use routine** flow remains available.

Run `ActivityPlanningTest#invalidPasteNeverStagesThePreviousRoutineTarget` to verify that an oversized replacement stays visible and disables staging. In a routine with a date input, check a valid leap day with seconds and an explicit offset such as `2028-02-29T13:00:00-05:00`. The editor should reject an invalid calendar date, missing seconds or a missing offset, and leave blank inputs available for manual review.

Run `ActivityPlanningTest#planningLimitsAndOutcomesAreIndependentOfPermissions` on a narrow phone with enlarged text. Check the planning limit, separate confirmation and verification counts, and discarding edits without a write. In `ActivityReviewTest`, the prominent review button should open a decision page with the same scope, revision and separate final authorization.

Run `InsightSituationTest#reviewChangedEvidenceBindsTheNewRevision` on the selected emulators. The test changes the relationship label and verifies the evidence revision in the request. Run `inspectConfirmExcludeAndRestoreLink` for the legacy server path. The live `isolatedOwnerPlansAndReviewsThenReusesAnOutcome` case also verifies planning settings and routine revision restoration when available.

Run `InsightNotificationEntryTest` with permission to post notifications in a
disposable emulator. Use `-e gaiaNotificationFixture true` to grant this permission
on an Android 13+ emulator for the rest of the install.
Its assignment test injects data-only FCM messages locally,
including a duplicate and distinct IDs with colliding hashes. Verify generic
text, separate posts, one-shot routing and one read under the restored account.
It does not contact Firebase or register a device.

Run `ActivityPlanningTest#incompleteAndConcurrentBriefingsCannotAdvanceTheCheckpoint`
on API 26 and API 37. The loopback fixture advances its clock by 48 hours, returns
a partial briefing, then races the review with a newer decision. The test checks
that only one mutation reaches the server and that the newer item appears.
Run `failedRefreshPreservesEditsAndRetriesOnlyTheRead` in the same class
to check recovery when a refresh fails during editing. Also run
`changingDraftOnAnotherDeviceNeverRebasesUnsavedTextOrStartsWork` to simulate
a competing draft and its removal. The editor requires a choice before
dropping text and makes no write during recovery.

To verify a handoff, pass the opaque ID of a disposable assignment from another client as `gaiaSharedAssignment` to `isolatedSharedAssignmentOpensWithoutMutation`. Authorize only the matching read through the gateway. The test opens the assignment, checks the first step’s label and verifies that status, revision and evidence stay unchanged.

For `isolatedObjectiveReferencesTheSelectedInsightsGoal`, seed one active Personal Insights goal in the disposable account and pass `gaiaLinkedGoalFixture=true`. It verifies the exact linked ID and unchanged milestone counts. Use `gaiaActivityPort` with the same loopback gateway as below.

The original two `isolated` tests in that class require a disposable owner on an isolated
development backend. Pass `gaiaPlanningFixture=true` and `gaiaActivityPort` with
an explicitly selected emulator and an adb-reversed, loopback-only gateway.
The gateway attaches the disposable session on the host. It must permit the
Activity, project, assistant and delegation reads, the continuity mutations,
and starting and manually confirming only proposals created by the test.
The test edits a dependency and replaces that check with a manual step before
starting, then verifies a saved routine, lesson and ongoing objective. On a
planning-capable backend it also checks unsaved preferences, compact routine
details, edit/refresh, and restoring a prior version. Form data lives in the
session ViewModel during rotation and is not restored after process death.
With just one saved routine, pass `gaiaRoutineExecution` and its assignment ID to
`isolatedRoutineHistoryOpensTheExactReviewedAssignment` to check a read-only
handoff from recent history. Use a
clean owner without an existing staged plan.

`ActivityVoicePreviewTest` additionally requires an opt-in realtime host bridge
on `gaiaPreviewVoicePort`. The bridge serves a disposable conversation and tool
name at `/scenario`, synthetic PCM at `/synthetic`, and a websocket at `/voice`.
The bridge configures only the selected preview tool and forwards provider frames,
including the audio deltas or binary PCM and final response event. The test checks
tool completion, received post-tool audio, absence of tracking authority and the
unchanged shared checkpoint, staged plan, goals and routines. For `find_work`,
stage a disposable tracking-only assignment with a unique title and manual step
and ask about it in a new ordinary conversation. Include the expected
`work` object (`id`, `revision`, `status`) in `/scenario` to verify a unique
match against the tool result. Verify the returned assignment
revision and spoken status independently on the host. Audio bytes alone cannot
establish that the caller heard the correct answer.
This checks synthetic speech transport without using a microphone or speaker.

## Presentation fixtures

### Insights

Run `ChatWorkUpdatesTest` in `:feature:chats` for Fresh account defaults,
quiet drafts and a legacy server. The app instrumentation cases
`InsightContinuityTest.compareWithoutSavingAndRequestOneTimeWindow`,
`ActivityPlanningTest.adviceOnlyEditsTheReviewedDraft`,
`ActivityPlanningTest.savedDraftIdentifiesTheReviewedPlan`,
`ActivityPlanningTest.hiddenExampleDoesNotLeakOrDiscardTheDraft` and
`ActivityPlanningTest.routineAdviceCanBeDismissedWithoutSavingTheRoutine`
use loopback fixtures. They check request bodies and write counts.

Use `-e gaiaChatScreenshots true` in the chats test APK to capture the Fresh
and quiet selections. Pass `-e gaiaInsightScreenshots true` in the app test
APK for time, recommendation, scenario and comparison screens. Compose
dialog screenshots require API 28 or later. The tests still exercise the
controls on API 26. Use `-e gaiaActivityScreenshots true` and optionally
`-e gaiaDark true` for Activity evidence. All images use synthetic data
and are saved to the corresponding test target’s cache directory.

For `ContextualPlanningAcceptanceTest`, set `gaiaContextFixture=true` and
`gaiaActivityPort` to an isolated acceptance gateway on adb reverse. The gateway
keeps the disposable owner credential on the host. Enable planning and outcome
learning, seed an active Personal goal named **Android release** with a 12-minute
first step, no tracked dependency and another active goal with a later deadline.
Provide at least 20 minutes of current working time. The suite previews five
changes and checks that the untracked dependency cannot be simulated. It verifies
unchanged goal and draft revisions and creates and removes its own test chat.
It needs no physical microphone or model execution.

Run `InsightSetupTest` to check first use at normal and enlarged text sizes.
Opening setup must not enable checks. Choosing a source or topic must not
also grant delivery or model access. The test uses a loopback server and
can save synthetic screenshots with `-e gaiaInsightScreenshots true`.

Run `InsightSituationTest` on a phone and a tablet. It checks link review,
confirmation, exclusion, restoration, a preference question and the
investigation limit. Supply `-e gaiaInsightDark true` for the dark theme
and `-e gaiaInsightScreenshots true` for synthetic `situations-*.png`
screenshots in the development app cache. For the optional live test use
only a disposable emulator and isolated local owner with one active goal
and one suggested or available insight. Use the same private session setup
as the learning test below with `-e gaiaInsightSituationApi` instead of
`-e gaiaInsightLearningApi`. The test changes that link and restores it.
Discard the owner after testing as its history will include the changes.

For `InsightSituationTest#localOwnerReplansAndReviewsFeedback`, use
`-e gaiaHorizonApi` with the same private session setup. The disposable
account needs one active Personal goal with two pending manual milestones,
a target within six weeks, one confirmed commitment link, planning,
voice offers, outcome learning and the default Monday to Friday schedule in UTC.
The test removes Monday, changes Tuesday's start, copies it to selected
days and changes the zone to Asia/Tokyo on supported servers. It checks
that the saved schedule and account zone survive a refresh, restores
the original settings, marks and reopens a milestone,
checks that the schedule changes, follows evidence, rates and clears
feedback and changes and restores the spoken briefing setting.

`InsightBriefingTest` uses a loopback server and a synthetic active call.
It verifies that only the generic invitation plays before explicit consent,
including a final caller caption arriving after the assistant starts responding.
Pass `-e gaiaLocalSpeech true` on an emulator with an offline speech engine
to require Android playback callbacks for both the prompt and reply.
The JVM `BriefingConsentTest` uses virtual time to cover expiry, changed
captions, overlapping audio, decline and spoken acceptance.

Run `InsightReliabilityTest`, `InsightContinuityTest` and `InsightPushDeliveryTest`
on disposable emulators. These exercise priority edits, consent gates,
deadline protection, feedback, acknowledgment and current versus stale
notification IDs against a loopback server. Use `-e gaiaInsightScreenshots true`
for synthetic screenshots in the debug cache. Local FCM injection tests
Android handling after receipt. It does not test transport through Google.

For `InsightReliabilityAcceptanceTest`, set
`GAIA_ANDROID_INSIGHTS_RELIABILITY_FIXTURE` to a local JSON descriptor with
`GAIA_INSIGHTS_FIXTURE_API` and `GAIA_INSIGHTS_FIXTURE_TOKEN`. Use only a
disposable loopback owner with Insights on and one active Personal commitment
eligible for protection. The test restores account preferences and leaves
that synthetic commitment acknowledged. To verify accepting, restoring and
dismissing a ranking rule, set `GAIA_ANDROID_INSIGHTS_RANKING_FIXTURE` to a
second disposable owner descriptor with exactly two active Personal commitments.
This test leaves synthetic outcome history. For
`GAIA_ANDROID_INSIGHTS_LEARNING_FIXTURE`, use a separate owner with at
least three active Personal commitments from the same source, no prior
feedback and no scheduled briefing. The test checks snooze-based suggestions,
applies and reverses a briefing rule, clears the test owner’s feedback,
undoes the snoozes and restores preferences. These host tests read
descriptors locally. Never transfer them to the emulator.

For the optional native test
`InsightReliabilityTest#localOwnerReviewsAndRevokesAdaptiveControls`, use a
disposable emulator, the development debug variant and an isolated loopback
test owner. Enable personalization, with planning and activity learning
initially off. Use `adb reverse` to map only that fixture port. Supply
`-e gaiaInsightLearningApi http://127.0.0.1:<port>/api/v1/` and place the
temporary synthetic owner session in the debug app’s private cache as
`gaia-insight-owner-<port>` via standard input to `run-as`. The test
consumes and removes it before making requests. Never use a personal or
hosted session, command-line credentials, shared storage or a physical
device. After the test, verify the cache file is gone, remove the port
mapping and discard the temporary owner and emulator.

Run `InsightPresentationTest` and `InsightPushDeliveryTest` on a selected
emulator to check evidence, preview confirmation and cancellation, snoozing,
source controls and private notification taps. Repeat with Android notification
permission denied. These tests use controlled local services.

With notification permission granted, run `InsightNotificationEntryTest` on
a disposable emulator. It posts synthetic data messages through the app’s
delivery code, clicks Android’s notification shade with no activity open and
again from Home, and sends a pending intent while the app is foregrounded.
It checks one navigation and one read per tap, activity recreation, account
and server changes, sign-out, disabled alerts and forged intents. Authentication
and Insights responses come from a loopback fixture. This exercises activity
startup inside instrumentation, without a real FCM token or push transport.

Run `InsightVisitPresentationTest` at phone and tablet widths. It checks
the three review groups, evidence, change history, explicit acknowledgement,
and quiet previews including paused accounts. With the optional instrumentation
argument `-e gaiaInsightScreenshots true`, these synthetic test screens are
captured in the debug app cache as `insights-*.png`.

Run the app's `InsightContinuityTest` on both emulator sizes to check
Goals & learning, automatic milestones, opt-ins, scoped feedback resets,
grouped briefings and investigation details. The corresponding feature
and data unit tests exercise stale revisions, withdrawn permissions and
request bodies. For `InsightContinuityAcceptanceTest`, point
`GAIA_ANDROID_INSIGHTS_CONTINUITY_FIXTURE` to a disposable loopback
fixture descriptor with Insights enabled. The test temporarily changes
smart catch-up, exercises a manual goal, checks stale edits and restores
the initial preference. Never copy the descriptor to the emulator.

Run `InsightDiscussionPresentationTest` on the same devices to check
preview cancellation, consent, explicit sending of edited text and the
daily model limit with both older and newer server fixtures. Run the
repository tests in `NetworkInsightDiscussionTest` for revision, grant,
destination, session and Fresh checks.

Run `InsightDateQuestionsTest` to verify the learned-memory and
Commitments prerequisites, explicit opt-in, permission withdrawal, and
that the preference stays separate from alerts. The loopback test
`updatesInlineDateQuestionsWithoutChangingDelivery` uses a disposable
fixture with both prerequisites granted and restores its initial choice.

Run `InsightControlsTest` on phone and tablet to exercise preview mode,
focus, identity permissions, reminder previews and older servers.
`ReminderOptionsTest` checks deadlines and daylight saving transitions.
For a dedicated loopback owner with an eligible timed commitment over
an hour away and a valid upcoming 9 AM option, set
`GAIA_ANDROID_INSIGHTS_TIMED_FIXTURE` to its fixture file and run
`./gradlew :core:data:testDebugUnitTest --tests "*InsightControlsAcceptanceTest" --rerun`.
This previews six times without execution and restores delivery settings.

For the live repository check, use a dedicated framework `Insights.local.mts`
fixture with its original observatory commitment. Set
`GAIA_ANDROID_INSIGHTS_FIXTURE` to the path of its local fixture file, then run
`./gradlew :core:data:testDebugUnitTest --tests "*InsightApiAcceptanceTest" --rerun`.
The host JVM test signs in a second owner session on the loopback fixture.
It checks the model budget and the private discussion preview. Only on
a disposable test owner, set `GAIA_ANDROID_INSIGHTS_DISCUSSION_SEND=1`
to additionally create one regular chat and send a synthetic text-only
message. This can consume provider tokens.
It uses Android's user-event socket, waits for replay to finish and checks
that marking updates reviewed sends a live, reason-only change to that session.
It then confirms the inbox stays unchanged, checks a private draft and
quiet preview, verifies snooze across sessions and restores the item to
active. Use a fresh fixture for each run since review acknowledgement persists.
The check skips without the fixture path. Keep disposable credentials out
of arguments, screenshots and logs.

### Other fixtures

Most Compose tests render real screens with controlled state and fake repositories.
They need no backend, credentials, microphone or audio. Examples:

- **Themes:** unit tests check contrast and the GAIA fallback colors for API 26-30;
  `ThemeContrastPresentationTest` checks text and surface pairs against the device's
  light and dark palettes.
- **Markdown and reasoning:** `MarkdownPresentationTest` and
  `ReasoningPresentationTest` cover formatting, streaming replacement, link routing,
  collapsed reasoning and restoration at large text.
- **Chats:** `ChatScrollPresentationTest` covers following a growing response,
  pausing while reading history and restoring the scroll position.
- **Sources:** `MessageSourcesPresentationTest` (in `core:ui`) and
  `SourceIconsPresentationTest` cover the View sources sheet, unsafe-link rejection
  and icon loading through an in-memory image response.
- **Notifications and refresh:** `NotificationActionsPresentationTest` and
  `ConversationRefreshPresentationTest`.
- **Settings and editors:** `SettingsSavePresentationTest`,
  `SettingsNavigationHostTest`, `ExpandedTextEditorTest`, `ChoicePickerTest` and
  `ChoicePickerWindowTest`.
- **Mobile tools:** `TranscriptionPresentationTest`, `CameraPresentationTest`,
  `CameraPermissionPresentationTest`, `ApiKeysPresentationTest`,
  `ConversationOrganizationTest`, `DevicePresentationTest` and
  `TasksPresentationTest`.

JVM tests cover API payloads, mapping, ownership, cancellation, late responses,
single-flight mutations and preservation of unknown server data.

### Writing UI tests

- Wait for Compose to become idle before an Espresso keyboard command that follows
  a Compose text action.
- Scope dialog keyboard and Back actions to `isDialog()` so they can't reach the
  Activity underneath.
- Don't replace exact assertions with sleeps, retries or looser checks.
- Tests that need a predictable keyboard select `DockedTestInputMethodService`, a
  docked IME declared only in the test APK. The test rule restores the original IME
  afterward. It doesn't stand in for checking a physical keyboard.

## Activity acceptance

Run `ActivityReviewTest` on an isolated emulator to exercise freeze and unfreeze,
review controls, concurrent revision changes and both themes. Synthetic cases
check a personal appointment, private patch review, feedback, daily audits,
daily limit reset and the handoff preference. Set
`-e gaiaActivityScreenshots true` to save the synthetic views in the debug app cache. For Activity planning fixtures, add `-e gaiaActivityFixedColors true` to inspect the GAIA fallback palette separately from Android dynamic colors.
`ActivityAcceptanceTest` checks trusted notification routing without a server.

The optional live case uses a disposable test account with delegation, explicit
context and reviewed actions enabled. Use the local authenticated acceptance
gateway with `adb reverse`. Set `-e gaiaActivityPort <port>` to its loopback port.
Never pass a session token in runner arguments. The gateway must authorize only the
test owner, Activity, assignments created in this run, project and assistant lists,
Insights continuity and, when reminders are enabled, the scheduled fixture tasks.
This test creates local assignment history, rejects duplicate and stale decisions,
checks a handoff, consumes or revokes one-time selections, replaces a paused plan
and cancels the temporary reminders. When `selectedReminders` is enabled, it also
verifies one-time preauthorization and duplicate request handling. It cannot
establish physical notification delivery.

To check an existing private patch in the local test account, pass the opaque
fixture assignment ID with the gaiaPreparedAssignment instrumentation argument.
The gateway must also allow GET for that exact ID. This read-only test opens the
patch viewer and verifies the copy control without touching the device clipboard.

For a release review without any GitHub writes, run `ActivityReviewTest` with the device-local fixture. It includes a private patch, a proposed publication, a single authorization and a stale-decision check. Check the full target, workflow risk and diff before authorizing any change on a connected server. The **Ask first** permission retains separate approval for each change. The optional **Authorize this release plan** permission applies once to the exact set of server-enabled actions. Pausing or freezing requires a new decision for subsequent changes. A verified patch in a completed assignment offers **Use in new plan** where supported. Check the linked assignment, step, destination and editable branch name. This starts an **Ask first** draft. If enabled, add a draft PR step by typing a target branch. The choice is optional and has no default target. Dependency preparation pins exact versions and can send package names and versions to the public npm registry. Review the server's capabilities before using private package names.

### Linked release steps and handoffs

In **Activity → Delegate**, choose an available permission and **Add release step**. Inspect the exact line before adding it to the draft. A merge in step 1 can supply the commit for a tag and draft release in steps 2 and 3. Use `@1` for the commit and `@3` for that draft when publishing. Each repository needs its own matching merge. Verify npm provenance with the package name, exact version, distribution tag and commit. Test a different repository and confirm the editor rejects the reference.

The per-assignment change limit accepts 0–16. Leaving it empty uses the number of planned writes. A smaller cap pauses before a change that would exceed it, even if the daily account limit allows more. Activity controls show owner-level delivery and outcome counts when supported.

`ActivityReviewTest.continueTrackingFromAnotherDevice` is opt-in through `gaiaActivityHandoffPort`. Use only a disposable local owner. Its loopback adapter exposes `GET /api/v1/test/handoff` with `disposable: true`, the tracking assignment’s `id`, `title` and one-use `code`. Restrict writes to claiming that code and stopping the exact personal tracking assignment. Keep codes and credentials out of logs and screenshots. Remove the port forward after testing.

### Local release router rehearsal

Use an isolated test server with simulated external operations and a disposable owner. Bind the fixture to loopback, forward only the Android emulator's selected test port and pass `gaiaSimulatedReleasePort` to `ActivityReviewTest`. These two optional tests approve changes in that fixture. Keep production credentials and real integrations out of the process.

- The fixture endpoint `GET /api/v1/test/release` must return `{"simulated":true,"pending":"<id>","release":"<id>"}`. This route belongs to the test adapter and must stay outside production servers. The adapter should forward only the local Activity API and reject commands outside the two fixture assignments.
- The pending assignment for `demo/consumer` uses **Ask first** with a prepared patch followed by a draft PR. The test reviews the private diff, approves each change separately and checks both results.
- The release assignment for the same fixture contains a merge, workflow dispatch and publication. The test authorizes the listed operations once and checks that all three finish with verified receipts.
- Use fresh fixture IDs on subsequent runs. Remove the port forward when finished.

## Opt-in live tests

Some instrumented tests run against a real development server and are skipped
unless you pass their argument with `-e`. Use a disposable development account
and the development APK, never production. The tests use the app's signed-in session
without exporting credentials, create uniquely named records and remove only those.
Provider calls can incur charges.

| Test | Argument | Checks |
| --- | --- | --- |
| `FeatureParityLiveAcceptanceTest` | `gaiaFeatureParityLive true` | Renaming, reasoning runs, device rules, API keys and camera discovery |
| `TranscriptionLiveAcceptanceTest` | `gaiaTranscriptionLive true` | File and live transcription with staged synthetic samples |
| `IntegrationDownloadLiveAcceptanceTest` | `gaiaIntegrationDownloadLive true` | Reading an unexpired integration download against a saved copy (`downloadPath`, `expectedBytes`, `expectedSha256`) |
| `CameraTransportAcceptanceTest` | `gaiaCameraBridge http://127.0.0.1:PORT` | Decoded frames from a synthetic LiveKit publisher through a loopback grant fixture |
| `ScheduledTasksAcceptanceTest` | `gaiaTasksBridge` | Reminder tasks through a disposable loopback fixture |
| `ScheduledTaskAiAcceptanceTest` | `gaiaTasksBridge`, plus `gaiaTasksAiLive true` for AI delivery | Recurrence round trips and AI task delivery |
| `NativeWebSourcesTalkBackTest` | `nativeWebSourcesTalkBack true` | TalkBack focus feedback for View sources, with TalkBack enabled on a disposable emulator |

Loopback fixtures must stay private, keep any test bearer in memory and point only at
disposable data. Development debug builds allow cleartext to the emulator host alias
`10.0.2.2` for these fixtures; see
[Android emulator networking](https://developer.android.com/studio/run/emulator-networking-address).
Restore any permission or accessibility setting a test asked you to change.

## Hosted CI

Android CI builds pushes to `feature/**`, `release/*`, `hotfix/*`, `develop`
and `main`. Pull requests targeting `develop`, `main`, `release/*` or
`hotfix/*` run against the merge revision, including contributions from
forks. CI uses placeholder Firebase values and the release workflow skips
fork branches and fork PRs.

If your fork only has `main`, fetch `develop` from the upstream repository
before branching. For local changed-source lint, pass
`-PchangedSourcesLintBase=upstream/develop` when that is the remote tracking
branch. CI reads the base commit directly from the pull request.

The required **Android CI** jobs are **Quality and tests** (source encoding, changed
Kotlin sources, module boundaries, Ktlint, Detekt, Android Lint, unit tests and test
compilation), **APK assembly** and **Emulator API 26**, which also runs the
`core:ui` instrumented tests. They need no secrets, so pull requests from forks run
the same checks.

The **Adaptive and baseline profile** workflow runs weekly or on demand. Both the
API 37 phone and API 36 Pixel Tablet jobs must pass alongside baseline-profile
generation. They run separately from pull request checks.

Each device runs two suites on separate fresh emulators. The standard suite
keeps notifications disabled and verifies both `InsightPushDeliveryTest` cases.
The fixtures suite grants notification permission, uses synthetic front and
rear cameras and exercises the stock keyboard. It requires all 13 tests for
notification entry, camera sharing, text selection and the Settings layout
to pass. Screenshot capture stays optional.

Run `pwsh -File scripts/ci/run-adaptive-tests.ps1 -Suite standard` or use
`-Suite fixtures` with the appropriate disposable emulator connected.
The script uses the same list to split the tests and checks JUnit reports
so a missing or skipped required case fails the job. No external accounts,
provider credentials or physical devices are needed.

Dependency review and CodeQL need GitHub Code Security on private repositories. They
run only when the repository variable `GAIA_CODE_SECURITY_ENABLED` is `true`. CodeQL
disables the Gradle build cache so a restored cache can't skip extraction.

## AI Companion

Use an isolated API 37 phone emulator with hardware acceleration and a current
Android System WebView. The Compose fixture in `core:ui` renders the same
packaged model used by the app. It uses synthetic call and task state, makes
no network requests, and does not need a microphone or a GAIA account.

Run `CompanionPreviewTest` for the settings toggle check. Pass the Android
instrumentation argument `capture=true` to require the WebGL ready signal and
save `settings.png`, `calling.png` and `calling-next.png` in the test package's
private files directory. Use `record=true` as well to hold the animated settings
view for 16 extra seconds during a local screen recording. Enable system
animations on this test emulator for the WebGL checks. With system animation
disabled, verify the static portrait separately.

For a signed-in smoke check, use a disposable account. Start a Live call,
turn on AI Companion, leave the page, and check mute, audio, return and hangup.
Repeat from a chat and verify the compact controls remain accessible without
showing the original transcript in a different chat. Translation and calls
without the companion should keep their previous navigation behavior. Test
text progress, approval, completion and opening a background task separately.
A settings preview or simulated call is not evidence of live voice delivery.

## Desk checks

The API 26 CI job runs the integrations test APK alongside the app and
shared UI suites. Its synthetic Desk tests run without provider credentials.

The offline unit tests exercise strict response decoding, a changed recipient,
redirects, immediate HTTP retries, versioned decisions, stale approvals,
failed refreshes and session replacement. Permission tests cover old servers
and removing the last Desk permission when reconnecting an account.
Run the Compose tests on your chosen emulator with
`:feature:integrations:assembleDebugAndroidTest`, install the test APK, then
use the feature runner with
`-e package com.gaiaframework.gaia.feature.integrations.desk`.
Repeat with larger system text, including 160% font size. The suite covers
thread switches, permission loss during confirmation, and the voice shortcut
when no structured proposal is available. Device picker tests use synthetic
cursor rows to check that only one selected email address can be added,
without reading the device address book.
The optional `deskScreenshots=true` records synthetic light/dark examples in
the test package cache. These images use the Desk body with a fake repository.
Real Desk windows prohibit screen capture.

The private briefing tests use a simulated mailbox. They check that no
schedule is created by opening the screen, only the selected mailbox and
timing are sent, partial counts are labelled, removal requires confirmation,
and a denied request or mismatched mailbox cannot be displayed as success.

Three separate, opt-in tests in the app test APK use the existing
`NativeAcceptanceConnection` disposable loopback contract. Use a fresh,
isolated backend and a session with no connected accounts or access to real
records. Reverse only the selected emulator ports. Keep credentials in memory
and restrict the fixture URL to a short-lived, unpredictable path. End the
session and remove the reverses after the test.

- `NativeDeskAcceptanceTest` takes `nativeDeskBridge`. Its bridge provides
  `GET session` with an access token, expiry and API base URL. The test
  revises a private contact with two addresses, a relationship and an important
  date, rejects stale approval and cancels an inert draft. It prepares a private
  Word document with a separate email suggestion, exports it, verifies the
  secondary address and attachment evidence together in a draft, and compares
  a separate revision to its source.
- `NativeDeskContactsTest` takes `nativeDeskContactsBridge` for a separate
  local fixture with one simulated Google and one simulated Microsoft account.
  It checks the combined grants and searches only the synthetic address books.
  Add `nativeDeskBriefings=true` when a schedule is already present on that
  fixture to read and validate its mailbox, timing and status.
  With both simulated mailboxes configured, add `nativeDeskMail=true` and
  `nativeDeskOutlookMessage` with the synthetic Outlook message ID. This
  checks email-to-draft revisions, cancellation, Gmail search and both
  provider link responses. Restrict the bridge to cancellation on provider
  proposals. The test never approves a send or opens an external account.
- `NativeVoiceDeskTest` takes `nativeVoiceDeskBridge`,
  `nativeVoiceInterruption=true` and `nativeVoiceModelId` for an available
  Live WebSocket model. The same bridge supplies a disposable conversation UUID
  at `GET conversation`, two mono PCM16 24 kHz synthetic turns at `GET pcm`
  and `GET continue`, and accepts `POST result` with test counters.
  Configure the conversation to allow only `prepare_desk_item`. The first
  turn asks for a private document called Cobalt containing a sentence about
  an orchid. The second says “Yes, go ahead.” The test verifies that the same
  proposal remains pending and cancels it with a separate decision. Use a
  synthetic, muted emulator with the first recording shorter than 10 seconds.
