package com.shajitha.familyapp;

import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import android.widget.PopupMenu;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.data.DataSetup;
import com.shajitha.familyapp.data.FamilyDao;
import com.shajitha.familyapp.data.FamilyMember;
import com.shajitha.familyapp.data.Recurrence;
import com.shajitha.familyapp.data.Reminder;
import com.shajitha.familyapp.data.ReminderHistory;
import com.shajitha.familyapp.reminders.ReminderTemplates;
import com.shajitha.familyapp.reminders.Reminders;

import java.util.ArrayList;
import java.util.List;

/**
 * Reminders &amp; Renewals: one simple screen for every kind of family reminder (documents, library,
 * appointments, home, school, bills, ...). Areas are only filters; all reminders use the same engine.
 * Wording stays gentle: a date that has passed is "Whenever you're ready", never "failed" or "missed".
 */
public class RemindersActivity extends BaseActivity {

    /** Optional: open with one area selected (for example LIBRARY). */
    public static final String EXTRA_AREA = "area";
    /** Open as the "Due now" list (from a reminder notification): everything due, by date and time. */
    public static final String EXTRA_DUE = "due";
    /** Open "Due now" with this reminder's Reschedule editor (a notification's Reschedule button). */
    public static final String EXTRA_RESCHEDULE_ID = "reschedule_id";
    private static final String STATE_RESCHEDULE_SHOWN = "reschedule_shown";
    static final String ALL = "ALL";
    /** How far ahead "Coming up" looks. */
    static final int COMING_UP_DAYS = 30;

    private FamilyDao dao;
    private List<Reminder> reminders = new ArrayList<>();
    private List<FamilyMember> members = new ArrayList<>();
    private String filter = ALL;
    private boolean showAll;
    /** "Due now" mode: every reminder due today or earlier, including chores and habits. */
    private boolean dueMode;
    private boolean rescheduleShown;
    private final RemindersAdapter adapter = new RemindersAdapter();

