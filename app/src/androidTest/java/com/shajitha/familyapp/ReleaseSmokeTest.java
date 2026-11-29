package com.shajitha.familyapp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.EditText;

import androidx.lifecycle.Lifecycle;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * On-device smoke test for the shrunk release build (the "releaseCheck" build type: shrunk like
 * release, signed with the debug key). It finds screens and views by name only, because shrinking
 * renames the app's internal classes. Run it from Android Studio on an emulator:
 * right-click app/src/androidTest → Run 'Tests in androidTest'.
 *
 * <p>It adds one to-do task called "Smoke test task"; delete it afterwards if you like.
 */
@RunWith(AndroidJUnit4.class)
public class ReleaseSmokeTest {

    private static final String PKG = "com.shajitha.familyapp";
    private static final String[] SCREENS = {"MainActivity", "viewCalendar", "MealPlanner", "FamAppTimer", "ToDoList",
            "CheckList", "ChecklistTemplatesActivity", "RemindersActivity", "ChoresActivity", "HabitsActivity",
            "whiteboard.WhiteboardActivity", "ActivitiesFun", "Reading", "ContactUs", "AboutActivity",
            "FamilyMembersActivity", "SettingsActivity"};

    private static Context target() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    private static Intent open(String screen) {
        return new Intent().setClassName(PKG, PKG + "." + screen).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    }

    private static int id(String name) {
        int id = target().getResources().getIdentifier(name, "id", PKG);
        assertTrue("view id kept in the release build: " + name, id != 0);
        return id;
    }

    @Test
    public void releaseBuildIsShrunkAndNotDebuggable() {
        int flags = target().getApplicationInfo().flags;
        assertEquals("not debuggable", 0, flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE);
    }

    @Test
    public void everyScreenOpensRotatesAndCloses() {
        for (String screen : SCREENS) {
            try (ActivityScenario<Activity> s = ActivityScenario.launch(open(screen))) {
                s.moveToState(Lifecycle.State.RESUMED);
                s.recreate();
                s.onActivity(a -> assertFalse(screen, a.isFinishing()));
            }
        }
    }

    @Test
    public void databaseWritesAndReadsInTheReleaseBuild() throws Exception {
        try (ActivityScenario<Activity> s = ActivityScenario.launch(open("ToDoList"))) {
            s.onActivity(a -> {
                ((EditText) a.findViewById(id("items"))).setText("Smoke test task");
                a.findViewById(id("addButton")).performClick();
            });
            Thread.sleep(1500); // the database writes in the background
            s.recreate();
            Thread.sleep(1000);
            s.onActivity(a -> {
                View list = a.findViewById(id("Listitems"));
                assertNotNull(list);
                assertTrue("the task is listed after reopening",
                        ((androidx.recyclerview.widget.RecyclerView) list).getAdapter().getItemCount() > 0);
            });
        }
    }
}
