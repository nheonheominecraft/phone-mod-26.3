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
    private static final float CW = G.PW * SCALE, CH = G.PH * SCALE;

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

    private static final float CY = (G.PH - CH) / 2f + 6;

    private static float ease(float t) { return 1f - (float) Math.pow(1f - Math.min(1f, Math.max(0f, t)), 3); }

    /** ease out with a small overshoot (a soft spring) */
    private static float spring(float t) {
        t = Math.min(1f, Math.max(0f, t));
        float u = t - 1;
        return 1 + 2.0f * u * u * u + 1.0f * u * u;
    }

    // smooth motion: sideways speed after a flick, the dragged card's eased position, gap closing after a swipe-away
    private static float velocity, dragShown;
    private static long lastStep, lastMove;
    private static int gapIndex = -1;
    private static long gapAt;

    public static void render(G g, float pt) {
        Phone phone = Phone.get();
        List<App> recents = new ArrayList<>(phone.recents());
        long now = System.currentTimeMillis();
        float in = spring((now - openedAt) / 420f);
        float out = closingAt == 0 ? 0 : ease((now - closingAt) / 320f);
        if (closingAt != 0 && now - closingAt >= 320) {
            open = false;
            App to = closingTo;
            closingAt = 0;
            if (to != null) phone.openDirect(to); else phone.goHomeDirect();
            return;
        }
        long nn = System.nanoTime();
        float dt = lastStep == 0 ? 1f : Math.min(4f, (nn - lastStep) / 16_666_666f);
        lastStep = nn;
        float maxScroll = Math.max(0, (recents.size() - 1) * stride());
        if (!pressed) {
            // glide after a flick, then settle on the nearest card with a soft spring
            if (Math.abs(velocity) > 0.3f) {
                scroll += velocity * dt;
                velocity *= (float) Math.pow(0.9, dt);
                if (scroll < 0 || scroll > maxScroll) velocity *= (float) Math.pow(0.5, dt);
                int idx = Math.round(scroll / stride());
                scrollTarget = Math.max(0, Math.min(recents.size() - 1, idx)) * stride();
            } else {
                velocity = 0;
                scroll += (scrollTarget - scroll) * (1 - (float) Math.pow(0.78, dt));
                if (Math.abs(scrollTarget - scroll) < 0.2f) scroll = scrollTarget;
            }
        }
        float dragGoal = dragCard >= 0 && vertical ? Math.min(0, dragY) : 0;
        dragShown += (dragGoal - dragShown) * (1 - (float) Math.pow(pressed ? 0.3 : 0.7, dt));
        if (Math.abs(dragGoal - dragShown) < 0.2f) dragShown = dragGoal;
        float gap = gapIndex < 0 ? 0 : 1 - ease((now - gapAt) / 300f);
        if (gap <= 0) gapIndex = -1;

        // home screen behind, dimmed
        Wallpapers.draw(g, Settings.get().wallpaper, 0, 0, G.W, G.H);
        g.fill(0, 0, G.W, G.H, ((int) (150 * in * (1 - out))) << 24);

        var pose = g.g.pose();
        // back to front: the card being opened is drawn last so nothing slides over it
        List<Integer> order = new ArrayList<>();
        for (int i = recents.size() - 1; i >= 0; i--) order.add(i);
        if (closingTo != null && closingAt != 0) {
            int ci = recents.indexOf(closingTo);
            if (ci >= 0) { order.remove(Integer.valueOf(ci)); order.add(ci); }
        }
        for (int i : order) {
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
            if (i == dragCard || (dragCard < 0 && i == lastDragCard)) y += dragShown;
            // the cards after a swiped-away one slide over to close the gap
            if (gapIndex >= 0 && i >= gapIndex) x += gap * stride();
            // cards away from the middle sit a touch smaller
            float off = Math.abs(x + w0() / 2 - G.W / 2f) / G.W;
            if (out == 0) { float k = 1 - Math.min(0.06f, off * 0.08f); float cx0 = x + G.W * s / 2, cy0 = y + G.H * s / 2; s *= k; x = cx0 - G.W * s / 2; y = cy0 - G.H * s / 2; }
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
            float t = (now - flyAt) / 280f;
            if (t >= 1f) flying = null;
            else {
                float y = flyY0 - t * t * (CH + 80) - t * 40;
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

    private static float w0() { return G.W * SCALE; }

    private static int lastDragCard = -1;

    // ---------- input (phone units) ----------

    public static void mouseClicked(double x, double y) {
        velocity = 0;
        lastMove = 0;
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
            float d = (float) (x - lastX);
            float max = Math.max(0, (Phone.get().recents().size() - 1) * stride());
            if (scroll < 0 || scroll > max) d *= 0.4f; // the ends push back
            scroll -= d;
            scrollTarget = scroll;
            long now = System.nanoTime();
            float frames = Math.max(1f, (now - lastMove) / 16_666_666f);
            velocity = lastMove == 0 || frames > 6 ? -d : velocity * 0.4f - d / Math.min(frames, 3f) * 0.6f;
            lastMove = now;
        } else if (vertical) {
            dragY = (float) ty;
        }
        lastX = x;
    }

    public static void mouseReleased(double x, double y) {
        pressed = false;
        if (!horizontal || System.nanoTime() - lastMove > 90_000_000L) velocity = 0;
        velocity = Math.max(-40f, Math.min(40f, velocity));
        lastDragCard = dragCard;
        List<App> recents = Phone.get().recents();
        if (vertical && dragCard >= 0 && dragCard < recents.size()) {
            if (dragY < -45) {
                // flick up: close that app
                flying = recents.get(dragCard);
                flyX = cardX(dragCard);
                flyY0 = CY + dragY;
                flyAt = System.currentTimeMillis();
                gapIndex = dragCard;
                gapAt = flyAt;
                dragShown = 0;
                lastDragCard = -1;
                Phone.get().removeRecent(flying);
                Sounds.play(Sounds.CLOSE, 1.1f, 0.6f);
            }
        } else if (!horizontal) {
            int c = cardAt(x, y);
            if (c >= 0 && c < recents.size()) close(recents.get(c)); else close(null);
        }
        // snap to the nearest card (where a flick would land)
        int n = Math.max(1, Phone.get().recents().size());
        int idx = Math.round((scroll + velocity * 8) / stride());
        scrollTarget = Math.max(0, Math.min(n - 1, idx)) * stride();
        if (velocity != 0) velocity = 0; // the spring takes it from here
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
