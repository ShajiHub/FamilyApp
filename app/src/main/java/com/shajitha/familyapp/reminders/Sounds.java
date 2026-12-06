package com.shajitha.familyapp.reminders;

import android.content.ContentResolver;
import android.content.Context;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.net.Uri;

import androidx.annotation.NonNull;


/** FamilyApp's gentle chime (res/raw/gentle_chime.wav, made for FamilyApp, no licence needed). */
public final class Sounds {

    private Sounds() {
    }

    public static Uri chimeUri(@NonNull Context context) {
        // By name, not number: the link stays valid in every build (notification channels keep it).
        return Uri.parse(ContentResolver.SCHEME_ANDROID_RESOURCE + "://" + context.getPackageName() + "/raw/gentle_chime");
    }

    /**
     * The chime when a timer finishes on screen, only if the phone's sound settings allow it: not in
     * Silent or Vibrate, and during Do Not Disturb only if the family's Do Not Disturb settings let
     * alarms through (as Android does for the timer notification). Never overrides them.
     */
    public static void playTimerChime(@NonNull Context context) {
        if (soundAllowed(context)) {
            playChime(context);
        }
    }

    /** Whether the phone is set to make sounds now (ringer on, Do Not Disturb off). */
    static boolean soundAllowed(@NonNull Context context) {
        android.media.AudioManager audio = (android.media.AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (audio != null && audio.getRingerMode() != android.media.AudioManager.RINGER_MODE_NORMAL) {
            return false;
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            android.app.NotificationManager nm = context.getSystemService(android.app.NotificationManager.class);
            if (nm == null) {
                return true;
            }
            switch (nm.getCurrentInterruptionFilter()) {
                case android.app.NotificationManager.INTERRUPTION_FILTER_NONE:
                    return false; // total silence
                case android.app.NotificationManager.INTERRUPTION_FILTER_ALARMS:
                    return true; // alarms only
                case android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY:
                    return android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.P
                            || (nm.getNotificationPolicy().priorityCategories
                            & android.app.NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS) != 0;
                default:
                    return true;
            }
        }
        return true;
    }

    /**
     * Plays the chime once (Settings' preview, and the Timer on screen). It uses the notification
     * sound volume, so Silent and Do Not Disturb apply as for any notification. Never throws.
     */
    public static void playChime(@NonNull Context context) {
        try {
            MediaPlayer player = new MediaPlayer();
            player.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            player.setDataSource(context.getApplicationContext(), chimeUri(context));
            player.setOnCompletionListener(MediaPlayer::release);
            player.setOnErrorListener((mp, what, extra) -> {
                mp.release();
                return true;
            });
            player.setOnPreparedListener(MediaPlayer::start);
            player.prepareAsync();
        } catch (Exception ignored) {
            // No sound is fine; the screen still shows "Time Up".
        }
    }
}
