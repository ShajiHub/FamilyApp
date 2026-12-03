package com.shajitha.familyapp.reminders;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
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

/** Healthy Habits with several reminder times a day, on the one-alarm scheduler. */
@RunWith(AndroidJUnit4.class)
public class HabitRemindersTest {

    private static final TimeZone TORONTO = TimeZone.getTimeZone("America/Toronto");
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

    /** A habit as the habit form saves it. {@code times} null = reminders off. */
    private long habit(String title, String times) {
        Reminder r = Reminders.create(title, Reminder.TYPE_HABIT, "2027-03-01", null);
        r.repeatUnit = Recurrence.DAY;
        r.alertDays = times == null ? "" : "0";
        r.alertTime = times;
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

    @Test
    public void oneHabitRemindsAtEachOfItsTimesWithoutBeingMarkedDone() {
        long water = habit("Drink water", "15:00,09:00,12:00");
        assertEquals("stored sorted", "09:00,12:00,15:00", dao.reminderNow(water).alertTime);
        for (String time : new String[]{"09:00", "12:00", "15:00"}) {
            assertEquals(at("2027-03-01", time), ring());
            assertNotNull("shown at " + time, notificationFor("Drink water"));
            assertEquals("a habit has no Reschedule", List.of("Done", "Snooze 10 min"), buttons(notificationFor("Drink water")));
            Reminder r = dao.reminderNow(water);
            assertEquals("never marked done by a notification", "2027-03-01", r.dueDate);
            assertTrue(dao.historyNow(water).isEmpty());
        }
        // Tomorrow, the same three times again (daily), whether or not it was ticked today.
        assertEquals(at("2027-03-02", "09:00"), ReminderAlarms.nextAlarm(context));
        for (String time : new String[]{"09:00", "12:00", "15:00"}) {
            assertEquals(at("2027-03-02", time), ring());
        }
        assertEquals("nothing was ticked for it", 0, dao.historyNow(water).size());
        assertEquals("its date isn't changed by reminders", "2027-03-01", dao.reminderNow(water).dueDate);
        Reminders.checkIn(context, water, "2027-03-02");
        assertEquals(at("2027-03-03", "09:00"), ReminderAlarms.nextAlarm(context));
        assertEquals(1, dao.historyNow(water).size());
    }

    @Test
    public void tickingTheHabitForTodayStopsTheRestOfTodaysReminders() {
        long water = habit("Drink water", "09:00,12:00,15:00");
        ring(); // 9:00
        Reminders.checkIn(context, water, "2027-03-01");
        assertEquals("no more nudges today; tomorrow at 9:00", at("2027-03-02", "09:00"), ReminderAlarms.nextAlarm(context));
    }

    @Test
    public void eachHabitHasItsOwnTimesAndCanBeSwitchedOffAlone() {
        long water = habit("Drink water", "09:00,12:00");
        long read = habit("Read for 20 minutes", "19:00");
        long walk = habit("Evening walk", null); // reminders off: no alarm, no notification
        assertEquals(at("2027-03-01", "09:00"), ring());
        assertNull(notificationFor("Read for 20 minutes"));
        // Turn off Drink water's reminders only.
        Reminder w = dao.reminderNow(water);
        w.alertDays = "";
        w.alertTime = null;
        Reminders.save(context, w);
        assertEquals("only Read is left today", at("2027-03-01", "19:00"), ReminderAlarms.nextAlarm(context));
        ring();
        assertNotNull(notificationFor("Read for 20 minutes"));
        assertNull(notificationFor("Evening walk"));
        assertNotNull(dao.reminderNow(walk));
        assertEquals("Read again tomorrow at 19:00 (daily); Drink water stays quiet",
                at("2027-03-02", "19:00"), ReminderAlarms.nextAlarm(context));
        assertNotNull(dao.reminderNow(read));
    }

    @Test
    public void aHabitAndAFamilyReminderAtTheSameTimeShareOneGroupedNotification() {
        habit("Drink water", "12:00");
        Reminder dentist = Reminders.create("Dentist", Reminder.TYPE_APPOINTMENT, "2027-03-01", null);
        dentist.dueTime = "12:00";
        dentist.alertTime = "12:00";
        dentist.alertDays = "0";
        Reminders.save(context, dentist);
        assertEquals(at("2027-03-01", "12:00"), ring());
        assertEquals("2 reminders + 1 summary", 3, shown().size());
        assertTrue(buttons(notificationFor("Dentist")).contains("Reschedule"));
        assertFalse(buttons(notificationFor("Drink water")).contains("Reschedule"));
    }

    @Test
    public void habitRemindersSurviveARestartAndAreNeverShownTwice() {
        long water = habit("Drink water", "09:00,12:00,15:00");
        ring(); // 9:00 shown
        ((AlarmManager) context.getSystemService(Context.ALARM_SERVICE)).cancel(ReminderAlarms.pendingIntent(context));
        now = at("2027-03-01", "12:30"); // the phone was off at 12:00
        assertEquals("one catch-up", 1, ReminderAlarms.deliverDue(context));
        assertEquals("not again", 0, ReminderAlarms.deliverDue(context));
        assertEquals("the next time is set again", at("2027-03-01", "15:00"), ReminderAlarms.nextAlarm(context));
        assertTrue(dao.historyNow(water).isEmpty());
    }

    @Test
    public void changingTimesKeepsTheHabitsHistory() {
        long water = habit("Drink water", "09:00");
        now = at("2027-03-01", "10:00");
        Reminders.checkIn(context, water, "2027-03-01");
        Reminders.checkIn(context, water, "2027-03-02");
        Reminder r = dao.reminderNow(water);
        r.alertTime = "08:00,13:00";
        Reminders.save(context, r);
        assertEquals(2, dao.historyNow(water).size());
        assertEquals("08:00,13:00", dao.reminderNow(water).alertTime);
        assertEquals(at("2027-03-03", "08:00"), ReminderAlarms.nextAlarm(context));
    }

    @Test
    public void invalidOrTooManyTimesAreRefused() {
        String[] bad = {"25:00", "9:00", "09:00,,12:00", "06:00,07:00,08:00,09:00,10:00,11:00,12:00,13:00,14:00"};
        for (String times : bad) {
            try {
                habit("Bad", times);
                fail("refused: " + times);
            } catch (Reminders.InvalidReminderException expected) {
                // ok
            }
        }
        long ok = habit("Duplicates", "12:00,12:00,09:00");
        assertEquals("09:00,12:00", dao.reminderNow(ok).alertTime);
    }
}
