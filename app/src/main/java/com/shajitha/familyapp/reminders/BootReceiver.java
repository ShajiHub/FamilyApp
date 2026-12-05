package com.shajitha.familyapp.reminders;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * After the phone restarts (or FamilyApp is updated): sets the Timer alarms again if a timer is still
 * running, and shows once any timer that finished while the phone was off. Reminder alerts are restored by {@link ReminderAlarms.Receiver}.
 * Not exported: Android's own "phone finished starting" message still reaches it.
 */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        String action = intent.getAction();
        if ("android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED".equals(action)) {
            // "Alarms & reminders" was allowed: set the timers' alarm again, now on time.
            com.shajitha.familyapp.timer.TimerAlarms.update(context);
            return;
        }
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action) && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)) {
            return;
        }
        // Several timers: their one alarm (nothing happens if they have never been used).
        com.shajitha.familyapp.timer.TimerAlarms.afterRestart(context);
        TimerAlarm.TimerState state = TimerAlarm.TimerState.read(context);
        if (state.running) {
            // If it already ended while the phone was off, the alarm fires straight away.
            TimerAlarm.schedule(context, state.endMillis);
        }
    }
}
