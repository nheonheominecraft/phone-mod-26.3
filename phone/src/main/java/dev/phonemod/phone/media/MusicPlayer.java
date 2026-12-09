package dev.phonemod.phone.media;

import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.net.Nearby;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.ChannelAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The Music app's player: plays music discs through the phone (heard by players standing near you),
 * keeps going while the phone is put away, with pause, next / previous, shuffle and repeat.
 */
public final class MusicPlayer {
    /** a song: disc id, title, artist, length (seconds), album colour */
    public record Song(String id, String title, String artist, int seconds, int color) {
        public Identifier disc() { return Identifier.withDefaultNamespace("textures/item/music_disc_" + id + ".png"); }

        public SoundEvent sound() { return SoundEvent.createVariableRangeEvent(Identifier.withDefaultNamespace("music_disc." + id)); }
    }

    public static final List<Song> SONGS = List.of(
        new Song("13", "13", "C418", 178, 0xFF6E6A58),
        new Song("cat", "cat", "C418", 185, 0xFF5BA331),
        new Song("blocks", "blocks", "C418", 345, 0xFFC4532B),
        new Song("chirp", "chirp", "C418", 185, 0xFFB5262A),
        new Song("far", "far", "C418", 174, 0xFF7FBF3E),
        new Song("mall", "mall", "C418", 197, 0xFF6A4FB0),
        new Song("mellohi", "mellohi", "C418", 96, 0xFFB57DC2),
        new Song("stal", "stal", "C418", 150, 0xFF2E2E36),
        new Song("strad", "strad", "C418", 188, 0xFFE8E8E0),
        new Song("ward", "ward", "C418", 251, 0xFF2F6E3A),
        new Song("11", "11", "C418", 71, 0xFF2A2A2A),
        new Song("wait", "wait", "C418", 238, 0xFF3A7BC8),
        new Song("pigstep", "Pigstep", "Lena Raine", 149, 0xFF8E3A2F),
        new Song("otherside", "otherside", "Lena Raine", 195, 0xFF3FA0B0),
        new Song("5", "5", "Samuel Åberg", 178, 0xFF4E8F92),
        new Song("relic", "Relic", "Aaron Cherof", 218, 0xFF4C9AA8),
        new Song("creator", "Creator", "Lena Raine", 176, 0xFFE09A2E),
        new Song("creator_music_box", "Creator (Music Box)", "Lena Raine", 73, 0xFFD9A441),
        new Song("precipice", "Precipice", "Aaron Cherof", 299, 0xFF8E5A3A),
        new Song("tears", "Tears", "Amos Roddy", 175, 0xFF7FA8D8),
        new Song("lava_chicken", "Lava Chicken", "Hyper Potions", 134, 0xFFE0662E));

    private static Song current;
    private static SoundInstance inst;
    private static boolean paused;
    private static long elapsedMs;
    private static List<Song> queue = new ArrayList<>();
    private static int index;
    public static boolean shuffle;
    /** 0 off, 1 the whole list, 2 this song */
    public static int repeat;

    private MusicPlayer() {}

    public static Song current() { return current; }

    public static boolean playing() { return current != null && !paused; }

    public static boolean paused() { return paused; }

    public static long elapsedMs() { return elapsedMs; }

    public static Song song(String id) {
        for (Song s : SONGS) if (s.id.equals(id)) return s;
        return null;
    }

    /** the discs in your inventory */
    public static List<Song> owned() {
        List<Song> out = new ArrayList<>();
        var p = Minecraft.getInstance().player;
        if (p == null) return out;
        var inv = p.getInventory();
        java.util.Set<String> have = new java.util.HashSet<>();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;
            String path = BuiltInRegistries.ITEM.getKey(st.getItem()).getPath();
            if (path.startsWith("music_disc_")) have.add(path.substring("music_disc_".length()));
        }
        for (Song s : SONGS) if (have.contains(s.id)) out.add(s);
        return out;
    }

    /** plays a song, with the list it came from as what plays next */
    public static void play(Song s, List<Song> list) {
        queue = new ArrayList<>(list);
        if (shuffle) { Collections.shuffle(queue); queue.remove(s); queue.add(0, s); }
        index = Math.max(0, queue.indexOf(s));
        start(s);
    }

    private static void start(Song s) {
        stopSound();
        current = s;
        paused = false;
        elapsedMs = 0;
        float vol = Math.max(0f, Math.min(1f, Settings.get().volume));
        inst = new SimpleSoundInstance(s.sound().location(), SoundSource.RECORDS, Math.max(0.05f, vol), 1f, RandomSource.create(),
            false, 0, SoundInstance.Attenuation.NONE, 0, 0, 0, true);
        Minecraft.getInstance().getSoundManager().play(inst);
        Nearby.share(s.sound(), 1f, vol, "music");
    }

    public static void toggle() {
        if (current == null) return;
        if (paused) {
            paused = false;
            if (!channel(true)) start(current); // the sound had gone: start the song again
            else Nearby.share(current.sound(), 1f, Settings.get().volume, "music");
        } else {
            paused = true;
            channel(false);
            Nearby.shareStop("music");
        }
    }

    public static void next() {
        if (queue.isEmpty()) return;
        index = (index + 1) % queue.size();
        start(queue.get(index));
    }

    public static void previous() {
        if (current == null) return;
        // a few seconds in: back to the start of this song, like iOS
        if (elapsedMs > 3000 || queue.isEmpty()) { start(current); return; }
        index = (index - 1 + queue.size()) % queue.size();
        start(queue.get(index));
    }

    public static void stop() {
        stopSound();
        current = null;
        paused = false;
        Nearby.shareStop("music");
    }

    private static void stopSound() {
        if (inst != null) Minecraft.getInstance().getSoundManager().stop(inst);
        inst = null;
    }

    /** every client tick */
    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (current == null) return;
        if (mc.level == null) { stop(); return; }
        if (paused || mc.isPaused()) return;
        elapsedMs += 50;
        boolean over = elapsedMs > current.seconds * 1000L + 400
            || (elapsedMs > 2500 && inst != null && !mc.getSoundManager().isActive(inst));
        if (!over) return;
        if (repeat == 2) { start(current); return; }
        if (index + 1 >= queue.size() && repeat == 0) { stop(); return; }
        next();
    }

    /** pause / resume the playing sound itself; false if it can't be found */
    private static boolean channel(boolean resume) {
        if (inst == null) return false;
        try {
            Object engine = null;
            var sm = Minecraft.getInstance().getSoundManager();
            for (Field f : sm.getClass().getDeclaredFields()) {
                if (f.getType() == net.minecraft.client.sounds.SoundEngine.class) { f.setAccessible(true); engine = f.get(sm); }
            }
            if (engine == null) return false;
            for (Field f : engine.getClass().getDeclaredFields()) {
                if (!Map.class.isAssignableFrom(f.getType())) continue;
                f.setAccessible(true);
                Object v = ((Map<?, ?>) f.get(engine)).get(inst);
                if (v instanceof ChannelAccess.ChannelHandle h) {
                    h.execute(c -> { if (resume) c.unpause(); else c.pause(); });
                    return true;
                }
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static String fmt(long ms) {
        long s = Math.max(0, ms / 1000);
        return s / 60 + ":" + String.format("%02d", s % 60);
    }
}
