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

## 1d. Timer: several timers, My Routines, Start once, editing and voice

**Status:** the automated tests pass on a simulated phone. The family has used the new Timer on a
Pixel 8 emulator (API 36). It has **not yet been checked on a real phone**, so the boxes below are
still to be ticked. Notifications, sounds, the voice, Do Not Disturb, restarts and battery limits can
only really be checked on an emulator or phone.

**Emulator or real phone?**

- **Emulator (Pixel 8, API 36):** use a system image **with Google Play**, which includes
  *Speech Services by Google*. Sound comes through the computer's speakers.
  - Silent, Vibrate and Do Not Disturb are in the quick settings (swipe down twice).
  - Set a screen lock (Settings → Security) so the lock-screen checks mean something.
  - **Power** (or `adb shell input keyevent 26`) locks the screen.
- **Real phone (recommended at least once):** the only place to judge real loudness, real battery
  limits and phone-maker changes (some makers stop background apps more strongly; FamilyApp may then
  need "Don't optimise" in the phone's battery settings).

### Saved data and upgrading (do this first)

- [ ] If a phone or emulator still has the **previous** Timer (one dial and three presets), run this build over it (don't uninstall or
      clear data). My Routines shows Get Ready, Screen Time and Clean Up **with the lengths you had
      set**, then your own routines, each once.
- [ ] A timer that was **running** in the old version carries on with the same end time. If it
      already ended during the update, it shows once as a "Time's up!" card. Nothing rings twice.
- [ ] Close FamilyApp completely (swipe it away from Recents), reopen it, and restart the
      emulator: no routine appears twice, and every timer is still there with the right time.
- [ ] Run the build again over itself (an app update): timers and routines are unchanged.

### Several timers at once

- [ ] Start **Cooking** (20 min), then **Reading** (30 min), then a third timer. All three count
      down. Starting one never stops or changes another.
- [ ] Pause one: only that one stops. Resume, Reset and Stop also act on just their own card.
- [ ] Start the same routine twice: two separate cards.
- [ ] Press Home, wait a minute, and come back: running timers are a minute further on, paused ones
      unchanged.
- [ ] Rotate to landscape: Active Timers and My Routines side by side, timers unchanged.
- [ ] Home shows the timer line ("2 timers running · next ends in …", "Timer paused · …" or
      "2 timers finished"). Tapping it opens the Timer.
- [ ] Start timers until there are 10 (finished cards count): the 11th gives a friendly message,
      and nothing is removed.

### New timer, Save, Save & start and Start once

- [ ] **+ New timer**: a name, hours, minutes, seconds and an optional "For" family member.
      0:0:0, 24 hours, 60 minutes or an empty name are refused with a message, and the form stays
      open.
- [ ] **Save** adds it to My Routines without starting it.
- [ ] **Save & start** adds it and starts it.
- [ ] **Start once** starts it; it is **not** in My Routines, and Stop or Dismiss leaves nothing
      behind.
- [ ] Editing a routine from My Routines (⋮ → Edit) shows no Start once button.
- [ ] With 50 routines, Save explains the limit and keeps what you typed.

### Editing a running or paused timer (✏️)

- [ ] ✏️ is on running and paused cards only (not "Time's up!" cards). TalkBack reads it as
      "Edit, <name>".
- [ ] The form is filled in with the timer's name, length and member, with **Save changes** and
      **Cancel** only.
- [ ] Change only the name or member: the countdown continues unchanged.
- [ ] Change the length of a **running** timer: it starts again from the new length. The other
      timers carry on.
- [ ] Change the length of a **paused** timer: it stays paused at the new length and shows
      "Paused · Resume".
- [ ] Cancel changes nothing.
- [ ] Edit a timer started from a routine: the routine in My Routines keeps its name and length.
- [ ] Open ✏️ on a timer about to finish, wait until it says "Time's up!", then tap Save changes:
      the form closes with "… has already finished, so it wasn't changed", and nothing restarts.

### Finishing on screen, and the chime

- [ ] Let a 1-minute timer finish with the Timer open: a gentle chime, and the card turns green
      with "Time's up!". It stays until **Dismiss** (or **Dismiss all finished**).
- [ ] Settings → **Timer chime** off: the card still appears, without sound.
- [ ] The screen stays on while a timer runs on the Timer screen.

### Notifications (FamilyApp closed)

- [ ] With Settings → **Alert when the timer finishes** off: starting the first timer shows a short
      "Timers ring here" note once, with Open Settings. It never switches alerts on.
- [ ] Alerts off, leave the app until a timer finishes: no notification. The card shows "Time's
      up!" when you reopen the Timer.
- [ ] Turn alerts on (allow notifications), start two 1-minute timers together, and leave the app:
      **one** sound, a "2 timers finished" group, and "Time's up: <name>" for each.
- [ ] Tap one: the Timer opens at that card.
- [ ] Lock the phone first: the lock screen says only "2 timers from FamilyApp finished", unless
      Settings → **Show details on the lock screen** is on.
- [ ] Shorten a running timer with ✏️, then leave the app: the notification comes at the **new**
      time, with the new name, once, and nothing comes at the old time.
- [ ] Turn notifications off for FamilyApp in the phone's settings: timers still finish and show as
      finished, with no notification.

### Optional voice (offline)

- [ ] Phone Settings → System → Languages → **Text-to-speech output**: Speech Services by Google
      with an **English** voice installed. (Installing a voice is done by the phone, once, from
      that screen. FamilyApp never downloads anything.)
- [ ] FamilyApp Settings: **Say the timer's name** is **off** at first.
- [ ] **Hear the voice** says "Brush teeth timer has finished" (and doesn't switch the voice on).
- [ ] Turn it on, keep the Timer open and let a timer finish: the chime, then "<name> timer has
      finished".
- [ ] Three timers finishing at the same moment: one sentence ("3 timers have finished: …"), no
      voices over each other.
- [ ] With alerts on, FamilyApp closed and the phone unlocked: the notification, then the name.
- [ ] Locked phone, lock-screen details off: "A FamilyApp timer has finished" (no name).
- [ ] Turn on airplane mode: the voice still works (offline).
- [ ] No usable voice (for example disable Speech Services by Google in Settings → Apps, if your
      phone allows it, and enable it again afterwards): Hear the voice explains that no offline
      English voice is installed, and finishing timers play the chime instead.
- [ ] During a phone call (on the emulator: Extended controls → Phone → Call device, then **answer**
      the call): nothing is said. A call that is only ringing doesn't count as a call.
- [ ] Music playing: the voice speaks over it at notification volume; the music isn't lowered.
- [ ] Background speech is best effort. If the phone delays FamilyApp's alarm (Doze, exact alarms
      off) or stops it, the name may not be said. The notification and "Time's up!" card still
      appear.

### Silent, Vibrate and Do Not Disturb

Test each with the Timer open **and** with FamilyApp closed (alerts on, voice on):

- [ ] **Silent:** no chime and no voice. The card and the notification still appear.
- [ ] **Vibrate:** no chime and no voice. The phone may vibrate, as Android decides.
- [ ] **Do Not Disturb**, alarms **not** allowed: no chime and no voice. (Where to switch alarms
      off depends on the Android version: on Android 15 and 16 it is Settings → Modes → Do Not
      Disturb; on older versions, Settings → Sound → Do Not Disturb.)
- [ ] **Do Not Disturb with Alarms allowed:** the chime and voice play, as Android lets timers
      through.
- [ ] FamilyApp never changes these settings and asks for no Do Not Disturb permission.

### Restarts, Doze and clock changes

- [ ] Restart the emulator (`adb reboot`) with timers running: after starting up they still count
      down to the same end, and the alarm is set again.
- [ ] Turn the emulator off past a timer's end, then on: it shows **once** as "Time's up!" (a
      notification if alerts are on). The voice doesn't speak for it.
- [ ] With a timer running in the background, `adb shell am kill com.shajitha.familyapp`: the
      notification still comes at the end.
- [ ] Doze: start a 10-minute timer, lock, `adb shell dumpsys deviceidle force-idle`. It still
      notifies, possibly a few minutes late without Alarms & reminders. Then
      `adb shell dumpsys deviceidle unforce`.
- [ ] Change the time or time zone while a timer runs: its time left doesn't jump.
- [ ] `adb shell dumpsys alarm | grep -A3 familyapp`: at most one timer alarm (only while a timer
      runs and alerts are on) and one reminder alarm.
- [ ] A timer and a reminder at the same minute: separate notifications, and Done, Snooze and
      Reschedule on the reminder still work.

### Display and accessibility

- [ ] Dark mode, the largest font, a small screen and landscape: cards, buttons and the form are
      readable and nothing is cut off. A long name may wrap onto two lines beside the time.
- [ ] TalkBack: "Active Timers" and "My Routines" are headings, and each button says what it does
      and for which timer.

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

Shows FamilyApp's alarms: at most **one** reminder alarm (plus one Timer alarm, only while a timer runs and "Alert when the timer finishes" is on).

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
