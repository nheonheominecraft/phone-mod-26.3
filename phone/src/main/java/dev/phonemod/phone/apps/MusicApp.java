package dev.phonemod.phone.apps;

import dev.phonemod.phone.Ids;
import dev.phonemod.phone.Sounds;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.media.MusicPlayer;
import dev.phonemod.phone.media.MusicPlayer.Song;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.Theme;

import java.util.List;

/**
 * Music, like the iPhone's: your music discs as a library, a mini player along the bottom, and the
 * full Now Playing screen sliding up from it (big disc art, progress, controls, shuffle and repeat).
 */
public final class MusicApp extends BaseApp {
    private static final int PINK = 0xFFFA2D48;
    private boolean nowOpen;
    private long nowAt;
    private boolean showAll;

    public MusicApp() { super("music", "Music"); }

    @Override public String description() { return "Play your music discs"; }

    @Override public boolean lightStatusBar() { return nowShown() > 0.5f || Theme.dark(); }

    @Override
    public boolean back() {
        if (nowOpen) { nowOpen = false; nowAt = System.currentTimeMillis(); return true; }
        return false;
    }

    private float nowShown() {
        float t = Math.min(1f, (System.currentTimeMillis() - nowAt) / 320f);
        float e = 1 - (1 - t) * (1 - t) * (1 - t);
        return nowOpen ? e : 1 - e;
    }

    private List<Song> library() { return showAll ? MusicPlayer.SONGS : MusicPlayer.owned(); }

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        background(g);
        viewTop = App.STATUS + 50;
        boolean mini = MusicPlayer.current() != null;
        viewBottom = G.H - (mini ? 44 : 6);
        List<Song> lib = library();
        int y = viewTop + 2 - (int) scroll;
        g.clip(0, viewTop, G.W, viewBottom - viewTop);
        if (lib.isEmpty()) {
            g.center("No music discs", G.W / 2f, viewTop + 40, Theme.text(), 0.9f);
            g.center("Discs in your inventory show up here.", G.W / 2f, viewTop + 54, Theme.sub(), 0.55f);
            button(g, "Show All Songs", G.W / 2 - 45, viewTop + 70, 90, 18, PINK, 0xFFFFFFFF, () -> showAll = true);
        }
        Song cur = MusicPlayer.current();
        for (Song s : lib) {
            if (visible(y, 34)) {
                art(g, s, 12, y + 3, 28);
                boolean on = cur == s;
                g.text(s.title(), 48, y + 8, on ? PINK : Theme.text(), 0.75f);
                g.text(s.artist(), 48, y + 19, Theme.sub(), 0.55f);
                if (on && MusicPlayer.playing()) bars(g, G.W - 22, y + 18, PINK);
                else g.right(MusicPlayer.fmt(s.seconds() * 1000L), G.W - 12, y + 13, Theme.sub(), 0.55f);
                final Song fs = s;
                hit(0, Math.max(y, viewTop), G.W, 34, () -> { MusicPlayer.play(fs, lib); });
                g.hline(48, y + 33, G.W - 48, Theme.line());
            }
            y += 34;
        }
        contentHeight = lib.size() * 34 + 8;
        g.unclip();

        g.fill(0, 0, G.W, viewTop, Theme.bg());
        g.text("Library", 12, App.STATUS + 6, Theme.text(), 1.6f);
        g.right(showAll ? "My Discs" : "All Songs", G.W - 12, App.STATUS + 10, PINK, 0.65f);
        hit(G.W - 70, App.STATUS, 70, 20, () -> { showAll = !showAll; scroll = scrollTarget = 0; });
        // shuffle all / play
        int by = App.STATUS + 30;
        int bw = (G.W - 30) / 2;
        g.round(12, by, bw, 16, 8, Theme.field());
        g.center("▶  Play", 12 + bw / 2f, by + 4, PINK, 0.65f);
        hit(12, by, bw, 16, () -> { if (!lib.isEmpty()) { MusicPlayer.shuffle = false; MusicPlayer.play(lib.get(0), lib); } });
        g.round(18 + bw, by, bw, 16, 8, Theme.field());
        g.center("⇄  Shuffle", 18 + bw + bw / 2f, by + 4, PINK, 0.65f);
        hit(18 + bw, by, bw, 16, () -> {
            if (lib.isEmpty()) return;
            MusicPlayer.shuffle = true;
            MusicPlayer.play(lib.get((int) (Math.random() * lib.size())), lib);
        });
        g.hline(0, viewTop - 1, G.W, Theme.line());

