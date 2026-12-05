package com.shajitha.familyapp.timer;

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
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

import androidx.core.app.NotificationCompat;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.Configuration;
import androidx.work.testing.SynchronousExecutor;
import androidx.work.testing.WorkManagerTestInitHelper;

import com.shajitha.familyapp.FamAppTimer;
import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.data.Recurrence;
import com.shajitha.familyapp.data.Reminder;
import com.shajitha.familyapp.reminders.BootReceiver;
import com.shajitha.familyapp.reminders.ReminderAlarms;
import com.shajitha.familyapp.reminders.ReminderScheduler;
import com.shajitha.familyapp.reminders.ReminderSettings;
import com.shajitha.familyapp.reminders.Reminders;
import com.shajitha.familyapp.timer.TimerStore.State;
import com.shajitha.familyapp.timer.TimerStore.Timer;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.shadows.ShadowAlarmManager;

import java.util.ArrayList;
import java.util.List;
import java.util.TimeZone;

/** Step 2: the one timer alarm and "Time's up" notifications, kept apart from reminders. */
@RunWith(AndroidJUnit4.class)
public class TimerAlarmsTest {

    private Context context;
    private TimerStoreTest.FakeClock clock;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        TimerStore.resetForTests(context);
        TimerAlarms.resetForTests(context);
        clock = new TimerStoreTest.FakeClock();
        TimerStore.clock = clock;
        shadowOf((Application) context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        ShadowAlarmManager.setCanScheduleExactAlarms(true);
        ReminderSettings.setTimerAlerts(context, true);
    }

    @After
    public void tearDown() {
        TimerStore.resetForTests(context);
        TimerAlarms.resetForTests(context);
        ReminderSettings.setTimerAlerts(context, false);
    }

    private ShadowAlarmManager alarms() {
        return shadowOf((AlarmManager) context.getSystemService(Context.ALARM_SERVICE));
    }

    /** The timers' alarm, or null. */
    private ShadowAlarmManager.ScheduledAlarm timerAlarm() {
        PendingIntent ours = TimerAlarms.pendingIntent(context);
        for (ShadowAlarmManager.ScheduledAlarm a : alarms().getScheduledAlarms()) {
            if (ours.equals(a.operation)) {
                return a;
            }
        }
        return null;
    }

    /** Lets the alarm go off: moves the clock to it and delivers it to the receiver. */
    private void ring() {
        ShadowAlarmManager.ScheduledAlarm a = timerAlarm();
        assertNotNull("an alarm is set", a);
        clock.advance(a.getTriggerAtMs() - clock.elapsed);
        new TimerAlarms.Receiver().onReceive(context, new Intent(TimerAlarms.ACTION_TIMERS_DUE));
    }

    private List<Notification> shown() {
        return shadowOf((NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE)).getAllNotifications();
    }

    private List<String> titles() {
        List<String> t = new ArrayList<>();
        for (Notification n : shown()) {
            t.add(String.valueOf(n.extras.getCharSequence(NotificationCompat.EXTRA_TITLE)));
        }
        return t;
    }

    @Test
    public void noAlarmWhileAlertsAreOffAndAlertsAreNeverTurnedOn() {
        ReminderSettings.setTimerAlerts(context, false);
        Timer t = Timers.start(context, "Teeth", 60, null);
        assertNull("no alarm, so the phone is never woken", timerAlarm());
        assertFalse(ReminderSettings.timerAlerts(context));
        // The finished state is still kept: it shows as finished when the Timer is opened.
        clock.advance(61_000);
        TimerAlarms.deliverDue(context);
        assertEquals(State.FINISHED, TimerStore.timer(context, t.id).state);
        assertTrue(shown().isEmpty());
        assertFalse(ReminderSettings.timerAlerts(context));
    }

