## What this changes

<!-- Describe the change and why it's needed. Link the related issue, for example "Fixes #123". -->

## How it was tested

<!-- List the Gradle tasks, devices or emulators and API levels you used, and their results. -->

## Checklist

- [ ] The pull request targets `develop` and is focused on one change.
- [ ] `verifyModuleBoundaries`, `ktlintCheck`, `detekt`, `:app:lintDevelopmentDebug` and `testDebugUnitTest` pass locally, and `changedSourcesLint` passes for changed Kotlin files.
- [ ] Tests cover the changed behavior.
- [ ] Docs and the **Unreleased** section of `CHANGELOG.md` are updated where behavior or configuration changed.
- [ ] No secrets, tokens, signing files, `local.properties` values or personal data are included.
- [ ] Breaking changes, if any, are described above.
