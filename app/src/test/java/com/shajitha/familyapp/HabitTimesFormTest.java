package com.shajitha.familyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.TimePickerDialog;
import android.content.Context;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.EditText;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.work.Configuration;
import androidx.work.testing.SynchronousExecutor;
import androidx.work.testing.WorkManagerTestInitHelper;

import com.google.android.material.chip.Chip;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.data.DataSetup;
import com.shajitha.familyapp.data.FamilyDao;
import com.shajitha.familyapp.data.Recurrence;
import com.shajitha.familyapp.data.Reminder;
import com.shajitha.familyapp.reminders.Reminders;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.shadows.ShadowDialog;

import java.util.ArrayList;
import java.util.List;

/** The habit form: reminders off by default; several times a day added, changed and removed. */
@RunWith(AndroidJUnit4.class)
public class HabitTimesFormTest {

    private Context context;
    private FamilyDao dao;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        AppDatabase.useDirectExecutorsForTests();
        AppDatabase.resetForTests();
        dao = AppDatabase.get(context).dao();
        WorkManagerTestInitHelper.initializeTestWorkManager(context, new Configuration.Builder()
                .setMinimumLoggingLevel(Log.ERROR).setExecutor(new SynchronousExecutor()).build());
    }

    @After
    public void tearDown() {
        AppDatabase.resetForTests();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static List<String> chips(AlertDialog d) {
        ChipGroup g = d.findViewById(R.id.routineTimes);
        List<String> t = new ArrayList<>();
        for (int i = 0; i < g.getChildCount(); i++) {
            t.add(((Chip) g.getChildAt(i)).getText().toString());
        }
        return t;
    }

    private static void pick(String hhmm) {
        idle();
        TimePickerDialog tp = (TimePickerDialog) ShadowDialog.getLatestDialog();
        int[] t = Recurrence.parseTime(hhmm);
        tp.updateTime(t[0], t[1]);
        tp.getButton(TimePickerDialog.BUTTON_POSITIVE).performClick();
        idle();
    }

    @Test
    public void addAHabitWithThreeReminderTimes() {
        try (ActivityScenario<HabitsActivity> s = ActivityScenario.launch(HabitsActivity.class)) {
            s.onActivity(a -> {
                idle();
                AlertDialog d = RoutineEditor.show(a, Reminder.TYPE_HABIT, null, "Drink water", null);
                idle();
                MaterialSwitch remind = d.findViewById(R.id.routineRemind);
                assertFalse("notifications are never on by themselves", remind.isChecked());
                assertEquals(View.GONE, d.findViewById(R.id.routineTimesBox).getVisibility());
                assertEquals("habits use the list of times, not one time field", View.GONE,
                        d.findViewById(R.id.routineTimeLayout).getVisibility());
                remind.setChecked(true);
                assertEquals(View.VISIBLE, d.findViewById(R.id.routineTimesBox).getVisibility());
                assertEquals(1, chips(d).size());
                // Change the first time to 9:00, then add 12:00 and 15:00.
                ((ChipGroup) d.findViewById(R.id.routineTimes)).getChildAt(0).performClick();
                pick("09:00");
                d.findViewById(R.id.routineAddTime).performClick();
                pick("15:00");
                d.findViewById(R.id.routineAddTime).performClick();
                pick("12:00");
                d.findViewById(R.id.routineAddTime).performClick();
                pick("12:00"); // the same time twice is ignored
                assertEquals(List.of(RoutineEditor.formatTime(a, "09:00"), RoutineEditor.formatTime(a, "12:00"),
                        RoutineEditor.formatTime(a, "15:00")), chips(d));
                d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
            });
        }
        Reminder water = dao.remindersOfTypeNow(Reminder.TYPE_HABIT).get(0);
        assertEquals("09:00,12:00,15:00", water.alertTime);
        assertEquals("0", water.alertDays);
        assertEquals(Recurrence.DAY, water.repeatUnit);
    }

    @Test
    public void removeATimeOrSwitchOffKeepsTheHabitAndItsHistory() {
        Reminder r = Reminders.create("Drink water", Reminder.TYPE_HABIT, DataSetup.today(), null);
        r.repeatUnit = Recurrence.DAY;
        r.alertDays = "0";
        r.alertTime = "09:00,12:00,15:00";
        long id = Reminders.save(context, r);
        Reminders.checkIn(context, id, DataSetup.today());
        try (ActivityScenario<HabitsActivity> s = ActivityScenario.launch(HabitsActivity.class)) {
            s.onActivity(a -> {
                idle();
                AlertDialog d = RoutineEditor.show(a, Reminder.TYPE_HABIT, dao.reminderNow(id), null, null);
                idle();
                ChipGroup g = d.findViewById(R.id.routineTimes);
                assertEquals(3, g.getChildCount());
                ((Chip) g.getChildAt(1)).performCloseIconClick(); // remove 12:00
                idle();
                assertEquals(List.of(RoutineEditor.formatTime(a, "09:00"), RoutineEditor.formatTime(a, "15:00")), chips(d));
                d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
                assertEquals("09:00,15:00", dao.reminderNow(id).alertTime);

                AlertDialog off = RoutineEditor.show(a, Reminder.TYPE_HABIT, dao.reminderNow(id), null, null);
                idle();
                ((MaterialSwitch) off.findViewById(R.id.routineRemind)).setChecked(false);
                off.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
            });
        }
        Reminder after = dao.reminderNow(id);
        assertEquals("", after.alertDays);
        assertNull(after.alertTime);
        assertEquals("history kept", 1, dao.historyNow(id).size());
        assertEquals("Drink water", after.title);
    }

    @Test
    public void theLastTimeCanNotBeRemoved() {
        try (ActivityScenario<HabitsActivity> s = ActivityScenario.launch(HabitsActivity.class)) {
            s.onActivity(a -> {
                idle();
                AlertDialog d = RoutineEditor.show(a, Reminder.TYPE_HABIT, null, "Stretch", null);
                ((MaterialSwitch) d.findViewById(R.id.routineRemind)).setChecked(true);
                Chip only = (Chip) ((ChipGroup) d.findViewById(R.id.routineTimes)).getChildAt(0);
                assertFalse(only.isCloseIconVisible());
                assertTrue(d.isShowing());
                ((EditText) d.findViewById(R.id.routineTitleInput)).setText("Stretch");
            });
        }
    }
}
