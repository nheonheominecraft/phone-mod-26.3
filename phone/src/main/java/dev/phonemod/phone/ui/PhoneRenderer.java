package dev.phonemod.phone.ui;

import dev.phonemod.phone.Phone;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.call.CallManager;
import dev.phonemod.phone.data.Settings;
import dev.phonemod.phone.net.RelayClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/** Draws the phone body and whatever is on its screen. */
public final class PhoneRenderer {
    public static final int BEZEL = 6, CASE = 3;
    public static final int OUT_W = G.W + 2 * (BEZEL + CASE);
    public static final int OUT_H = G.H + 2 * (BEZEL + CASE);

    /** last transform: GUI pixel of the screen's top-left corner and GUI pixels per phone unit */
    public static float lastX, lastY, lastScale = 1f;

    private PhoneRenderer() {}

    /** where the phone sits right now, in GUI pixels: {x, y, scale} of the outer case's top-left */
    public static float[] placement(int guiW, int guiH, float pt) {
        Phone p = Phone.get();
        Settings s = Settings.get();
        float out = p.outPrev + (p.out - p.outPrev) * pt;
        float focus = p.focusPrev + (p.focus - p.focusPrev) * pt;

        float heldScale = guiH * 0.50f / OUT_H * s.heldSize;
        float heldX = s.rightHand ? guiW - OUT_W * heldScale - guiW * 0.06f : guiW * 0.06f;
        float heldY = guiH - OUT_H * heldScale * 0.86f;
        heldY += (1f - out) * (OUT_H * heldScale + 20);

        float focusScale = Math.min(guiH * 0.94f / OUT_H, guiW * 0.6f / OUT_W);
        float focusX = (guiW - OUT_W * focusScale) / 2f;
        float focusY = (guiH - OUT_H * focusScale) / 2f;

        float e = focus * focus * (3 - 2 * focus); // smoothstep
        return new float[]{
            heldX + (focusX - heldX) * e,
            heldY + (focusY - heldY) * e,
            heldScale + (focusScale - heldScale) * e
        };
    }

    public static void render(GuiGraphics gg, int guiW, int guiH, double mouseX, double mouseY, boolean hasCursor, float pt) {
        float[] pl = placement(guiW, guiH, pt);
        float x = pl[0], y = pl[1], scale = pl[2];
        lastX = x + (BEZEL + CASE) * scale;
        lastY = y + (BEZEL + CASE) * scale;
        lastScale = scale;

        var pose = gg.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(scale, scale);
        G g = new G(gg, scale);
        boolean mirror = Settings.get().rightHand;
        if (mirror) { pose.translate(OUT_W, 0); pose.scale(-1, 1); }
        arm(g);
        if (mirror) { pose.translate(OUT_W, 0); pose.scale(-1, 1); }

        // body: case, bezel
        int caseColor = Settings.get().caseColor | 0xFF000000;
        g.round(0, 0, OUT_W, OUT_H, 34, darken(caseColor, 0.55f));
        g.round(1, 1, OUT_W - 2, OUT_H - 2, 33, caseColor);
        g.round(CASE, CASE, OUT_W - 2 * CASE, OUT_H - 2 * CASE, 31, 0xFF0B0B0C);
        // side buttons
        g.fill(-1, 70, 2, 22, darken(caseColor, 0.7f));
        g.fill(-1, 100, 2, 36, darken(caseColor, 0.7f));
        g.fill(OUT_W - 1, 90, 2, 48, darken(caseColor, 0.7f));

        pose.translate(BEZEL + CASE, BEZEL + CASE);
        int mx = -1, my = -1;
        if (hasCursor) {
            mx = (int) Math.floor((mouseX - lastX) / scale);
            my = (int) Math.floor((mouseY - lastY) / scale);
        }
        drawScreen(g, mx, my, pt);
        pose.translate(-(BEZEL + CASE), -(BEZEL + CASE));
        if (mirror) { pose.translate(OUT_W, 0); pose.scale(-1, 1); }
        fingers(g);
        pose.popMatrix();
    }

    // ---------- the hand holding the phone (your own skin) ----------

    private static int[] skinPixels() {
        var s = dev.phonemod.phone.media.Skins.get(dev.phonemod.phone.api.PhoneApi.me());
        return s == null ? null : s.pixels;
    }

    private static boolean slim() {
        var s = dev.phonemod.phone.media.Skins.get(dev.phonemod.phone.api.PhoneApi.me());
        return s != null && s.slim;
    }

    private static int skinColor(int x, int y, int fallback) {
        int[] px = skinPixels();
        if (px == null) return fallback;
        int c = px[y * 64 + x];
        return (c >>> 24) < 128 ? fallback : c | 0xFF000000;
    }

