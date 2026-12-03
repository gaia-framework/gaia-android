# Native acceptance layout

`network` contains disposable connection setup and network-policy checks.
`images` contains image fixtures and acceptance checks. Voice helpers are grouped
under `voice/journeys`, `voice/audio`, `voice/fixtures`, `voice/protocol` and
`voice/ui`.

These are regression and qualification tests, not shipped application features.
They are compiled into the instrumentation APK. The separate
`src/referenceComparisonTest` helpers are shared by JVM and instrumentation tests;
`src/voiceServiceTest` is included only in the opt-in service-acceptance test build.
Keep the test helpers needed to repeat approval, recovery, audio and replay checks.
Private credentials, captured audio and trial receipts remain outside Git.

These instrumentation helpers retain the `com.gaiaframework.gaia` package and
existing test-class names so host harnesses and `am instrument -e class ...`
commands remain valid. The Android test source set includes subfolders
recursively. Shared production voice UI uses the separate
`com.gaiaframework.gaia.core.ui.voice` package in `core:ui`.

Keep one blank line between methods and separate setup, input, waiting and
assertion phases inside longer journeys. Folder changes must not change call
ownership, test deadlines or execution behavior.
