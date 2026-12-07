package dev.phonemod.railrunners;

import java.util.Arrays;

/**
 * A tiny z-buffered software 3D renderer. Camera looks down +z; x right, y up.
 * Everything is drawn into an int[] ARGB frame that the app uploads as a texture.
 */
public final class Raster {
    public final int w, h;
    public final int[] color;
    public final float[] depth; // stores 1/z, bigger = nearer
    public float focal;
    public float cx, cy;

    // camera
    public float camX, camY, camZ, pitch; // pitch > 0 looks down
    private float cosP, sinP;

    // fog
    public int fogColor = 0xFFB4DCFF;
    public float fogStart = 25, fogEnd = 70;

    public Raster(int w, int h) {
        this.w = w;
        this.h = h;
        color = new int[w * h];
        depth = new float[w * h];
        focal = h * 0.95f;
        cx = w / 2f;
        cy = h * 0.42f;
    }

    public void begin() {
        Arrays.fill(depth, 0f);
        cosP = (float) Math.cos(pitch);
        sinP = (float) Math.sin(pitch);
    }

    // ---------- transforms ----------

    /** world -> camera space into out[0..2] */
    public void toCam(float x, float y, float z, float[] out) {
        float dx = x - camX, dy = y - camY, dz = z - camZ;
        out[0] = dx;
        out[1] = dy * cosP + dz * sinP;
        out[2] = -dy * sinP + dz * cosP;
    }

    public float fog(float z) {
        if (z <= fogStart) return 0f;
        if (z >= fogEnd) return 1f;
        return (z - fogStart) / (fogEnd - fogStart);
    }

    public static int mix(int a, int b, float t) {
        if (t <= 0) return a;
        if (t >= 1) return b;
        int ar = a >> 16 & 255, ag = a >> 8 & 255, ab = a & 255;
        int br = b >> 16 & 255, bg = b >> 8 & 255, bb = b & 255;
        return 0xFF000000 | (int) (ar + (br - ar) * t) << 16 | (int) (ag + (bg - ag) * t) << 8 | (int) (ab + (bb - ab) * t);
    }

    public static int shade(int c, float f) {
        int r = Math.min(255, (int) ((c >> 16 & 255) * f));
        int g = Math.min(255, (int) ((c >> 8 & 255) * f));
        int b = Math.min(255, (int) ((c & 255) * f));
        return 0xFF000000 | r << 16 | g << 8 | b;
    }

    // ---------- the ground, drawn per pixel like an old racing game ----------

    public interface Floor {
        /** colour of the ground at world (x, z) */
        int at(float x, float z);
    }

    /** sky gradient above the horizon and a textured ground plane at y = groundY below it */
    public void skyAndFloor(int skyTop, int skyBottom, float groundY, Floor floor) {
        float camHeight = camY - groundY;
        for (int py = 0; py < h; py++) {
            // ray direction in camera space for this row (x=0 column), then rotate back to world
            float ry = -(py + 0.5f - cy) / focal;
            // world direction: y = ry*cos + 1*(-sin)... invert the pitch rotation
            float wy = ry * cosP - sinP;
            float wz = ry * sinP + cosP;
            int row = py * w;
            if (wy >= -0.0005f) {
                float t = Math.min(1f, Math.max(0f, (float) py / (cy + 10)));
                int sky = mix(skyTop, skyBottom, t);
                for (int px = 0; px < w; px++) color[row + px] = sky;
                continue;
            }
            float dist = camHeight / -wy;  // ray parameter; equals camera-space depth
            float wzHit = camZ + wz * dist;
            float fogT = fog(dist);
            float invZ = 1f / Math.max(0.01f, dist);
            for (int px = 0; px < w; px++) {
                float rx = (px + 0.5f - cx) / focal;
                float wxHit = camX + rx * dist;
                int c = floor.at(wxHit, wzHit);
                color[row + px] = fogT > 0 ? mix(c, fogColor, fogT) : c;
                depth[row + px] = invZ;
            }
        }
    }