    /** the forearm, drawn behind the phone, coming up from the bottom of the screen */
    private static void arm(G g) {
        var skin = dev.phonemod.phone.media.Skins.texture(dev.phonemod.phone.api.PhoneApi.me());
        var pose = g.g.pose();
        pose.pushMatrix();
        // the hand sits behind the lower-left part of the phone
        pose.translate(OUT_W * 0.30f, OUT_H * 0.80f);
        pose.rotate(0.42f);
        int aw = slim() ? 3 : 4;
        float w = 74, len = 260;
        if (skin != null) {
            pose.pushMatrix();
            pose.scale(1, -1);
            // left arm, front face: hand end at our anchor, shoulder off the bottom of the screen
            g.region(skin, -w / 2, -len, w, len, 32 + 4, 48 + 4, aw, 12, 64, 64);
            g.region(skin, -w / 2, -len, w, len, 48 + 4, 48 + 4, aw, 12, 64, 64);
            pose.popMatrix();
        } else {
            g.fill((int) (-w / 2), 0, (int) w, (int) len, 0xFFC69680);
        }
        pose.popMatrix();
    }

    /** thumb and fingers, drawn over the phone's edges */
    private static void fingers(G g) {
        int skinC = skinColor(37, 62, 0xFFC69680);
        int shadow = darken(skinC, 0.78f);
        // thumb over the left edge
        block(g, -9, (int) (OUT_H * 0.66f), 17, 34, skinC, shadow);
        // fingertips curling round the right edge
        for (int i = 0; i < 3; i++) {
            block(g, OUT_W - 6, (int) (OUT_H * 0.62f) + i * 24, 12, 20, skinC, shadow);
        }
    }

    private static void block(G g, int x, int y, int w, int h, int c, int shadow) {
        g.round(x - 1, y - 1, w + 2, h + 2, 6, 0x55000000);
        g.round(x, y + 2, w, h - 2, 5, shadow);
        g.round(x, y, w, h - 3, 5, c);
    }

    private static void drawScreen(G g, int mx, int my, float pt) {
        Phone phone = Phone.get();
        App app = phone.current();

        g.clip(0, 0, G.W, G.H);
        g.fill(0, 0, G.W, G.H, 0xFF000000);

        float oa = phone.openAnimPrev + (phone.openAnim - phone.openAnimPrev) * pt;
        var pose = g.g.pose();
        pose.pushMatrix();
        if (oa < 1f) {
            float e = 1f - (1f - oa) * (1f - oa);
            float s = 0.9f + 0.1f * e;
            pose.translate(G.W / 2f, G.H / 2f);
            pose.scale(s, s);
            pose.translate(-G.W / 2f, -G.H / 2f);
        }
        try {
            app.render(g, mx, my, pt);
        } catch (Throwable t) {
            g.fill(0, 0, G.W, G.H, 0xFF300000);
            g.text("App crashed:", 8, 40, 0xFFFFFFFF);
            int yy = 52;
            for (String l : g.wrap(String.valueOf(t), G.W - 16, 0.7f)) { g.text(l, 8, yy, 0xFFFFAAAA, 0.7f); yy += 8; }
        }
        pose.popMatrix();

        if (!app.fullscreen()) statusBar(g, app.lightStatusBar());
        island(g);
        banners(g);
        g.round(G.W / 2 - 34, G.H - 7, 68, 3, 2, app.lightStatusBar() || app == phone.home || app == phone.lock ? 0xFFFFFFFF : 0xFF000000);
        g.unclip();

        cornerMask(g, 0, 0, G.W, G.H, 26, 0xFF0B0B0C);
    }

