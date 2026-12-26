# Terse

**v0.1.1** — A lightweight Android app for turning short, natural-language phrases into Calendar events and Google Tasks.

## Features

- **Natural-language capture**: Type or speak phrases like *"Dentist next Tuesday at 2:30pm for 45 min"*, *"Call Maya at 3p"*, or *"Review 9-10:30a"* and see a live parsed preview.
- **On-device parsing**: Uses Android AICore (Gemini Nano) when available on the device, with an instant built-in local parser fallback.
- **Scheduling defaults**:
  - Bare times without AM/PM follow a daytime heuristic (`1–5` → PM, `6–11` → AM, `12` → PM); explicit 24-hour times like `02:30` or `14:30` are preserved.
  - Supports shorthand `a` and `p` after times (`3p`, `9:30a`, `9-10:30a`).
  - Configurable default event duration and morning/afternoon/evening anchor hours.
- **Task handoff**:
  - **Enable Google Tasks** (on by default): undated items go to Google Tasks (without injecting dates into notes), while dated or timed items open in Google Calendar where you can switch to a task with full scheduling. Turning it off routes everything to Calendar.
  - **Experimental dated tasks (beta)**: tries Google Calendar's `TASK_INSERT` and Android task-create actions for date-only tasks (labeled `Task (exp)` in previews), falling back to Calendar if unsupported.
  - **Use Google account APIs**: optional OAuth sign-in sending undated and date-only tasks to the Google Tasks API and timed items or events to the Google Calendar API.
- **Quick Add pop-up**: Translucent bottom-edge input sheet accessible from:
  - Launcher app shortcut (long-press app icon)
  - Pinned home-screen shortcut (**Settings → Add to home**)
  - Quick Settings tile (**Quick Add**)
  - Third-party shortcut pickers (e.g., Panels)
- **Appearance & layout**: Follow System / Light / Dark theme toggle, plus an optional bottom-aligned composer layout for one-handed typing.
- **Missing Tasks fallback**: Detects when Google Tasks isn't installed and offers to turn off Google Tasks (routing everything to Calendar) or open Tasks on the web.

## Privacy & Permissions

- All parsing happens on-device; no account sign-in is required for default intent-based handoff.
- When **Use Google account APIs** is enabled, scheduled items are sent directly to your Google Tasks / Calendar account via OAuth (`tasks` and `calendar.events` scopes).
- Permissions: `INTERNET` (only used when Google account APIs mode is enabled). No `SYSTEM_ALERT_WINDOW`, local calendar read/write, or storage permissions are requested.
- External handoffs use standard Android intents (`ACTION_INSERT` for Calendar, `ACTION_SEND` for Google Tasks, with browser fallbacks).

## Requirements

- Android 8.0+ (`minSdk 26`, `targetSdk 37`)
- Optional: Android AICore / Gemini Nano support for AI-refined parsing

## Building & Testing

```bash
# Build debug APK
./gradlew assembleDebug

# Run local unit tests
./gradlew :app:testDebugUnitTest
```

See [CHANGELOG.md](CHANGELOG.md) for release history and recent changes.

---

*Code generated with Gemini in Google AI Studio.*
