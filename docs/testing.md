# Testing

Compilation is not feature acceptance. Pull requests should say which checks ran:
automated tests, emulator or device tests, and any live checks against a
development server.

## Local checks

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

`NativeRunRecoveryAcceptanceTest` exercises a paused chat run after its event stream closes.
The fixture acknowledges cancellation, then reports a terminal status through the HTTP API.
The chat must reopen the composer and keep the partial response without sending a second cancellation.

## Presentation fixtures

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

The required **Android CI** jobs are **Quality and tests** (source encoding, changed
Kotlin sources, module boundaries, Ktlint, Detekt, Android Lint, unit tests and test
compilation), **APK assembly** and **Emulator API 26**, which also runs the
`core:ui` instrumented tests. They need no secrets, so pull requests from forks run
the same checks.

The **Adaptive and baseline profile** workflow runs weekly or on demand. It includes
a non-required API 37 preview canary, tablet and adaptive checks and baseline-profile
generation.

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
