package dev.phonemod.phone.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.texture.OverlayTexture;

/**
 * The details on the back of the phone: a raised camera bump with three lenses, a flash and a sensor,
 * a glass panel set into the frame, a small emblem, and the port and speaker holes on the bottom edge.
 * Drawn with flat colours on phone.png's white texel, in phone space (x right, y up).
 */
public final class PhoneBack {
    private static final float WU = 0.12f, WV = 0.5f;

    private PhoneBack() {}

    /**
     * @param zb    the back face's z
     * @param dir   which way the back faces: -1 = -z (the held phone), +1 = +z (the phone in other players' hands)
     * @param depth the phone's thickness
     */
    public static void draw(PoseStack.Pose pose, VertexConsumer vc, float w, float h, float zb, int dir, float depth,
                            int caseColor, float outerR, int light) {
        float d = dir; // "outward" along z
        int caseC = caseColor | 0xFF000000;
        // the glass panel, set a hair inside the frame
        float inset = w * 0.035f;
        int glass = lighten(PhoneMesh.shade(caseC, 0.96f), 0.06f);
        fan(pose, vc, PhoneMesh.outline(w - 2 * inset, h - 2 * inset, Math.max(0.001f, outerR - inset), 5), zb + d * 0.0003f, glass, light, d);
        // a soft sheen across the top: a slightly lighter band
        float[][] band = PhoneMesh.outline(w - 2 * inset, h * 0.18f, 0.001f, 1);
        for (float[] p : band) p[1] += h * 0.33f;
        fan(pose, vc, band, zb + d * 0.00035f, lighten(glass, 0.04f), light, d);

        // camera side: from behind, the bump sits at the top left; that's +x when the back faces -z
        float side = -dir;
        float bs = w * 0.44f, br = w * 0.12f, m = w * 0.07f;
        float cx = side * (w / 2 - m - bs / 2), cy = h / 2 - m - bs / 2;
        float bumpH = depth * 0.22f;
        int bump = PhoneMesh.shade(caseC, 0.84f), bumpSide = PhoneMesh.shade(caseC, 0.7f);
        float[][] bo = shift(PhoneMesh.outline(bs, bs, br, 5), cx, cy);
        float bz = zb + d * bumpH;
        walls(pose, vc, bo, zb, bz, bumpSide, light, dir);
        fan(pose, vc, bo, bz, bump, light, d);
        // a frosted inner square on the bump
        fan(pose, vc, shift(PhoneMesh.outline(bs * 0.92f, bs * 0.92f, br * 0.85f, 5), cx, cy), bz + d * 0.0002f,
            lighten(bump, 0.05f), light, d);

        float lr = bs * 0.205f, k = bs * 0.235f;
        float lensH = depth * 0.1f;
        // three lenses: two stacked on the outer side, one in the middle of the inner side
        lens(pose, vc, cx + side * k, cy + k, bz, lr, lensH, light, dir);
        lens(pose, vc, cx + side * k, cy - k, bz, lr, lensH, light, dir);
        lens(pose, vc, cx - side * k, cy, bz, lr, lensH, light, dir);
        // flash, the depth sensor and the mic
        disc(pose, vc, cx - side * k, cy + k * 1.05f, bz + d * 0.0004f, lr * 0.42f, 0xFFB8B4A8, light, d);
        disc(pose, vc, cx - side * k, cy + k * 1.05f, bz + d * 0.0006f, lr * 0.3f, 0xFFF4EFD8, light, d);
        disc(pose, vc, cx - side * k, cy - k * 1.05f, bz + d * 0.0004f, lr * 0.34f, 0xFF101014, light, d);
        disc(pose, vc, cx, cy + k * 1.25f, bz + d * 0.0004f, lr * 0.09f, 0xFF202024, light, d);

        // the emblem in the middle of the back: a ring with a dot (a little phone-mod mark)
        int em = lighten(glass, 0.12f), emIn = glass;
        float ey = h * 0.02f;
        disc(pose, vc, 0, ey, zb + d * 0.0005f, w * 0.085f, em, light, d);
        disc(pose, vc, 0, ey, zb + d * 0.0006f, w * 0.062f, emIn, light, d);
        disc(pose, vc, 0, ey, zb + d * 0.0007f, w * 0.026f, em, light, d);

        // the bottom edge: a charging port and speaker holes
        float yb = -h / 2 - 0.0004f, zc = zb - d * depth / 2; // middle of the thickness
        int hole = 0xFF0C0C0E;
        box(pose, vc, -w * 0.07f, yb, zc - depth * 0.14f, w * 0.07f, yb + 0.0008f, zc + depth * 0.14f, hole, light);
        for (int i = 0; i < 5; i++) {
            float hx = w * (0.14f + i * 0.04f);
            float r = depth * 0.08f;
            box(pose, vc, hx - r, yb, zc - r, hx + r, yb + 0.0008f, zc + r, hole, light);
            box(pose, vc, -hx - r, yb, zc - r, -hx + r, yb + 0.0008f, zc + r, hole, light);
        }
    }

