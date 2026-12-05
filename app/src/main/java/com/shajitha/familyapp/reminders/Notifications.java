package com.shajitha.familyapp.reminders;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import com.shajitha.familyapp.R;
import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.data.FamilyDao;
import com.shajitha.familyapp.data.FamilyMember;
import com.shajitha.familyapp.data.Recurrence;
import com.shajitha.familyapp.data.Reminder;

import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

/**
 * Local notifications (no internet, no server). Private by default: the lock screen only shows
 * "You have a reminder" unless the family turns on lock-screen details in Settings. Reminder notes
 * are never shown in a notification.
 */
public final class Notifications {

    // Channels with the gentle chime, and quiet ones for when sounds are turned off in Settings.
    public static final String CHANNEL_REMINDERS = "reminders_gentle";
    public static final String CHANNEL_REMINDERS_QUIET = "reminders_quiet";
    public static final String CHANNEL_TIMER = "timer_gentle";
    public static final String CHANNEL_TIMER_QUIET = "timer_quiet";
    /** Phase 2 channels (default sound), replaced by the gentle ones above. */
    private static final String[] OLD_CHANNELS = {"reminders", "timer"};
    static final int TIMER_NOTIFICATION_ID = 1;
    private static final int REMINDER_ID_BASE = 10_000;

    private Notifications() {
    }

    /** Creates the notification categories people can switch off in Android settings. */
    public static void ensureChannels(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        for (String old : OLD_CHANNELS) {
            manager.deleteNotificationChannel(old);
        }
        android.net.Uri chime = Sounds.chimeUri(context);
        android.media.AudioAttributes notificationAudio = new android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        android.media.AudioAttributes alarmAudio = new android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build();

        NotificationChannel reminders = new NotificationChannel(CHANNEL_REMINDERS,
                context.getString(R.string.channel_reminders), NotificationManager.IMPORTANCE_DEFAULT);
        reminders.setDescription(context.getString(R.string.channel_reminders_description));
        reminders.setLockscreenVisibility(NotificationCompat.VISIBILITY_PRIVATE);
        reminders.setSound(chime, notificationAudio);

        NotificationChannel remindersQuiet = new NotificationChannel(CHANNEL_REMINDERS_QUIET,
                context.getString(R.string.channel_reminders_quiet), NotificationManager.IMPORTANCE_LOW);
        remindersQuiet.setDescription(context.getString(R.string.channel_reminders_description));
        remindersQuiet.setLockscreenVisibility(NotificationCompat.VISIBILITY_PRIVATE);
        remindersQuiet.setSound(null, null);

        NotificationChannel timer = new NotificationChannel(CHANNEL_TIMER,
                context.getString(R.string.channel_timer), NotificationManager.IMPORTANCE_HIGH);
        timer.setDescription(context.getString(R.string.channel_timer_description));
        timer.setSound(chime, alarmAudio);

        NotificationChannel timerQuiet = new NotificationChannel(CHANNEL_TIMER_QUIET,
                context.getString(R.string.channel_timer_quiet), NotificationManager.IMPORTANCE_DEFAULT);
        timerQuiet.setDescription(context.getString(R.string.channel_timer_description));
        timerQuiet.setSound(null, null);

        manager.createNotificationChannel(reminders);
        manager.createNotificationChannel(remindersQuiet);
        manager.createNotificationChannel(timer);
        manager.createNotificationChannel(timerQuiet);
    }

    static String reminderChannel(Context context) {
        return ReminderSettings.reminderSound(context) ? CHANNEL_REMINDERS : CHANNEL_REMINDERS_QUIET;
    }

    public static String timerChannel(Context context) {
        return ReminderSettings.timerSound(context) ? CHANNEL_TIMER : CHANNEL_TIMER_QUIET;
    }

