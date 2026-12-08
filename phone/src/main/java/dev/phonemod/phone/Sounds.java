package dev.phonemod.phone;

import dev.phonemod.phone.data.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;

/** The phone's own sounds (assets/phone/sounds). They play only for you, never in the world. */
public final class Sounds {
    public static final SoundEvent BEEP = of("beep");
    public static final SoundEvent CLOSE = of("close");
    public static final SoundEvent COIN = of("coin");
    public static final SoundEvent CONNECT = of("connect");
    public static final SoundEvent DIALING = of("dialing");
    public static final SoundEvent END = of("end");
    public static final SoundEvent KEY_DELETE = of("key_delete");
    public static final SoundEvent LOCK = of("lock");
    public static final SoundEvent NOTIFY = of("notify");
    public static final SoundEvent OPEN = of("open");
    public static final SoundEvent RECEIVE = of("receive");
    public static final SoundEvent RINGTONE = of("ringtone");
    public static final SoundEvent SEND = of("send");
    public static final SoundEvent SHUTTER = of("shutter");
    public static final SoundEvent SPARKLE = of("sparkle");
    public static final SoundEvent TAP = of("tap");
    public static final SoundEvent TOGGLE = of("toggle");
    public static final SoundEvent UNLOCK = of("unlock");

    private Sounds() {}

    private static SoundEvent of(String name) {
        return SoundEvent.createVariableRangeEvent(Ids.of(name));
    }

    public static void play(SoundEvent s) { play(s, 1f, 1f); }

    public static void play(SoundEvent s, float pitch, float volume) { start(s, pitch, volume); }

    /** plays and returns the sound so it can be stopped early (or null) */
    public static net.minecraft.client.resources.sounds.SoundInstance start(SoundEvent s, float pitch, float volume) {
        if (!Settings.get().sounds) return null;
        try {
            var inst = SimpleSoundInstance.forUI(s, pitch, volume);
            Minecraft.getInstance().getSoundManager().play(inst);
            return inst;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void stop(net.minecraft.client.resources.sounds.SoundInstance inst) {
        if (inst != null) try { Minecraft.getInstance().getSoundManager().stop(inst); } catch (Throwable ignored) {}
    }

    /** keyboard clicks, only if they're turned on */
    public static void key(boolean delete) {
        if (Settings.get().keyClicks) play(delete ? KEY_DELETE : TAP, 0.95f + (float) Math.random() * 0.1f, 0.6f);
    }
}
