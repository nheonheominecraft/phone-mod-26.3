package dev.phonemod.phone.ui;

import dev.phonemod.phone.Phone;
import dev.phonemod.phone.Sounds;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.data.Settings;

import java.util.ArrayList;
import java.util.List;

/**
 * The app switcher: swipe up on the bar at the bottom and the apps you've had open line up as cards.
 * Slide sideways to look through them, tap one to go back into it, flick one up to close it,
 * tap the empty space (or the bar again) to go home.
 */
public final class Switcher {
    private static final float SCALE = 0.6f, GAP = 10f;
    private static final float CW = G.W * SCALE, CH = G.H * SCALE;

    private static boolean open;
    private static long openedAt, closingAt;
    private static App closingTo;
    private static float scroll, scrollTarget;
    private static double pressX, pressY, lastX;
    private static boolean pressed, horizontal, vertical;
    private static int dragCard = -1;
    private static float dragY;
    /** a card flying away after being flicked up */
    private static App flying;
    private static float flyX, flyY0;
    private static long flyAt;

    private Switcher() {}

    public static boolean isOpen() { return open; }

    /** gone at once (the phone was put away) */
    public static void cancel() { open = false; closingAt = 0; }

    public static boolean show() {
        if (Phone.get().recents().isEmpty() || Phone.get().locked()) return false;
        open = true;
        openedAt = System.currentTimeMillis();
        closingAt = 0;
        scroll = scrollTarget = 0;
        Sounds.play(Sounds.TAP, 0.8f, 0.3f);
        return true;
    }

    /** leave the switcher into an app (or home, if null) */
    public static void close(App to) {
        if (!open || closingAt != 0) return;
        closingAt = System.currentTimeMillis();
        closingTo = to;
    }

    private static float stride() { return CW + GAP; }

    private static float cardX(int i) { return G.W / 2f - CW / 2 + i * stride() - scroll; }

    private static final float CY = (G.H - CH) / 2f + 6;

    private static float ease(float t) { return 1f - (float) Math.pow(1f - Math.min(1f, Math.max(0f, t)), 3); }

    public static void render(G g, float pt) {
        Phone phone = Phone.get();
        List<App> recents = new ArrayList<>(phone.recents());
        long now = System.currentTimeMillis();
        float in = ease((now - openedAt) / 300f);
        float out = closingAt == 0 ? 0 : ease((now - closingAt) / 260f);
        if (closingAt != 0 && now - closingAt >= 260) {
            open = false;
            App to = closingTo;
            closingAt = 0;
            if (to != null) phone.openDirect(to); else phone.goHomeDirect();
            return;
        }
        if (!pressed) {
            scroll += (scrollTarget - scroll) * 0.3f;
            if (Math.abs(scrollTarget - scroll) < 0.2f) scroll = scrollTarget;
        }

        // home screen behind, dimmed
        Wallpapers.draw(g, Settings.get().wallpaper, 0, 0, G.W, G.H);
        g.fill(0, 0, G.W, G.H, ((int) (150 * in * (1 - out))) << 24);

        var pose = g.g.pose();
        for (int i = recents.size() - 1; i >= 0; i--) {
            App app = recents.get(i);
            float x = cardX(i), y = CY;
            float s = SCALE;
            // opening: the first card shrinks out of the full screen; the rest slide in
            if (i == 0) {
                float k = in;
                s = lerp(1f, SCALE, k);
                x = lerp(0, x, k);
                y = lerp(0, y, k);
            } else {
                x += (1 - in) * G.W * 0.6f;
            }
            // closing into an app: that card grows back to full screen; others fade off
            if (out > 0) {
                if (app == closingTo) {
                    s = lerp(s, 1f, out);
                    x = lerp(x, 0, out);
                    y = lerp(y, 0, out);
                } else {
                    y += out * 30;
                }
            }
            if (i == dragCard) y += Math.min(0, dragY);
            if (x > G.W + 4 || x + G.W * s < -4) continue;
            float w = G.W * s, h = G.H * s;
            // name and icon above the card
            if (out == 0 && in > 0.6f) {
                g.image(app.icon(), x + 2, y - 13, 10, 10, 128, 128);
                g.text(app.name(), x + 15, y - 11, 0xFFFFFFFF, 0.6f);
            }
            g.fill(Math.round(x) - 1, Math.round(y) - 1, Math.round(w) + 2, Math.round(h) + 2, 0x44000000);
            g.clip(Math.round(x), Math.round(y), Math.max(1, Math.round(w)), Math.max(1, Math.round(h)));
            pose.pushMatrix();
            pose.translate(x, y);
            pose.scale(s, s);
            g.fill(0, 0, G.W, G.H, app.splashColor());
            try { app.render(g, -1, -1, pt); } catch (Throwable ignored) {}
            pose.popMatrix();
            g.unclip();
        }

        // a closed card flying off the top
        if (flying != null) {
            float t = (now - flyAt) / 220f;
            if (t >= 1f) flying = null;
            else {
                float y = flyY0 - ease(t) * (CH + 60);
                g.clip(Math.round(flyX), Math.round(y), Math.round(CW), Math.round(CH));
                pose.pushMatrix();
                pose.translate(flyX, y);
                pose.scale(SCALE, SCALE);
                g.fill(0, 0, G.W, G.H, flying.splashColor());
                try { flying.render(g, -1, -1, pt); } catch (Throwable ignored) {}
                pose.popMatrix();
                g.unclip();
            }
        }
        if (recents.isEmpty() && flying == null && closingAt == 0) close(null);
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }

    // ---------- input (phone units) ----------

    public static void mouseClicked(double x, double y) {
        pressX = lastX = x;
        pressY = y;
        pressed = true;
        horizontal = vertical = false;
        dragCard = cardAt(x, y);
        dragY = 0;
    }

    public static void mouseDragged(double x, double y) {
        double tx = x - pressX, ty = y - pressY;
        if (!horizontal && !vertical && Math.abs(tx) + Math.abs(ty) > 5) {
            if (Math.abs(ty) > Math.abs(tx) && dragCard >= 0 && ty < 0) vertical = true; else horizontal = true;
        }
        if (horizontal) {
            scroll -= (float) (x - lastX);
            scrollTarget = scroll;
        } else if (vertical) {
            dragY = (float) ty;
        }
        lastX = x;
    }

    public static void mouseReleased(double x, double y) {
        pressed = false;
        List<App> recents = Phone.get().recents();
        if (vertical && dragCard >= 0 && dragCard < recents.size()) {
            if (dragY < -45) {
                // flick up: close that app
                flying = recents.get(dragCard);
                flyX = cardX(dragCard);
                flyY0 = CY + dragY;
                flyAt = System.currentTimeMillis();
                Phone.get().removeRecent(flying);
                Sounds.play(Sounds.CLOSE, 1.1f, 0.6f);
            }
        } else if (!horizontal) {
            int c = cardAt(x, y);
            if (c >= 0 && c < recents.size()) close(recents.get(c)); else close(null);
        }
        // snap to the nearest card
        int n = Math.max(1, Phone.get().recents().size());
        int idx = Math.round(scroll / stride());
        scrollTarget = Math.max(0, Math.min(n - 1, idx)) * stride();
        dragCard = -1;
        dragY = 0;
        vertical = horizontal = false;
    }

    private static int cardAt(double x, double y) {
        int n = Phone.get().recents().size();
        for (int i = 0; i < n; i++) {
            float cx = cardX(i);
            if (x >= cx && x < cx + CW && y >= CY && y < CY + CH) return i;
        }
        return -1;
    }
}
