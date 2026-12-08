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
    private static final int COLS = 4, ICON = 34;

    public HomeApp() { super("home", "Home"); }

    /** where each app's icon was last drawn, for the open/close animation */
    private final java.util.Map<String, float[]> rects = new java.util.HashMap<>();

    public float[] iconRect(String id) {
        float[] r = rects.get(id);
        return r != null ? r : new float[]{G.W / 2f - ICON / 2f, G.H / 2f - ICON / 2f, ICON, ICON};
    }

    @Override public boolean lightStatusBar() { return true; }

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        Wallpapers.draw(g, Settings.get().wallpaper, 0, 0, G.W, G.H);

        List<App> grid = new ArrayList<>();
        List<App> dock = new ArrayList<>();
        for (App a : Phone.get().homeApps()) {
            if (DOCK.contains(a.id())) dock.add(a); else grid.add(a);
        }
        dock.sort((a, b) -> DOCK.indexOf(a.id()) - DOCK.indexOf(b.id()));

        int cellW = (G.W - 16) / COLS;
        for (int i = 0; i < grid.size(); i++) {
            int col = i % COLS, row = i / COLS;
            int cx = 8 + col * cellW + cellW / 2;
            int y = App.STATUS + 16 + row * 56;
            icon(g, grid.get(i), cx - ICON / 2, y, mx, my);
            String label = g.ellipsize(grid.get(i).name(), cellW - 2, 0.6f);
            g.center(label, cx + 0.5f, y + ICON + 4.5f, 0x88000000, 0.6f);
            g.center(label, cx, y + ICON + 4, 0xFFFFFFFF, 0.6f);
        }

        // search pill
        g.round(G.W / 2 - 26, G.H - 80, 52, 13, 7, 0x55000000);
        g.center("Search", G.W / 2f + 3, G.H - 76.5f, 0xEEFFFFFF, 0.6f);
        g.circle(G.W / 2 - 16, G.H - 74, 2, 0xEEFFFFFF);

        // dock
        g.round(8, G.H - 60, G.W - 16, 50, 18, 0x55FFFFFF);
        int dw = (G.W - 16) / Math.max(4, dock.size());
        for (int i = 0; i < dock.size(); i++) {
            int cx = 8 + i * dw + dw / 2;
            icon(g, dock.get(i), cx - ICON / 2, G.H - 52, mx, my);
        }
    }

    private void icon(G g, App app, int x, int y, int mx, int my) {
        rects.put(app.id(), new float[]{x, y, ICON, ICON});
        boolean hover = mx >= x && my >= y && mx < x + ICON && my < y + ICON;
        g.image(app.icon(), x, y, ICON, ICON, 128, 128);
        if (hover) g.round(x, y, ICON, ICON, 8, 0x30000000);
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
