# Live voice on Android

Live calls can be standalone or started from a conversation. Both use the same
native call owner. See the GAIA Framework's `docs/docs/core-concepts/live.md` for
the shared protocol and storage requirements.

## Tool handling

Choose **Muse Realtime Voice** in a chat or a standalone call on servers that
offer Meta. Search the voice picker by name or language. Muse uses audio without
camera sharing. Live models that advertise both modes also show **Tool handling**.
**Use default** inherits the assistant or server setting. Select **GAIA (client)**
or **Provider (Responses)** to override it for the call. Reconnecting uses the
original call's mode. Changing models clears the override.

Muse shows live captions for both speakers. Words can change as the call
continues. Only confirmed transcript entries are saved or used for spoken
decisions. Unfinished previews disappear when the call disconnects.

## Interruption and conversation privacy

Inline and standalone calls filter selected work, memory, identity and recall
tools when Fresh is active or the client cannot resolve the policy. Managed Live
also uses the conversation returned during setup. Spoken offers recheck the
current chat, delivery permission and silence interval. A cleared assistant
turn cannot start an offer. Changing
Fresh or work updates ends the active call for that conversation before the
setting is sent. A refreshed chat list that shows a changed policy also ends
the affected call. Starting another call requires a separate action.

Managed Live uses the ordered call, generation, epoch and caption revisions.
An interrupted caption can receive its final correction. Late partial fragments
cannot restart it. The session owns the unfinished explanation. Android never
resubmits a previous message, tool action or approval to continue speaking.

Realtime uses bounded nonblocking PCM playback. Where available, provider response
identifiers fence stale audio and transcripts. After interrupting an identified
turn, the client also ignores untagged audio until a new response starts.
A speech-start or response cancellation clears queued output. Playback
confirmation requires the current socket and a drained Android playback head.
Tool-only responses can proceed without a wait when there was no audio or
interruption. A 32-second timeout, focus loss or interruption cancels a
pending wait. The cancellation message is sent only if the
server advertised `playbackCancellation` for that wait. Disconnect drops the wait.
These checks establish device playback progress. They cannot establish audibility or
the exact word a caller heard. Untagged audio has only the transport ordering
guarantee. LiveKit room playout remains under the managed room transport.

## GPT Live 1.2

OpenAI calls default to **GPT Live 1.2** on supported servers unless you
have chosen a model or the server marks another Live model as the default.
You can still choose GPT Live 1.1 or Realtime. Azure defaults are unchanged.
Speak, type or attach images during a GPT Live 1.2 call.
Camera sharing starts off. The camera control is available with either tool
handling option when the server enables video. GPT Live 1.1 calls do not offer
camera sharing.

