# Terse

**v0.1.0** — A lightweight Android app for turning short, natural-language phrases into Calendar events and Google Tasks.

## Features

- **Natural-language capture**: Type or speak phrases like *"Dentist next Tuesday at 2:30pm for 45 min"*, *"Call Maya at 3p"*, or *"Review 9-10:30a"* and see a live parsed preview.
- **On-device parsing**: Uses Android AICore (Gemini Nano) when available on the device, with an instant built-in local parser fallback.
- **Smart scheduling defaults**:
  - Bare times without AM/PM follow a daytime heuristic (`1–5` → PM, `6–11` → AM, `12` → PM); explicit 24-hour times like `02:30` or `14:30` are preserved.
  - Supports shorthand `a` and `p` after times (`3p`, `9:30a`, `9-10:30a`).
  - Configurable default destination (Smart detect, Calendar, Tasks), default duration, and morning/afternoon/evening anchor hours.
- **Quick Add pop-up**: Translucent bottom-edge input sheet accessible from:
  - Launcher app shortcut (long-press app icon)
  - Pinned home-screen shortcut (**Settings → Add to home**)
  - Quick Settings tile (**Quick Add**)
  - Third-party shortcut pickers (e.g., Panels)
- **Appearance & layout**: Follow System / Light / Dark theme toggle, plus an optional bottom-aligned composer layout for one-handed typing.
- **Missing Tasks fallback**: Detects when Google Tasks isn't installed and offers to switch the default destination to Calendar or open Tasks on the web.

## Privacy & Permissions

- All parsing happens on-device; no cloud backend or account sign-in is required.
- No `SYSTEM_ALERT_WINDOW`, calendar read/write, or storage permissions are requested.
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

---

*Code generated with Gemini in Google AI Studio.*
