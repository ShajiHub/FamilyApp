package com.shajitha.familyapp;

import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.Context;
import android.text.Editable;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.data.DataSetup;
import com.shajitha.familyapp.data.FamilyMember;
import com.shajitha.familyapp.data.Recurrence;
import com.shajitha.familyapp.data.Reminder;
import com.shajitha.familyapp.reminders.ReminderSettings;
import com.shajitha.familyapp.reminders.ReminderTemplates;
import com.shajitha.familyapp.reminders.Reminders;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The one add/edit form for every kind of reminder: title, date, "When to remind me" (the
 * notification time), repeat, who it's for and "Send me a reminder". Renewal templates also offer
 * early reminders at the same time of day. Kind and a note are under "More options".
 */
final class ReminderEditor {

    /** Repeat choices: {unit, interval}. */
    static final String[][] REPEATS = {{Recurrence.NONE, "1"}, {Recurrence.DAY, "1"}, {Recurrence.WEEK, "1"},
            {Recurrence.WEEK, "2"}, {Recurrence.MONTH, "1"}, {Recurrence.MONTH, "3"}, {Recurrence.MONTH, "6"},
            {Recurrence.YEAR, "1"}};
    static final int[] REPEAT_LABELS = {R.string.repeat_once, R.string.repeat_daily, R.string.repeat_weekly,
            R.string.repeat_fortnightly, R.string.repeat_monthly, R.string.repeat_quarterly,
            R.string.repeat_half_yearly, R.string.repeat_yearly};

    /** Alert choices, in days before the date. */
    static final int[] ALERT_DAYS = {0, 1, 2, 3, 7, 14, 30, 60, 90, 180};
    static final int[] ALERT_LABELS = {R.string.alert_same_day, R.string.alert_1_day, R.string.alert_2_days,
            R.string.alert_3_days, R.string.alert_1_week, R.string.alert_2_weeks, R.string.alert_30_days,
            R.string.alert_60_days, R.string.alert_3_months, R.string.alert_6_months};

    private ReminderEditor() {
    }

    static int repeatIndex(@NonNull Reminder r) {
        for (int i = 0; i < REPEATS.length; i++) {
            if (REPEATS[i][0].equals(r.repeatUnit) && Integer.parseInt(REPEATS[i][1]) == r.repeatInterval) {
                return i;
            }
        }
        return Recurrence.NONE.equals(r.repeatUnit) ? 0 : -1;
    }

    /** "Repeats every 3 months", or "" for a one-off. */
    static String repeatText(Context context, Reminder r) {
        int i = repeatIndex(r);
        if (i == 0) {
            return "";
        }
        return i > 0 ? context.getString(REPEAT_LABELS[i])
                : context.getString(R.string.repeat_custom, r.repeatInterval);
    }

    static String alertLabel(Context context, int days) {
        for (int i = 0; i < ALERT_DAYS.length; i++) {
            if (ALERT_DAYS[i] == days) {
                return context.getString(ALERT_LABELS[i]);
            }
        }
        return context.getResources().getQuantityString(R.plurals.alert_days_before, days, days);
    }

    /** The early reminders offered for a reminder: its own days before (other than "on the day"). */
    static String earlyDaysOf(@NonNull Reminder r) {
        List<Integer> early = new ArrayList<>();
        for (int d : Recurrence.parseAlertDays(r.alertDays)) {
            if (d > 0) {
                early.add(d);
            }
        }
        return Recurrence.formatAlertDays(early);
    }

