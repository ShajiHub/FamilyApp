package com.shajitha.familyapp.timer;

import android.app.KeyguardManager;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.VisibleForTesting;

import com.shajitha.familyapp.R;
import com.shajitha.familyapp.reminders.ReminderSettings;
import com.shajitha.familyapp.reminders.Sounds;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Optional voice: says the timer's name aloud when it finishes ("Brush teeth timer has finished"),
 * with Android's own Text-to-Speech. Off unless the family switches it on in Settings.
 *
 * <ul>
 *   <li>Only an offline voice already installed on the phone is used: nothing is sent over the
 *       internet and nothing is downloaded. Without one, the gentle chime plays instead.</li>
 *   <li>Timers that finish together are said in one sentence; later ones wait their turn, so voices
 *       never talk over each other.</li>
 *   <li>Silent, Vibrate and Do Not Disturb are respected exactly as for the chime, and nothing is
 *       said during a phone call. On a locked phone, timer names are only said if "Show details on
 *       the lock screen" is on.</li>
 *   <li>Best effort: no foreground service and no extra permission. The voice is released as soon as
 *       it has finished speaking, or after {@link #GIVE_UP_MS} at the latest.</li>
 * </ul>
 */
public final class TimerVoice {

    /** Lets the chime (1.8 s) finish before the voice starts. */
    static final long AFTER_CHIME_MS = 1_900;
    /** The longest the voice is kept: an alarm's receiver must finish within 10 seconds. */
    static final long GIVE_UP_MS = 9_000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // Main thread only.
    @Nullable private static TextToSpeech tts;
    private static boolean ready;
    private static int utteranceCount;
    private static final List<Pending> waiting = new ArrayList<>();
    private static final List<String> speaking = new ArrayList<>();
    private static final List<Runnable> whenQuiet = new ArrayList<>();
    private static boolean chimeNeededIfNoVoice;
    @Nullable private static Context appContext;
    private static final Runnable giveUp = () -> release(false);
    private static final Runnable speakLater = TimerVoice::speakWaiting;

    private static final class Pending {
        final String text;
        final long notBefore;

        Pending(String text, long notBefore) {
            this.text = text;
            this.notBefore = notBefore;
        }
    }

    private TimerVoice() {
    }

    /**
     * Says the names of the timers that just finished, if the voice is switched on and sound is
     * allowed now. Call on the main thread. {@code whenQuiet} runs once when there is nothing more to
     * say (straight away if nothing is said).
     *
     * @param chimed      whether the chime has just played (the voice then waits for it; if no voice
     *                    is available, the chime is not played twice)
     * @param mayBeLocked true when not on the Timer screen: names are kept private on a locked phone
     */
    public static void announce(@NonNull Context context, @NonNull List<TimerStore.Timer> done, boolean chimed,
                                boolean mayBeLocked, @Nullable Runnable whenQuiet) {
        if (done.isEmpty() || !ReminderSettings.timerVoice(context) || !mayTalk(context)) {
            runNow(whenQuiet);
            return;
        }
        boolean hideNames = mayBeLocked && !ReminderSettings.lockScreenDetails(context) && locked(context);
        say(context, sentence(context, done, hideNames), chimed, whenQuiet);
    }

    /** Settings' "Hear the voice": the sentence for an example timer, said now. */
    public static void preview(@NonNull Context context, @NonNull Availability result) {
        String text = context.getResources().getQuantityString(R.plurals.timer_voice_finished, 1, 1,
                context.getString(R.string.timer_voice_example));
        previewResult = result;
        say(context, text, false, null);
    }

    /** Tells Settings whether an offline voice could be used. */
    public interface Availability {
        void onResult(boolean available);
    }

    @Nullable private static Availability previewResult;

    // ---------- What is said ----------

    /** "Bath timer has finished." / "2 timers have finished: Bath and Teeth." (or without names). */
    @VisibleForTesting
    static String sentence(@NonNull Context context, @NonNull List<TimerStore.Timer> done, boolean hideNames) {
        int n = done.size();
        if (hideNames) {
            return context.getResources().getQuantityString(R.plurals.timer_voice_finished_private, n, n);
        }
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < n; i++) {
            if (i > 0) {
                names.append(i == n - 1 ? " " + context.getString(R.string.timer_voice_and) + " " : ", ");
            }
            names.append(done.get(i).name);
        }
        return context.getResources().getQuantityString(R.plurals.timer_voice_finished, n, n, names.toString());
    }

    // ---------- When it may be said ----------

    /** Sound allowed (not Silent/Vibrate, Do Not Disturb lets alarms through) and not on a call. */
    @VisibleForTesting
    static boolean mayTalk(@NonNull Context context) {
        if (!Sounds.soundAllowed(context)) {
            return false;
        }
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        return audio == null || (audio.getMode() != AudioManager.MODE_IN_CALL
                && audio.getMode() != AudioManager.MODE_IN_COMMUNICATION);
    }

    private static boolean locked(Context context) {
        KeyguardManager k = (KeyguardManager) context.getSystemService(Context.KEYGUARD_SERVICE);
        return k == null || k.isKeyguardLocked();
    }

    // ---------- Speaking ----------

    private static void say(Context context, String text, boolean chimed, @Nullable Runnable done) {
        appContext = context.getApplicationContext();
        if (done != null) {
            whenQuiet.add(done);
        }
        chimeNeededIfNoVoice |= !chimed;
        waiting.add(new Pending(text, android.os.SystemClock.uptimeMillis() + (chimed ? AFTER_CHIME_MS : 0)));
        MAIN.removeCallbacks(giveUp);
        MAIN.postDelayed(giveUp, GIVE_UP_MS);
        if (tts == null) {
            ready = false;
            try {
                tts = new TextToSpeech(appContext, status -> MAIN.post(() -> onInit(status)));
            } catch (RuntimeException e) {
                tts = null;
                release(true);
            }
            return;
        }
        if (ready) {
            speakWaiting();
        }
    }

    private static void onInit(int status) {
        TextToSpeech t = tts;
        if (t == null) {
            return; // already released
        }
        Voice voice = status == TextToSpeech.SUCCESS ? offlineVoice(t) : null;
        if (voice == null || t.setVoice(voice) != TextToSpeech.SUCCESS) {
            release(true); // no installed offline voice: the chime instead
            return;
        }
        t.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT) // the same volume and rules as the chime
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
        t.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String id) {
            }

            @Override
            public void onDone(String id) {
                MAIN.post(() -> finished(id));
            }

            @Override
            public void onError(String id) {
                MAIN.post(() -> finished(id));
            }

            @Override
            public void onError(String id, int errorCode) {
                MAIN.post(() -> finished(id));
            }
        });
        ready = true;
        Availability r = previewResult;
        previewResult = null;
        if (r != null) {
            r.onResult(true);
        }
        speakWaiting();
    }

    /** Queues what is waiting (each after its chime), one after another. */
    private static void speakWaiting() {
        TextToSpeech t = tts;
        if (t == null || waiting.isEmpty()) {
            return;
        }
        long now = android.os.SystemClock.uptimeMillis();
        Pending next = waiting.get(0);
        if (next.notBefore > now) {
            MAIN.removeCallbacks(speakLater);
            MAIN.postDelayed(speakLater, next.notBefore - now);
            return;
        }
        waiting.remove(0);
        String id = "timer-voice-" + (++utteranceCount);
        Bundle params = new Bundle();
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1f);
        if (t.speak(next.text, TextToSpeech.QUEUE_ADD, params, id) == TextToSpeech.SUCCESS) {
            speaking.add(id);
            chimeNeededIfNoVoice = false; // spoken instead
        }
        if (!waiting.isEmpty()) {
            speakWaiting();
        } else if (speaking.isEmpty()) {
            release(true); // the engine refused: chime instead
        }
    }

    private static void finished(String id) {
        speaking.remove(id);
        if (speaking.isEmpty() && waiting.isEmpty()) {
            release(false);
        }
    }

    /**
     * Lets go of the voice (it uses memory and a connection to the speech app) and runs the waiting
     * callbacks. If nothing could be said, the chime plays instead where sound is allowed.
     */
    private static void release(boolean voiceUnavailable) {
        MAIN.removeCallbacks(giveUp);
        MAIN.removeCallbacks(speakLater);
        TextToSpeech t = tts;
        tts = null;
        ready = false;
        if (t != null) {
            try {
                t.stop();
                t.shutdown();
            } catch (RuntimeException ignored) {
                // already gone
            }
        }
        boolean chime = (voiceUnavailable || !waiting.isEmpty()) && chimeNeededIfNoVoice;
        waiting.clear();
        speaking.clear();
        chimeNeededIfNoVoice = false;
        Availability r = previewResult;
        previewResult = null;
        if (r != null) {
            r.onResult(false); // Settings explains; it plays nothing itself
        } else if (chime && appContext != null && Sounds.soundAllowed(appContext)) {
            Sounds.playChime(appContext);
        }
        List<Runnable> callbacks = new ArrayList<>(whenQuiet);
        whenQuiet.clear();
        for (Runnable each : callbacks) {
            runNow(each);
        }
    }

    /**
     * An English voice installed on the phone that works without the internet (FamilyApp's words are
     * English). The phone's own country is preferred (for example English (India)), then the best quality.
     */
    @Nullable
    @VisibleForTesting
    static Voice offlineVoice(@NonNull TextToSpeech t) {
        Set<Voice> voices;
        try {
            voices = t.getVoices();
        } catch (RuntimeException e) {
            return null;
        }
        if (voices == null) {
            return null;
        }
        String country = Locale.getDefault().getCountry();
        Voice best = null;
        int bestScore = -1;
        for (Voice v : voices) {
            if (v == null || v.getLocale() == null || v.isNetworkConnectionRequired()
                    || !"en".equals(v.getLocale().getLanguage())
                    || (v.getFeatures() != null && v.getFeatures().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED))) {
                continue;
            }
            int score = (country.equals(v.getLocale().getCountry()) ? 1000 : 0) + v.getQuality();
            if (score > bestScore) {
                best = v;
                bestScore = score;
            }
        }
        return best;
    }

    private static void runNow(@Nullable Runnable r) {
        if (r != null) {
            r.run();
        }
    }

    @VisibleForTesting
    static boolean active() {
        return tts != null;
    }

    /** Lets go of any voice left from an earlier test (the test clock stops between tests). */
    @VisibleForTesting
    public static void resetForTests() {
        previewResult = null;
        whenQuiet.clear();
        waiting.clear();
        chimeNeededIfNoVoice = false;
        release(false);
        appContext = null;
        utteranceCount = 0;
    }
}
