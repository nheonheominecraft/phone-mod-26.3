package dev.phonemod.phone.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.TextureFormat;
import dev.phonemod.phone.Ids;
import dev.phonemod.phone.Phone;
import dev.phonemod.phone.mixin.GameRendererAccessor;
import dev.phonemod.phone.ui.G;
import dev.phonemod.phone.ui.PhoneRenderer;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;

/**
 * The phone's live screen. Every frame, before the world is drawn, the phone UI is drawn with the
 * game's own GUI renderer into the corner of the main framebuffer, copied into this texture, and the
 * framebuffer is cleared again so the world draws as normal. The 3D phone in your hand shows this texture.
 */
public final class PhoneScreenTexture extends AbstractTexture {
    public static final Identifier ID = Ids.of("dyn/phone_screen");
    private static PhoneScreenTexture instance;
    /** true when the copied image is upside down (OpenGL keeps rows bottom-up) */
    public static boolean flipV = true;
    private int w, h;

    private PhoneScreenTexture() {}

    public static PhoneScreenTexture get() {
        if (instance == null) {
            instance = new PhoneScreenTexture();
            Minecraft.getInstance().getTextureManager().register(ID, instance);
        }
        return instance;
    }

    public boolean ready() { return texture != null; }

    /** how much of the texture the picture fills (it's made big once and reused, not remade at every size) */
    public static volatile float uMax = 1f, vMax = 1f;
    /** the picture is a landscape one */
    public static volatile boolean sideways;
    private final java.util.ArrayDeque<Object[]> retired = new java.util.ArrayDeque<>();

    private void ensure(int width, int height) {
        // let go of old textures only a few frames later (some drivers still read them for a moment)
        while (!retired.isEmpty() && (int) retired.peek()[2] < frameNo - 3) {
            Object[] r = retired.poll();
            try { ((com.mojang.blaze3d.textures.GpuTextureView) r[0]).close(); ((GpuTexture) r[1]).close(); } catch (Throwable ignored) {}
        }
        if (texture == null || w < width || h < height) {
            int nw = Math.max(width, texture == null ? 0 : w), nh = Math.max(height, texture == null ? 0 : h);
            if (texture != null) retired.add(new Object[]{textureView, texture, frameNo});
            var device = RenderSystem.getDevice();
            texture = device.createTexture(() -> "Phone screen", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_TEXTURE_BINDING,
                TextureFormat.RGBA8, nw, nh, 1, 1);
            textureView = device.createTextureView(texture);
            sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            w = nw;
            h = nh;
        }
        uMax = width / (float) w;
        vMax = height / (float) h;
    }

    private static int frameNo;

