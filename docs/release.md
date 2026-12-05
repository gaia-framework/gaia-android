# CI and releases

This guide is for maintainers. Contributors only need
[hosted CI](testing.md#hosted-ci): every pull request, including one from a fork, is
built and tested without secrets.

GAIA Android releases are source-only. Each release is a `vX.Y.Z` tag with a GitHub
Release; no APK is attached. The project doesn't publish Android App Bundles or
Google Play builds.

## Branches

The repository uses GitFlow:

| Branch | Purpose |
| --- | --- |
| `develop` | Integration branch. Pull requests target it. |
| `feature/*` | Optional branches for larger changes, merged into `develop`. |
| `release/X.Y.Z` | Prepares a release from `develop`. |
| `hotfix/X.Y.Z` | Prepares an urgent fix from `main`. |
| `main` | Released code. Each release is a merge commit tagged `vX.Y.Z`. |

## Versions

The app's version is `gaiaVersionName` in [`gradle.properties`](../gradle.properties).
The build derives the Android version code from it as
`MAJOR * 1,000,000 + MINOR * 1,000 + PATCH`, so each part must be below 1000. The
`development` flavor appends `-dev` to the version name.

The [release workflow](../.github/workflows/release.yml) calculates versions with
[GitVersion](https://gitversion.net/) using [`GitVersion.yml`](../GitVersion.yml):

| Branch | Version | Result |
| --- | --- | --- |
| `develop` | `X.Y.Z-alpha.N` | Nothing is published |
| `release/X.Y.Z`, `hotfix/X.Y.Z` | `X.Y.Z-beta.N` | Each push checks the version |
| `main`, after merging a release or hotfix branch | `X.Y.Z` | `vX.Y.Z` tag and GitHub Release |

The workflow checks that the branch name, `gaiaVersionName` and GitVersion agree on
`X.Y.Z`. For a stable release it also checks that the merge commit's second parent
is the reviewed branch head, so release pull requests must be merged with a
**merge commit**.

## Release process

1. Create `release/X.Y.Z` from `develop`, or `hotfix/X.Y.Z` from `main`. In one
   commit, set `gaiaVersionName=X.Y.Z` in `gradle.properties` and move the
   **Unreleased** notes in [`CHANGELOG.md`](../CHANGELOG.md) under a
   `## vX.Y.Z - YYYY-MM-DD` heading. Leave an empty `## Unreleased` heading above it for the next cycle.
2. Push the branch. The release workflow fails if the branch name and
   `gaiaVersionName` disagree.
3. Open a pull request from the branch into `main`. Wait for CI and review the
   changes.
4. Merge with a merge commit. The release workflow verifies the version, builds an
   unsigned, minified production APK with placeholder Firebase values, checks the
   Proto DataStore mapping and the APK's version, then creates the `vX.Y.Z` tag at
   the merge commit and the GitHub Release with the changelog section. The built APK
   is discarded.
5. After publication, the workflow opens a sync PR into `develop`. Approve its checks
   if prompted and use a merge commit to preserve the tagged revision.

A pull request into `main` from any other branch doesn't release, and pushing a tag
by hand doesn't run the workflow. Releases run only in `gaia-framework/gaia-android`,
never in forks.

## Building a release APK yourself

Follow [Build](../README.md#build) for the toolchain, and check out a release tag
for a released version. A release build is minified and must be signed before
Android will install it. Supply your own keystore through these Gradle properties,
environment variables or `local.properties` entries:

- `GAIA_ANDROID_KEYSTORE_PATH`
- `GAIA_ANDROID_KEYSTORE_PASSWORD`
- `GAIA_ANDROID_KEY_ALIAS`
- `GAIA_ANDROID_KEY_PASSWORD`

Without `GAIA_ANDROID_KEYSTORE_PATH` the build produces an unsigned APK. Never commit
a keystore or its passwords.

The `production` flavor is the official GAIA package. `verifyProductionEnvironment`
only accepts the official callbacks and Firebase project, so builds for other servers
should use `:app:assembleSelfHostedRelease` instead (see
[server setup](self-hosted-server.md)). The `selfHosted` flavor carries no Firebase
configuration, so it doesn't receive push notifications.

## Security reporting

Keep **Private vulnerability reporting** enabled in the repository's security
settings so that **Report a vulnerability** is available, as described in
[SECURITY.md](../SECURITY.md).
