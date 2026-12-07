# FamilyApp

FamilyApp is an Android app that helps a family organise everyday life in one place: schedules, reminders and renewals, meals, chores, healthy habits, to-dos, smart checklists, reading and drawing.

It is written in Java with XML layouts, works fully offline, needs no account, and uses only free, open-source components.

<p>
  <img src="docs/screenshots/home.png" width="180" alt="Home screen">
  <img src="docs/screenshots/meal_planner.png" width="180" alt="Meal Planner">
  <img src="docs/screenshots/schedule.png" width="180" alt="Monthly Schedule">
  <img src="docs/screenshots/todo.png" width="180" alt="To-do List">
</p>
<p>
  <img src="docs/screenshots/checklists.png" width="180" alt="Checklists">
  <img src="docs/screenshots/reading_log.png" width="180" alt="Reading Log">
  <img src="docs/screenshots/timer.png" width="180" alt="Timer">

</p>

## Features

| Feature | Screen | What it does |
|---|---|---|
| **Home** | `MainActivity` | Today summary (events, tasks, chores, habits, reminders coming up this week, lunch, running or finished timers) and six areas: Daily Life, Family Planner, Smart Checklists, Hobbies & Business, Family Hub, Learning Hub. |
| **Chores** | `ChoresActivity` | Household jobs for each family member, repeating daily/weekly/monthly, optional reminder, "do it tomorrow", and encouraging stars for the week. |
| **Healthy Habits** | `HabitsActivity` | Daily habits (water, outdoor play, reading, bedtime…) ticked off each day, with a 7-day progress row, and optional reminders at one or more times a day (e.g. 9:00, 12:00 and 15:00). |
| **Monthly Schedule** | `viewCalendar` | Family calendar: events with time, notes and who they're for; "Also add to phone calendar" on each event; the day's reminders below its events. |
| **Reminders & Renewals** | `RemindersActivity`, `ReminderEditor` | One simple screen and one short form for every family reminder: a title, a date and "When to remind me" (the exact notification time), repeat, who it's for, and Snooze 10 min (up to 3 times), Done or Reschedule from the notification. Optional ready-made ideas in 13 areas: documents and cards (passport, health card, driver's licence...), library, health appointments, home and safety, school, bills, vehicle, family time, pets, garden, hobbies, digital life, food and supplies. Done / Returned / Renewed, remind me tomorrow, choose another date, history, archive, restore, delete (asks first). Gentle wording; alerts can be turned off per area. Family Time and Hobby Reminders open it filtered to their area; Library is a category inside it. |
| **Meal Planner** | `MealPlanner` | Spin the wheel or pick today's lunch from the family's own menu (2–16 foods). |
| **Timer** | `FamAppTimer`, `timer/` | Several timers at once, each with its own countdown and Pause/Resume, Reset and Stop. **+ New timer** with a name, hours, minutes and seconds and who it's for: **Save** (to My Routines), **Save & start**, or **Start once** (a temporary timer, not saved). **My Routines**: Get Ready, Screen Time, Clean Up and your own, tap to start; edit, reorder, delete. A running or paused timer can be edited (✏️). Finished timers stay as "Time's up!" cards until dismissed. Optional gentle chime, notifications and voice. See [Timer](#timer) below. |
| **To-do List** | `ToDoList` | Tasks with who they're for; ticked tasks stay until cleared. |
| **Smart Checklists** | `CheckList`, `ChecklistActivity`, `ChecklistTemplatesActivity` | Every list with its progress ("5 of 12 completed"). Clean tick boxes, an "Add new item" field, and a ⋮ menu for edit (with a short note) and delete. Rename, duplicate (for example for each child), start again, archive, restore and delete. 12 templates: Spring, Summer, Fall, Winter, Back to school, Grocery, Travel, Birthday and holidays, First aid, Emergency, Household maintenance, Family celebration. |
| **Creative Whiteboard** | `whiteboard/` | Draw with pencils, brushes, an eraser, lines, rectangles, circles and stars in 13 colours; undo and redo; starter scenes (garden, nature, space, roads); save, reopen, rename, duplicate, delete and save to the Gallery. |
| **Kids Activities** | `ActivitiesFun` | Random indoor and outdoor activity ideas. |
| **Reading Log** | `Reading` | Books, pages read and progress. |
| **Family Members** | `FamilyMembersActivity` | Names or nicknames, an avatar and a role; archive or delete without losing anyone's items. |
| **Settings** | `SettingsActivity` | Reminder alerts and the next scheduled reminder (on time or approximate), lock-screen privacy, alerts per reminder area, timer alerts, gentle sounds and the optional timer voice. |
| **Contact Us / About** | `ContactUs`, `AboutActivity` | Message form via the phone's email app; branding, version, privacy and credits. |

