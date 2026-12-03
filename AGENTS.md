# AGENTS.md

This repository is the native GAIA Android client. Preserve the architecture and security boundaries below.

## Workflow

- Follow [CONTRIBUTING.md](CONTRIBUTING.md). Create your branch from `develop` and open pull requests against `develop`.
- Keep each change focused. Don't refactor unrelated code or change public behavior the task doesn't require.
- Update the relevant documentation in `docs/` and add an **Unreleased** entry to [`CHANGELOG.md`](CHANGELOG.md) for user-visible changes.
- Don't change the version in `gradle.properties` or create tags; maintainers do that when releasing (see [docs/release.md](docs/release.md)).

## Architecture

- Follow Android's recommended layered architecture: immutable UI state, unidirectional actions, screen ViewModels, domain repositories/use cases, and data adapters.
- Feature modules depend on `core:domain`, `core:model`, and shared UI contracts. They must not import Retrofit, OkHttp, Firebase, DataStore, Android `Context`, or another feature implementation.
- HTTP/WebSocket DTOs live in `core:network`; domain models live in `core:model`; mappings and repository implementations live in `core:data` or the owning infrastructure core module.
- Access tokens are memory-only. Only the AES-GCM encrypted refresh-token envelope and explicitly allowed restoration metadata may be persisted.
- Never add billing, Stripe, subscriptions, entitlements, checkout, Play Billing, AAB generation, or Play publishing.
- All flavors require a confirmed HTTPS server profile before sign-in. Each distribution keeps its own verified callback.

## UI

- Use Jetpack Compose and Material 3 Adaptive. UI state is immutable and collected lifecycle-aware.
- Follow system light/dark mode. Use dynamic color on Android 12+ and the GAIA fallback tokens below it. Do not add an in-app theme selector.
- Keep phone layouts compact and native; use rail/list-detail behavior where window width supports it.
- Preserve the canonical GAIA mark. Do not recolor, redraw, stretch, or rearrange it.

## Security

- Never log tokens, provider credentials, notification bodies, media URLs, callback query values, tool arguments, or attachment contents.
- Never persist access tokens, content caches, notification bodies, FCM tokens, media URLs, tool arguments, or attachments.
- Validate OAuth callbacks exactly, keep PKCE/state single-flight, and serialize refreshes.
- Keep Android backup disabled and exported components minimal.
- Never commit signing files, Firebase service files, ADC files, `local.properties`, or real secrets.

## Verification

- Run `verifyModuleBoundaries`, Ktlint (including `changedSourcesLint`), Detekt, Android Lint, unit tests, and affected assemblies. See [docs/testing.md](docs/testing.md).
- A feature isn't complete because it compiles. In the pull request, list automated, emulator or device, and live checks separately.
- Use API 26 and API 37 devices. Verify system themes, large fonts, rotation, process death, App Links, notifications, camera/microphone permissions, and deep links where the change affects them.
- Use only emulators or devices you explicitly select, and disposable accounts and data for live checks.
