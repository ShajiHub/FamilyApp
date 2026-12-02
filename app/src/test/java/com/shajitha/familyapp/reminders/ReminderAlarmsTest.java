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
import android.content.Intent;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.Configuration;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkInfo;
import androidx.work.WorkManager;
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
import java.util.concurrent.TimeUnit;

/**
 * The one-alarm reminder scheduler: several reminders at the same minute, different times on the
 * same day, independent actions, restarts, late delivery, time zones, daylight saving and duplicates.
 */
@RunWith(AndroidJUnit4.class)
public class ReminderAlarmsTest {

    private static final TimeZone TORONTO = TimeZone.getTimeZone("America/Toronto");
    private static final TimeZone VANCOUVER = TimeZone.getTimeZone("America/Vancouver");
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
        now = at("2027-03-01", "08:00", TORONTO);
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

    private static long at(String date, String time, TimeZone zone) {
        return Recurrence.alertMoment(Recurrence.Day.parse(date), 0, time, zone);
    }

    /** A reminder alerting at {@code time} on {@code date} (alert "on the day"). */
    private long save(String title, String date, String time) {
        Reminder r = Reminders.create(title, Reminder.TYPE_APPOINTMENT, date, null);
        r.alertDays = "0";
        r.alertTime = time;
        return Reminders.save(context, r);
    }

    private long alarm() {
        long next = ReminderAlarms.nextAlarm(context);
        ShadowAlarmManager.ScheduledAlarm a = shadowOf((AlarmManager) context.getSystemService(Context.ALARM_SERVICE))
                .peekNextScheduledAlarm();
        if (next < 0) {
            assertNull("no alarm set", a);
        } else {
            assertNotNull("an alarm is set", a);
            assertEquals(next, a.getTriggerAtMs());
        }
        return next;
    }

    /** The alarm rings on time. Returns how many reminders were shown. */
    private int ring() {
        now = alarm();
        assertTrue("an alarm is set", now > 0);
        return ReminderAlarms.deliverDue(context);
    }

    private List<Notification> shown() {
        return shadowOf((NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE)).getAllNotifications();
    }

