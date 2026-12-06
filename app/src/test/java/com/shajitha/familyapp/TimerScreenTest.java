package com.shajitha.familyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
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
import androidx.core.app.NotificationCompat;
import androidx.lifecycle.Lifecycle;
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

/** The Timer screen: Active Timers and My Routines, New timer (Save, Save &amp; start, Start once), and family members. */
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

    // ---------- Several timers at once (regression: starting one must never stop another) ----------

    private static View card(FamAppTimer a, String name) {
        LinearLayout box = a.findViewById(R.id.activeTimers);
        for (int i = 0; i < box.getChildCount(); i++) {
            if (text(box.getChildAt(i), R.id.activeName).equals(name)) {
                return box.getChildAt(i);
            }
        }
        throw new AssertionError("no card for " + name);
    }

    /** The time left on a card, in seconds. */
    private static int secondsLeft(FamAppTimer a, String name) {
        String[] p = text(card(a, name), R.id.activeTime).split(":");
        return Integer.parseInt(p[0]) * 3600 + Integer.parseInt(p[1]) * 60 + Integer.parseInt(p[2]);
    }

    private static String detail(FamAppTimer a, String name) {
        return text(card(a, name), R.id.activeDetail);
    }

    /** + New timer, filled in, then one of its buttons. */
    private static void newTimer(FamAppTimer a, String name, int minutes, int button) {
        a.findViewById(R.id.newTimer).performClick();
        AlertDialog d = dialog();
        fill(d, name, 0, minutes, 0);
        if (button == R.id.routineStartOnce) {
            d.findViewById(R.id.routineStartOnce).performClick();
        } else {
            d.getButton(button).performClick();
        }
        idle();
    }

    private final int[] left = new int[3];

    @Test
    public void startingAnotherTimerNeverStopsTheOthersEvenAfterLeavingTheScreen() {
        alertsHintAlreadySeen();
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                String running = a.getString(R.string.timer_state_running);
                newTimer(a, "Cooking", 20, AlertDialog.BUTTON_POSITIVE); // Save & start
                idle(10_000);
                newTimer(a, "Reading", 30, AlertDialog.BUTTON_POSITIVE);
                assertEquals(2, cards(a));
                assertEquals("starting Reading does not stop Cooking", running, detail(a, "Cooking"));
                int cooking = secondsLeft(a, "Cooking");
                int reading = secondsLeft(a, "Reading");
                idle(5_000);
                assertEquals(cooking - 5, secondsLeft(a, "Cooking"));
                assertEquals(reading - 5, secondsLeft(a, "Reading"));

                newTimer(a, "Laundry", 45, R.id.routineStartOnce); // a third, temporary one
                assertEquals(3, cards(a));
                for (String n : new String[]{"Cooking", "Reading", "Laundry"}) {
                    assertEquals(n + " runs", running, detail(a, n));
                }
                cooking = secondsLeft(a, "Cooking");
                reading = secondsLeft(a, "Reading");
                int laundry = secondsLeft(a, "Laundry");
                assertTrue(laundry > 44 * 60 && laundry <= 45 * 60);

                card(a, "Reading").findViewById(R.id.activePauseResume).performClick(); // only Reading
                idle(3_000);
                assertEquals(cooking - 3, secondsLeft(a, "Cooking"));
                assertEquals("only Reading is paused", reading, secondsLeft(a, "Reading"));
                assertEquals(laundry - 3, secondsLeft(a, "Laundry"));

                routine(a, 3).performClick(); // Cooking again from My Routines: a separate timer
                idle();
                assertEquals(4, cards(a));
                left[0] = secondsLeft(a, "Cooking");
                left[1] = secondsLeft(a, "Reading");
                left[2] = secondsLeft(a, "Laundry");
            });
            s.moveToState(Lifecycle.State.CREATED); // away from the screen (Home)
            idle(60_000);
            s.moveToState(Lifecycle.State.RESUMED);
            s.onActivity(a -> {
                idle();
                assertEquals(4, cards(a));
                assertEquals(left[0] - 60, secondsLeft(a, "Cooking"));
                assertEquals(left[1], secondsLeft(a, "Reading"));
                assertEquals(left[2] - 60, secondsLeft(a, "Laundry"));
            });
        }
        idle(60_000); // the Timer screen closed altogether
        try (ActivityScenario<MainActivity> home = ActivityScenario.launch(MainActivity.class)) {
            idle();
        }
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                assertEquals(4, cards(a));
                assertEquals(left[0] - 120, secondsLeft(a, "Cooking"));
                assertEquals(left[1], secondsLeft(a, "Reading"));
                assertEquals(left[2] - 120, secondsLeft(a, "Laundry"));
                assertEquals(4, TimerStore.timers(a).size());
            });
        }
    }

    @Test
    public void withTheVoiceOnATimerFinishingOnScreenIsSaidOnceAndTheOthersCarryOn() {
        alertsHintAlreadySeen();
        ReminderSettings.setTimerVoice(context, true);
        org.robolectric.shadows.ShadowTextToSpeech.reset();
        org.robolectric.shadows.ShadowTextToSpeech.addVoice(new android.speech.tts.Voice("en-us-local",
                java.util.Locale.US, android.speech.tts.Voice.QUALITY_HIGH, android.speech.tts.Voice.LATENCY_NORMAL,
                false, new java.util.HashSet<>()));
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                newTimer(a, "Eggs", 10, R.id.routineStartOnce);
                newTimer(a, "Cooking", 20, R.id.routineStartOnce);
                idle(0);
                Timers.start(a, "Toast", 3, null);
                a.render();
                idle(4_000); // Toast finishes on screen
                android.speech.tts.TextToSpeech tts = org.robolectric.shadows.ShadowTextToSpeech.getLastTextToSpeechInstance();
                assertNotNull("the voice was started", tts);
                shadowOf(tts).getOnInitListener().onInit(android.speech.tts.TextToSpeech.SUCCESS);
                idle(3_000);
                assertEquals(java.util.Collections.singletonList("Toast timer has finished."),
                        shadowOf(tts).getSpokenTextList());
                assertTrue("released once said", shadowOf(tts).isShutdown());
                assertEquals(a.getString(R.string.timer_state_finished), detail(a, "Toast"));
                assertEquals(a.getString(R.string.timer_state_running), detail(a, "Cooking"));
                idle(5_000);
                assertEquals("said only once", 1, shadowOf(tts).getSpokenTextList().size());
            });
        }
        org.robolectric.shadows.ShadowTextToSpeech.reset();
    }

    // ---------- Start once ----------

    /** Everything about My Routines that must not change: order, names, lengths and who they're for. */
    private static List<String> routinesSnapshot(Context c) {
        List<String> all = new ArrayList<>();
        for (Routine r : TimerStore.routines(c)) {
            all.add(r.id + "|" + r.name + "|" + r.seconds + "|" + r.memberId);
        }
        return all;
    }

    @Test
    public void startOnceRunsATimerWithoutAddingItToMyRoutines() {
        alertsHintAlreadySeen();
        FamilyMember mia = new FamilyMember();
        mia.name = "Mia";
        mia.avatar = "👧";
        long miaId = dao.insert(mia);
        TimerStore.addRoutine(context, "Homework", 25 * 60, miaId);
        List<String> routinesBefore = routinesSnapshot(context);
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                List<String> shownBefore = routineNames(a);
                a.findViewById(R.id.newTimer).performClick();
                AlertDialog d = dialog();
                assertEquals(View.VISIBLE, d.findViewById(R.id.routineStartOnce).getVisibility());
                ((MaterialAutoCompleteTextView) d.findViewById(R.id.routineMemberPicker))
                        .getOnItemClickListener().onItemClick(null, null, 1, 1); // Mia
                fill(d, "Pasta", 1, 2, 3);
                d.findViewById(R.id.routineStartOnce).performClick();
                idle();
                assertFalse(d.isShowing());

                assertEquals("My Routines unchanged", routinesBefore, routinesSnapshot(a));
                assertEquals(shownBefore, routineNames(a));
                assertEquals(1, cards(a));
                TimerStore.Timer t = TimerStore.timers(a).get(0);
                assertEquals("Pasta", t.name);
                assertNull("not from a routine", t.routineId);
                assertEquals(Long.valueOf(miaId), t.memberId);
                assertEquals((3600 + 2 * 60 + 3) * 1000L, t.totalMillis);
                assertEquals("01:02:03", text(card(a, 0), R.id.activeTime));
                assertEquals("For 👧 Mia · Running", text(card(a, 0), R.id.activeDetail));

                // Its own controls, like every other timer.
                idle(5_000);
                assertEquals("01:01:58", text(card(a, 0), R.id.activeTime));
                card(a, 0).findViewById(R.id.activePauseResume).performClick();
                idle(5_000);
                assertEquals("01:01:58", text(card(a, 0), R.id.activeTime));
                card(a, 0).findViewById(R.id.activeReset).performClick();
                idle();
                assertEquals("01:02:03", text(card(a, 0), R.id.activeTime));
                card(a, 0).findViewById(R.id.activePauseResume).performClick(); // Start
                idle(1_000);
                assertEquals("For 👧 Mia · Running", text(card(a, 0), R.id.activeDetail));
                card(a, 0).findViewById(R.id.activeStop).performClick();
                idle();
                assertEquals("nothing left behind", 0, cards(a));
                assertTrue(TimerStore.timers(a).isEmpty());
                assertEquals(routinesBefore, routinesSnapshot(a));

                // Editing a saved routine has no Start once.
                a.editRoutine(TimerStore.routines(a).get(0));
                AlertDialog edit = dialog();
                assertEquals(View.GONE, edit.findViewById(R.id.routineStartOnce).getVisibility());
                assertEquals(View.GONE, edit.findViewById(R.id.routineStartOnceHint).getVisibility());
                edit.dismiss();
            });
        }
    }

    @Test
    public void startOnceIsCheckedAndCountsTowardTheTenTimerLimit() {
        alertsHintAlreadySeen();
        List<String> routinesBefore = routinesSnapshot(context);
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                // The same checks as Save: a name and 1 second to 23:59:59.
                a.findViewById(R.id.newTimer).performClick();
                AlertDialog d = dialog();
                fill(d, "", 0, 5, 0);
                d.findViewById(R.id.routineStartOnce).performClick();
                assertNotNull(((TextInputLayout) d.findViewById(R.id.routineNameLayout)).getError());
                fill(d, "Nap", 0, 60, 0);
                d.findViewById(R.id.routineStartOnce).performClick();
                assertEquals(View.VISIBLE, d.findViewById(R.id.routineDurationError).getVisibility());
                assertTrue(d.isShowing());
                d.dismiss();
                assertEquals(0, cards(a));

                for (int i = 0; i < TimerStore.MAX_TIMERS - 1; i++) {
                    newTimer(a, "Once " + i, 5, R.id.routineStartOnce);
                }
                assertEquals(9, cards(a));
                routine(a, 0).performClick(); // the 10th, from a routine
                idle();
                assertEquals(10, cards(a));

                a.findViewById(R.id.newTimer).performClick();
                AlertDialog more = dialog();
                fill(more, "One too many", 0, 5, 0);
                more.findViewById(R.id.routineStartOnce).performClick();
                AlertDialog limit = dialog();
                assertTrue(message(limit).contains("up to 10 timers"));
                limit.dismiss();
                assertTrue("the New timer box stays open, nothing typed is lost", more.isShowing());
                assertEquals(10, cards(a));
                assertEquals(10, TimerStore.timers(a).size());
                assertEquals("My Routines unchanged", routinesBefore, routinesSnapshot(a));
            });
        }
    }

    @Test
    public void aStartOnceTimerFinishesAndNotifiesLikeAnyOther() {
        alertsHintAlreadySeen();
        ReminderSettings.setTimerAlerts(context, true);
        shadowOf((Application) context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        try (ActivityScenario<FamAppTimer> s = ActivityScenario.launch(FamAppTimer.class)) {
            s.onActivity(a -> {
                idle();
                a.findViewById(R.id.newTimer).performClick();
                AlertDialog d = dialog();
                fill(d, "Eggs", 0, 0, 5);
                d.findViewById(R.id.routineStartOnce).performClick();
                idle();
                assertEquals(1, cards(a));
            });
            assertFalse("its alarm is set", shadowOf((android.app.AlarmManager)
                    context.getSystemService(Context.ALARM_SERVICE)).getScheduledAlarms().isEmpty());
            s.moveToState(Lifecycle.State.CREATED); // the family left the screen
            idle(10_000);
            new TimerAlarms.Receiver().onReceive(context,
                    new Intent("com.shajitha.familyapp.action.TIMERS_DUE").setPackage(context.getPackageName()));
            List<Notification> shown = shadowOf(nm).getAllNotifications();
            boolean found = false;
            for (Notification n : shown) {
                found |= "Time's up: Eggs".equals(n.extras.getString(NotificationCompat.EXTRA_TITLE));
            }
            assertTrue("Time's up notification for the Start once timer", found);
            s.moveToState(Lifecycle.State.RESUMED);
            s.onActivity(a -> {
                idle();
                assertEquals(a.getString(R.string.timer_state_finished), text(card(a, 0), R.id.activeDetail));
                card(a, 0).findViewById(R.id.activeStop).performClick(); // Dismiss
                idle();
                assertEquals(0, cards(a));
                for (Notification n : shadowOf(nm).getAllNotifications()) {
                    assertFalse("its notification goes too",
                            "Time's up: Eggs".equals(n.extras.getString(NotificationCompat.EXTRA_TITLE)));
                }
                assertEquals(3, TimerStore.routines(a).size());
            });
        }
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