    public static void update(GameRenderer gameRenderer, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        G.layout(Phone.get().landscapeUI());
        if (SelfieView.active()) SelfieView.update(gameRenderer, delta);
        else if (BackView.active()) BackView.update(gameRenderer, delta);
        // with a shader pack and the back camera on, the phone is drawn flat on the HUD instead
        if (!Phone.get().visible() || PhoneHand.overlay()) return;
        try {
            PhoneScreenTexture tex = get();
            boolean perf = dev.phonemod.phone.data.Settings.get().performance;
            // performance mode: a smaller screen image, redrawn every other frame
            frameNo++;
            if (perf && tex.ready() && (frame++ & 1) == 1) return;
            RenderTarget main = mc.getMainRenderTarget();
            int guiScale0 = mc.getWindow().getGuiScale();
            // a whole number of GUI units on both sides (the phone is 9:19), so nothing gets clipped
            int maxH = Math.min(perf ? 640 : 1140, main.height);
            int n = maxH / (guiScale0 * 19);
            if (n < 1) return;
            // the GUI's real pixels per unit (the window isn't always a multiple of the GUI scale).
            // Pick the size in real pixels, then copy exactly what got drawn, so the edge never
            // shows a strip of the old picture
            double ppx = main.width / (double) mc.getWindow().getGuiScaledWidth();
            double ppy = main.height / (double) mc.getWindow().getGuiScaledHeight();
            int th = n * 19 * guiScale0;
            float k = (float) (th / (G.PH * ppy));
            // landscape: the same scale, the picture wide instead of tall (laid along the phone by the mesh)
            int tw = (int) Math.floor(G.W * k * ppx);
            th = (int) Math.floor(G.H * k * ppy);
            if (th < 20 || tw > main.width || th > main.height) return;
            int pw = (int) Math.floor(G.PW * k * ppx), ph = (int) Math.floor(G.PH * k * ppy);
            // one square texture big enough for both ways round, made once (and again only if the window grows)
            int cap = Math.max(Math.max(tw, th), Math.max(pw, ph));
            cap = (cap + 255) / 256 * 256;
            tex.ensure(cap, cap);
            uMax = tw / (float) tex.w;
            vMax = th / (float) tex.h;
            sideways = G.W > G.H;

            CommandEncoder enc = RenderSystem.getDevice().createCommandEncoder();
            // start from black, so anything not drawn is black (not last frame's world)
            enc.clearColorAndDepthTextures(main.getColorTexture(), 0xFF000000, main.getDepthTexture(), 1.0);
            GameRendererAccessor acc = (GameRendererAccessor) gameRenderer;
            GuiRenderState state = acc.phone$guiRenderState();
            state.reset();
            GuiGraphics gg = new GuiGraphics(mc, state, -1, -1);
            float pt = delta.getGameTimeDeltaPartialTick(false);
            boolean dbg = dumpNext != null;
            if (dbg) gg.fill(0, 0, 40, 40, 0xFFFF0000);
            PhoneRenderer.renderScreen(gg, k, PhoneHand.mouseX, PhoneHand.mouseY, pt, false);
            if (dbg) gg.fill(50, 0, 90, 40, 0xFF00FF00);
            acc.phone$guiRenderer().render(acc.phone$fogRenderer().getBuffer(FogRenderer.FogMode.NONE));
            state.reset();
            if (dumpNext != null) {
                java.nio.file.Path out = dumpNext;
                dumpNext = null;
                System.out.println("[phone] dump uMax=" + uMax + " vMax=" + vMax + " cap=" + tex.w + "x" + tex.h + " tw=" + tw + " th=" + th + " k=" + k + " G=" + G.W + "x" + G.H + " sideways=" + sideways + " app=" + Phone.get().current().id());
                net.minecraft.client.Screenshot.takeScreenshot(main, img -> {
                    try { img.writeToFile(out); } catch (Exception e) { e.printStackTrace(); } finally { img.close(); }
                });
            }

            int srcY = flipV ? main.height - th : 0;
            if (debugSrcZero) srcY = 0;
            if (debugVariant == 1) enc.copyTextureToTexture(main.getColorTexture(), tex.texture, 0, 0, 0, 0, srcY, Math.min(tw, 216), th);
            else if (debugVariant == 2) enc.copyTextureToTexture(main.getColorTexture(), tex.texture, 0, 0, 0, 0, main.height - 456, tw, 216);
            else if (debugVariant == 3) enc.copyTextureToTexture(main.getColorTexture(), tex.texture, 0, 0, 0, 0, main.height - 456, tw, 456);
            else if (!debugSkipCopy) enc.copyTextureToTexture(main.getColorTexture(), tex.texture, 0, 0, 0, 0, srcY, tw, th);
            dev.phonemod.phone.net.Nearby.afterScreen(tex.texture, tw, th);
            if (dumpTex != null) {
                java.nio.file.Path out = dumpTex;
                dumpTex = null;
                var t = new com.mojang.blaze3d.pipeline.TextureTarget("phone dbg", tex.w, tex.h, false);
                enc.copyTextureToTexture(tex.texture, t.getColorTexture(), 0, 0, 0, 0, 0, tex.w, tex.h);
                net.minecraft.client.Screenshot.takeScreenshot(t, img -> {
                    try { img.writeToFile(out); } catch (Exception e) { e.printStackTrace(); } finally { img.close(); }
                });
            }
            enc.clearColorAndDepthTextures(main.getColorTexture(), 0, main.getDepthTexture(), 1.0);
        } catch (Throwable t) {
            if (!warned) { warned = true; System.err.println("[phone] screen texture failed: " + t); t.printStackTrace(); }
        }
    }

    private static boolean warned;
    /** test only: save the frame right after the phone was drawn into it */
    public static volatile java.nio.file.Path dumpNext;
    public static volatile boolean debugPortrait, debugSkipCopy, debugMesh, debugSrcZero;
    public static volatile java.nio.file.Path dumpTex;
    public static volatile int debugVariant;
    private static int frame;
}
