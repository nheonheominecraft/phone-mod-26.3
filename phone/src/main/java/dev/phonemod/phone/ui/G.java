package dev.phonemod.phone.ui;

import dev.phonemod.phone.media.Skins;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

import java.util.UUID;

/**
 * Drawing helper in "phone units". The phone screen is {@link #W} x {@link #H} units;
 * the caller sets up the pose so that unit (0,0) is the top-left of the screen.
 */
public final class G {
    public static final int W = 180;
    public static final int H = 380;

    public final GuiGraphics g;
    public final Font font;
    /** how many GUI pixels one phone unit is; used to pick sensible text sizes */
    public final float scale;

    public G(GuiGraphics g, float scale) {
        this.g = g;
        this.font = Minecraft.getInstance().font;
        this.scale = scale;
    }

    // ---------- shapes ----------

    public void fill(int x, int y, int w, int h, int argb) {
        if (w <= 0 || h <= 0) return;
        g.fill(x, y, x + w, y + h, argb);
    }

    public void round(int x, int y, int w, int h, int r, int argb) {
        if (w <= 0 || h <= 0) return;
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) { fill(x, y, w, h, argb); return; }
        for (int i = 0; i < r; i++) {
            double dy = r - i - 0.5;
            int inset = (int) Math.round(r - Math.sqrt(Math.max(0, r * r - dy * dy)));
            g.fill(x + inset, y + i, x + w - inset, y + i + 1, argb);
            g.fill(x + inset, y + h - i - 1, x + w - inset, y + h - i, argb);
        }
        g.fill(x, y + r, x + w, y + h - r, argb);
    }

    public void circle(int cx, int cy, int r, int argb) {
        round(cx - r, cy - r, r * 2, r * 2, r, argb);
    }

    public void hline(int x, int y, int w, int argb) { fill(x, y, w, 1, argb); }

    // ---------- text ----------

    public int textWidth(String s) { return font.width(s); }

    public void text(String s, int x, int y, int argb) {
        g.drawString(font, s, x, y, argb, false);
    }

    public void text(String s, float x, float y, int argb, float size) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(size, size);
        g.drawString(font, s, 0, 0, argb, false);
        pose.popMatrix();
    }

    public void center(String s, float cx, float y, int argb, float size) {
        text(s, cx - font.width(s) * size / 2f, y, argb, size);
    }

    public void right(String s, float rx, float y, int argb, float size) {
        text(s, rx - font.width(s) * size, y, argb, size);
    }

    /** cuts a string to fit maxWidth units at the given size, adding "..." */
    public String ellipsize(String s, int maxWidth, float size) {
        if (font.width(s) * size <= maxWidth) return s;
        String dots = "...";
        int dw = font.width(dots);
        StringBuilder b = new StringBuilder();
        for (char c : s.toCharArray()) {
            if ((font.width(b.toString() + c) + dw) * size > maxWidth) break;
            b.append(c);
        }
        return b + dots;
    }

    /** word-wraps text into lines no wider than maxWidth units at the given size */
    public java.util.List<String> wrap(String s, int maxWidth, float size) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        for (String para : s.split("\n", -1)) {
            StringBuilder line = new StringBuilder();
            for (String word : para.split(" ", -1)) {
                String cand = line.isEmpty() ? word : line + " " + word;
                if (font.width(cand) * size <= maxWidth) { line.setLength(0); line.append(cand); continue; }
                if (!line.isEmpty()) { lines.add(line.toString()); line.setLength(0); }
                // a single word longer than the line: hard break
                String w = word;
                while (font.width(w) * size > maxWidth && w.length() > 1) {
                    int n = w.length();
                    while (n > 1 && font.width(w.substring(0, n)) * size > maxWidth) n--;
                    lines.add(w.substring(0, n));
                    w = w.substring(n);
                }
                line.append(w);
            }
            lines.add(line.toString());
        }
        return lines;
    }

    // ---------- images ----------

    /** draws the whole texture (texW x texH pixels) stretched into the rect */
    public void image(Identifier tex, float x, float y, float w, float h, int texW, int texH) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(w / texW, h / texH);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 0, 0f, 0f, texW, texH, texW, texH);
        pose.popMatrix();
    }

    /** draws a region (u,v,rw,rh) of the texture stretched into the rect */
    public void region(Identifier tex, float x, float y, float w, float h, int u, int v, int rw, int rh, int texW, int texH) {
        var pose = g.pose();
        pose.pushMatrix();
        pose.translate(x, y);
        pose.scale(w / rw, h / rh);
        g.blit(RenderPipelines.GUI_TEXTURED, tex, 0, 0, (float) u, (float) v, rw, rh, texW, texH);
        pose.popMatrix();
    }

    /** image cropped to fill the rect (like CSS object-fit: cover) */
    public void cover(Identifier tex, int x, int y, int w, int h, int texW, int texH) {
        float sx = (float) w / texW, sy = (float) h / texH;
        float s = Math.max(sx, sy);
        int rw = Math.round(w / s), rh = Math.round(h / s);
        int u = (texW - rw) / 2, v = (texH - rh) / 2;
        region(tex, x, y, w, h, u, v, rw, rh, texW, texH);
    }

    /** a player's face (with hat layer), size x size units */
    public void face(UUID uuid, String name, int x, int y, int size) {
        Identifier skin = Skins.texture(uuid);
        if (skin == null) {
            int hue = name == null ? 0 : Math.abs(name.hashCode());
            int c = 0xFF000000 | java.awt.Color.HSBtoRGB((hue % 360) / 360f, 0.45f, 0.75f);
            round(x, y, size, size, size / 5, c);
            String ini = name == null || name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase();
            float ts = size / 12f;
            center(ini, x + size / 2f, y + size / 2f - 4 * ts, 0xFFFFFFFF, ts);
            return;
        }
        region(skin, x, y, size, size, 8, 8, 8, 8, 64, 64);
        region(skin, x, y, size, size, 40, 8, 8, 8, 64, 64);
    }

    // ---------- clipping ----------

    public void clip(int x, int y, int w, int h) { g.enableScissor(x, y, x + w, y + h); }

    public void unclip() { g.disableScissor(); }

    public static boolean in(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && my >= y && mx < x + w && my < y + h;
    }
}
