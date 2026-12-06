package com.shajitha.familyapp.timer;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.shajitha.familyapp.reminders.ReminderSettings;
import com.shajitha.familyapp.reminders.Sounds;
import com.shajitha.familyapp.reminders.TimerAlarm;

import java.util.List;

/**
 * One alarm for all running timers: it is set for whichever finishes first, and set again after
 * each one. It uses phone uptime (not the clock), so changing the time or time zone doesn't move it.
 * Separate from the reminder alarm (its own receiver, action and request code), so timers never
 * change reminders, snoozes or habit reminders.
 *
 * <p>Only while "Alert when the timer finishes" is on (it is never switched on here). With it off,
 * no alarm is set at all, and timers simply show as finished when the Timer is opened: the times are
 * saved, so a finished timer is never lost. No background service and no polling.
 */
public final class TimerAlarms {

    static final String ACTION_TIMERS_DUE = "com.shajitha.familyapp.action.TIMERS_DUE";
    /** Not 0 (the older single Timer's alarm) and not 4100 (reminders). */
    static final int REQUEST_CODE = 4200;

    /** True while the Timer screen is showing: it chimes itself, so no notification is needed. */
    public static volatile boolean screenVisible;

    private TimerAlarms() {
    }

    static PendingIntent pendingIntent(Context context) {
        Intent intent = new Intent(context, Receiver.class).setAction(ACTION_TIMERS_DUE);
        return PendingIntent.getBroadcast(context, REQUEST_CODE, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Sets the alarm for the next timer to finish, or cancels it if none is running or alerts are off. */
    public static void update(@NonNull Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        TimerAlarm.cancelLegacy(context); // the older single Timer's alarm is never needed now
        PendingIntent pi = pendingIntent(context);
        long left = ReminderSettings.timerAlerts(context) ? TimerStore.millisUntilNextEnd(context) : -1;
        if (left < 0) {
            am.cancel(pi);
            return;
        }
        long at = TimerStore.elapsedNow() + left;
        int type = AlarmManager.ELAPSED_REALTIME_WAKEUP;
        if (TimerAlarm.canBeExact(context)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(type, at, pi);
            } else {
                am.setExact(type, at, pi);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            am.setAndAllowWhileIdle(type, at, pi); // may be a few minutes late
        } else {
            am.set(type, at, pi);
        }
    }

    /**
     * Marks every timer whose time is up as finished (each only once), shows "Time's up" for them if
     * alerts are on and allowed (not while the Timer screen is showing), and sets the next alarm.
     * Returns the timers that just finished.
     */
    @NonNull
    public static List<TimerStore.Timer> deliverDue(@NonNull Context context) {
        List<TimerStore.Timer> done = TimerStore.inUse(context)
                ? TimerStore.finishDue(context) : java.util.Collections.emptyList();
        if (!done.isEmpty() && !screenVisible) {
            TimerNotifications.showFinished(context, done);
        }
        update(context);
        return done;
    }

    /**
     * When a timer's time is up (the alarm, or the Timer screen's own second-by-second check): marks
     * the finished timers and lets the family know once, whichever of the two gets there first.
     * <ul>
     *   <li>On the Timer screen: the chime (if switched on and the phone's sound settings allow it).</li>
     *   <li>Elsewhere: the "Time's up" notification (if alerts are on), which chimes by itself.</li>
     *   <li>Then the timer names, aloud, if the voice is switched on ({@link TimerVoice}).</li>
     * </ul>
     * Call on the main thread. {@code whenQuiet} runs once nothing more will be said.
     */
    @NonNull
    public static List<TimerStore.Timer> deliverAndAnnounce(@NonNull Context context, @Nullable Runnable whenQuiet) {
        boolean onScreen = screenVisible;
        List<TimerStore.Timer> done = TimerStore.inUse(context)
                ? TimerStore.finishDue(context) : java.util.Collections.<TimerStore.Timer>emptyList();
        boolean chimed = false;
        if (!done.isEmpty()) {
            boolean soundOn = ReminderSettings.timerSound(context) && Sounds.soundAllowed(context);
            if (onScreen) {
                if (soundOn) {
                    Sounds.playChime(context);
                    chimed = true;
                }
            } else {
                chimed = TimerNotifications.showFinished(context, done) && soundOn;
            }
        }
        update(context);
        TimerVoice.announce(context, done, chimed, !onScreen, whenQuiet);
        return done;
    }

    /**
     * If the older single Timer was running, paused or showing "Time Up" (for example FamilyApp was
     * updated meanwhile), copies it in now so it carries on here. Otherwise copies nothing yet.
     */
    public static void takeOverOlderTimer(@NonNull Context context) {
        android.content.SharedPreferences p = context.getSharedPreferences(TimerStore.PREFS, Context.MODE_PRIVATE);
        if (!TimerStore.inUse(context) && (p.getBoolean(TimerStore.LEGACY_RUNNING, false)
                || p.getBoolean(TimerStore.LEGACY_TIME_UP, false) || p.getString(TimerStore.LEGACY_PRESET, null) != null)) {
            TimerStore.timers(context); // the one-time copy
        }
        TimerAlarm.cancelLegacy(context);
    }

    /** After a restart or an app update: moves timers onto the new uptime and sets the alarm again. */
    public static void afterRestart(@NonNull Context context) {
        takeOverOlderTimer(context);
        TimerStore.followRestart(context);
        deliverDue(context); // one that ended while the phone was off is shown once, now
    }

    /** Receives the timer alarm. Not exported: only FamilyApp's own alarm can reach it. */
    public static class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (ACTION_TIMERS_DUE.equals(intent.getAction())) {
                // Kept alive (up to 10 seconds) only while the voice, if on, says the names.
                PendingResult result = goAsync();
                deliverAndAnnounce(context, () -> {
                    if (result != null) {
                        result.finish();
                    }
                });
            }
        }
    }

    @VisibleForTesting
    static void resetForTests(Context context) {
        screenVisible = false;
        TimerVoice.resetForTests();
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        am.cancel(pendingIntent(context));
    }
}
