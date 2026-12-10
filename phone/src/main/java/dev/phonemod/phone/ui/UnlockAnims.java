package dev.phonemod.phone.ui;

import dev.phonemod.phone.Sounds;
import dev.phonemod.phone.data.Settings;
import net.minecraft.sounds.SoundEvents;

/**
 * Unlock animations, played over the screen when the phone unlocks (Settings > Unlock Animation).
 * "classic" is the normal slide up; "vault" is a steel vault door: the wheel spins, the bolts pull
 * back and the door swings open onto the home screen.
 */
public final class UnlockAnims {
    public static final String[] STYLES = {"classic", "vault"};
    public static final String[] NAMES = {"Classic", "Vault"};
    private static final long VAULT_MS = 1350;

    private static String playing;
    private static long startAt;
    private static int soundsDone;

    private UnlockAnims() {}

    public static String current() {
        String s = Settings.get().unlockAnim;
        return s == null || s.isEmpty() ? "classic" : s;
    }

    public static String name(String style) {
        for (int i = 0; i < STYLES.length; i++) if (STYLES[i].equals(style)) return NAMES[i];
        return "Classic";
    }

    /** this style plays instead of the slide-up */
    public static boolean replacesSlide(String style) { return !"classic".equals(style); }

    public static void start(String style) {
        if (!replacesSlide(style)) return;
        playing = style;
        startAt = System.currentTimeMillis();
        soundsDone = 0;
    }

    private static float frozen = -1;

    /** test hook: show the animation stopped at this moment (ms); negative lets it run */
    public static void testFreeze(String style, float ms) {
        playing = style;
        frozen = ms;
        startAt = System.currentTimeMillis();
        soundsDone = 99;
        if (ms < 0) playing = null;
    }

    public static boolean active() {
        if (playing == null) return false;
        if (frozen >= 0) return true;
        if (System.currentTimeMillis() - startAt > VAULT_MS) { playing = null; return false; }
        return true;
    }

    /** a tap skips it */
    public static void skip() { playing = null; }

    /** drawn over everything on the screen */
    public static void draw(G g) {
        if (!active()) return;
        float ms = frozen >= 0 ? frozen : System.currentTimeMillis() - startAt;
        if ("vault".equals(playing)) vault(g, ms);
    }

    // ------------------------------------------------------------ the vault door

    private static final int STEEL = 0xFF5B636C, STEEL_DARK = 0xFF2E3338, STEEL_LIGHT = 0xFF9AA3AD;

