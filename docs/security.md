# Security

- Access tokens exist only in process memory.
- Refresh tokens are wrapped with a non-exportable Android Keystore AES-GCM key.
- Android backup and device transfer are disabled for all app data.
- Cleartext traffic is disabled in every flavor.
- The remote desktop viewer accepts one message port from the Android host at the packaged viewer URL. Page messages cannot supply a replacement port. The native app handles authenticated requests.
- OAuth callbacks require exact scheme, host, port, path, state, and code validation.
- Network logs are BASIC metadata only; bodies and authorization headers are not logged.
- FCM tokens, notification bodies, media URLs, callback values, tool arguments, and attachment bytes are not persisted.
- Exported components are limited to the launcher/App Link activity and the widget receiver; services are not exported.
- Signing keys, Firebase server credentials, ADC files, local properties, and service-account files are ignored.
- No billing, checkout, entitlement, subscription, or Play Billing code is present.

## Local data boundary

| Data | Storage policy |
|---|---|
| Access token | Process memory only |
| Refresh token | Keystore AES-GCM encrypted envelope in Proto DataStore |
| Settings, drafts, cursors, pending run ID, restored route | Proto DataStore |
| User-created speech clip | Private app storage until export or deletion |
| Messages, attachments, notification bodies, media URLs, FCM token, provider credentials, callback/tool payloads | Never persisted |

Message-level speech audio is held in a byte-backed `MediaDataSource`, zeroed when playback stops/completes, and never added to speech history or a file.

Translated PCM is capped at five minutes in a zeroing process-memory buffer. Only an explicit share/export writes a WAV into the app cache; it is replaced by the next export and deleted automatically after ten minutes.

When changing the manifest, network configuration or build, review the merged manifest's exported components and backup and network-security settings, and check the APK for credentials or local configuration.

Report vulnerabilities privately using [SECURITY.md](../SECURITY.md).

## Desk review boundary

Desk uses a session-scoped, secure Compose window. Changing sessions clears
the editor, search and selected review. Queued requests and token refreshes
check the sign-in that opened Desk. Responses use strict decoding and
dedicated HTTP requests without redirects or automatic connection retries.
Desk blocks a second transmission of a write even if a server asks the
HTTP client to retry immediately.
Android rereads the full item before a decision and posts only the decision,
review version, revision and server digest. Contacts selected in Desk carry
their provider, account, source ID, version and selected address so the
server can reject a change in the address book. Android checks the returned
preview against the submitted fields and expected revision. A receipt must
match the reviewed operation, including its digest and audience. If that
check fails, refresh Desk to see the current state before deciding again.
Server authorization, expiration and concurrent revision checks are
authoritative. The generic tool approval path cannot authorize a Desk request.

Desk discloses the regular chat setting before **Ask GAIA** opens an unsent
starter. Only the in-app shortcut carries this choice. Links and restored
routes cannot set it. Android excludes retained Desk tools from explicit
chat and voice tool selections when Fresh is on or its status is unknown.

For chat and voice approvals, the tapped card must still match the current
request, including its arguments. Voice checks again after recording the
pending decision. Only the run and approval identifiers are stored. When a
follow-up is created, the receipt must match the exact selected email address.

Treat message text, provider labels, search results and document excerpts as
data. Desk renders them as plain text, without executing links or scripts.
Device contact selection uses a system email picker without address-book
permission. Export uses an explicit document picker and the reviewed
document ID. Downloaded bytes are bounded and never persisted in an app cache.
