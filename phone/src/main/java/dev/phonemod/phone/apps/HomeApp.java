package dev.phonemod.phone.apps;

import dev.phonemod.phone.Phone;
import dev.phonemod.phone.Sounds;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.data.PhoneData;
import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.media.MusicPlayer;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.Theme;
import dev.phonemod.phone.ui.Wallpapers;
import dev.phonemod.phone.ui.Widgets;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The home screen: pages of apps you swipe between, widgets among them, and a dock. Hold anywhere to
 * edit (icons jiggle): add widgets from the gallery, remove them, drag them to a new spot.
 */
public final class HomeApp extends BaseApp {
    public static final List<String> DOCK = List.of("phone", "messages", "camera", "settings");
    private static final int COLS = 4, ICON = 38, ROW_H = 62, ROWS = 4;

    public HomeApp() { super("home", "Home"); }

    /** where each app's icon was last drawn, for the open/close animation */
    private final Map<String, float[]> rects = new HashMap<>();

    public float[] iconRect(String id) {
        float[] r = rects.get(id);
        return r != null ? r : new float[]{G.W / 2f - ICON / 2f, G.H / 2f - ICON / 2f, ICON, ICON};
    }

    @Override public boolean lightStatusBar() { return true; }

    // ---------- layout ----------

    /** one thing on a page: an app icon or a widget, with its cell */
    private record Item(String key, App app, String widget, boolean medium, int widgetIndex, int page, int col, int row) {
        int span() { return widget == null ? 1 : medium ? 4 : 2; }
        int rows() { return widget == null ? 1 : 2; }
    }

    private int cellW() { return (G.W - 12) / COLS; }

    private int top() { return App.STATUS + 14; }

    private List<Item> layout() {
        List<Item> out = new ArrayList<>();
        List<boolean[][]> pages = new ArrayList<>();
        List<String> ws = Settings.get().homeWidgets;
        Map<String, Integer> seen = new HashMap<>();
        for (int i = 0; i < ws.size(); i++) {
            int nth = seen.merge(ws.get(i), 1, Integer::sum) - 1;
            String[] p = ws.get(i).split(":");
            boolean m = p.length > 1 && p[1].equals("m");
            int span = m ? 4 : 2;
            outer:
            for (int pg = 0; ; pg++) {
                if (pg >= pages.size()) pages.add(new boolean[ROWS][COLS]);
                boolean[][] occ = pages.get(pg);
                for (int r = 0; r + 2 <= ROWS; r++) for (int c = 0; c + span <= COLS; c += 2) {
                    if (free(occ, r, c, span, 2)) {
                        mark(occ, r, c, span, 2);
                        out.add(new Item("w:" + ws.get(i) + "#" + nth, null, p[0], m, i, pg, c, r));
                        break outer;
                    }
                }
            }
        }
        int pg = 0, r = 0, c = 0;
        for (App a : Phone.get().homeApps()) {
            if (DOCK.contains(a.id())) continue;
            while (true) {
                if (pg >= pages.size()) pages.add(new boolean[ROWS][COLS]);
                if (!pages.get(pg)[r][c]) break;
                if (++c >= COLS) { c = 0; if (++r >= ROWS) { r = 0; pg++; } }
            }
            pages.get(pg)[r][c] = true;
            out.add(new Item(a.id(), a, null, false, -1, pg, c, r));
        }
        pageCount = Math.max(1, pages.size());
        return out;
    }

    private static boolean free(boolean[][] occ, int r, int c, int w, int h) {
        for (int i = r; i < r + h; i++) for (int j = c; j < c + w; j++) if (occ[i][j]) return false;
        return true;
    }

    private static void mark(boolean[][] occ, int r, int c, int w, int h) {
        for (int i = r; i < r + h; i++) for (int j = c; j < c + w; j++) occ[i][j] = true;
    }

