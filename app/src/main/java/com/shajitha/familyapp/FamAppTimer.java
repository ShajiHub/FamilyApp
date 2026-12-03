package com.shajitha.familyapp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.CircularProgressIndicator;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import com.shajitha.familyapp.reminders.TimerAlarm;

import java.util.Locale;

/**
 * Timer for family routines. Routine lengths can be edited, and the timer's state is saved all the
 * time, so it keeps going after rotating the phone or closing and reopening the app.
 */
public class FamAppTimer extends BaseActivity {

    static final String PREFS = "timer";
    static final String KEY_GET_READY = "get_ready";
    static final String KEY_SCREEN_TIME = "screen_time";
    static final String KEY_CLEAN_UP = "clean_up";
    private static final int[] DEFAULT_MINUTES = {15, 60, 30};
    static final int MAX_MINUTES = 600;

    // Saved state
    private static final String S_PRESET = "state_preset";
    /** The chosen routine's name, for My Routines (the routine may be renamed or deleted while it runs). */
    static final String S_PRESET_NAME = "state_preset_name";
    /** My Routines, saved with the Timer's other settings (a small JSON list; no database). */
    static final String KEY_ROUTINES = "my_routines";
    static final String ROUTINE_PREFIX = "routine:";
    static final int MAX_ROUTINES = 30;
    static final int MAX_ROUTINE_NAME = 40;
    private static final String S_TOTAL = "state_total";
    private static final String S_REMAINING = "state_remaining";
    private static final String S_RUNNING = "state_running";
    private static final String S_END = "state_end";
    private static final String S_TIME_UP = "state_time_up";

    /** Source of the current time in milliseconds. */
    interface Clock {
        long now();
    }

    /** Wall-clock time, so a running timer keeps time while the app is closed. Tests replace it. */
    @androidx.annotation.VisibleForTesting
    static Clock clock = System::currentTimeMillis;

    private SharedPreferences prefs;
    TextView timertxt, timer1;
    MaterialButton startstop_timer, reset_timer;
    Button getready, watchmedia, cleanup;
    private MaterialButtonToggleGroup presetGroup;
    private CircularProgressIndicator progress;

