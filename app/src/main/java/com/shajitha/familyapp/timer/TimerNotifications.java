package com.shajitha.familyapp.timer;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.shajitha.familyapp.FamAppTimer;
import com.shajitha.familyapp.R;
import com.shajitha.familyapp.reminders.Notifications;
import com.shajitha.familyapp.reminders.ReminderSettings;

import java.util.List;

/**
 * "Time's up" notifications. One finished timer: its own notification. Several at the same moment:
 * one notification each, gathered under one summary that makes the only sound. Their own group and
 * numbers, so they never replace or clear reminder notifications. Tapping opens the Timer screen.
 * The lock screen shows the timer's name only if the family allows details there.
 */
public final class TimerNotifications {

    static final String GROUP = "familyapp_timers";
    /** Reminders use 9999 for their summary and 10000 and up for reminders; the older Timer uses 1. */
    static final int SUMMARY_ID = 9_998;
    private static final int ID_BASE = 2_000_000;

    /** Opens the Timer screen on this timer. */
    public static final String EXTRA_TIMER_ID = "com.shajitha.familyapp.extra.TIMER_ID";

    private TimerNotifications() {
    }

    static int notificationId(long timerId) {
        return ID_BASE + (int) (timerId % 1_000_000);
    }

    /** Shows the timers that just finished, if alerts are on and allowed. Returns whether anything was shown. */
    static boolean showFinished(@NonNull Context context, @NonNull List<TimerStore.Timer> done) {
        if (done.isEmpty() || !ReminderSettings.timerAlerts(context) || !Notifications.allowed(context)) {
            return false; // the timers are still saved as finished on the Timer screen
        }
        Notifications.ensureChannels(context);
        NotificationManagerCompat nm = NotificationManagerCompat.from(context);
        try {
            if (done.size() == 1) {
                TimerStore.Timer t = done.get(0);
                nm.notify(notificationId(t.id), build(context, t).build());
                return true;
            }
            for (TimerStore.Timer t : done) {
                nm.notify(notificationId(t.id), build(context, t).setGroup(GROUP)
                        .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY).build());
            }
            nm.notify(SUMMARY_ID, buildSummary(context, done).build());
            return true;
        } catch (SecurityException e) {
            return false; // permission removed in the meantime
        }
    }

    @NonNull
    static NotificationCompat.Builder build(@NonNull Context context, @NonNull TimerStore.Timer t) {
        String channel = Notifications.timerChannel(context);
        boolean details = ReminderSettings.lockScreenDetails(context);
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_timer)
                .setContentTitle(context.getString(R.string.timer_notify_finished_title, t.name))
                .setContentText(context.getString(R.string.timer_notify_finished_text))
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open(context, t.id))
                .setAutoCancel(true)
                .setVisibility(details ? NotificationCompat.VISIBILITY_PUBLIC : NotificationCompat.VISIBILITY_PRIVATE);
        if (!details) {
            b.setPublicVersion(new NotificationCompat.Builder(context, channel)
                    .setSmallIcon(R.drawable.ic_timer)
                    .setContentTitle(context.getString(R.string.app_name))
                    .setContentText(context.getResources().getQuantityString(R.plurals.timer_notify_public, 1, 1))
                    .build());
        }
        return b;
    }

    @NonNull
    static NotificationCompat.Builder buildSummary(@NonNull Context context, @NonNull List<TimerStore.Timer> done) {
        int n = done.size();
        String channel = Notifications.timerChannel(context);
        boolean details = ReminderSettings.lockScreenDetails(context);
        String title = context.getResources().getQuantityString(R.plurals.timer_notify_group_title, n, n);
        NotificationCompat.InboxStyle style = new NotificationCompat.InboxStyle().setBigContentTitle(title);
        for (TimerStore.Timer t : done) {
            style.addLine(t.name);
        }
        NotificationCompat.Builder b = new NotificationCompat.Builder(context, channel)
                .setSmallIcon(R.drawable.ic_timer)
                .setContentTitle(title)
                .setContentText(context.getString(R.string.timer_notify_finished_text))
                .setStyle(style)
                .setNumber(n)
                .setGroup(GROUP)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_SUMMARY)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open(context, -1))
                .setAutoCancel(true)
                .setVisibility(details ? NotificationCompat.VISIBILITY_PUBLIC : NotificationCompat.VISIBILITY_PRIVATE);
        if (!details) {
            b.setPublicVersion(new NotificationCompat.Builder(context, channel)
                    .setSmallIcon(R.drawable.ic_timer)
                    .setContentTitle(context.getString(R.string.app_name))
                    .setContentText(context.getResources().getQuantityString(R.plurals.timer_notify_public, n, n))
                    .build());
        }
        return b;
    }

    /** Opens the Timer screen (on this timer, or -1 for the list). Each timer has its own link. */
    static PendingIntent open(Context context, long timerId) {
        Intent open = new Intent(context, FamAppTimer.class)
                .setAction("com.shajitha.familyapp.action.OPEN_TIMER." + timerId)
                .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        if (timerId >= 0) {
            open.putExtra(EXTRA_TIMER_ID, timerId);
        }
        int code = timerId < 0 ? 3_999_999 : 3_000_000 + (int) (timerId % 999_999);
        return PendingIntent.getActivity(context, code, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Removes this timer's notification (and the timers' summary once none is left). Reminders are untouched. */
    static void cancel(@NonNull Context context, long timerId) {
        android.app.NotificationManager nm = (android.app.NotificationManager)
                context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        nm.cancel(notificationId(timerId));
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            for (android.service.notification.StatusBarNotification sbn : nm.getActiveNotifications()) {
                if (GROUP.equals(sbn.getNotification().getGroup()) && sbn.getId() != SUMMARY_ID) {
                    return; // other finished timers are still shown
                }
            }
        }
        nm.cancel(SUMMARY_ID);
    }
}
