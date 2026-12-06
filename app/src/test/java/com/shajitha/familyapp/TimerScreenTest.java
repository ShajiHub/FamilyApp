package com.shajitha.familyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.android.material.textfield.MaterialAutoCompleteTextView;
import com.google.android.material.textfield.TextInputLayout;
import com.shajitha.familyapp.data.AppDatabase;
import com.shajitha.familyapp.data.FamilyDao;
import com.shajitha.familyapp.data.FamilyMember;
import com.shajitha.familyapp.reminders.ReminderSettings;
import com.shajitha.familyapp.timer.SimulatedClock;
import com.shajitha.familyapp.timer.TimerAlarms;
import com.shajitha.familyapp.timer.TimerNotifications;
import com.shajitha.familyapp.timer.TimerStore;
import com.shajitha.familyapp.timer.TimerStore.Routine;
import com.shajitha.familyapp.timer.TimerStore.State;
import com.shajitha.familyapp.timer.Timers;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowPopupMenu;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Step 3: the Timer screen with Active Timers and My Routines, New timer, and family members. */
@RunWith(AndroidJUnit4.class)
public class TimerScreenTest {

    private Context context;
    private SharedPreferences prefs;
    private FamilyDao dao;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        AppDatabase.useDirectExecutorsForTests();
        AppDatabase.resetForTests();
        dao = AppDatabase.get(context).dao();
        TimerStore.resetForTests(context);
        SimulatedClock.use();
        TimerAlarms.screenVisible = false;
        prefs = context.getSharedPreferences(TimerStore.PREFS, Context.MODE_PRIVATE);
    }

    @After
    public void tearDown() {
        TimerStore.resetForTests(context);
        TimerAlarms.screenVisible = false;
        AppDatabase.resetForTests();
    }

    private static void idle() {
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static void idle(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    private static AlertDialog dialog() {
        idle();
        AlertDialog d = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(d);
        return d;
    }

    private static String message(AlertDialog d) {
        return ((TextView) d.findViewById(android.R.id.message)).getText().toString();
    }

    private static String text(View v, int id) {
        return ((TextView) v.findViewById(id)).getText().toString();
    }

    private static List<String> routineNames(FamAppTimer a) {
        LinearLayout box = a.findViewById(R.id.myRoutines);
        List<String> n = new ArrayList<>();
        for (int i = 0; i < box.getChildCount(); i++) {
            n.add(text(box.getChildAt(i), R.id.routineName) + " " + text(box.getChildAt(i), R.id.routineMinutes));
        }
        return n;
    }

    private static View routine(FamAppTimer a, int i) {
        return ((LinearLayout) a.findViewById(R.id.myRoutines)).getChildAt(i);
    }

    private static View card(FamAppTimer a, int i) {
        return ((LinearLayout) a.findViewById(R.id.activeTimers)).getChildAt(i);
    }

    private static int cards(FamAppTimer a) {
        return ((LinearLayout) a.findViewById(R.id.activeTimers)).getChildCount();
    }

    /** Fills in the New timer / Edit routine box. */
    private static void fill(AlertDialog d, String name, int h, int m, int s) {
        ((EditText) d.findViewById(R.id.routineNameInput)).setText(name);
        ((EditText) d.findViewById(R.id.routineHoursInput)).setText(String.valueOf(h));
        ((EditText) d.findViewById(R.id.routineMinutesInput)).setText(String.valueOf(m));
        ((EditText) d.findViewById(R.id.routineSecondsInput)).setText(String.valueOf(s));
    }

    private void alertsHintAlreadySeen() {
        prefs.edit().putBoolean(FamAppTimer.KEY_ALERT_HINT_SHOWN, true).commit();
    }

    // ---------- My Routines from the older Timer ----------

    @Test
    public void theOldPresetsKeepTheirLengthsAndNothingIsDuplicated() {
        prefs.edit().putInt("minutes_get_ready", 20).putInt("minutes_clean_up", 45)
                .putString("my_routines", "[{\"id\":1,\"name\":\"Reading\",\"minutes\":25}]").commit();
        List<String> expected = List.of("Get Ready 20 min", "Screen Time 1 h", "Clean Up 45 min", "Reading 25 min");
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                assertEquals(expected, routineNames(a));
                assertEquals("no timers yet", View.VISIBLE, a.findViewById(R.id.activeEmpty).getVisibility());
                assertEquals("one My Routines section only", 1, countViews(a, R.id.myRoutines));
            });
            s.recreate(); // rotation
            s.onActivity(a -> assertEquals(expected, routineNames(a)));
        }
        // An app update / restart: still once each.
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> assertEquals(expected, routineNames(a)));
        }
    }

    private static View scroller(View v) {
        while (v != null && !(v instanceof android.widget.ScrollView)) {
            v = (View) v.getParent();
        }
        return v;
    }

    private static int countViews(FamAppTimer a, int id) {
        int[] n = {0};
        count(a.getWindow().getDecorView(), id, n);
        return n[0];
    }

    private static void count(View v, int id, int[] n) {
        if (v.getId() == id) {
            n[0]++;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                count(g.getChildAt(i), id, n);
            }
        }
    }

    // ---------- New timer ----------

    @Test
    public void newTimerSaveOrSaveAndStartWithHoursMinutesAndSeconds() {
        alertsHintAlreadySeen();
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                a.findViewById(R.id.newTimer).performClick();
                AlertDialog d = dialog();
                assertEquals("10 minutes to start with", "10", ((EditText) d.findViewById(R.id.routineMinutesInput)).getText().toString());
                fill(d, "Homework", 1, 5, 30);
                d.getButton(AlertDialog.BUTTON_NEUTRAL).performClick(); // Save
                idle();
                assertFalse(d.isShowing());
                assertTrue(routineNames(a).contains("Homework 1 h 5 min 30 s"));
                assertEquals("Save doesn't start it", 0, cards(a));

                a.findViewById(R.id.newTimer).performClick();
                d = dialog();
                fill(d, "Teeth", 0, 0, 45);
                d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); // Save & start
                idle();
                assertTrue(routineNames(a).contains("Teeth 45 s"));
                assertEquals(1, cards(a));
                assertEquals("Teeth", text(card(a, 0), R.id.activeName));
                assertEquals("00:00:45", text(card(a, 0), R.id.activeTime));
                assertEquals(a.getString(R.string.timer_state_running), text(card(a, 0), R.id.activeDetail));
                idle(2_000);
                assertEquals("00:00:43", text(card(a, 0), R.id.activeTime));
            });
        }
    }

    @Test
    public void missingNamesAndImpossibleTimesAreExplainedAndNothingIsSaved() {
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                int before = TimerStore.routines(a).size();
                a.findViewById(R.id.newTimer).performClick();
                AlertDialog d = dialog();
                fill(d, "", 0, 5, 0);
                d.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
                assertNotNull(((TextInputLayout) d.findViewById(R.id.routineNameLayout)).getError());
                int[][] bad = {{0, 0, 0}, {24, 0, 0}, {0, 60, 0}, {0, 0, 60}};
                for (int[] t : bad) {
                    fill(d, "Nap", t[0], t[1], t[2]);
                    d.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                    assertTrue(d.isShowing());
                    assertEquals(View.VISIBLE, d.findViewById(R.id.routineDurationError).getVisibility());
                }
                fill(d, "Nap", 23, 59, 59);
                d.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
                idle();
                assertFalse(d.isShowing());
                assertEquals(before + 1, TimerStore.routines(a).size());
                assertEquals(86_399, TimerStore.routines(a).get(before).seconds);
            });
        }
    }

    // ---------- Several timers ----------

    @Test
    public void severalTimersRunWithTheirOwnPauseResumeResetAndStop() {
        alertsHintAlreadySeen();
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                routine(a, 0).performClick(); // Get Ready, 15 min
                routine(a, 2).performClick(); // Clean Up, 30 min
                idle();
                assertEquals(2, cards(a));
                assertTrue("screen stays on while timers run",
                        (a.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0);
                idle(5_000);
                assertEquals("00:14:55", text(card(a, 0), R.id.activeTime));
                assertEquals("00:29:55", text(card(a, 1), R.id.activeTime));

                card(a, 0).findViewById(R.id.activePauseResume).performClick(); // Pause Get Ready
                idle(3_000);
                assertEquals("paused", "00:14:55", text(card(a, 0), R.id.activeTime));
                assertEquals(a.getString(R.string.timer_resume), text(card(a, 0), R.id.activePauseResume));
                assertEquals("the other keeps going", "00:29:52", text(card(a, 1), R.id.activeTime));

                card(a, 0).findViewById(R.id.activePauseResume).performClick(); // Resume
                idle(1_000);
                assertEquals("00:14:54", text(card(a, 0), R.id.activeTime));

                card(a, 1).findViewById(R.id.activeReset).performClick(); // Reset Clean Up
                idle();
                assertEquals("00:30:00", text(card(a, 1), R.id.activeTime));
                assertEquals(a.getString(R.string.timer_start), text(card(a, 1), R.id.activePauseResume));
                assertEquals(a.getString(R.string.timer_state_running), text(card(a, 0), R.id.activeDetail));

                card(a, 0).findViewById(R.id.activeStop).performClick(); // Stop Get Ready
                idle();
                assertEquals(1, cards(a));
                assertEquals("Clean Up", text(card(a, 0), R.id.activeName));
                assertEquals("routines untouched", 3, TimerStore.routines(a).size());
            });
            s.recreate(); // rotation
            s.onActivity(a -> assertEquals(1, cards(a)));
        }
    }

    @Test
    public void finishedTimersStayAsTimesUpCardsUntilDismissed() {
        alertsHintAlreadySeen();
        Routine quick = TimerStore.addRoutine(context, "Brush teeth", 5, null);
        Routine other = TimerStore.addRoutine(context, "Pyjamas", 5, null);
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                a.startRoutine(quick.id);
                a.startRoutine(other.id);
                Timers.start(a, "Story", 600, null);
                a.render();
                idle(6_000);
                assertEquals(3, cards(a));
                assertEquals(a.getString(R.string.timer_state_finished), text(card(a, 0), R.id.activeDetail));
                assertEquals(a.getString(R.string.timer_dismiss), text(card(a, 0), R.id.activeStop));
                assertEquals(View.GONE, card(a, 0).findViewById(R.id.activePauseResume).getVisibility());
                assertEquals(View.VISIBLE, a.findViewById(R.id.dismissFinished).getVisibility());
                idle(60_000);
                assertEquals("never removed by itself", 3, cards(a));

                card(a, 0).findViewById(R.id.activeStop).performClick(); // Dismiss one
                idle();
                assertEquals(2, cards(a));
                a.findViewById(R.id.dismissFinished).performClick();
                idle();
                assertEquals(1, cards(a));
                assertEquals("Story", text(card(a, 0), R.id.activeName));
                assertEquals(View.GONE, a.findViewById(R.id.dismissFinished).getVisibility());
            });
        }
    }

    @Test
    public void aTimerThatFinishedWhileClosedShowsAsFinishedWhenOpened() {
        Timers.start(context, "Bath", 60, null);
        idle(2 * 60_000);
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                assertEquals(a.getString(R.string.timer_state_finished), text(card(a, 0), R.id.activeDetail));
                assertEquals("00:00:00", text(card(a, 0), R.id.activeTime));
            });
        }
        assertEquals(State.FINISHED, TimerStore.timers(context).get(0).state);
    }

    // ---------- Limits ----------

    @Test
    public void theTenTimerAndFiftyRoutineLimitsAreExplainedKindly() {
        alertsHintAlreadySeen();
        for (int i = 0; i < TimerStore.MAX_TIMERS; i++) {
            Timers.start(context, "Timer " + i, 600, null);
        }
        while (TimerStore.routines(context).size() < TimerStore.MAX_ROUTINES) {
            TimerStore.addRoutine(context, "Routine", 60, null);
        }
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                routine(a, 0).performClick();
                AlertDialog limit = dialog();
                assertTrue(message(limit).contains("up to 10 timers"));
                limit.dismiss();
                assertEquals("nothing removed", 10, cards(a));

                a.findViewById(R.id.newTimer).performClick();
                AlertDialog d = dialog();
                fill(d, "One more", 0, 1, 0);
                d.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
                AlertDialog full = dialog();
                assertTrue(message(full).contains("up to 50 routines"));
                full.dismiss();
                assertTrue("the New timer box stays open, nothing typed is lost", d.isShowing());
                assertEquals(50, TimerStore.routines(a).size());
            });
        }
    }

    // ---------- Edit, delete, reorder ----------

    @Test
    public void routinesCanBeEditedReorderedAndDeleted() {
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                routine(a, 0).findViewById(R.id.routineMore).performClick();
                assertEquals("first: no Move up", 3, ShadowPopupMenu.getLatestPopupMenu().getMenu().size());
                routine(a, 1).findViewById(R.id.routineMore).performClick();
                android.widget.PopupMenu menu = ShadowPopupMenu.getLatestPopupMenu();
                assertEquals(4, menu.getMenu().size());
                shadowOf(menu).getOnMenuItemClickListener().onMenuItemClick(menu.getMenu().findItem(2)); // Move up
                idle();
                assertEquals(List.of("Screen Time 1 h", "Get Ready 15 min", "Clean Up 30 min"), routineNames(a));

                a.editRoutine(TimerStore.routines(a).get(0));
                AlertDialog d = dialog();
                assertEquals("Screen Time", ((EditText) d.findViewById(R.id.routineNameInput)).getText().toString());
                assertEquals("1", ((EditText) d.findViewById(R.id.routineHoursInput)).getText().toString());
                fill(d, "Tablet time", 0, 40, 0);
                d.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
                idle();
                assertEquals("Tablet time 40 min", routineNames(a).get(0));

                a.deleteRoutine(TimerStore.routines(a).get(2));
                dialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick(); // Cancel keeps it
                idle();
                assertEquals(3, routineNames(a).size());
                a.deleteRoutine(TimerStore.routines(a).get(2));
                dialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
                assertEquals(List.of("Tablet time 40 min", "Get Ready 15 min"), routineNames(a));
            });
        }
        // Deleted ones stay deleted after reopening.
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> assertEquals(2, routineNames(a).size()));
        }
    }

    // ---------- Family members ----------

    @Test
    public void routinesAndTimersCanBeForAFamilyMember() {
        alertsHintAlreadySeen();
        FamilyMember mia = new FamilyMember();
        mia.name = "Mia";
        mia.avatar = "👧";
        long miaId = dao.insert(mia);
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                a.findViewById(R.id.newTimer).performClick();
                AlertDialog d = dialog();
                MaterialAutoCompleteTextView who = d.findViewById(R.id.routineMemberPicker);
                assertEquals("Everyone", who.getText().toString());
                who.getOnItemClickListener().onItemClick(null, null, 1, 1); // Mia
                fill(d, "Piano practice", 0, 20, 0);
                d.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); // Save & start
                idle();
                Routine piano = TimerStore.routines(a).get(3);
                assertEquals(Long.valueOf(miaId), piano.memberId);
                View row = routine(a, 3);
                assertEquals("For 👧 Mia", text(row, R.id.routineMember));
                assertEquals("For 👧 Mia · Running", text(card(a, 0), R.id.activeDetail));
                assertEquals(Long.valueOf(miaId), TimerStore.timers(a).get(0).memberId);
                // Editing shows who it's for; it can go back to Everyone.
                a.editRoutine(piano);
                AlertDialog edit = dialog();
                MaterialAutoCompleteTextView editWho = edit.findViewById(R.id.routineMemberPicker);
                assertEquals("👧 Mia", editWho.getText().toString());
                editWho.getOnItemClickListener().onItemClick(null, null, 0, 0);
                edit.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
                idle();
                assertNull(TimerStore.routines(a).get(3).memberId);
                assertEquals(View.GONE, routine(a, 3).findViewById(R.id.routineMember).getVisibility());
                assertEquals("a running timer keeps who it was for", Long.valueOf(miaId), TimerStore.timers(a).get(0).memberId);
            });
        }
    }

    // ---------- Notes and hints ----------

    @Test
    public void theAlertsExplanationIsShownOnceAndNeverTurnsAlertsOn() {
        assertFalse(ReminderSettings.timerAlerts(context));
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                routine(a, 0).performClick();
                AlertDialog hint = dialog();
                assertEquals(a.getString(R.string.timer_alerts_hint_message), message(hint));
                hint.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
                idle();
                routine(a, 1).performClick();
                idle();
                assertEquals("not shown again", hint, ShadowDialog.getLatestDialog());
            });
        }
        assertFalse("never switched on", ReminderSettings.timerAlerts(context));
        assertEquals(2, TimerStore.timers(context).size());
    }

    @Test
    public void aGentleNoteExplainsARecoveryUntilItIsRead() {
        TimerStore.routines(context); // in use
        TimerStore.addRoutine(context, "Study", 60, null); // a change, so there is a previous version
        prefs.edit().putString("timers_v2", "{damaged").commit();
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                assertEquals(View.VISIBLE, a.findViewById(R.id.timerNotice).getVisibility());
                assertEquals(a.getString(R.string.timer_recovered_previous), text(a.getWindow().getDecorView(), R.id.timerNoticeText));
                a.findViewById(R.id.timerNoticeOk).performClick();
                assertEquals(View.GONE, a.findViewById(R.id.timerNotice).getVisibility());
            });
        }
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> assertEquals(View.GONE, a.findViewById(R.id.timerNotice).getVisibility()));
        }
    }

    @Test
    public void openingFromANotificationShowsTheTimerScreenWithThatTimer() {
        TimerStore.Timer t = Timers.start(context, "Bath", 60, null);
        Intent open = new Intent(context, FamAppTimer.class).putExtra(TimerNotifications.EXTRA_TIMER_ID, t.id);
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(open)) {
            s.onActivity(a -> {
                idle();
                assertEquals(1, cards(a));
                assertTrue(TimerAlarms.screenVisible);
            });
        }
        assertFalse("not showing any more", TimerAlarms.screenVisible);
    }

    // ---------- Home, landscape, dark mode ----------

    @Test
    public void homeShowsHowManyTimersRunOrFinished() {
        Timers.start(context, "Teeth", 120, null);
        Timers.start(context, "Homework", 1800, null);
        try (ActivityScenario<MainActivity> s = ActivityScenario.launch(MainActivity.class)) {
            s.onActivity(a -> {
                idle();
                String line = text(a.findViewById(R.id.today_timer), R.id.todayText);
                assertTrue(line, line.startsWith("2 timers running · next ends in 00:0"));
            });
        }
        idle(31 * 60_000);
        TimerAlarms.deliverDue(context);
        try (ActivityScenario<MainActivity> s = ActivityScenario.launch(MainActivity.class)) {
            s.onActivity(a -> {
                idle();
                assertEquals("2 timers finished", text(a.findViewById(R.id.today_timer), R.id.todayText));
                a.findViewById(R.id.today_timer).performClick();
                assertEquals(FamAppTimer.class.getName(), shadowOf(a).getNextStartedActivity().getComponent().getClassName());
            });
        }
    }

    @Test
    public void landscapeShowsBothSectionsSideBySideAndDarkModeWorks() {
        RuntimeEnvironment.setQualifiers("+land-night");
        Timers.start(context, "Teeth", 120, null);
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                assertEquals(1, cards(a));
                assertEquals(3, routineNames(a).size());
                assertTrue("Active Timers and My Routines each have their own column",
                        scroller(a.findViewById(R.id.activeTimers)) != scroller(a.findViewById(R.id.myRoutines)));
            });
        }
    }
}
