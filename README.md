# Screen Time

A simple, private Android screen-time tracker that keeps a lifetime record of app usage on device.

## What it does

- Shows a scrollable list of every app with recorded usage, sorted by lifetime total.
- Tap an app to see per-day usage (newest first), including today.
- Pull down to refresh. The app also refreshes on open/resume.
- Stores raw `UsageStatsManager` events permanently in Room and derives daily/lifetime totals from them, so totals can be recalculated if logic changes.
- Sync is idempotent (overlapping re-queries are deduplicated by event key).
- Handles sessions that cross midnight, running sessions, missing end events, screen-off/shutdown ends, reboot/update restarts, and UTC timestamps with local-day grouping.
- Imports available historical usage on first run. Older system aggregate data (before event coverage) is imported only as clearly labeled estimated daily totals and is never double-counted with event-derived data.
- Keeps history for uninstalled apps (cached label/icon when available).
- Exports/imports the full log to a compact SQLite database backup (`.db`), with legacy JSON import still supported.
- No network permission, no analytics, no accounts.

## Build

Requirements:
- Android SDK installed (this project was built with `compileSdk 36`, build-tools `36.0.0`).
- JDK 21 (JDK 27 currently breaks AGP's JDK image transform in this environment).
- Android platform tools / `adb`.

Build:

```bash
export ANDROID_HOME=/path/to/Android/Sdk
export JAVA_HOME=/path/to/jdk-21
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

APK output:

```
app/build/outputs/apk/debug/app-debug.apk
```

## Install

```bash
adb -s <device-serial> install -r app/build/outputs/apk/debug/app-debug.apk
```

For the test device used during development, adb listed the device as:

```
adb-00166154O004044-K5RfLk._adb-tls-connect._tcp
```

Use the exact serial shown by `adb devices`.

## Permissions

The app needs:

1. **Usage Access** (`PACKAGE_USAGE_STATS`) - required to read app usage events. Grant from the in-app Permissions screen or with:
   ```bash
   adb -s <device-serial> shell appops set com.screentime.app GET_USAGE_STATS allow
   ```
2. **Notifications** (Android 13+) - used for the quiet, low-priority foreground-service notification. Grant in-app or with:
   ```bash
   adb -s <device-serial> shell pm grant com.screentime.app android.permission.POST_NOTIFICATIONS
   ```
3. **Battery optimization exemption** - recommended so background sync is less restricted. Request from the in-app Permissions screen.

## Backup / restore

Use the main-screen menu to export or import a backup. Export creates a compact SQLite `.db` snapshot (much smaller than JSON). Import accepts `.db` backups (and legacy JSON backups) and merges/deduplicates data.

## Reliability notes

- A foreground service with a low-priority persistent notification is started when the app runs.
- WorkManager schedules a periodic sync every 15 minutes as backup.
- A boot/package-replaced receiver reschedules work and attempts a sync/start.
- The service is declared as `specialUse` foreground service (valid for modern Android).

## Limitations / honesty

- Android does not guarantee continuous background execution on all devices/OEMs. After a **Force stop**, Android may not restart the app until the user opens it again.
- Exact event history is only available for the period Android keeps `UsageEvents` (typically a few days). Older history is imported from aggregate stats when available and labeled as estimated.
- Usage totals are based on UsageStats events; they can differ from Digital Wellbeing because of different counting windows/rules (foreground session boundaries, system components, launcher time, etc.).
- Clock/time-zone changes are handled by storing timestamps in UTC and grouping by local day; historical local-day grouping uses the current system zone.
- This app was built and tested on a Nothing A059P (Android 17 / SDK 37). Nothing OS may still restrict background work; check **Settings > Apps > Screen Time > Battery** and set background usage to unrestricted if needed.

## Tech

- Kotlin, Jetpack Compose, Material 3 (dynamic color on Android 12+)
- Room, WorkManager, coroutines/Flow
- Min SDK 26, target/compile SDK 36