    /** "about 6 months, about 3 months and 30 days before" */
    static String earlyText(Context context, String earlyDays) {
        List<Integer> days = new ArrayList<>(Recurrence.parseAlertDays(earlyDays));
        java.util.Collections.sort(days, java.util.Collections.reverseOrder());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < days.size(); i++) {
            String label = alertLabel(context, days.get(i));
            sb.append(i == 0 ? "" : i == days.size() - 1 ? context.getString(R.string.reminder_early_and) : ", ").append(label);
        }
        return sb.toString();
    }

    /** A sensible, visible starting time for a new reminder: the next full hour today, else 9:00. */
    static String defaultTime(String date) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        if (date.equals(DataSetup.today())) {
            int hour = c.get(java.util.Calendar.HOUR_OF_DAY);
            return hour < 23 ? String.format(Locale.US, "%02d:00", hour + 1) : "23:59";
        }
        return "09:00";
    }

    /** For editing: the reminder's own early reminders (if any) are offered again. */
    static AlertDialog show(@NonNull Context context, @NonNull Reminder r, @Nullable List<FamilyMember> members) {
        return show(context, r, members, earlyDaysOf(r));
    }

    /**
     * Shows the form. {@code r} is a saved reminder (edit) or a new one (id 0) from a template or
     * blank; nothing is saved until Save. "Date" + "When to remind me" is exactly when the
     * notification comes. {@code offeredEarly} ("180,90,30") are early reminders the checkbox offers
     * (at the same time of day), or empty for none.
     */
    static AlertDialog show(@NonNull Context context, @NonNull Reminder r, @Nullable List<FamilyMember> members,
                            @NonNull String offeredEarly) {
        boolean isNew = r.id == 0;
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_reminder, null);
        TextInputLayout titleLayout = view.findViewById(R.id.reminderTitleLayout);
        TextInputEditText title = view.findViewById(R.id.reminderTitleInput);
        TextInputEditText date = view.findViewById(R.id.reminderDate);
        TextInputLayout timeLayout = view.findViewById(R.id.reminderTimeLayout);
        TextInputEditText time = view.findViewById(R.id.reminderTime);
        MaterialAutoCompleteTextView repeat = view.findViewById(R.id.reminderRepeat);
        MaterialAutoCompleteTextView who = view.findViewById(R.id.reminderMember);
        MaterialSwitch notify = view.findViewById(R.id.reminderNotify);
        TextView summary = view.findViewById(R.id.reminderAlertSummary);
        android.widget.CheckBox early = view.findViewById(R.id.reminderEarly);
        Button moreOptions = view.findViewById(R.id.reminderMoreOptions);
        View advanced = view.findViewById(R.id.reminderAdvanced);
        MaterialAutoCompleteTextView area = view.findViewById(R.id.reminderArea);
        TextInputEditText note = view.findViewById(R.id.reminderNote);

        title.setText(r.title);
        title.setSelection(title.length());
        Members.attachPicker(who, members, r.memberId);
        note.setText(r.notes);

        // Date and "When to remind me": together, exactly when the notification comes.
        final String[] day = {r.dueDate};
        final String[] when = {r.dueTime != null ? r.dueTime
                : r.alertTime != null ? r.alertTime
                : isNew ? defaultTime(r.dueDate) : ReminderSettings.effectiveAlertTime(context, r)};
        final String originalDay = r.dueDate, originalTime = when[0];
        final Runnable[] refresh = new Runnable[1];
        date.setText(RoutineEditor.formatDay(context, day[0]));
        date.setOnClickListener(v -> {
            Recurrence.Day d = Recurrence.Day.parse(day[0]);
            new DatePickerDialog(context, (picker, y, m, dd) -> {
                day[0] = new Recurrence.Day(y, m + 1, dd).toString();
                date.setText(RoutineEditor.formatDay(context, day[0]));
                refresh[0].run();
            }, d.year, d.month - 1, d.day).show();
        });
        time.setText(when[0] == null ? "" : RoutineEditor.formatTime(context, when[0]));
        time.setOnClickListener(v -> {
            int[] t = when[0] == null ? Recurrence.parseTime(defaultTime(day[0])) : Recurrence.parseTime(when[0]);
            new TimePickerDialog(context, (picker, h, m) -> {
                when[0] = String.format(Locale.US, "%02d:%02d", h, m);
                time.setText(RoutineEditor.formatTime(context, when[0]));
                timeLayout.setError(null);
                refresh[0].run();
            }, t[0], t[1], DateFormat.is24HourFormat(context)).show();
        });
        time.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (s.length() == 0) {
                    when[0] = null; // cleared with ✕: "All day" (only without a notification)
                    refresh[0].run();
                }
            }
        });

        // Repeat (an unusual repeat from an older version is kept unless changed)
        String[] repeatLabels = new String[REPEATS.length];
        for (int i = 0; i < REPEATS.length; i++) {
            repeatLabels[i] = context.getString(REPEAT_LABELS[i]);
        }
        repeat.setSimpleItems(repeatLabels);
        boolean customRepeat = repeatIndex(r) < 0;
        final boolean[] repeatChanged = {false};
        final int[] repeatIndex = {Math.max(0, repeatIndex(r))};
        repeat.setText(customRepeat ? repeatText(context, r) : repeatLabels[repeatIndex[0]], false);
        repeat.setOnItemClickListener((p, v, position, id) -> {
            repeatIndex[0] = position;
            repeatChanged[0] = true;
        });

        // Send me a reminder, and (for renewals) early reminders at the same time of day
        notify.setChecked(!r.alertDays.isEmpty());
        boolean offersEarly = !offeredEarly.isEmpty();
        early.setVisibility(offersEarly ? View.VISIBLE : View.GONE);
        if (offersEarly) {
            early.setText(context.getString(R.string.reminder_early, earlyText(context, offeredEarly)));
            boolean on = false;
            for (int d : Recurrence.parseAlertDays(r.alertDays)) {
                on |= d > 0;
            }
            early.setChecked(on);
        }
        refresh[0] = () -> {
            boolean n = notify.isChecked();
            early.setEnabled(n);
            if (!n) {
                summary.setText(R.string.reminder_no_alerts);
            } else if (when[0] == null) {
                summary.setText(R.string.reminder_choose_time);
            } else {
                summary.setText(context.getString(R.string.reminder_alert_at,
                        RoutineEditor.formatDay(context, day[0]), RoutineEditor.formatTime(context, when[0])));
            }
        };
        notify.setOnCheckedChangeListener((b, on) -> {
            if (on && when[0] == null) {
                when[0] = defaultTime(day[0]);
                time.setText(RoutineEditor.formatTime(context, when[0]));
            }
            refresh[0].run();
        });
        refresh[0].run();

        // Kind (area)
        String[] areaLabels = new String[ReminderTemplates.AREAS.size()];
        for (int i = 0; i < areaLabels.length; i++) {
            areaLabels[i] = context.getString(ReminderTemplates.AREAS.get(i).name);
        }
        area.setSimpleItems(areaLabels);
        final int[] areaIndex = {ReminderTemplates.AREAS.indexOf(ReminderTemplates.area(ReminderTemplates.areaOf(r)))};
        area.setText(areaLabels[areaIndex[0]], false);
        area.setOnItemClickListener((p, v, position, id) -> areaIndex[0] = position);

        moreOptions.setOnClickListener(v -> {
            boolean show = advanced.getVisibility() != View.VISIBLE;
            advanced.setVisibility(show ? View.VISIBLE : View.GONE);
            moreOptions.setText(show ? R.string.reminder_fewer_options : R.string.reminder_more_options);
        });

        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
                .setTitle(isNew ? R.string.reminder_add_title : R.string.reminder_edit_title)
                .setView(view)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String text = Dialogs.text(title);
            if (text.isEmpty()) {
                titleLayout.setError(context.getString(R.string.error_required));
                return;
            }
            boolean n = notify.isChecked();
            if (n && when[0] == null) {
                timeLayout.setError(context.getString(R.string.reminder_choose_time));
                return;
            }
            // A notification time that has already passed would never ring: say so instead of
            // saving silently (unchanged older reminders can still be saved as they are).
            boolean changed = isNew || !day[0].equals(originalDay) || !java.util.Objects.equals(when[0], originalTime);
            if (n && changed && Recurrence.alertMoment(Recurrence.Day.parse(day[0]), 0, when[0],
                    java.util.TimeZone.getDefault()) <= System.currentTimeMillis()) {
                timeLayout.setError(context.getString(R.string.reminder_time_passed));
                return;
            }
            if (text.length() > Reminder.MAX_TITLE_LENGTH) {
                text = text.substring(0, Reminder.MAX_TITLE_LENGTH);
            }
            String noteText = Dialogs.text(note);
            r.title = text;
            r.notes = noteText.isEmpty() ? null : noteText;
            if (!day[0].equals(r.dueDate) || isNew) {
                r.dueDate = day[0];
                Recurrence.Day chosenDay = Recurrence.Day.parse(day[0]);
                r.anchorDay = chosenDay == null ? 0 : chosenDay.day;
            }
            r.dueTime = when[0];
            if (!customRepeat || repeatChanged[0]) {
                r.repeatUnit = REPEATS[repeatIndex[0]][0];
                r.repeatInterval = Integer.parseInt(REPEATS[repeatIndex[0]][1]);
            }
            r.memberId = Members.selected(who);
            // The notification comes at exactly the chosen date and time (plus any early reminders,
            // at the same time of day).
            List<Integer> days = new ArrayList<>();
            if (n) {
                days.add(0);
                if (offersEarly && early.isChecked()) {
                    days.addAll(Recurrence.parseAlertDays(offeredEarly));
                }
            }
            r.alertDays = Recurrence.formatAlertDays(days);
            r.alertTime = n ? when[0] : null;
            r.category = ReminderTemplates.AREAS.get(areaIndex[0]).key;
            Runnable save = () -> {
                Context app = context.getApplicationContext();
                AppDatabase.write(() -> Reminders.save(app, r));
                if (!r.alertDays.isEmpty() && !ReminderSettings.alertsEnabled(context)) {
                    Toast.makeText(context, R.string.reminder_alerts_off_hint, Toast.LENGTH_LONG).show();
                }
                dialog.dismiss();
            };
            if (Reminders.looksLikeIdNumber(r.title) || Reminders.looksLikeIdNumber(r.notes)) {
                new MaterialAlertDialogBuilder(context)
                        .setTitle(R.string.reminder_number_title)
                        .setMessage(R.string.reminder_number_message)
                        .setPositiveButton(R.string.reminder_number_edit, null)
                        .setNegativeButton(R.string.reminder_number_save, (x, w) -> save.run())
                        .show();
            } else {
                save.run();
            }
        }));
        Dialogs.showWithKeyboard(dialog);
        return dialog;
    }
}
