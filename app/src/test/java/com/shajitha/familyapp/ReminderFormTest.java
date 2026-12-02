package com.shajitha.familyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.DatePickerDialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.content.Context;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.NotificationCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.Configuration;
import androidx.work.testing.SynchronousExecutor;
import androidx.work.testing.WorkManagerTestInitHelper;

import com.google.android.material.textfield.TextInputLayout;
import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.data.Checklist;
import com.shajitha.familyapp.data.DataSetup;
import com.shajitha.familyapp.data.FamilyDao;
import com.shajitha.familyapp.data.FamilyMember;
import com.shajitha.familyapp.data.Recurrence;
import com.shajitha.familyapp.data.Reminder;
import com.shajitha.familyapp.data.ReminderHistory;
import com.shajitha.familyapp.data.ScheduleEvent;
import com.shajitha.familyapp.reminders.ReminderAlarms;
import com.shajitha.familyapp.reminders.ReminderScheduler;
import com.shajitha.familyapp.reminders.ReminderSettings;
import com.shajitha.familyapp.reminders.ReminderTemplates;
import com.shajitha.familyapp.reminders.Reminders;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.shadows.ShadowDialog;

import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The simple reminder form: the chosen date and "When to remind me" are exactly when the
 * notification comes. Reproduces the Pixel 8 problem (a reminder set for a few minutes ahead never
 * notified, because the alert used separate "days before" and "alert time" settings).
 */
@RunWith(AndroidJUnit4.class)
public class ReminderFormTest {

    private Context context;
    private FamilyDao dao;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        AppDatabase.useDirectExecutorsForTests();
        AppDatabase.resetForTests();
        dao = AppDatabase.get(context).dao();
        WorkManagerTestInitHelper.initializeTestWorkManager(context, new Configuration.Builder()
                .setMinimumLoggingLevel(Log.ERROR).setExecutor(new SynchronousExecutor()).build());
        shadowOf((Application) context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        ReminderSettings.setAlertsEnabled(context, true);
    }

