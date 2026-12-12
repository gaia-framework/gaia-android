# Mobile tools

## Navigate the app

**Home** shows the live connection status, notifications and recent conversations.
Start a chat, open the camera, call GAIA or translate from its shortcuts.
The grid adjusts to your screen and Android text size. Tap **Refresh home**
to update the list.

Open **Create** for assistants, prompts, speech and transcription. Open
**More** for projects, devices, settings and account controls. Screen and
section titles help TalkBack users move between groups. On **More → Settings**,
tap the label or switch for a General or Notifications preference. Check the
status beside **Save settings** and save to apply the change.

## Set chat defaults

Open **More → Settings → Model and instructions**. Tap **Default model** to search
the server's chat models by name or identifier. Models with reasoning controls
also show **Reasoning effort**, containing only their supported levels and
**Model default**. Each model remembers its own effort choice on this device.

Tap **Save settings** to apply the model, effort and instructions to new chats.
The Save bar stays at the bottom while you scroll.
Unsaved changes are marked there. Leaving Settings offers **Save**, **Discard**
or **Cancel**; a failed save keeps the draft open for another attempt.
Save-and-leave continues after rotation. At the root screen, confirming Back
uses Android's normal Back behavior. If preferences save but push registration
fails, **Save settings** remains available to retry registration without editing
another preference.
The chosen effort is stored when a new conversation is created and remains
available when that conversation is reopened.
Existing conversations and assistants retain their own configuration. **Chat
options** can override the model and effort for an individual conversation.
The **Show reasoning** switch only controls displaying reasoning summaries.

Selectors open at the current choice and retain search and scroll position
through rotation. They fill the phone screen and use a bounded dialog in larger
windows. In short windows, search and Close share one row above the results.

If discovery fails, retry the catalog without losing saved choices or your draft.
An unavailable saved model stays visible until you replace it. A retired effort
is not sent to the server; generation uses the model default.

## Choose tool functions

Open **More → Settings → Tools → Choose functions**. Functions are grouped by
their parent tool. Tap a group to expand it; the count shows how many of its
functions are selected. Search matches groups, function names and descriptions
and opens matching groups automatically. **Selected** shows your current choices.
Search and filters sit at the top of the scrolling list; **Done** stays visible.

Each function shows its name, exact identifier and description. Use **Show
description** to read the full description. Saved functions missing from discovery
appear separately and remain selected unless you explicitly uncheck them.

**Done** returns to Settings with your draft. Tap **Save settings** to apply it.
These choices apply to regular chats; assistants retain their own permissions.
Tool selections are disabled while Settings is saving.

## Transcribe audio

Open **Create → Transcribe**. In File mode, choose an audio file with the system
picker or record a voice note of up to one minute. Select a configured model and
open Options for its supported language, spelling, timestamp and speaker settings.
Streaming file results remain provisional until the provider finishes. Open **Word timings**
to see the start and end in seconds for each timed word returned by the model.

Live mode accepts the microphone or paced replay of an imported audio file. Replay
does not play through the speaker. Finish turn commits a phrase on models that
support manual commits; Stop finishes the session and waits for final text. Cancel
ends the operation immediately and keeps text already received, marked incomplete.
Leaving or backgrounding the screen releases capture, decoding and the connection.
Audio is never replayed automatically after a connection failure.

Copy copies the transcript text. Export text and Export JSON use the system document
picker. JSON includes the model, completion status, languages and available segment
or word timestamps. Imported audio and results remain in memory until the screen's
session is discarded; the app does not create a transcript history or upload cache.
Exports are files that you explicitly choose to save.

Model availability, formats, upload limits and live behavior come from the server.
A configured provider is required. End an active voice call before using the
microphone for transcription.

## Connected cameras

Open **More → Connected devices → Cameras**. This screen controls cameras advertised
by GAIA-connected devices; it does not publish the Android phone's camera.

