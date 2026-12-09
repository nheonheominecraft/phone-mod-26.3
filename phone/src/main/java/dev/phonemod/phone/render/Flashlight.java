package dev.phonemod.phone.render;

import dev.phonemod.phone.Phone;
import dev.phonemod.phone.Sounds;

/** The phone's flashlight (Control Center / lock screen). */
public final class Flashlight {
    private static boolean on;

    private Flashlight() {}

    public static boolean on() { return on; }

    /** lit right now: switched on and the phone is out */
    public static boolean lit() { return on && Phone.get().mode() != Phone.Mode.AWAY; }

    public static void toggle() {
        on = !on;
        Sounds.play(Sounds.TAP, on ? 1.5f : 1.2f, 0.5f);
    }
}
