package com.shajitha.familyapp.reminders;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.shajitha.familyapp.data.Reminder;

/** Notification settings (Home ⋮ → Settings). Everything is off until the family turns it on. */
public final class ReminderSettings {

    static final String PREFS = "settings";
    static final String KEY_ALERTS = "reminder_alerts";
    static final String KEY_ALERT_TIME = "alert_time";
    static final String KEY_LOCK_DETAILS = "lock_screen_details";
    static final String KEY_TIMER_ALERTS = "timer_alerts";
    static final String KEY_TIMER_SOUND = "timer_sound";
    static final String KEY_TIMER_VOICE = "timer_voice";
    static final String KEY_REMINDER_SOUND = "reminder_sound";
    static final String KEY_QUIET_AREAS = "quiet_areas";
    public static final String DEFAULT_ALERT_TIME = "09:00";

    private ReminderSettings() {
    }

    private static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean alertsEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ALERTS, false);
    }

    public static void setAlertsEnabled(Context context, boolean on) {
        if (on && !alertsEnabled(context)) {
            ReminderAlarms.startFresh(context); // alerts missed while off don't all ring at once
        }
        prefs(context).edit().putBoolean(KEY_ALERTS, on).apply();
    }

    /**
     * The time a reminder notifies. From version 2.1 every reminder with a notification stores its
     * own time ("When to remind me"). Reminders made earlier without one keep using the time that
     * was set in Settings then (default 9:00), so their alerts don't change.
     */
    @NonNull
    public static String effectiveAlertTime(Context context, @NonNull Reminder r) {
        return alertTimes(context, r).get(0);
    }

    /**
     * Every time of day a reminder notifies, earliest first. Usually one; a healthy habit can have
     * several (for example "Drink water" at 9:00, 12:00 and 15:00), stored as "09:00,12:00,15:00".
     */
    @NonNull
    public static java.util.List<String> alertTimes(Context context, @NonNull Reminder r) {
        java.util.List<String> times = new java.util.ArrayList<>();
        if (r.alertTime != null) {
            for (String t : r.alertTime.split(",")) {
                if (!t.trim().isEmpty()) {
                    times.add(t.trim());
                }
            }
        }
        if (times.isEmpty()) {
            times.add(alertTime(context));
        }
        return times;
    }

    /**
     * The app-wide alert time from version 2.0 (Settings → Alert time, now removed). Only used for
     * older reminders without a time of their own, and as the default for chores and habits.
     */
    @NonNull
    public static String alertTime(Context context) {
        String t = prefs(context).getString(KEY_ALERT_TIME, DEFAULT_ALERT_TIME);
        return t == null || !t.matches("\\d{2}:\\d{2}") ? DEFAULT_ALERT_TIME : t;
    }

    public static void setAlertTime(Context context, String hhmm) {
        prefs(context).edit().putString(KEY_ALERT_TIME, hhmm).apply();
    }

    /** Whether reminder titles may show on the lock screen. Off by default (private). */
    public static boolean lockScreenDetails(Context context) {
        return prefs(context).getBoolean(KEY_LOCK_DETAILS, false);
    }

    public static void setLockScreenDetails(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_LOCK_DETAILS, on).apply();
    }

    /** Whether the Timer alerts when it finishes while FamilyApp is closed. */
    public static boolean timerAlerts(Context context) {
        return prefs(context).getBoolean(KEY_TIMER_ALERTS, false);
    }

    public static void setTimerAlerts(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_TIMER_ALERTS, on).apply();
    }

    /** Gentle chime when the Timer finishes (on by default; can be turned off). */
    public static boolean timerSound(Context context) {
        return prefs(context).getBoolean(KEY_TIMER_SOUND, true);
    }

    public static void setTimerSound(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_TIMER_SOUND, on).apply();
    }

    /** Say the timer's name aloud when it finishes (off by default; only the family turns it on). */
    public static boolean timerVoice(Context context) {
        return prefs(context).getBoolean(KEY_TIMER_VOICE, false);
    }

    public static void setTimerVoice(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_TIMER_VOICE, on).apply();
    }

    /** Gentle chime with reminder notifications (on by default; off = silent notifications). */
    public static boolean reminderSound(Context context) {
        return prefs(context).getBoolean(KEY_REMINDER_SOUND, true);
    }

    public static void setReminderSound(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_REMINDER_SOUND, on).apply();
    }

    /**
     * Areas (Documents, Bills, Pets, ...) whose alerts are turned off. Their reminders stay in the
     * list; they just don't send notifications.
     */
    @NonNull
    public static java.util.Set<String> quietAreas(Context context) {
        java.util.Set<String> saved = prefs(context).getStringSet(KEY_QUIET_AREAS, null);
        return saved == null ? new java.util.HashSet<>() : new java.util.HashSet<>(saved);
    }

    public static void setQuietAreas(Context context, @NonNull java.util.Set<String> areas) {
        if (!quietAreas(context).equals(areas)) {
            ReminderAlarms.startFresh(context); // an area turned back on doesn't ring its old alerts
        }
        prefs(context).edit().putStringSet(KEY_QUIET_AREAS, new java.util.HashSet<>(areas)).apply();
    }

    /** Whether reminders of this area may send alerts (chores and habits always may). */
    public static boolean areaAlerts(Context context, @NonNull Reminder r) {
        if (Reminder.TYPE_CHORE.equals(r.type) || Reminder.TYPE_HABIT.equals(r.type)) {
            return true;
        }
        return !quietAreas(context).contains(ReminderTemplates.areaOf(r));
    }

    /** Suggested advance alerts (days before) for a new reminder of this type; always editable. */
    @NonNull
    public static String defaultAlertDays(@NonNull String type) {
        switch (type) {
            case Reminder.TYPE_RENEWAL:
                return "30,7";
            case Reminder.TYPE_APPOINTMENT:
            case Reminder.TYPE_VACCINATION:
                return "1";
            case Reminder.TYPE_LIBRARY:
                return "2";
            default:
                return "0";
        }
    }
}
