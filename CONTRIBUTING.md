# Contributing

Thanks for helping improve GAIA for Android. Bug reports, documentation fixes and
code changes are all welcome. Participation follows the [code of conduct](CODE_OF_CONDUCT.md).

## Reporting issues

- **Bugs and feature requests:** open an [issue](https://github.com/gaia-framework/gaia-android/issues/new/choose)
  using the matching template. Include the release or commit, the Android version,
  the device or emulator, and sanitized logs.
- **Problems in the GAIA backend, web apps or SDKs:** report them in the
  [GAIA Framework repository](https://github.com/gaia-framework/gaia-framework/issues).
- **Security vulnerabilities:** report them privately as described in
  [SECURITY.md](SECURITY.md), never in a public issue.

Remove tokens, callback URLs with query values, account identifiers, message content
and notification bodies from anything you share.

## Development setup

You need a JDK 21 toolchain (Android Studio's bundled JBR works), the Android SDK
with API 37, and Git. See the [README](README.md#toolchain) for versions.

```powershell
git clone https://github.com/<your-account>/gaia-android.git
cd gaia-android
.\gradlew.bat verifyModuleBoundaries testDebugUnitTest :app:assembleDevelopmentDebug
```

Unit tests need no server or credentials. To sign in from a development build,
configure a development callback as described in [configuration](docs/configuration.md).
Read [AGENTS.md](AGENTS.md), the [architecture guide](docs/architecture.md) and the
[security guide](docs/security.md) before changing code.

## Making a change

1. Fork the repository and create a branch from `develop`.
2. Keep the change focused on one problem. Avoid unrelated formatting.
3. Keep code in the owning module and layer: feature modules depend on `core:domain`,
   `core:model` and shared UI contracts, not on network, storage or other feature
   implementations.
4. Add or update tests for the behavior you changed, especially sign-in, session
   handling, deep links and anything that must survive process death.
5. Update the relevant documentation, and add a line to the **Unreleased** section of
   [`CHANGELOG.md`](CHANGELOG.md) for user-visible changes.
6. Run the checks below, then open a pull request against `develop`.

```powershell
.\gradlew.bat verifyModuleBoundaries ktlintCheck detekt :app:lintDevelopmentDebug testDebugUnitTest :app:assembleDevelopmentDebug
.\gradlew.bat -I scripts/changed-sources-ktlint.init.gradle "-PchangedSourcesLintBase=origin/develop" changedSourcesLint
```

Instrumented tests need an emulator or device; see [testing](docs/testing.md).

## Pull requests

Describe the problem, the resulting behavior and how you tested it; the pull request
template lists what to include. CI runs the quality gates, builds the APKs and runs
the API 26 instrumented tests for every pull request, including pull requests from
forks. It uses no secrets, so you don't need Firebase values, signing keys or tokens.

Say which emulators or devices and API levels you used. For changes that need a
server, use your own development server and a disposable test account. A maintainer
reviews every pull request before it's merged.

## Guidelines

- Prefer platform APIs and existing libraries over new dependencies.
- Don't add billing or Google Play distribution.
- Keep existing deep links, callbacks and server API contracts working, or describe
  the breaking change in the pull request and the changelog.
- Never commit `local.properties`, signing keys, Firebase service files, tokens or
  other credentials. Use [`local.properties.example`](local.properties.example) for
  configuration examples.

## License

By contributing, you agree that your contributions are licensed under the
[MIT License](LICENSE).
