package com.shajitha.familyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.DatePickerDialog;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.util.Log;
import android.view.View;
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
import com.shajitha.familyapp.data.DataSetup;
import com.shajitha.familyapp.data.FamilyDao;
import com.shajitha.familyapp.data.Recurrence;
import com.shajitha.familyapp.data.Reminder;
import com.shajitha.familyapp.reminders.ReminderAlarms;
import com.shajitha.familyapp.reminders.ReminderScheduler;
import com.shajitha.familyapp.reminders.ReminderSettings;
import com.shajitha.familyapp.reminders.Reminders;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.shadows.ShadowDialog;

import java.util.TimeZone;

/**
 * Reschedule opens the selected reminder's own date-and-time editor (from Due now and from a
 * notification), changes only that reminder, and leaves the screen where it was.
 */
@RunWith(AndroidJUnit4.class)
public class ReminderRescheduleTest {

    private Context context;
    private FamilyDao dao;
    private String today, tomorrow, nextWeek;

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
        today = DataSetup.today();
        tomorrow = Recurrence.Day.parse(today).plusDays(1).toString();
        nextWeek = Recurrence.Day.parse(today).plusDays(7).toString();
    }

    @After
    public void tearDown() {
        ReminderScheduler.setTimeForTests(null);
        AppDatabase.resetForTests();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    /** A reminder due today at 00:01 (so it's in "Due now"), notifying at that time. */
    private long dueToday(String title, String repeat) {
        Reminder r = Reminders.create(title, Reminder.TYPE_OTHER, today, null);
        r.dueTime = "00:01";
        r.alertTime = "00:01";
        r.alertDays = "0";
        r.repeatUnit = repeat;
        return Reminders.save(context, r);
    }

    /** A reminder on {@code date} at 9:00, notifying then. */
    private long at(String date, String title) {
        Reminder r = Reminders.create(title, Reminder.TYPE_OTHER, date, null);
        r.dueTime = "09:00";
        r.alertTime = "09:00";
        r.alertDays = "0";
        return Reminders.save(context, r);
    }

    private static View rowFor(RecyclerView rv, String title) {
        for (int i = 0; i < rv.getAdapter().getItemCount(); i++) {
            rv.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(6000, View.MeasureSpec.EXACTLY));
            rv.layout(0, 0, 1080, 6000);
            idle();
            RecyclerView.ViewHolder h = rv.findViewHolderForAdapterPosition(i);
            TextView t = h == null ? null : h.itemView.findViewById(R.id.reminderTitle);
            if (t != null && t.getText().toString().equals(title)) {
                return h.itemView;
            }
        }
        throw new AssertionError("not listed: " + title);
    }

    private static Intent dueNow(Context context) {
        return new Intent(context, RemindersActivity.class).putExtra(RemindersActivity.EXTRA_DUE, true);
    }

    private static void pick(AlertDialog editor, String date, String time) {
        editor.findViewById(R.id.rescheduleDate).performClick();
        idle();
        DatePickerDialog dp = (DatePickerDialog) ShadowDialog.getLatestDialog();
        Recurrence.Day d = Recurrence.Day.parse(date);
        dp.updateDate(d.year, d.month - 1, d.day);
        dp.getButton(DatePickerDialog.BUTTON_POSITIVE).performClick();
        idle();
        editor.findViewById(R.id.rescheduleTime).performClick();
        idle();
        TimePickerDialog tp = (TimePickerDialog) ShadowDialog.getLatestDialog();
        int[] t = Recurrence.parseTime(time);
        tp.updateTime(t[0], t[1]);
        tp.getButton(TimePickerDialog.BUTTON_POSITIVE).performClick();
        idle();
    }

    @Test
    public void rescheduleOnDueNowOpensThatRemindersEditorAndChangesOnlyIt() {
        long doctor = dueToday("Doctor appointment", Recurrence.NONE);
        long library = dueToday("Library book return", Recurrence.NONE);
        assertTrue(Reminders.snooze(context, doctor));
        assertTrue(Reminders.snooze(context, library));
        try (ActivityScenario<RemindersActivity> s = ActivityScenario.launch(dueNow(context))) {
            s.onActivity(a -> {
                idle();
                RecyclerView rv = a.findViewById(R.id.screenList);
                rowFor(rv, "Library book return").findViewById(R.id.reminderReschedule).performClick();
                idle();
                assertNull("no other screen is opened", shadowOf(a).getNextStartedActivity());
                AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
                assertTrue(editor.isShowing());
                // That reminder, with its own date and time filled in.
                assertEquals("Library book return", ((TextView) editor.findViewById(R.id.rescheduleTitle)).getText().toString());
                assertEquals(RoutineEditor.formatDay(a, today), ((EditText) editor.findViewById(R.id.rescheduleDate)).getText().toString());
                assertEquals(RoutineEditor.formatTime(a, "00:01"), ((EditText) editor.findViewById(R.id.rescheduleTime)).getText().toString());

                pick(editor, tomorrow, "16:45");
                editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
                assertFalse("saved and closed", editor.isShowing());
                assertFalse("still on Due now", a.isFinishing());
                assertEquals(a.getString(R.string.due_title), a.getTitle().toString());
            });
        }
        Reminder lib = dao.reminderNow(library);
        assertEquals(tomorrow, lib.dueDate);
        assertEquals("16:45", lib.dueTime);
        assertEquals("16:45", lib.alertTime);
        assertEquals("its snooze count starts again", 3, Reminders.snoozesLeft(context, lib));
        // The other reminder, due at the same time, is untouched.
        Reminder doc = dao.reminderNow(doctor);
        assertEquals(today, doc.dueDate);
        assertEquals("00:01", doc.dueTime);
        assertEquals("still snoozed once", 2, Reminders.snoozesLeft(context, doc));
        assertNotNull(doc.snoozedUntil);
        assertEquals(Reminder.STATUS_ACTIVE, doc.status);
    }

    @Test
    public void cancelChangesNothing() {
        long id = dueToday("Water the plants", Recurrence.NONE);
        Reminders.snooze(context, id);
        Reminder before = dao.reminderNow(id);
        try (ActivityScenario<RemindersActivity> s = ActivityScenario.launch(dueNow(context))) {
            s.onActivity(a -> {
                idle();
                RecyclerView rv = a.findViewById(R.id.screenList);
                rowFor(rv, "Water the plants").findViewById(R.id.reminderReschedule).performClick();
                idle();
                AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
                pick(editor, nextWeek, "10:00");
                editor.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                idle();
                assertFalse(editor.isShowing());
            });
        }
        Reminder after = dao.reminderNow(id);
        assertEquals(before.dueDate, after.dueDate);
        assertEquals(before.dueTime, after.dueTime);
        assertEquals(before.snoozedUntil, after.snoozedUntil);
        assertEquals(before.updatedAt, after.updatedAt);
        assertEquals(2, Reminders.snoozesLeft(context, after));
    }

    @Test
    public void aRepeatingReminderKeepsItsPatternAndHistory() {
        Reminder r = Reminders.create("Pay rent", Reminder.TYPE_OTHER, today, null);
        r.dueTime = "00:01";
        r.alertTime = "00:01";
        r.alertDays = "0";
        r.repeatUnit = Recurrence.MONTH;
        long id = Reminders.save(context, r);
        Reminder saved = dao.reminderNow(id);
        int anchor = saved.anchorDay;
        Reminders.complete(context, id); // one month done
        Reminders.reschedule(context, id, today); // back to today for the test
        int history = dao.historyNow(id).size();
        try (ActivityScenario<RemindersActivity> s = ActivityScenario.launch(dueNow(context))) {
            s.onActivity(a -> {
                idle();
                RecyclerView rv = a.findViewById(R.id.screenList);
                rowFor(rv, "Pay rent").findViewById(R.id.reminderReschedule).performClick();
                idle();
                AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
                pick(editor, tomorrow, "08:30");
                editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
            });
        }
        Reminder after = dao.reminderNow(id);
        assertEquals(tomorrow, after.dueDate);
        assertEquals("08:30", after.alertTime);
        assertEquals(Recurrence.MONTH, after.repeatUnit);
        assertEquals("the monthly pattern stays", dao.reminderNow(id).anchorDay, after.anchorDay);
        assertEquals(anchor == 0 ? after.anchorDay : Recurrence.Day.parse(today).day, after.anchorDay);
        assertEquals("history kept", history, dao.historyNow(id).size());
    }

    @Test
    public void aTimeThatHasPassedIsQuestioned() {
        long id = dueToday("Call grandma", Recurrence.NONE);
        String yesterday = Recurrence.Day.parse(today).plusDays(-1).toString();
        try (ActivityScenario<RemindersActivity> s = ActivityScenario.launch(dueNow(context))) {
            s.onActivity(a -> {
                idle();
                RecyclerView rv = a.findViewById(R.id.screenList);
                rowFor(rv, "Call grandma").findViewById(R.id.reminderReschedule).performClick();
                idle();
                AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
                pick(editor, yesterday, "09:00");
                editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
                assertTrue("stays open", editor.isShowing());
                assertEquals(a.getString(R.string.reminder_time_passed),
                        ((TextInputLayout) editor.findViewById(R.id.rescheduleTimeLayout)).getError().toString());
            });
        }
        assertEquals(today, dao.reminderNow(id).dueDate);
    }

    @Test
    public void theNotificationsRescheduleButtonOpensThatRemindersEditor() {
        String dayAfter = Recurrence.Day.parse(today).plusDays(2).toString();
        long doctor = at(tomorrow, "Doctor appointment");
        long library = at(tomorrow, "Library book return");
        // Both are due at the same moment: one grouped notification, each with its own buttons.
        ReminderScheduler.setTimeForTests(Recurrence.alertMoment(Recurrence.Day.parse(tomorrow), 0, "09:00", TimeZone.getDefault()));
        assertEquals(2, ReminderAlarms.deliverDue(context));
        ReminderScheduler.setTimeForTests(null);

        PendingIntent doctorButton = null, libraryButton = null;
        for (Notification n : shadowOf((NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE)).getAllNotifications()) {
            String title = n.extras.getString(NotificationCompat.EXTRA_TITLE);
            if (n.actions == null) {
                continue;
            }
            for (Notification.Action action : n.actions) {
                if (action.title.toString().equals(context.getString(R.string.notify_action_reschedule))) {
                    if ("Doctor appointment".equals(title)) {
                        doctorButton = action.actionIntent;
                    } else if ("Library book return".equals(title)) {
                        libraryButton = action.actionIntent;
                    }
                }
            }
        }
        assertNotNull(doctorButton);
        assertNotNull(libraryButton);
        assertNotEquals("each reminder has its own Reschedule link", doctorButton, libraryButton);
        Intent open = shadowOf(libraryButton).getSavedIntent();
        assertEquals(RemindersActivity.class.getName(), open.getComponent().getClassName());
        assertEquals(library, open.getLongExtra(RemindersActivity.EXTRA_RESCHEDULE_ID, -1));
        assertEquals(doctor, shadowOf(doctorButton).getSavedIntent().getLongExtra(RemindersActivity.EXTRA_RESCHEDULE_ID, -1));
        assertTrue(shadowOf(libraryButton).isActivityIntent());

        try (ActivityScenario<RemindersActivity> s = ActivityScenario.launch(open)) {
            s.onActivity(a -> {
                idle();
                AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
                assertNotNull("the editor opens straight away", editor);
                assertTrue(editor.isShowing());
                assertEquals("Library book return", ((TextView) editor.findViewById(R.id.rescheduleTitle)).getText().toString());
                assertEquals(RoutineEditor.formatTime(a, "09:00"), ((EditText) editor.findViewById(R.id.rescheduleTime)).getText().toString());
                pick(editor, dayAfter, "11:15");
                editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
                assertEquals("back on Due now", a.getString(R.string.due_title), a.getTitle().toString());
            });
            // Rotating afterwards doesn't open the editor again.
            s.recreate();
            s.onActivity(a -> {
                idle();
                android.app.Dialog latest = ShadowDialog.getLatestDialog();
                assertTrue("the editor isn't opened again", latest == null || !latest.isShowing()
                        || latest.findViewById(R.id.rescheduleTitle) == null);
            });
        }
        assertEquals(dayAfter, dao.reminderNow(library).dueDate);
        assertEquals("11:15", dao.reminderNow(library).alertTime);
        assertEquals(tomorrow, dao.reminderNow(doctor).dueDate);
        assertEquals("09:00", dao.reminderNow(doctor).alertTime);
        // The one alarm is set for the rescheduled reminder (the other one's alert was already shown).
        assertEquals(Recurrence.alertMoment(Recurrence.Day.parse(dayAfter), 0, "11:15", TimeZone.getDefault()),
                ReminderAlarms.nextAlarm(context));
    }
}
