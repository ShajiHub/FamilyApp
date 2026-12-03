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

## 1a. Start fresh: delete your old test reminders (once)

Your earlier test reminders were saved with the old, confusing alert settings. To start clean
**without touching anything else**:

1. Run the **debug** build (section 0).
2. Home ⋮ → **Settings** → scroll to **For testing (debug builds only)** → **Delete test reminders**.
3. Read the message and tap **Delete**. (Cancel keeps everything.)

This removes every reminder in Reminders & Renewals, its history, its pending alerts and its
notifications. **Chores, habits (and their history), family members, checklists, calendar events,
drawings, meals and settings are kept.** The button exists only in debug builds and only runs when
you press it; it is never part of an update.

## 1b. The simple reminder form

- [ ] Reminders & Renewals → Add a reminder → any area → **My own reminder**: the form shows Title,
      **Date**, **When to remind me**, Repeat, For and **Send me a reminder**. No alert days or alert time.
- [ ] Set today and a time **3 minutes from now**. The line under the switch says "You'll get a
      notification on … at …". Save. **The notification arrives at that time.** (This is the case that
      failed before.)
- [ ] Settings → **Next reminder** shows that date and time, "on time" or "may be a few minutes late".
      If it says "may be a few minutes late", tap **Allow on-time reminders** and allow it.
- [ ] Choose a time that has already passed: the form says so instead of saving a reminder that would
      never ring.
- [ ] Documents & cards → Passport renewal: **Also remind me earlier** is ticked (about 6 months,
      about 3 months and 30 days before, at the same time of day). Untick it to get only the date.
- [ ] Settings no longer has **Alert time**.

## 1c. Snooze, Done, Reschedule

- [ ] When a reminder notifies, it has **Done**, **Snooze 10 min** and **Reschedule**.
- [ ] Snooze: it comes back 10 minutes later. After the **third** snooze, only Done and Reschedule
      remain. The reminder's date never changes and nothing is marked done.
- [ ] Tap the notification: **Due now** lists it with Done, Snooze 10 min and Reschedule.
- [ ] **Reschedule** (on a reminder in Due now, or the button on its notification) opens **that
      reminder's** Reschedule box with its title, date and time already filled in. Change the date
      and time and tap **Save**: you stay on Due now, only that reminder moves (another reminder due
      at the same time stays as it was), and it notifies at the new time with 3 snoozes again.
- [ ] **Cancel** in the Reschedule box changes nothing.
- [ ] A repeating reminder (e.g. monthly): Reschedule moves just this date; History is unchanged.
- [ ] Two reminders at the same minute: one sound, one group; Snooze or Done on one leaves the other.
- [ ] A daily reminder: Done moves it to tomorrow at the same time, with 3 snoozes again.

## 1d. Timer: My Routines

- [ ] Daily Life → Timer → **My Routines** → **Add a routine**: "Reading", 20 minutes. Add "Exercise", 15.
- [ ] Tap **Reading**: the Timer starts at 20:00 and shows "Reading". Pause, Resume and Reset work as
      before; with a 1-minute routine the gentle chime plays at the end.
- [ ] ⋮ on a routine: Edit (new name or minutes), Move up / Move down, Delete (asks first).
- [ ] Close FamilyApp completely and reopen: the routines are still there, in your order.
- [ ] With Settings → "Alert when the timer finishes" on, start a routine and leave the app:
      the "Time's up" notification names the routine.

## 1e. Healthy Habits: several reminder times

- [ ] Daily Life → Healthy Habits → add "Drink water". **Remind me** is off at first (no notifications
      until you turn it on).
- [ ] Turn on Remind me: one time appears. Tap it to change it to a few minutes from now, then
      **Add a time** twice more (e.g. +5 and +10 minutes). ✕ removes a time (one always stays).
- [ ] Each time, a notification arrives (Done, Snooze 10 min; no Reschedule for habits). It does
      **not** tick the habit by itself.
- [ ] Tick the habit for today: no more nudges today; the same times come back tomorrow.
- [ ] Don't tick it: the reminders still come tomorrow (habits are daily).
- [ ] A habit and a family reminder at the same minute: one grouped notification.
- [ ] Another habit with its own times, and one with Remind me off: each behaves on its own.
- [ ] Restart the emulator between two times: the next one still arrives; a missed one shows once.
- [ ] The habit's 7-day dots and history are unchanged after editing its times.

## 1f. Family Planner

- [ ] Home → Family Planner shows **Monthly Schedule** and **Reminders & Renewals** (no separate
      Library card). Reminders & Renewals → Library chip still lists library books with Returned,
      Renewed, Snooze and Reschedule.

## 2. Reminders: one alarm, several at the same time

Settings → turn on **Reminder alerts**. For on-time alerts, also allow **Alarms & reminders**
(Settings → Allow exact timing). In each test set **Date** and **When to remind me** a
few minutes ahead.

- [ ] **Two at the same minute** (e.g. "Doctor appointment" and "Library book return" at 9:00 or a
      time 3 minutes away): **one** sound; the shade shows "2 reminders", and expanding it shows both,
      each with its own **Done**, **Snooze 10 min** and **Reschedule**.
- [ ] Lock the phone first: the lock screen shows only "2 little reminders from FamilyApp".
- [ ] **Done** on one: only that one is completed (check its History); the other stays.
- [ ] **Snooze 10 min** on the other: it comes back 10 minutes later, by itself.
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
