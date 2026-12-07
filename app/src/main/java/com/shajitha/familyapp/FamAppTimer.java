package com.shajitha.familyapp;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.progressindicator.LinearProgressIndicator;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.data.FamilyMember;
import com.shajitha.familyapp.reminders.ReminderSettings;
import com.shajitha.familyapp.timer.TimerAlarms;
import com.shajitha.familyapp.timer.TimerNotifications;
import com.shajitha.familyapp.timer.TimerStore;
import com.shajitha.familyapp.timer.TimerStore.Routine;
import com.shajitha.familyapp.timer.TimerStore.State;
import com.shajitha.familyapp.timer.TimerStore.Timer;
import com.shajitha.familyapp.timer.Timers;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Timer: several timers at once (Active Timers), and the family's saved timers (My Routines).
 * Each timer has its own Pause/Resume, Reset and Stop; finished ones stay as "Time's up!" cards
 * until dismissed. Everything is saved all the time (see {@link TimerStore}), so timers keep going
 * after rotating the phone or closing FamilyApp.
 */
public class FamAppTimer extends BaseActivity {

    static final String PREFS = TimerStore.PREFS;
    /** Set once the "timers ring here" explanation has been shown. */
    static final String KEY_ALERT_HINT_SHOWN = "alert_hint_shown";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<Long, View> cards = new HashMap<>();
    private List<FamilyMember> members = new ArrayList<>();
    private boolean resumed;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            tick();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_fam_app_timer);
        findViewById(R.id.newTimer).setOnClickListener(v -> editRoutine(null));
        findViewById(R.id.dismissFinished).setOnClickListener(v -> {
            Timers.dismissFinished(this);
            render();
        });
        findViewById(R.id.timerNoticeOk).setOnClickListener(v -> {
            TimerStore.acknowledgeRecovery(this);
            showNotice();
        });
        AppDatabase.get(this).dao().allMembers().observe(this, list -> {
            members = list == null ? new ArrayList<>() : list;
            render();
        });
        showNotice();
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        TimerAlarms.screenVisible = true;
        // Anything that finished while the screen wasn't showing is marked now (already notified, so no chime).
        TimerAlarms.deliverDue(this);
        render();
        scrollToTimer(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        scrollToTimer(intent);
    }

    @Override
    protected void onPause() {
        super.onPause();
        resumed = false;
        TimerAlarms.screenVisible = false;
        handler.removeCallbacks(ticker);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(ticker);
    }

    // ---------- Shared with Home ----------

    /** 00:12:40 */
    static String format(long millis) {
        long totalSeconds = (millis + 999) / 1000;
        return String.format(Locale.getDefault(), "%02d:%02d:%02d",
                totalSeconds / 3600, (totalSeconds / 60) % 60, totalSeconds % 60);
    }

    /** "1 h 20 min", "45 s", "20 min" */
    static String duration(Context context, int seconds) {
        int h = seconds / 3600;
        int m = (seconds / 60) % 60;
        int s = seconds % 60;
        List<String> parts = new ArrayList<>();
        if (h > 0) {
            parts.add(context.getString(R.string.timer_duration_h, h));
        }
        if (m > 0) {
            parts.add(context.getString(R.string.timer_duration_min, m));
        }
        if (s > 0) {
            parts.add(context.getString(R.string.timer_duration_s, s));
        }
        return android.text.TextUtils.join(" ", parts);
    }

    // ---------- Showing ----------

    private void showNotice() {
        View notice = findViewById(R.id.timerNotice);
        boolean newer = TimerStore.savedByNewerApp(this); // reads the timers first (any recovery happens here)
        String recovery = TimerStore.lastRecovery(this);
        int text = newer ? R.string.timer_newer_data
                : "previous".equals(recovery) ? R.string.timer_recovered_previous
                : "empty".equals(recovery) ? R.string.timer_recovered_empty : 0;
        notice.setVisibility(text == 0 ? View.GONE : View.VISIBLE);
        if (text != 0) {
            ((TextView) findViewById(R.id.timerNoticeText)).setText(text);
            findViewById(R.id.timerNoticeOk).setVisibility(newer ? View.GONE : View.VISIBLE);
        }
    }

    /** Draws both lists from what is saved. */
    void render() {
        showActive();
        showRoutines();
    }

    private void showActive() {
        LinearLayout box = findViewById(R.id.activeTimers);
        box.removeAllViews();
        cards.clear();
        List<Timer> timers = TimerStore.timers(this);
        boolean anyFinished = false;
        LayoutInflater inflater = LayoutInflater.from(this);
        for (Timer t : timers) {
            View card = inflater.inflate(R.layout.item_active_timer, box, false);
            bindCard(card, t);
            cards.put(t.id, card);
            box.addView(card);
            anyFinished |= t.state == State.FINISHED;
        }
        findViewById(R.id.activeEmpty).setVisibility(timers.isEmpty() ? View.VISIBLE : View.GONE);
        findViewById(R.id.dismissFinished).setVisibility(anyFinished ? View.VISIBLE : View.GONE);
        boolean running = false;
        for (Timer t : timers) {
            running |= t.state == State.RUNNING;
        }
        if (running) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        }
        handler.removeCallbacks(ticker);
        if (running && resumed) {
            handler.postDelayed(ticker, untilNextSecond(timers));
        }
    }

    private void bindCard(View card, Timer t) {
        long left = t.remainingMillis(this);
        String state = getString(t.state == State.RUNNING ? R.string.timer_state_running
                : t.state == State.FINISHED ? R.string.timer_state_finished
                : t.isPartlyDone() ? R.string.timer_state_paused : R.string.timer_state_ready);
        FamilyMember m = Members.find(members, t.memberId);
        ((TextView) card.findViewById(R.id.activeName)).setText(t.name);
        ((TextView) card.findViewById(R.id.activeDetail)).setText(m == null ? state
                : getString(R.string.timer_detail_for, Members.label(m), state));
        updateTime(card, t, left);
        card.setContentDescription(getString(R.string.timer_card_description, t.name, state, format(left)));

        boolean finished = t.state == State.FINISHED;
        MaterialCardView c = (MaterialCardView) card;
        if (finished) {
            // Easy to spot: highlighted, with a tick and "Time's up!".
            c.setCardBackgroundColor(com.google.android.material.color.MaterialColors.getColor(c,
                    com.google.android.material.R.attr.colorPrimaryContainer));
            ((ImageView) card.findViewById(R.id.activeIcon)).setImageResource(R.drawable.ic_check);
        }
        MaterialButton pauseResume = card.findViewById(R.id.activePauseResume);
        pauseResume.setVisibility(finished ? View.GONE : View.VISIBLE);
        if (t.state == State.RUNNING) {
            pauseResume.setText(R.string.timer_pause);
            pauseResume.setIconResource(R.drawable.ic_pause);
            pauseResume.setOnClickListener(v -> act(() -> Timers.pause(this, t.id)));
        } else {
            pauseResume.setText(t.isPartlyDone() ? R.string.timer_resume : R.string.timer_start);
            pauseResume.setIconResource(R.drawable.ic_play_arrow);
            pauseResume.setOnClickListener(v -> act(() -> {
                Timers.resume(this, t.id);
                offerAlertsOnce();
            }));
        }
        MaterialButton reset = card.findViewById(R.id.activeReset);
        reset.setVisibility(t.canReset() ? View.VISIBLE : View.GONE);
        MaterialButton edit = card.findViewById(R.id.activeEdit);
        edit.setVisibility(finished ? View.GONE : View.VISIBLE);
        edit.setContentDescription(getString(R.string.timer_edit_description, t.name));
        edit.setOnClickListener(v -> editTimer(t));
        reset.setOnClickListener(v -> act(() -> Timers.reset(this, t.id)));
        MaterialButton stop = card.findViewById(R.id.activeStop);
        stop.setText(finished ? R.string.timer_dismiss : R.string.timer_stop);
        stop.setIconResource(finished ? R.drawable.ic_check : R.drawable.ic_stop);
        stop.setOnClickListener(v -> act(() -> Timers.remove(this, t.id)));
        for (MaterialButton b : new MaterialButton[]{pauseResume, reset, stop}) {
            b.setContentDescription(b.getText() + ", " + t.name);
        }
    }

    private void updateTime(View card, Timer t, long left) {
        ((TextView) card.findViewById(R.id.activeTime)).setText(format(left));
        LinearProgressIndicator progress = card.findViewById(R.id.activeProgress);
        progress.setProgress(t.totalMillis > 0 ? (int) (1000 * left / t.totalMillis) : 0);
    }

    /** Every second while a timer runs: updates the times; chimes (and speaks, if on) when one finishes. */
    private void tick() {
        List<Timer> timers = TimerStore.timers(this);
        boolean due = false;
        for (Timer t : timers) {
            if (t.state != State.RUNNING) {
                continue;
            }
            long left = t.remainingMillis(this);
            due |= left <= 0;
            View card = cards.get(t.id);
            if (card != null) {
                updateTime(card, t, left);
            }
        }
        if (due) {
            TimerAlarms.deliverAndAnnounce(this, null); // the chime, and the names aloud if switched on
            render();
            return;
        }
        handler.postDelayed(ticker, untilNextSecond(timers));
    }

    /** Wakes up just when the shown second changes on the soonest running timer. */
    private long untilNextSecond(List<Timer> timers) {
        long soonest = Long.MAX_VALUE;
        for (Timer t : timers) {
            if (t.state == State.RUNNING) {
                soonest = Math.min(soonest, t.remainingMillis(this));
            }
        }
        long ms = soonest % 1000;
        return soonest == Long.MAX_VALUE || ms == 0 ? 1000 : ms;
    }

    private void showRoutines() {
        LinearLayout box = findViewById(R.id.myRoutines);
        box.removeAllViews();
        List<Routine> routines = TimerStore.routines(this);
        findViewById(R.id.myRoutinesEmpty).setVisibility(routines.isEmpty() ? View.VISIBLE : View.GONE);
        LayoutInflater inflater = LayoutInflater.from(this);
        for (int i = 0; i < routines.size(); i++) {
            Routine r = routines.get(i);
            int index = i;
            View row = inflater.inflate(R.layout.item_timer_routine, box, false);
            ((TextView) row.findViewById(R.id.routineName)).setText(r.name);
            String length = duration(this, r.seconds);
            ((TextView) row.findViewById(R.id.routineMinutes)).setText(length);
            FamilyMember m = Members.find(members, r.memberId);
            TextView who = row.findViewById(R.id.routineMember);
            who.setVisibility(m == null ? View.GONE : View.VISIBLE);
            if (m != null) {
                who.setText(getString(R.string.timer_for, Members.label(m)));
            }
            row.setContentDescription(getString(R.string.timer_routine_start, r.name, length));
            row.setOnClickListener(v -> startRoutine(r.id));
            View more = row.findViewById(R.id.routineMore);
            more.setContentDescription(getString(R.string.list_item_more, r.name));
            more.setOnClickListener(v -> routineMenu(more, r, index, routines.size()));
            box.addView(row);
        }
    }

    private void scrollToTimer(@Nullable Intent intent) {
        long id = intent == null ? -1 : intent.getLongExtra(TimerNotifications.EXTRA_TIMER_ID, -1);
        View card = cards.get(id);
        if (card != null) {
            card.post(() -> card.requestRectangleOnScreen(new Rect(0, 0, card.getWidth(), card.getHeight()), false));
        }
    }

    // ---------- Doing ----------

    private interface Action {
        void run();
    }

    /** Runs a change, then redraws. A limit or problem is explained kindly; nothing is lost. */
    private void act(Action action) {
        try {
            action.run();
        } catch (TimerStore.TimerException e) {
            explain(e.getMessage());
        }
        render();
    }

    private void explain(String message) {
        new MaterialAlertDialogBuilder(this)
                .setMessage(message)
                .setPositiveButton(R.string.timer_notice_ok, null)
                .show();
    }

    /** Starts a timer from one of My Routines. */
    void startRoutine(long routineId) {
        act(() -> {
            Timers.startRoutine(this, routineId);
            offerAlertsOnce();
        });
    }

    /**
     * The first time a timer starts while "Alert when the timer finishes" is off: a short explanation.
     * It never turns alerts on; only the family can, in Settings.
     */
    private void offerAlertsOnce() {
        SharedPreferences prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (ReminderSettings.timerAlerts(this) || prefs.getBoolean(KEY_ALERT_HINT_SHOWN, false)) {
            return;
        }
        prefs.edit().putBoolean(KEY_ALERT_HINT_SHOWN, true).apply();
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.timer_alerts_hint_title)
                .setMessage(R.string.timer_alerts_hint_message)
                .setPositiveButton(R.string.timer_alerts_hint_ok, null)
                .setNeutralButton(R.string.timer_alerts_hint_settings,
                        (d, w) -> startActivity(new Intent(this, SettingsActivity.class)))
                .show();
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
                    act(() -> TimerStore.moveRoutine(this, r.id, -1));
                    break;
                case 3:
                    act(() -> TimerStore.moveRoutine(this, r.id, 1));
                    break;
                default:
                    deleteRoutine(r);
                    break;
            }
            return true;
        });
        popup.show();
    }

    void deleteRoutine(Routine r) {
        // Timers already started from it keep going.
        Dialogs.confirmDelete(this, getString(R.string.timer_delete_routine), r.name,
                () -> act(() -> TimerStore.deleteRoutine(this, r.id)));
    }

    /**
     * New timer (null) or edit one of My Routines: a name, hours/minutes/seconds (1 second to
     * 23:59:59) and optionally who it's for. Save keeps it in My Routines; Save &amp; start also starts it.
     * A new timer can also be started once: it runs like any other timer but is not added to My Routines.
     */
    @VisibleForTesting
    AlertDialog editRoutine(@Nullable Routine existing) {
        return timerForm(existing, null);
    }

    /**
     * Edit timer: the same box for one running or paused timer, with Save changes and Cancel only.
     * Changes only this timer (never My Routines); see {@link Timers#edit}.
     */
    @VisibleForTesting
    AlertDialog editTimer(Timer timer) {
        return timerForm(null, timer);
    }

    /** The timer box, for a new timer, one of My Routines ({@code existing}) or an active timer ({@code timer}). */
    private AlertDialog timerForm(@Nullable Routine existing, @Nullable Timer timer) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_timer_routine, null);
        TextInputLayout nameLayout = view.findViewById(R.id.routineNameLayout);
        TextInputEditText name = view.findViewById(R.id.routineNameInput);
        TextInputEditText hours = view.findViewById(R.id.routineHoursInput);
        TextInputEditText minutes = view.findViewById(R.id.routineMinutesInput);
        TextInputEditText seconds = view.findViewById(R.id.routineSecondsInput);
        TextView durationError = view.findViewById(R.id.routineDurationError);
        MaterialAutoCompleteTextView who = view.findViewById(R.id.routineMemberPicker);
        boolean isNew = existing == null && timer == null;
        View startOnce = view.findViewById(R.id.routineStartOnce);
        startOnce.setVisibility(isNew ? View.VISIBLE : View.GONE);
        view.findViewById(R.id.routineStartOnceHint).setVisibility(isNew ? View.VISIBLE : View.GONE);
        int length = timer != null ? (int) (timer.totalMillis / 1000) : existing != null ? existing.seconds : 10 * 60;
        if (existing != null) {
            name.setText(existing.name);
        } else if (timer != null) {
            name.setText(timer.name);
        }
        hours.setText(String.valueOf(length / 3600));
        minutes.setText(String.valueOf((length / 60) % 60));
        seconds.setText(String.valueOf(length % 60));
        Members.attachPicker(who, members, timer != null ? timer.memberId : existing != null ? existing.memberId : null);

        MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(this)
                .setTitle(timer != null ? R.string.timer_edit_timer
                        : existing == null ? R.string.timer_new_title : R.string.timer_edit_routine)
                .setView(view)
                .setNegativeButton(R.string.cancel, null); // Cancel: nothing changes
        if (timer != null) {
            builder.setPositiveButton(R.string.timer_save_changes, null);
        } else {
            builder.setPositiveButton(R.string.timer_save_and_start, null)
                    .setNeutralButton(R.string.timer_save, null);
        }
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(d -> {
            View.OnClickListener save = v -> {
                boolean once = v == startOnce;
                boolean start = v == dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                String text = Dialogs.text(name);
                int h = Dialogs.number(hours, 0);
                int m = Dialogs.number(minutes, 0);
                int s = Dialogs.number(seconds, 0);
                boolean validParts = h >= 0 && h <= 23 && m >= 0 && m <= 59 && s >= 0 && s <= 59;
                int total = h * 3600 + m * 60 + s;
                boolean validLength = validParts && total >= TimerStore.MIN_SECONDS && total <= TimerStore.MAX_SECONDS;
                nameLayout.setError(text.isEmpty() ? getString(R.string.error_required) : null);
                durationError.setVisibility(validLength ? View.GONE : View.VISIBLE);
                if (text.isEmpty() || !validLength) {
                    return;
                }
                Long member = Members.selected(who);
                try {
                    if (timer != null) {
                        TimerStore.EditResult result = Timers.edit(this, timer.id, text, total, member);
                        dialog.dismiss();
                        if (result == TimerStore.EditResult.FINISHED) {
                            TimerAlarms.deliverAndAnnounce(this, null); // if not yet announced: once, now
                            explain(getString(R.string.timer_edit_finished, timer.name));
                        } else if (result == TimerStore.EditResult.GONE) {
                            explain(getString(R.string.timer_edit_gone));
                        }
                        render();
                        return;
                    }
                    if (once) {
                        Timers.start(this, text, total, member); // no routine is saved
                        dialog.dismiss();
                        render();
                        offerAlertsOnce();
                        return;
                    }
                    long routineId;
                    if (existing == null) {
                        routineId = TimerStore.addRoutine(this, text, total, member).id;
                    } else {
                        TimerStore.updateRoutine(this, existing.id, text, total, member);
                        routineId = existing.id;
                    }
                    dialog.dismiss();
                    if (start) {
                        startRoutine(routineId);
                    } else {
                        render();
                    }
                } catch (TimerStore.TimerException e) {
                    explain(e.getMessage()); // e.g. 10 timers or 50 routines already: the dialog stays open, nothing is lost
                }
            };
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save);
            if (timer == null) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(save);
            }
            startOnce.setOnClickListener(save);
        });
        Dialogs.showWithKeyboard(dialog);
        return dialog;
    }
}
