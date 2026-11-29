package com.shajitha.familyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.shajitha.familyapp.data.AppDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.annotation.Config;

/**
 * Edge-to-edge (required when targeting Android 16): every screen keeps its content clear of the
 * status bar, navigation bar and camera cutouts, and the title bar keeps its green status strip.
 */
@RunWith(AndroidJUnit4.class)
@Config(qualifiers = "w411dp-h891dp-xxhdpi")
public class SystemBarsTest {

    private static final int STATUS = 140, NAV = 63, CUTOUT = 100;

    @Before
    public void setUp() {
        AppDatabase.useDirectExecutorsForTests();
        AppDatabase.resetForTests();
    }

    @After
    public void tearDown() {
        AppDatabase.resetForTests();
    }

    private static WindowInsetsCompat insets(int cutoutLeft) {
        return new WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS, 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, NAV))
                .setInsets(WindowInsetsCompat.Type.displayCutout(), Insets.of(cutoutLeft, 0, 0, 0))
                .build();
    }

    /** Sends the insets through the whole window, then lays it out. */
    private static void apply(Activity a, WindowInsetsCompat insets) {
        View decor = a.getWindow().getDecorView();
        ViewCompat.dispatchApplyWindowInsets(decor, insets);
        decor.measure(View.MeasureSpec.makeMeasureSpec(1233, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(2673, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, 1233, 2673);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private static int[] window(View v) {
        int[] xy = new int[2];
        v.getLocationInWindow(xy);
        return xy;
    }

    @Test
    public void titleBarScreensKeepContentClearOfTheSystemBars() {
        for (Class<?> screen : new Class<?>[]{ToDoList.class, CheckList.class, RemindersActivity.class, SettingsActivity.class}) {
            @SuppressWarnings("unchecked")
            Class<Activity> cls = (Class<Activity>) screen;
            try (ActivityScenario<Activity> s = ActivityScenario.launch(cls)) {
                s.onActivity(a -> {
                    apply(a, insets(0));
                    View scrim = a.getWindow().getDecorView().findViewWithTag(SystemBars.STATUS_SCRIM_TAG);
                    assertNotNull(screen.getSimpleName(), scrim);
                    assertEquals("green strip behind the status bar", STATUS, scrim.getHeight());
                    View content = ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
                    int top = window(content)[1];
                    int bottom = top + content.getHeight();
                    View titleBar = a.findViewById(androidx.appcompat.R.id.action_bar_container);
                    assertEquals("title bar just below the status bar", STATUS, window(titleBar)[1]);
                    assertTrue(screen.getSimpleName() + " content below the title bar: " + top, top >= STATUS + titleBar.getHeight());
                    assertTrue(screen.getSimpleName() + " content above the navigation bar: " + bottom, bottom <= 2673 - NAV);
                });
            }
        }
    }

    @Test
    public void sideCutoutsAreAvoidedInLandscape() {
        try (ActivityScenario<ToDoList> s = ActivityScenario.launch(ToDoList.class)) {
            s.onActivity(a -> {
                apply(a, insets(CUTOUT));
                View content = ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
                assertTrue("content clear of the cutout", window(content)[0] >= CUTOUT);
                View titleBar = a.findViewById(androidx.appcompat.R.id.action_bar_container);
                assertTrue("title bar clear of the cutout", window(titleBar)[0] >= CUTOUT);
            });
        }
    }

    @Test
    public void homeScrollsClearOfTheSystemBars() {
        try (ActivityScenario<MainActivity> s = ActivityScenario.launch(MainActivity.class)) {
            s.onActivity(a -> {
                View root = ((ViewGroup) a.findViewById(android.R.id.content)).getChildAt(0);
                int top = root.getPaddingTop(), bottom = root.getPaddingBottom();
                apply(a, insets(0));
                assertEquals(top + STATUS, root.getPaddingTop());
                assertEquals(bottom + NAV, root.getPaddingBottom());
                // Applying again (rotation, keyboard) doesn't add the insets twice.
                apply(a, insets(0));
                assertEquals(top + STATUS, root.getPaddingTop());
            });
        }
    }
}