    /** Whether FamilyApp may show notifications at all (permission on Android 13+ and the user's settings). */
    public static boolean allowed(@NonNull Context context) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context,
                Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return false;
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled();
    }

    static int reminderNotificationId(long reminderId) {
        return REMINDER_ID_BASE + (int) (reminderId % 1_000_000);
    }

    /** Builds a reminder notification (separate from posting, so it can be tested). */
    @NonNull
    static NotificationCompat.Builder buildReminder(@NonNull Context context, @NonNull Reminder r,
                                                    @androidx.annotation.Nullable FamilyMember member, long now) {
        String when = dueText(context, r.dueDate, now);
        if (r.dueTime != null) {
            when = context.getString(R.string.notify_when_time, when, formatTime(context, r.dueTime));
        }
        String text = member == null ? when : context.getString(R.string.notify_for_member, when, member.name);
        boolean details = ReminderSettings.lockScreenDetails(context);

        // What the lock screen shows when details are hidden.
        String channel = reminderChannel(context);
        NotificationCompat.Builder publicVersion = new NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_event)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(context.getString(R.string.notify_private_text));

        PendingIntent openApp = openDueList(context); // FamilyApp's list of everything due

        NotificationCompat.Builder b = new NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_event)
                .setContentTitle(r.title) // notes are never included
                .setContentText(text)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(ReminderSettings.reminderSound(context) ? NotificationCompat.PRIORITY_DEFAULT : NotificationCompat.PRIORITY_LOW)
                .setSilent(!ReminderSettings.reminderSound(context))
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .setVisibility(details ? NotificationCompat.VISIBILITY_PUBLIC : NotificationCompat.VISIBILITY_PRIVATE)
                .addAction(0, context.getString(R.string.notify_action_done),
                        ReminderActionReceiver.pendingIntent(context, ReminderActionReceiver.ACTION_DONE, r.id));
        // Snooze 10 minutes, at most 3 times for this date; after that, Done and Reschedule remain.
        if (Reminders.snoozesLeft(context, r) > 0) {
            b.addAction(0, context.getString(R.string.notify_action_snooze),
                    ReminderActionReceiver.pendingIntent(context, ReminderActionReceiver.ACTION_SNOOZE, r.id));
        }
        if (!Reminder.TYPE_HABIT.equals(r.type)) { // a habit is daily, with its own times
            b.addAction(0, context.getString(R.string.notify_action_reschedule), openReschedule(context, r.id)); // this reminder's editor
        }
        if (!details) {
            b.setPublicVersion(publicVersion.build());
        }
        return b;
    }

    static final String GROUP = "familyapp_reminders";
    static final int SUMMARY_ID = 9_999;

    /**
     * Shows the reminders that are due now. One reminder: its own notification. Several at the
     * same moment, or anything shown late (phone off, Doze): each keeps its own notification with
     * its own Done and Tomorrow buttons, gathered under one summary that makes the only sound.
     * The lock screen shows only how many there are, never their titles.
     */
    public static boolean showReminders(@NonNull Context context, @NonNull List<Reminder> due, boolean late) {
        if (due.isEmpty() || !ReminderSettings.alertsEnabled(context) || !allowed(context)) {
            return false;
        }
        ensureChannels(context);
        long now = ReminderScheduler.clock.now();
        NotificationManagerCompat nm = NotificationManagerCompat.from(context);
        FamilyDao dao = AppDatabase.get(context).dao();
        try {
            if (due.size() == 1) {
                Reminder r = due.get(0);
                nm.notify(reminderNotificationId(r.id), buildReminder(context, r, member(dao, r), now).build());
                return true;
            }
            for (Reminder r : due) {
                nm.notify(reminderNotificationId(r.id), buildReminder(context, r, member(dao, r), now)
                        .setGroup(GROUP)
                        .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
                        .build());
            }
            nm.notify(SUMMARY_ID, buildSummary(context, due, late).build());
            return true;
        } catch (SecurityException e) {
            return false; // permission removed in the meantime
        }
    }

    private static FamilyMember member(FamilyDao dao, Reminder r) {
        return r.memberId == null ? null : dao.memberNow(r.memberId);
    }

    /** "3 reminders" (or "Reminders from earlier"), listing the titles when the phone is unlocked. */
    static NotificationCompat.Builder buildSummary(@NonNull Context context, @NonNull List<Reminder> due, boolean late) {
        int n = due.size();
        String channel = reminderChannel(context);
        boolean details = ReminderSettings.lockScreenDetails(context);
        String title = late ? context.getString(R.string.notify_group_late)
                : context.getResources().getQuantityString(R.plurals.notify_group_title, n, n);
        String text = late ? context.getString(R.string.notify_overdue) : context.getString(R.string.notify_group_text);
        NotificationCompat.InboxStyle style = new NotificationCompat.InboxStyle().setBigContentTitle(title);
        for (Reminder r : due) {
            style.addLine(r.title); // notes are never included
        }
        NotificationCompat.Builder publicVersion = new NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_event)
                .setContentTitle(context.getString(R.string.app_name))
                .setContentText(context.getResources().getQuantityString(R.plurals.notify_group_public, n, n));
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_event)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(style)
                .setNumber(n)
                .setGroup(GROUP)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setPriority(ReminderSettings.reminderSound(context) ? NotificationCompat.PRIORITY_DEFAULT : NotificationCompat.PRIORITY_LOW)
                .setSilent(!ReminderSettings.reminderSound(context))
                .setContentIntent(openDueList(context))
                .setAutoCancel(true)
                .setVisibility(details ? NotificationCompat.VISIBILITY_PUBLIC : NotificationCompat.VISIBILITY_PRIVATE);
        if (!details) {
            b.setPublicVersion(publicVersion.build());
        }
        return b;
    }

    /**
     * Opens "Due now" with this one reminder's Reschedule editor. Each reminder gets its own link
     * (request code and action), so several reminders' buttons never open the wrong one.
     */
    static PendingIntent openReschedule(Context context, long reminderId) {
        Intent open = new Intent(context, com.shajitha.familyapp.RemindersActivity.class)
                .setAction("com.shajitha.familyapp.action.RESCHEDULE." + reminderId)
                .putExtra(com.shajitha.familyapp.RemindersActivity.EXTRA_DUE, true)
                .putExtra(com.shajitha.familyapp.RemindersActivity.EXTRA_RESCHEDULE_ID, reminderId)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(context, 100 + (int) (reminderId % 1_000_000), open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Opens FamilyApp's list of everything that's due. */
    static PendingIntent openDueList(Context context) {
        Intent open = new Intent(context, com.shajitha.familyapp.RemindersActivity.class)
                .putExtra(com.shajitha.familyapp.RemindersActivity.EXTRA_DUE, true)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return PendingIntent.getActivity(context, 2, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Shows a reminder if alerts are turned on and allowed. Returns whether it was shown. */
    public static boolean showReminder(@NonNull Context context, @NonNull Reminder r) {
        if (!ReminderSettings.alertsEnabled(context) || !allowed(context) || !ReminderSettings.areaAlerts(context, r)) {
            return false;
        }
        ensureChannels(context);
        FamilyMember member = r.memberId == null ? null : AppDatabase.get(context).dao().memberNow(r.memberId);
        try {
            NotificationManagerCompat.from(context).notify(reminderNotificationId(r.id),
                    buildReminder(context, r, member, ReminderScheduler.clock.now()).build());
            return true;
        } catch (SecurityException e) {
            return false; // permission was removed in the meantime
        }
    }

    public static void cancelReminder(@NonNull Context context, long reminderId) {
        NotificationManagerCompat.from(context).cancel(reminderNotificationId(reminderId));
        // When the last reminder of a group is dealt with, its summary goes too.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            android.app.NotificationManager nm = context.getSystemService(android.app.NotificationManager.class);
            if (nm == null) {
                return;
            }
            boolean summary = false, children = false;
            for (android.service.notification.StatusBarNotification sbn : nm.getActiveNotifications()) {
                if (GROUP.equals(sbn.getNotification().getGroup())) {
                    if (sbn.getId() == SUMMARY_ID) {
                        summary = true;
                    } else {
                        children = true;
                    }
                }
            }
            if (summary && !children) {
                nm.cancel(SUMMARY_ID);
            }
        }
    }

    /** "Time's up" when the Timer finishes while FamilyApp is closed. */
    public static boolean showTimerFinished(@NonNull Context context, @NonNull String routine) {
        if (!ReminderSettings.timerAlerts(context) || !allowed(context)) {
            return false;
        }
        ensureChannels(context);
        Intent open = new Intent(context, com.shajitha.familyapp.FamAppTimer.class)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openTimer = PendingIntent.getActivity(context, 1, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, timerChannel(context))
                .setSmallIcon(R.drawable.ic_timer)
                .setContentTitle(context.getString(R.string.timer_time_up))
                .setContentText(routine)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(openTimer)
                .setAutoCancel(true);
        try {
            NotificationManagerCompat.from(context).notify(TIMER_NOTIFICATION_ID, b.build());
            return true;
        } catch (SecurityException e) {
            return false;
        }
    }

    /** "3:05 PM" or "15:05", following the phone's setting. */
    static String formatTime(Context context, String hhmm) {
        int[] t = Recurrence.parseTime(hhmm);
        Calendar c = Calendar.getInstance();
        c.set(Calendar.HOUR_OF_DAY, t[0]);
        c.set(Calendar.MINUTE, t[1]);
        return android.text.format.DateFormat.getTimeFormat(context).format(c.getTime());
    }

    /** "Today", "Tomorrow", "Coming up in 7 days", or (gently) "Whenever you're ready" once the date has passed. */
    public static String dueText(Context context, String dueDate, long now) {
        Recurrence.Day due = Recurrence.Day.parse(dueDate);
        if (due == null) {
            return "";
        }
        Calendar c = Calendar.getInstance(TimeZone.getDefault());
        c.setTimeInMillis(now);
        Recurrence.Day today = new Recurrence.Day(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH));
        int days = 0;
        Recurrence.Day d = today;
        int step = due.compareTo(today) >= 0 ? 1 : -1;
        while (!d.equals(due) && Math.abs(days) < 4000) {
            d = d.plusDays(step);
            days += step;
        }
        if (days < 0) {
            return context.getString(R.string.notify_overdue);
        } else if (days == 0) {
            return context.getString(R.string.notify_due_today);
        } else if (days == 1) {
            return context.getString(R.string.notify_due_tomorrow);
        }
        return context.getResources().getQuantityString(R.plurals.notify_due_in, days, days);
    }
}
