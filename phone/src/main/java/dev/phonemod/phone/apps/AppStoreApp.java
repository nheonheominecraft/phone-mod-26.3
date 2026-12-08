package dev.phonemod.phone.apps;

import dev.phonemod.phone.Phone;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.Theme;

import java.util.ArrayList;
import java.util.List;

/** Lists apps other mods registered with fromAppStore=true. "Get" puts them on the home screen. */
public final class AppStoreApp extends BaseApp {
    private String installing;
    private long installStart;

    public AppStoreApp() { super("appstore", "App Store"); }

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        background(g);
        List<App> store = new ArrayList<>();
        for (App a : Phone.get().allApps()) if (Phone.get().isStoreApp(a.id())) store.add(a);

        viewTop = App.STATUS + 34;
        int y = viewTop + 4 - (int) scroll;
        g.clip(0, viewTop, G.W, G.H - 6 - viewTop);
        if (store.isEmpty()) {
            g.center("No apps available", G.W / 2f, y + 40, Theme.sub(), 0.8f);
            int ty = y + 58;
            for (String l : g.wrap("Apps come from other mods. Install the Rail Runners mod to get Rail Runners here.",
                G.W - 30, 0.55f)) { g.center(l, G.W / 2f, ty, Theme.sub(), 0.55f); ty += 8; }
        }
        for (App a : store) {
            g.round(10, y, G.W - 20, 74, 10, Theme.bg2());
            g.image(a.icon(), 18, y + 8, 36, 36, 128, 128);
            g.text(g.ellipsize(a.name(), 80, 0.85f), 60, y + 10, Theme.text(), 0.85f);
            g.text(g.ellipsize(a.developer(), 80, 0.55f), 60, y + 22, Theme.sub(), 0.55f);
            int ty = y + 50;
            for (String l : g.wrap(a.description(), G.W - 40, 0.55f)) {
                if (ty > y + 66) break;
                g.text(l, 18, ty, Theme.sub(), 0.55f);
                ty += 8;
            }
            boolean inst = Settings.get().installed.contains(a.id());
            boolean busy = a.id().equals(installing);
            if (busy) {
                float p = Math.min(1f, (System.currentTimeMillis() - installStart) / 1500f);
                g.circle(G.W - 32, y + 22, 8, Theme.line());
                g.round(G.W - 40, y + 21, (int) (16 * p), 2, 1, Theme.BLUE);
                if (p >= 1f) {
                    Settings.get().installed.add(a.id());
                    Settings.get().save();
                    installing = null;
                    Phone.get().notify("App Store", a.name() + " is on your Home Screen", null, a.id(), () -> Phone.get().open(a));
                }
            } else if (inst) {
                button(g, "OPEN", G.W - 52, y + 15, 36, 14, Theme.BLUE, 0xFFFFFFFF, () -> Phone.get().open(a));
                g.text("Remove", G.W - 50, y + 33, Theme.RED, 0.5f);
                hit(G.W - 54, y + 31, 40, 10, () -> { Settings.get().installed.remove(a.id()); Settings.get().save(); });
            } else {
                button(g, "GET", G.W - 52, y + 15, 36, 14, Theme.field(), Theme.BLUE, () -> {
                    installing = a.id();
                    installStart = System.currentTimeMillis();
                });
            }
            y += 82;
        }
        contentHeight = store.size() * 82 + 10;
        g.unclip();
        g.fill(0, 0, G.W, viewTop, Theme.bg());
        g.text("Apps", 12, App.STATUS + 6, Theme.text(), 1.6f);
    }
}
