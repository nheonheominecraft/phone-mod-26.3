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

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        Settings s = Settings.get();
        String wp = "same".equals(s.lockWallpaper) ? s.wallpaper : s.lockWallpaper;
        Wallpapers.draw(g, wp, 0, 0, G.W, G.H);
        g.fill(0, 0, G.W, G.H, 0x22000000);

        // padlock
        g.round(G.W / 2 - 4, 24, 8, 7, 2, 0xFFFFFFFF);
        g.round(G.W / 2 - 3, 20, 6, 7, 3, 0xFFFFFFFF);
        g.round(G.W / 2 - 2, 22, 4, 5, 2, 0x00000000);

        LocalDate d = LocalDate.now();
        String date = d.getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.getDefault()) + ", "
            + d.getMonth().getDisplayName(TextStyle.FULL, Locale.getDefault()) + " " + d.getDayOfMonth();
        g.center(date, G.W / 2f, 40, 0xEEFFFFFF, 0.8f);
        g.center(PhoneRenderer.time(), G.W / 2f, 50, 0xFFFFFFFF, 4.2f);

        int y = 100;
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
        g.circle(30, G.H - 40, 14, 0x66000000);
        g.round(27, G.H - 48, 6, 14, 2, 0xFFFFFFFF);
        g.circle(G.W - 30, G.H - 40, 14, 0x66000000);
        g.round(G.W - 37, G.H - 44, 14, 9, 2, 0xFFFFFFFF);
        g.circle(G.W - 30, G.H - 40, 2, 0xFF333333);
        hit(G.W - 44, G.H - 54, 28, 28, () -> { Phone.get().unlock(); Phone.get().open("camera"); });

        g.center("Swipe up to open", G.W / 2f, G.H - 20, 0xCCFFFFFF, 0.6f);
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
