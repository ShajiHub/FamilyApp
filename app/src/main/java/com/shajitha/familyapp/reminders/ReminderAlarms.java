package com.shajitha.familyapp.reminders;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.VisibleForTesting;
import androidx.annotation.WorkerThread;

import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.data.FamilyDao;
import com.shajitha.familyapp.data.Recurrence;
import com.shajitha.familyapp.data.Reminder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TimeZone;

/**
 * Reminder alerts with <b>one</b> alarm: the earliest alert that hasn't been shown yet, across all
 * reminders. When it rings, every reminder due by then is shown (several at the same minute share
 * one gentle, grouped notification) and the next alarm is set. Nothing runs between alerts.
 *
 * <p>Each alert is remembered as "reminder, date, which alert, time" (for example
 * "12|2027-03-14|1|09:00" for one day before at 9:00), so a clock change, time-zone move, restart or
 * app update can never show it twice, while a new time on the same day still rings.
 * Alerts whose time had already passed when a reminder was created or last changed are skipped.
 * Nothing here completes, deletes or changes a reminder, except clearing a used "remind me later".
 *
 * <p>Timing: an exact alarm when Android allows it ("Alarms &amp; reminders"), otherwise an
 * approximate one that still works in Doze (usually within minutes).
 */
public final class ReminderAlarms {

    static final String PREFS = "reminder_alarms";
    static final String KEY_BASELINE = "baseline";
    static final String KEY_DELIVERED = "delivered";
    static final String KEY_NEXT = "next_alarm";
    static final String KEY_LEGACY_CANCELLED = "legacy_work_cancelled";
    /** An alert shown more than this late counts as "while your phone was off or busy". */
    static final long LATE_AFTER_MS = 10 * 60_000L;
    static final String ACTION_ALARM = "com.shajitha.familyapp.action.REMINDER_ALARM";

    private ReminderAlarms() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    // ---------- Alert moments ----------

    /** One alert of a reminder: when, and its key for "already shown". */
    static final class Alert {
        final Reminder reminder;
        final long at;
        final String key;

        Alert(Reminder reminder, long at, String key) {
            this.reminder = reminder;
            this.at = at;
            this.key = key;
        }
    }

    /**
     * The day whose alerts count. A healthy habit is daily: if its date has passed (it wasn't ticked
     * yesterday), it still reminds today. Everything else uses its own date.
     */
    static String alertDate(Reminder r) {
        if (isDailyHabit(r)) {
            java.util.Calendar c = java.util.Calendar.getInstance(TimeZone.getDefault());
            c.setTimeInMillis(ReminderScheduler.clock.now());
            String today = new Recurrence.Day(c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1,
                    c.get(java.util.Calendar.DAY_OF_MONTH)).toString();
            if (r.dueDate.compareTo(today) < 0) {
                return today;
            }
        }
        return r.dueDate;
    }

    /** Every alert of this reminder's current date (and its "remind me later"), earliest first. */
    static List<Alert> alertsOf(Context context, Reminder r) {
        List<Alert> list = new ArrayList<>();
        String first = alertDate(r);
        Recurrence.Day firstDay = Recurrence.Day.parse(first);
        if (firstDay == null || !Reminder.STATUS_ACTIVE.equals(r.status)) {
            return list;
        }
        // A daily habit also has tomorrow's times, so its first reminder tomorrow is always set.
        List<String> dates = new ArrayList<>();
        dates.add(first);
        if (isDailyHabit(r)) {
            dates.add(firstDay.plusDays(1).toString());
        }
        for (String date : dates) {
            addAlerts(context, r, date, list);
        }
        if (r.snoozedUntil != null) {
            list.add(new Alert(r, r.snoozedUntil, r.id + "|later|" + r.snoozedUntil));
        }
        Collections.sort(list, (a, b) -> Long.compare(a.at, b.at));
        return list;
    }

    static boolean isDailyHabit(Reminder r) {
        return Reminder.TYPE_HABIT.equals(r.type) && !Recurrence.NONE.equals(r.repeatUnit);
    }

