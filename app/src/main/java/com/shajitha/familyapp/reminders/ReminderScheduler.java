package com.shajitha.familyapp.reminders;

import android.content.Context;

import androidx.annotation.NonNull;

import com.shajitha.familyapp.data.Recurrence;
import com.shajitha.familyapp.data.Reminder;

import java.util.TimeZone;

/**
 * Alert timing for reminders. Version 2.0 kept one WorkManager job per reminder; alerts now use one
 * AlarmManager alarm for all reminders ({@link ReminderAlarms}), which is lighter and more reliable
 * in Doze. WorkManager stays in the app (unused) until the new alarms have been tested on devices.
 */
public final class ReminderScheduler {

    static final String TAG = "reminder";
    static final String KEY_ID = "id";
    static final String KEY_AT = "at";

    /** Current time; tests replace it. */
    interface Clock {
        long now();
    }

    static Clock clock = System::currentTimeMillis;

    /** Tests: pretend it's {@code millis} (null = the real time). */
    @androidx.annotation.VisibleForTesting
    public static void setTimeForTests(@androidx.annotation.Nullable Long millis) {
        clock = millis == null ? System::currentTimeMillis : () -> millis;
    }

    private ReminderScheduler() {
    }

    static String workName(long reminderId) {
        return "reminder-" + reminderId;
    }

    /** The next alert moment for this reminder, or -1 if there is none (or it isn't active). */
    public static long nextAlert(@NonNull Context context, @NonNull Reminder r, long now) {
        Recurrence.Day due = Recurrence.Day.parse(ReminderAlarms.alertDate(r));
        if (due == null || !Reminder.STATUS_ACTIVE.equals(r.status)) {
            return -1;
        }
        long best = -1;
        for (String time : ReminderSettings.alertTimes(context, r)) {
            long at = Recurrence.nextAlert(due, Recurrence.parseAlertDays(r.alertDays), time, r.snoozedUntil, now,
                    TimeZone.getDefault());
            if (at > 0 && (best < 0 || at < best)) {
                best = at;
            }
        }
        return best;
    }

    /**
     * After any change to a reminder: sets the one alarm again (see {@link ReminderAlarms}).
     * The reminder itself isn't needed any more; the parameter keeps the callers unchanged.
     */
    public static void schedule(@NonNull Context context, @NonNull Reminder r) {
        ReminderAlarms.reschedule(context);
    }

    /** After a reminder is deleted: sets the one alarm again without it. */
    public static void cancel(@NonNull Context context, long reminderId) {
        ReminderAlarms.reschedule(context);
    }
}
