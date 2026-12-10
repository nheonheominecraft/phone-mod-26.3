package dev.phonemod.phone.media;

import dev.phonemod.phone.apps.MusicApp;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.Theme;

/**
 * Whatever's playing: a music disc on the phone if there is one, otherwise the music playing on your
 * computer (Spotify and so on). One place for the lock screen, Control Center and the widgets.
 */
public final class Playing {
    private Playing() {}

    private static boolean disc() { return MusicPlayer.current() != null; }

    private static NowPlaying.Track pc() {
        NowPlaying.wake();
        return NowPlaying.track();
    }

    public static boolean active() { return disc() || pc() != null; }

    public static String title() {
        if (disc()) return MusicPlayer.current().title();
        NowPlaying.Track t = pc();
        return t == null ? "Not Playing" : t.title();
    }

    public static String artist() {
        if (disc()) return MusicPlayer.current().artist();
        NowPlaying.Track t = pc();
        return t == null ? "" : t.artist();
    }

    /** "Spotify" etc. for computer music, null for a disc */
    public static String source() {
        if (disc()) return null;
        NowPlaying.Track t = pc();
        return t == null ? null : t.appName();
    }

    public static boolean playing() {
        if (disc()) return MusicPlayer.playing();
        NowPlaying.Track t = pc();
        return t != null && t.playing();
    }

    /** how far through the song, 0..1 */
    public static float progress() {
        if (disc()) {
            MusicPlayer.Song s = MusicPlayer.current();
            return Math.min(1f, MusicPlayer.elapsedMs() / (s.seconds() * 1000f));
        }
        NowPlaying.Track t = pc();
        return t == null || t.durMs() <= 0 ? 0 : Math.min(1f, t.position() / (float) t.durMs());
    }

    public static void toggle() { if (disc()) MusicPlayer.toggle(); else NowPlaying.toggle(); }

    public static void next() { if (disc()) MusicPlayer.next(); else NowPlaying.next(); }

    public static void previous() { if (disc()) MusicPlayer.previous(); else NowPlaying.previous(); }

    /** the disc art, the album art, or a plain square with a note */
    public static void art(G g, int x, int y, int size) {
        if (disc()) { MusicApp.art(g, MusicPlayer.current(), x, y, size); return; }
        DynImage a = NowPlaying.art();
        int r = Math.max(2, size / 7);
        if (a != null) g.roundCover(a.id, x, y, size, size, a.width(), a.height(), r, 0xFFFFFFFF);
        else {
            g.round(x, y, size, size, r, 0xFF3A3A3C);
            g.center("♫", x + size / 2f, y + size / 2f - size * 0.12f, 0xFF8E8E93, Math.max(0.5f, size / 30f));
        }
    }

    /** the source's colour (Spotify green), for little labels */
    public static int sourceColor() {
        String s = source();
        return "Spotify".equals(s) ? 0xFF1DB954 : Theme.sub();
    }
}
