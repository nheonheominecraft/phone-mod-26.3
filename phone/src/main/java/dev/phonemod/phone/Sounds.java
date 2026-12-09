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
        volume *= Math.max(0f, Math.min(1f, Settings.get().volume));
        if (volume <= 0.01f) return null;
        try {
            var inst = SimpleSoundInstance.forUI(s, pitch, volume);
            Minecraft.getInstance().getSoundManager().play(inst);
            // people nearby hear your phone too (but never your calls)
            if (s == NOTIFY || s == SEND || s == SHUTTER || s == LOCK || s == UNLOCK || s == BEEP || s == SPARKLE)
                dev.phonemod.phone.net.Nearby.share(s, pitch, volume, null);
            return inst;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static void stop(net.minecraft.client.resources.sounds.SoundInstance inst) {
        if (inst != null && inst == ringInst) { ringInst = null; dev.phonemod.phone.net.Nearby.shareStop("ring"); }
        if (inst != null) try { Minecraft.getInstance().getSoundManager().stop(inst); } catch (Throwable ignored) {}
    }

    // ---------- notifications, ringtones and Do Not Disturb ----------

    /** a message/notification sound, quieter or silent with Do Not Disturb */
    public static void notifySound(float volume) {
        int dnd = Settings.get().dnd;
        if (dnd == 2) return;
        play(NOTIFY, 1f, volume * (dnd == 1 ? 0.25f : 1f));
    }

    /** ringtones you can pick in Settings: the phone's own, or any music disc */
    public static final String[][] RINGTONES = {
        {"default", "Marimba (Default)"}, {"13", "13"}, {"cat", "Cat"}, {"blocks", "Blocks"}, {"chirp", "Chirp"},
        {"far", "Far"}, {"mall", "Mall"}, {"mellohi", "Mellohi"}, {"stal", "Stal"}, {"strad", "Strad"},
        {"ward", "Ward"}, {"11", "11"}, {"wait", "Wait"}, {"pigstep", "Pigstep"}, {"otherside", "Otherside"},
        {"5", "5"}, {"relic", "Relic"}, {"creator", "Creator"}, {"creator_music_box", "Creator (Music Box)"},
        {"precipice", "Precipice"}, {"tears", "Tears"}, {"lava_chicken", "Lava Chicken"},
    };

    public static String ringtoneName(String id) {
        for (String[] r : RINGTONES) if (r[0].equals(id)) return r[1];
        return RINGTONES[0][1];
    }

    public static SoundEvent ringtone(String id) {
        if (id == null || id.equals("default")) return RINGTONE;
        return SoundEvent.createVariableRangeEvent(net.minecraft.resources.Identifier.withDefaultNamespace("music_disc." + id));
    }

    /** starts the chosen ringtone (respecting Do Not Disturb); stop it with {@link #stop} */
    public static net.minecraft.client.resources.sounds.SoundInstance startRingtone() {
        int dnd = Settings.get().dnd;
        if (dnd == 2) return null;
        SoundEvent ev = ringtone(Settings.get().ringtone);
        float vol = dnd == 1 ? 0.25f : 0.9f;
        ringInst = start(ev, 1f, vol);
        if (ringInst != null) dev.phonemod.phone.net.Nearby.share(ev, 1f, vol, "ring");
        return ringInst;
    }

    private static net.minecraft.client.resources.sounds.SoundInstance ringInst;

    public static boolean playing(net.minecraft.client.resources.sounds.SoundInstance inst) {
        try { return inst != null && Minecraft.getInstance().getSoundManager().isActive(inst); } catch (Throwable t) { return false; }
    }

    /** keyboard clicks, only if they're turned on */
    public static void key(boolean delete) {
        if (Settings.get().keyClicks) play(delete ? KEY_DELETE : TAP, 0.95f + (float) Math.random() * 0.1f, 0.6f);
    }
}