    private Notification summary() {
        for (Notification n : shown()) {
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) {
                return n;
            }
        }
        return null;
    }

    private List<Notification> children() {
        List<Notification> list = new ArrayList<>();
        for (Notification n : shown()) {
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) == 0) {
                list.add(n);
            }
        }
        return list;
    }

    private List<String> titles() {
        List<String> t = new ArrayList<>();
        for (Notification n : children()) {
            t.add(n.extras.getString(NotificationCompat.EXTRA_TITLE));
        }
        return t;
    }

    // 1. Two reminders at exactly the same time

    @Test
    public void twoRemindersAtTheSameTimeShareOneGentleNotification() {
        long doctor = save("Doctor appointment", "2027-03-02", "09:00");
        long library = save("Library book return", "2027-03-02", "09:00");
        assertEquals("one alarm for both", at("2027-03-02", "09:00", TORONTO), alarm());

        assertEquals(2, ring());
        List<Notification> kids = children();
        assertEquals("each reminder keeps its own notification", 2, kids.size());
        assertTrue(titles().contains("Doctor appointment"));
        assertTrue(titles().contains("Library book return"));
        Notification sum = summary();
        assertNotNull("one grouped summary", sum);
        for (Notification n : kids) {
            assertEquals(sum.getGroup(), n.getGroup());
            assertEquals("only the summary makes a sound", Notification.GROUP_ALERT_SUMMARY, n.getGroupAlertBehavior());
            assertEquals("own Done, Snooze and Reschedule buttons", 3, n.actions.length);
            assertEquals(Notification.VISIBILITY_PRIVATE, n.visibility);
        }
        // Lock screen: nothing private.
        assertEquals(Notification.VISIBILITY_PRIVATE, sum.visibility);
        assertNotNull(sum.publicVersion);
        String lock = sum.publicVersion.extras.toString();
        assertFalse(lock.contains("Doctor"));
        assertFalse(lock.contains("Library"));
        assertEquals("2 little reminders from FamilyApp", sum.publicVersion.extras.getString(NotificationCompat.EXTRA_TEXT));
        // Both are still separate, active reminders; nothing was completed.
        assertEquals(Reminder.STATUS_ACTIVE, dao.reminderNow(doctor).status);
        assertEquals(Reminder.STATUS_ACTIVE, dao.reminderNow(library).status);
        assertTrue(dao.allHistoryNow().isEmpty());
        assertEquals("nothing else to remind", -1, alarm());
    }

    // 2. Five or more at the same time

    @Test
    public void sixRemindersAtTheSameTime() {
        for (int i = 1; i <= 6; i++) {
            save("Reminder " + i, "2027-03-02", "09:00");
        }
        assertEquals(6, ring());
        assertEquals(6, children().size());
        Notification sum = summary();
        assertNotNull(sum);
        assertEquals("6 reminders", sum.extras.getString(NotificationCompat.EXTRA_TITLE));
        assertEquals(7, shown().size());
    }

    // 3. Same date, different times

    @Test
    public void sameDayDifferentTimesEachRingAtTheirOwnTime() {
        save("Dentist", "2027-03-02", "09:00");
        save("Parent-teacher meeting", "2027-03-02", "15:30");
        assertEquals(at("2027-03-02", "09:00", TORONTO), alarm());
        assertEquals(1, ring());
        assertEquals(List.of("Dentist"), titles());
        assertNull("a single reminder isn't grouped", summary());
        assertEquals(at("2027-03-02", "15:30", TORONTO), alarm());
        assertEquals(1, ring());
        assertTrue(titles().contains("Parent-teacher meeting"));
        assertEquals(-1, alarm());
    }

    // 4. Completing one doesn't affect the others

    @Test
    public void completingOneLeavesTheOthersAlone() {
        long a = save("Doctor appointment", "2027-03-02", "09:00");
        long b = save("Library book return", "2027-03-02", "09:00");
        long c = save("Haircut", "2027-03-02", "09:00");
        ring();
        ReminderActionReceiver.handleNow(context, ReminderActionReceiver.ACTION_DONE, a);
        assertEquals(Reminder.STATUS_COMPLETED, dao.reminderNow(a).status);
        assertEquals(1, dao.historyNow(a).size());
        for (long other : new long[]{b, c}) {
            assertEquals(Reminder.STATUS_ACTIVE, dao.reminderNow(other).status);
            assertTrue(dao.historyNow(other).isEmpty());
            assertEquals("2027-03-02", dao.reminderNow(other).dueDate);
        }
        assertFalse(titles().contains("Doctor appointment"));
        assertTrue(titles().contains("Library book return"));
        assertTrue(titles().contains("Haircut"));
        assertNotNull("the group stays while others remain", summary());

        // "Tomorrow" on one moves only that one.
        ReminderActionReceiver.handleNow(context, ReminderActionReceiver.ACTION_TOMORROW, b);
        assertNotNull(dao.reminderNow(b).snoozedUntil);
        assertNull(dao.reminderNow(c).snoozedUntil);
        assertEquals(at("2027-03-03", "09:00", TORONTO), alarm());
        ReminderActionReceiver.handleNow(context, ReminderActionReceiver.ACTION_DONE, c);
        assertNull("all children gone: the summary goes too", summary());
        assertEquals("only the postponed one comes back", 1, ring());
        assertEquals(List.of("Library book return"), titles());
    }

    // 5. Restart with several pending

    @Test
    public void restartBringsTheAlarmBackAndCatchesUpOnce() {
        save("Doctor appointment", "2027-03-02", "09:00");
        save("Library book return", "2027-03-02", "09:00");
        save("Swimming", "2027-03-02", "10:00");
        save("Passport renewal", "2027-03-05", "09:00");
        // The phone switches off: its alarms are gone.
        ((AlarmManager) context.getSystemService(Context.ALARM_SERVICE)).cancel(ReminderAlarms.pendingIntent(context));
        // It's back on at noon, after three alerts were missed.
        now = at("2027-03-02", "12:00", TORONTO);
        assertTrue(ReminderAlarms.Receiver.isHandled(Intent.ACTION_BOOT_COMPLETED));
        assertEquals(3, ReminderAlarms.deliverDue(context));
        Notification sum = summary();
        assertNotNull("one grouped catch-up notification", sum);
        assertEquals("Reminders from earlier", sum.extras.getString(NotificationCompat.EXTRA_TITLE));
        assertEquals(3, children().size());
        assertEquals("the next one is set again", at("2027-03-05", "09:00", TORONTO), alarm());
        // A second restart shows nothing again.
        assertEquals(0, ReminderAlarms.deliverDue(context));
        assertEquals(4, shown().size());
    }

    @Test
    public void restartBeforeAnythingIsDueJustSetsTheAlarm() {
        save("Doctor appointment", "2027-03-02", "09:00");
        ((AlarmManager) context.getSystemService(Context.ALARM_SERVICE)).cancel(ReminderAlarms.pendingIntent(context));
        now = at("2027-03-01", "20:00", TORONTO);
        assertEquals(0, ReminderAlarms.deliverDue(context));
        assertEquals(at("2027-03-02", "09:00", TORONTO), alarm());
    }

    // 6. Late delivery, time zones and daylight saving

    @Test
    public void lateDeliveryShowsOneCatchUpNotification() {
        save("Doctor appointment", "2027-03-02", "09:00");
        save("Library book return", "2027-03-02", "09:20");
        // Doze held the 9:00 alarm until 9:45: both are shown together, once.
        now = at("2027-03-02", "09:45", TORONTO);
        assertEquals(2, ReminderAlarms.deliverDue(context));
        assertEquals("Reminders from earlier", summary().extras.getString(NotificationCompat.EXTRA_TITLE));
        assertEquals(-1, alarm());
    }

    @Test
    public void aTimeZoneChangeMovesTheAlarmAndNeverRepeatsAnAlert() {
        save("Morning walk", "2027-03-02", "09:00");
        save("Video call with grandma", "2027-03-03", "09:00");
        assertEquals(at("2027-03-02", "09:00", TORONTO), alarm());
        assertEquals(1, ring()); // shown at 9:00 in Toronto

        // The family flies to Vancouver: alerts follow the phone's local time.
        TimeZone.setDefault(VANCOUVER);
        assertTrue(ReminderAlarms.Receiver.isHandled(Intent.ACTION_TIMEZONE_CHANGED));
        assertEquals("already shown: not shown again at 9:00 in Vancouver", 0, ReminderAlarms.deliverDue(context));
        assertEquals(at("2027-03-03", "09:00", VANCOUVER), alarm());
        assertEquals(1, ring());
        assertEquals(2, shown().size());
    }

    @Test
    public void daylightSavingKeepsTheLocalTime() {
        // Clocks go forward in Toronto at 2:00 on 14 March 2027.
        Reminder r = Reminders.create("Take vitamins", Reminder.TYPE_OTHER, "2027-03-13", null);
        r.alertDays = "0";
        r.alertTime = "09:00";
        r.repeatUnit = Recurrence.DAY;
        long id = Reminders.save(context, r);
        assertEquals(at("2027-03-13", "09:00", TORONTO), alarm());
        assertEquals(1, ring());
        Reminders.complete(context, id); // moves to the 14th
        long after = at("2027-03-14", "09:00", TORONTO);
        assertEquals("still 9:00 local, one hour less in between", after, alarm());
        assertEquals(23 * 3600_000L, after - at("2027-03-13", "09:00", TORONTO));
        assertEquals(1, ring());
    }

    // 7. No duplicates

    @Test
    public void noAlertIsEverShownTwice() {
        save("Doctor appointment", "2027-03-02", "09:00");
        save("Library book return", "2027-03-02", "09:00");
        assertEquals(2, ring());
        int count = shown().size();
        assertEquals("ringing again", 0, ReminderAlarms.deliverDue(context));
        assertEquals("app update", 0, ReminderAlarms.deliverDue(context));
        now += 3600_000L;
        assertEquals("an hour later", 0, ReminderAlarms.deliverDue(context));
        Reminders.rescheduleAll(context); // opening the app
        assertEquals(-1, alarm());
        assertEquals(count, shown().size());
    }

    @Test
    public void quietAreasAndAlertsOffShowNothingAndDoNotPileUp() {
        Reminder bill = Reminders.create("Internet bill", Reminder.TYPE_OTHER, "2027-03-02", null);
        bill.category = ReminderTemplates.BILLS;
        bill.alertDays = "0";
        bill.alertTime = "09:00";
        Reminders.save(context, bill);
        save("Dentist", "2027-03-02", "09:00");
        ReminderSettings.setQuietAreas(context, java.util.Collections.singleton(ReminderTemplates.BILLS));
        assertEquals(1, ring());
        assertEquals(List.of("Dentist"), titles());

        // Alerts off: no alarm; turning them back on later doesn't ring old alerts all at once.
        save("Swimming", "2027-03-02", "11:00");
        ReminderSettings.setAlertsEnabled(context, false);
        Reminders.rescheduleAll(context);
        assertEquals(-1, alarm());
        now = at("2027-03-02", "14:00", TORONTO);
        ReminderSettings.setAlertsEnabled(context, true);
        Reminders.rescheduleAll(context);
        assertEquals(-1, alarm());
    }

    @Test
    public void oldWorkManagerJobsAreCancelledOnce() throws Exception {
        WorkManager wm = WorkManager.getInstance(context);
        wm.enqueue(new OneTimeWorkRequest.Builder(ReminderWorker.class).setInitialDelay(1, TimeUnit.DAYS)
                .addTag(ReminderScheduler.TAG).build());
        ReminderAlarms.resetForTests(context);
        ReminderAlarms.reschedule(context);
        for (WorkInfo w : wm.getWorkInfosByTag(ReminderScheduler.TAG).get()) {
            assertEquals(WorkInfo.State.CANCELLED, w.getState());
        }
    }

    @Test
    public void approximateAlarmWhenExactTimingIsNotAllowed() {
        ShadowAlarmManager.setCanScheduleExactAlarms(false);
        save("Dentist", "2027-03-02", "09:00");
        assertEquals("still set (approximate, allowed while idle)", at("2027-03-02", "09:00", TORONTO), alarm());
        assertEquals(1, ring());
    }
}