With **Provider (Responses)**, OpenAI may share up to eight sampled frames
per task with its reasoning model, including recent frames shortly after you
stop sharing. With **GAIA (client)**, camera frames are not automatically
included in delegated tasks. Attach an image if a task needs a specific view.
See [OpenAI's delegation guide](https://developers.openai.com/api/docs/guides/live-delegation).

## Gemini Live

Enable Google Live on your GAIA server, then open **Voice** or start a call from
a conversation. Choose **Gemini Live 1** for speech, typed messages and saved
images. **Gemini Live Duplex 1** lets you speak while GAIA talks. The call
composer and inline chat field hide during Duplex calls. Existing drafts remain
available after the call. Both models use the server’s voice list and default.
Choose your preferred model and voice in Settings.

The call shows separate, updating captions for each speaker. GAIA handles tasks,
tools and approvals through the same Activity controls as other Live calls. The
client requests client delegation for models that require it. It never sends
provider credentials or connects directly to a provider.

## Share a camera

When both the catalog and active session allow video, choose **Share camera**,
select a rear or front camera, then confirm and grant camera permission. The
full-screen viewfinder updates independently of the network. The front camera
preview mirrors your movements. GAIA sends the scene in its original orientation.
The latest caption, microphone, speaker, switch camera and end call controls
stay visible. In landscape, the controls move beside the viewfinder.
Long captions keep the latest words in view. If a task needs attention,
choose **Stop sharing to review** to turn off the camera and open Activity.
The call stays connected and sharing stays off until you choose it again.

When both the catalog and session advertise a positive `videoStreamFps`,
Android streams H.264 over the authenticated GAIA control connection. The
maximum rate is the lower of the two values, capped at 60 fps. The camera,
encoder and network can reduce the actual rate. A missed frame pauses the
stream until the next key frame so the receiver can decode it cleanly.

GPT Live 1.2 requires H.264. If the catalog and session disagree on streaming
support, the camera stays off. If encoding fails, Android stops sharing and
keeps the voice call connected. Only frame-based sessions such as Gemini Live
send up to one JPEG per second with a maximum long edge of 640 pixels.
Camera frames stay out of saved messages, the media library and Android storage.

Use the switch camera button to change cameras. Android stops the
current feed before you confirm the new lens. Canceling keeps both cameras off.
Tap **Stop sharing** or press Back to return to the audio call. Leaving the screen, pausing
the app, reconnecting or ending the call also stops sharing. Returning requires a
fresh opt-in. Muting the microphone does not stop video, and camera sharing does
not enable call recording. An unavailable camera leaves audio connected.

## Calls, Activity and recordings

When a completed task in **Call activity** cites another conversation, use
the **From** link to read the original turn. **Back to answer** closes the
preview without changing the active call. The preview never acknowledges the
source as read. Supported servers fetch a single result at its message ID.
Answer a topic clarification by speaking or typing as usual. A topic choice
does not confirm a pending action.

The server's model catalog decides whether a call uses WebSocket media, self-hosted
LiveKit or LiveKit Cloud. The authenticated GAIA socket is always the control
channel, and Android never connects directly to OpenAI. The app uses a fallback
route only when the backend advertises one. Other Realtime providers and
translation keep their existing paths.

### Read-only tracking requests

When a direct Realtime call is attached to a conversation, the voice screen or
inline chat can show an approval dialog for `control_tracking`. The dialog shows
the command, assignment ID and revision. Approve sends one decision on the same
socket. Reject declines that request. Neither choice grants permission to make
external changes. The server independently checks the account, conversation,
assignment revision and scope. Fresh chats cannot authorize tracking.

Only a single, complete request for start, pause, resume or stop is eligible.
Redacted arguments, mixed tool calls and stale connections are ineligible.
The app clears pending reviews when the call disconnects and never automatically
replays a decision. Check Activity for the result if the connection drops.
GPT-Live continues to use its Run approval flow.

### Live transport

The confirmed server must route WebSocket upgrades on `/live` at the API origin,
even when the REST API has a prefix such as `/api/v1`. The Android client checks
the scheme, host, port and exact socket path before sending credentials.

For WebSocket audio, a busy writer can resume within two 40 ms microphone frames.
Capture suspends with one frame while the existing queue drains. It releases the
call lock, so mute, end and reconnect stay responsive. A sustained backlog ends
the call with a connection error.

The WebSocket output reader normally hands audio straight to the player. If the
one-second playback queue fills, the reader allows up to 100 ms for the device
to drain it. It holds neither the call lock nor the device lock during this wait.
This budget is shared until the queue returns to half a second. Muting output,
interruption, call teardown and reconnect discard a waiting frame.
A sustained stall stops playback and asks you to start a new call. These limits
do not change LiveKit media transport.

A network gap of at least 400 ms can drain the speaker and leave the call late
after a catch-up burst. Android only recovers measured lost time after the
speaker resumes and at least 150 ms of continuous silent PCM16 has arrived.
Only small packets whose samples are all zero or one quantization step from zero
can be skipped. One sample outside this range preserves the whole packet.
Skipped samples count as discarded. Playback speed and the queue limit stay fixed.

Activity shows backend-owned tasks, exact approvals, clarification questions and
results. Opening or dismissing Activity doesn't restart audio or discard pending
decisions. Approval and rejection refer to the current request and its arguments.
Cancelling a task is separate from rejecting it and from ending the call. Ending a
call stops local audio, while accepted Runs and pending approvals stay recoverable.

Typed and image-only input appear as **You** captions after GAIA confirms the saved
message. Image-only input shows an attachment count. Repeated confirmations don't
duplicate or reorder a caption, and drafts clear when the command is acknowledged.
Replaying an original message uses the clip's identity and revision with a freshly
authorized media response. Partial and unavailable labels stay visible. Saved
playback is blocked during an active call so it can't feed back into the microphone.

Full-call recording needs separate consent and starts off for every new call. When
a call reconnects, the Ready payload restores an earlier opt-in for the same call;
the client doesn't send another recording command. Archives keep the microphone and
assistant channels separate; Media3 centers stereo recordings for listening without
changing saved or exported bytes. Replay uses Android's media volume. The hardware
volume keys and **Replay volume** control that stream only during playback, then
restore the previous routing. No automatic gain is applied. Collection playback
refreshes each segment URL, and export streams a ZIP to a document chosen through
the Storage Access Framework. Cancelling an export clears the incomplete document.

After hangup, Android continues checking the saved call every two seconds for
final captions, recording segments and links to dispatched tasks. Checks stop
once the call is closed or failed and those updates have settled. A rejected
session stops checks immediately. Three consecutive failed reads or 30 checks
in total also stop post-call refresh. These limits do not apply while the call
is active or reconnecting. The saved call can still be opened from history.

## Call layout

During a standalone call, status, duration, microphone and output mute, **End call**
and **Activity** stay visible while the supporting content scrolls. Status
distinguishes Connecting, Ready and Reconnecting. The mute controls use native icons
with spoken accessibility labels and a visible state summary. **End call** stays
reachable at large text sizes. The message field shows at most three lines while
keeping its full text, with **Attach images** and **Send** beside it. Conversation
calls reuse the same controls inside the conversation screen without opening another
media connection.

## Clarification answers

Sending an answer returns HTTP 202 after submission; that doesn't mean the held task
has resumed. The app keeps the answer pending until Run recovery shows the hold has
changed or reports a failure for that exact command. The optional
`voiceContext.answerFailure: { commandId }` field identifies the latest failed answer
to the current hold. A matching failure shows an explanation and allows a new
explicit answer; the app never resends the previous answer or runs the task itself.
Older backends without this field still work, but can't release the pending state
after a failed review.

## Replay errors

If Android can't prepare or play a saved recording, the playlist stops and shows
retry guidance. Tap **Play** to try again; the app doesn't skip the failed clip or
retry automatically. A late error from an earlier replay can't stop a newer one.

## Implementation boundaries

Network DTOs and codecs live in `core:network`; domain state and actions in
`core:model` and `core:domain`; network and media delivery in `core:data`; native
audio and lifecycle in `core:realtime`; and shared controls in `core:ui`. Feature
modules use these contracts and don't import the LiveKit SDK.

`VoiceSessionController` starts the microphone foreground service, which owns
`VoiceRuntime`. WebSocket capture and playback use bounded buffers and apply local
mute immediately. RTC calls use the official LiveKit Kotlin SDK at a sample rate the
device advertises, falling back to the SDK defaults. Recovery fences stale callbacks
and input, so a late warning can't revive an ended call or hide an unconfirmed input.

## Testing

`VoiceActivityUiTest` and the other voice presentation tests use fake call state and
need no backend or audio. End-to-end voice checks need a development server with a
configured Realtime provider and a disposable account. They're driven by the GAIA
Framework's live acceptance harness against development APKs. Counters and synthetic
input don't prove that speech is audible, so check the speaker, microphone and
Bluetooth on a physical device separately.

In the standalone Live acceptance test, pass `nativeVoiceModelId` with the
catalog ID and optionally `nativeVoiceToolHandling` with `client` or `responses`
to choose a mode through the same UI before connecting.

The microphone foreground service has an opt-in test build that writes to its own
output directory, so its generated Hilt components don't affect normal builds:

```powershell
.\gradlew.bat -PgaiaVoiceServiceAcceptance=true --no-configuration-cache :app:assembleDevelopmentDebug :app:assembleDevelopmentDebugAndroidTest
```

Its APKs are under `app/build-voice-service-acceptance/outputs/apk/`. Reinstall the
normal development APKs afterward.

`AdaptiveIdentityVoiceTest` runs on the normal development APKs. It needs the same
loopback acceptance bridge used by the native voice tests, serving a disposable
session at `/session` and synthetic 24 kHz mono PCM16LE caller audio at `/pcm`.
Create regular and Fresh chats in a dedicated project with identity learning on.
Run the test once for each chat with instrumentation arguments `nativeVoiceBridge`
and `gaiaIdentityVoiceChat`. The test verifies the caller turn arrived, then checks
the journal for evidence tied to that new turn. Give the worker time to process it.

For the realtime gateway, use `gaiaIdentityGatewayChat` instead and supply an
optional `gaiaIdentitySpeechMarker` from the end of the spoken fixture. After
logcat reports `GaiaIdentityGateway: Fixture microphone ready`, stream the PCM
into the emulator using its authenticated local `EmulatorController.injectAudio`
RPC. This path exercises Android's microphone capture and playback runtime.

## Optional AI Companion

When enabled for text chats, the companion occupies the run status position above the first visible part of the reply. After completion, the usual status and duration return there if run status is enabled. Long replies can scroll the companion out of view along with the start of the answer.

Open **Settings → AI Companion**. Changes are saved immediately on this device for
the current server and signed-in account. The master switch hides all companion
surfaces. Showing the character in new calls, text reactions, background updates
and personalization start off. The settings preview plays locally.

- Tap **AI Companion** during a call. Leave the voice page to use the compact
  in-app controls. The call continues through the existing microphone service.
  Open the call again to return to full controls. The overlay yields to the
  keyboard. Deleting the conversation that owns a minimized Live call ends
  capture, even when another chat is selected. If you delete that conversation
  on another device, Android stops capture when the deletion event arrives.
  Deleting a different chat leaves the call connected. Translation is a separate experience.
- Live calls can request AI reactions through the authenticated GAIA voice
  session. A new user turn can include up to four recent lines of up to 480
  UTF-16 code units each. Turning on the animated companion excludes earlier
  captions and typed messages. Minimizing and restoring the call keeps the
  same window of eligible input. A playback interruption stops the current
  gesture even before the next caption arrives. Other voice transports use
  audio levels and call state only. The companion never starts a microphone
  session. LiveKit and LiveKit Cloud use the assistant track's existing
  playback statistics for the speaking pose. This adds no audio stream.
- Text **Activity** shows progress. **Expressive** can also ask the server for
  reactions to new text runs. Task requests identify the existing run without
  uploading chat text again. Expressive must be enabled with motion at Send,
  when the run starts and when the request goes out. Changing the text,
  motion or personalization preference does not authorize earlier messages.
  Personalization is optional. Animated Live and
  Expressive interactions can incur additional model usage.
- **Important** shows approval requests and results while using other pages.
  **All** also shows ongoing work. Approval requests and pauses take priority
  over ordinary work. Results hidden by the keyboard or a call can wait up
  to two hours for a free slot. The brief display timer starts when the
  result appears. Dismissing a card never cancels its task.
  Opening the conversation removes its floating card. Completions already
  shown in the conversation stay there when you leave the page.
  These updates follow work started in the current signed-in session.
- **Always show a still image** and disabled system animations skip animated
  rendering and companion model requests. The WebView only renders packaged
  assets and receives validated pose labels, phases and audio levels. It never
  receives credentials, captions, tool arguments or messages. If a direction
  request fails, the existing voice and chat operations continue independently.


### Companion reaction timing

A partial caller caption waits for a final revision or the start of a reply.
A reply allows 250 ms for corrections. Final captions settle for 350 ms.
The app waits for a rendered frame before requesting a reaction and skips
startup captions older than 2.4 seconds. A transient renderer failure gets one
retry. Quiet gaps during speech let the AI-selected sequence finish.
