package com.shajitha.familyapp.timer;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.shajitha.familyapp.R;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Timers and My Routines, saved on the phone with the Timer's other settings (a small versioned JSON
 * value; no database, no network).
 *
 * <p>Several timers can run at once, each with its own name, length and optional family member. A
 * running timer keeps time while FamilyApp is closed: its end is saved both as phone uptime (not
 * affected by the clock being changed) and as wall-clock time (used after a restart).
 *
 * <p>The first time it is used, the older Timer settings are copied in once: Get Ready, Screen Time
 * and Clean Up (with the family's own lengths) become ordinary routines, followed by My Routines, and
 * a timer that was running, paused or had just finished carries on. The old settings are left as they
 * were, and the copy never runs again, so nothing is added twice after an update or a restart.
 *
 * <p>Damaged data (it should not happen: Android writes the settings file in one piece): every save
 * also keeps the previous version. If the saved value can't be read, it is put aside unchanged for
 * diagnosis, and the previous version is used (at most the very last change is lost). If that can't
 * be read either, the lists start empty; the older settings are <em>not</em> copied again, so routines
 * the family deleted never come back. Data saved by a newer FamilyApp is never overwritten.
 *
 * <p>Every change reads, changes and saves in one step (the Timer screen and the alarm can both
 * change timers). Nothing here schedules alarms or shows notifications.
 */
public final class TimerStore {

    public static final String PREFS = "timer";
    /** The current format. */
    static final String KEY_DATA = "timers_v2";
    /** The version before the last save, used if the current one can't be read. */
    static final String KEY_PREVIOUS = "timers_v2_previous";
    /** Set once the older settings have been copied in; the copy never runs again. */
    static final String KEY_COPIED = "timers_v2_copied";
    /** Values that couldn't be read are kept unchanged under these keys (1 to 3), never overwritten. */
    static final String KEY_UNREADABLE = "timers_v2_unreadable_";
    static final int MAX_UNREADABLE_KEPT = 3;
    /** What happened at the last recovery ("previous" or "empty") and when, for the Timer screen to explain. */
    static final String KEY_RECOVERED = "timers_v2_recovered";
    static final int VERSION = 2;

    public static final int MAX_TIMERS = 10;
    public static final int MAX_ROUTINES = 50;
    public static final int MAX_NAME = 40;
    public static final int MIN_SECONDS = 1;
    /** 23:59:59 */
    public static final int MAX_SECONDS = 24 * 60 * 60 - 1;

    // The older Timer settings (left in place; only read once).
    static final String LEGACY_ROUTINES = "my_routines";
    static final String LEGACY_PRESET = "state_preset";
    static final String LEGACY_PRESET_NAME = "state_preset_name";
    static final String LEGACY_TOTAL = "state_total";
    static final String LEGACY_REMAINING = "state_remaining";
    static final String LEGACY_RUNNING = "state_running";
    static final String LEGACY_END = "state_end";
    static final String LEGACY_TIME_UP = "state_time_up";
    static final String LEGACY_ROUTINE_PREFIX = "routine:";
    static final String[] BUILT_INS = {"get_ready", "screen_time", "clean_up"};
    private static final int[] BUILT_IN_MINUTES = {15, 60, 30};
    private static final int[] BUILT_IN_NAMES = {R.string.timer_name_get_ready,
            R.string.timer_name_screen_time, R.string.timer_name_clean_up};

    private static final Object LOCK = new Object();

    private TimerStore() {
    }

    // ---------- Time ----------

    /** Where the time comes from. Tests replace it. */
    public interface Clock {
        /** Wall-clock time (can be changed by the user or the network). */
        long wallMillis();

        /** Time since the phone started, including deep sleep. */
        long elapsedMillis();

        /** How many times the phone has started, or -1 if Android doesn't say (before Android 7). */
        int bootCount(Context context);
    }

    static final Clock SYSTEM_CLOCK = new Clock() {
        @Override
        public long wallMillis() {
            return System.currentTimeMillis();
        }

        @Override
        public long elapsedMillis() {
            return SystemClock.elapsedRealtime();
        }

        @Override
        public int bootCount(Context context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                return -1;
            }
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
        }
    };

    @VisibleForTesting
    public static Clock clock = SYSTEM_CLOCK;

    /** Phone uptime now, for the timer alarm. */
    static long elapsedNow() {
        return clock.elapsedMillis();
    }

    // ---------- What is saved ----------

    /** A saved routine: a name, a length and optionally who it is for. */
    public static final class Routine {
        public final long id;
        public final String name;
        public final int seconds;
        @Nullable
        public final Long memberId;
        /** "get_ready", "screen_time" or "clean_up" for the routines that used to be built in; else null. */
        @Nullable
        public final String origin;

        Routine(long id, String name, int seconds, @Nullable Long memberId, @Nullable String origin) {
            this.id = id;
            this.name = name;
            this.seconds = seconds;
            this.memberId = memberId;
            this.origin = origin;
        }

        JSONObject toJson() throws JSONException {
            return new JSONObject().put("id", id).put("name", name).put("seconds", seconds)
                    .put("memberId", memberId == null ? JSONObject.NULL : memberId)
                    .put("origin", origin == null ? JSONObject.NULL : origin);
        }

        @Nullable
        static Routine fromJson(JSONObject o) {
            String name = clean(o.optString("name", ""));
            int seconds = o.optInt("seconds", 0);
            if (name.isEmpty() || !validSeconds(seconds) || !o.has("id")) {
                return null;
            }
            return new Routine(o.optLong("id"), name, seconds, optLong(o, "memberId"), optString(o, "origin"));
        }
    }

    public enum State { RUNNING, PAUSED, FINISHED }

    /** One timer on the Timer screen. */
    public static final class Timer {
        public final long id;
        @Nullable
        public final Long routineId;
        public final String name;
        @Nullable
        public final Long memberId;
        public final long totalMillis;
        public final State state;
        /** Time left while paused. */
        final long pausedMillis;
        /** When a running timer ends: phone uptime, the start count it belongs to, and wall-clock time. */
        final long endElapsed;
        final int endBoot;
        final long endWall;
        /** Wall-clock time it finished (finished timers only). */
        public final long finishedAt;
        /**
         * Paused by the family (Pause, or edited while paused), so it shows as "Paused · Resume" even at
         * its full length. A timer that was Reset is not held: it shows "Ready · Start". Saved only when true.
         */
        final boolean held;

        Timer(long id, @Nullable Long routineId, String name, @Nullable Long memberId, long totalMillis,
              State state, long pausedMillis, long endElapsed, int endBoot, long endWall, long finishedAt) {
            this(id, routineId, name, memberId, totalMillis, state, pausedMillis, endElapsed, endBoot, endWall,
                    finishedAt, false);
        }

        Timer(long id, @Nullable Long routineId, String name, @Nullable Long memberId, long totalMillis,
              State state, long pausedMillis, long endElapsed, int endBoot, long endWall, long finishedAt,
              boolean held) {
            this.id = id;
            this.routineId = routineId;
            this.name = name;
            this.memberId = memberId;
            this.totalMillis = totalMillis;
            this.state = state;
            this.pausedMillis = pausedMillis;
            this.endElapsed = endElapsed;
            this.endBoot = endBoot;
            this.endWall = endWall;
            this.finishedAt = finishedAt;
            this.held = held && state == State.PAUSED;
        }

        Timer with(State state, long pausedMillis, long endElapsed, int endBoot, long endWall, long finishedAt) {
            return new Timer(id, routineId, name, memberId, totalMillis, state, pausedMillis, endElapsed,
                    endBoot, endWall, finishedAt);
        }

        Timer withMember(@Nullable Long member) {
            return new Timer(id, routineId, name, member, totalMillis, state, pausedMillis, endElapsed,
                    endBoot, endWall, finishedAt, held);
        }

        /** Paused by the family: shown as "Paused · Resume". */
        Timer heldPaused() {
            return new Timer(id, routineId, name, memberId, totalMillis, state, pausedMillis, endElapsed,
                    endBoot, endWall, finishedAt, true);
        }

        /** The same timer with a new name, length and member; times and state are set by the caller. */
        Timer edited(String newName, @Nullable Long member, long total) {
            return new Timer(id, routineId, newName, member, total, state, pausedMillis, endElapsed,
                    endBoot, endWall, finishedAt, held);
        }

        /** Time left now (0 once it has finished). */
        public long remainingMillis(Context context) {
            switch (state) {
                case PAUSED:
                    return pausedMillis;
                case FINISHED:
                    return 0;
                default:
                    int boot = clock.bootCount(context);
                    long left = endBoot >= 0 && endBoot == boot
                            ? endElapsed - clock.elapsedMillis() // same start: not affected by clock changes
                            : endWall - clock.wallMillis();      // after a restart
                    return Math.max(0, left);
            }
        }

        /** Paused (part-way, or held by the family), as opposed to Ready after a Reset. */
        public boolean isPartlyDone() {
            return state == State.PAUSED && (held || pausedMillis < totalMillis);
        }

        /** Whether Reset would change anything (paused at its full length: nothing to reset). */
        public boolean canReset() {
            return state != State.PAUSED || pausedMillis < totalMillis;
        }

        JSONObject toJson() throws JSONException {
            JSONObject o = new JSONObject().put("id", id)
                    .put("routineId", routineId == null ? JSONObject.NULL : routineId)
                    .put("name", name)
                    .put("memberId", memberId == null ? JSONObject.NULL : memberId)
                    .put("total", totalMillis).put("state", state.name()).put("paused", pausedMillis)
                    .put("endElapsed", endElapsed).put("endBoot", endBoot).put("endWall", endWall)
                    .put("finishedAt", finishedAt);
            return held ? o.put("held", true) : o; // only when true: older timers simply have no "held"
        }

        @Nullable
        static Timer fromJson(JSONObject o) {
            State state;
            try {
                state = State.valueOf(o.optString("state", ""));
            } catch (IllegalArgumentException e) {
                return null;
            }
            String name = clean(o.optString("name", ""));
            long total = o.optLong("total", 0);
            if (name.isEmpty() || !o.has("id") || total < 0 || total > MAX_SECONDS * 1000L) {
                return null;
            }
            return new Timer(o.optLong("id"), optLong(o, "routineId"), name, optLong(o, "memberId"), total, state,
                    Math.max(0, Math.min(total, o.optLong("paused", 0))), o.optLong("endElapsed", 0),
                    o.optInt("endBoot", -1), o.optLong("endWall", 0), o.optLong("finishedAt", 0),
                    o.optBoolean("held", false));
        }
    }

    /** Why a change wasn't made. The message is friendly and can be shown as it is. */
    public static final class TimerException extends RuntimeException {
        public enum Reason { NAME_REQUIRED, DURATION, TOO_MANY_TIMERS, TOO_MANY_ROUTINES, NEWER_DATA }

        public final Reason reason;

        TimerException(Reason reason, String message) {
            super(message);
            this.reason = reason;
        }
    }

    /** Everything saved, as read in one go. */
    static final class Data {
        long nextId = 1;
        /** Saved by a newer FamilyApp: shown, but never overwritten. */
        boolean newer;
        final List<Routine> routines = new ArrayList<>();
        final List<Timer> timers = new ArrayList<>();

        long newId() {
            return nextId++;
        }

        String toJson() {
            try {
                JSONArray r = new JSONArray();
                for (Routine routine : routines) {
                    r.put(routine.toJson());
                }
                JSONArray t = new JSONArray();
                for (Timer timer : timers) {
                    t.put(timer.toJson());
                }
                return new JSONObject().put("version", VERSION).put("nextId", nextId)
                        .put("routines", r).put("timers", t).toString();
            } catch (JSONException e) {
                throw new IllegalStateException(e);
            }
        }

        static Data fromJson(String json) throws JSONException {
            JSONObject o = new JSONObject(json);
            int version = o.optInt("version", 0);
            if (version < VERSION) {
                throw new JSONException("unknown version " + version);
            }
            Data d = new Data();
            d.newer = version > VERSION;
            long maxId = 0;
            JSONArray r = o.optJSONArray("routines");
            for (int i = 0; r != null && i < r.length() && d.routines.size() < MAX_ROUTINES; i++) {
                Routine routine = Routine.fromJson(r.getJSONObject(i));
                if (routine != null && find(d.routines, routine.id) < 0) {
                    d.routines.add(routine);
                    maxId = Math.max(maxId, routine.id);
                }
            }
            JSONArray t = o.optJSONArray("timers");
            for (int i = 0; t != null && i < t.length() && d.timers.size() < MAX_TIMERS; i++) {
                Timer timer = Timer.fromJson(t.getJSONObject(i));
                if (timer != null && findTimer(d.timers, timer.id) < 0) {
                    d.timers.add(timer);
                    maxId = Math.max(maxId, timer.id);
                }
            }
            d.nextId = Math.max(o.optLong("nextId", 1), maxId + 1);
            return d;
        }
    }

    // ---------- Reading ----------

    /** The saved routines, in the family's order. */
    @NonNull
    public static List<Routine> routines(@NonNull Context context) {
        synchronized (LOCK) {
            return Collections.unmodifiableList(new ArrayList<>(load(context).routines));
        }
    }

    /** The timers on the Timer screen (running, paused and finished), oldest first. */
    @NonNull
    public static List<Timer> timers(@NonNull Context context) {
        synchronized (LOCK) {
            return Collections.unmodifiableList(new ArrayList<>(load(context).timers));
        }
    }

    @Nullable
    public static Timer timer(@NonNull Context context, long id) {
        for (Timer t : timers(context)) {
            if (t.id == id) {
                return t;
            }
        }
        return null;
    }

    /** How long until the next running timer ends, or -1 when none is running. */
    public static long millisUntilNextEnd(@NonNull Context context) {
        if (!inUse(context)) {
            return -1; // nothing saved yet (and reading here never copies the older settings in)
        }
        long next = -1;
        for (Timer t : timers(context)) {
            if (t.state == State.RUNNING) {
                long left = t.remainingMillis(context);
                next = next < 0 ? left : Math.min(next, left);
            }
        }
        return next;
    }

    // ---------- My Routines ----------

    @NonNull
    public static Routine addRoutine(@NonNull Context context, String name, int seconds, @Nullable Long memberId) {
        synchronized (LOCK) {
            Data d = load(context);
            if (d.routines.size() >= MAX_ROUTINES) {
                throw new TimerException(TimerException.Reason.TOO_MANY_ROUTINES,
                        context.getResources().getQuantityString(R.plurals.timer_limit_routines, MAX_ROUTINES, MAX_ROUTINES));
            }
            Routine r = new Routine(d.newId(), checkName(context, name), checkSeconds(context, seconds), memberId, null);
            d.routines.add(r);
            save(context, d);
            return r;
        }
    }

    /** Changes a routine. Timers already started from it keep their own name and length. */
    public static boolean updateRoutine(@NonNull Context context, long id, String name, int seconds,
                                        @Nullable Long memberId) {
        synchronized (LOCK) {
            Data d = load(context);
            int i = find(d.routines, id);
            if (i < 0) {
                return false;
            }
            Routine old = d.routines.get(i);
            d.routines.set(i, new Routine(id, checkName(context, name), checkSeconds(context, seconds), memberId, old.origin));
            save(context, d);
            return true;
        }
    }

    /** Deletes a routine. Timers already started from it carry on. */
    public static boolean deleteRoutine(@NonNull Context context, long id) {
        synchronized (LOCK) {
            Data d = load(context);
            int i = find(d.routines, id);
            if (i < 0) {
                return false;
            }
            d.routines.remove(i);
            save(context, d);
            return true;
        }
    }

    /** Moves a routine up (-1) or down (+1). */
    public static boolean moveRoutine(@NonNull Context context, long id, int by) {
        synchronized (LOCK) {
            Data d = load(context);
            int i = find(d.routines, id);
            int to = i + by;
            if (i < 0 || to < 0 || to >= d.routines.size()) {
                return false;
            }
            Collections.swap(d.routines, i, to);
            save(context, d);
            return true;
        }
    }

    // ---------- Timers ----------

    /** Starts a new timer with its own name and length. */
    @NonNull
    public static Timer start(@NonNull Context context, String name, int seconds, @Nullable Long memberId) {
        return start(context, null, name, seconds, memberId);
    }

    /** Starts a new timer from a saved routine; null if the routine no longer exists. */
    @Nullable
    public static Timer startRoutine(@NonNull Context context, long routineId) {
        Routine r = null;
        for (Routine each : routines(context)) {
            if (each.id == routineId) {
                r = each;
            }
        }
        return r == null ? null : start(context, r.id, r.name, r.seconds, r.memberId);
    }

    private static Timer start(Context context, @Nullable Long routineId, String name, int seconds, @Nullable Long memberId) {
        synchronized (LOCK) {
            Data d = load(context);
            if (d.timers.size() >= MAX_TIMERS) {
                throw new TimerException(TimerException.Reason.TOO_MANY_TIMERS,
                        context.getResources().getQuantityString(R.plurals.timer_limit_timers, MAX_TIMERS, MAX_TIMERS));
            }
            long total = checkSeconds(context, seconds) * 1000L;
            Timer t = running(context, new Timer(d.newId(), routineId, checkName(context, name), memberId, total,
                    State.PAUSED, total, 0, -1, 0, 0), total);
            d.timers.add(t);
            save(context, d);
            return t;
        }
    }

    private static Timer running(Context context, Timer t, long left) {
        return t.with(State.RUNNING, 0, clock.elapsedMillis() + left, clock.bootCount(context),
                clock.wallMillis() + left, 0);
    }

    /** Pauses a running timer, keeping the time left. */
    public static boolean pause(@NonNull Context context, long id) {
        return change(context, id, t -> t.state != State.RUNNING ? null
                : t.with(State.PAUSED, t.remainingMillis(context), 0, -1, 0, 0).heldPaused());
    }

    /** Starts a paused timer again (or one that was reset). */
    public static boolean resume(@NonNull Context context, long id) {
        return change(context, id, t -> t.state != State.PAUSED || t.pausedMillis <= 0 ? null
                : running(context, t, t.pausedMillis));
    }

    /** Back to its full length, not running (a finished timer can be used again). */
    public static boolean reset(@NonNull Context context, long id) {
        return change(context, id, t -> t.totalMillis <= 0 ? null
                : t.with(State.PAUSED, t.totalMillis, 0, -1, 0, 0));
    }

    /** Removes a timer from the screen without a Finished card (Stop, or Dismiss on a Finished card). */
    public static boolean remove(@NonNull Context context, long id) {
        synchronized (LOCK) {
            Data d = load(context);
            int i = findTimer(d.timers, id);
            if (i < 0) {
                return false;
            }
            d.timers.remove(i);
            save(context, d);
            return true;
        }
    }

    /** What happened to an Edit timer. */
    public enum EditResult {
        /** Changed (or nothing needed changing). */
        CHANGED,
        /** Its time was already up: left as it is (it is, or is about to be, a Finished card). */
        FINISHED,
        /** Stopped or dismissed meanwhile: nothing to change. */
        GONE
    }

    /**
     * Edit timer: a new name, length and who it's for, for this one timer only (My Routines and the
     * other timers are not touched).
     * <ul>
     *   <li>Same length: only the name and member change; a running timer keeps its deadline.</li>
     *   <li>New length, running: starts again from the new full length.</li>
     *   <li>New length, paused: stays paused, now at the new full length (still shown as Paused if it was).</li>
     *   <li>Already finished (or its time is up but not yet marked): not changed, never restarted.</li>
     * </ul>
     */
    @NonNull
    public static EditResult editTimer(@NonNull Context context, long id, String name, int seconds,
                                       @Nullable Long memberId) {
        String cleanName = checkName(context, name);
        long total = checkSeconds(context, seconds) * 1000L;
        synchronized (LOCK) {
            Data d = load(context);
            int i = findTimer(d.timers, id);
            if (i < 0) {
                return EditResult.GONE;
            }
            Timer t = d.timers.get(i);
            if (t.state == State.FINISHED || (t.state == State.RUNNING && t.remainingMillis(context) <= 0)) {
                return EditResult.FINISHED;
            }
            boolean newLength = total != t.totalMillis;
            Timer changed = t.edited(cleanName, memberId, newLength ? total : t.totalMillis);
            if (newLength) {
                if (t.state == State.RUNNING) {
                    changed = running(context, changed, total);
                } else {
                    boolean wasPaused = t.isPartlyDone();
                    changed = changed.with(State.PAUSED, total, 0, -1, 0, 0);
                    if (wasPaused) {
                        changed = changed.heldPaused();
                    }
                }
            }
            d.timers.set(i, changed);
            save(context, d);
            return EditResult.CHANGED;
        }
    }

    /**
     * Marks running timers whose time is up as finished, and returns just those (each only once).
     * Finished timers stay until they are dismissed.
     */
    @NonNull
    public static List<Timer> finishDue(@NonNull Context context) {
        synchronized (LOCK) {
            Data d = load(context);
            List<Timer> done = new ArrayList<>();
            for (int i = 0; i < d.timers.size(); i++) {
                Timer t = d.timers.get(i);
                if (t.state == State.RUNNING && t.remainingMillis(context) <= 0) {
                    Timer f = t.with(State.FINISHED, 0, 0, -1, 0, Math.min(clock.wallMillis(), t.endWall));
                    d.timers.set(i, f);
                    done.add(f);
                }
            }
            if (!done.isEmpty() && !d.newer) {
                save(context, d);
            }
            return d.newer ? new ArrayList<>() : done;
        }
    }

    /** A family member was removed: their routines and timers stay, for no one in particular. */
    public static void forgetMember(@NonNull Context context, long memberId) {
        synchronized (LOCK) {
            Data d = load(context);
            boolean changed = false;
            for (int i = 0; i < d.routines.size(); i++) {
                Routine r = d.routines.get(i);
                if (r.memberId != null && r.memberId == memberId) {
                    d.routines.set(i, new Routine(r.id, r.name, r.seconds, null, r.origin));
                    changed = true;
                }
            }
            for (int i = 0; i < d.timers.size(); i++) {
                Timer t = d.timers.get(i);
                if (t.memberId != null && t.memberId == memberId) {
                    d.timers.set(i, t.withMember(null));
                    changed = true;
                }
            }
            if (changed && !d.newer) {
                save(context, d);
            }
        }
    }

    /** Removes every Finished card (the family's choice; never done by itself). Returns how many. */
    public static int dismissFinished(@NonNull Context context) {
        synchronized (LOCK) {
            Data d = load(context);
            int before = d.timers.size();
            for (int i = d.timers.size() - 1; i >= 0; i--) {
                if (d.timers.get(i).state == State.FINISHED) {
                    d.timers.remove(i);
                }
            }
            int removed = before - d.timers.size();
            if (removed > 0) {
                save(context, d);
            }
            return removed;
        }
    }

    /**
     * After the phone restarts, running timers are moved onto the new uptime (worked out from the
     * wall clock once), so a later clock change doesn't move them. Returns whether anything changed.
     */
    public static boolean followRestart(@NonNull Context context) {
        synchronized (LOCK) {
            if (!inUse(context)) {
                return false;
            }
            Data d = load(context);
            int boot = clock.bootCount(context);
            if (d.newer || boot < 0) {
                return false;
            }
            boolean changed = false;
            for (int i = 0; i < d.timers.size(); i++) {
                Timer t = d.timers.get(i);
                if (t.state == State.RUNNING && t.endBoot != boot) {
                    d.timers.set(i, running(context, t, t.remainingMillis(context)));
                    changed = true;
                }
            }
            if (changed) {
                save(context, d);
            }
            return changed;
        }
    }

    // ---------- Inside ----------

    private interface Change {
        /** The changed timer, or null to leave it as it is. */
        @Nullable
        Timer apply(Timer t);
    }

    private static boolean change(Context context, long id, Change change) {
        synchronized (LOCK) {
            Data d = load(context);
            int i = findTimer(d.timers, id);
            if (i < 0) {
                return false;
            }
            Timer changed = change.apply(d.timers.get(i));
            if (changed == null) {
                return false;
            }
            d.timers.set(i, changed);
            save(context, d);
            return true;
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Whether the Timer has saved anything in this format yet (reading never copies anything in). */
    public static boolean inUse(@NonNull Context context) {
        SharedPreferences prefs = prefs(context);
        return prefs.contains(KEY_DATA) || prefs.contains(KEY_COPIED);
    }

    /**
     * Reads what is saved. The very first time, copies the older Timer settings in. If the saved value
     * can't be read: keeps it aside, then uses the previous version, else starts empty (never copies the
     * older settings again).
     */
    static Data load(Context context) {
        SharedPreferences prefs = prefs(context);
        String json = prefs.getString(KEY_DATA, null);
        if (json == null && !prefs.contains(KEY_COPIED)) {
            Data d = migrate(context, prefs);
            save(context, d);
            return d;
        }
        Data d = parse(json);
        if (d != null) {
            return d;
        }
        // The current value is missing or damaged.
        keepUnreadable(prefs, json);
        String previous = prefs.getString(KEY_PREVIOUS, null);
        Data recovered = parse(previous);
        String how = recovered != null ? "previous" : "empty";
        if (recovered == null) {
            keepUnreadable(prefs, previous);
            recovered = new Data();
        }
        // Ids are never used twice, even after going back to an older version.
        recovered.nextId = Math.max(recovered.nextId, prefs.getLong(KEY_NEXT_ID, 1));
        prefs.edit().putString(KEY_RECOVERED, how + "|" + clock.wallMillis()).apply();
        if (!recovered.newer) {
            save(context, recovered);
        }
        return recovered;
    }

    /** Ids handed out so far, saved apart from the data. */
    static final String KEY_NEXT_ID = "timers_v2_next_id";

    @Nullable
    private static Data parse(@Nullable String json) {
        if (json == null) {
            return null;
        }
        try {
            return Data.fromJson(json);
        } catch (JSONException | RuntimeException e) {
            return null;
        }
    }

    /** Keeps an unreadable value for diagnosis, in the first free place; the ones already kept stay as they are. */
    private static void keepUnreadable(SharedPreferences prefs, @Nullable String json) {
        if (json == null) {
            return;
        }
        for (int i = 1; i <= MAX_UNREADABLE_KEPT; i++) {
            String kept = prefs.getString(KEY_UNREADABLE + i, null);
            if (json.equals(kept)) {
                return;
            }
            if (kept == null) {
                prefs.edit().putString(KEY_UNREADABLE + i, json).apply();
                return;
            }
        }
    }

    /**
     * What the last recovery did: "previous" (went back one change) or "empty" (nothing could be read),
     * or null. The damaged values are kept; see {@link #KEY_UNREADABLE}.
     */
    @Nullable
    public static String lastRecovery(@NonNull Context context) {
        String r = prefs(context).getString(KEY_RECOVERED, null);
        return r == null ? null : r.substring(0, Math.max(0, r.indexOf('|')));
    }

    /** The family has read the note about a recovery: don't show it again (the kept copies stay). */
    public static void acknowledgeRecovery(@NonNull Context context) {
        prefs(context).edit().remove(KEY_RECOVERED).apply();
    }

    /** Whether the saved timers come from a newer FamilyApp (shown, but not changed). */
    public static boolean savedByNewerApp(@NonNull Context context) {
        synchronized (LOCK) {
            return inUse(context) && load(context).newer;
        }
    }

    /** Saves, keeping the version before it. Data from a newer FamilyApp is never overwritten. */
    private static void save(Context context, Data d) {
        if (d.newer) {
            throw new TimerException(TimerException.Reason.NEWER_DATA, context.getString(R.string.timer_newer_data));
        }
        SharedPreferences prefs = prefs(context);
        String current = prefs.getString(KEY_DATA, null);
        SharedPreferences.Editor e = prefs.edit()
                .putString(KEY_DATA, d.toJson())
                .putBoolean(KEY_COPIED, true)
                .putLong(KEY_NEXT_ID, d.nextId);
        if (current != null && parse(current) != null) {
            e.putString(KEY_PREVIOUS, current);
        }
        e.apply();
    }

    /** The one-time copy of the older Timer settings. The old values are only read, never changed. */
    static Data migrate(Context context, SharedPreferences prefs) {
        Data d = new Data();
        long[] builtInIds = new long[BUILT_INS.length];
        for (int i = 0; i < BUILT_INS.length; i++) {
            int minutes = prefs.getInt("minutes_" + BUILT_INS[i], BUILT_IN_MINUTES[i]);
            int seconds = validSeconds(minutes * 60) ? minutes * 60 : BUILT_IN_MINUTES[i] * 60;
            Routine r = new Routine(d.newId(), context.getString(BUILT_IN_NAMES[i]), seconds, null, BUILT_INS[i]);
            d.routines.add(r);
            builtInIds[i] = r.id;
        }
        // My Routines, in their order. Old id -> new id, for a routine that was running.
        java.util.Map<Long, Long> ids = new java.util.HashMap<>();
        try {
            JSONArray a = new JSONArray(prefs.getString(LEGACY_ROUTINES, "[]"));
            for (int i = 0; i < a.length() && d.routines.size() < MAX_ROUTINES; i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                String name = clean(o.optString("name", ""));
                int minutes = o.optInt("minutes", 0);
                if (!name.isEmpty() && validSeconds(minutes * 60)) {
                    Routine r = new Routine(d.newId(), name, minutes * 60, null, null);
                    d.routines.add(r);
                    ids.put(o.optLong("id", i + 1), r.id);
                }
            }
        } catch (JSONException e) {
            // Keep what was readable.
        }
        Timer t = migrateTimer(context, prefs, d, builtInIds, ids);
        if (t != null) {
            d.timers.add(t);
        }
        return d;
    }

    @Nullable
    private static Timer migrateTimer(Context context, SharedPreferences prefs, Data d, long[] builtInIds,
                                      java.util.Map<Long, Long> ids) {
        String preset = prefs.getString(LEGACY_PRESET, null);
        String presetName = prefs.getString(LEGACY_PRESET_NAME, null);
        boolean running = prefs.getBoolean(LEGACY_RUNNING, false);
        boolean timeUp = prefs.getBoolean(LEGACY_TIME_UP, false);
        long total = Math.max(0, Math.min(MAX_SECONDS * 1000L, prefs.getLong(LEGACY_TOTAL, 0)));
        long remaining = Math.max(0, Math.min(MAX_SECONDS * 1000L, prefs.getLong(LEGACY_REMAINING, 0)));
        long end = prefs.getLong(LEGACY_END, 0);

        Long routineId = null;
        String name = presetName;
        if (preset != null) {
            for (int i = 0; i < BUILT_INS.length; i++) {
                if (BUILT_INS[i].equals(preset)) {
                    routineId = builtInIds[i];
                    name = d.routines.get(i).name;
                }
            }
            if (preset.startsWith(LEGACY_ROUTINE_PREFIX)) {
                try {
                    routineId = ids.get(Long.parseLong(preset.substring(LEGACY_ROUTINE_PREFIX.length())));
                } catch (NumberFormatException e) {
                    routineId = null;
                }
            }
        }
        name = clean(name == null ? "" : name);
        if (name.isEmpty()) {
            name = context.getString(R.string.title_timer);
        }
        long now = clock.wallMillis();
        if (running && end > 0) {
            long left = Math.min(end - now, MAX_SECONDS * 1000L);
            long length = Math.max(total, Math.max(left, 0));
            // Still running with its original end, even if that has passed: then it finishes through
            // the usual path (finishDue), so it is announced once, like any other timer.
            Timer t = new Timer(d.newId(), routineId, name, null, length, State.PAUSED, length, 0, -1, 0, 0);
            return t.with(State.RUNNING, 0, clock.elapsedMillis() + (end - now), clock.bootCount(context), end, 0);
        }
        if (timeUp) {
            return new Timer(d.newId(), routineId, name, null, total, State.FINISHED, 0, 0, -1, 0, now);
        }
        if (preset != null && remaining > 0) {
            long length = Math.max(total, remaining);
            return new Timer(d.newId(), routineId, name, null, length, State.PAUSED, remaining, 0, -1, 0, 0);
        }
        return null;
    }

    static String clean(@Nullable String name) {
        String s = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        return s.length() > MAX_NAME ? s.substring(0, MAX_NAME).trim() : s;
    }

    static boolean validSeconds(long seconds) {
        return seconds >= MIN_SECONDS && seconds <= MAX_SECONDS;
    }

    private static String checkName(Context context, String name) {
        String s = clean(name);
        if (s.isEmpty()) {
            throw new TimerException(TimerException.Reason.NAME_REQUIRED, context.getString(R.string.error_required));
        }
        return s;
    }

    private static int checkSeconds(Context context, int seconds) {
        if (!validSeconds(seconds)) {
            throw new TimerException(TimerException.Reason.DURATION, context.getString(R.string.timer_limit_duration));
        }
        return seconds;
    }

    private static int find(List<Routine> list, long id) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == id) {
                return i;
            }
        }
        return -1;
    }

    private static int findTimer(List<Timer> list, long id) {
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id == id) {
                return i;
            }
        }
        return -1;
    }

    @Nullable
    private static Long optLong(JSONObject o, String key) {
        return o.isNull(key) || !o.has(key) ? null : o.optLong(key);
    }

    @Nullable
    private static String optString(JSONObject o, String key) {
        return o.isNull(key) || !o.has(key) ? null : o.optString(key);
    }

    /** Tests: forget everything saved by the Timer. */
    @VisibleForTesting
    @android.annotation.SuppressLint("ApplySharedPref") // tests need it written straight away
    public static void resetForTests(@NonNull Context context) {
        TimerVoice.resetForTests();
        prefs(context).edit().clear().commit();
        clock = SYSTEM_CLOCK;
    }
}
