package dev.phonemod.phone.apps;

import dev.phonemod.phone.Phone;
import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.PhoneRenderer;
import dev.phonemod.phone.ui.Wallpapers;

import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class LockApp extends BaseApp {
    private final List<Phone.Banner> notes = new ArrayList<>();

    public LockApp() { super("lock", "Lock Screen"); }

    public void addNotification(Phone.Banner b) {
        notes.add(0, b);
        while (notes.size() > 6) notes.remove(notes.size() - 1);
    }

    @Override public boolean lightStatusBar() { return true; }

    /** how far the lock screen has been pushed up by your finger (phone units) */
    public static float drag;
    private static float dragShown;
    private double startY;
    private boolean swiping;

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        startY = y;
        swiping = true;
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, double dx, double dy) {
        if (!swiping) return false;
        super.mouseDragged(x, y, 0, 0);
        double d = startY - y;
        // follows your finger up; pulling down barely moves it
        drag = (float) (d > 0 ? d : -Math.sqrt(-d) * 2);
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        boolean was = swiping;
        swiping = false;
        if (was && drag > 60) {
            float from = Math.min(0.9f, dragShown / G.H);
            drag = 0;
            dragShown = 0;
            notes.clear();
            Phone.get().unlock(from);
            return true;
        }
        boolean moved = Math.abs(drag) > 4;
        drag = 0;
        if (moved) return true; // not far enough: it springs back
        return super.mouseReleased(x, y, button);
    }

    /** where the lock screen is drawn (it eases toward your finger, and back down when let go) */
    public static float shown() { return dragShown; }

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        dragShown += (drag - dragShown) * (swiping ? 0.6f : 0.3f);
        if (Math.abs(drag - dragShown) < 0.2f) dragShown = drag;
        var pose = g.g.pose();
        pose.pushMatrix();
        pose.translate(0, -Math.max(dragShown, -30));
        drawLock(g, mx, my, pt);
        pose.popMatrix();
    }

    private void drawLock(G g, int mx, int my, float pt) {
        Settings s = Settings.get();
        String wp = "same".equals(s.lockWallpaper) ? s.wallpaper : s.lockWallpaper;
        Wallpapers.draw(g, wp, 0, 0, G.W, G.H);
        g.fill(0, 0, G.W, G.H, 0x22000000);

        // padlock: the shackle lifts open as you swipe
        float open = Math.max(0, Math.min(1, dragShown / 60f));
        int lift = Math.round(open * 3);
        g.fill(G.W / 2 - 3, 21 - lift, 1, 4 + lift, 0xFFFFFFFF);
        g.fill(G.W / 2 + 2, 21 - lift + (open > 0.5f ? 2 : 0), 1, 4 + lift - (open > 0.5f ? 2 : 0), 0xFFFFFFFF);
        g.fill(G.W / 2 - 2, 20 - lift, 4, 1, 0xFFFFFFFF);
        g.round(G.W / 2 - 4, 24, 8, 7, 2, 0xFFFFFFFF);

        LocalDate d = LocalDate.now();
        String date = d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.getDefault()) + ", "
            + d.getMonth().getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + d.getDayOfMonth();
        g.center(date, G.W / 2f, 40, 0xEEFFFFFF, 0.8f);
        g.center(PhoneRenderer.time(), G.W / 2f, 50, 0xFFFFFFFF, 4.2f);

        int y = 100;
        // music playing: a Now Playing card under the clock, like iOS
        var song = dev.phonemod.phone.media.MusicPlayer.current();
        if (song != null) {
            g.round(8, y, G.W - 16, 52, 14, 0x99202024);
            MusicApp.art(g, song, 16, y + 8, 22);
            g.text(g.ellipsize(song.title(), G.W - 70, 0.7f), 44, y + 10, 0xFFFFFFFF, 0.7f);
            g.text(song.artist(), 44, y + 20, 0xAAFFFFFF, 0.5f);
            float f = Math.min(1f, dev.phonemod.phone.media.MusicPlayer.elapsedMs() / (song.seconds() * 1000f));
            g.round(16, y + 34, G.W - 32, 2, 1, 0x44FFFFFF);
            g.round(16, y + 34, Math.max(2, Math.round((G.W - 32) * f)), 2, 1, 0xDDFFFFFF);
            int cy = y + 44;
            MusicApp.prevIcon(g, G.W / 2 - 30, cy, 4, 0xFFFFFFFF);
            hit(G.W / 2 - 42, cy - 8, 24, 16, dev.phonemod.phone.media.MusicPlayer::previous);
            MusicApp.playIcon(g, G.W / 2, cy, 5, 0xFFFFFFFF, !dev.phonemod.phone.media.MusicPlayer.playing());
            hit(G.W / 2 - 10, cy - 8, 20, 16, dev.phonemod.phone.media.MusicPlayer::toggle);
            MusicApp.nextIcon(g, G.W / 2 + 30, cy, 4, 0xFFFFFFFF);
            hit(G.W / 2 + 18, cy - 8, 24, 16, dev.phonemod.phone.media.MusicPlayer::next);
            y += 58;
        }
        for (Phone.Banner b : notes) {
            PhoneRenderer.drawBanner(g, b, 8, y, G.W - 16);
            final Phone.Banner fb = b;
            hit(8, y, G.W - 16, 36, () -> {
                notes.remove(fb);
                Phone.get().unlock();
                if (fb.onClick != null) fb.onClick.run();
            });
            y += 40;
            if (y > G.H - 90) break;
        }

        // flashlight + camera buttons
        boolean fl = dev.phonemod.phone.render.Flashlight.on();
        g.circle(30, G.H - 40, 14, fl ? 0xFFFFFFFF : 0x66000000);
        g.image(dev.phonemod.phone.Ids.of("textures/ui/flashlight.png"), 23, G.H - 47, 14, 14, 64, 64, fl ? 0xFF1C1C1E : 0xFFFFFFFF);
        hit(16, G.H - 54, 28, 28, dev.phonemod.phone.render.Flashlight::toggle);
        g.circle(G.W - 30, G.H - 40, 14, 0x66000000);
        g.round(G.W - 37, G.H - 44, 14, 9, 2, 0xFFFFFFFF);
        g.circle(G.W - 30, G.H - 40, 2, 0xFF333333);
        hit(G.W - 44, G.H - 54, 28, 28, () -> { Phone.get().unlock(); Phone.get().open("camera"); });

        // "Swipe up to open" gently pulses, fading out as you swipe
        double t = System.currentTimeMillis() / 1000.0;
        float pulse = 0.55f + 0.45f * (float) (0.5 + 0.5 * Math.sin(t * 2.6));
        int a = Math.round(pulse * 210 * (1 - open));
        if (a > 4) g.center("Swipe up to open", G.W / 2f, G.H - 22 - (float) Math.abs(Math.sin(t * 1.3)) * 2, (a << 24) | 0xFFFFFF, 0.6f);
    }

    @Override
    protected boolean tap(double x, double y) {
        if (super.tap(x, y)) return true;
        Phone.get().unlock();
        notes.clear();
        return true;
    }

    @Override
    public void onClose() { }
}
