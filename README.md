# Routine Planner — Android app (v2)

**5 swipeable pages:** Routine · To-Do · Planner · Reminders · Settings.

A native Kotlin + Jetpack Compose app for scheduling daily/weekly life:

- **Routine** page with a **day** view (vertical half-hour timeline; long-press a
  block then drag up/down to change its time — it snaps to 30-min increments and
  updates everywhere) and a **week** overview. A **Bonus / Anytime** tray at the
  top holds un-timed items and surfaces upcoming big reminders.
- **Activities** page: recurring **cardio** (machine, distance/time, intensity),
  **strength** (push/pull/upper/lower/etc.), and **meals** (cook/prep + free text).
  Tick weekdays and the item automatically appears on the timeline.
- **Big Reminders** page: a **month calendar** plus a list for mortgage, WoF,
  rego, etc., with optional cost, recurrence, and "notify N days before".
- **Real notifications** for upcoming big reminders and overdue routine items
  (checked daily by WorkManager).
- **Light / dark theme** (tap the sun/moon icon on the Routine page to cycle
  System → Light → Dark). Clean neutral surfaces with vibrant tag accents.
- Everything is stored locally (Room database) — no account, no internet.

---

## Build & sideload (one-time setup)

You need **Android Studio** (free). The project is a standard Gradle build.

### 1. Install Android Studio
Download from https://developer.android.com/studio and install. On first run it
will install the Android SDK for you.

### 2. Open the project
- Unzip `RoutinePlanner.zip`.
- In Android Studio: **File → Open** → select the unzipped `RoutinePlanner`
  folder → **OK**.
- Android Studio will download Gradle 8.9 and all dependencies and generate the
  Gradle wrapper JAR automatically. This first sync takes a few minutes. Let it
  finish (watch the bottom status bar).

> If it asks to upgrade the Android Gradle Plugin or Kotlin, you can decline —
> the versions are already set and compatible.

### 3a. Build an APK to sideload
- **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
- When done, click **locate** in the notification, or find it at:
  `app/build/outputs/apk/debug/app-debug.apk`
- Copy that APK to your phone (USB, Google Drive, email to yourself, etc.).
- On the phone, tap the APK. You'll be prompted to **allow installing unknown
  apps** for whatever app you're opening it from — enable it, then install.

### 3b. OR run directly to your phone (easiest)
- Enable **Developer options** on your phone: Settings → About phone → tap
  **Build number** 7 times.
- In Developer options, turn on **USB debugging**.
- Plug the phone into your computer, accept the debugging prompt.
- In Android Studio, pick your phone from the device dropdown (top toolbar) and
  press the green **Run** ▶ button. It builds, installs, and launches.

### 4. Allow notifications
On first launch (Android 13+) the app asks for notification permission — allow
it so reminder/overdue alerts can fire.

---

## Notes & things you may want to tweak

- **Timeline hours:** the day view runs 5am–midnight. To change, edit
  `START_HOUR` / `END_HOUR` in
  `app/src/main/java/com/routineplanner/app/ui/routine/DayTimeline.kt`.
- **Notification check frequency:** WorkManager runs every ~12 hours
  (`ReminderScheduler.kt`). Android batches background work, so exact timing
  varies — this is normal and battery-friendly. For to-the-minute alarms you'd
  switch to `AlarmManager.setExactAndAllowWhileIdle`, which also needs the
  `SCHEDULE_EXACT_ALARM` permission and a user grant on Android 14+.
- **App id / name:** `applicationId` is `com.routineplanner.app` in
  `app/build.gradle.kts`; display name is in `res/values/strings.xml`.
- **Activities → timeline link:** editing an activity re-generates its timeline
  block. Dragging that block on the timeline changes only the block's time; if
  you re-save the activity it will reset to the activity's slot time. (Manual
  blocks you create with the + button are fully independent.)

## Project structure
```
app/src/main/java/com/routineplanner/app/
├─ MainActivity.kt              entry point, theme + permission
├─ PlannerApplication.kt        notification channels + scheduling
├─ data/                        Room DB, entities, DAOs, repository, settings
├─ notification/                Notifier, WorkManager worker, scheduler
├─ ui/
│  ├─ PlannerApp.kt             bottom-nav shell
│  ├─ PlannerViewModel.kt       state + actions
│  ├─ theme/                    colors, typography, light/dark theme
│  ├─ common/                   shared components (tag chips)
│  ├─ routine/                  timeline (drag), week view, block editor
│  ├─ activities/               cardio / strength / meals
│  └─ reminders/                month calendar, list, reminder editor
└─ res/                         icons, themes, strings
```