Choose an online device, source, quality profile and maximum stream duration. Start
requires a ready media backend. Watch opens a receive-only viewer, muted initially.
Closing or backgrounding that viewer disconnects this phone without stopping the
remote stream. **Stop stream** is a separate confirmed action. A timed stream can
continue on the server while you use another screen.

On Android 17 or later, a camera service on the local network requires local-network
permission. The viewer explains this before connecting and offers the system prompt
or app settings if access was denied. Public cloud endpoints do not request this
permission. This permission does not enable the phone's camera or microphone.

Controls include snapshots, timed recordings and analysis. Recordings have separate
recording, finalizing and ready states. Open saved snapshots or ready recordings in
Library; open analysis results in their conversation. Recent sessions, recordings
and analyses are shown in separate sections, limited to the latest 100 entries.
Refresh checks server state after an unconfirmed action; the app does not replay
mutations automatically.

Watching, snapshots, recordings and analysis require the corresponding device,
LiveKit/ingress/egress, storage and model services on the GAIA server. An empty source
list means no supported camera source is currently advertised.

## Device rules

The Connected devices rule editor supports up to ten ordered effects. Add an effect,
expand its card, and use its menu to move or remove it. Notification, conversation
message, GAIA instructions, device action and camera operations share enable,
required, delay and label controls.

Device actions and camera profiles come from the selected target's capabilities.
For any-device triggers, the choices must be supported by all matching devices.
Typed action parameters preserve unrelated payload fields. Unsupported effects or
conditions stay read-only and are preserved when saving other rule changes.
Saving a rule does not run its effects; an enabled rule runs when its trigger occurs.

## Chats

Choose **+ → Attach MP4** with a video-capable model. A video message can carry up to five attachments totaling 18 MiB. Switching to a model without video keeps the draft and explains how to send it. Once the clip is sent, you can continue with another model and return to a video-capable model to inspect the original. Tap **Play video** to watch the clip in GAIA. Back returns to the same conversation.

Use **+ → Choose computer** to select where tools run. Tap the selected computer above the input to change it or return to the default. **Expand message** appears when a draft reaches three lines.

Search filters the conversation titles already loaded on the phone. It does not
search message bodies. Rename is available in each conversation's menu and changes
only its title.

Chat options shows Reasoning effort when the selected model advertises supported
values. A choice applies to subsequent runs while that chat configuration remains
open. Default removes the explicit effort override; other server conversation
settings are preserved. Reopening the chat loads its server configuration. This is
independent of the option to display or collapse reasoning in a response.

## Personal API keys

Open **More → API keys**, also linked from Account. Create a named key or revoke
one with confirmation. The new secret is shown once, in a protected dialog. Copy is
explicit and marks the clipboard content sensitive. Closing, leaving or backgrounding
the dialog discards its secret. If you lose it, revoke that key and create another.
The server may require a fresh sign-in before allowing creation.

## Paint an image edit

Tap **Use for edit** on a Library image or a result in chat. With an image-editing tool enabled on a tool-capable chat model, tap **Select area** on the first saved image. Paint with **Brush**, use **Erase** or **Undo** to refine the region, and pinch or pan with two fingers in either mode. Choose **Move** to pan with one finger. Tap **Apply selection**, choose the **Image editor**, describe the change and send. GAIA asks for approval before sending a painted edit to the provider.

The editor keeps unfinished strokes when the phone rotates. The selection stays in memory until you send or leave the draft. The original message shows the selected area when you reopen the conversation. Servers and editors that do not advertise selection support continue to offer whole-image edits. Voice and native conversational image-generation models support their existing unpainted workflows.

If a saved image takes too long to load, the app shows “Image unavailable.” Reopen the conversation to try again.

### GAIA identity

Open **More → Settings → GAIA identity** to review your built-in GAIA. You can also open it from **Memory**. For a named Assistant, open its details and select **View identity**. Chat options open the participating identity and preselect the chat’s project. Use the back arrow to return to the screen that opened it.

