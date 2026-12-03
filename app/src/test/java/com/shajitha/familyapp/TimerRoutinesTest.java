package com.shajitha.familyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.AlarmManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.reminders.ReminderSettings;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPopupMenu;

import java.time.Duration;
import java.util.List;

/** Timer → My Routines: add, edit, reorder, delete, start with the existing Timer, and keep them. */
@RunWith(AndroidJUnit4.class)
public class TimerRoutinesTest {

    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        FamAppTimer.clock = android.os.SystemClock::elapsedRealtime;
        AppDatabase.useDirectExecutorsForTests();
        AppDatabase.resetForTests();
        prefs = context.getSharedPreferences(FamAppTimer.PREFS, Context.MODE_PRIVATE);
    }

    @After
    public void tearDown() {
        FamAppTimer.clock = System::currentTimeMillis;
        AppDatabase.resetForTests();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static AlertDialog dialog() {
        idle();
        AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(d);
        return d;
    }

    private static void add(FamAppTimer a, String name, String minutes) {
        a.findViewById(R.id.addRoutine).performClick();
        AlertDialog d = dialog();
        ((EditText) d.findViewById(R.id.routineNameInput)).setText(name);
        ((EditText) d.findViewById(R.id.routineMinutesInput)).setText(minutes);
        d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        idle();
    }

    private static List<String> shownNames(FamAppTimer a) {
        LinearLayout box = a.findViewById(R.id.myRoutines);
        List<String> names = new java.util.ArrayList<>();
        for (int i = 0; i < box.getChildCount(); i++) {
            names.add(((TextView) box.getChildAt(i).findViewById(R.id.routineName)).getText().toString());
        }
        return names;
    }

    private static View row(FamAppTimer a, int i) {
        return ((LinearLayout) a.findViewById(R.id.myRoutines)).getChildAt(i);
    }

    @Test
    public void addEditReorderAndDeleteRoutines() {
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                assertEquals(View.VISIBLE, a.findViewById(R.id.myRoutinesEmpty).getVisibility());
                add(a, "Reading", "20");
                add(a, "Exercise", "15");
                add(a, "Study", "45");
                assertEquals(List.of("Reading", "Exercise", "Study"), shownNames(a));
                assertEquals(View.GONE, a.findViewById(R.id.myRoutinesEmpty).getVisibility());
                assertEquals("20 min", ((TextView) row(a, 0).findViewById(R.id.routineMinutes)).getText().toString());

                // ⋮ offers Edit, Move up/down (where possible) and Delete.
                row(a, 0).findViewById(R.id.routineMore).performClick();
                assertEquals("first: no Move up", 3, ShadowPopupMenu.getLatestPopupMenu().getMenu().size());
                row(a, 1).findViewById(R.id.routineMore).performClick();
                assertEquals(4, ShadowPopupMenu.getLatestPopupMenu().getMenu().size());

                a.moveRoutine(0, 1);
                assertEquals(List.of("Exercise", "Reading", "Study"), shownNames(a));
                a.moveRoutine(2, -1);
                assertEquals(List.of("Exercise", "Study", "Reading"), shownNames(a));

                // Edit: new name and length.
                a.editRoutine(FamAppTimer.loadRoutines(a.getSharedPreferences(FamAppTimer.PREFS, Context.MODE_PRIVATE)).get(0));
                AlertDialog d = dialog();
                assertEquals("Exercise", ((EditText) d.findViewById(R.id.routineNameInput)).getText().toString());
                ((EditText) d.findViewById(R.id.routineNameInput)).setText("Stretching");
                ((EditText) d.findViewById(R.id.routineMinutesInput)).setText("10");
                d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
                assertEquals(List.of("Stretching", "Study", "Reading"), shownNames(a));
                assertEquals("10 min", ((TextView) row(a, 0).findViewById(R.id.routineMinutes)).getText().toString());

                // Delete asks first.
                FamAppTimer.Routine study = FamAppTimer.loadRoutines(prefs).get(1);
                a.deleteRoutine(study);
                dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
                idle();
                assertEquals(3, shownNames(a).size());
                a.deleteRoutine(study);
                dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
                assertEquals(List.of("Stretching", "Reading"), shownNames(a));
            });
        }
    }

    @Test
    public void invalidNamesAndLengthsAreRefused() {
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                String[][] bad = {{"", "20"}, {"Reading", "0"}, {"Reading", "601"}, {"Reading", ""}};
                for (String[] b : bad) {
                    a.findViewById(R.id.addRoutine).performClick();
                    AlertDialog d = dialog();
                    ((EditText) d.findViewById(R.id.routineNameInput)).setText(b[0]);
                    ((EditText) d.findViewById(R.id.routineMinutesInput)).setText(b[1]);
                    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                    idle();
                    assertTrue("refused: " + b[0] + "/" + b[1], d.isShowing());
                    d.dismiss();
                }
                assertTrue(FamAppTimer.loadRoutines(prefs).isEmpty());
            });
        }
    }

    @Test
    public void tappingARoutineStartsTheExistingTimer() {
        ReminderSettings.setTimerAlerts(context, true);
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                add(a, "Reading", "20");
                row(a, 0).performClick();
                idle();
                assertEquals("Reading", ((TextView) a.findViewById(R.id.timertext)).getText().toString());
                assertEquals(a.getString(R.string.timer_pause), ((Button) a.findViewById(R.id.startstoptimer)).getText().toString());
                assertEquals("00:20:00", ((TextView) a.findViewById(R.id.timer1)).getText().toString());
                assertTrue(FamAppTimer.isRunning(prefs));
                // The Timer's own alarm is used (no new service).
                assertNotNull(shadowOf((AlarmManager) context.getSystemService(Context.ALARM_SERVICE)).peekNextScheduledAlarm());
                assertEquals("the Timer's 'Time's up' alert will name it", "Reading", prefs.getString(FamAppTimer.S_PRESET_NAME, null));

                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMinutes(5));
                assertEquals("00:15:00", ((TextView) a.findViewById(R.id.timer1)).getText().toString());
                // Pause, Resume and Reset as usual.
                a.findViewById(R.id.startstoptimer).performClick();
                idle();
                assertEquals(a.getString(R.string.timer_resume), ((Button) a.findViewById(R.id.startstoptimer)).getText().toString());
                a.findViewById(R.id.startstoptimer).performClick();
                idle();
                assertEquals(a.getString(R.string.timer_pause), ((Button) a.findViewById(R.id.startstoptimer)).getText().toString());
                a.findViewById(R.id.resettimer).performClick();
                idle();
                assertFalse(FamAppTimer.isRunning(prefs));
                assertEquals("00:00:00", ((TextView) a.findViewById(R.id.timer1)).getText().toString());
            });
        }
    }

    @Test
    public void routinesAndARunningRoutineSurviveClosingTheApp() {
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                add(a, "Drawing", "30");
                add(a, "Study", "45");
                row(a, 1).performClick();
                idle();
            });
            s.recreate(); // rotation
            s.onActivity(a -> {
                idle();
                assertEquals(List.of("Drawing", "Study"), shownNames(a));
                assertEquals("Study", ((TextView) a.findViewById(R.id.timertext)).getText().toString());
            });
        }
        // Closed and opened again (as after a restart or an update: the list is saved on the phone).
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                assertEquals(List.of("Drawing", "Study"), shownNames(a));
                assertEquals("still running", a.getString(R.string.timer_pause),
                        ((Button) a.findViewById(R.id.startstoptimer)).getText().toString());
                assertEquals("Study", ((TextView) a.findViewById(R.id.timertext)).getText().toString());
                // Deleting the running routine keeps the timer going.
                a.deleteRoutine(FamAppTimer.loadRoutines(prefs).get(1));
                dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
                assertTrue(FamAppTimer.isRunning(prefs));
                assertEquals("Study", ((TextView) a.findViewById(R.id.timertext)).getText().toString());
            });
        }
    }

    @Test
    public void builtInRoutinesStillWorkAndADamagedListDoesNotCrash() {
        prefs.edit().putString(FamAppTimer.KEY_ROUTINES, "{not json").commit();
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                assertTrue(shownNames(a).isEmpty());
                a.findViewById(R.id.getready).performClick();
                idle();
                assertEquals(a.getString(R.string.timer_get_ready), ((TextView) a.findViewById(R.id.timertext)).getText().toString());
                add(a, "Reading", "20");
                assertEquals(List.of("Reading"), shownNames(a));
            });
        }
    }
}