    /** a camera lens: a metal ring standing off the bump, dark glass, a bluish iris and a glint */
    private static void lens(PoseStack.Pose pose, VertexConsumer vc, float x, float y, float z, float r, float hgt, int light, int dir) {
        float d = dir;
        float[][] ring = shift(PhoneMesh.outline(2 * r, 2 * r, r, 6), x, y);
        float top = z + d * hgt;
        walls(pose, vc, ring, z, top, 0xFF2A2A2E, light, dir);
        fan(pose, vc, ring, top, 0xFF4A4A50, light, d);
        disc(pose, vc, x, y, top + d * 0.0002f, r * 0.82f, 0xFF08080C, light, d);
        disc(pose, vc, x, y, top + d * 0.0003f, r * 0.55f, 0xFF141A2C, light, d);
        disc(pose, vc, x, y, top + d * 0.0004f, r * 0.28f, 0xFF050508, light, d);
        // the glint, toward the top
        disc(pose, vc, x - dir * r * 0.28f, y + r * 0.3f, top + d * 0.0005f, r * 0.13f, 0xFF7A88A8, light, d);
    }

    private static void disc(PoseStack.Pose pose, VertexConsumer vc, float x, float y, float z, float r, int c, int light, float d) {
        fan(pose, vc, shift(PhoneMesh.outline(2 * r, 2 * r, r, 5), x, y), z, c, light, d);
    }

    private static float[][] shift(float[][] pts, float x, float y) {
        for (float[] p : pts) { p[0] += x; p[1] += y; }
        return pts;
    }

    private static void fan(PoseStack.Pose pose, VertexConsumer vc, float[][] pts, float z, int c, int light, float nz) {
        float mx = 0, my = 0;
        for (float[] p : pts) { mx += p[0]; my += p[1]; }
        mx /= pts.length;
        my /= pts.length;
        for (int i = 0; i < pts.length; i++) {
            float[] a = pts[i], b = pts[(i + 1) % pts.length];
            if (nz < 0) { float[] t = a; a = b; b = t; }
            v(pose, vc, mx, my, z, c, light, 0, 0, nz);
            v(pose, vc, a[0], a[1], z, c, light, 0, 0, nz);
            v(pose, vc, b[0], b[1], z, c, light, 0, 0, nz);
            v(pose, vc, b[0], b[1], z, c, light, 0, 0, nz);
        }
    }

    /** the side walls of an extruded outline between z0 and z1 */
    private static void walls(PoseStack.Pose pose, VertexConsumer vc, float[][] pts, float z0, float z1, int c, int light, int dir) {
        for (int i = 0; i < pts.length; i++) {
            float[] a = pts[i], b = pts[(i + 1) % pts.length];
            float nx = b[1] - a[1], ny = -(b[0] - a[0]);
            float len = (float) Math.sqrt(nx * nx + ny * ny);
            if (len < 1e-7f) continue;
            nx /= len;
            ny /= len;
            v(pose, vc, a[0], a[1], z0, c, light, nx, ny, 0);
            v(pose, vc, a[0], a[1], z1, c, light, nx, ny, 0);
            v(pose, vc, b[0], b[1], z1, c, light, nx, ny, 0);
            v(pose, vc, b[0], b[1], z0, c, light, nx, ny, 0);
        }
    }

    private static void box(PoseStack.Pose pose, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1, int c, int light) {
        quad(pose, vc, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, c, light, 0, 0, 1);
        quad(pose, vc, x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, c, light, 0, 0, -1);
        quad(pose, vc, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, c, light, -1, 0, 0);
        quad(pose, vc, x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, c, light, 1, 0, 0);
        quad(pose, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, c, light, 0, 1, 0);
        quad(pose, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, c, light, 0, -1, 0);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer vc, float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz, int c, int light, float nx, float ny, float nz) {
        v(pose, vc, ax, ay, az, c, light, nx, ny, nz);
        v(pose, vc, bx, by, bz, c, light, nx, ny, nz);
        v(pose, vc, cx, cy, cz, c, light, nx, ny, nz);
        v(pose, vc, dx, dy, dz, c, light, nx, ny, nz);
    }

    private static void v(PoseStack.Pose pose, VertexConsumer vc, float x, float y, float z, int c, int light, float nx, float ny, float nz) {
        vc.addVertex(pose, x, y, z).setColor(c).setUv(WU, WV).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }

    static int lighten(int c, float f) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        r += (int) ((255 - r) * f);
        g += (int) ((255 - g) * f);
        b += (int) ((255 - b) * f);
        return 0xFF000000 | r << 16 | g << 8 | b;
    }
}
