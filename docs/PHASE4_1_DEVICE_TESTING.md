# Phase 4.1: reliability, Android 16 and app size: device testing

This round changes how reminder alerts are scheduled (one alarm instead of one background job per
reminder), moves FamilyApp to Android 16 (API 36) with edge-to-edge screens, and shrinks the release
app. The automated tests cover the logic; these checks need an emulator or phone.

**Emulators:** Pixel 8 with **API 36 (Android 16)**, plus one with **API 29 (Android 10)** for older
phones. Mark each ✅ or ❌; for any ❌ take a screenshot and copy any red error from **Logcat**.

**Android Studio:** Narwhal Feature Drop (2025.1.3) or newer is needed for Android Gradle Plugin
8.13.2 (Help → About). If Studio asks to install **Android SDK Platform 36**, accept.

## 0. Upgrade without losing data (do this first)

1. Keep your Phase 4 app installed with data (checklists, reminders, a drawing).
2. Run the **debug** build of this branch over it (don't uninstall).
- [ ] Everything is still there.
- [ ] Settings → Reminder alerts still on/off as before.
3. Later, to test the shrunk release app **over the same data**: Build Variants → app → `releaseCheck`,
   then Run. (`releaseCheck` is the release app signed with your debug key; installing the real
   `release` build over a debug build is refused by Android and would need an uninstall, which
   erases data.)

## 1. Android 16 screens (edge-to-edge)

- [ ] Every screen: the dark-green title bar sits just below the status bar, the strip behind the
      status bar is the same green, and the clock/battery icons are white.
- [ ] Home: the logo isn't under the status bar; the last card scrolls fully clear of the navigation bar.
- [ ] Lists (Checklists, a checklist, Reminders, To-do): the last item and the "Add new item" field
      are fully visible above the navigation bar.
- [ ] Type in "Add new item" or the To-do field: the keyboard doesn't cover the field.
- [ ] Settings → System → Navigation mode: try **gesture** and **3-button** navigation.
- [ ] Rotate to landscape: nothing is hidden behind the camera hole.
- [ ] Back: the back gesture (and the ← arrow) goes back from every screen and closes dialogs;
      on Android 16 a swipe shows the "peek" back animation.
- [ ] Dark mode and the largest font size: everything readable.
- [ ] Repeat a few screens on the **Android 10** emulator.

## 2. Reminders: one alarm, several at the same time

Settings → turn on **Reminder alerts**. For on-time alerts, also allow **Alarms & reminders**
(Settings → Allow exact timing). In each test set the alert a few minutes ahead (Reminder →
More options → When to remind me: "On the day" and an alert time).

- [ ] **Two at the same minute** (e.g. "Doctor appointment" and "Library book return" at 9:00 or a
      time 3 minutes away): **one** sound; the shade shows "2 reminders", and expanding it shows both,
      each with its own **Done** and **Tomorrow**.
- [ ] Lock the phone first: the lock screen shows only "2 little reminders from FamilyApp".
- [ ] **Done** on one: only that one is completed (check its History); the other stays.
- [ ] **Tomorrow** on the other: it comes back tomorrow at the same time, by itself.
- [ ] **Five or more** at the same minute: still one sound and one group.
- [ ] **Same day, different times** (e.g. 2 and 4 minutes ahead): two separate notifications at their
      own times.
- [ ] Tap a reminder notification: FamilyApp opens **Due now**, listing everything due by date,
      then time; each has its own buttons.
- [ ] Reminders & Renewals lists reminders under date headings (Today, Tomorrow, …), ordered by time.

## 3. Reliability: restarts, Doze, time zones

Useful commands (Android Studio → Terminal):

```bash
adb shell dumpsys alarm | grep -A3 familyapp
```

Shows FamilyApp's alarms: at most **one** reminder alarm (plus the Timer's, only while a timer runs).

```bash
adb shell dumpsys jobscheduler | grep -c familyapp
```

Should be **0**: no background jobs any more.

- [ ] **Restart** (power off/on) with several reminders due in the next minutes: alerts still come.
- [ ] **Phone off while reminders were due:** turn the emulator off, wait past two alert times, turn it
      on: **one** "Reminders from earlier" notification lists both; nothing appears twice.
- [ ] **Doze:** set a reminder 10 minutes ahead, lock, then:

      ```bash
      adb shell dumpsys deviceidle force-idle
      ```

      It still arrives (without "Alarms & reminders" it may be a few minutes late). Afterwards:

      ```bash
      adb shell dumpsys deviceidle unforce
      ```

- [ ] **Rarely used app:** put FamilyApp in the "rare" group and repeat the Doze test.

      ```bash
      adb shell am set-standby-bucket com.shajitha.familyapp rare
      ```

- [ ] **Battery Saver** on: alerts still arrive.

      ```bash
      adb shell settings put global low_power 1
      ```

- [ ] **Time zone:** set a reminder for 9:00 tomorrow, change the time zone (Settings → System → Date &
      time): the alert follows the new local 9:00, and an alert already shown never repeats.
- [ ] **Exact timing off:** Settings → Apps → Special app access → Alarms & reminders → FamilyApp off.
      Alerts still come, a little approximately.
- [ ] **App update:** reinstall this build over itself (Run again): pending alerts still come.
- [ ] Known limits: Android's **Restricted** battery mode allows about one alarm a day, and **Force
      stop** cancels alarms until FamilyApp is opened again; some phone makers need FamilyApp set to
      "Don't optimise".

## 4. Battery

- [ ] Leave the emulator idle with 20+ reminders for an hour: `dumpsys alarm` shows one FamilyApp alarm,
      `dumpsys jobscheduler` none.
- [ ] Real phone (recommended): use FamilyApp normally for a day, then Settings → Battery → Battery usage:
      FamilyApp should be close to 0%.
- [ ] Real Pixel 6 or newer: Android Studio → **Power Profiler** while drawing and while idle.

## 5. App size

- [ ] Build → Analyze APK… → `app/build/outputs/apk/release/app-release-unsigned.apk` (build it with
      Build → Generate App Bundles or APKs, or `./gradlew assembleRelease`): about **6.2 MiB**
      (was 12.5 MiB).
- [ ] Settings → Apps → FamilyApp → Storage: note App size and User data before and after adding data.
- [ ] The shrunk app works: install **releaseCheck** (section 0), then use every screen, save a
      checklist item, a reminder (with an alert), a drawing and Save to Gallery.
- [ ] Optional automated check on the shrunk app: right-click `app/src/androidTest` → Run 'Tests in
      androidTest' (it adds one to-do called "Smoke test task").