    private static void addAlerts(Context context, Reminder r, String date, List<Alert> list) {
        Recurrence.Day due = Recurrence.Day.parse(date);
        java.util.List<String> times = ReminderSettings.alertTimes(context, r);
        TimeZone zone = TimeZone.getDefault();
        for (int days : Recurrence.parseAlertDays(r.alertDays)) {
            for (String time : times) { // usually one; a habit can have several a day
                long at = Recurrence.alertMoment(due, days, time, zone);
                // "Remind me later" replaces the alerts before it.
                if (r.snoozedUntil == null || at >= r.snoozedUntil) {
                    // Includes the time: each time of day is its own alert, and a new time rings again.
                    list.add(new Alert(r, at, r.id + "|" + date + "|" + days + "|" + time));
                }
            }
        }
    }

    /** Alerts that may still be shown: after the reminder was last changed, and not shown yet. */
    private static boolean pending(Alert a, long baseline, Set<String> delivered) {
        return a.at > baseline && a.at > a.reminder.updatedAt && !delivered.contains(a.key)
                && !delivered.contains(a.key.substring(0, a.key.lastIndexOf('|'))); // recorded by version 2.0.x (no time)
    }

    private static List<Reminder> active(Context context) {
        FamilyDao dao = AppDatabase.get(context).dao();
        return dao.activeRemindersNow();
    }

    /** The time from which alerts are shown: the first time this version ran (never backwards). */
    private static long baseline(Context context, long now) {
        SharedPreferences p = prefs(context);
        if (!p.contains(KEY_BASELINE)) {
            p.edit().putLong(KEY_BASELINE, now).commit();
            return now;
        }
        return p.getLong(KEY_BASELINE, now);
    }

    /** Alerts from before now won't be shown (used when alerts or an area are switched back on). */
    static void startFresh(Context context) {
        prefs(context).edit().putLong(KEY_BASELINE, ReminderScheduler.clock.now()).commit();
    }

    private static Set<String> delivered(Context context) {
        return new HashSet<>(prefs(context).getStringSet(KEY_DELIVERED, Collections.emptySet()));
    }

    // ---------- Scheduling ----------

    /**
     * Sets the one alarm for the earliest alert not shown yet (or cancels it when there is none).
     * Call after any change to reminders or settings; cheap enough to call often.
     */
    @WorkerThread
    public static synchronized void reschedule(@NonNull Context context) {
        cancelOldWorkOnce(context);
        long now = ReminderScheduler.clock.now();
        long baseline = baseline(context, now);
        long next = -1;
        if (ReminderSettings.alertsEnabled(context)) {
            Set<String> delivered = delivered(context);
            for (Reminder r : active(context)) {
                if (!ReminderSettings.areaAlerts(context, r)) {
                    continue;
                }
                for (Alert a : alertsOf(context, r)) {
                    if (pending(a, baseline, delivered)) {
                        if (next < 0 || a.at < next) {
                            next = a.at;
                        }
                        break; // earliest pending alert of this reminder
                    }
                }
            }
        }
        setAlarm(context, next < 0 ? -1 : Math.max(next, now));
    }

    /** The moment the alarm is set for, or -1 (tests and the device-testing guide). */
    public static long nextAlarm(@NonNull Context context) {
        return prefs(context).getLong(KEY_NEXT, -1);
    }

    private static void setAlarm(Context context, long at) {
        prefs(context).edit().putLong(KEY_NEXT, at).apply();
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        PendingIntent pi = pendingIntent(context);
        if (at < 0) {
            am.cancel(pi);
        } else if (TimerAlarm.canBeExact(context)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
        } else {
            am.set(AlarmManager.RTC_WAKEUP, at, pi);
        }
    }