### Timer

- **Several timers at once:** up to 10 timers can be running, paused or finished at the same time.
  Starting, pausing or editing one never changes another. Finished cards count toward the 10 until you
  dismiss them.
- **+ New timer:** a name (up to 40 characters), a length from 1 second to 23:59:59, and optionally
  a family member.
  - **Save** adds it to My Routines.
  - **Save & start** adds it and starts it.
  - **Start once** starts a temporary timer without adding it to My Routines.
- **My Routines:** up to 50 saved timers. Tap one to start it; the same routine can run more than
  once. ⋮ gives Edit, Move up/down and Delete (asks first). Timers already running keep going if
  their routine is edited or deleted. Get Ready, Screen Time and Clean Up are copied once from the
  older Timer, with the lengths the family had set.
- **Editing a running or paused timer (✏️):** opens the same form with that timer's name, length
  and member, with **Save changes** and **Cancel**.
  - Changing only the name or member keeps its countdown.
  - A new length restarts a running timer from the new length; a paused timer stays paused at the
    new length.
  - Only that timer changes, never My Routines.
  - If the timer finished or was stopped while the form was open, it isn't changed or restarted.
- **When a timer finishes:**
  - **On the Timer screen:** it turns into a "Time's up!" card and plays the chime (if switched on).
  - **With FamilyApp closed:** you get a "Time's up" notification only if Settings → **Alert when
    the timer finishes** is on (off by default, and never switched on by FamilyApp).
    - Timers that finish together share one sound and one group.
    - Tapping a notification opens the Timer at that card.
    - On the lock screen, names are hidden unless "Show details on the lock screen" is on.
    - With alerts off, nothing wakes the phone; finished timers show as finished when the Timer is
      opened.
- **Optional voice:** Settings → **Say the timer's name** (off by default) says "Bath timer has
  finished" using Android's built-in Text-to-Speech.
  - Several timers finishing together are said in one sentence; later ones wait their turn.
  - It uses only an English voice already installed on the phone, never an online voice, so nothing
    goes over the internet. Without one, the gentle chime plays instead. **Hear the voice** tries it.
  - The voice waits for the chime to finish.
- **Sound rules:** the chime, the notification and the voice follow the phone.
  - Nothing in Silent or Vibrate.
  - Nothing in Do Not Disturb unless your Do Not Disturb settings let alarms through.
  - The voice is never used during a call.
  - On a locked phone, the voice says only "A FamilyApp timer has finished" unless lock-screen
    details are on.
  - FamilyApp never overrides these and asks for no permission to do so.
- **Best effort in the background:**
  - All timers share one alarm, set for whichever finishes first; there's no foreground service.
  - Without Settings → Alarms & reminders, alerts may be a few minutes late.
  - Android's Restricted battery mode, Force stop or Doze can delay or prevent the background
    notification and voice. The timer itself is never lost: it shows as finished when the Timer is
    opened.
  - Background speech stops after at most 9 seconds.