    /** fills the four corners outside a rounded rect, to round off the screen */
    private static void cornerMask(G g, int x, int y, int w, int h, int r, int color) {
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
            if (inset <= 0) continue;
            g.fill(x, y + i, inset, 1, color);
            g.fill(x + w - inset, y + i, inset, 1, color);
            g.fill(x, y + h - i - 1, inset, 1, color);
            g.fill(x + w - inset, y + h - i - 1, inset, 1, color);
        }
    }

    private static void island(G g) {
        CallManager cm = CallManager.get();
        if (cm.inCall() && !(Phone.get().current() instanceof dev.phonemod.phone.apps.CallApp)) {
            // call in progress: wider green island with the timer
            g.round(G.W / 2 - 40, 5, 80, 13, 7, 0xFF000000);
            g.circle(G.W / 2 - 31, 11, 3, Theme.GREEN);
            g.right(cm.durationText(), G.W / 2 + 34, 8, Theme.GREEN, 0.6f);
            return;
        }
        g.round(G.W / 2 - 26, 5, 52, 13, 7, 0xFF000000);
    }

    public static String time() {
        LocalTime t = LocalTime.now();
        return Settings.get().use24h ? t.format(DateTimeFormatter.ofPattern("H:mm")) : t.format(DateTimeFormatter.ofPattern("h:mm"));
    }

    private static void statusBar(G g, boolean light) {
        int c = light ? 0xFFFFFFFF : 0xFF000000;
        g.text(time(), 18, 7.5f, c, 0.75f);
        int x = G.W - 18;
        // battery
        g.round(x - 14, 8, 13, 7, 2, c);
        g.round(x - 13, 9, 11, 5, 1, light ? 0xFF000000 : 0xFFFFFFFF);
        g.round(x - 12, 10, 9, 3, 1, c);
        g.fill(x - 1, 10, 1, 3, c);
        // wifi = relay connection
        boolean online = RelayClient.get().connected();
        int wc = online ? c : (c & 0x00FFFFFF) | 0x55000000;
        int wx = x - 24;
        g.fill(wx + 3, 14, 2, 1, wc);
        g.fill(wx + 2, 12, 4, 1, wc);
        g.fill(wx + 1, 10, 6, 1, wc);
        g.fill(wx, 8, 8, 1, wc);
        // signal bars
        int sx = x - 38;
        for (int i = 0; i < 4; i++) g.fill(sx + i * 3, 14 - i * 2, 2, 1 + i * 2, c);
    }

    private static void banners(G g) {
        List<Phone.Banner> list = Phone.get().banners();
        int y = 24;
        for (Phone.Banner b : list) {
            float age = b.age();
            float slide = Math.min(1f, age * 5f);
            float leave = (b.duration / 1000f) - age;
            if (leave < 0.25f) slide = Math.max(0, leave * 4f);
            int by = (int) (y - (1 - slide) * 60);
            drawBanner(g, b, 6, by, G.W - 12);
            y += 40;
        }
    }

    public static void drawBanner(G g, Phone.Banner b, int x, int y, int w) {
        g.round(x, y, w, 36, 10, Theme.dark() ? 0xF0303033 : 0xF2F4F4F6);
        if (b.face != null) g.face(b.face, b.title, x + 7, y + 7, 22);
        else if (b.appId != null && Phone.get().app(b.appId) != null) {
            g.image(Phone.get().app(b.appId).icon(), x + 7, y + 7, 22, 22, 128, 128);
        }
        int tc = Theme.dark() ? 0xFFFFFFFF : 0xFF000000;
        g.text(g.ellipsize(b.title, w - 70, 0.75f), x + 35, y + 8, tc, 0.75f);
        g.right("now", x + w - 7, y + 8, Theme.sub(), 0.6f);
        g.text(g.ellipsize(b.body, w - 44, 0.7f), x + 35, y + 20, Theme.dark() ? 0xFFCCCCCC : 0xFF333333, 0.7f);
    }

    /** returns the banner under a phone-unit point, if any */
    public static Phone.Banner bannerAt(double px, double py) {
        int y = 24;
        for (Phone.Banner b : Phone.get().banners()) {
            if (G.in(px, py, 6, y, G.W - 12, 36)) return b;
            y += 40;
        }
        return null;
    }

    /** banners in the top-left corner of the game screen, while the phone is away */
    public static void renderHudBanners(GuiGraphics gg) {
        List<Phone.Banner> list = Phone.get().hudBanners();
        if (list.isEmpty()) return;
        var pose = gg.pose();
        pose.pushMatrix();
        float s = 0.9f;
        pose.translate(4, 4);
        pose.scale(s, s);
        G g = new G(gg, s);
        int y = 0;
        for (Phone.Banner b : list) {
            float age = b.age();
            float slide = Math.min(1f, age * 5f);
            float leave = (b.duration / 1000f) - age;
            if (leave < 0.25f) slide = Math.max(0, leave * 4f);
            int bx = (int) (-(1 - slide) * 190);
            drawBanner(g, b, bx, y, 170);
            y += 40;
        }
        pose.popMatrix();
    }

    public static int darken(int argb, float f) {
        int r = (int) ((argb >> 16 & 255) * f), gr = (int) ((argb >> 8 & 255) * f), b = (int) ((argb & 255) * f);
        return 0xFF000000 | r << 16 | gr << 8 | b;
    }

    /** GUI pixel -> phone unit */
    public static double toPhoneX(double guiX) { return (guiX - lastX) / lastScale; }
    public static double toPhoneY(double guiY) { return (guiY - lastY) / lastScale; }

    public static boolean overPhone(double guiX, double guiY) {
        double px = toPhoneX(guiX), py = toPhoneY(guiY);
        return px >= -BEZEL - CASE && py >= -BEZEL - CASE && px < G.W + BEZEL + CASE && py < G.H + BEZEL + CASE;
    }

    @SuppressWarnings("unused")
    private static Minecraft mc() { return Minecraft.getInstance(); }
}
