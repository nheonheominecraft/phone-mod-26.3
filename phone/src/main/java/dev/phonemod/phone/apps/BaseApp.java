package dev.phonemod.phone.apps;

import dev.phonemod.phone.Ids;
import dev.phonemod.phone.Phone;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.Theme;
import net.minecraft.resources.Identifier;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared behaviour for the built-in apps: tap detection (a press that didn't move),
 * drag/wheel scrolling, and clickable regions registered while drawing.
 */
public abstract class BaseApp extends App {
    protected float scroll, scrollTarget;
    protected int contentHeight, viewTop = App.STATUS + 26, viewBottom = G.H - 10;
    private double pressX, pressY;
    private boolean pressed, moved;

    /** clickable areas, rebuilt every frame by render */
    protected final List<Hit> hits = new ArrayList<>();

    protected record Hit(int x, int y, int w, int h, Runnable action) {}

    private final String id, name;

    protected BaseApp(String id, String name) {
        this.id = id;
        this.name = name;
    }

    @Override public String id() { return id; }
    @Override public String name() { return name; }
    @Override public Identifier icon() { return Ids.of("textures/app/" + id + ".png"); }

    protected void hit(int x, int y, int w, int h, Runnable r) { hits.add(new Hit(x, y, w, h, r)); }

    // ---------- page slide animation ----------
    private Object lastPage;
    private int lastDepth;
    private long navStart;
    private int navDir;
    private static final float NAV_MS = 300f;

    /** how deep the app is in its own pages (list = 0, detail = 1, ...); a change slides the page */
    protected int pageDepth() { return 0; }

    /** which page is showing; when it changes the new page slides in */
    protected Object pageKey() { return pageDepth(); }

    @Override
    public final void render(G g, int mx, int my, float pt) {
        hits.clear();
        stepScroll();

        Object key = pageKey();
        int depth = pageDepth();
        if (lastPage != null && !java.util.Objects.equals(key, lastPage)) {
            navStart = System.nanoTime();
            navDir = depth >= lastDepth ? 1 : -1;
        }
        lastPage = key;
        lastDepth = depth;
        float t = Math.min(1f, (System.nanoTime() - navStart) / 1e6f / NAV_MS);
        if (t < 1f) {
            float e = 1f - (float) Math.pow(1f - t, 3);
            // forward: the new page comes in from the right over a darkened screen;
            // back: the page underneath slides back from the left
            g.fill(0, 0, G.W, G.H, 0xFF000000);
            var pose = g.g.pose();
            pose.pushMatrix();
            pose.translate(navDir > 0 ? (1 - e) * G.W : -(1 - e) * G.W * 0.35f, 0);
            draw(g, mx, my, pt);
            pose.popMatrix();
            if (navDir > 0) {
                float x = (1 - e) * G.W;
                for (int i = 0; i < 6; i++) g.fill(Math.round(x) - 6 + i, 0, 1, G.H, ((int) (6 + i * 5 * (1 - e)) << 24));
            } else {
                g.fill(0, 0, G.W, G.H, ((int) (90 * (1 - e)) << 24));
            }
            hits.clear(); // no taps while it moves
        } else {
            draw(g, mx, my, pt);
            pressHighlight(g);
        }
    }

    /** the thing under your finger darkens a little while you press it */
    private void pressHighlight(G g) {
        if (!pressed || moved || System.currentTimeMillis() - pressAt > 1500) return;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (G.in(pressX, pressY, h.x, h.y, h.w, h.h)) {
                if (h.w < G.W - 4 || h.h < 60) g.round(h.x, h.y, h.w, h.h, Math.min(8, Math.min(h.w, h.h) / 2), Theme.dark() ? 0x22FFFFFF : 0x1A000000);
                return;
            }
        }
    }

    private long pressAt;

    /** a finger held down in one place for at least ms (a long press) */
    protected boolean holding(long ms) { return pressed && !moved && System.currentTimeMillis() - pressAt >= ms; }

    protected double pressX() { return pressX; }

    protected double pressY() { return pressY; }

    /** forget the current press (for apps that handle a gesture themselves) */
    protected void cancelPress() { pressed = false; }

    protected abstract void draw(G g, int mx, int my, float pt);

    /** a tap (press + release without moving). Default: run the topmost hit area. */
    protected boolean tap(double x, double y) {
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (G.in(x, y, h.x, h.y, h.w, h.h)) { h.action.run(); return true; }
        }
        return false;
    }

    /** called on press, before we know if it's a tap; for text fields etc. */
    protected void press(double x, double y) {}

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button != com.mojang.blaze3d.platform.InputConstants.MOUSE_BUTTON_LEFT) return false;
        pressX = x; pressY = y; pressed = true; moved = false; pressAt = System.currentTimeMillis();
        press(x, y);
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, double dx, double dy) {
        if (!pressed) return false;
        if (Math.abs(x - pressX) + Math.abs(y - pressY) > 4) moved = true;
        if (moved) dragScroll(-dy);
        return true;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (!pressed) return false;
        pressed = false;
        if (!moved) return tap(x, y);
        // let go while moving: it keeps gliding (like iOS)
        if (System.nanoTime() - lastDrag > 90_000_000L) velocity = 0;
        velocity = Math.max(-60f, Math.min(60f, velocity));
        return true;
    }

    // ---------- iOS-style scrolling: follows your finger, glides on, rubber-bands at the ends ----------
    private float velocity;
    private long lastDrag, lastStep;
    private boolean dragging;

    private float maxScroll() { return Math.max(0, contentHeight - (viewBottom - viewTop)); }

    private void dragScroll(double d) {
        float max = maxScroll();
        // past either end it gets harder to pull
        if (scrollTarget < 0 || scrollTarget > max) d *= 0.35;
        scrollTarget += (float) d;
        scroll = scrollTarget;
        long now = System.nanoTime();
        float frames = Math.max(1f, (now - lastDrag) / 16_666_666f);
        velocity = lastDrag == 0 || frames > 6 ? (float) d : velocity * 0.4f + (float) d / Math.min(frames, 3f) * 0.6f;
        lastDrag = now;
        dragging = true;
    }

    private void stepScroll() {
        long now = System.nanoTime();
        float dt = lastStep == 0 ? 1f : Math.min(4f, (now - lastStep) / 16_666_666f);
        lastStep = now;
        boolean held = pressed && moved;
        if (!held) dragging = false;
        float max = maxScroll();
        if (!held) {
            if (Math.abs(velocity) > 0.05f) {
                scrollTarget += velocity * dt;
                velocity *= (float) Math.pow(0.95, dt);
                if (scrollTarget < 0 || scrollTarget > max) velocity *= (float) Math.pow(0.6, dt);
            } else velocity = 0;
            // spring back from past the ends
            if (scrollTarget < 0) scrollTarget += (0 - scrollTarget) * (1 - (float) Math.pow(0.78, dt));
            if (scrollTarget > max) scrollTarget += (max - scrollTarget) * (1 - (float) Math.pow(0.78, dt));
            if (Math.abs(scrollTarget) < 0.2f && scrollTarget < 0) scrollTarget = 0;
            if (scrollTarget > max && scrollTarget - max < 0.2f) scrollTarget = max;
        }
        scroll += (scrollTarget - scroll) * (1 - (float) Math.pow(0.5, dt));
        if (Math.abs(scrollTarget - scroll) < 0.2f) scroll = scrollTarget;
    }

    @Override
    public boolean mouseScrolled(double x, double y, double amount) {
        scrollBy(-amount * 24);
        return true;
    }

    protected void scrollBy(double d) {
        float max = maxScroll();
        velocity = 0;
        scrollTarget = (float) Math.max(0, Math.min(max, scrollTarget + d));
    }

    protected void scrollToEnd() {
        velocity = 0;
        scrollTarget = Math.max(0, contentHeight - (viewBottom - viewTop));
    }

    protected boolean visible(int y, int h) {
        return y + h > viewTop && y < viewBottom;
    }

    // ---------- common pieces ----------

    protected void background(G g) { g.fill(0, 0, G.W, G.H, Theme.bg()); }

    /** big left-aligned title like "Messages", with optional back label */
    protected void largeTitle(G g, String title, String back, Runnable onBack) {
        int y = App.STATUS + 2;
        if (back != null) backButton(g, back, y, onBack);
        g.text(title, 12, y + 14, Theme.text(), 1.6f);
    }

    protected void backButton(G g, String label, int y, Runnable onBack) {
        g.text("<", 8, y + 2, Theme.BLUE, 1.1f);
        if (label != null && !label.isEmpty()) g.text(label, 17, y + 3, Theme.BLUE, 0.8f);
        hit(0, y - 2, 70, 16, onBack == null ? () -> Phone.get().back() : onBack);
    }

    /** small centred title bar with a back button, for detail pages */
    protected void bar(G g, String title, String back, Runnable onBack) {
        int y = App.STATUS + 2;
        g.fill(0, 0, G.W, App.STATUS + 22, Theme.dark() ? 0xF0101010 : 0xF5F8F8F8);
        g.hline(0, App.STATUS + 22, G.W, Theme.line());
        if (back != null) backButton(g, back, y + 2, onBack);
        g.center(g.ellipsize(title, 100, 0.85f), G.W / 2f, y + 5, Theme.text(), 0.85f);
    }

    protected void button(G g, String label, int x, int y, int w, int h, int bg, int fg, Runnable r) {
        g.round(x, y, w, h, Math.min(h / 2, 8), bg);
        g.center(label, x + w / 2f, y + (h - 7) / 2f, fg, 0.8f);
        hit(x, y, w, h, r);
    }

    protected void dot(G g, int x, int y, boolean online) {
        g.circle(x, y, 3, online ? Theme.GREEN : 0xFF9A9A9A);
    }

    protected static String ago(long ts) {
        long s = (System.currentTimeMillis() - ts) / 1000;
        if (s < 60) return "now";
        if (s < 3600) return (s / 60) + "m";
        if (s < 86400) return (s / 3600) + "h";
        java.time.LocalDate d = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault()).toLocalDate();
        long days = java.time.temporal.ChronoUnit.DAYS.between(d, java.time.LocalDate.now());
        if (days == 1) return "Yesterday";
        if (days < 7) return d.getDayOfWeek().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.getDefault());
        return d.getMonthValue() + "/" + d.getDayOfMonth();
    }

    protected static String clock(long ts) {
        java.time.LocalTime t = java.time.Instant.ofEpochMilli(ts).atZone(java.time.ZoneId.systemDefault()).toLocalTime();
        return dev.phonemod.phone.data.Settings.get().use24h
            ? t.format(java.time.format.DateTimeFormatter.ofPattern("H:mm"))
            : t.format(java.time.format.DateTimeFormatter.ofPattern("h:mm a"));
    }
}
