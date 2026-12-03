# Configuration

The `environment` flavor dimension has `development`, `production` and `selfHosted`.

Development has application ID `com.gaiaframework.gaia.debug` and reads callback URLs/Firebase public app configuration from Gradle properties, environment variables, or the root `local.properties` file, in that order. It is intended for a trusted HTTPS ngrok endpoint that proxies the local GAIA API and hosted web login.

Copy the relevant entries from the repository's `local.properties.example` into the untracked root `local.properties`. The resulting local entries may look like:

```properties
GAIA_DEVELOPMENT_CALLBACK_URL=https\://<tunnel>/oauth/native/android/callback
GAIA_DEVELOPMENT_ACCOUNT_ACCESS_CALLBACK_URL=https\://<tunnel>/account-access/native/android/callback
GAIA_DEVELOPMENT_INTEGRATION_CALLBACK_URL=https\://<tunnel>/integrations/native/android/callback
```

Production has application ID `com.gaiaframework.gaia`, OAuth client `gaia-android`, a user-confirmed server, and exact OAuth, Account Access, and integration callbacks under `https://chat.gaiaframework.com`. Release verification rejects a missing Firebase configuration or any change to the approved production contract.

All flavors discover the API from an HTTPS website address. See [server setup](self-hosted-server.md). Upgrading a fixed-server install requires confirming a server and signing in once. Each confirmation has a separate session store. Production Firebase is available for the official issuer and website only.

For development App Links and Credential Manager sharing, generate the association body from the current debug certificate instead of hard-coding a workstation fingerprint:

```powershell
$env:JAVA_HOME = '<JDK 21 path>'
.\scripts\generate-assetlinks.ps1 -OutputPath .\assetlinks.debug.json
```

Serve the generated JSON from the active ngrok origin at `/.well-known/assetlinks.json` with `Content-Type: application/json` and no redirect. The development package is `com.gaiaframework.gaia.debug`; regenerate the document whenever the debug keystore or tunnel workstation changes. `assetlinks.debug.json` is local deployment output and must not be committed.
