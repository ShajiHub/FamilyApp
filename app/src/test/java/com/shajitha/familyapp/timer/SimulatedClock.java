package com.shajitha.familyapp.timer;

import android.content.Context;
import android.os.SystemClock;

/** For screen tests: follows Robolectric's simulated phone time, which tests move forward with idleFor. */
public final class SimulatedClock implements TimerStore.Clock {
    private static final long WALL_AT_START = 1_800_000_000_000L;

    @Override
    public long wallMillis() {
        return WALL_AT_START + SystemClock.elapsedRealtime();
    }

    @Override
    public long elapsedMillis() {
        return SystemClock.elapsedRealtime();
    }

    @Override
    public int bootCount(Context context) {
        return 1;
    }

    /** Use it for this test (TimerStore.resetForTests puts the real clock back). */
    public static void use() {
        TimerStore.clock = new SimulatedClock();
    }
}
