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

    private void ensure(int width, int height) {
        if (texture != null && w == width && h == height) return;
        if (texture != null) { textureView.close(); texture.close(); }
        var device = RenderSystem.getDevice();
        texture = device.createTexture(() -> "Phone screen", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_TEXTURE_BINDING,
            TextureFormat.RGBA8, width, height, 1, 1);
        textureView = device.createTextureView(texture);
        sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        w = width;
        h = height;
    }

    public static void update(GameRenderer gameRenderer, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (SelfieView.active()) SelfieView.update(gameRenderer, delta);
        else if (BackView.active()) BackView.update(gameRenderer, delta);
        // with a shader pack and the back camera on, the phone is drawn flat on the HUD instead
        if (!Phone.get().visible() || PhoneHand.overlay()) return;
        try {
            PhoneScreenTexture tex = get();
            boolean perf = dev.phonemod.phone.data.Settings.get().performance;
            // performance mode: a smaller screen image, redrawn every other frame
            if (perf && tex.ready() && (frame++ & 1) == 1) return;
            RenderTarget main = mc.getMainRenderTarget();
            int guiScale0 = mc.getWindow().getGuiScale();
            // a whole number of GUI units on both sides (the phone is 9:19), so nothing gets clipped
            int maxH = Math.min(perf ? 640 : 1140, main.height);
            int n = maxH / (guiScale0 * 19);
            if (n < 1) return;
            int th = n * 19 * guiScale0, tw = n * 9 * guiScale0;
            // the GUI's real pixels per unit (the window size isn't always a multiple of the GUI scale):
            // copy only what was actually drawn, so no strip of old picture shows at the edge
            double ppx = main.width / (double) mc.getWindow().getGuiScaledWidth();
            double ppy = main.height / (double) mc.getWindow().getGuiScaledHeight();
            tw = Math.min(tw, (int) Math.floor(n * 9 * ppx) - 1);
            th = Math.min(th, (int) Math.floor(n * 19 * ppy) - 1);
            if (th < 40 || tw > main.width || th > main.height) return;
            tex.ensure(tw, th);

            GameRendererAccessor acc = (GameRendererAccessor) gameRenderer;
            GuiRenderState state = acc.phone$guiRenderState();
            state.reset();
            GuiGraphics gg = new GuiGraphics(mc, state, -1, -1);
            int guiScale = mc.getWindow().getGuiScale();
            float k = th / (float) (G.H * guiScale);
            float pt = delta.getGameTimeDeltaPartialTick(false);
            PhoneRenderer.renderScreen(gg, k, PhoneHand.mouseX, PhoneHand.mouseY, pt);
            acc.phone$guiRenderer().render(acc.phone$fogRenderer().getBuffer(FogRenderer.FogMode.NONE));
            state.reset();

            CommandEncoder enc = RenderSystem.getDevice().createCommandEncoder();
            int srcY = flipV ? main.height - th : 0;
            enc.copyTextureToTexture(main.getColorTexture(), tex.texture, 0, 0, 0, 0, srcY, tw, th);
            dev.phonemod.phone.net.Nearby.afterScreen(tex.texture, tw, th);
            enc.clearColorAndDepthTextures(main.getColorTexture(), 0, main.getDepthTexture(), 1.0);
        } catch (Throwable t) {
            if (!warned) { warned = true; System.err.println("[phone] screen texture failed: " + t); t.printStackTrace(); }
        }
    }

    private static boolean warned;
    private static int frame;
}