    @Test
    public void oneAlarmForTheNextTimerOnPhoneUptime() {
        Timer longer = Timers.start(context, "Homework", 300, null);
        Timer shorter = Timers.start(context, "Teeth", 60, null);
        assertEquals(1, alarms().getScheduledAlarms().size());
        assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, timerAlarm().getType());
        assertEquals(clock.elapsed + 60_000, timerAlarm().getTriggerAtMs());
        Timers.pause(context, shorter.id);
        assertEquals(clock.elapsed + 300_000, timerAlarm().getTriggerAtMs());
        Timers.remove(context, longer.id);
        assertNull("only a paused timer left: no alarm", timerAlarm());
        Timers.resume(context, shorter.id);
        assertEquals(clock.elapsed + 60_000, timerAlarm().getTriggerAtMs());
        // Changing the phone's clock doesn't move it.
        clock.wall += 3_600_000;
        TimerAlarms.update(context);
        assertEquals(clock.elapsed + 60_000, timerAlarm().getTriggerAtMs());
    }

    @Test
    public void timersFinishingTogetherShareOneSoundAndEachHasItsOwnNotification() {
        Timer a = Timers.start(context, "Teeth", 60, null);
        Timer b = Timers.start(context, "Pyjamas", 60, null);
        Timer c = Timers.start(context, "Story", 120, null);
        ring();
        assertEquals(State.FINISHED, TimerStore.timer(context, a.id).state);
        assertEquals(State.FINISHED, TimerStore.timer(context, b.id).state);
        assertEquals(State.RUNNING, TimerStore.timer(context, c.id).state);
        assertEquals("2 timers + 1 summary", 3, shown().size());
        assertTrue(titles().contains("Time's up: Teeth"));
        assertTrue(titles().contains("Time's up: Pyjamas"));
        assertTrue(titles().contains("2 timers finished"));
        for (Notification n : shown()) {
            assertEquals(TimerNotifications.GROUP, n.getGroup());
            assertEquals("only the summary sounds", Notification.GROUP_ALERT_SUMMARY, n.getGroupAlertBehavior());
        }
        // Delivered once only.
        assertTrue(TimerAlarms.deliverDue(context).isEmpty());
        assertEquals(3, shown().size());
        ring();
        assertTrue(titles().contains("Time's up: Story"));
        assertNull("nothing left running", timerAlarm());
    }

    @Test
    public void finishedTimersAreKeptWhenNotificationsAreNotAllowed() {
        shadowOf((Application) context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS);
        Timer t = Timers.start(context, "Teeth", 60, null);
        ring();
        assertTrue(shown().isEmpty());
        assertEquals(State.FINISHED, TimerStore.timer(context, t.id).state);
        assertEquals(1, Timers.finished(context).size());
    }

    @Test
    public void whileTheTimerScreenIsShowingItChimesItselfSoNoNotification() {
        TimerAlarms.screenVisible = true;
        Timer t = Timers.start(context, "Teeth", 60, null);
        ring();
        assertTrue(shown().isEmpty());
        assertEquals(State.FINISHED, TimerStore.timer(context, t.id).state);
    }

    @Test
    public void finishedCardsStayUntilDismissedAndDismissingRemovesOnlyThem() {
        Timer a = Timers.start(context, "Teeth", 60, null);
        Timer b = Timers.start(context, "Pyjamas", 60, null);
        Timer running = Timers.start(context, "Story", 600, null);
        ring();
        clock.advance(60_000);
        TimerAlarms.deliverDue(context);
        assertEquals("not removed by time passing", 2, Timers.finished(context).size());
        assertTrue(Timers.remove(context, a.id)); // Dismiss one card
        assertTrue(titles().contains("Time's up: Pyjamas"));
        assertFalse(titles().contains("Time's up: Teeth"));
        assertEquals(1, Timers.dismissFinished(context));
        assertTrue("notifications gone with the cards", shown().isEmpty());
        assertEquals(List.of(running.id), List.of(TimerStore.timers(context).get(0).id));
        assertNull(TimerStore.timer(context, b.id));
    }

    @Test
    public void tappingTheNotificationOpensTheTimerScreen() throws Exception {
        Timer t = Timers.start(context, "Teeth", 60, null);
        ring();
        Notification n = shown().get(0);
        Intent open = shadowOf(n.contentIntent).getSavedIntent();
        assertEquals(FamAppTimer.class.getName(), open.getComponent().getClassName());
        assertEquals(t.id, open.getLongExtra(TimerNotifications.EXTRA_TIMER_ID, -1));
        assertTrue(shadowOf(n.contentIntent).isActivityIntent());
    }

    @Test
    public void theLockScreenShowsNoNameWhenDetailsAreHidden() {
        ReminderSettings.setLockScreenDetails(context, false);
        try {
            Timer t = Timers.start(context, "Secret surprise", 60, null);
            ring();
            Notification n = shown().get(0);
            assertEquals(NotificationCompat.VISIBILITY_PRIVATE, n.visibility);
            assertEquals("A timer from FamilyApp finished",
                    String.valueOf(n.publicVersion.extras.getCharSequence(NotificationCompat.EXTRA_TEXT)));
            assertNotNull(t);
        } finally {
            ReminderSettings.setLockScreenDetails(context, true);
        }
    }

    @Test
    public void afterARestartTheAlarmIsSetAgainAndAMissedTimerIsShownOnce() {
        Timer missed = Timers.start(context, "Teeth", 60, null);
        Timer later = Timers.start(context, "Homework", 3600, null);
        // The phone is off for 10 minutes; uptime starts again and the alarm is gone.
        ((AlarmManager) context.getSystemService(Context.ALARM_SERVICE)).cancel(TimerAlarms.pendingIntent(context));
        clock.boot++;
        clock.wall += 600_000;
        clock.elapsed = 15_000;
        new BootReceiver().onReceive(context, new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertEquals(State.FINISHED, TimerStore.timer(context, missed.id).state);
        assertEquals(List.of("Time's up: Teeth"), titles());
        assertEquals("the rest, on the new uptime", clock.elapsed + 3_000_000, timerAlarm().getTriggerAtMs());
        new BootReceiver().onReceive(context, new Intent(Intent.ACTION_MY_PACKAGE_REPLACED));
        assertEquals("never shown twice", 1, shown().size());
        assertEquals(State.RUNNING, TimerStore.timer(context, later.id).state);
    }

    @Test
    public void aRestartBeforeTheNewTimerIsUsedChangesNothing() {
        context.getSharedPreferences(TimerStore.PREFS, Context.MODE_PRIVATE).edit()
                .putString("my_routines", "[{\"id\":1,\"name\":\"Reading\",\"minutes\":20}]").commit();
        new BootReceiver().onReceive(context, new Intent(Intent.ACTION_BOOT_COMPLETED));
        assertFalse("the older settings are not copied by the alarm", TimerStore.inUse(context));
        assertNull(timerAlarm());
    }

    @Test
    public void timersAndRemindersNeverChangeEachOther() {
        TimeZone original = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("America/Toronto"));
        AppDatabase.useDirectExecutorsForTests();
        AppDatabase.resetForTests();
        WorkManagerTestInitHelper.initializeTestWorkManager(context, new Configuration.Builder()
                .setMinimumLoggingLevel(Log.ERROR).setExecutor(new SynchronousExecutor()).build());
        long now = Recurrence.alertMoment(Recurrence.Day.parse("2027-03-01"), 0, "08:00", TimeZone.getDefault());
        ReminderScheduler.setTimeForTests(now);
        ReminderAlarms.resetForTests(context);
        ReminderSettings.setAlertsEnabled(context, true);
        try {
            Reminder dentist = Reminders.create("Dentist", Reminder.TYPE_APPOINTMENT, "2027-03-01", null);
            dentist.dueTime = "08:01";
            dentist.alertTime = "08:01";
            dentist.alertDays = "0";
            Reminders.save(context, dentist);
            long reminderAt = ReminderAlarms.nextAlarm(context);
            assertTrue(reminderAt > 0);

            Timer t = Timers.start(context, "Teeth", 60, null);
            assertEquals("two separate alarms", 2, alarms().getScheduledAlarms().size());
            ring();
            assertEquals("the reminder alarm is untouched", reminderAt, ReminderAlarms.nextAlarm(context));

            // The reminder comes due and is shown in its own group.
            ReminderScheduler.setTimeForTests(now + 60_000);
            assertEquals(1, ReminderAlarms.deliverDue(context));
            assertEquals(2, shown().size());
            Timers.remove(context, t.id); // Dismiss the timer
            assertEquals("the reminder notification stays", List.of("Dentist"), titles());
        } finally {
            ReminderScheduler.setTimeForTests(null);
            ReminderSettings.setAlertsEnabled(context, false);
            AppDatabase.resetForTests();
            TimeZone.setDefault(original);
        }
    }
}