    @After
    public void tearDown() {
        ReminderScheduler.setTimeForTests(null);
        AppDatabase.resetForTests();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static AlertDialog dialog() {
        idle();
        AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(d);
        return d;
    }

    /** A time {@code minutes} from now, as {date, "HH:mm"} (tomorrow at 10:00 late at night). */
    private static String[] inMinutes(int minutes) {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.MINUTE, minutes);
        c.set(Calendar.SECOND, 0);
        String date = new Recurrence.Day(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)).toString();
        if (!date.equals(DataSetup.today())) {
            return new String[]{Recurrence.Day.parse(DataSetup.today()).plusDays(1).toString(), "10:00"};
        }
        return new String[]{date, String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))};
    }

    private static long moment(String date, String time) {
        return Recurrence.alertMoment(Recurrence.Day.parse(date), 0, time, TimeZone.getDefault());
    }

    /** Taps the date field and picks {@code date}. */
    private static void pickDate(AlertDialog form, String date) {
        form.findViewById(R.id.reminderDate).performClick();
        idle();
        DatePickerDialog picker = (DatePickerDialog) ShadowDialog.getLatestDialog();
        Recurrence.Day d = Recurrence.Day.parse(date);
        picker.updateDate(d.year, d.month - 1, d.day);
        picker.getButton(DatePickerDialog.BUTTON_POSITIVE).performClick();
        idle();
    }

    /** Taps "When to remind me" and picks {@code hhmm}. */
    private static void pickTime(AlertDialog form, String hhmm) {
        form.findViewById(R.id.reminderTime).performClick();
        idle();
        TimePickerDialog picker = (TimePickerDialog) ShadowDialog.getLatestDialog();
        int[] t = Recurrence.parseTime(hhmm);
        picker.updateTime(t[0], t[1]);
        picker.getButton(TimePickerDialog.BUTTON_POSITIVE).performClick();
        idle();
    }

    /** Add a reminder → (area) → (template or "My own reminder"); returns the form. */
    private static AlertDialog openForm(RemindersActivity a, String area, int choice) {
        RecyclerView rv = a.findViewById(R.id.screenList);
        rv.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        rv.layout(0, 0, 1080, 4000);
        idle();
        rv.findViewHolderForAdapterPosition(0).itemView.findViewById(R.id.remindersAdd).performClick();
        AlertDialog areas = dialog();
        shadowOf(areas.getListView()).performItemClick(ReminderTemplates.AREAS.indexOf(ReminderTemplates.area(area)));
        AlertDialog templates = dialog();
        if (templates.getListView() != null) {
            shadowOf(templates.getListView()).performItemClick(choice);
            return dialog();
        }
        return templates; // an area without templates opens the form directly
    }

    private static void save(AlertDialog form) {
        form.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
    }

    private List<Notification> shown() {
        return shadowOf((NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE)).getAllNotifications();
    }

    // ---------- The Pixel 8 problem ----------

    @Test
    public void myOwnReminderForAFewMinutesFromNowNotifiesThen() {
        String[] when = inMinutes(3);
        try (ActivityScenario<RemindersActivity> s = ActivityScenario.launch(RemindersActivity.class)) {
            s.onActivity(a -> {
                idle();
                AlertDialog form = openForm(a, ReminderTemplates.HEALTH, 0); // "My own reminder"
                ((EditText) form.findViewById(R.id.reminderTitleInput)).setText("Call the dentist");
                // The form has no separate alert days or alert time any more.
                assertNull(form.findViewById(R.id.settingNextAlert));
                assertEquals(a.getString(R.string.reminder_when),
                        ((TextInputLayout) form.findViewById(R.id.reminderTimeLayout)).getHint().toString());
                pickDate(form, when[0]);
                pickTime(form, when[1]);
                String summary = ((TextView) form.findViewById(R.id.reminderAlertSummary)).getText().toString();
                assertTrue(summary, summary.contains(RoutineEditor.formatTime(a, when[1])));
                save(form);
                assertFalse("saved", form.isShowing());
            });
        }
        Reminder r = dao.familyRemindersNow().get(0);
        assertEquals(when[0], r.dueDate);
        assertEquals(when[1], r.dueTime);
        assertEquals("notify at exactly the chosen time", when[1], r.alertTime);
        assertEquals("0", r.alertDays);
        long at = moment(when[0], when[1]);
        assertEquals("the one alarm is set for that moment (it was never set before the fix)", at, ReminderAlarms.nextAlarm(context));

        // When that moment comes, the notification shows, with the chosen time in it.
        ReminderScheduler.setTimeForTests(at);
        assertEquals(1, ReminderAlarms.deliverDue(context));
        Notification n = shown().get(0);
        assertEquals("Call the dentist", n.extras.getString(NotificationCompat.EXTRA_TITLE));
        assertTrue(n.extras.getString(NotificationCompat.EXTRA_TEXT).contains(RoutineEditor.formatTime(context, when[1])));
    }

    @Test
    public void anAppointmentTemplateNotifiesOnItsDateAtItsTime() {
        String tomorrow = Recurrence.Day.parse(DataSetup.today()).plusDays(1).toString();
        try (ActivityScenario<RemindersActivity> s = ActivityScenario.launch(RemindersActivity.class)) {
            s.onActivity(a -> {
                idle();
                AlertDialog form = openForm(a, ReminderTemplates.HEALTH, 3); // Dental visit
                assertEquals("Dental visit", ((EditText) form.findViewById(R.id.reminderTitleInput)).getText().toString());
                CheckBox early = form.findViewById(R.id.reminderEarly);
                assertEquals("the day-before reminder is offered...", View.VISIBLE, early.getVisibility());
                assertFalse("...but not ticked for appointments", early.isChecked());
                pickDate(form, tomorrow);
                pickTime(form, "15:30");
                save(form);
            });
        }
        Reminder r = dao.familyRemindersNow().get(0);
        assertEquals("15:30", r.dueTime);
        assertEquals("0", r.alertDays);
        assertEquals(moment(tomorrow, "15:30"), ReminderAlarms.nextAlarm(context));
    }

    @Test
    public void renewalsKeepTheirEarlyRemindersAtTheSameTimeOfDay() {
        String expiry = Recurrence.Day.parse(DataSetup.today()).plusDays(200).toString();
        try (ActivityScenario<RemindersActivity> s = ActivityScenario.launch(RemindersActivity.class)) {
            s.onActivity(a -> {
                idle();
                AlertDialog form = openForm(a, ReminderTemplates.DOCUMENTS, 1); // Passport renewal
                CheckBox early = form.findViewById(R.id.reminderEarly);
                assertEquals(View.VISIBLE, early.getVisibility());
                assertTrue("on by default for renewals", early.isChecked());
                assertTrue(early.getText().toString(), early.getText().toString().contains(a.getString(R.string.alert_6_months)));
                pickDate(form, expiry);
                pickTime(form, "10:00");
                save(form);

                // A second one with the early reminders unticked: only the date itself.
                AlertDialog second = openForm(a, ReminderTemplates.DOCUMENTS, 2); // Health card renewal
                ((CheckBox) second.findViewById(R.id.reminderEarly)).setChecked(false);
                pickDate(second, expiry);
                pickTime(second, "10:00");
                save(second);
            });
        }
        Reminder passport = null, card = null;
        for (Reminder r : dao.familyRemindersNow()) {
            if (r.title.startsWith("Passport")) {
                passport = r;
            } else {
                card = r;
            }
        }
        assertEquals(new HashSet<>(java.util.Arrays.asList(0, 30, 90, 180)), new HashSet<>(Recurrence.parseAlertDays(passport.alertDays)));
        assertEquals("10:00", passport.alertTime);
        assertEquals("0", card.alertDays);
        assertEquals("the first one: about 6 months before, at the same time of day",
                moment(Recurrence.Day.parse(expiry).plusDays(-180).toString(), "10:00"), ReminderAlarms.nextAlarm(context));
    }

    @Test
    public void aTimeThatHasPassedIsQuestionedInsteadOfSilentlyNeverRinging() {
        Calendar c = Calendar.getInstance();
        c.add(Calendar.MINUTE, -5);
        String past = String.format(Locale.US, "%02d:%02d", c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE));
        String date = new Recurrence.Day(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)).toString();
        try (ActivityScenario<RemindersActivity> s = ActivityScenario.launch(RemindersActivity.class)) {
            s.onActivity(a -> {
                idle();
                AlertDialog form = openForm(a, ReminderTemplates.HEALTH, 0);
                ((EditText) form.findViewById(R.id.reminderTitleInput)).setText("Too late");
                pickDate(form, date);
                pickTime(form, past);
                save(form);
                assertTrue("still open", form.isShowing());
                assertEquals(a.getString(R.string.reminder_time_passed),
                        ((TextInputLayout) form.findViewById(R.id.reminderTimeLayout)).getError().toString());
            });
        }
        assertTrue(dao.familyRemindersNow().isEmpty());
    }

    @Test
    public void withoutANotificationTheTimeIsOptional() {
        try (ActivityScenario<RemindersActivity> s = ActivityScenario.launch(RemindersActivity.class)) {
            s.onActivity(a -> {
                idle();
                AlertDialog form = openForm(a, ReminderTemplates.HEALTH, 0);
                ((EditText) form.findViewById(R.id.reminderTitleInput)).setText("School photo day");
                ((com.google.android.material.materialswitch.MaterialSwitch) form.findViewById(R.id.reminderNotify)).setChecked(false);
                ((EditText) form.findViewById(R.id.reminderTime)).setText(""); // cleared with ✕: all day
                save(form);
            });
        }
        Reminder r = dao.familyRemindersNow().get(0);
        assertNull(r.dueTime);
        assertEquals("", r.alertDays);
        assertEquals(-1, ReminderAlarms.nextAlarm(context));
    }

    // ---------- Due now: Snooze and Reschedule ----------

    @Test
    public void dueNowOffersSnoozeThreeTimesThenDoneAndReschedule() {
        Reminder r = Reminders.create("Water the plants", Reminder.TYPE_OTHER, DataSetup.today(), null);
        r.alertDays = "0";
        r.alertTime = "00:01";
        r.dueTime = "00:01";
        long id = Reminders.save(context, r);
        android.content.Intent open = new android.content.Intent(context, RemindersActivity.class)
                .putExtra(RemindersActivity.EXTRA_DUE, true);
        try (ActivityScenario<RemindersActivity> s = ActivityScenario.launch(open)) {
            s.onActivity(a -> {
                idle();
                RecyclerView rv = a.findViewById(R.id.screenList);
                for (int i = 1; i <= 3; i++) {
                    View row = row(rv, 2);
                    Button snooze = row.findViewById(R.id.reminderSnooze);
                    assertEquals("snooze " + i + " offered", View.VISIBLE, snooze.getVisibility());
                    snooze.performClick();
                    idle();
                }
                View row = row(rv, 2);
                assertEquals("no fourth snooze", View.GONE, row.findViewById(R.id.reminderSnooze).getVisibility());
                assertEquals(View.VISIBLE, row.findViewById(R.id.reminderReschedule).getVisibility());
                assertEquals(View.VISIBLE, row.findViewById(R.id.reminderAction).getVisibility());
            });
        }
        Reminder after = dao.reminderNow(id);
        assertEquals("the date never changes", DataSetup.today(), after.dueDate);
        assertEquals(Reminder.STATUS_ACTIVE, after.status);
        assertTrue(dao.historyNow(id).isEmpty());
        assertEquals(0, Reminders.snoozesLeft(context, after));
        assertFalse(Reminders.snooze(context, id));
    }

    private static View row(RecyclerView rv, int position) {
        rv.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(4000, View.MeasureSpec.EXACTLY));
        rv.layout(0, 0, 1080, 4000);
        idle();
        return rv.findViewHolderForAdapterPosition(position).itemView;
    }

    // ---------- Settings ----------

    @Test
    public void settingsHasNoAlertTimeAndShowsTheNextReminder() {
        String tomorrow = Recurrence.Day.parse(DataSetup.today()).plusDays(1).toString();
        Reminder r = Reminders.create("Dentist", Reminder.TYPE_APPOINTMENT, tomorrow, null);
        r.alertDays = "0";
        r.alertTime = "15:30";
        r.dueTime = "15:30";
        Reminders.save(context, r);
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(false);
        try (ActivityScenario<SettingsActivity> s = ActivityScenario.launch(SettingsActivity.class)) {
            s.onActivity(a -> {
                idle();
                String next = ((TextView) a.findViewById(R.id.nextAlertValue)).getText().toString();
                assertTrue(next, next.contains(a.getString(R.string.settings_next_maybe_late)));
                assertEquals(View.VISIBLE, a.findViewById(R.id.nextAlertAllow).getVisibility());
                assertEquals(0, a.getResources().getIdentifier("settingAlertTime", "id", a.getPackageName()));
            });
        }
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true);
        try (ActivityScenario<SettingsActivity> s = ActivityScenario.launch(SettingsActivity.class)) {
            s.onActivity(a -> {
                idle();
                String next = ((TextView) a.findViewById(R.id.nextAlertValue)).getText().toString();
                assertTrue(next, next.contains(a.getString(R.string.settings_next_on_time)));
                assertEquals(View.GONE, a.findViewById(R.id.nextAlertAllow).getVisibility());
            });
        }
    }

    @Test
    public void deletingTestRemindersKeepsEverythingElse() {
        // Family data that must stay.
        FamilyMember mia = new FamilyMember();
        mia.name = "Mia";
        long miaId = dao.insert(mia);
        ScheduleEvent ev = new ScheduleEvent();
        ev.date = DataSetup.today();
        ev.title = "Swimming";
        dao.insert(ev);
        int lists = dao.checklistsNow().size();
        Reminder chore = Reminders.create("Make the bed", Reminder.TYPE_CHORE, DataSetup.today(), miaId);
        chore.repeatUnit = Recurrence.DAY;
        long choreId = Reminders.save(context, chore);
        Reminders.complete(context, choreId);
        Reminder habit = Reminders.create("Drink water", Reminder.TYPE_HABIT, DataSetup.today(), null);
        habit.repeatUnit = Recurrence.DAY;
        long habitId = Reminders.save(context, habit);
        Reminders.checkIn(context, habitId, DataSetup.today());
        // Test reminders, their history, and history left by one deleted earlier.
        long a = Reminders.save(context, Reminders.create("Test 1", Reminder.TYPE_OTHER, DataSetup.today(), null));
        Reminders.complete(context, a);
        long b = Reminders.save(context, Reminders.create("Test 2", Reminder.TYPE_RENEWAL, DataSetup.today(), miaId));
        long c = Reminders.save(context, Reminders.create("Test 3", Reminder.TYPE_LIBRARY, DataSetup.today(), null));
        Reminders.complete(context, c);
        Reminders.delete(context, c); // its history stayed behind

        int[] counts = Reminders.deleteFamilyRemindersForTesting(context);
        assertEquals("reminders", 2, counts[0]);
        assertEquals("history", 2, counts[1]);
        assertTrue(dao.familyRemindersNow().isEmpty());
        assertNull(dao.reminderNow(b));
        // Everything else is untouched.
        assertNotNull(dao.reminderNow(choreId));
        assertNotNull(dao.reminderNow(habitId));
        assertEquals(1, dao.historyNow(choreId).size());
        assertEquals(1, dao.historyNow(habitId).size());
        assertEquals("Mia", dao.allMembersNow().get(0).name);
        assertEquals(1, dao.allEventsNow().size());
        assertEquals(lists, dao.checklistsNow().size());
        for (ReminderHistory h : dao.allHistoryNow()) {
            assertTrue(h.reminderId == choreId || h.reminderId == habitId);
        }
    }

    @Test
    public void theDeleteButtonAsksFirst() {
        Reminders.save(context, Reminders.create("Test 1", Reminder.TYPE_OTHER, DataSetup.today(), null));
        try (ActivityScenario<SettingsActivity> s = ActivityScenario.launch(SettingsActivity.class)) {
            s.onActivity(a -> {
                idle();
                a.findViewById(R.id.deleteTestReminders).performClick();
                dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                idle();
                assertEquals("Cancel keeps them", 1, dao.familyRemindersNow().size());
                a.findViewById(R.id.deleteTestReminders).performClick();
                dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
                assertTrue(dao.familyRemindersNow().isEmpty());
            });
        }
    }
}
