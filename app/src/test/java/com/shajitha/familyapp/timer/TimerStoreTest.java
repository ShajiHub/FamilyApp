package com.shajitha.familyapp.timer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.shajitha.familyapp.timer.TimerStore.Routine;
import com.shajitha.familyapp.timer.TimerStore.State;
import com.shajitha.familyapp.timer.TimerStore.Timer;
import com.shajitha.familyapp.timer.TimerStore.TimerException;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

/** Step 1 of the Timer enhancement: saved timers and routines, limits and the one-time copy of the older settings. */
@RunWith(AndroidJUnit4.class)
public class TimerStoreTest {

    /** A clock the test moves by hand. */
    static final class FakeClock implements TimerStore.Clock {
        long wall = 1_800_000_000_000L;
        long elapsed = 5_000_000L;
        int boot = 7;

        void advance(long millis) {
            wall += millis;
            elapsed += millis;
        }

        @Override
        public long wallMillis() {
            return wall;
        }

        @Override
        public long elapsedMillis() {
            return elapsed;
        }

        @Override
        public int bootCount(Context context) {
            return boot;
        }
    }

    private Context context;
    private SharedPreferences prefs;
    private FakeClock clock;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        TimerStore.resetForTests(context);
        prefs = context.getSharedPreferences(TimerStore.PREFS, Context.MODE_PRIVATE);
        clock = new FakeClock();
        TimerStore.clock = clock;
    }

    @After
    public void tearDown() {
        TimerStore.resetForTests(context);
    }

    private static List<String> names(List<Routine> routines) {
        List<String> n = new ArrayList<>();
        for (Routine r : routines) {
            n.add(r.name + " " + r.seconds);
        }
        return n;
    }

    // ---------- The one-time copy of the older settings ----------

    @Test
    public void aNewInstallStartsWithTheThreeFormerBuiltInsAsRoutinesAndNoTimers() {
        assertEquals(List.of("Get Ready 900", "Screen Time 3600", "Clean Up 1800"), names(TimerStore.routines(context)));
        assertTrue(TimerStore.timers(context).isEmpty());
        assertEquals("get_ready", TimerStore.routines(context).get(0).origin);
    }

    @Test
    public void builtInsKeepTheFamilysLengthsAndMyRoutinesFollowInOrder() {
        prefs.edit().putInt("minutes_get_ready", 10).putInt("minutes_clean_up", 45)
                .putString("my_routines", "[{\"id\":4,\"name\":\"Reading\",\"minutes\":20},"
                        + "{\"id\":2,\"name\":\"Exercise\",\"minutes\":15},"
                        + "{\"id\":9,\"name\":\"\",\"minutes\":5},{\"id\":10,\"name\":\"Bad\",\"minutes\":0}]")
                .commit();
        assertEquals(List.of("Get Ready 600", "Screen Time 3600", "Clean Up 2700", "Reading 1200", "Exercise 900"),
                names(TimerStore.routines(context)));
        // The older settings are left exactly as they were.
        assertEquals(10, prefs.getInt("minutes_get_ready", 0));
        assertTrue(prefs.getString("my_routines", "").contains("Reading"));
    }

    @Test
    public void theCopyRunsOnlyOnceSoNothingComesBackOrIsAddedTwice() {
        prefs.edit().putString("my_routines", "[{\"id\":1,\"name\":\"Reading\",\"minutes\":20}]").commit();
        List<Routine> first = TimerStore.routines(context);
        assertEquals(4, first.size());
        // The family deletes Screen Time and edits Clean Up.
        assertTrue(TimerStore.deleteRoutine(context, first.get(1).id));
        assertTrue(TimerStore.updateRoutine(context, first.get(2).id, "Tidy room", 600, null));
        // An app update or restart reads again: no duplicates, the deleted one stays deleted.
        for (int i = 0; i < 3; i++) {
            assertEquals(List.of("Get Ready 900", "Tidy room 600", "Reading 1200"), names(TimerStore.routines(context)));
        }
        // A new routine gets a new id (ids never repeat).
        Routine added = TimerStore.addRoutine(context, "Study", 1800, null);
        for (Routine r : first) {
            assertFalse(r.id == added.id);
        }
    }

    @Test
    public void aRunningTimerFromTheOlderTimerKeepsGoing() {
        prefs.edit().putString("my_routines", "[{\"id\":3,\"name\":\"Reading\",\"minutes\":20}]")
                .putString("state_preset", "routine:3").putString("state_preset_name", "Reading")
                .putLong("state_total", 20 * 60_000L).putBoolean("state_running", true)
                .putLong("state_end", clock.wall + 5 * 60_000L).commit();
        List<Timer> timers = TimerStore.timers(context);
        assertEquals(1, timers.size());
        Timer t = timers.get(0);
        assertEquals(State.RUNNING, t.state);
        assertEquals("Reading", t.name);
        assertEquals(20 * 60_000L, t.totalMillis);
        assertEquals(5 * 60_000L, t.remainingMillis(context));
        assertEquals("linked to the copied routine", TimerStore.routines(context).get(3).id, (long) t.routineId);
        clock.advance(5 * 60_000L);
        assertEquals(1, TimerStore.finishDue(context).size());
    }

    @Test
    public void aPausedBuiltInAndATimesUpFromTheOlderTimerAreKept() {
        prefs.edit().putInt("minutes_screen_time", 30).putString("state_preset", "screen_time")
                .putLong("state_total", 30 * 60_000L).putLong("state_remaining", 12 * 60_000L).commit();
        Timer paused = TimerStore.timers(context).get(0);
        assertEquals(State.PAUSED, paused.state);
        assertEquals("Screen Time", paused.name);
        assertEquals(12 * 60_000L, paused.remainingMillis(context));
        assertEquals(TimerStore.routines(context).get(1).id, (long) paused.routineId);

        TimerStore.resetForTests(context);
        TimerStore.clock = clock;
        prefs.edit().putBoolean("state_time_up", true).putString("state_preset_name", "Reading").commit();
        Timer done = TimerStore.timers(context).get(0);
        assertEquals("a Finished card until dismissed", State.FINISHED, done.state);
        assertEquals("Reading", done.name);
    }

    @Test
    public void aTimerThatEndedWhileTheAppWasClosedIsFinished() {
        prefs.edit().putString("state_preset", "clean_up").putLong("state_total", 30 * 60_000L)
                .putBoolean("state_running", true).putLong("state_end", clock.wall - 60_000L).commit();
        Timer t = TimerStore.timers(context).get(0);
        assertEquals("finishes through the usual path", 0, t.remainingMillis(context));
        List<Timer> done = TimerStore.finishDue(context);
        assertEquals("announced once", 1, done.size());
        assertEquals(State.FINISHED, done.get(0).state);
        assertEquals("when it really ended", clock.wall - 60_000L, done.get(0).finishedAt);
        assertTrue("not reported again", TimerStore.finishDue(context).isEmpty());
    }

    // ---------- Damaged or newer data ----------

    @Test
    public void damagedDataGoesBackOneChangeAndDeletedRoutinesStayDeleted() {
        prefs.edit().putString("my_routines", "[{\"id\":1,\"name\":\"Reading\",\"minutes\":20}]").commit();
        List<Routine> first = TimerStore.routines(context);
        TimerStore.deleteRoutine(context, first.get(1).id); // Screen Time deleted
        TimerStore.addRoutine(context, "Study", 1800, null); // the very last change
        prefs.edit().putString(TimerStore.KEY_DATA, "{damaged").commit();

        assertEquals("the version before the last change; Screen Time stays deleted",
                List.of("Get Ready 900", "Clean Up 1800", "Reading 1200"), names(TimerStore.routines(context)));
        assertEquals("previous", TimerStore.lastRecovery(context));
        assertEquals("kept for diagnosis, unchanged", "{damaged", prefs.getString(TimerStore.KEY_UNREADABLE + 1, null));
        // Ids are never used again, even the one the lost change had.
        long lostId = first.get(first.size() - 1).id + 1;
        assertTrue(TimerStore.addRoutine(context, "Study", 1800, null).id > lostId);
        // Working normally again: saves keep going and nothing else changes.
        assertEquals(4, TimerStore.routines(context).size());
    }

    @Test
    public void whenNothingCanBeReadTheListsStartEmptyAndTheOlderSettingsAreNotCopiedAgain() {
        prefs.edit().putString("my_routines", "[{\"id\":1,\"name\":\"Reading\",\"minutes\":20}]").commit();
        TimerStore.deleteRoutine(context, TimerStore.routines(context).get(0).id);
        prefs.edit().putString(TimerStore.KEY_DATA, "{bad one").putString(TimerStore.KEY_PREVIOUS, "{bad two").commit();

        assertTrue("deleted routines never come back from the older settings", TimerStore.routines(context).isEmpty());
        assertEquals("empty", TimerStore.lastRecovery(context));
        assertEquals("{bad one", prefs.getString(TimerStore.KEY_UNREADABLE + 1, null));
        assertEquals("{bad two", prefs.getString(TimerStore.KEY_UNREADABLE + 2, null));
        assertTrue("the older settings are still there, untouched", prefs.getString("my_routines", "").contains("Reading"));

        // A later problem never overwrites what was kept.
        prefs.edit().putString(TimerStore.KEY_DATA, "{bad three").putString(TimerStore.KEY_PREVIOUS, "{bad three").commit();
        TimerStore.routines(context);
        assertEquals("{bad one", prefs.getString(TimerStore.KEY_UNREADABLE + 1, null));
        assertEquals("{bad two", prefs.getString(TimerStore.KEY_UNREADABLE + 2, null));
        assertEquals("{bad three", prefs.getString(TimerStore.KEY_UNREADABLE + 3, null));
    }

    @Test
    public void dataSavedByANewerFamilyAppIsShownButNeverOverwritten() {
        String newer = "{\"version\":3,\"nextId\":9,\"routines\":[{\"id\":2,\"name\":\"Reading\",\"seconds\":60,"
                + "\"colour\":\"blue\"}],\"timers\":[{\"id\":5,\"name\":\"Bath\",\"total\":60000,\"state\":\"RUNNING\","
                + "\"endElapsed\":0,\"endBoot\":-1,\"endWall\":1}]}";
        prefs.edit().putString(TimerStore.KEY_DATA, newer).commit();
        assertEquals(List.of("Reading 60"), names(TimerStore.routines(context)));
        try {
            TimerStore.addRoutine(context, "Study", 60, null);
            fail();
        } catch (TimerException e) {
            assertEquals(TimerException.Reason.NEWER_DATA, e.reason);
        }
        assertTrue("nothing is changed by itself", TimerStore.finishDue(context).isEmpty());
        assertEquals(newer, prefs.getString(TimerStore.KEY_DATA, null));
    }

    @Test
    public void lookingForRunningTimersNeverCopiesTheOlderSettings() {
        prefs.edit().putString("my_routines", "[{\"id\":1,\"name\":\"Reading\",\"minutes\":20}]").commit();
        assertFalse(TimerStore.inUse(context));
        assertEquals(-1, TimerStore.millisUntilNextEnd(context));
        assertFalse(TimerStore.followRestart(context));
        assertFalse(TimerStore.inUse(context));
        assertNull(prefs.getString(TimerStore.KEY_DATA, null));
    }

    // ---------- Several timers ----------

    @Test
    public void severalTimersRunPauseAndFinishOnTheirOwn() {
        Timer a = TimerStore.start(context, "Teeth", 60, null);
        Timer b = TimerStore.start(context, "Homework", 120, null);
        Timer c = TimerStore.start(context, "Bath", 90, null);
        assertEquals(60_000L, TimerStore.millisUntilNextEnd(context));
        clock.advance(10_000);
        assertTrue(TimerStore.pause(context, a.id));
        assertFalse("already paused", TimerStore.pause(context, a.id));
        clock.advance(80_000); // 90 s in
        assertEquals("paused keeps its time", 50_000L, TimerStore.timer(context, a.id).remainingMillis(context));
        assertEquals(30_000L, TimerStore.timer(context, b.id).remainingMillis(context));
        List<Timer> done = TimerStore.finishDue(context);
        assertEquals("only Bath (90 s) is up", 1, done.size());
        assertEquals(c.id, done.get(0).id);
        assertTrue("once only", TimerStore.finishDue(context).isEmpty());
        assertTrue(TimerStore.resume(context, a.id));
        assertEquals(30_000L, TimerStore.millisUntilNextEnd(context)); // Homework next
        clock.advance(50_000);
        assertEquals(2, TimerStore.finishDue(context).size());
        assertEquals(-1, TimerStore.millisUntilNextEnd(context));
        for (Timer t : TimerStore.timers(context)) {
            assertEquals("finished cards stay", State.FINISHED, t.state);
        }
    }

    @Test
    public void resetStopAndDismissChangeOnlyThatTimer() {
        Timer a = TimerStore.start(context, "Teeth", 60, null);
        Timer b = TimerStore.start(context, "Reading", 600, null);
        clock.advance(30_000);
        assertTrue(TimerStore.reset(context, a.id));
        Timer reset = TimerStore.timer(context, a.id);
        assertEquals(State.PAUSED, reset.state);
        assertEquals(60_000L, reset.remainingMillis(context));
        assertFalse(reset.isPartlyDone());
        assertEquals(570_000L, TimerStore.timer(context, b.id).remainingMillis(context));
        assertTrue("Stop", TimerStore.remove(context, b.id));
        assertNull(TimerStore.timer(context, b.id));
        assertFalse(TimerStore.remove(context, b.id));
        // A finished one can be reset and used again, or dismissed.
        TimerStore.resume(context, a.id);
        clock.advance(60_000);
        TimerStore.finishDue(context);
        assertTrue(TimerStore.reset(context, a.id));
        assertEquals(60_000L, TimerStore.timer(context, a.id).remainingMillis(context));
        assertEquals("routines untouched", 3, TimerStore.routines(context).size());
    }

    // ---------- Edit timer ----------

    @Test
    public void editingANameOrMemberKeepsTheDeadlineAndANewLengthStartsAgain() {
        Routine cooking = TimerStore.addRoutine(context, "Cooking", 1200, null);
        List<String> routinesBefore = names(TimerStore.routines(context));
        Timer a = TimerStore.startRoutine(context, cooking.id);
        Timer b = TimerStore.start(context, "Reading", 1800, null);
        clock.advance(60_000);

        assertEquals(TimerStore.EditResult.CHANGED, TimerStore.editTimer(context, a.id, "Cooking pasta", 1200, 7L));
        Timer renamed = TimerStore.timer(context, a.id);
        assertEquals("Cooking pasta", renamed.name);
        assertEquals(Long.valueOf(7L), renamed.memberId);
        assertEquals(State.RUNNING, renamed.state);
        assertEquals("same deadline", 1_140_000L, renamed.remainingMillis(context));
        assertEquals(a.endWall, renamed.endWall);
        assertEquals("still from its routine", cooking.id, (long) renamed.routineId);

        assertEquals(TimerStore.EditResult.CHANGED, TimerStore.editTimer(context, a.id, "Cooking pasta", 300, 7L));
        Timer shorter = TimerStore.timer(context, a.id);
        assertEquals(300_000L, shorter.totalMillis);
        assertEquals("from the new full length", 300_000L, shorter.remainingMillis(context));
        assertEquals(300_000L, TimerStore.millisUntilNextEnd(context));
        assertEquals("the other timer is untouched", 1_740_000L, TimerStore.timer(context, b.id).remainingMillis(context));
        assertEquals("My Routines untouched", routinesBefore, names(TimerStore.routines(context)));
        assertEquals(1200, TimerStore.routines(context).get(3).seconds);
    }

    @Test
    public void aPausedTimerStaysPausedAndIsRememberedAsPaused() {
        Timer a = TimerStore.start(context, "Bath", 600, null);
        clock.advance(5_000);
        TimerStore.pause(context, a.id);
        TimerStore.editTimer(context, a.id, "Bubble bath", 600, null);
        assertEquals("same time left", 595_000L, TimerStore.timer(context, a.id).remainingMillis(context));
        TimerStore.editTimer(context, a.id, "Bubble bath", 900, null);
        Timer edited = TimerStore.timer(context, a.id);
        assertEquals(State.PAUSED, edited.state);
        assertEquals(900_000L, edited.remainingMillis(context));
        assertTrue("shown as Paused, not Ready", edited.isPartlyDone());
        assertFalse("nothing to reset", edited.canReset());
        clock.advance(60_000);
        assertEquals(900_000L, TimerStore.timer(context, a.id).remainingMillis(context));
        assertEquals(-1, TimerStore.millisUntilNextEnd(context));
        // Saved: still Paused when read again (for example after the app is closed).
        assertTrue(prefs.getString("timers_v2", "").contains("\"held\":true"));
        // Resume, Reset and Pause behave as before.
        TimerStore.resume(context, a.id);
        assertEquals(State.RUNNING, TimerStore.timer(context, a.id).state);
        TimerStore.reset(context, a.id);
        assertFalse("Reset shows Ready", TimerStore.timer(context, a.id).isPartlyDone());
        // A Ready timer given a new length stays Ready.
        TimerStore.editTimer(context, a.id, "Bubble bath", 120, null);
        assertEquals(State.PAUSED, TimerStore.timer(context, a.id).state);
        assertFalse(TimerStore.timer(context, a.id).isPartlyDone());
        // Pausing right at its full length still shows Paused.
        TimerStore.resume(context, a.id);
        TimerStore.pause(context, a.id);
        assertTrue(TimerStore.timer(context, a.id).isPartlyDone());
    }

    @Test
    public void aTimerWhoseTimeIsUpOrThatWasStoppedIsNeverChangedOrRestarted() {
        Timer a = TimerStore.start(context, "Toast", 60, null);
        clock.advance(61_000); // up, but not yet marked finished
        assertEquals(TimerStore.EditResult.FINISHED, TimerStore.editTimer(context, a.id, "Toast 2", 600, null));
        assertEquals("Toast", TimerStore.timer(context, a.id).name);
        assertEquals("still announced once", 1, TimerStore.finishDue(context).size());
        assertEquals(TimerStore.EditResult.FINISHED, TimerStore.editTimer(context, a.id, "Toast 2", 600, null));
        assertEquals(State.FINISHED, TimerStore.timer(context, a.id).state);
        assertTrue(TimerStore.finishDue(context).isEmpty());
        TimerStore.remove(context, a.id);
        assertEquals(TimerStore.EditResult.GONE, TimerStore.editTimer(context, a.id, "Toast 2", 600, null));
        assertTrue(TimerStore.timers(context).isEmpty());
        // Impossible names and lengths are refused, as for a new timer.
        Timer b = TimerStore.start(context, "Nap", 600, null);
        for (int bad : new int[]{0, TimerStore.MAX_SECONDS + 1}) {
            try {
                TimerStore.editTimer(context, b.id, "Nap", bad, null);
                org.junit.Assert.fail("refused");
            } catch (TimerStore.TimerException expected) {
                assertEquals(600_000L, TimerStore.timer(context, b.id).totalMillis);
            }
        }
    }

    @Test
    public void changingThePhonesClockDoesNotChangeARunningTimer() {
        Timer t = TimerStore.start(context, "Nap", 3600, null);
        clock.advance(600_000);
        clock.wall += 2 * 3600_000L; // the clock jumps 2 hours (time zone or manual change)
        assertEquals(3_000_000L, TimerStore.timer(context, t.id).remainingMillis(context));
        assertTrue(TimerStore.finishDue(context).isEmpty());
    }

    @Test
    public void afterARestartTheWallClockIsUsed() {
        Timer t = TimerStore.start(context, "Nap", 3600, null);
        clock.boot++;
        clock.elapsed = 20_000; // uptime starts again
        clock.wall += 1000_000;
        assertEquals(2_600_000L, TimerStore.timer(context, t.id).remainingMillis(context));
        clock.wall += 2_600_000;
        assertEquals(1, TimerStore.finishDue(context).size());
    }

    @Test
    public void startingFromARoutineUsesItsNameLengthAndMember() {
        Routine r = TimerStore.addRoutine(context, "  Piano   practice ", 1500, 4L);
        assertEquals("Piano practice", r.name);
        Timer t = TimerStore.startRoutine(context, r.id);
        assertNotNull(t);
        assertEquals("Piano practice", t.name);
        assertEquals(1_500_000L, t.totalMillis);
        assertEquals(4L, (long) t.memberId);
        assertEquals(r.id, (long) t.routineId);
        // Editing or deleting the routine leaves the running timer as it is.
        TimerStore.updateRoutine(context, r.id, "Guitar", 60, null);
        assertEquals("Piano practice", TimerStore.timer(context, t.id).name);
        TimerStore.deleteRoutine(context, r.id);
        assertNotNull(TimerStore.timer(context, t.id));
        assertNull(TimerStore.startRoutine(context, r.id));
    }

    @Test
    public void routinesCanBeMoved() {
        List<Routine> r = TimerStore.routines(context);
        assertTrue(TimerStore.moveRoutine(context, r.get(2).id, -1));
        assertFalse(TimerStore.moveRoutine(context, r.get(0).id, -1));
        assertEquals(List.of("Get Ready 900", "Clean Up 1800", "Screen Time 3600"), names(TimerStore.routines(context)));
    }

    @Test
    public void removingAFamilyMemberKeepsTheirRoutinesAndTimers() {
        Routine r = TimerStore.addRoutine(context, "Reading", 1200, 3L);
        Timer t = TimerStore.start(context, "Bath", 600, 3L);
        Timer other = TimerStore.start(context, "Teeth", 120, 5L);
        TimerStore.forgetMember(context, 3L);
        assertNull(TimerStore.routines(context).get(3).memberId);
        assertEquals("Reading", TimerStore.routines(context).get(3).name);
        assertNull(TimerStore.timer(context, t.id).memberId);
        assertEquals(5L, (long) TimerStore.timer(context, other.id).memberId);
        assertEquals(r.id, TimerStore.routines(context).get(3).id);
    }

    // ---------- Limits ----------

    @Test
    public void tenTimersAtMostAndNothingIsRemovedWhenFull() {
        for (int i = 1; i <= TimerStore.MAX_TIMERS; i++) {
            TimerStore.start(context, "Timer " + i, i, null);
        }
        clock.advance(100_000); // all finished: Finished cards still count until dismissed
        TimerStore.finishDue(context);
        try {
            TimerStore.start(context, "One more", 60, null);
            fail();
        } catch (TimerException e) {
            assertEquals(TimerException.Reason.TOO_MANY_TIMERS, e.reason);
            assertTrue(e.getMessage().contains("10"));
        }
        assertEquals(10, TimerStore.timers(context).size());
        TimerStore.remove(context, TimerStore.timers(context).get(0).id);
        assertNotNull(TimerStore.start(context, "One more", 60, null));
    }

    @Test
    public void fiftyRoutinesAtMost() {
        while (TimerStore.routines(context).size() < TimerStore.MAX_ROUTINES) {
            TimerStore.addRoutine(context, "R", 60, null);
        }
        try {
            TimerStore.addRoutine(context, "One more", 60, null);
            fail();
        } catch (TimerException e) {
            assertEquals(TimerException.Reason.TOO_MANY_ROUTINES, e.reason);
        }
        assertEquals(50, TimerStore.routines(context).size());
    }

    @Test
    public void lengthsFromOneSecondTo235959AndANameAreNeeded() {
        assertEquals(1, TimerStore.addRoutine(context, "Short", 1, null).seconds);
        assertEquals(86_399, TimerStore.addRoutine(context, "Long", 86_399, null).seconds);
        assertEquals(86_399_000L, TimerStore.start(context, "Long", 86_399, null).totalMillis);
        int[] bad = {0, -5, 86_400};
        for (int seconds : bad) {
            try {
                TimerStore.start(context, "Bad", seconds, null);
                fail("refused: " + seconds);
            } catch (TimerException e) {
                assertEquals(TimerException.Reason.DURATION, e.reason);
            }
        }
        try {
            TimerStore.addRoutine(context, "   ", 60, null);
            fail();
        } catch (TimerException e) {
            assertEquals(TimerException.Reason.NAME_REQUIRED, e.reason);
        }
        assertEquals(40, TimerStore.addRoutine(context, "x".repeat(60), 60, null).name.length());
        assertEquals("nothing half-saved", 1, TimerStore.timers(context).size());
    }

    @Test
    public void otherTimerSettingsAreLeftAlone() {
        prefs.edit().putBoolean("some_other_setting", true).putInt("minutes_get_ready", 12).commit();
        TimerStore.start(context, "Teeth", 60, null);
        assertTrue(prefs.getBoolean("some_other_setting", false));
        assertEquals(12, prefs.getInt("minutes_get_ready", 0));
    }
}