    /** an item's rect on its page: x, y, w, h */
    private float[] rect(Item it) {
        int cw = cellW();
        if (it.widget == null) {
            int cx = 6 + it.col * cw + cw / 2;
            return new float[]{cx - ICON / 2f, top() + it.row * ROW_H, ICON, ICON};
        }
        return new float[]{6 + it.col * cw + 4, top() + it.row * ROW_H, it.span() * cw - 8, 2 * ROW_H - 18};
    }

    // ---------- state ----------
    private float offX, pull, panel, pageShown;
    private int page, pageCount = 1;
    private boolean panelOpen, dragging, fromTop, swipingPages;
    private double startX, startY;
    /** edit mode (jiggling icons) */
    private boolean editing;
    private float editT;
    private long editAt;
    /** the widget gallery sheet */
    private boolean gallery;
    private float galleryT, galleryScroll, galleryScrollTarget;
    /** a widget being dragged in edit mode */
    private int dragWidget = -1;
    private double dragX, dragY, grabDX, grabDY;
    /** where each item is shown (eases toward its spot so things slide when the layout changes) */
    private final Map<String, float[]> shown = new HashMap<>();
    private final Map<String, Long> appearAt = new HashMap<>();
    private List<Item> items = new ArrayList<>();

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        startX = x;
        startY = y;
        if (gallery) return super.mouseClicked(x, y, button);
        fromTop = y < 46 && !editing;
        dragging = true;
        swipingPages = false;
        if (editing) {
            // pick up a widget (not by its remove badge)
            for (Item it : items) {
                if (it.widget == null || it.page != page) continue;
                float[] r = rect(it);
                if (G.in(x, y, Math.round(r[0]), Math.round(r[1]), Math.round(r[2]), Math.round(r[3])) && !(x < r[0] + 12 && y < r[1] + 12)) {
                    dragWidget = it.widgetIndex;
                    dragX = x;
                    dragY = y;
                    grabDX = x - r[0];
                    grabDY = y - r[1];
                    cancelPress();
                    Sounds.play(Sounds.TAP, 1.3f, 0.25f);
                    return true;
                }
            }
        }
        return super.mouseClicked(x, y, button);
    }

    @Override
    public boolean mouseDragged(double x, double y, double dx, double dy) {
        if (gallery) {
            galleryScrollTarget -= (float) dy;
            galleryScroll = galleryScrollTarget;
            return super.mouseDragged(x, y, 0, 0);
        }
        if (dragWidget >= 0) { dragX = x; dragY = y; return true; }
        super.mouseDragged(x, y, 0, 0);
        double tx = x - startX, ty = y - startY;
        if (panelOpen) {
            pull = (float) Math.max(0, Math.min(1, 1 + ty / 140));
            return true;
        }
        if (fromTop && ty > 0 && Math.abs(ty) > Math.abs(tx) && !swipingPages) {
            pull = (float) Math.min(1, ty / 140);
            offX = 0;
        } else if (startY < G.H - 66 && (Math.abs(tx) > 6 || swipingPages)) {
            swipingPages = true;
            // follows your finger; past the first / last page it gets stiff
            boolean edge = (tx > 0 && page == 0) || (tx < 0 && page >= pageCount - 1);
            offX = edge ? (float) (Math.signum(tx) * Math.sqrt(Math.abs(tx)) * 4.2) : (float) tx;
            pull = 0;
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        dragging = false;
        if (gallery) return super.mouseReleased(x, y, button);
        if (dragWidget >= 0) {
            dropWidget(x, y);
            dragWidget = -1;
            return true;
        }
        if (panelOpen) {
            if (pull < 0.6f) { panelOpen = false; Sounds.play(Sounds.TAP, 0.9f, 0.4f); }
        } else if (pull > 0.4f) {
            panelOpen = true;
            Sounds.play(Sounds.TAP, 1.1f, 0.4f);
        }
        pull = panelOpen ? 1f : 0f;
        if (swipingPages) {
            double tx = x - startX;
            int to = page;
            if (tx < -40 && page < pageCount - 1) to++;
            if (tx > 40 && page > 0) to--;
            // keep the motion continuous: the page offset carries into the spring
            pageShown = page - offX / G.W;
            page = to;
            offX = 0;
            swipingPages = false;
            return super.mouseReleased(x, y, button);
        }
        return super.mouseReleased(x, y, button);
    }

    @Override
    public boolean mouseScrolled(double x, double y, double amount) {
        if (gallery) { galleryScrollTarget -= (float) amount * 24; return true; }
        if (amount < 0 && page < pageCount - 1) page++;
        else if (amount > 0 && page > 0) page--;
        return true;
    }

    @Override
    public boolean back() {
        if (gallery) { gallery = false; return true; }
        if (editing) { editing = false; return true; }
        if (panelOpen) { panelOpen = false; pull = 0; return true; }
        if (page != 0) { page = 0; return true; }
        return false;
    }

    @Override
    public void onClose() { editing = false; gallery = false; dragWidget = -1; }

    // ---------- drawing ----------

    @Override
    protected void draw(G g, int mx, int my, float pt) {
        Wallpapers.draw(g, Settings.get().wallpaper, 0, 0, G.W, G.H);
        items = layout();
        page = Math.max(0, Math.min(pageCount - 1, page));
        // hold to edit
        if (!editing && !gallery && !panelOpen && holding(480)) {
            editing = true;
            editAt = System.currentTimeMillis();
            cancelPress();
            Sounds.play(Sounds.TAP, 1.5f, 0.35f);
        }
        if (!dragging) {
            offX *= 0.7f;
            if (Math.abs(offX) < 0.05f) offX = 0;
        }
        pageShown += (page - pageShown) * 0.22f;
        if (Math.abs(page - pageShown) < 0.001f) pageShown = page;
        editT += ((editing ? 1f : 0f) - editT) * 0.25f;
        galleryT += ((gallery ? 1f : 0f) - galleryT) * (gallery ? 0.28f : 0.35f);
        if (galleryT < 0.002f && !gallery) galleryT = 0;
        float target = dragging ? pull : (panelOpen ? 1f : 0f);
        panel += (target - panel) * (dragging ? 0.6f : 0.3f);
        if (Math.abs(target - panel) < 0.003f) panel = target;
        var pose = g.g.pose();
        pose.pushMatrix();
        float zoom = 1f - 0.04f * panel - 0.06f * galleryT;
        pose.translate(G.W / 2f, G.H / 2f);
        pose.scale(zoom, zoom);
        pose.translate(-G.W / 2f, -G.H / 2f);
        drawPages(g, mx, my);
        drawDock(g, mx, my);
        if (editT > 0.01f) editBar(g);
        pose.popMatrix();
        if (panel > 0.001f) focusPanel(g);
        if (galleryT > 0.001f) gallery(g);
    }

    private void drawPages(G g, int mx, int my) {
        int cw = cellW();
        long now = System.currentTimeMillis();
        Item dragged = null;
        for (Item it : items) {
            float[] r = rect(it);
            float px = (it.page - pageShown) * G.W + offX;
            // ease toward the spot (things slide over when the layout changes); the page swipe is added on top
            float[] s = shown.get(it.key());
            if (s == null || Math.abs(s[2] - it.page) > 0.01f) {
                s = new float[]{r[0], r[1], it.page};
                shown.put(it.key(), s);
            }
            s[0] += (r[0] - s[0]) * 0.3f;
            s[1] += (r[1] - s[1]) * 0.3f;
            if (s[0] + px + r[2] < -10 || s[0] + px > G.W + 10) continue;
            if (it.widget != null && it.widgetIndex == dragWidget) { dragged = it; continue; }
            if (it.widget == null) {
                drawIcon(g, it, Math.round(s[0] + px), Math.round(s[1]), mx, my, px);
            } else {
                drawWidget(g, it, s[0] + px, s[1], r[2], r[3], now);
            }
        }
        if (dragged != null) {
            float[] r = rect(dragged);
            float x = (float) (dragX - grabDX), y = (float) (dragY - grabDY);
            var pose = g.g.pose();
            pose.pushMatrix();
            pose.translate(x + r[2] / 2, y + r[3] / 2);
            pose.scale(1.06f, 1.06f);
            pose.translate(-(x + r[2] / 2), -(y + r[3] / 2));
            g.round(Math.round(x) + 2, Math.round(y) + 4, Math.round(r[2]), Math.round(r[3]), 14, 0x33000000);
            Widgets.home(g, dragged.widget, Math.round(x), Math.round(y), Math.round(r[2]), Math.round(r[3]), dragged.medium);
            pose.popMatrix();
        }
        // page dots
        if (pageCount > 1) {
            int dy = G.H - 75, total = pageCount * 7;
            g.round(G.W / 2 - total / 2 - 5, dy - 4, total + 10, 9, 4, 0x22000000);
            for (int i = 0; i < pageCount; i++) {
                float on = Math.max(0, 1 - Math.abs(i - pageShown));
                int a = 0x66 + Math.round(0x99 * on);
                g.circle(G.W / 2 - total / 2 + i * 7 + 3, dy, 2, (a << 24) | 0xFFFFFF);
            }
        }
    }

    /** a little rock back and forth while editing, different for each item */
    private void wiggle(G g, String key, float cx, float cy, float amount) {
        if (editT < 0.01f) return;
        double t = System.currentTimeMillis() / 1000.0;
        float ph = (key.hashCode() & 1023) / 100f;
        float deg = (float) Math.sin(t * 15 + ph) * 2.2f * amount * editT;
        var pose = g.g.pose();
        pose.translate(cx, cy);
        pose.rotate((float) Math.toRadians(deg));
        pose.translate(-cx, -cy);
    }

    private void drawWidget(G g, Item it, float x, float y, float w, float h, long now) {
        var pose = g.g.pose();
        pose.pushMatrix();
        wiggle(g, it.key(), x + w / 2, y + h / 2, 0.5f);
        // a new widget pops in
        Long at = appearAt.get(it.key());
        if (at != null && at > 0) {
            float t = Math.min(1f, (now - at) / 380f);
            float sc = t >= 1 ? 1 : backOut(t);
            pose.translate(x + w / 2, y + h / 2);
            pose.scale(sc, sc);
            pose.translate(-(x + w / 2), -(y + h / 2));
        }
        int ix = Math.round(x), iy = Math.round(y), iw = Math.round(w), ih = Math.round(h);
        Widgets.home(g, it.widget, ix, iy, iw, ih, it.medium);
        g.center(Widgets.name(it.widget), x + w / 2 + 0.5f, y + h + 3.5f, 0x88000000, 0.55f);
        g.center(Widgets.name(it.widget), x + w / 2, y + h + 3, 0xFFFFFFFF, 0.55f);
        if (editT > 0.02f) {
            // remove badge
            int a = Math.round(editT * 255);
            g.circle(ix + 2, iy + 2, 7, (a << 24) | 0x8E8E93);
            g.fill(ix - 2, iy + 2, 9, 1, (a << 24) | 0xFFFFFF);
            final int wi = it.widgetIndex;
            if (editing) hit(ix - 6, iy - 6, 16, 16, () -> {
                Settings.get().homeWidgets.remove(wi);
                Settings.get().save();
                Sounds.play(Sounds.TAP, 0.9f, 0.4f);
            });
        } else if (it.page == page && !swipingPages) {
            final String type = it.widget;
            if (type.equals("music") && it.medium) {
                // the music widget's buttons work right there
                hit(ix, iy, iw, ih, () -> {});
            }
            hit(ix, iy, iw, ih, () -> {
                if (type.equals("music") && it.medium) {
                    Integer b = Widgets.musicButton(ix, iy, iw, ih, lastX, lastY);
                    if (b != null && dev.phonemod.phone.media.Playing.active()) {
                        if (b < 0) dev.phonemod.phone.media.Playing.previous(); else if (b > 0) dev.phonemod.phone.media.Playing.next();
                        else dev.phonemod.phone.media.Playing.toggle();
                        return;
                    }
                }
                Phone.get().open(Widgets.app(type));
            });
        }
        pose.popMatrix();
    }

    private double lastX, lastY;

    @Override
    protected boolean tap(double x, double y) {
        lastX = x;
        lastY = y;
        if (super.tap(x, y)) return true;
        // tapping an empty spot while editing finishes
        if (editing && !gallery) { editing = false; return true; }
        return false;
    }

    private static float backOut(float t) {
        float c = 1.7f;
        float u = t - 1;
        return 1 + (c + 1) * u * u * u + c * u * u;
    }

    private void drawIcon(G g, Item it, int x, int y, int mx, int my, float pageX) {
        var pose = g.g.pose();
        pose.pushMatrix();
        wiggle(g, it.key(), x + ICON / 2f, y + ICON / 2f, 1f);
        icon(g, it.app, x, y, mx, my, it.page == page && !swipingPages);
        String label = g.ellipsize(it.app.name(), cellW() - 2, 0.6f);
        g.center(label, x + ICON / 2f + 0.5f, y + ICON + 4.5f, 0x88000000, 0.6f);
        g.center(label, x + ICON / 2f, y + ICON + 4, 0xFFFFFFFF, 0.6f);
        pose.popMatrix();
    }

    private void drawDock(G g, int mx, int my) {
        List<App> dock = new ArrayList<>();
        for (App a : Phone.get().homeApps()) if (DOCK.contains(a.id())) dock.add(a);
        dock.sort((a, b) -> DOCK.indexOf(a.id()) - DOCK.indexOf(b.id()));
        g.round(7, G.H - 64, G.W - 14, 54, 18, 0x55FFFFFF);
        int dw = (G.W - 16) / Math.max(4, dock.size());
        for (int i = 0; i < dock.size(); i++) {
            int cx = 8 + i * dw + dw / 2;
            var pose = g.g.pose();
            pose.pushMatrix();
            wiggle(g, dock.get(i).id(), cx, G.H - 57 + ICON / 2f, 1f);
            icon(g, dock.get(i), cx - ICON / 2, G.H - 57, mx, my, true);
            pose.popMatrix();
        }
    }

    /** edit mode: "+" (add a widget) on the left, Done on the right */
    private void editBar(G g) {
        int a = Math.round(editT * 255);
        int y = App.STATUS - 2 - Math.round((1 - editT) * 10);
        g.round(8, y, 20, 14, 7, (Math.round(editT * 0xDD) << 24) | 0xF2F2F7);
        g.center("+", 18, y + 2, (a << 24), 0.9f);
        g.round(G.W - 40, y, 32, 14, 7, (Math.round(editT * 0xDD) << 24) | 0xF2F2F7);
        g.center("Done", G.W - 24, y + 3.5f, (a << 24), 0.6f);
        if (editing) {
            hit(4, y - 4, 28, 22, () -> { gallery = true; galleryScroll = galleryScrollTarget = 0; Sounds.play(Sounds.TAP, 1.2f, 0.35f); });
            hit(G.W - 44, y - 4, 40, 22, () -> { editing = false; Sounds.play(Sounds.TAP, 1.0f, 0.35f); });
        }
    }

    private void dropWidget(double x, double y) {
        List<String> ws = Settings.get().homeWidgets;
        if (dragWidget < 0 || dragWidget >= ws.size()) return;
        // the new spot: before the first widget (in reading order) whose middle is past the drop point
        Item self = null;
        for (Item it : items) if (it.widget != null && it.widgetIndex == dragWidget) self = it;
        if (self == null) return;
        float[] r = rect(self);
        double cx = x - grabDX + r[2] / 2, cy = y - grabDY + r[3] / 2;
        int to = 0;
        for (Item it : items) {
            if (it.widget == null || it.widgetIndex == dragWidget || it.page != page) continue;
            float[] o = rect(it);
            double ocx = o[0] + o[2] / 2, ocy = o[1] + o[3] / 2;
            boolean before = ocy + o[3] / 2 < cy || (Math.abs(ocy - cy) < o[3] / 2 && ocx < cx);
            if (before) to = Math.max(to, it.widgetIndex < dragWidget ? it.widgetIndex + 1 : it.widgetIndex);
        }
        String w = ws.remove(dragWidget);
        to = Math.max(0, Math.min(ws.size(), to));
        ws.add(to, w);
        // it eases from where it was dropped
        int nth = 0;
        for (int i = 0; i < to; i++) if (ws.get(i).equals(w)) nth++;
        shown.put("w:" + w + "#" + nth, new float[]{(float) (x - grabDX), (float) (y - grabDY), page});
        Settings.get().save();
        Sounds.play(Sounds.TAP, 1.1f, 0.3f);
    }

    // ---------- the widget gallery ----------

    private void gallery(G g) {
        g.fill(0, 0, G.W, G.H, ((int) (galleryT * 120) << 24));
        if (gallery) hit(0, 0, G.W, App.STATUS + 20, () -> gallery = false);
        int top = App.STATUS + 24;
        int y0 = Math.round(top + (G.H - top) * (1 - galleryT));
        boolean dark = Theme.dark();
        int bg = dark ? 0xFF1C1C1E : 0xFFF2F2F7, fg = dark ? 0xFFFFFFFF : 0xFF000000;
        g.round(0, y0, G.W, G.H - top + 20, 16, bg);
        g.round(G.W / 2 - 14, y0 + 4, 28, 3, 2, 0x55888888);
        g.center("Add a Widget", G.W / 2f, y0 + 12, fg, 0.85f);
        g.text("×", G.W - 16, y0 + 9, Theme.sub(), 1.1f);
        if (gallery) hit(G.W - 24, y0 + 4, 24, 20, () -> gallery = false);
        int listTop = y0 + 28;
        int rowH = 82;
        int maxScroll = Math.max(0, Widgets.HOME.length * rowH - (G.H - listTop) + 8);
        galleryScrollTarget = Math.max(0, Math.min(maxScroll, galleryScrollTarget));
        galleryScroll += (galleryScrollTarget - galleryScroll) * 0.35f;
        g.clip(0, listTop, G.W, G.H - listTop);
        int y = listTop - Math.round(galleryScroll);
        for (int i = 0; i < Widgets.HOME.length; i++) {
            String type = Widgets.HOME[i];
            if (y + rowH > listTop && y < G.H) {
                g.text(Widgets.HOME_NAMES[i], 12, y + 2, fg, 0.7f);
                // small and wide previews, scaled down
                preview(g, type, false, 12, y + 12, 0.55f);
                preview(g, type, true, 70, y + 12, 0.55f);
                g.center("Small", 12 + 78 * 0.55f / 2, y + 72, Theme.sub(), 0.45f);
                g.center("Wide", 70 + 168 * 0.55f / 2, y + 72, Theme.sub(), 0.45f);
                if (gallery) {
                    hit(10, Math.max(y + 10, listTop), 46, 62, () -> addWidget(type, false));
                    hit(68, Math.max(y + 10, listTop), 96, 62, () -> addWidget(type, true));
                }
            }
            y += rowH;
        }
        g.unclip();
    }

    private void preview(G g, String type, boolean medium, int x, int y, float sc) {
        int w = medium ? cellW() * 4 - 8 : cellW() * 2 - 8, h = 2 * ROW_H - 18;
        var pose = g.g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(sc, sc);
        g.round(1, 3, w, h, 14, 0x22000000);
        Widgets.home(g, type, 0, 0, w, h, medium);
        pose.popMatrix();
    }

    private void addWidget(String type, boolean medium) {
        Settings.get().homeWidgets.add(0, type + (medium ? ":m" : ":s"));
        Settings.get().save();
        String spec = type + (medium ? ":m" : ":s");
        // the new one is first of its kind; any others like it move up one in the count
        Map<String, float[]> moved = new HashMap<>();
        for (var e : shown.entrySet()) {
            String k = e.getKey();
            if (k.startsWith("w:" + spec + "#")) moved.put("w:" + spec + "#" + (Integer.parseInt(k.substring(k.indexOf('#') + 1)) + 1), e.getValue());
            else moved.put(k, e.getValue());
        }
        shown.clear();
        shown.putAll(moved);
        appearAt.put("w:" + spec + "#0", System.currentTimeMillis());
        gallery = false;
        page = 0;
        Sounds.play(Sounds.SEND);
    }

    // ---------- Focus panel ----------

    /** pulled down from the home screen: Do Not Disturb (off / muffled / silent) */
    private void focusPanel(G g) {
        int dim = (int) (panel * 150);
        g.fill(0, 0, G.W, G.H, dim << 24);
        if (panelOpen) hit(0, 0, G.W, G.H, () -> { panelOpen = false; pull = 0; });
        int h = 128;
        int y = Math.round(-h + (h + 26) * panel);
        int x = 10, w = G.W - 20;
        g.round(x, y, w, h, 16, Theme.dark() ? 0xF02A2A2E : 0xF2F2F2F7);
        int tc = Theme.dark() ? 0xFFFFFFFF : 0xFF000000;
        g.image(dev.phonemod.phone.Ids.of("textures/ui/moon.png"), x + 10, y + 9, 12, 12, 64, 64, 0xFF5E5CE6);
        g.text("Do Not Disturb", x + 27, y + 11, tc, 0.8f);
        String[] names = {"Off", "Muffled", "Silent"};
        String[] desc = {"Calls and texts as normal", "Quieter rings and texts", "No sounds or pop-ups"};
        int cur = Settings.get().dnd;
        for (int i = 0; i < 3; i++) {
            int ry = y + 28 + i * 31;
            boolean on = i == cur;
            g.round(x + 8, ry, w - 16, 27, 9, on ? 0xFF5E5CE6 : (Theme.dark() ? 0xFF3A3A3C : 0xFFFFFFFF));
            int fc = on ? 0xFFFFFFFF : tc;
            g.text(names[i], x + 16, ry + 5, fc, 0.72f);
            g.text(desc[i], x + 16, ry + 15, on ? 0xDDFFFFFF : 0xFF8E8E93, 0.5f);
            if (on) g.right("✓", x + w - 16, ry + 8, 0xFFFFFFFF, 0.8f);
            final int idx = i;
            if (panelOpen) hit(x + 8, ry, w - 16, 27, () -> {
                Settings.get().dnd = idx;
                Settings.get().save();
                Sounds.play(Sounds.TOGGLE);
            });
        }
        g.round(G.W / 2 - 14, y + h - 7, 28, 3, 2, 0x55888888);
    }

    // ---------- icons ----------

    private final Map<String, Float> pressAnim = new HashMap<>();

    private void icon(G g, App app, int x, int y, int mx, int my, boolean tappable) {
        rects.put(app.id(), new float[]{x, y, ICON, ICON});
        boolean hover = mx >= x && my >= y && mx < x + ICON && my < y + ICON;
        boolean down = hover && dev.phonemod.phone.ui.PhoneScreen.mouseDown && Math.abs(offX) < 2 && pull < 0.05f && !editing;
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
        if (tappable && !editing) hit(x, y, ICON, ICON, () -> Phone.get().open(app));
    }

    private int badge(App app) {
        return switch (app.id()) {
            case "messages" -> PhoneData.get().totalUnread();
            case "contacts" -> PhoneData.get().requests.size();
            case "phone" -> (int) PhoneData.get().calls.stream().filter(c -> c.missed && c.ts > PhoneApp.lastSeenCalls).count();
            default -> 0;
        };
    }

    // test hooks
    public void testEdit() { editing = true; editT = 1f; }

    public void testGallery() { editing = true; editT = 1f; gallery = true; galleryT = 1f; }

    public void testDone() { editing = false; gallery = false; galleryT = 0; editT = 0; page = 0; pageShown = 0; }

    public void testPage(int p) { page = p; pageShown = p; }
}