    /** Which routine is chosen: one of the KEY_ values, "routine:<id>" for My Routines, or null. */
    private String preset;
    /** The chosen routine's name (My Routines only). */
    private String presetName;
    private long totalMillis = 0;
    private long remainingMillis = 0;
    /** When a running timer ends, in wall-clock time (survives the app being closed). */
    private long endTimeMillis = 0;
    private boolean isTimerOn = false;
    private boolean timeUp = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            remainingMillis = endTimeMillis - clock.now();
            if (remainingMillis <= 0) {
                remainingMillis = 0;
                onTimeUp(true);
                return;
            }
            updateTimer();
            // Wake up exactly when the shown second changes.
            long untilNextSecond = remainingMillis % 1000;
            handler.postDelayed(this, untilNextSecond == 0 ? 1000 : untilNextSecond);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_fam_app_timer);
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);

        timertxt = findViewById(R.id.timertext);
        timer1 = findViewById(R.id.timer1);
        getready = findViewById(R.id.getready);
        watchmedia = findViewById(R.id.watchmedia);
        cleanup = findViewById(R.id.cleanup);
        startstop_timer = findViewById(R.id.startstoptimer);
        reset_timer = findViewById(R.id.resettimer);
        presetGroup = findViewById(R.id.presetGroup);
        progress = findViewById(R.id.timerProgress);

        startstop_timer.setOnClickListener(v -> {
            if (isTimerOn) {
                pauseTimer();
            } else {
                startTimer();
            }
        });
        reset_timer.setOnClickListener(v -> resetTimer());
        findViewById(R.id.editTimes).setOnClickListener(v -> editTimes());
        findViewById(R.id.addRoutine).setOnClickListener(v -> editRoutine(null));
        showRoutines();

        updatePresetLabels();
        restoreState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        TimerAlarm.TimerState.screenVisible = true;
    }

    @Override
    protected void onPause() {
        super.onPause();
        TimerAlarm.TimerState.screenVisible = false;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(ticker);
    }

    // ---------- For the Home screen ----------

    /** Whether a timer is counting down right now. */
    static boolean isRunning(SharedPreferences prefs) {
        return prefs.getBoolean(S_RUNNING, false) && prefs.getLong(S_END, 0) > clock.now();
    }

    /** Time left on a running or paused timer, or 0 when no timer is set. */
    static long remainingMillis(SharedPreferences prefs, long now) {
        if (prefs.getBoolean(S_RUNNING, false)) {
            return Math.max(0, prefs.getLong(S_END, 0) - now);
        }
        return prefs.getString(S_PRESET, null) == null ? 0 : prefs.getLong(S_REMAINING, 0);
    }

    /** 00:12:40 */
    static String format(long millis) {
        long totalSeconds = (millis + 999) / 1000;
        return String.format(Locale.getDefault(), "%02d:%02d:%02d",
                totalSeconds / 3600, (totalSeconds / 60) % 60, totalSeconds % 60);
    }

    // ---------- Settings ----------

    static int minutes(SharedPreferences prefs, String key) {
        int fallback = KEY_GET_READY.equals(key) ? DEFAULT_MINUTES[0]
                : KEY_SCREEN_TIME.equals(key) ? DEFAULT_MINUTES[1] : DEFAULT_MINUTES[2];
        return prefs.getInt("minutes_" + key, fallback);
    }

    private void updatePresetLabels() {
        getready.setText(getString(R.string.timer_preset_label, getString(R.string.timer_name_get_ready), minutes(prefs, KEY_GET_READY)));
        watchmedia.setText(getString(R.string.timer_preset_label, getString(R.string.timer_name_screen_time), minutes(prefs, KEY_SCREEN_TIME)));
        cleanup.setText(getString(R.string.timer_preset_label, getString(R.string.timer_name_clean_up), minutes(prefs, KEY_CLEAN_UP)));
    }

    private void editTimes() {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_timer_times, null);
        String[] keys = {KEY_GET_READY, KEY_SCREEN_TIME, KEY_CLEAN_UP};
        int[] inputs = {R.id.minutesGetReady, R.id.minutesScreenTime, R.id.minutesCleanUp};
        int[] layouts = {R.id.minutesGetReadyLayout, R.id.minutesScreenTimeLayout, R.id.minutesCleanUpLayout};
        for (int i = 0; i < keys.length; i++) {
            ((TextInputEditText) view.findViewById(inputs[i])).setText(String.valueOf(minutes(prefs, keys[i])));
        }
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.timer_edit_times)
                .setView(view)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int[] values = new int[keys.length];
            boolean ok = true;
            for (int i = 0; i < keys.length; i++) {
                values[i] = Dialogs.number(view.findViewById(inputs[i]), -1);
                boolean valid = values[i] >= 1 && values[i] <= MAX_MINUTES;
                ((TextInputLayout) view.findViewById(layouts[i])).setError(valid ? null : getString(R.string.timer_minutes_error, MAX_MINUTES));
                ok &= valid;
            }
            if (!ok) {
                return;
            }
            SharedPreferences.Editor editor = prefs.edit();
            for (int i = 0; i < keys.length; i++) {
                editor.putInt("minutes_" + keys[i], values[i]);
            }
            editor.apply();
            updatePresetLabels();
            // A chosen routine that hasn't started yet gets its new length straight away.
            if (preset != null && !preset.startsWith(ROUTINE_PREFIX) && !isTimerOn && remainingMillis == totalMillis) {
                totalMillis = remainingMillis = minutes(prefs, preset) * 60_000L;
                updateTimer();
                saveState();
            }
            dialog.dismiss();
        }));
        dialog.show();
    }

    // ---------- Saved state ----------

    private void saveState() {
        prefs.edit()
                .putString(S_PRESET, preset)
                .putString(S_PRESET_NAME, presetName)
                .putLong(S_TOTAL, totalMillis)
                .putLong(S_REMAINING, remainingMillis)
                .putBoolean(S_RUNNING, isTimerOn)
                .putLong(S_END, endTimeMillis)
                .putBoolean(S_TIME_UP, timeUp)
                .apply();
    }

    private void restoreState() {
        preset = prefs.getString(S_PRESET, null);
        presetName = prefs.getString(S_PRESET_NAME, null);
        totalMillis = prefs.getLong(S_TOTAL, 0);
        remainingMillis = prefs.getLong(S_REMAINING, 0);
        endTimeMillis = prefs.getLong(S_END, 0);
        timeUp = prefs.getBoolean(S_TIME_UP, false);
        boolean running = prefs.getBoolean(S_RUNNING, false);
        if (running) {
            remainingMillis = endTimeMillis - clock.now();
            if (remainingMillis > 0) {
                showLabel();
                startTimer();
                return;
            }
            // It finished while the app was closed.
            remainingMillis = 0;
            onTimeUp(false);
            return;
        }
        showLabel();
        updateTimer();
        updateButtons();
    }

    private void showLabel() {
        if (timeUp) {
            timertxt.setText(R.string.timer_time_up);
        } else if (KEY_GET_READY.equals(preset)) {
            timertxt.setText(R.string.timer_get_ready);
        } else if (KEY_SCREEN_TIME.equals(preset)) {
            timertxt.setText(R.string.timer_watch_media);
        } else if (KEY_CLEAN_UP.equals(preset)) {
            timertxt.setText(R.string.timer_clean_up);
        } else if (preset != null && preset.startsWith(ROUTINE_PREFIX) && presetName != null) {
            timertxt.setText(presetName);
        } else {
            timertxt.setText(R.string.timer_choose_routine);
        }
    }

    // ---------- Timer ----------

    public void startTimer() {
        if (remainingMillis <= 0) {
            Toast.makeText(this, R.string.timer_choose_first, Toast.LENGTH_SHORT).show();
            return;
        }
        handler.removeCallbacks(ticker);
        // The end time is fixed; the remaining time is always worked out from the clock.
        endTimeMillis = clock.now() + remainingMillis;
        isTimerOn = true;
        timeUp = false;
        handler.post(ticker);
        updateButtons();
        saveState();
        // Alert when it finishes even if FamilyApp is closed (only if turned on in Settings).
        TimerAlarm.schedule(this, endTimeMillis);
    }

    public void pauseTimer() {
        handler.removeCallbacks(ticker);
        TimerAlarm.cancel(this);
        remainingMillis = Math.max(0, endTimeMillis - clock.now());
        isTimerOn = false;
        updateTimer();
        updateButtons();
        saveState();
    }

    public void resetTimer() {
        handler.removeCallbacks(ticker);
        TimerAlarm.cancel(this);
        isTimerOn = false;
        timeUp = false;
        remainingMillis = 0;
        totalMillis = 0;
        preset = null;
        showLabel();
        updateTimer();
        updateButtons();
        saveState();
    }

    private void onTimeUp(boolean playSound) {
        handler.removeCallbacks(ticker);
        TimerAlarm.cancel(this);
        isTimerOn = false;
        timeUp = true;
        preset = null;
        totalMillis = 0;
        showLabel();
        updateTimer();
        updateButtons();
        saveState();
        if (playSound) {
            playAlert();
        }
    }

    /** The gentle chime, unless sounds are turned off in Settings. */
    private void playAlert() {
        if (com.shajitha.familyapp.reminders.ReminderSettings.timerSound(this)) {
            com.shajitha.familyapp.reminders.Sounds.playChime(this);
        }
    }

    public void updateTimer() {
        // Rounds up, so the display shows 00:00:01 until the very end.
        timer1.setText(format(remainingMillis));
        int fraction = totalMillis > 0 ? (int) (1000 * remainingMillis / totalMillis) : 0;
        progress.setProgress(fraction);
    }

    /** Highlights the chosen routine, and shows Pause while running and Start/Resume otherwise. */
    private void updateButtons() {
        int id = KEY_GET_READY.equals(preset) ? R.id.getready
                : KEY_SCREEN_TIME.equals(preset) ? R.id.watchmedia
                : KEY_CLEAN_UP.equals(preset) ? R.id.cleanup : View.NO_ID;
        if (id == View.NO_ID) {
            presetGroup.clearChecked();
        } else {
            presetGroup.check(id);
        }
        if (isTimerOn) {
            startstop_timer.setText(R.string.timer_pause);
            startstop_timer.setIconResource(R.drawable.ic_pause);
        } else {
            boolean paused = remainingMillis > 0 && remainingMillis < totalMillis;
            startstop_timer.setText(paused ? R.string.timer_resume : R.string.timer_start);
            startstop_timer.setIconResource(R.drawable.ic_play_arrow);
        }
        reset_timer.setEnabled(remainingMillis > 0 || isTimerOn || totalMillis > 0 || timeUp);
        if (isTimerOn) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
    }

    private void choosePreset(String key) {
        handler.removeCallbacks(ticker);
        TimerAlarm.cancel(this);
        isTimerOn = false;
        timeUp = false;
        preset = key;
        presetName = null;
        totalMillis = remainingMillis = minutes(prefs, key) * 60_000L;
        showLabel();
        updateTimer();
        updateButtons();
        saveState();
    }

    // ---------- My Routines ----------

    /** One of the family's own routines: a name and a length. */
    static final class Routine {
        final long id;
        final String name;
        final int minutes;

        Routine(long id, String name, int minutes) {
            this.id = id;
            this.name = name;
            this.minutes = minutes;
        }
    }

    /** The saved routines, in the family's order. A damaged list reads as empty (nothing crashes). */
    static java.util.List<Routine> loadRoutines(SharedPreferences prefs) {
        java.util.List<Routine> list = new java.util.ArrayList<>();
        try {
            org.json.JSONArray a = new org.json.JSONArray(prefs.getString(KEY_ROUTINES, "[]"));
            for (int i = 0; i < a.length() && list.size() < MAX_ROUTINES; i++) {
                org.json.JSONObject o = a.getJSONObject(i);
                String name = o.optString("name", "").trim();
                int minutes = o.optInt("minutes", 0);
                if (!name.isEmpty() && minutes >= 1 && minutes <= MAX_MINUTES) {
                    list.add(new Routine(o.optLong("id", i + 1), name.length() > MAX_ROUTINE_NAME
                            ? name.substring(0, MAX_ROUTINE_NAME) : name, minutes));
                }
            }
        } catch (org.json.JSONException e) {
            // Keep what was readable.
        }
        return list;
    }

    static void saveRoutines(SharedPreferences prefs, java.util.List<Routine> list) {
        org.json.JSONArray a = new org.json.JSONArray();
        try {
            for (Routine r : list) {
                a.put(new org.json.JSONObject().put("id", r.id).put("name", r.name).put("minutes", r.minutes));
            }
        } catch (org.json.JSONException e) {
            throw new IllegalStateException(e);
        }
        prefs.edit().putString(KEY_ROUTINES, a.toString()).apply();
    }

    /** Shows My Routines; tapping one starts the Timer with it. */
    void showRoutines() {
        android.widget.LinearLayout box = findViewById(R.id.myRoutines);
        box.removeAllViews();
        java.util.List<Routine> routines = loadRoutines(prefs);
        findViewById(R.id.myRoutinesEmpty).setVisibility(routines.isEmpty() ? View.VISIBLE : View.GONE);
        findViewById(R.id.addRoutine).setEnabled(routines.size() < MAX_ROUTINES);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < routines.size(); i++) {
            Routine r = routines.get(i);
            int index = i;
            View row = inflater.inflate(R.layout.item_timer_routine, box, false);
            ((TextView) row.findViewById(R.id.routineName)).setText(r.name);
            String length = getString(R.string.timer_routine_minutes, r.minutes);
            ((TextView) row.findViewById(R.id.routineMinutes)).setText(length);
            row.setContentDescription(getString(R.string.timer_routine_start, r.name, length));
            row.setOnClickListener(v -> startRoutine(r));
            View more = row.findViewById(R.id.routineMore);
            more.setContentDescription(getString(R.string.list_item_more, r.name));
            more.setOnClickListener(v -> routineMenu(more, r, index, routines.size()));
            box.addView(row);
        }
    }

    /** Starts the Timer with this routine (sound, pause, resume and reset work as usual). */
    void startRoutine(Routine r) {
        handler.removeCallbacks(ticker);
        TimerAlarm.cancel(this);
        isTimerOn = false;
        timeUp = false;
        preset = ROUTINE_PREFIX + r.id;
        presetName = r.name;
        totalMillis = remainingMillis = r.minutes * 60_000L;
        showLabel();
        updateTimer();
        startTimer();
    }

    private void routineMenu(View anchor, Routine r, int index, int count) {
        android.widget.PopupMenu popup = new android.widget.PopupMenu(this, anchor);
        popup.getMenu().add(0, 1, 0, R.string.edit);
        if (index > 0) {
            popup.getMenu().add(0, 2, 1, R.string.timer_move_up);
        }
        if (index < count - 1) {
            popup.getMenu().add(0, 3, 2, R.string.timer_move_down);
        }
        popup.getMenu().add(0, 4, 3, R.string.delete);
        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    editRoutine(r);
                    break;
                case 2:
                    moveRoutine(index, -1);
                    break;
                case 3:
                    moveRoutine(index, 1);
                    break;
                default:
                    deleteRoutine(r);
                    break;
            }
            return true;
        });
        popup.show();
    }

    void moveRoutine(int index, int by) {
        java.util.List<Routine> list = loadRoutines(prefs);
        int to = index + by;
        if (index < 0 || index >= list.size() || to < 0 || to >= list.size()) {
            return;
        }
        java.util.Collections.swap(list, index, to);
        saveRoutines(prefs, list);
        showRoutines();
    }

    void deleteRoutine(Routine r) {
        Dialogs.confirmDelete(this, getString(R.string.timer_delete_routine), r.name, () -> {
            java.util.List<Routine> list = loadRoutines(prefs);
            for (int i = 0; i < list.size(); i++) {
                if (list.get(i).id == r.id) {
                    list.remove(i);
                    break;
                }
            }
            saveRoutines(prefs, list);
            showRoutines(); // a running timer keeps going with its name
        });
    }

    /** Add (null) or edit a routine: a name and 1 to 600 minutes. */
    AlertDialog editRoutine(Routine existing) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_timer_routine, null);
        TextInputLayout nameLayout = view.findViewById(R.id.routineNameLayout);
        TextInputLayout minutesLayout = view.findViewById(R.id.routineMinutesLayout);
        TextInputEditText name = view.findViewById(R.id.routineNameInput);
        TextInputEditText minutes = view.findViewById(R.id.routineMinutesInput);
        if (existing != null) {
            name.setText(existing.name);
            minutes.setText(String.valueOf(existing.minutes));
        }
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(existing == null ? R.string.timer_add_routine : R.string.timer_edit_routine)
                .setView(view)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = Dialogs.text(name);
            int value = Dialogs.number(minutes, -1);
            nameLayout.setError(text.isEmpty() ? getString(R.string.error_required) : null);
            boolean validMinutes = value >= 1 && value <= MAX_MINUTES;
            minutesLayout.setError(validMinutes ? null : getString(R.string.timer_minutes_error, MAX_MINUTES));
            if (text.isEmpty() || !validMinutes) {
                return;
            }
            String clean = text.length() > MAX_ROUTINE_NAME ? text.substring(0, MAX_ROUTINE_NAME) : text;
            java.util.List<Routine> list = loadRoutines(prefs);
            if (existing == null) {
                long id = 1;
                for (Routine r : list) {
                    id = Math.max(id, r.id + 1);
                }
                list.add(new Routine(id, clean, value));
            } else {
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i).id == existing.id) {
                        list.set(i, new Routine(existing.id, clean, value));
                    }
                }
                // Chosen but not started yet: use the new length and name straight away.
                if ((ROUTINE_PREFIX + existing.id).equals(preset) && !isTimerOn && remainingMillis == totalMillis) {
                    presetName = clean;
                    totalMillis = remainingMillis = value * 60_000L;
                    showLabel();
                    updateTimer();
                    saveState();
                }
            }
            saveRoutines(prefs, list);
            showRoutines();
            dialog.dismiss();
        }));
        Dialogs.showWithKeyboard(dialog);
        return dialog;
    }

    public void getready(View v) {
        choosePreset(KEY_GET_READY);
    }

    public void watchmedia(View v) {
        choosePreset(KEY_SCREEN_TIME);
    }

    public void cleanup(View v) {
        choosePreset(KEY_CLEAN_UP);
    }
}
