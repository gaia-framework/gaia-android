# GPT-Live on Android

GPT-Live calls can be standalone or started from a conversation. Both use the same
native call owner. See the GAIA Framework's `docs/docs/core-concepts/live.md` for
the shared protocol and storage requirements.

## Calls, Activity and recordings

The server's model catalog decides whether a call uses WebSocket media, self-hosted
LiveKit or LiveKit Cloud. The authenticated GAIA socket is always the control
channel, and Android never connects directly to OpenAI. The app uses a fallback
route only when the backend advertises one. Other Realtime providers and
translation keep their existing paths.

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