- **Restarts and clock changes:**
  - Running timers carry on after closing FamilyApp, a restart or an app update.
  - A timer that finished while the phone was off is shown once (the voice doesn't speak for it).
  - Changing the clock or time zone doesn't move a running timer.

### Design

- One font throughout (Poppins, bundled so it works offline) and one colour palette, with a dark mode.
- Shared styles for headings, buttons, cards, text fields and spacing.
- Every screen has a title bar with a Back arrow.
- Layouts for phones and tablets, in portrait and landscape.

## Your data

Everything the family enters stays on the phone and works without internet:

| What | Where it is kept |
|---|---|
| Schedule events, to-do tasks, checklists and their items, food menu, daily lunch picks, books, family members, reminders, chores, habits and their history, drawing names | Room (SQLite) database `family.db` |
| Whiteboard drawings (editable strokes and shapes) and their previews | App-private files in `files/drawings/` |
| Timers (running, paused, finished) and My Routines | SharedPreferences file `timer`: a versioned record (`timers_v2`) with the copy from just before the last change |
| Unsent Contact Us message | SharedPreferences |

Rules the app follows:

- Nothing is deleted automatically. Deleting always asks first, and Cancel keeps the item.
- Default checklists and the food menu are added once, for first-time users, and never re-added over your changes.
- Data saved by version 1.1 (SharedPreferences) is copied into the database once on the first launch after updating. The old copy is kept as a backup.
- The database has no "destructive migration": a future version that changes the database must include a migration. The schema is exported to `app/schemas/`.
- Deleting a drawing removes only FamilyApp's copy. Pictures already saved to the Gallery stay.
- Reminders store only a title, a date (and optional time), an optional nickname and an optional short note. FamilyApp never asks for ID, card, licence or account numbers, passwords, medical records, addresses or birthdays, and gently warns if a title or note looks like an ID or account number.
- Timers and My Routines are never removed by FamilyApp: finished timers stay until dismissed, and
  routines until deleted. If the timer details can't be read, FamilyApp goes back to the copy from
  before the last change, keeps the unreadable details on the phone and says so on the Timer screen.
  Timers saved by a newer version of FamilyApp are never overwritten. The older Timer's settings are
  copied once and left in place.
- If the phone is lost, broken or reset, FamilyApp's data can only come back from Android's own backup (if it was on). A FamilyApp backup file is designed (see `docs/BACKUP_RESTORE_DESIGN.md`) and planned before public release.

## Contact details

The original app had no email address or phone number, so none are shown. To show them, fill in these two lines in `app/src/main/res/values/strings.xml`:

```xml
<string name="contact_email_address" translatable="false">you@example.com</string>
<string name="contact_phone_number" translatable="false">+1 555 0100</string>
```

When set, tapping them opens the email or phone app, and the message form addresses emails there. When left empty, the form still opens the email app and the person chooses the recipient.

## Tech stack

- **Language:** Java 17, XML layouts
- **UI:** Material Components 3, RecyclerView, CalendarView, custom `FoodWheelView`
- **Storage:** Room 2.6 (SQLite), SharedPreferences, app-private files
- **Whiteboard:** custom drawing view; editable JSON drawing files; `MediaStore` for Save to Gallery (Android 10+)
- **Reminders:** one AlarmManager alarm for all reminder alerts (exact when "Alarms & reminders" is allowed, otherwise approximate but allowed in Doze), restored after restarts, updates and time-zone changes; several reminders at the same time share one grouped notification. WorkManager is still included (unused) until the new alarms are confirmed on devices.
- **Libraries:** AndroidX AppCompat, Activity, Core Splashscreen, Material Components, ConstraintLayout, RecyclerView, Room, Lifecycle, WorkManager (all free and open source)
- **Build:** Gradle 8.14.3, Android Gradle Plugin 8.13.2; release builds shrunk with R8 (about 6.2 MiB); a `releaseCheck` build (shrunk, debug-signed) for testing over existing data
- **SDK:** minimum Android 5.0 (API 21), target and compile Android 16 (API 36); edge-to-edge screens on every version
- **Permissions:** notifications (asked only when alerts are turned on), exact alarms for the Timer (optional), and restoring the Timer alarm after a restart. The timer voice needs no permission; the manifest only declares (in `<queries>`) that FamilyApp looks for the phone's Text-to-Speech app. WorkManager (the reminder library) also adds wake-lock, network-state and foreground-service permissions, which it uses only to run reminders reliably. No camera, storage, contacts, location or internet permission.
- **Tests:** Robolectric

## Project structure

```
FamilyApp/
├── app/
│   ├── build.gradle
│   ├── schemas/                            # Database versions (for safe upgrades)
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/com/shajitha/familyapp/
│       │   │   ├── MainActivity.java       # Home screen
│       │   │   ├── BaseActivity.java       # Title bar with Back arrow for every screen
│       │   │   ├── viewCalendar.java       # Monthly Schedule
│       │       │   │   ├── MealPlanner.java        # Lunch wheel and food menu
│       │   │   ├── FoodWheelView.java      # The wheel, drawn in code
│       │   │   ├── FamAppTimer.java        # Timer screen: Active Timers and My Routines
│       │   │   ├── timer/                  # Timers and routines (TimerStore), the timer alarm, notifications, voice
│       │   │   ├── ToDoList.java           # To-do list
│       │   │   ├── CheckList.java          # Smart Checklists: all lists
│       │   │   ├── ChecklistActivity.java  # One checklist
│       │   │   ├── ChecklistTemplates*.java # Checklist templates and their screen
│       │   │   ├── RemindersActivity.java  # Reminders & Renewals
│       │   │   ├── ReminderEditor.java     # The one add/edit reminder form
│       │   │   ├── ChoresActivity.java     # Chores
│       │   │   ├── HabitsActivity.java     # Healthy habits
│       │   │   ├── RoutineEditor.java      # Add/edit dialog for chores and habits
│       │   │   ├── whiteboard/             # Creative Whiteboard: model, canvas, templates, files, screens
│       │   │   ├── reminders/              # Reminder engine, templates, notifications, sounds
│       │   │   ├── ActivitiesFun.java      # Kids' activity ideas
│       │   │   ├── Reading.java            # Reading log
│       │   │   ├── ContactUs.java          # Contact form and credits
│       │   │   ├── Dialogs.java            # Shared edit and delete-confirmation dialogs
│       │   │   ├── FamilyStore.java        # Version 1.1 storage (read once, to copy into the database)
│       │   │   └── data/                   # Room database: tables, queries, first-run setup
│       │   ├── assets/licenses/            # Font licence
│       │   └── res/
│       │       ├── layout/  layout-land/   # Portrait and landscape screens
│       │       ├── values/                 # Strings, colours, themes, styles, spacing
│       │       ├── values-night/           # Dark mode colours
│       │       ├── values-sw600dp/ ...     # Tablet spacing
│       │       ├── drawable/               # Icons (Material Icons)
│       │       ├── drawable-nodpi/         # Pictures (never rescaled)
│       │       └── font/                   # Poppins
│       └── test/                           # Robolectric tests
├── docs/screenshots/
├── build.gradle
├── settings.gradle
└── gradle/wrapper/
```

## Getting started

1. Clone the repository:
   ```bash
   git clone https://github.com/ShajiHub/FamilyApp.git
   ```
2. Open the `FamilyApp` folder in Android Studio (Ladybug 2024.2 or newer).
3. If sync fails with "Incompatible Gradle JVM version", go to **Settings → Build, Execution, Deployment → Build Tools → Gradle** and set **Gradle JDK** to a Java 17 or 21 JDK (use **Download JDK…** if none is listed).
4. Run the `app` configuration on an emulator or device with Android 5.0 or later.

## Running the tests

```bash
./gradlew testDebugUnitTest
```

In Android Studio, right-click `app/src/test` and choose **Run 'Tests in test'**.

To run the unit tests, Android Lint and the shrunk `releaseCheck` build together, with a clear
PASS or FAIL for each and the full logs in `build/verify-logs/`:

```bash
scripts/verify.sh
```

`scripts/verify.sh lint-compare:<commit>` also lists which lint warnings are new compared with that
commit, and `scripts/verify.sh "tests:*TimerScreenTest"` runs selected test classes. Only one
verification runs at a time. It needs bash, git and Python 3 (macOS, Linux, or Git Bash on Windows).

| Test class | What it checks |
|---|---|
| `ScreensTest` | Every screen: adding, editing, deleting (with Cancel), data kept after closing and reopening, rotation, landscape, small phone and tablet sizes, the meal wheel with 2, 3, 8 and 9 foods |
| `DataStorageTest` | Default lists, copying data from version 1.1 exactly once, user changes never overwritten, data kept after a restart |
| `ContactTest` | Contact form validation, the email app and the saved draft |
| `ChecklistsTest` | Checklists, ticks, add/edit/delete through the ⋮ menu, start again, duplicate, archive, restore, delete, templates for a child |
| `RemindersTest` | Reminder templates, the add form, the ID-number warning, Done / Returned / Renewed and history, remind later, archive, restore, delete, gentle wording, quiet areas, Home and Schedule |
| `ChoresHabitsTest` | Chores (repeat, history, stars, filter), habits (check-ins, 7-day progress) and the Home summary |
| `WhiteboardTest` | Drawing format, undo/redo, damaged files, saving and reopening, rotation, rename, duplicate, delete, Gallery export |
| `ReminderFormTest`, `ReminderSnoozeTest` | The simple form notifies at exactly the chosen date and time (the Pixel 8 regression), early reminders for renewals, passed times refused, Snooze 10 min up to 3 times, Done/Reschedule independently, older reminders unchanged, deleting test reminders keeps everything else |
| `ReminderAlarmsTest` | The one reminder alarm: several reminders at the same minute (one grouped notification), different times on one day, independent Done/Tomorrow, restarts, late delivery, time zones, daylight saving, no duplicates |
| `TimerScreenTest`, `TimerStoreTest`, `TimerAlarmsTest` | Several timers at once with their own Pause/Resume/Reset/Stop (starting one never stops another, including after leaving and reopening the screen), New timer (hours, minutes, seconds), Save, Save & start and Start once, editing a running or paused timer (Cancel, other timers unaffected, My Routines unchanged, the alert at the new time, a timer finishing while the form is open), finished cards and Dismiss, My Routines (edit, reorder, delete, family members), the older presets copied once with their lengths, the 10-timer and 50-routine limits, damaged-data recovery, the one timer alarm and grouped notifications kept apart from reminders |
| `TimerVoiceTest` | The optional timer voice: off by default, one sentence for timers finishing together, queued announcements, Silent, Vibrate, Do Not Disturb and calls, names hidden on a locked phone, no speech app, online or missing voices, the chime instead and never twice, the voice released afterwards |
| `SystemBarsTest` | Edge-to-edge: title bar, content and Home clear of the status bar, navigation bar and cutouts |
| `ReminderSchedulingTest`, `RecurrenceTest`, `DatabaseMigrationTest`, `FamilyMembersTest`, `SettingsTest`, `SecurityTest` | Reminders and notifications, repeat dates, database upgrades and backups, family members, settings, security and privacy |
| `ScreenshotTest` | Draws every screen to `app/build/screenshots/` in portrait, landscape, dark mode and on a small phone |

These tests run on a simulated phone. Notifications, alarms, the email app, the calendar app, the Gallery, sounds and Text-to-Speech are replaced by stand-ins, so they also need checking on a real device or emulator (see `docs/PHASE4_1_DEVICE_TESTING.md`).

## Roadmap

Ideas for future versions:

- Encrypted backup and restore to a file you choose (designed in `docs/BACKUP_RESTORE_DESIGN.md`)
- Creative Whiteboard: movable objects and sticker templates
- Hobby Projects and Passion to Business
- Optional shared family sync across phones

## Credits

- Font: [Poppins](https://github.com/itfoundry/Poppins), SIL Open Font License 1.1
- Icons: [Material Icons](https://github.com/google/material-design-icons), Apache License 2.0

## Author

Developed by [ShajiHub](https://github.com/ShajiHub).
