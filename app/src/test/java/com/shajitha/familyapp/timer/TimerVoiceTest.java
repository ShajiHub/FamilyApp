package com.shajitha.familyapp.timer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Application;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.media.AudioManager;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.Voice;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.shajitha.familyapp.reminders.ReminderSettings;
import com.shajitha.familyapp.reminders.Sounds;
import com.shajitha.familyapp.timer.TimerStore.State;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.shadows.ShadowAlarmManager;
import org.robolectric.shadows.ShadowTextToSpeech;

import java.time.Duration;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Step 4: the optional voice that says a finished timer's name. */
@RunWith(AndroidJUnit4.class)
public class TimerVoiceTest {

    private Context context;
    private TimerStoreTest.FakeClock clock;
    private int quiet;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        TimerStore.resetForTests(context);
        TimerAlarms.resetForTests(context);
        ShadowTextToSpeech.reset();
        clock = new TimerStoreTest.FakeClock();
        TimerStore.clock = clock;
        shadowOf((Application) context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS);
        ShadowAlarmManager.setCanScheduleExactAlarms(true);
        ReminderSettings.setTimerAlerts(context, true);
        Sounds.chimesForTests = 0;
        quiet = 0;
    }

    @After
    public void tearDown() {
        TimerStore.resetForTests(context);
        TimerAlarms.resetForTests(context);
        ShadowTextToSpeech.reset();
    }

    // ---------- Helpers ----------

    private static void idle(long millis) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(millis));
    }

    private static Voice voice(Locale locale, boolean network, Set<String> features) {
        return new Voice(locale.toString() + (network ? "-net" : "-local"), locale, Voice.QUALITY_HIGH,
                Voice.LATENCY_NORMAL, network, features);
    }

    /** An English voice installed on the phone. */
    private static void offlineEnglishVoice() {
        ShadowTextToSpeech.addVoice(voice(Locale.US, false, new HashSet<>()));
    }

    private static ShadowTextToSpeech engine() {
        TextToSpeech t = ShadowTextToSpeech.getLastTextToSpeechInstance();
        assertNotNull("the voice was started", t);
        return shadowOf(t);
    }

    /** The phone's speech app reports whether it is ready. */
    private static void engineReady(int status) {
        idle(0);
        engine().getOnInitListener().onInit(status);
        idle(0);
    }

    private TimerStore.Timer start(String name, int seconds) {
        return Timers.start(context, name, seconds, null);
    }

    /** The alarm goes off for timers that are now due (FamilyApp in the background). */
    private List<TimerStore.Timer> finishAfter(long millis) {
        clock.advance(millis);
        return TimerAlarms.deliverAndAnnounce(context, () -> quiet++);
    }

    // ---------- Off by default ----------

    @Test
    public void theVoiceIsOffByDefaultAndTimersBehaveAsBefore() {
        assertFalse(ReminderSettings.timerVoice(context));
        offlineEnglishVoice();
        start("Bath", 60);
        start("Story", 600);
        List<TimerStore.Timer> done = finishAfter(60_000);
        idle(10_000);
        assertEquals(1, done.size());
        assertNull("the voice is never started", ShadowTextToSpeech.getLastTextToSpeechInstance());
        assertEquals("finished at once, nothing kept waiting", 1, quiet);
        assertEquals(State.FINISHED, TimerStore.timers(context).get(0).state);
        assertEquals("the other timer keeps running", State.RUNNING, TimerStore.timers(context).get(1).state);
        assertEquals(1, shadowOf(context.getSystemService(NotificationManager.class)).getAllNotifications().size());
        assertEquals("no extra chime from the app (the notification chimes)", 0, Sounds.chimesForTests);
    }

    // ---------- On ----------

    @Test
    public void whenOnTheNameIsSaidOnceAfterTheChimeAndTheVoiceIsReleased() {
        ReminderSettings.setTimerVoice(context, true);
        offlineEnglishVoice();
        start("Brush teeth", 30);
        start("Story", 600);
        finishAfter(30_000);
        engineReady(TextToSpeech.SUCCESS);
        assertNull("waits for the notification's chime", engine().getLastSpokenText());
        idle(TimerVoice.AFTER_CHIME_MS);
        assertEquals(Collections.singletonList("Brush teeth timer has finished."), engine().getSpokenTextList());
        assertFalse("an installed voice, not an online one", engine().getCurrentVoice().isNetworkConnectionRequired());
        idle(100); // the phone finishes speaking
        assertTrue("let go of as soon as it's done", engine().isShutdown());
        assertFalse(TimerVoice.active());
        assertEquals(1, quiet);
        assertEquals("spoken, so no chime instead", 0, Sounds.chimesForTests);
        // Saying it doesn't change the timers.
        assertEquals(State.FINISHED, TimerStore.timers(context).get(0).state);
        assertEquals(State.RUNNING, TimerStore.timers(context).get(1).state);
        // It is never said twice.
        finishAfter(1_000);
        idle(10_000);
        assertEquals(1, engine().getSpokenTextList().size());
    }

    @Test
    public void timersThatFinishTogetherAreSaidInOneSentenceAndLaterOnesWaitTheirTurn() {
        ReminderSettings.setTimerVoice(context, true);
        offlineEnglishVoice();
        start("Bath", 60);
        start("Teeth", 60);
        start("Pyjamas", 60);
        start("Story", 62);
        finishAfter(60_000);
        engineReady(TextToSpeech.SUCCESS);
        TextToSpeech first = ShadowTextToSpeech.getLastTextToSpeechInstance();
        // Another finishes while the first sentence is still waiting: same voice, in turn.
        finishAfter(2_000);
        idle(TimerVoice.AFTER_CHIME_MS * 2);
        assertEquals("one voice for both", first, ShadowTextToSpeech.getLastTextToSpeechInstance());
        assertEquals(java.util.Arrays.asList("3 timers have finished: Bath, Teeth and Pyjamas.",
                "Story timer has finished."), engine().getSpokenTextList());
        assertEquals("added to the queue, never cutting the other off", TextToSpeech.QUEUE_ADD, engine().getQueueMode());
        idle(100);
        assertTrue(engine().isShutdown());
        assertEquals(2, quiet);
    }

    @Test
    public void onTheTimerScreenTheChimeAndVoiceComeOnceWhicheverNoticesFirst() {
        ReminderSettings.setTimerVoice(context, true);
        offlineEnglishVoice();
        TimerAlarms.screenVisible = true;
        start("Bath", 60);
        finishAfter(60_000); // the screen's own check
        assertEquals("the screen's chime", 1, Sounds.chimesForTests);
        new TimerAlarms.Receiver().onReceive(context, new Intent(TimerAlarms.ACTION_TIMERS_DUE)); // the alarm, just after
        engineReady(TextToSpeech.SUCCESS);
        idle(TimerVoice.AFTER_CHIME_MS + 100);
        assertEquals(Collections.singletonList("Bath timer has finished."), engine().getSpokenTextList());
        assertEquals("one chime only", 1, Sounds.chimesForTests);
        assertTrue(shadowOf(context.getSystemService(NotificationManager.class)).getAllNotifications().isEmpty());
    }

    // ---------- Silent, Do Not Disturb, calls and privacy ----------

    @Test
    public void silentVibrateAndDoNotDisturbKeepItQuiet() {
        ReminderSettings.setTimerVoice(context, true);
        offlineEnglishVoice();
        AudioManager audio = context.getSystemService(AudioManager.class);
        NotificationManager nm = context.getSystemService(NotificationManager.class);

        audio.setRingerMode(AudioManager.RINGER_MODE_SILENT);
        start("Bath", 60);
        finishAfter(60_000);
        audio.setRingerMode(AudioManager.RINGER_MODE_VIBRATE);
        start("Teeth", 60);
        finishAfter(60_000);
        audio.setRingerMode(AudioManager.RINGER_MODE_NORMAL);
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE);
        start("Story", 60);
        finishAfter(60_000);
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL);
        audio.setMode(AudioManager.MODE_IN_CALL);
        start("Nap", 60);
        finishAfter(60_000);
        idle(10_000);
        assertNull("nothing said", ShadowTextToSpeech.getLastTextToSpeechInstance());
        assertEquals("and no chime instead", 0, Sounds.chimesForTests);
        assertEquals(4, quiet);
        assertEquals("all still marked as finished", 4, Timers.finished(context).size());

        // Do Not Disturb that lets alarms through: said, as Android lets the timer through.
        audio.setMode(AudioManager.MODE_NORMAL);
        nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS);
        start("Cake", 60);
        finishAfter(60_000);
        engineReady(TextToSpeech.SUCCESS);
        idle(TimerVoice.AFTER_CHIME_MS + 100);
        assertEquals(Collections.singletonList("Cake timer has finished."), engine().getSpokenTextList());
    }

    @Test
    public void onALockedPhoneNamesAreOnlySaidIfLockScreenDetailsAreOn() {
        ReminderSettings.setTimerVoice(context, true);
        offlineEnglishVoice();
        shadowOf(context.getSystemService(KeyguardManager.class)).setKeyguardLocked(true);
        start("Secret present", 60);
        start("Bath", 60);
        finishAfter(60_000);
        engineReady(TextToSpeech.SUCCESS);
        idle(TimerVoice.AFTER_CHIME_MS + 100);
        assertEquals(Collections.singletonList("2 FamilyApp timers have finished."), engine().getSpokenTextList());

        ReminderSettings.setLockScreenDetails(context, true);
        start("Teeth", 60);
        finishAfter(60_000);
        engineReady(TextToSpeech.SUCCESS);
        idle(TimerVoice.AFTER_CHIME_MS + 100);
        assertEquals(Collections.singletonList("Teeth timer has finished."), engine().getSpokenTextList());
    }

    // ---------- No voice available ----------

    @Test
    public void withoutASpeechAppTheChimePlaysInstead() {
        ReminderSettings.setTimerVoice(context, true);
        ReminderSettings.setTimerSound(context, false); // so the notification itself is quiet
        offlineEnglishVoice();
        start("Bath", 60);
        finishAfter(60_000);
        engineReady(TextToSpeech.ERROR);
        assertTrue(engine().isShutdown());
        assertTrue(engine().getSpokenTextList().isEmpty());
        assertEquals("the gentle chime instead", 1, Sounds.chimesForTests);
        assertEquals(1, quiet);
        assertEquals(State.FINISHED, TimerStore.timers(context).get(0).state);
    }

    @Test
    public void onlineOrNotDownloadedVoicesAreNeverUsed() {
        ReminderSettings.setTimerVoice(context, true);
        ReminderSettings.setTimerSound(context, false);
        ShadowTextToSpeech.addVoice(voice(Locale.US, true, new HashSet<>())); // needs the internet
        Set<String> notInstalled = new HashSet<>();
        notInstalled.add(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED);
        ShadowTextToSpeech.addVoice(voice(Locale.UK, false, notInstalled)); // would need downloading
        ShadowTextToSpeech.addVoice(voice(Locale.FRANCE, false, new HashSet<>())); // not English
        start("Bath", 60);
        finishAfter(60_000);
        engineReady(TextToSpeech.SUCCESS);
        idle(10_000);
        assertTrue("nothing said", engine().getSpokenTextList().isEmpty());
        assertTrue(engine().isShutdown());
        assertEquals("the chime instead", 1, Sounds.chimesForTests);
    }

    @Test
    public void ifTheChimeAlreadyPlayedItIsNotPlayedAgain() {
        ReminderSettings.setTimerVoice(context, true);
        TimerAlarms.screenVisible = true; // chime on (default) from the Timer screen
        start("Bath", 60);
        finishAfter(60_000);
        engineReady(TextToSpeech.SUCCESS); // but no voice installed
        idle(10_000);
        assertEquals(1, Sounds.chimesForTests);
        assertTrue(engine().isShutdown());
    }

    @Test
    public void aSpeechAppThatNeverAnswersIsLetGoAfterAFewSeconds() {
        ReminderSettings.setTimerVoice(context, true);
        ReminderSettings.setTimerSound(context, false);
        offlineEnglishVoice();
        start("Bath", 60);
        finishAfter(60_000);
        idle(TimerVoice.GIVE_UP_MS - 100);
        assertEquals("still waiting", 0, quiet);
        idle(200);
        assertTrue(engine().isShutdown());
        assertEquals("the alarm's receiver is allowed to finish", 1, quiet);
        assertEquals("the chime instead", 1, Sounds.chimesForTests);
        engine().getOnInitListener().onInit(TextToSpeech.SUCCESS); // too late: ignored
        idle(5_000);
        assertTrue(engine().getSpokenTextList().isEmpty());
    }

    // ---------- Settings' preview ----------

    @Test
    public void hearTheVoiceSaysAnExampleOrExplainsThatNoVoiceIsInstalled() {
        boolean[] result = new boolean[2];
        TimerVoice.preview(context, available -> {
            result[0] = true;
            result[1] = available;
        });
        engineReady(TextToSpeech.SUCCESS); // no voices installed
        assertTrue(result[0]);
        assertFalse(result[1]);
        assertEquals("Settings explains instead of chiming", 0, Sounds.chimesForTests);
        assertFalse("never switched on by trying it", ReminderSettings.timerVoice(context));

        offlineEnglishVoice();
        result[0] = false;
        TimerVoice.preview(context, available -> {
            result[0] = true;
            result[1] = available;
        });
        engineReady(TextToSpeech.SUCCESS);
        assertTrue(result[1]);
        assertEquals(Collections.singletonList("Brush teeth timer has finished."), engine().getSpokenTextList());
        idle(100);
        assertTrue(engine().isShutdown());
    }

    // ---------- Reminders untouched ----------

    @Test
    public void theVoiceUsesNoAlarmOfItsOwn() {
        ReminderSettings.setTimerVoice(context, true);
        offlineEnglishVoice();
        start("Bath", 60);
        start("Story", 600);
        ShadowAlarmManager alarms = shadowOf(context.getSystemService(AlarmManager.class));
        finishAfter(60_000);
        engineReady(TextToSpeech.SUCCESS);
        idle(TimerVoice.AFTER_CHIME_MS + 100);
        assertEquals("only the one timer alarm, for Story", 1, alarms.getScheduledAlarms().size());
        PendingIntent ours = TimerAlarms.pendingIntent(context);
        assertEquals(ours, alarms.getScheduledAlarms().get(0).operation);
    }
}
