# Changelog

All notable changes to **Terse** are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [0.1.1] - 2026-12-25

### Added
- Dedicated **Task Handoff** card in Settings separated from **Scheduling Defaults** (duration and time-of-day anchors).
- **Enable Google Tasks** toggle (on by default); turning it off routes all items directly to Calendar (intent or API) and hides experimental task options.
- **Experimental dated tasks (beta)** toggle that probes Google Calendar's `TASK_INSERT`, `ACTION_INSERT` (`vnd.android.cursor.item/task`), and `actions.intent.CREATE_TASK` for date-only tasks (falling back to Calendar `ACTION_INSERT` if unsupported). Toggle state is preserved visually while disabled under Google account APIs mode.
- **Use Google account APIs** toggle with OAuth sign-in (`tasks` and `calendar.events` scopes) to send undated/date-only tasks to the Google Tasks API and timed items/events to the Google Calendar API.
- Consistent handoff previews across the live preview strip, Edit card (including `Task (exp)` label and routing hints), Schedule button tint, and Quick Add pill.
- Gemini Nano date-candidate injection, possessive-date (`'s`) tagging, schedule/notes guardrails (blocking placeholder `00:00` times, spurious durations, and leaked date phrases in notes), and richer diagnostic logs showing injected candidates and raw model dates.
- GitHub Actions workflows for CI builds/tests and tagged APK releases.

### Changed
- Default handoff sends undated items to Tasks and dated or timed items to Calendar (where you can switch to a task with full scheduling).
- Tasks handoffs (`ACTION_SEND` and clipboard text) only include user notes and never auto-inject dates, times, or recurrence lines.

### Removed
- Legacy `DefaultDestinationPref` selector, `TASKS_SHARE` mode, `includeScheduleInNotes` flag, and dead compatibility/migration code.
- Obsolete tests for removed legacy modes, replaced with coverage for the current routing, API payload, candidate-tagging, and clean-notes behaviors.

## [0.1.0] - 2026-12-25

### Added
- Initial **Terse** Android app with natural-language task and event capture via voice or text.
- On-device parsing with Android AICore (Gemini Nano) and an instant built-in local parser fallback.
- Daytime bare-time heuristic (`1–5` → PM, `6–11` → AM, `12` → PM) and shorthand `a`/`p` time suffixes (`3p`, `9:30a`, `9-10:30a`).
- Translucent **Quick Add** pop-up accessible via launcher shortcut, pinned home-screen shortcut, Quick Settings tile, and third-party shortcut pickers.
- System / Light / Dark theme modes, optional bottom-aligned composer layout, and missing Google Tasks prompt.
- Blue-to-teal gradient adaptive launcher, splash, and Quick Add shortcut icons.
