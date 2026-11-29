package com.shajitha.familyapp;

import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.activity.ComponentActivity;
import androidx.activity.EdgeToEdge;
import androidx.activity.SystemBarStyle;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

/**
 * Edge-to-edge for every screen, the same way on Android 5 to 16 (Android 16 no longer lets apps
 * opt out). Content never sits under the status bar, the navigation bar, a camera cutout or the
 * keyboard.
 *
 * <ul>
 *   <li>Screens with a title bar: AppCompat already keeps the title bar and content clear of the
 *   system bars. This adds the Forest Green strip behind the status bar (so the title bar looks the
 *   same as before) and keeps the title bar and content clear of side camera cutouts in landscape.</li>
 *   <li>Home (no title bar): its scrolling content is padded for all of them.</li>
 * </ul>
 */
public final class SystemBars {

    /** Tag of the strip drawn behind the status bar (tests look for it). */
    static final String STATUS_SCRIM_TAG = "familyapp_status_scrim";

    private SystemBars() {
    }

    /** Call before setContentView, for screens with a title bar. */
    public static void forTitleBarScreen(@NonNull ComponentActivity activity) {
        // Light icons on the Forest Green title bar; navigation bar follows the theme.
        EdgeToEdge.enable(activity, SystemBarStyle.dark(Color.TRANSPARENT), navigationStyle(activity));
    }

    /** Call after setContentView: adds the green status-bar strip and handles side cutouts. */
    public static void afterContentView(@NonNull ComponentActivity activity) {
        ViewGroup decor = (ViewGroup) activity.getWindow().getDecorView();
        if (decor.findViewWithTag(STATUS_SCRIM_TAG) != null) {
            return;
        }
        View scrim = new View(activity);
        scrim.setTag(STATUS_SCRIM_TAG);
        scrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        scrim.setBackgroundColor(ContextCompat.getColor(activity, R.color.fa_bar));
        // First child, so it gets the insets first and is drawn behind the screen itself.
        decor.addView(scrim, 0, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, Gravity.TOP));
        View bars = activity.findViewById(androidx.appcompat.R.id.decor_content_parent);
        // Edge-to-edge: AppCompat hands the screen the space taken by the status bar, title bar,
        // navigation bar and keyboard as insets; the screen pads itself by them.
        View content = activity.findViewById(android.R.id.content);
        if (content != null) {
            ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
                @SuppressWarnings("deprecation")
                Insets space = insets.getSystemWindowInsets(); // includes the title bar's height
                v.setPadding(space.left, space.top, space.right, space.bottom);
                return WindowInsetsCompat.CONSUMED;
            });
        }
        ViewCompat.setOnApplyWindowInsetsListener(scrim, (v, insets) -> {
            Insets status = insets.getInsets(WindowInsetsCompat.Type.statusBars());
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp.height != status.top) {
                lp.height = status.top;
                v.setLayoutParams(lp);
            }
            if (bars != null) {
                // AppCompat handles the system bars; side cutouts (landscape) are added here.
                Insets cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout());
                Insets system = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                bars.setPadding(Math.max(0, cutout.left - system.left), 0, Math.max(0, cutout.right - system.right), 0);
            }
            return insets; // not consumed: the screen still gets them
        });
        ViewCompat.requestApplyInsets(decor);
    }

    /** For Home, which has no title bar: call before setContentView. */
    public static void forHomeScreen(@NonNull ComponentActivity activity) {
        boolean night = (activity.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        // Status bar over the cream (or dark) background: dark icons in light mode, light in dark mode.
        EdgeToEdge.enable(activity, night ? SystemBarStyle.dark(Color.TRANSPARENT)
                : SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT), navigationStyle(activity));
    }

    /**
     * Pads a scrolling view so its content starts below the status bar and can be scrolled clear
     * of the navigation bar, cutouts and keyboard. Keeps the view's own padding.
     */
    public static void padForSystemBars(@NonNull View view) {
        int left = view.getPaddingLeft(), top = view.getPaddingTop(), right = view.getPaddingRight(), bottom = view.getPaddingBottom();
        if (view instanceof ViewGroup) {
            ((ViewGroup) view).setClipToPadding(false);
        }
        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets i = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            v.setPadding(left + i.left, top + i.top, right + i.right, bottom + i.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.requestApplyInsets(view);
    }

    private static SystemBarStyle navigationStyle(ComponentActivity activity) {
        // Gesture navigation: fully transparent. Three-button navigation: a light or dark scrim.
        return SystemBarStyle.auto(ContextCompat.getColor(activity, R.color.nav_scrim_light),
                ContextCompat.getColor(activity, R.color.nav_scrim_dark));
    }
}
