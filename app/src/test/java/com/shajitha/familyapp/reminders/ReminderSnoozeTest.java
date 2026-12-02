package com.shajitha.familyapp.reminders;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.Configuration;
import androidx.work.testing.SynchronousExecutor;
import androidx.work.testing.WorkManagerTestInitHelper;

import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.data.FamilyDao;
import com.shajitha.familyapp.data.Recurrence;
import com.shajitha.familyapp.data.Reminder;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.shadows.ShadowAlarmManager;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/** Snooze 10 minutes (at most 3 times per occurrence), Done and Reschedule, and older reminders. */
@RunWith(AndroidJUnit4.class)
public class ReminderSnoozeTest {

    private static final TimeZone TORONTO = TimeZone.getTimeZone("America/Toronto");
    private static final long MIN = 60_000L;
    private Context context;
    private FamilyDao dao;
    private TimeZone originalZone;
    private long now;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        originalZone = TimeZone.getDefault();
        TimeZone.setDefault(TORONTO);
        AppDatabase.useDirectExecutorsForTests();
        AppDatabase.resetForTests();
        dao = AppDatabase.get(context).dao();
        WorkManagerTestInitHelper.initializeTestWorkManager(context, new Configuration.Builder()
                .setMinimumLoggingLevel(Log.ERROR).setExecutor(new SynchronousExecutor()).build());
        now = at("2027-03-01", "08:00");
        ReminderScheduler.clock = () -> now;
        ReminderAlarms.resetForTests(context);
        shadowOf((Application) context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        ReminderSettings.setAlertsEnabled(context, true);
        ShadowAlarmManager.setCanScheduleExactAlarms(true);
    }

    @After
    public void tearDown() {
        ReminderScheduler.clock = System::currentTimeMillis;
        TimeZone.setDefault(originalZone);
        AppDatabase.resetForTests();
    }

    private static long at(String date, String time) {
        return Recurrence.alertMoment(Recurrence.Day.parse(date), 0, time, TORONTO);
    }

    /** A reminder as the simple form saves it: notify on its date at its time. */
    private long save(String title, String date, String time, String repeat) {
        Reminder r = Reminders.create(title, Reminder.TYPE_OTHER, date, null);
        r.dueTime = time;
        r.alertTime = time;
        r.alertDays = "0";
        r.repeatUnit = repeat;
        return Reminders.save(context, r);
    }

    private long ring() {
        now = ReminderAlarms.nextAlarm(context);
        assertTrue("an alarm is set", now > 0);
        ReminderAlarms.deliverDue(context);
        return now;
    }

    private List<Notification> shown() {
        return shadowOf((NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE)).getAllNotifications();
    }

    private Notification notificationFor(String title) {
        for (Notification n : shown()) {
            if (title.equals(n.extras.getString(NotificationCompat.EXTRA_TITLE))) {
                return n;
            }
        }
        return null;
    }

    private static List<String> buttons(Notification n) {
        List<String> b = new ArrayList<>();
        for (Notification.Action a : n.actions) {
            b.add(a.title.toString());
        }
        return b;
    }

    private void snooze(long id) {
        ReminderActionReceiver.handleNow(context, ReminderActionReceiver.ACTION_SNOOZE, id);
    }

    @Test
    public void threeSnoozesThenDoneAndRescheduleRemain() {
        long id = save("Take medicine", "2027-03-01", "09:00", Recurrence.NONE);
        assertEquals(at("2027-03-01", "09:00"), ring());
        assertEquals(List.of("Done", "Snooze 10 min", "Reschedule"), buttons(notificationFor("Take medicine")));

        long first = now;
        for (int i = 1; i <= 3; i++) {
            snooze(id);
            assertNull("the notification goes away while snoozed", notificationFor("Take medicine"));
            assertEquals("back " + (10 * i) + " minutes after the first", first + 10 * MIN * i, ReminderAlarms.nextAlarm(context));
            ring();
            assertNotNull(notificationFor("Take medicine"));
        }
        assertEquals("after 3 snoozes: Done and Reschedule only", List.of("Done", "Reschedule"),
                buttons(notificationFor("Take medicine")));
        assertFalse(Reminders.snooze(context, id));
        Reminder r = dao.reminderNow(id);
        assertEquals("2027-03-01", r.dueDate);
        assertEquals(Reminder.STATUS_ACTIVE, r.status);
        assertTrue(dao.historyNow(id).isEmpty());
        assertEquals(-1, ReminderAlarms.nextAlarm(context));
    }