        if (mini) drawMini(g);
        float n = nowShown();
        if (n > 0.001f) drawNowPlaying(g, n);
    }

    /** a small coloured square with the disc on it */
    public static void art(G g, Song s, int x, int y, int size) {
        g.round(x, y, size, size, Math.max(2, size / 7), s.color());
        int d = Math.round(size * 0.7f);
        g.image(s.disc(), x + (size - d) / 2f, y + (size - d) / 2f, d, d, 16, 16);
    }

    /** the little moving equaliser bars by the song that's playing */
    public static void bars(G g, int x, int y, int c) {
        long t = System.currentTimeMillis();
        for (int i = 0; i < 3; i++) {
            int h = 2 + (int) Math.round(4 * (0.5 + 0.5 * Math.sin(t / (140.0 + i * 37) + i * 1.7)));
            g.fill(x + i * 3, y - h, 2, h, c);
        }
    }

    private void drawMini(G g) {
        Song s = MusicPlayer.current();
        int y = G.H - 44;
        g.round(8, y, G.W - 16, 34, 10, Theme.dark() ? 0xF02C2C2E : 0xF5F2F2F7);
        art(g, s, 14, y + 5, 24);
        g.text(g.ellipsize(s.title(), G.W - 110, 0.7f), 44, y + 8, Theme.text(), 0.7f);
        g.text(s.artist(), 44, y + 19, Theme.sub(), 0.5f);
        hit(8, y, G.W - 60, 34, () -> { nowOpen = true; nowAt = System.currentTimeMillis(); });
        playIcon(g, G.W - 46, y + 17, 6, Theme.text(), !MusicPlayer.playing());
        hit(G.W - 56, y, 20, 34, MusicPlayer::toggle);
        nextIcon(g, G.W - 24, y + 17, 5, Theme.text());
        hit(G.W - 34, y, 26, 34, MusicPlayer::next);
        // progress along the bottom edge
        float f = Math.min(1f, MusicPlayer.elapsedMs() / (s.seconds() * 1000f));
        g.fill(18, y + 32, Math.round((G.W - 36) * f), 1, PINK);
    }

    private void drawNowPlaying(G g, float e) {
        Song s = MusicPlayer.current();
        if (s == null) { nowOpen = false; return; }
        int top = Math.round((1 - e) * G.H);
        hits.clear();
        // background: the song's colour fading to dark, like iOS' blurred artwork
        for (int y = 0; y < G.H; y += 4) {
            float t = y / (float) G.H;
            g.fill(0, top + y, G.W, 4, mix(darken(s.color(), 0.75f), 0xFF0C0C0E, t));
        }
        g.round(G.W / 2 - 16, top + App.STATUS + 2, 32, 3, 2, 0x88FFFFFF);
        hit(0, top, G.W, App.STATUS + 16, () -> { nowOpen = false; nowAt = System.currentTimeMillis(); });
        // the big art: a little smaller while paused, like iOS
        float sz = MusicPlayer.playing() ? 1f : 0.86f;
        artScale += (sz - artScale) * 0.2f;
        int size = Math.round((G.W - 40) * artScale);
        int ax = (G.W - size) / 2, ay = top + App.STATUS + 22 + ((G.W - 40) - size) / 2;
        g.round(ax + 2, ay + 4, size, size, 10, 0x55000000);
        art(g, s, ax, ay, size);

        int y = top + App.STATUS + 22 + (G.W - 40) + 14;
        g.text(g.ellipsize(s.title(), G.W - 40, 1.0f), 20, y, 0xFFFFFFFF, 1.0f);
        g.text(s.artist(), 20, y + 13, 0xBBFFFFFF, 0.7f);
        // progress
        int py = y + 32;
        float f = Math.min(1f, MusicPlayer.elapsedMs() / (s.seconds() * 1000f));
        g.round(20, py, G.W - 40, 3, 2, 0x44FFFFFF);
        g.round(20, py, Math.max(3, Math.round((G.W - 40) * f)), 3, 2, 0xDDFFFFFF);
        g.text(MusicPlayer.fmt(MusicPlayer.elapsedMs()), 20, py + 6, 0x99FFFFFF, 0.45f);
        g.right("-" + MusicPlayer.fmt(s.seconds() * 1000L - MusicPlayer.elapsedMs()), G.W - 20, py + 6, 0x99FFFFFF, 0.45f);
        // controls
        int cy = py + 34;
        prevIcon(g, G.W / 2 - 50, cy, 7, 0xFFFFFFFF);
        hit(G.W / 2 - 66, cy - 14, 32, 28, MusicPlayer::previous);
        playIcon(g, G.W / 2, cy, 11, 0xFFFFFFFF, !MusicPlayer.playing());
        hit(G.W / 2 - 16, cy - 16, 32, 32, MusicPlayer::toggle);
        nextIcon(g, G.W / 2 + 50, cy, 7, 0xFFFFFFFF);
        hit(G.W / 2 + 34, cy - 14, 32, 28, MusicPlayer::next);
        // volume
        int vy = cy + 30;
        float v = Settings.get().volume;
        g.image(Ids.of("textures/ui/speaker.png"), 14, vy - 5, 9, 9, 64, 64, 0x99FFFFFF);
        g.round(28, vy - 1, G.W - 56, 3, 2, 0x44FFFFFF);
        g.round(28, vy - 1, Math.round((G.W - 56) * v), 3, 2, 0xDDFFFFFF);
        hit(28, vy - 8, G.W - 56, 16, () -> {});
        volX = 28; volW = G.W - 56; volY = vy;
        // shuffle / repeat
        int ry = vy + 22;
        g.center("⇄", G.W / 2f - 40, ry, MusicPlayer.shuffle ? PINK : 0x99FFFFFF, 1f);
        hit(G.W / 2 - 54, ry - 4, 28, 18, () -> { MusicPlayer.shuffle = !MusicPlayer.shuffle; Sounds.play(Sounds.TOGGLE); });
        g.center(MusicPlayer.repeat == 2 ? "↻1" : "↻", G.W / 2f + 40, ry, MusicPlayer.repeat > 0 ? PINK : 0x99FFFFFF, 1f);
        hit(G.W / 2 + 26, ry - 4, 28, 18, () -> { MusicPlayer.repeat = (MusicPlayer.repeat + 1) % 3; Sounds.play(Sounds.TOGGLE); });
    }

    private float artScale = 1f;
    private int volX, volW, volY;
    private boolean volDrag;

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (nowOpen && volW > 0 && Math.abs(y - volY) < 8 && x >= volX - 4 && x <= volX + volW + 4) {
            volDrag = true;
            setVol(x);
            return true;
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, double dx, double dy) {
        if (volDrag) { setVol(x); return true; }
        if (nowOpen && dy > 0 && y > App.STATUS + 40 && y < App.STATUS + 160) {
            // pull the Now Playing screen down to close it
            if (dy > 6) { nowOpen = false; nowAt = System.currentTimeMillis(); }
            return true;
        }
        return super.mouseDragged(x, y, dx, dy);
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (volDrag) { volDrag = false; Settings.get().save(); cancelPress(); return true; }
        return super.mouseReleased(x, y, button);
    }

    private void setVol(double x) {
        Settings.get().volume = (float) Math.max(0, Math.min(1, (x - volX) / volW));
    }

    // ---------- icons ----------

    public static void playIcon(G g, int cx, int cy, int r, int c, boolean play) {
        if (play) {
            // a triangle, drawn as rows
            for (int i = -r; i <= r; i++) {
                int w = Math.round((r - Math.abs(i)) * 1.6f);
                g.fill(cx - r / 2, cy + i, w, 1, c);
            }
        } else {
            int w = Math.max(2, r * 2 / 3);
            g.round(cx - w - 1, cy - r, w, r * 2, 1, c);
            g.round(cx + 1, cy - r, w, r * 2, 1, c);
        }
    }

    public static void nextIcon(G g, int cx, int cy, int r, int c) {
        playIcon(g, cx - r / 2 - 1, cy, r, c, true);
        playIcon(g, cx + r / 2 + 2, cy, r, c, true);
    }

    public static void prevIcon(G g, int cx, int cy, int r, int c) {
        for (int k = 0; k < 2; k++) {
            int ox = cx + (k == 0 ? r / 2 + 1 : -r / 2 - 2);
            for (int i = -r; i <= r; i++) {
                int w = Math.round((r - Math.abs(i)) * 1.6f);
                g.fill(ox + r / 2 - w, cy + i, w, 1, c);
            }
        }
    }

    private static int darken(int c, float k) {
        int r = (int) (((c >> 16) & 255) * k), gg = (int) (((c >> 8) & 255) * k), b = (int) ((c & 255) * k);
        return 0xFF000000 | (r << 16) | (gg << 8) | b;
    }

    private static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int gg = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return 0xFF000000 | (r << 16) | (gg << 8) | bl;
    }

    // test hook
    public void testNowPlaying() {
        showAll = true;
        MusicPlayer.play(MusicPlayer.SONGS.get(1), MusicPlayer.SONGS);
        nowOpen = true;
        nowAt = System.currentTimeMillis() - 1000;
    }
}