**Off** keeps retained entries available for management. If the server temporarily disables identity, you can still turn off a previously enabled mode. **Recall only** pauses new learning. **Recall and form new memories** allows eligible future interactions to contribute to the active identity. Fresh chats and calls skip adaptive recall and learning.

On wider windows the overview places current tendencies beside identity settings. Journal entries use two columns, and the evidence view keeps a readable width. Compact windows and larger font settings use a single column. The overview shows the latest reflection and current tendencies. Select a project for its profile or choose the general profile across eligible destinations. In **Journal**, filter entries by destination, kind, author, status, date or search text. Open an entry to read its supporting experience, linked entries with their relationship, see actions and their outcomes, inspect who recorded each version, open the cited message in its conversation, or correct, pin, retire or forget it. Before **Forget** or **Reset entire journal**, a preview shows how many journal entries, dependent entries and shared lessons are affected and names the affected tendencies. The overview reports the reflection worker’s last heartbeat and age of pending work. Reset applies across all destinations for the selected identity. **Reflect now** prioritizes already eligible work in Personal or the selected project.

Open **Changes** for a dated list of promoted and withdrawn tendencies. A named Assistant’s current lesson can be shared with built-in GAIA after reviewing its exact text and destination. Project lessons stay in their original project.

You can tighten an existing default project in **Project settings → Memory → Project-only**. Saving permanently keeps that project’s learned identity, conversation context and memories inside its own boundary. GAIA checks the project revision before saving, so simultaneous edits must be refreshed.

### Fresh chats

Open conversation settings to choose **Fresh chat** or **Use memory**. For a new chat you can also use the account default. Fresh keeps the transcript. Switching it off lets recall index that conversation again.

### Memory settings

In **Memory → Chat preferences**, the Fresh default and background-learning switches operate independently. **Learn from future conversations** lets regular chats and calls contribute text and caller speech. Fresh chats and calls are excluded. Turning off **Reference conversation history** pauses learning and hides learned memories until you turn it back on. Saved items remain available.

Under **Learned memories**, select Personal or a project and tap **Organize now**. Open **Review learned memories** to inspect facts, experiences, procedures, preferences, choices, and commitments. An observed choice is distinct from a stated preference. Expand **Details and actions** to view the source and any supporting messages. A correction can contain up to 1,200 characters. To see earlier entries, tap **Load older learned memories**.

**Forget** previews the entry before removal. Confirming removes the current version and earlier versions, even if you selected an older one. It can also remove memories that rely on the same evidence. Your original conversation stays in your history.

Under saved memories, enter a search and tap the magnifying glass or the keyboard’s search key. The result count shows the submitted search. Editing the search field alone keeps those results until you submit again. **Clear search** returns to the full list. **Clear all memories…** permanently removes both saved and learned memories from Personal and every project after confirmation, including items outside the search results. Conversations remain in your history.

## Media Library creation

The Media Library discovers image and video generation models from the connected server.
Choose a provider and model to see its supported source operations, frame roles, reference
types and output settings. Upload PNG, JPEG or WebP images up to 20 MB each. You can name
each image before saving it and reuse saved media as a reference. A video render continues
when you navigate within the signed-in app and creates a notification when it finishes.

On phones, use **Filters and sort** beside the search field to narrow the library or change its order.
Videos show a play icon. For generated media with storage filenames, cards show the prompt or the media type and date.

Choose **View details** on an item to see its filename, generation prompt and available
media metadata. Tap an image to open the zoomable viewer. Videos have play, pause and
scrubbing controls inside the preview.

Generated images and videos stay accessible in chat when tool details are collapsed.
Choose **Edit layers** on a supported generated image to prepare its editable document.
Select an object on the canvas or in the layer list, drag it, edit its text or color, or link
it with a separate object such as a light or glow. Use **Save edits** to keep a draft in a
location you choose. Use **Open saved draft** on the same image to restore that document
after signing out or closing the app. You can also export SVG and PNG files.