    private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }

    private static float easeInOut(float t) { return t < 0.5f ? 4 * t * t * t : 1 - (float) Math.pow(-2 * t + 2, 3) / 2; }

    private static float easeOut(float t) { return 1 - (1 - t) * (1 - t) * (1 - t); }

    private static void sounds(float ms) {
        // each sound once, at its moment
        float[] at = {0, 160, 560, 640, 820};
        while (soundsDone < at.length && ms >= at[soundsDone]) {
            switch (soundsDone) {
                case 0 -> Sounds.play(SoundEvents.IRON_TRAPDOOR_CLOSE, 0.7f, 0.6f);
                case 1 -> Sounds.play(SoundEvents.LEVER_CLICK, 0.6f, 0.5f);
                case 2 -> Sounds.play(SoundEvents.LEVER_CLICK, 0.8f, 0.5f);
                case 3 -> Sounds.play(SoundEvents.PISTON_CONTRACT, 0.8f, 0.45f);
                default -> Sounds.play(SoundEvents.IRON_DOOR_OPEN, 0.6f, 0.6f);
            }
            soundsDone++;
        }
    }

    private static void vault(G g, float ms) {
        sounds(ms);
        int W = G.W, H = G.H;
        // the timeline
        float slam = easeOut(clamp01(ms / 130f));            // the door lands
        float spin = easeInOut(clamp01((ms - 150) / 430f));    // the wheel turns
        float bolts = easeInOut(clamp01((ms - 600) / 200f));   // the bolts pull back
        float swing = clamp01((ms - 820) / 500f);              // the door opens
        float sw = swing * swing * (3 - 2 * swing);
        double theta = sw * Math.PI / 2 * 0.98;
        float shake = ms > 130 && ms < 260 ? (float) Math.sin(ms / 9.0) * (1 - (ms - 130) / 130f) * 1.2f : 0;
        shake += ms > 600 && ms < 720 ? (float) Math.sin(ms / 7.0) * (1 - (ms - 600) / 120f) * 0.8f : 0;

        // the screen behind darkens as the door swings away from it
        if (sw > 0) g.fill(0, 0, W, H, ((int) ((1 - sw) * 150) << 24));

        var pose = g.g.pose();
        pose.pushMatrix();
        pose.translate(shake, 0);
        // landing: from a touch bigger
        float s0 = 1.06f - 0.06f * slam;
        pose.translate(W / 2f, H / 2f);
        pose.scale(s0, s0);
        pose.translate(-W / 2f, -H / 2f);
        // opening: turns on its left hinge, the free edge coming toward you
        float cos = (float) Math.cos(theta), sin = (float) Math.sin(theta);
        pose.translate(0, H / 2f);
        pose.scale(Math.max(0.001f, cos), 1f + 0.18f * sin);
        pose.translate(0, -H / 2f);
        door(g, W, H, spin, bolts);
        // light falls off as it turns
        if (sin > 0) g.fill(0, 0, W, H, ((int) (sin * 170) << 24));
        pose.popMatrix();
        // the door's thickness: a dark edge where it swings
        if (sw > 0 && sw < 1) {
            int ex = Math.round(W * cos);
            g.fill(ex, Math.round(-H * 0.09f * sin), Math.max(1, Math.round(10 * sin)), Math.round(H * (1 + 0.18f * sin)), 0xFF1C1F23);
        }
    }

    private static void door(G g, int W, int H, float spin, float bolts) {
        // the plate: brushed steel, darker toward the edges
        g.fill(0, 0, W, H, STEEL);
        // fine brushed lines (the same pattern every time) and a soft sheen across the top
        long seed = 1234567L;
        for (int y = 0; y < H; y += 2) {
            seed = seed * 6364136223846793005L + 1442695040888963407L;
            int a = 4 + (int) ((seed >>> 59) & 7);
            g.fill(0, y, W, 1, (a << 24) | ((seed >>> 40 & 1) == 0 ? 0xFFFFFF : 0x000000));
        }
        for (int k = 0; k < 10; k++) g.fill(0, Math.round(H * k / 30f), W, Math.round(H / 30f) + 1, ((10 - k) * 2 << 24) | 0xFFFFFF);
        g.fill(0, 0, 8, H, 0x55000000);
        g.fill(W - 8, 0, 8, H, 0x55000000);
        // the frame the bolts lock into (right edge, top and bottom)
        int frame = 0xFF22262A;
        g.fill(W - 5, 0, 5, H, frame);
        g.fill(0, 0, W, 5, frame);
        g.fill(0, H - 5, W, 5, frame);
        // bolts: steel rods, sliding back into the door as it unlocks
        int slide = Math.round(12 * bolts);
        for (int i = 0; i < 5; i++) {
            int by = Math.round(H * (0.14f + i * 0.18f));
            bolt(g, W - 22 - slide, by - 4, 20, 8);
        }
        for (int i = 0; i < 2; i++) {
            int bx = Math.round(W * (0.3f + i * 0.4f));
            boltV(g, bx - 4, 2 + slide, 8, 16, false);
            boltV(g, bx - 4, H - 18 - slide, 8, 16, true);
        }
        // the raised inner panel, with a bevel
        int px = 16, py = 24, pw = W - 40, ph = H - 48;
        g.round(px - 1, py - 1, pw + 2, ph + 2, 10, 0xFF2A2E33);
        g.round(px, py, pw, ph, 9, 0xFF6A737D);
        g.round(px + 2, py + 2, pw - 4, ph - 4, 8, 0xFF545C65);
        g.fill(px + 8, py + 1, pw - 16, 1, 0x55FFFFFF);
        // rivets round the panel
        for (int i = 0; i <= 8; i++) {
            int ry = py + 8 + Math.round((ph - 16) * i / 8f);
            rivet(g, px + 7, ry);
            rivet(g, px + pw - 7, ry);
        }
        for (int i = 1; i < 4; i++) {
            int rx = px + Math.round(pw * i / 4f);
            rivet(g, rx, py + 7);
            rivet(g, rx, py + ph - 7);
        }
        // hinges on the left
        for (int i = 0; i < 3; i++) {
            int hy = Math.round(H * (0.2f + i * 0.3f));
            g.round(0, hy - 14, 10, 28, 3, 0xFF3A4046);
            g.fill(2, hy - 12, 2, 24, 0x44FFFFFF);
            g.circle(5, hy - 8, 2, 0xFF22262A);
            g.circle(5, hy + 8, 2, 0xFF22262A);
        }
        // the dial and wheel in the middle
        int cx = px + pw / 2, cy = H / 2 + 10;
        g.circle(cx, cy, 60, 0xFF2A2E33);
        g.circle(cx, cy, 58, 0xFF7C858F);
        g.circle(cx, cy, 54, 0xFF4A5159);
        g.circle(cx, cy, 52, 0xFF616A73);
        // ticks round the dial, turning with the wheel a little
        var pose = g.g.pose();
        for (int i = 0; i < 40; i++) {
            pose.pushMatrix();
            pose.translate(cx, cy);
            pose.rotate((float) Math.toRadians(i * 9 - spin * 90));
            g.fill(0, -50, 1, i % 5 == 0 ? 6 : 3, i % 5 == 0 ? 0xCCE6E9ED : 0x88E6E9ED);
            pose.popMatrix();
        }
        g.circle(cx, cy, 40, 0xFF3A4046);
        g.circle(cx, cy, 38, 0xFF555D66);
        // the wheel: three spokes with round grips, turning
        pose.pushMatrix();
        pose.translate(cx, cy);
        pose.rotate((float) Math.toRadians(-270 * spin));
        for (int i = 0; i < 3; i++) {
            pose.pushMatrix();
            pose.rotate((float) Math.toRadians(i * 120));
            g.round(-3, -48, 6, 48, 3, 0xFF2E3338);
            g.round(-2, -47, 4, 46, 2, STEEL_LIGHT);
            g.fill(-1, -46, 1, 44, 0x88FFFFFF);
            g.circle(0, -48, 7, 0xFF2E3338);
            g.circle(0, -48, 6, 0xFFB9C1C9);
            g.circle(-2, -50, 2, 0x99FFFFFF);
            pose.popMatrix();
        }
        pose.popMatrix();
        g.circle(cx, cy, 14, 0xFF2E3338);
        g.circle(cx, cy, 12, 0xFFA7B0B9);
        g.circle(cx, cy, 6, 0xFF3A4046);
        g.circle(cx - 3, cy - 4, 3, 0x88FFFFFF);
        // an engraved name plate above the dial
        g.round(cx - 34, cy - 92, 68, 14, 3, 0xFF3E454C);
        g.center("NOXPHONE", cx + 0.5f, cy - 87.5f, 0x55000000, 0.6f);
        g.center("NOXPHONE", cx, cy - 88, 0xFFC9D0D6, 0.6f);
        // a little lock light: red, then green once the bolts are back
        int lc = 0xFF000000 | Widgets.mix(0xFFFF3B30, 0xFF34C759, bolts);
        g.circle(cx, cy + 82, 4, 0xFF22262A);
        g.circle(cx, cy + 82, 3, lc);
        g.circle(cx, cy + 82, 6, (lc & 0xFFFFFF) | ((int) (40 + 40 * bolts) << 24));
    }

    private static void bolt(G g, int x, int y, int w, int h) {
        g.round(x, y, w, h, 3, 0xFF2E3338);
        g.round(x + 1, y + 1, w - 2, h - 2, 2, 0xFFB9C1C9);
        g.fill(x + 2, y + 2, w - 4, 1, 0xAAFFFFFF);
        g.fill(x + 2, y + h - 3, w - 4, 1, 0x55000000);
    }

    private static void boltV(G g, int x, int y, int w, int h, boolean bottom) {
        g.round(x, y, w, h, 3, 0xFF2E3338);
        g.round(x + 1, y + 1, w - 2, h - 2, 2, 0xFFB9C1C9);
        g.fill(x + 2, y + 2, 1, h - 4, 0xAAFFFFFF);
    }

    private static void rivet(G g, int x, int y) {
        g.circle(x, y, 3, 0xFF2E3338);
        g.circle(x, y, 2, 0xFF9AA3AD);
        g.fill(x - 1, y - 1, 1, 1, 0xCCFFFFFF);
    }
}
