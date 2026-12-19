# Campus Radar

An Android app that watches your school's public announcement pages, uses an AI model (with your
own key) to pull events out of new announcements, and asks you "Are you attending?". Only when
you say Yes does it add the event to your calendar.

Not an official app of any school.

## Build

Requires JDK 17+ and the Android SDK (Android Studio installs both).

```bat
build.bat            :: debug APK  (io.github.ngth1010v.campusradar.beta.debug)
build.bat release    :: release APK (io.github.ngth1010v.campusradar.beta), needs keystore.properties
build.bat bundle     :: release AAB for Google Play (io.github.ngth1010v.campusradar)
gradlew.bat :app:testDebugUnitTest
```

### Release signing

Create `keystore.properties` in the project root (it is gitignored) with `storeFile`,
`storePassword`, `keyAlias` and `keyPassword`. Without it, release builds come out unsigned.

## Trying it without an AI key

Debug builds include an offline "Demo" provider (Settings > AI reading). It finds dates with the
app's own Vietnamese date parser instead of calling a model, so you can try the whole flow:
add a page, get a "Are you attending?" notification, say Yes, and see the event in your calendar.
For real use, pick Google Gemini and paste a free key from aistudio.google.com.

## Privacy

The app has no server. It fetches the pages you add, sends the cleaned text of new announcements
(with student IDs, phone numbers and emails removed) to the AI provider you choose, and keeps
everything else on the phone. See Settings > Where your data goes.

## Status

Milestones M0–M10 of `docs/PLAN.md` are in. Not done yet: M11 (baseline profiles and performance
work) and M12 (release). Items marked [VERIFY] in the plan (for example Gemini's
`responseJsonSchema`) still need a check against a real key.
