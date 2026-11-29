package com.shajitha.familyapp.reminders;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.work.Worker;
import androidx.work.WorkerParameters;


/** Version 2.0's per-reminder alert job (no longer scheduled). */
public class ReminderWorker extends Worker {

    public ReminderWorker(@NonNull Context context, @NonNull WorkerParameters params) {
        super(context, params);
    }

    /**
     * Only runs if a job from version 2.0 was still waiting: it hands over to the one alarm
     * (ReminderAlarms), which shows anything due. Kept until the new alarms are tested on devices.
     */
    @NonNull
    @Override
    public Result doWork() {
        try {
            ReminderAlarms.deliverDue(getApplicationContext());
        } catch (RuntimeException e) {
            return Result.retry(); // database unavailable for now
        }
        return Result.success();
    }
}
