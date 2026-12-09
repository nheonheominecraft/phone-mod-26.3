package dev.phonemod.phone.data;

import dev.phonemod.phone.Phone;

/**
 * A pretend battery for the widgets and the status bar: it runs down slowly while the phone is out
 * (slower in Low Power Mode) and charges back up while it's put away. It never runs flat.
 */
public final class Battery {
    private static long last;
    private static boolean charging;

    private Battery() {}

    public static void tick() {
        long now = System.currentTimeMillis();
        if (last == 0) { last = now; return; }
        float dt = (now - last) / 1000f;
        last = now;
        if (dt <= 0 || dt > 5) return;
        Settings s = Settings.get();
        boolean out = Phone.get().visible();
        charging = !out && s.battery < 100f;
        float rate = out ? -(s.performance ? 1f / 90f : 1f / 45f) : 1f / 12f; // % per second
        float before = s.battery;
        s.battery = Math.max(3f, Math.min(100f, s.battery + rate * dt));
        if ((int) before != (int) s.battery && (int) s.battery % 5 == 0) s.save();
    }

    public static int level() { return Math.round(Settings.get().battery); }

    public static boolean charging() { return charging; }

    /** green while charging, red when low, yellow in Low Power Mode */
    public static int color() {
        if (charging) return 0xFF34C759;
        if (Settings.get().performance) return 0xFFFFD60A;
        if (level() <= 20) return 0xFFFF3B30;
        return 0xFF34C759;
    }
}
