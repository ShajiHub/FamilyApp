package com.shajitha.familyapp.timer;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.List;

/**
 * What the Timer screen does to a timer: changes it in {@link TimerStore}, then keeps the one timer
 * alarm and the "Time's up" notifications in step. Never turns alerts on by itself.
 */
public final class Timers {

    private Timers() {
    }

    @NonNull
    public static TimerStore.Timer start(@NonNull Context context, String name, int seconds, @Nullable Long memberId) {
        TimerStore.Timer t = TimerStore.start(context, name, seconds, memberId);
        TimerAlarms.update(context);
        return t;
    }

    @Nullable
    public static TimerStore.Timer startRoutine(@NonNull Context context, long routineId) {
        TimerStore.Timer t = TimerStore.startRoutine(context, routineId);
        TimerAlarms.update(context);
        return t;
    }

    public static boolean pause(@NonNull Context context, long id) {
        boolean changed = TimerStore.pause(context, id);
        TimerAlarms.update(context);
        return changed;
    }

    public static boolean resume(@NonNull Context context, long id) {
        boolean changed = TimerStore.resume(context, id);
        TimerAlarms.update(context);
        return changed;
    }

    /**
     * Edit timer: changes this one timer (see {@link TimerStore#editTimer}) and sets the one timer alarm
     * again for whichever timer now finishes first. Reminder alarms are not touched.
     */
    @NonNull
    public static TimerStore.EditResult edit(@NonNull Context context, long id, String name, int seconds,
                                             @Nullable Long memberId) {
        TimerStore.EditResult result = TimerStore.editTimer(context, id, name, seconds, memberId);
        if (result == TimerStore.EditResult.CHANGED) {
            TimerAlarms.update(context);
        }
        return result;
    }

    /** Back to its full length, not running; its "Time's up" notification goes. */
    public static boolean reset(@NonNull Context context, long id) {
        boolean changed = TimerStore.reset(context, id);
        TimerNotifications.cancel(context, id);
        TimerAlarms.update(context);
        return changed;
    }

    /** Stop (a running or paused timer) or Dismiss (a Finished card): removes it and its notification. */
    public static boolean remove(@NonNull Context context, long id) {
        boolean changed = TimerStore.remove(context, id);
        TimerNotifications.cancel(context, id);
        TimerAlarms.update(context);
        return changed;
    }

    /** Dismisses every Finished card and their notifications. */
    public static int dismissFinished(@NonNull Context context) {
        List<TimerStore.Timer> before = TimerStore.timers(context);
        int removed = TimerStore.dismissFinished(context);
        for (TimerStore.Timer t : before) {
            if (t.state == TimerStore.State.FINISHED) {
                TimerNotifications.cancel(context, t.id);
            }
        }
        return removed;
    }

    /** The finished timers, to show clearly as Finished cards. */
    @NonNull
    public static List<TimerStore.Timer> finished(@NonNull Context context) {
        List<TimerStore.Timer> f = new java.util.ArrayList<>();
        for (TimerStore.Timer t : TimerStore.timers(context)) {
            if (t.state == TimerStore.State.FINISHED) {
                f.add(t);
            }
        }
        return f;
    }
}