    // ---------- polygons ----------

    private final float[][] poly = new float[12][5];
    private final float[][] clipped = new float[12][5];
    private final float[] tmp = new float[3];

    /**
     * Draws a convex quad given world-space corners (a,b,c,d) with texture coords.
     * tex may be null for a flat colour. Back faces are culled when cull is true.
     */
    public void quad(float[] a, float[] b, float[] c, float[] d, float[] uvA, float[] uvB, float[] uvC, float[] uvD,
                     int[] tex, int texW, int u0, int v0, int flat, float light, boolean cull) {
        float[][] in = {a, b, c, d};
        float[][] uv = {uvA, uvB, uvC, uvD};
        for (int i = 0; i < 4; i++) {
            toCam(in[i][0], in[i][1], in[i][2], tmp);
            poly[i][0] = tmp[0]; poly[i][1] = tmp[1]; poly[i][2] = tmp[2];
            poly[i][3] = uv[i] == null ? 0 : uv[i][0];
            poly[i][4] = uv[i] == null ? 0 : uv[i][1];
        }
        // near clip
        final float near = 0.15f;
        int n = 0;
        for (int i = 0; i < 4; i++) {
            float[] p = poly[i], q = poly[(i + 1) % 4];
            boolean pin = p[2] >= near, qin = q[2] >= near;
            if (pin) System.arraycopy(p, 0, clipped[n++], 0, 5);
            if (pin != qin) {
                float t = (near - p[2]) / (q[2] - p[2]);
                float[] o = clipped[n++];
                for (int k = 0; k < 5; k++) o[k] = p[k] + (q[k] - p[k]) * t;
            }
        }
        if (n < 3) return;
        // project
        float[] sx = new float[n], sy = new float[n], iz = new float[n], uz = new float[n], vz = new float[n];
        for (int i = 0; i < n; i++) {
            float z = clipped[i][2];
            iz[i] = 1f / z;
            sx[i] = cx + clipped[i][0] * focal * iz[i];
            sy[i] = cy - clipped[i][1] * focal * iz[i];
            uz[i] = clipped[i][3] * iz[i];
            vz[i] = clipped[i][4] * iz[i];
        }
        if (cull) {
            float area = 0;
            for (int i = 0; i < n; i++) {
                int j = (i + 1) % n;
                area += sx[i] * sy[j] - sx[j] * sy[i];
            }
            if (area >= 0) return;
        }
        float fogT = fog(clipped[0][2]);
        for (int i = 1; i + 1 < n; i++) {
            tri(sx[0], sy[0], iz[0], uz[0], vz[0], sx[i], sy[i], iz[i], uz[i], vz[i], sx[i + 1], sy[i + 1], iz[i + 1], uz[i + 1], vz[i + 1],
                tex, texW, u0, v0, flat, light, fogT);
        }
    }

