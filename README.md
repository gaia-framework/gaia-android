# GAIA for Android

[![CI](https://github.com/gaia-framework/gaia-android/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/gaia-framework/gaia-android/actions/workflows/ci.yml) [![SonarQube Cloud Quality Gate](https://sonarcloud.io/api/project_badges/measure?project=gaia-framework_gaia-android&metric=alert_status)](https://sonarcloud.io/dashboard?id=gaia-framework_gaia-android)

Native Android access to GAIA conversations, assistants, voice, creation tools, notifications, integrations, connected devices, memory, and account security.

<a href="docs/android-demo.md">
  <img src="docs/media/android-demo-cover.jpg" width="560" alt="GAIA for Android preparing a Friday demo in the native chat app">
  <br>Watch the Android walkthrough (1:26)
</a>

## About

GAIA for Android is a native client for GAIA servers, including self-hosted ones. Product features use native Compose screens and GAIA APIs. Only primary GAIA sign-in, provider authorization that requires a browser, and explicitly external content leave the app; Microsoft and other hosted account links go through the server's Account Access pages. Releases are source-only: each [GitHub release](../../releases) has notes but no APK, so build the app as described below. This repository contains no billing or Play Store integration.

## Toolchain

- Android Studio / JDK 21-compatible toolchain, JVM bytecode 17
- Android API 26 minimum; API 37 compile/target
- AGP 9.3.3, Kotlin 2.4.21, Compose BOM 2026.09.00; dependency versions live in [the version catalog](gradle/libs.versions.toml)
- Jetpack Compose, Material 3 Adaptive, Hilt, Coroutines/Flow, Retrofit/OkHttp, Proto DataStore, WorkManager, Glance
- Ktlint, Detekt, Android Lint, baseline profiles, emulator CI

## Build

Set `JAVA_HOME` to a JDK 21+ installation and ensure `ANDROID_HOME` points at the Android SDK.

```powershell
.\gradlew.bat verifyModuleBoundaries :app:assembleDevelopmentDebug
```

Development uses these Gradle properties, matching environment variables, or untracked entries in the root `local.properties` file:

- `GAIA_DEVELOPMENT_CALLBACK_URL`
- `GAIA_FIREBASE_APPLICATION_ID_DEVELOPMENT`
- `GAIA_FIREBASE_API_KEY_DEVELOPMENT`
- `GAIA_FIREBASE_PROJECT_ID_DEVELOPMENT`
- `GAIA_FIREBASE_SENDER_ID_DEVELOPMENT`

URL lookup order is Gradle property, environment variable, then `local.properties`. The compile-only `example.ngrok.app` fallback is rejected at runtime, so an unconfigured development build cannot open an example site.
Use [`local.properties.example`](local.properties.example) as the non-secret template; keep real workstation/tunnel values only in the ignored `local.properties` file.

On first launch, enter your GAIA website and confirm the discovered server. The [server setup guide](docs/self-hosted-server.md) covers the standard APK and callback registration. [CI and releases](docs/release.md) explains how releases are made and how to sign a release build of your own.

## Documentation

- [Architecture](docs/architecture.md)
- [Configuration](docs/configuration.md)
- [Connect to a self-hosted server](docs/self-hosted-server.md)
- [Authentication](docs/authentication.md)
- [Notifications](docs/notifications.md)
- [Security](docs/security.md)
- [Testing](docs/testing.md)
- [Settings, transcription, cameras, device rules and API keys](docs/mobile-features.md)
- [GPT-Live calls](docs/live-voice.md)
- [Scheduled tasks](docs/scheduled-tasks.md)
- [CI and releases](docs/release.md)

Release notes are in the [changelog](CHANGELOG.md).

See [CONTRIBUTING.md](CONTRIBUTING.md) to contribute and [SECURITY.md](SECURITY.md) to report a vulnerability.

GAIA Android is licensed under the [MIT License](LICENSE).
