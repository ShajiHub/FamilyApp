package com.shajitha.familyapp.reminders;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

import androidx.annotation.NonNull;

/**
 * Exact-timing checks, and the hand-over from the older single Timer. Timers now use
 * {@link com.shajitha.familyapp.timer.TimerAlarms}; this only takes over an alarm the previous
 * version of FamilyApp may have left set, so a timer that was running during the update still
 * finishes, and nothing rings twice.
 */
public final class TimerAlarm {

    private TimerAlarm() {
    }

    /** Whether exact timing is allowed (always true before Android 12). */
    public static boolean canBeExact(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return true;
        }
        AlarmManager am = context.getSystemService(AlarmManager.class);
        return am != null && am.canScheduleExactAlarms();
    }

    /** The older Timer's alarm (request code 0), only so it can be cancelled. */
    static PendingIntent legacyPendingIntent(Context context) {
        Intent intent = new Intent(context, Receiver.class).setAction(Receiver.ACTION_TIMER_DONE);
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    /** Cancels the older Timer's alarm, if one is still set. */
    public static void cancelLegacy(@NonNull Context context) {
        AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        if (am != null) {
            am.cancel(legacyPendingIntent(context));
        }
    }

    /** The older Timer's alarm going off after the update: handled by the new timers instead. */
    public static class Receiver extends BroadcastReceiver {
        static final String ACTION_TIMER_DONE = "com.shajitha.familyapp.action.TIMER_DONE";

        @Override
        public void onReceive(Context context, Intent intent) {
            if (ACTION_TIMER_DONE.equals(intent.getAction())) {
                com.shajitha.familyapp.timer.TimerAlarms.takeOverOlderTimer(context);
                com.shajitha.familyapp.timer.TimerAlarms.deliverDue(context);
            }
        }
    }
}