    private void tri(float x0, float y0, float z0, float u0, float v0,
                     float x1, float y1, float z1, float u1, float v1,
                     float x2, float y2, float z2, float u2, float v2,
                     int[] tex, int texW, int tu, int tv, int flat, float light, float fogT) {
        int minX = Math.max(0, (int) Math.floor(Math.min(x0, Math.min(x1, x2))));
        int maxX = Math.min(w - 1, (int) Math.ceil(Math.max(x0, Math.max(x1, x2))));
        int minY = Math.max(0, (int) Math.floor(Math.min(y0, Math.min(y1, y2))));
        int maxY = Math.min(h - 1, (int) Math.ceil(Math.max(y0, Math.max(y1, y2))));
        if (minX > maxX || minY > maxY) return;
        float area = (x1 - x0) * (y2 - y0) - (x2 - x0) * (y1 - y0);
        if (Math.abs(area) < 1e-6f) return;
        float inv = 1f / area;
        int flatLit = tex == null ? mix(shade(flat, light), fogColor, fogT) : 0;
        for (int py = minY; py <= maxY; py++) {
            float fy = py + 0.5f;
            for (int px = minX; px <= maxX; px++) {
                float fx = px + 0.5f;
                float w0 = ((x1 - fx) * (y2 - fy) - (x2 - fx) * (y1 - fy)) * inv;
                float w1 = ((x2 - fx) * (y0 - fy) - (x0 - fx) * (y2 - fy)) * inv;
                float w2 = 1f - w0 - w1;
                if (w0 < 0 || w1 < 0 || w2 < 0) continue;
                float z = w0 * z0 + w1 * z1 + w2 * z2;
                int idx = py * w + px;
                if (z <= depth[idx]) continue;
                int c;
                if (tex == null) {
                    c = flatLit;
                } else {
                    float u = (w0 * u0 + w1 * u1 + w2 * u2) / z;
                    float v = (w0 * v0 + w1 * v1 + w2 * v2) / z;
                    int ui = tu + (int) Math.floor(u);
                    int vi = tv + (int) Math.floor(v);
                    if (ui < 0 || vi < 0 || ui >= texW || vi * texW + ui >= tex.length) continue;
                    c = tex[vi * texW + ui];
                    if ((c >>> 24) < 128) continue; // transparent pixel (hat layer etc.)
                    c = shade(c, light);
                    if (fogT > 0) c = mix(c, fogColor, fogT);
                }
                depth[idx] = z;
                color[idx] = c | 0xFF000000;
            }
        }
    }

    // ---------- boxes ----------

    /**
     * An axis-aligned box (optionally rotated around a pivot on the x axis, for limbs).
     * colours: per face {top, bottom, left(-x), right(+x), front(-z, facing camera), back(+z)}.
     */
    public void box(float x0, float y0, float z0, float x1, float y1, float z1, int[] colors) {
        box(x0, y0, z0, x1, y1, z1, colors, null, 0, null);
    }

    /**
     * @param skinUv if non-null, textures the box Minecraft-style: {u, v, width, height, depth} in skin pixels
     * @param rot    if non-null: {pivotY, pivotZ, angleRadians} rotation around the x axis
     */
    public void box(float x0, float y0, float z0, float x1, float y1, float z1, int[] colors,
                    int[] tex, int texW, int[] skinUv) {
        box(x0, y0, z0, x1, y1, z1, colors, tex, texW, skinUv, null);
    }

