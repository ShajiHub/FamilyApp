package com.shajitha.familyapp;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.format.DateFormat;
import android.view.View;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;

import com.google.android.material.materialswitch.MaterialSwitch;
import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.reminders.Notifications;
import com.shajitha.familyapp.reminders.ReminderSettings;
import com.shajitha.familyapp.reminders.Reminders;
import com.shajitha.familyapp.reminders.TimerAlarm;


/**
 * Settings for alerts. Notification permission is only asked for when the family turns alerts on;
 * "Alarms & reminders" is only suggested for exact Timer alerts.
 */
public class SettingsActivity extends BaseActivity {

    private MaterialSwitch alerts, lockDetails, timerAlerts;
    /** Which switch asked for the notification permission. */
    private MaterialSwitch waitingForPermission;

    private final ActivityResultLauncher<String> notificationPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                MaterialSwitch which = waitingForPermission;
                waitingForPermission = null;
                if (which != null) {
                    apply(which, Boolean.TRUE.equals(granted) && Notifications.allowed(this));
                }
                refresh();
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);
        Notifications.ensureChannels(this);

        alerts = setUpSwitch(R.id.settingAlerts, R.string.settings_alerts, R.string.settings_alerts_summary);
        lockDetails = setUpSwitch(R.id.settingLockDetails, R.string.settings_lock_details, R.string.settings_lock_details_summary);
        timerAlerts = setUpSwitch(R.id.settingTimerAlerts, R.string.settings_timer_alerts, R.string.settings_timer_alerts_summary);

        alerts.setChecked(ReminderSettings.alertsEnabled(this));
        lockDetails.setChecked(ReminderSettings.lockScreenDetails(this));
        timerAlerts.setChecked(ReminderSettings.timerAlerts(this));

        alerts.setOnCheckedChangeListener((b, on) -> onSwitch(alerts, on));
        timerAlerts.setOnCheckedChangeListener((b, on) -> onSwitch(timerAlerts, on));
        lockDetails.setOnCheckedChangeListener((b, on) -> ReminderSettings.setLockScreenDetails(this, on));

        // Gentle, optional sounds
        MaterialSwitch timerSound = setUpSwitch(R.id.settingTimerSound, R.string.settings_timer_sound, R.string.settings_timer_sound_summary);
        MaterialSwitch reminderSound = setUpSwitch(R.id.settingReminderSound, R.string.settings_reminder_sound, R.string.settings_reminder_sound_summary);
        timerSound.setChecked(ReminderSettings.timerSound(this));
        reminderSound.setChecked(ReminderSettings.reminderSound(this));
        timerSound.setOnCheckedChangeListener((b, on) -> ReminderSettings.setTimerSound(this, on));
        // Optional voice: off unless switched on here.
        MaterialSwitch timerVoice = setUpSwitch(R.id.settingTimerVoice, R.string.settings_timer_voice, R.string.settings_timer_voice_summary);
        timerVoice.setChecked(ReminderSettings.timerVoice(this));
        timerVoice.setOnCheckedChangeListener((b, on) -> ReminderSettings.setTimerVoice(this, on));
        findViewById(R.id.previewVoice).setOnClickListener(v -> com.shajitha.familyapp.timer.TimerVoice.preview(this, available -> {
            if (!available && !isFinishing()) {
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setMessage(R.string.settings_voice_unavailable)
                        .setPositiveButton(R.string.timer_notice_ok, null)
                        .show();
            }
        }));
        reminderSound.setOnCheckedChangeListener((b, on) -> ReminderSettings.setReminderSound(this, on));
        findViewById(R.id.previewChime).setOnClickListener(v -> com.shajitha.familyapp.reminders.Sounds.playChime(this));

        findViewById(R.id.nextAlertAllow).setOnClickListener(v -> openExactAlarmSettings());
        findViewById(R.id.settingAreas).setOnClickListener(v -> pickAreas());
        findViewById(R.id.exactAllow).setOnClickListener(v -> openExactAlarmSettings());
        findViewById(R.id.openNotificationSettings).setOnClickListener(v -> openNotificationSettings());

        // Debug builds only (never in a release): a real reminder one minute from now.
        if (BuildConfig.DEBUG) {
            findViewById(R.id.developerCard).setVisibility(View.VISIBLE);
            findViewById(R.id.testReminder).setOnClickListener(v -> sendTestReminder());
            findViewById(R.id.deleteTestReminders).setOnClickListener(v -> confirmDeleteTestReminders());
        }
    }

    /**
     * Debug builds only, pressed by the tester: deletes reminders made in Reminders &amp; Renewals and
     * their history (and history left by reminders deleted earlier). Chores, habits and their
     * history, family members, checklists, events, drawings and everything else stay. Never runs
     * on its own and isn't part of any app update.
     */
    private void confirmDeleteTestReminders() {
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_delete_test_title)
                .setMessage(R.string.settings_delete_test_message)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    android.content.Context app = getApplicationContext();
                    AppDatabase.write(() -> {
                        int[] counts = Reminders.deleteFamilyRemindersForTesting(app);
                        runOnUiThread(() -> {
                            android.widget.Toast.makeText(this, getString(R.string.settings_delete_test_done, counts[0], counts[1]),
                                    android.widget.Toast.LENGTH_LONG).show();
                            refresh();
                        });
                    });
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void sendTestReminder() {
        android.content.Context app = getApplicationContext();
        String title = getString(R.string.settings_test_reminder_title);
        AppDatabase.write(() -> {
            com.shajitha.familyapp.data.Reminder r = Reminders.create(title,
                    com.shajitha.familyapp.data.Reminder.TYPE_OTHER,
                    com.shajitha.familyapp.data.DataSetup.today(), null);
            r.alertDays = "0";
            r.snoozedUntil = System.currentTimeMillis() + 60_000L;
            Reminders.save(app, r);
        });
        android.widget.Toast.makeText(this, ReminderSettings.alertsEnabled(this) && Notifications.allowed(this)
                ? R.string.settings_test_reminder_sent : R.string.settings_test_reminder_off, android.widget.Toast.LENGTH_LONG).show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh(); // the person may have changed permissions in Android settings
    }

    private MaterialSwitch setUpSwitch(int rowId, int title, int summary) {
        View row = findViewById(rowId);
        ((TextView) row.findViewById(R.id.settingTitle)).setText(title);
        ((TextView) row.findViewById(R.id.settingSummary)).setText(summary);
        MaterialSwitch sw = row.findViewById(R.id.settingSwitch);
        sw.setContentDescription(getString(title));
        row.setOnClickListener(v -> sw.toggle());
        return sw;
    }

    /** Turning alerts on asks for notification permission first (Android 13+). */
    private void onSwitch(MaterialSwitch sw, boolean on) {
        if (on && !Notifications.allowed(this)) {
            if (Build.VERSION.SDK_INT >= 33) {
                waitingForPermission = sw;
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
                return;
            }
            // Notifications switched off for FamilyApp in Android settings.
            apply(sw, false);
            refresh();
            return;
        }
        apply(sw, on);
        refresh();
    }

    private void apply(MaterialSwitch sw, boolean on) {
        sw.setOnCheckedChangeListener(null);
        sw.setChecked(on);
        sw.setOnCheckedChangeListener((b, checked) -> onSwitch(sw, checked));
        if (sw == alerts) {
            ReminderSettings.setAlertsEnabled(this, on);
            if (on && Build.VERSION.SDK_INT >= 31 && !TimerAlarm.canBeExact(this)) {
                // Android 14+ turns exact alarms off by default: offer on-time reminders once more.
                new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.settings_on_time_title)
                        .setMessage(R.string.settings_on_time_message)
                        .setPositiveButton(R.string.settings_allow_on_time, (d, w) -> openExactAlarmSettings())
                        .setNegativeButton(R.string.settings_not_now, null)
                        .show();
            }
            rescheduleReminders(); // off: the alarm is cancelled, so the phone isn't woken for nothing
        } else if (sw == timerAlerts) {
            ReminderSettings.setTimerAlerts(this, on);
            // Set or cancel the timers' one alarm to match (only ever changed here, by the family).
            com.shajitha.familyapp.timer.TimerAlarms.update(this);
        }
    }

    private void rescheduleReminders() {
        android.content.Context app = getApplicationContext();
        AppDatabase.write(() -> Reminders.rescheduleAll(app));
    }

    private void refresh() {
        ((TextView) findViewById(R.id.nextAlertValue)).setText(nextAlertText());
        findViewById(R.id.nextAlertAllow).setVisibility(Build.VERSION.SDK_INT >= 31 && alerts.isChecked()
                && !TimerAlarm.canBeExact(this) ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.settingAreasValue)).setText(areasText());
        boolean blocked = (alerts.isChecked() || timerAlerts.isChecked() || Build.VERSION.SDK_INT < 33)
                && !Notifications.allowed(this);
        findViewById(R.id.notificationsBlocked).setVisibility(blocked ? View.VISIBLE : View.GONE);
        boolean exact = TimerAlarm.canBeExact(this);
        ((TextView) findViewById(R.id.exactStatus)).setText(exact ? R.string.settings_exact_on : R.string.settings_exact_off);
        findViewById(R.id.exactAllow).setVisibility(!exact && Build.VERSION.SDK_INT >= 31 ? View.VISIBLE : View.GONE);
    }

    /** Turn alerts on or off for whole areas (Documents, Bills, Pets, ...). Reminders themselves stay. */
    void pickAreas() {
        java.util.List<com.shajitha.familyapp.reminders.ReminderTemplates.Area> areas =
                com.shajitha.familyapp.reminders.ReminderTemplates.AREAS;
        java.util.Set<String> quiet = ReminderSettings.quietAreas(this);
        String[] names = new String[areas.size()];
        boolean[] on = new boolean[areas.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = getString(areas.get(i).name);
            on[i] = !quiet.contains(areas.get(i).key);
        }
        new com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_areas_title)
                .setMultiChoiceItems(names, on, (d, which, checked) -> on[which] = checked)
                .setPositiveButton(R.string.save, (d, w) -> {
                    java.util.Set<String> off = new java.util.HashSet<>();
                    for (int i = 0; i < on.length; i++) {
                        if (!on[i]) {
                            off.add(areas.get(i).key);
                        }
                    }
                    ReminderSettings.setQuietAreas(this, off);
                    rescheduleReminders();
                    refresh();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    /** "All areas can send alerts" or "Alerts off for: Bills & budget, Pet care". */
    String areasText() {
        java.util.Set<String> quiet = ReminderSettings.quietAreas(this);
        StringBuilder sb = new StringBuilder();
        for (com.shajitha.familyapp.reminders.ReminderTemplates.Area a : com.shajitha.familyapp.reminders.ReminderTemplates.AREAS) {
            if (quiet.contains(a.key)) {
                sb.append(sb.length() == 0 ? "" : ", ").append(getString(a.name));
            }
        }
        return sb.length() == 0 ? getString(R.string.settings_areas_all_on) : getString(R.string.settings_areas_some_off, sb);
    }

    /** "Tue, Dec 2, 3:05 PM · on time" / "… · may be a few minutes late" / "None waiting". */
    String nextAlertText() {
        if (!alerts.isChecked()) {
            return getString(R.string.settings_next_alerts_off);
        }
        long at = com.shajitha.familyapp.reminders.ReminderAlarms.nextAlarm(this);
        if (at < 0) {
            return getString(R.string.settings_next_none);
        }
        java.util.Date d = new java.util.Date(at);
        String when = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(d) + ", "
                + DateFormat.getTimeFormat(this).format(d);
        return getString(R.string.settings_next_value, when, getString(TimerAlarm.canBeExact(this)
                ? R.string.settings_next_on_time : R.string.settings_next_maybe_late));
    }

    private void openExactAlarmSettings() {
        if (Build.VERSION.SDK_INT >= 31) {
            try {
                startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                        Uri.parse("package:" + getPackageName())));
            } catch (ActivityNotFoundException ignored) {
                // Some phones don't have this page; the Timer then uses approximate alerts.
            }
        }
    }

    private void openNotificationSettings() {
        Intent intent;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        } else {
            intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()));
        }
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException ignored) {
            // nothing else to offer
        }
    }
}
