package dev.phonemod.phone.apps;

import dev.phonemod.phone.Phone;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.data.PhoneData;
import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.Wallpapers;

import java.util.ArrayList;
import java.util.List;

public final class HomeApp extends BaseApp {
    public static final List<String> DOCK = List.of("phone", "messages", "camera", "settings");
    private static final int COLS = 4, ICON = 38;

    public HomeApp() { super("home", "Home"); }

    /** where each app's icon was last drawn, for the open/close animation */
    private final java.util.Map<String, float[]> rects = new java.util.HashMap<>();

    public float[] iconRect(String id) {
        float[] r = rects.get(id);
        return r != null ? r : new float[]{G.W / 2f - ICON / 2f, G.H / 2f - ICON / 2f, ICON, ICON};
    }

    @Override public boolean lightStatusBar() { return true; }

    // ---------- dragging the home screen ----------
    /** how far the icons are pulled (springs back), and how far the Focus panel is pulled down */
    private float offX, offY, pull, panel;
    private boolean panelOpen, dragging, fromTop;
    private double startX, startY;

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        startX = x;
        startY = y;
        fromTop = y < 46; // Do Not Disturb pulls down from the top
        dragging = true;
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, double dx, double dy) {
        super.mouseDragged(x, y, dx, dy);
        double tx = x - startX, ty = y - startY;
        if (panelOpen) {
            pull = (float) Math.max(0, Math.min(1, 1 + ty / 140));
            return true;
        }
        offY = 0;
        if (fromTop && ty > 0 && Math.abs(ty) > Math.abs(tx)) {
            pull = (float) Math.min(1, ty / 140);
            offX = 0;
        } else if (startY < G.H - 66) {
            // the app grid (not the dock) follows a drag to the left, like turning to the next
            // page, with more resistance the further it goes; it springs back on release
            offX = tx < 0 ? (float) (-Math.sqrt(-tx) * 4.2) : 0;
            pull = 0;
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        dragging = false;
        if (panelOpen) {
            if (pull < 0.6f) { panelOpen = false; dev.phonemod.phone.Sounds.play(dev.phonemod.phone.Sounds.TAP, 0.9f, 0.4f); }
        } else if (pull > 0.4f) {
            panelOpen = true;
            dev.phonemod.phone.Sounds.play(dev.phonemod.phone.Sounds.TAP, 1.1f, 0.4f);
        }
        pull = panelOpen ? 1f : 0f;
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean back() {
        if (panelOpen) { panelOpen = false; pull = 0; return true; }
        return false;
    }

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        Wallpapers.draw(g, Settings.get().wallpaper, 0, 0, G.W, G.H);
        if (!dragging) {
            offX *= 0.7f;
            offY *= 0.7f;
            if (Math.abs(offX) < 0.05f) offX = 0;
            if (Math.abs(offY) < 0.05f) offY = 0;
        }
        float target = dragging ? pull : (panelOpen ? 1f : 0f);
        panel += (target - panel) * (dragging ? 0.6f : 0.3f);
        if (Math.abs(target - panel) < 0.003f) panel = target;
        var pose = g.g.pose();
        pose.pushMatrix();
        float zoom = 1f - 0.04f * panel;
        pose.translate(G.W / 2f, G.H / 2f);
        pose.scale(zoom, zoom);
        pose.translate(-G.W / 2f, -G.H / 2f);
        drawIcons(g, mx, my);
        pose.popMatrix();
        if (panel > 0.001f) focusPanel(g);
    }

    /** pulled down from the home screen: Do Not Disturb (off / muffled / silent) */
    private void focusPanel(G g) {
        int dim = (int) (panel * 150);
        g.fill(0, 0, G.W, G.H, dim << 24);
        if (panelOpen) hit(0, 0, G.W, G.H, () -> { panelOpen = false; pull = 0; });
        int h = 128;
        int y = Math.round(-h + (h + 26) * panel);
        int x = 10, w = G.W - 20;
        g.round(x, y, w, h, 16, dev.phonemod.phone.ui.Theme.dark() ? 0xF02A2A2E : 0xF2F2F2F7);
        int tc = dev.phonemod.phone.ui.Theme.dark() ? 0xFFFFFFFF : 0xFF000000;
        g.image(dev.phonemod.phone.Ids.of("textures/ui/moon.png"), x + 10, y + 9, 12, 12, 64, 64, 0xFF5E5CE6);
        g.text("Do Not Disturb", x + 27, y + 11, tc, 0.8f);
        String[] names = {"Off", "Muffled", "Silent"};
        String[] desc = {"Calls and texts as normal", "Quieter rings and texts", "No sounds or pop-ups"};
        int cur = Settings.get().dnd;
        for (int i = 0; i < 3; i++) {
            int ry = y + 28 + i * 31;
            boolean on = i == cur;
            g.round(x + 8, ry, w - 16, 27, 9, on ? 0xFF5E5CE6 : (dev.phonemod.phone.ui.Theme.dark() ? 0xFF3A3A3C : 0xFFFFFFFF));
            int fc = on ? 0xFFFFFFFF : tc;
            g.text(names[i], x + 16, ry + 5, fc, 0.72f);
            g.text(desc[i], x + 16, ry + 15, on ? 0xDDFFFFFF : 0xFF8E8E93, 0.5f);
            if (on) g.right("\u2713", x + w - 16, ry + 8, 0xFFFFFFFF, 0.8f);
            final int idx = i;
            if (panelOpen) hit(x + 8, ry, w - 16, 27, () -> {
                Settings.get().dnd = idx;
                Settings.get().save();
                dev.phonemod.phone.Sounds.play(dev.phonemod.phone.Sounds.TOGGLE);
            });
        }
        // grabber
        g.round(G.W / 2 - 14, y + h - 7, 28, 3, 2, 0x55888888);
    }

    private void drawIcons(G g, int mx, int my) {

        List<App> grid = new ArrayList<>();
        List<App> dock = new ArrayList<>();
        for (App a : Phone.get().homeApps()) {
            if (DOCK.contains(a.id())) dock.add(a); else grid.add(a);
        }
        dock.sort((a, b) -> DOCK.indexOf(a.id()) - DOCK.indexOf(b.id()));

        int cellW = (G.W - 12) / COLS;
        var gp = g.g.pose();
        gp.pushMatrix();
        gp.translate(offX, 0);
        for (int i = 0; i < grid.size(); i++) {
            int col = i % COLS, row = i / COLS;
            int cx = 6 + col * cellW + cellW / 2;
            int y = App.STATUS + 14 + row * 62;
            icon(g, grid.get(i), cx - ICON / 2, y, mx, my);
            String label = g.ellipsize(grid.get(i).name(), cellW - 2, 0.6f);
            g.center(label, cx + 0.5f, y + ICON + 4.5f, 0x88000000, 0.6f);
            g.center(label, cx, y + ICON + 4, 0xFFFFFFFF, 0.6f);
        }
        gp.popMatrix();

        // dock
        g.round(7, G.H - 64, G.W - 14, 54, 18, 0x55FFFFFF);
        int dw = (G.W - 16) / Math.max(4, dock.size());
        for (int i = 0; i < dock.size(); i++) {
            int cx = 8 + i * dw + dw / 2;
            icon(g, dock.get(i), cx - ICON / 2, G.H - 57, mx, my);
        }
    }

    private final java.util.Map<String, Float> pressAnim = new java.util.HashMap<>();

    private void icon(G g, App app, int x, int y, int mx, int my) {
        rects.put(app.id(), new float[]{x, y, ICON, ICON});
        boolean hover = mx >= x && my >= y && mx < x + ICON && my < y + ICON;
        // pressing an icon sinks it a little and darkens it; it springs back when you let go
        boolean down = hover && dev.phonemod.phone.ui.PhoneScreen.mouseDown && Math.abs(offX) < 2 && pull < 0.05f;
        float p = pressAnim.getOrDefault(app.id(), 0f);
        p += ((down ? 1f : 0f) - p) * (down ? 0.35f : 0.22f);
        if (p < 0.005f) p = 0;
        pressAnim.put(app.id(), p);
        var ip = g.g.pose();
        ip.pushMatrix();
        if (p > 0) {
            float sc = 1f - 0.1f * p;
            ip.translate(x + ICON / 2f, y + ICON / 2f);
            ip.scale(sc, sc);
            ip.translate(-(x + ICON / 2f), -(y + ICON / 2f));
        }
        g.image(app.icon(), x, y, ICON, ICON, 128, 128);
        if (p > 0) g.round(x, y, ICON, ICON, 9, (int) (p * 70) << 24);
        ip.popMatrix();
        int badge = badge(app);
        if (badge > 0) {
            String n = badge > 99 ? "99+" : String.valueOf(badge);
            int w = Math.max(12, (int) (g.textWidth(n) * 0.6f) + 6);
            g.round(x + ICON - w + 4, y - 4, w, 12, 6, 0xFFFF3B30);
            g.center(n, x + ICON - w / 2f + 4, y - 0.5f, 0xFFFFFFFF, 0.6f);
        }
        hit(x, y, ICON, ICON, () -> Phone.get().open(app));
    }

    private int badge(App app) {
        return switch (app.id()) {
            case "messages" -> PhoneData.get().totalUnread();
            case "contacts" -> PhoneData.get().requests.size();
            case "phone" -> (int) PhoneData.get().calls.stream().filter(c -> c.missed && c.ts > PhoneApp.lastSeenCalls).count();
            default -> 0;
        };
    }
}
