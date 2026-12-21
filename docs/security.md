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