    @Test
    public void theSnoozeCountStartsAgainForTheNextRepeatAndAfterRescheduling() {
        long id = save("Feed the cat", "2027-03-01", "09:00", Recurrence.DAY);
        ring();
        for (int i = 0; i < 3; i++) {
            snooze(id);
            ring();
        }
        assertEquals(0, Reminders.snoozesLeft(context, dao.reminderNow(id)));
        ReminderActionReceiver.handleNow(context, ReminderActionReceiver.ACTION_DONE, id);
        Reminder r = dao.reminderNow(id);
        assertEquals("2027-03-02", r.dueDate);
        assertEquals("09:00", r.alertTime);
        assertEquals("a new occurrence: 3 snoozes again", 3, Reminders.snoozesLeft(context, r));
        assertEquals(at("2027-03-02", "09:00"), ring());
        snooze(id);
        assertEquals(2, Reminders.snoozesLeft(context, dao.reminderNow(id)));
        Reminders.rescheduleTo(context, id, "2027-03-02", "17:00");
        r = dao.reminderNow(id);
        assertEquals("17:00", r.alertTime);
        assertEquals("rescheduled: 3 snoozes again", 3, Reminders.snoozesLeft(context, r));
        assertNull(r.snoozedUntil);
        assertEquals(at("2027-03-02", "17:00"), ReminderAlarms.nextAlarm(context));
        assertEquals("a daily repeat keeps its pattern", Recurrence.DAY, r.repeatUnit);
    }

    @Test
    public void sameTimeRemindersAreGroupedAndHandledIndependently() {
        long doctor = save("Doctor appointment", "2027-03-01", "09:00", Recurrence.NONE);
        long library = save("Library book return", "2027-03-01", "09:00", Recurrence.NONE);
        long swim = save("Swimming", "2027-03-01", "09:00", Recurrence.NONE);
        ring();
        assertEquals("3 reminders + 1 summary", 4, shown().size());
        snooze(library);
        ReminderActionReceiver.handleNow(context, ReminderActionReceiver.ACTION_DONE, doctor);
        Reminders.rescheduleTo(context, swim, "2027-03-03", "11:00");

        assertEquals(Reminder.STATUS_COMPLETED, dao.reminderNow(doctor).status);
        assertEquals(1, dao.historyNow(doctor).size());
        assertEquals("2027-03-01", dao.reminderNow(library).dueDate);
        assertTrue(dao.historyNow(library).isEmpty());
        assertEquals("2027-03-03", dao.reminderNow(swim).dueDate);
        assertTrue(dao.historyNow(swim).isEmpty());
        assertEquals("the snoozed one comes next", at("2027-03-01", "09:10"), ReminderAlarms.nextAlarm(context));
        ring();
        assertNotNull(notificationFor("Library book return"));
        assertEquals(at("2027-03-03", "11:00"), ReminderAlarms.nextAlarm(context));
    }

    @Test
    public void aSnoozedReminderSurvivesARestart() {
        long id = save("Call grandma", "2027-03-01", "09:00", Recurrence.NONE);
        ring();
        snooze(id);
        ((AlarmManager) context.getSystemService(Context.ALARM_SERVICE)).cancel(ReminderAlarms.pendingIntent(context));
        now = at("2027-03-01", "09:30"); // the phone was off at 9:10
        assertEquals(1, ReminderAlarms.deliverDue(context));
        assertNotNull(notificationFor("Call grandma"));
        assertEquals("shown once", 0, ReminderAlarms.deliverDue(context));
    }

    @Test
    public void remindersFromBeforeTheChangeKeepTheirAlerts() {
        // Saved by version 2.0: "30 and 7 days before" at the Settings time, which was 7:15.
        ReminderSettings.setAlertTime(context, "07:15");
        Reminder old = Reminders.create("Library card", Reminder.TYPE_RENEWAL, "2027-05-01", null);
        old.alertDays = "30,7";
        old.alertTime = null;
        old.dueTime = "15:00"; // the appointment time doesn't move the alert
        Reminders.save(context, old);
        assertEquals(at("2027-04-01", "07:15"), ReminderAlarms.nextAlarm(context));
    }

    @Test
    public void alertsAlreadyShownByThePreviousVersionAreNotShownAgain() {
        long id = save("Dentist", "2027-03-01", "09:00", Recurrence.NONE);
        // Version 2.0.x recorded shown alerts without the time.
        context.getSharedPreferences(ReminderAlarms.PREFS, Context.MODE_PRIVATE).edit()
                .putStringSet(ReminderAlarms.KEY_DELIVERED, java.util.Collections.singleton(id + "|2027-03-01|0")).commit();
        Reminders.rescheduleAll(context);
        assertEquals(-1, ReminderAlarms.nextAlarm(context));
        now = at("2027-03-01", "09:05");
        assertEquals(0, ReminderAlarms.deliverDue(context));
    }
}
