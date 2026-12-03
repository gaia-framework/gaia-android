# Scheduled tasks

Tasks is available from Home and More. It uses GAIA's authenticated `/tasks` API:
reminders and AI Runs run on the backend, not through an Android alarm or background
worker. Tasks created by the AI and tasks created in the app are the same records.

## Behavior

- Upcoming, Paused, History and All filters, text search and refresh. While the
  screen is visible it refreshes every 15 seconds.
- Reminder and AI task creation with native date and time pickers, an IANA time zone,
  and daily, weekday, weekly or custom cron schedules.
- A choice between a new task conversation and an existing conversation. Editing
  keeps the destination and delivery channels unchanged.
- Existing AI model, instruction and budget fields are kept. New AI tasks use the
  conversation's or server's default model; advanced model and tool settings stay
  in the conversation and API workflows.
- Pause and Resume, confirmed cancellation and deletion, execution history and
  **Open conversation**.
- Saving is guarded against double submission. A failed save keeps the draft and
  suggests refreshing before retrying, in case the server applied it.
- Saving first loads the latest task and changes only the fields you edited. If
  someone else changed the same field, reopen the editor. Schedule comparisons use
  the exact stored values. This is a conflict check before saving, not an atomic
  conditional write on the server.

Cancelling or deleting a schedule stops future occurrences and keeps messages already
delivered to chats. A Run that has already started may continue; its chat approval
and cancellation controls still apply.

## Architecture

`core:model` owns task models and drafts, `core:domain` the repository port,
`core:network` the Retrofit DTOs and API, `core:data` the request mapping and
repository, and `feature:tasks` the Compose screens and ViewModel state. The app owns
navigation and account-scoped ViewModel keys. Tokens and task content aren't stored
locally, and the task HTTP client disables automatic retries for mutations.

## Testing

`TasksPresentationTest` needs no backend:

```powershell
.\gradlew.bat :app:api26PhoneDevelopmentDebugAndroidTest '-Pandroid.testInstrumentationRunnerArguments.class=com.gaiaframework.gaia.TasksPresentationTest'
```

`ScheduledTasksAcceptanceTest` and `ScheduledTaskAiAcceptanceTest` are opt-in through
the `gaiaTasksBridge` argument. They need a private loopback fixture in front of a
disposable backend: its `/session` endpoint returns an in-memory test bearer and
`apiBaseUrl`, and `/api/v1/` forwards to the backend with that bearer. The tests
schedule only their own uniquely named tasks and delete them afterward; delivered
messages stay in their conversations. `aiEditorDeliversToTheSelectedConversation`
also needs `gaiaTasksAiLive=true` and a working AI provider, and generates a short
response. Never point the fixture at real account data. See
[testing](testing.md#opt-in-live-tests).
