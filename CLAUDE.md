# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

Campus Radar: an Android app (Kotlin + Jetpack Compose, Material 3) that watches public school
web pages, uses an LLM (the user's own key) to pull events out of new announcements, asks
"Are you attending?", and writes to the on-device calendar only after the user says Yes.
The full design lives in `docs/PLAN.md`; read it before non-trivial changes. M11 (baseline
profiles / perf) and M12 (release) of the plan are not done yet.

## Build

Requires JDK 17+ and the Android SDK (`local.properties` or `ANDROID_HOME`).

```bash
build.bat            # debug APK
build.bat release    # release APK, signed from keystore.properties (gitignored)
build.bat bundle     # release AAB for Google Play
gradlew.bat :app:testDebugUnitTest   # JVM unit tests (domain/ only)
```

Two app ids, picked in `app/build.gradle.kts` from the requested Gradle tasks (`playBundle`):
any bundle task gives `io.github.ngth1010v.campusradar` (Google Play); APKs give the beta app
`io.github.ngth1010v.campusradar.beta`, and debug adds `.debug`. Never change either id.

## Architecture

UI (Compose, `ui/`) -> ViewModel / composable state -> repositories (`data/repo`) -> Room (`data/db`).
`di/AppContainer` is a hand-rolled container (all `by lazy`); workers reach it through
`(applicationContext as CampusRadarApp).container`. Navigation is a small state stack in `ui/Root.kt`.

- `domain/` is pure Kotlin with no Android imports and holds every rule worth testing:
  Vietnamese date parsing, URL canonicalisation, text normalising/hashing, the keyword
  pre-filter, PII redaction, the LLM output contract, the event validator and the matcher used
  for change detection. Keep it that way; tests in `app/src/test` cover it.
- `ingest/` fetches pages (OkHttp, manual redirects, robots.txt, per-host throttle, hidden
  WebView fallback) and extracts main text, listing links and feeds (Jsoup).
- `source/` turns a page/listing/feed into items; `SourceProber` powers "What we found".
- `llm/` has Gemini, OpenAI-compatible and Anthropic providers over raw HTTP (no vendor SDKs),
  a daily budget, and `DemoLlmProvider`, an offline fake that exists only in debug builds.
- `sync/SyncEngine` is the pipeline: check source -> queue items -> drain queue through the LLM
  -> validate -> reconcile with known events (dedupe, revisions, maybe-removed).
  `sync/Workers.kt` schedules it with WorkManager (on-demand init; the manifest removes the
  default initializer).
- `calendar/CalendarGateway` writes through CalendarContract, idempotent by stored id, then by
  the `cr-<id>@campusradar` UID. It never re-creates an event the user deleted unless forced.
- `notify/` posts Yes/No/Later notifications, honours quiet hours, and schedules reminders.

Rules that matter: nothing is written to the calendar without an explicit Yes; API keys live only
in `ApiKeyStore` (Android Keystore AES-GCM, no backup); backups are disabled; every user-visible
string exists in both `values/` and `values-vi/`.