    public void box(float x0, float y0, float z0, float x1, float y1, float z1, int[] colors,
                    int[] tex, int texW, int[] skinUv, float[] rot) {
        float[][] v = new float[8][];
        for (int i = 0; i < 8; i++) {
            float x = (i & 1) == 0 ? x0 : x1;
            float y = (i & 2) == 0 ? y0 : y1;
            float z = (i & 4) == 0 ? z0 : z1;
            if (rot != null) {
                float py = rot[0], pz = rot[1], a = rot[2];
                float dy = y - py, dz = z - pz;
                float c = (float) Math.cos(a), s = (float) Math.sin(a);
                y = py + dy * c - dz * s;
                z = pz + dy * s + dz * c;
            }
            v[i] = new float[]{x, y, z};
        }
        // corner index: bit0 = x1, bit1 = y1, bit2 = z1
        if (skinUv == null) {
            quad(v[2], v[3], v[7], v[6], null, null, null, null, null, 0, 0, 0, colors[0], 1.0f, true);   // top
            quad(v[4], v[5], v[1], v[0], null, null, null, null, null, 0, 0, 0, colors[1], 0.5f, true);   // bottom
            quad(v[4], v[0], v[2], v[6], null, null, null, null, null, 0, 0, 0, colors[2], 0.75f, true);  // left -x
            quad(v[1], v[5], v[7], v[3], null, null, null, null, null, 0, 0, 0, colors[3], 0.75f, true);  // right +x
            quad(v[0], v[1], v[3], v[2], null, null, null, null, null, 0, 0, 0, colors[4], 0.9f, true);   // front -z
            quad(v[5], v[4], v[6], v[7], null, null, null, null, null, 0, 0, 0, colors[5], 0.85f, true);  // back +z
            return;
        }
        int u = skinUv[0], vv = skinUv[1], bw = skinUv[2], bh = skinUv[3], bd = skinUv[4];
        // The runner faces +z (away from the camera), so the -z face shows the skin's BACK strip
        // and the +z face the FRONT strip. The player's left side is at -x.
        // -z face (their back), seen from behind: their left (x0) on our left
        quad(v[0], v[1], v[3], v[2], uv(0, bh), uv(bw, bh), uv(bw, 0), uv(0, 0),
            tex, texW, u + bd * 2 + bw, vv + bd, 0, 0.95f, true);
        // +z face (their face), seen from the front: their right (x1) on our left
        quad(v[5], v[4], v[6], v[7], uv(0, bh), uv(bw, bh), uv(bw, 0), uv(0, 0),
            tex, texW, u + bd, vv + bd, 0, 0.85f, true);
        // top: front edge (z1) at the top of the strip
        quad(v[2], v[3], v[7], v[6], uv(bw, bd), uv(0, bd), uv(0, 0), uv(bw, 0),
            tex, texW, u + bd, vv, 0, 1.0f, true);
        // bottom
        quad(v[4], v[5], v[1], v[0], uv(bw, 0), uv(0, 0), uv(0, bd), uv(bw, bd),
            tex, texW, u + bd + bw, vv, 0, 0.5f, true);
        // +x (their right side): right strip, front (z1) at its right edge
        quad(v[1], v[5], v[7], v[3], uv(bd, bh), uv(0, bh), uv(0, 0), uv(bd, 0),
            tex, texW, u, vv + bd, 0, 0.7f, true);
        // -x (their left side): left strip, front (z1) at its left edge
        quad(v[4], v[0], v[2], v[6], uv(bd, bh), uv(0, bh), uv(0, 0), uv(bd, 0),
            tex, texW, u + bd + bw, vv + bd, 0, 0.7f, true);
    }

    private static float[] uv(float u, float v) { return new float[]{u, v}; }

    /** a textured rectangle facing the camera (-z), e.g. a train's front */
    public void texFace(float x0, float y0, float x1, float y1, float z, int[] tex, int tw, int th, float light) {
        quad(new float[]{x0, y0, z}, new float[]{x1, y0, z}, new float[]{x1, y1, z}, new float[]{x0, y1, z},
            new float[]{0, th - 0.001f}, new float[]{tw - 0.001f, th - 0.001f}, new float[]{tw - 0.001f, 0}, new float[]{0, 0},
            tex, tw, 0, 0, 0, light, true);
    }

    /** a camera-facing square sprite (for diamonds), texture size s x s */
    public void sprite(float x, float y, float z, float size, int[] tex, int texSize, float squash) {
        toCam(x, y, z, tmp);
        if (tmp[2] < 0.3f) return;
        float iz = 1f / tmp[2];
        float sx = cx + tmp[0] * focal * iz, sy = cy - tmp[1] * focal * iz;
        float half = size * focal * iz / 2f;
        float halfX = half * Math.abs(squash);
        int x0 = (int) (sx - halfX), x1 = (int) (sx + halfX), y0 = (int) (sy - half), y1 = (int) (sy + half);
        float fogT = fog(tmp[2]);
        for (int py = Math.max(0, y0); py < Math.min(h, y1); py++) {
            int tv = (int) ((py - y0) / (float) (y1 - y0) * texSize);
            for (int px = Math.max(0, x0); px < Math.min(w, x1); px++) {
                int tu = (int) ((px - x0) / (float) Math.max(1, x1 - x0) * texSize);
                if (squash < 0) tu = texSize - 1 - tu;
                int c = tex[Math.min(texSize - 1, tv) * texSize + Math.min(texSize - 1, tu)];
                if ((c >>> 24) < 128) continue;
                int idx = py * w + px;
                if (iz <= depth[idx]) continue;
                depth[idx] = iz;
                color[idx] = fogT > 0 ? mix(c, fogColor, fogT) : c;
            }
        }
    }
}