    public static Intent intent(Context context, @Nullable String area) {
        Intent i = new Intent(context, RemindersActivity.class);
        if (area != null) {
            i.putExtra(EXTRA_AREA, area);
        }
        return i;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_list_screen);
        dao = AppDatabase.get(this).dao();
        String area = getIntent().getStringExtra(EXTRA_AREA);
        if (ReminderTemplates.isArea(area)) {
            filter = area;
            setTitle(ReminderTemplates.area(area).name);
        }
        if (savedInstanceState != null) {
            filter = savedInstanceState.getString("filter", filter);
            showAll = savedInstanceState.getBoolean("showAll");
        }
        RecyclerView list = findViewById(R.id.screenList);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);

        dueMode = getIntent().getBooleanExtra(EXTRA_DUE, false);
        if (dueMode) {
            setTitle(R.string.due_title);
        }
        // From a notification's Reschedule button: open that reminder's editor straight away (once;
        // not again after a rotation).
        long rescheduleId = getIntent().getLongExtra(EXTRA_RESCHEDULE_ID, -1);
        if (rescheduleId > 0 && (savedInstanceState == null || !savedInstanceState.getBoolean(STATE_RESCHEDULE_SHOWN))) {
            rescheduleShown = true;
            AppDatabase.write(() -> {
                Reminder target = dao.reminderNow(rescheduleId);
                runOnUiThread(() -> {
                    if (target != null && !isFinishing()) {
                        showReschedule(target);
                    }
                });
            });
        } else if (savedInstanceState != null) {
            rescheduleShown = savedInstanceState.getBoolean(STATE_RESCHEDULE_SHOWN);
        }
        (dueMode ? dao.dueReminders(DataSetup.today()) : dao.familyReminders()).observe(this, all -> {
            reminders = all;
            adapter.rebuild();
        });
        dao.allMembers().observe(this, all -> {
            members = all;
            adapter.rebuild();
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("filter", filter);
        outState.putBoolean("showAll", showAll);
        outState.putBoolean(STATE_RESCHEDULE_SHOWN, rescheduleShown);
    }

    // ---------- Adding ----------

    /** Add: choose an area (unless one is selected), then a template or a blank reminder. */
    void add() {
        if (ALL.equals(filter)) {
            String[] names = new String[ReminderTemplates.AREAS.size()];
            for (int i = 0; i < names.length; i++) {
                names[i] = getString(ReminderTemplates.AREAS.get(i).name);
            }
            new MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.reminders_choose_area)
                    .setItems(names, (d, which) -> chooseTemplate(ReminderTemplates.AREAS.get(which)))
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        } else {
            chooseTemplate(ReminderTemplates.area(filter));
        }
    }

    void chooseTemplate(ReminderTemplates.Area area) {
        List<ReminderTemplates.Template> templates = area.templates(this);
        if (templates.isEmpty()) {
            edit(blank(area.key));
            return;
        }
        String[] names = new String[templates.size() + 1];
        names[0] = getString(R.string.reminders_blank);
        for (int i = 0; i < templates.size(); i++) {
            names[i + 1] = templates.get(i).title;
        }
        MaterialAlertDialogBuilder b = new MaterialAlertDialogBuilder(this)
                .setTitle(area.name)
                .setItems(names, (d, which) -> {
                    if (which == 0) {
                        edit(blank(area.key));
                    } else {
                        ReminderTemplates.Template t = templates.get(which - 1);
                        ReminderEditor.show(this, t.newReminder(DataSetup.today()), members, t.earlyDays());
                    }
                })
                .setNegativeButton(R.string.cancel, null);
        b.show();
    }

    private static Reminder blank(String area) {
        Reminder r = Reminders.create("", Reminder.TYPE_OTHER, DataSetup.today(), null);
        r.category = area;
        r.alertDays = "0"; // notify at the chosen date and time
        return r;
    }

    void edit(Reminder r) {
        ReminderEditor.show(this, r, members);
    }

    // ---------- Actions ----------

    private void run(Reminder r, String action) {
        Context app = getApplicationContext();
        long id = r.id;
        switch (action) {
            case "done":
                AppDatabase.write(() -> Reminders.complete(app, id));
                break;
            case "later":
                AppDatabase.write(() -> Reminders.postponeToTomorrow(app, id));
                android.widget.Toast.makeText(this, R.string.reminders_later_done, android.widget.Toast.LENGTH_SHORT).show();
                break;
            case "archive":
                AppDatabase.write(() -> Reminders.archive(app, id));
                break;
            case "restore":
                AppDatabase.write(() -> Reminders.restore(app, id));
                break;
            default:
                break;
        }
    }

    /** Asks for a date (starting from the current one), then runs {@code onDate}. */
    private void pickDate(Reminder r, int title, OnDate onDate) {
        Recurrence.Day d = Recurrence.Day.parse(r.dueDate);
        if (d == null) {
            d = Recurrence.Day.parse(DataSetup.today());
        }
        DatePickerDialog picker = new DatePickerDialog(this, (p, y, m, dd) ->
                onDate.onDate(new Recurrence.Day(y, m + 1, dd).toString()), d.year, d.month - 1, d.day);
        picker.setTitle(title);
        picker.show();
    }

    interface OnDate {
        void onDate(String yyyyMmDd);
    }

    /** "Renewed": asks for the confirmed new date; the old one stays in the history. */
    void renewed(Reminder r) {
        Context app = getApplicationContext();
        long id = r.id;
        pickDate(r, Reminder.TYPE_LIBRARY.equals(r.type) ? R.string.reminders_new_return_date : R.string.reminders_new_expiry_date,
                day -> AppDatabase.write(() -> Reminders.renew(app, id, day)));
    }

    /**
     * "Reschedule" (from Due now, the ⋮ menu or a notification): opens this one reminder's date and
     * "When to remind me", filled in. Save changes only this reminder (a repeating one moves just
     * this date and keeps its pattern; its history stays) and starts its snooze count again; the
     * screen stays where it was. Cancel changes nothing.
     */
    AlertDialog showReschedule(Reminder r) {
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_reschedule, null);
        ((TextView) view.findViewById(R.id.rescheduleTitle)).setText(r.title);
        com.google.android.material.textfield.TextInputEditText date = view.findViewById(R.id.rescheduleDate);
        com.google.android.material.textfield.TextInputEditText time = view.findViewById(R.id.rescheduleTime);
        com.google.android.material.textfield.TextInputLayout timeLayout = view.findViewById(R.id.rescheduleTimeLayout);
        final String[] day = {r.dueDate};
        final String[] when = {r.dueTime != null ? r.dueTime
                : r.alertTime != null ? r.alertTime : com.shajitha.familyapp.reminders.ReminderSettings.effectiveAlertTime(this, r)};
        date.setText(RoutineEditor.formatDay(this, day[0]));
        time.setText(RoutineEditor.formatTime(this, when[0]));
        date.setOnClickListener(v -> {
            Recurrence.Day d = Recurrence.Day.parse(day[0]);
            if (d == null) {
                d = Recurrence.Day.parse(DataSetup.today());
            }
            new DatePickerDialog(this, (p, y, m, dd) -> {
                day[0] = new Recurrence.Day(y, m + 1, dd).toString();
                date.setText(RoutineEditor.formatDay(this, day[0]));
                timeLayout.setError(null);
            }, d.year, d.month - 1, d.day).show();
        });
        time.setOnClickListener(v -> {
            int[] t = Recurrence.parseTime(when[0]);
            new android.app.TimePickerDialog(this, (p, h, m) -> {
                when[0] = String.format(java.util.Locale.US, "%02d:%02d", h, m);
                time.setText(RoutineEditor.formatTime(this, when[0]));
                timeLayout.setError(null);
            }, t[0], t[1], android.text.format.DateFormat.is24HourFormat(this)).show();
        });
        AlertDialog dialog = new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.reschedule_title)
                .setView(view)
                .setPositiveButton(R.string.save, null)
                .setNegativeButton(R.string.cancel, null) // nothing changes
                .create();
        Context app = getApplicationContext();
        long id = r.id;
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            // A notification time that has passed would never ring: ask for a later one.
            if (!r.alertDays.isEmpty() && Recurrence.alertMoment(Recurrence.Day.parse(day[0]), 0, when[0],
                    java.util.TimeZone.getDefault()) <= System.currentTimeMillis()) {
                timeLayout.setError(getString(R.string.reminder_time_passed));
                return;
            }
            String newDay = day[0], newTime = when[0];
            AppDatabase.write(() -> {
                Reminders.rescheduleTo(app, id, newDay, newTime);
                com.shajitha.familyapp.reminders.Notifications.cancelReminder(app, id);
            });
            android.widget.Toast.makeText(this, getString(R.string.reschedule_done, r.title), android.widget.Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        }));
        dialog.show();
        return dialog;
    }

    /** "Snooze 10 min" (at most 3 times for this date). */
    void snooze(Reminder r) {
        Context app = getApplicationContext();
        long id = r.id;
        AppDatabase.write(() -> Reminders.snooze(app, id));
        android.widget.Toast.makeText(this, R.string.reminders_snoozed, android.widget.Toast.LENGTH_SHORT).show();
    }

    void delete(Reminder r) {
        Context app = getApplicationContext();
        Dialogs.confirmDelete(this, getString(R.string.reminders_delete_title),
                getString(R.string.reminders_delete_message, r.title),
                () -> AppDatabase.write(() -> Reminders.delete(app, r.id)));
    }

    void showHistory(Reminder r) {
        long id = r.id;
        AppDatabase.write(() -> {
            List<ReminderHistory> history = dao.historyNow(id);
            runOnUiThread(() -> {
                if (isFinishing()) {
                    return;
                }
                StringBuilder sb = new StringBuilder();
                for (ReminderHistory h : history) {
                    sb.append("• ").append(RoutineEditor.formatDay(this, h.dueDate)).append('\n');
                }
                new MaterialAlertDialogBuilder(this)
                        .setTitle(getString(R.string.reminders_history_title, r.title))
                        .setMessage(history.isEmpty() ? getString(R.string.reminders_history_empty) : sb.toString().trim())
                        .setPositiveButton(android.R.string.ok, null)
                        .show();
            });
        });
    }

    /** The main button's label: Returned for library books, Renewed for renewals, otherwise Done. */
    static int primaryLabel(Reminder r) {
        if (Reminder.TYPE_HABIT.equals(r.type) && Reminder.STATUS_ACTIVE.equals(r.status)) {
            return R.string.due_done_today;
        }
        if (!Reminder.STATUS_ACTIVE.equals(r.status)) {
            return R.string.reminders_restore;
        }
        if (Reminder.TYPE_LIBRARY.equals(r.type)) {
            return R.string.reminders_returned;
        }
        if (Reminder.TYPE_RENEWAL.equals(r.type)) {
            return R.string.reminders_renewed;
        }
        return R.string.reminders_done;
    }

    private void primary(Reminder r) {
        if (Reminder.TYPE_HABIT.equals(r.type) && Reminder.STATUS_ACTIVE.equals(r.status)) {
            Context app = getApplicationContext();
            String today = DataSetup.today();
            AppDatabase.write(() -> Reminders.checkIn(app, r.id, today)); // a habit: ticked for today
        } else if (!Reminder.STATUS_ACTIVE.equals(r.status)) {
            run(r, "restore");
        } else if (Reminder.TYPE_RENEWAL.equals(r.type)) {
            renewed(r);
        } else {
            run(r, "done");
        }
    }

    private void showMenu(View anchor, Reminder r) {
        PopupMenu popup = new PopupMenu(this, anchor);
        android.view.Menu m = popup.getMenu();
        boolean active = Reminder.STATUS_ACTIVE.equals(r.status);
        if (active) {
            m.add(0, 1, 0, R.string.reminders_later);
            if (!Reminder.TYPE_HABIT.equals(r.type)) {
                m.add(0, 2, 1, R.string.reminders_reschedule);
            }
            if (Reminder.TYPE_LIBRARY.equals(r.type)) {
                m.add(0, 3, 2, R.string.reminders_renewed);
            }
        }
        m.add(0, 4, 3, R.string.edit);
        m.add(0, 5, 4, R.string.reminders_history);
        if (Reminder.STATUS_ARCHIVED.equals(r.status)) {
            m.add(0, 6, 5, R.string.reminders_restore);
        } else {
            m.add(0, 7, 5, R.string.list_archive);
        }
        m.add(0, 8, 6, R.string.delete);
        popup.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    run(r, "later");
                    break;
                case 2:
                    showReschedule(r);
                    break;
                case 3:
                    renewed(r);
                    break;
                case 4:
                    edit(copy(r));
                    break;
                case 5:
                    showHistory(r);
                    break;
                case 6:
                    run(r, "restore");
                    break;
                case 7:
                    run(r, "archive");
                    break;
                default:
                    delete(r);
                    break;
            }
            return true;
        });
        popup.show();
    }

    private static Reminder copy(Reminder r) {
        Reminder c = new Reminder();
        c.id = r.id;
        c.title = r.title;
        c.type = r.type;
        c.memberId = r.memberId;
        c.dueDate = r.dueDate;
        c.dueTime = r.dueTime;
        c.notes = r.notes;
        c.repeatUnit = r.repeatUnit;
        c.repeatInterval = r.repeatInterval;
        c.anchorDay = r.anchorDay;
        c.alertDays = r.alertDays;
        c.alertTime = r.alertTime;
        c.snoozedUntil = r.snoozedUntil;
        c.status = r.status;
        c.completedAt = r.completedAt;
        c.createdAt = r.createdAt;
        c.updatedAt = r.updatedAt;
        c.category = r.category;
        return c;
    }

    // ---------- List ----------

    private boolean matches(Reminder r) {
        return ALL.equals(filter) || ReminderTemplates.areaOf(r).equals(filter);
    }

    private final class RemindersAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private static final int HEADER = 0, SECTION = 1, REMINDER = 2, MORE = 3, DATE = 4;
        private final List<Object> rows = new ArrayList<>();
        private int hiddenCount;
        private boolean empty;

        void rebuild() {
            String today = DataSetup.today();
            if (dueMode) {
                rows.clear();
                rows.add(HEADER);
                addByDate(reminders);
                hiddenCount = 0;
                empty = reminders.isEmpty();
                notifyDataSetChanged();
                return;
            }
            String soon = Recurrence.Day.parse(today).plusDays(COMING_UP_DAYS).toString();
            List<Reminder> ready = new ArrayList<>(), comingUp = new ArrayList<>(), later = new ArrayList<>(),
                    done = new ArrayList<>(), archived = new ArrayList<>();
            for (Reminder r : reminders) {
                if (!matches(r)) {
                    continue;
                }
                if (Reminder.STATUS_ARCHIVED.equals(r.status)) {
                    archived.add(r);
                } else if (Reminder.STATUS_COMPLETED.equals(r.status)) {
                    done.add(r);
                } else if (r.dueDate.compareTo(today) < 0) {
                    ready.add(r);
                } else if (r.dueDate.compareTo(soon) <= 0) {
                    comingUp.add(r);
                } else {
                    later.add(r);
                }
            }
            rows.clear();
            rows.add(HEADER);
            add(R.string.reminders_section_ready, ready);
            add(R.string.reminders_section_coming_up, comingUp);
            add(R.string.reminders_section_later, later);
            hiddenCount = done.size() + archived.size();
            if (hiddenCount > 0) {
                rows.add(MORE);
                if (showAll) {
                    add(R.string.reminders_section_done, done);
                    add(R.string.lists_archived, archived);
                }
            }
            empty = ready.isEmpty() && comingUp.isEmpty() && later.isEmpty() && hiddenCount == 0;
            notifyDataSetChanged();
        }

        private void add(int title, List<Reminder> items) {
            if (!items.isEmpty()) {
                rows.add(getString(title));
                addByDate(items);
            }
        }

        /** A small date heading whenever the date changes; reminders are already in date, then time, order. */
        private void addByDate(List<Reminder> items) {
            String date = null;
            for (Reminder r : items) {
                if (!r.dueDate.equals(date)) {
                    date = r.dueDate;
                    rows.add(new DateHeading(dayLabel(date)));
                }
                rows.add(r);
            }
        }

        @Override
        public int getItemViewType(int position) {
            Object row = rows.get(position);
            if (row instanceof Reminder) {
                return REMINDER;
            }
            if (row instanceof String) {
                return SECTION;
            }
            if (row instanceof DateHeading) {
                return DATE;
            }
            return (Integer) row == MORE ? MORE : HEADER;
        }

        @NonNull
        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            int layout = viewType == REMINDER ? R.layout.item_reminder
                    : viewType == DATE ? R.layout.item_reminder_date
                    : viewType == SECTION ? R.layout.item_section_title
                    : viewType == MORE ? R.layout.item_reminders_more : R.layout.item_reminders_header;
            return new RecyclerView.ViewHolder(LayoutInflater.from(parent.getContext()).inflate(layout, parent, false)) {
            };
        }

        @Override
        public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            View v = holder.itemView;
            Object row = rows.get(position);
            int type = getItemViewType(position);
            if (type == SECTION) {
                ((TextView) v).setText((String) row);
            } else if (type == DATE) {
                ((TextView) v).setText(((DateHeading) row).text);
            } else if (type == REMINDER) {
                bindReminder(v, (Reminder) row);
            } else if (type == MORE) {
                ((Button) v).setText(showAll ? getString(R.string.reminders_hide_done)
                        : getString(R.string.reminders_show_done, hiddenCount));
                v.setOnClickListener(x -> {
                    showAll = !showAll;
                    rebuild();
                });
            } else {
                bindHeader(v);
            }
        }

        private void bindHeader(View v) {
            TextView emptyText = v.findViewById(R.id.remindersEmpty);
            emptyText.setVisibility(empty ? View.VISIBLE : View.GONE);
            if (dueMode) {
                ((TextView) v.findViewById(R.id.remindersIntro)).setText(R.string.due_intro);
                emptyText.setText(R.string.due_empty);
                v.findViewById(R.id.remindersAdd).setVisibility(View.GONE);
                ((View) v.findViewById(R.id.remindersFilter).getParent()).setVisibility(View.GONE);
                v.findViewById(R.id.remindersNote).setVisibility(View.GONE);
                return;
            }
            v.findViewById(R.id.remindersAdd).setOnClickListener(x -> RemindersActivity.this.add());
            ChipGroup chips = v.findViewById(R.id.remindersFilter);
            chips.removeAllViews();
            addChip(chips, ALL, getString(R.string.reminders_filter_all));
            for (ReminderTemplates.Area a : ReminderTemplates.AREAS) {
                addChip(chips, a.key, getString(a.name));
            }
            TextView note = v.findViewById(R.id.remindersNote);
            ReminderTemplates.Area area = ALL.equals(filter) ? null : ReminderTemplates.area(filter);
            note.setVisibility(area == null || area.note == 0 ? View.GONE : View.VISIBLE);
            if (area != null && area.note != 0) {
                note.setText(area.note);
            }
        }

        private void addChip(ChipGroup group, String key, String label) {
            Chip chip = new Chip(RemindersActivity.this, null, com.google.android.material.R.attr.chipStyle);
            chip.setCheckable(true);
            chip.setText(label);
            chip.setId(View.generateViewId());
            chip.setTag(key);
            group.addView(chip);
            if (key.equals(filter)) {
                group.check(chip.getId());
            }
            chip.setOnClickListener(x -> {
                filter = key;
                rebuild();
            });
        }

        private void bindReminder(View v, Reminder r) {
            ((TextView) v.findViewById(R.id.reminderTitle)).setText(r.title);
            ((ImageView) v.findViewById(R.id.reminderIcon)).setImageResource(ReminderTemplates.area(ReminderTemplates.areaOf(r)).icon);
            ((TextView) v.findViewById(R.id.reminderDetails)).setText(details(r));
            Button action = v.findViewById(R.id.reminderAction);
            action.setText(primaryLabel(r));
            action.setContentDescription(getString(primaryLabel(r)) + ": " + r.title);
            action.setOnClickListener(x -> primary(r));
            // "Due now": Snooze 10 min (while snoozes are left) and Reschedule, next to Done.
            boolean active = Reminder.STATUS_ACTIVE.equals(r.status);
            View dueActions = v.findViewById(R.id.reminderDueActions);
            dueActions.setVisibility(dueMode && active ? View.VISIBLE : View.GONE);
            Button snooze = v.findViewById(R.id.reminderSnooze);
            snooze.setVisibility(dueMode && active && Reminders.snoozesLeft(RemindersActivity.this, r) > 0 ? View.VISIBLE : View.GONE);
            snooze.setContentDescription(getString(R.string.reminders_snooze) + ": " + r.title);
            snooze.setOnClickListener(x -> snooze(r));
            Button reschedule = v.findViewById(R.id.reminderReschedule);
            reschedule.setVisibility(Reminder.TYPE_HABIT.equals(r.type) ? View.GONE : View.VISIBLE); // daily, own times
            reschedule.setContentDescription(getString(R.string.reminders_reschedule) + ": " + r.title);
            reschedule.setOnClickListener(x -> showReschedule(r));
            View more = v.findViewById(R.id.reminderMore);
            more.setContentDescription(getString(R.string.list_item_more, r.title));
            more.setOnClickListener(x -> showMenu(more, r));
            v.setOnClickListener(x -> edit(copy(r)));
            v.setAlpha(Reminder.STATUS_ACTIVE.equals(r.status) ? 1f : 0.7f);
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }
    }

    /** A date heading in the list. */
    static final class DateHeading {
        final String text;

        DateHeading(String text) {
            this.text = text;
        }
    }

    /** "Today · Sunday, November 29, 2026", "Tomorrow · …", or (gently) "… · Whenever you're ready". */
    String dayLabel(String yyyyMmDd) {
        String today = DataSetup.today();
        String full;
        try {
            full = java.text.DateFormat.getDateInstance(java.text.DateFormat.FULL)
                    .format(new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(yyyyMmDd));
        } catch (java.text.ParseException e) {
            full = yyyyMmDd;
        }
        if (yyyyMmDd.equals(today)) {
            return getString(R.string.date_header, getString(R.string.date_today), full);
        }
        if (yyyyMmDd.equals(Recurrence.Day.parse(today).plusDays(1).toString())) {
            return getString(R.string.date_header, getString(R.string.date_tomorrow), full);
        }
        if (yyyyMmDd.compareTo(today) < 0) {
            return getString(R.string.date_header, full, getString(R.string.notify_overdue));
        }
        return full;
    }

    /** "9:00 AM · 👧 Mia · Every year" (the date is in the heading above). */
    String details(Reminder r) {
        StringBuilder sb = new StringBuilder();
        sb.append(r.dueTime != null ? RoutineEditor.formatTime(this, r.dueTime) : getString(R.string.event_all_day));
        FamilyMember m = Members.find(members, r.memberId);
        if (m != null) {
            sb.append(" · ").append(Members.label(m));
        }
        if (Reminder.STATUS_COMPLETED.equals(r.status)) {
            sb.append(" · ").append(getString(R.string.reminders_done_label));
        }
        String repeat = ReminderEditor.repeatText(this, r);
        if (!repeat.isEmpty()) {
            sb.append(" · ").append(repeat);
        }
        if (r.alertDays.isEmpty()) {
            sb.append(" · ").append(getString(R.string.reminders_no_alert_short));
        }
        return sb.toString();
    }
}
