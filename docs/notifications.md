# Notifications

Firebase is initialized explicitly from build configuration and the default automatic initializer is removed from the merged manifest. No `google-services.json` or service-account credential belongs in the repository.

After authentication, the app retrieves the current FCM registration token in memory and registers it through the existing GAIA push endpoint API with `provider=fcm`, `deviceType=android`, and the FCM token as the address. Token and notification body values are never logged or persisted by the app.

Incoming payload text is converted from Markdown to readable text before applying
the title/body length limits. Non-display control characters are removed, while
body line breaks are preserved. Escaped literal Markdown is projected only once.
Deep links are accepted only for `gaia://` or `https://chat.gaiaframework.com`;
other values fall back to the notification inbox. Notifications for the currently
active conversation are suppressed in the foreground.

Inbox rows show a plain-text preview without formatting markers. Show more uses
the shared native Markdown renderer for the full body, with the current theme and
web-link policy. Expanding a row does not open its conversation or mark it read.

The GAIA backend sends notifications through its FCM HTTP v1 adapter. A self-hosted server can only send to builds that use its own Firebase project, so the `selfHosted` flavor, which has no Firebase configuration, doesn't receive push notifications. The native Settings screen reports only the registration state and never displays the token or the provider's response.

Check foreground, background and terminated-app delivery on a device when changing notification handling.

Pipe tables in short previews use table-aware parsing: retain rows and cell text,
replace structural column pipes with readable separators and omit Markdown divider
rows before applying length limits. Literal pipes in cell content remain intact.