    static PendingIntent pendingIntent(Context context) {
        Intent intent = new Intent(context, Receiver.class).setAction(ACTION_ALARM);
        return PendingIntent.getBroadcast(context, 4100, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    // ---------- When the alarm rings (or after a restart, update or clock change) ----------

    /**
     * Shows every reminder whose alert time has come and hasn't been shown, then sets the next
     * alarm. Returns how many reminders were shown.
     */
    @WorkerThread
    public static synchronized int deliverDue(@NonNull Context context) {
        long now = ReminderScheduler.clock.now();
        long baseline = baseline(context, now);
        Set<String> delivered = delivered(context);
        List<Reminder> all = active(context);
        List<Reminder> due = new ArrayList<>();
        List<String> keys = new ArrayList<>();
        long earliest = Long.MAX_VALUE;
        for (Reminder r : all) {
            boolean show = false;
            for (Alert a : alertsOf(context, r)) {
                if (a.at <= now && pending(a, baseline, delivered)) {
                    keys.add(a.key); // every passed alert counts as shown: one notification per reminder
                    show = true;
                    earliest = Math.min(earliest, a.at);
                }
            }
            if (show && ReminderSettings.areaAlerts(context, r)) {
                due.add(r);
            }
        }
        // Remember first, then show: a crash in between can never show anything twice.
        delivered.addAll(keys);
        prefs(context).edit().putStringSet(KEY_DELIVERED, prune(delivered, all)).commit();
        int shown = 0;
        if (!due.isEmpty() && ReminderSettings.alertsEnabled(context)) {
            boolean late = earliest < now - LATE_AFTER_MS;
            shown = Notifications.showReminders(context, due, late) ? due.size() : 0;
        }
        // A used "remind me later" is cleared (the reminder itself is unchanged).
        FamilyDao dao = AppDatabase.get(context).dao();
        for (Reminder r : due) {
            if (r.snoozedUntil != null && r.snoozedUntil <= now) {
                r.snoozedUntil = null;
                dao.update(r);
            }
        }
        reschedule(context);
        return shown;
    }

    /** Keeps only the keys of reminders that still have that date (or that "later" time). */
    static Set<String> prune(Set<String> delivered, List<Reminder> active) {
        Set<String> current = new HashSet<>();
        for (Reminder r : active) {
            current.add(r.id + "|" + alertDate(r) + "|");
            if (isDailyHabit(r)) {
                Recurrence.Day d = Recurrence.Day.parse(alertDate(r));
                if (d != null) {
                    current.add(r.id + "|" + d.plusDays(1) + "|");
                }
            }
            if (r.snoozedUntil != null) {
                current.add(r.id + "|later|" + r.snoozedUntil);
            }
        }
        Set<String> kept = new HashSet<>();
        for (String key : delivered) {
            String[] parts = key.split("\\|");
            String prefix = parts.length > 1 && "later".equals(parts[1]) ? key : parts[0] + "|" + (parts.length > 1 ? parts[1] : "") + "|";
            if (current.contains(prefix)) {
                kept.add(key);
            }
        }
        return kept;
    }

    /** Version 2.0 used one WorkManager job per reminder; those are cancelled once (data untouched). */
    private static void cancelOldWorkOnce(Context context) {
        SharedPreferences p = prefs(context);
        if (p.getBoolean(KEY_LEGACY_CANCELLED, false)) {
            return;
        }
        try {
            androidx.work.WorkManager.getInstance(context).cancelAllWorkByTag(ReminderScheduler.TAG);
        } catch (IllegalStateException ignored) {
            // WorkManager not available: nothing was scheduled with it.
        }
        p.edit().putBoolean(KEY_LEGACY_CANCELLED, true).apply();
    }

    @VisibleForTesting
    public static void resetForTests(Context context) {
        prefs(context).edit().clear().commit();
    }

    /**
     * The alarm, and Android's "phone restarted", "app updated", "time or time zone changed" and
     * "exact alarms allowed" messages. Not exported: other apps can't send it anything; Android's
     * own system messages still arrive.
     */
    public static class Receiver extends BroadcastReceiver {

        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (!isHandled(action)) {
                return;
            }
            Context app = context.getApplicationContext();
            PendingResult result = goAsync();
            new Thread(() -> {
                try {
                    deliverDue(app);
                } catch (RuntimeException ignored) {
                    // Database unavailable (recovery screen): the app reschedules when it opens.
                } finally {
                    result.finish();
                }
            }, "reminder-alarm").start();
        }

        static boolean isHandled(String action) {
            return ACTION_ALARM.equals(action)
                    || Intent.ACTION_BOOT_COMPLETED.equals(action)
                    || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                    || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                    || Intent.ACTION_TIME_CHANGED.equals(action)
                    || "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED".equals(action);
        }
    }
}
