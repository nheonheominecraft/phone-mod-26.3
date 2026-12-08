package dev.phonemod.phone.render;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.CommandEncoder;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.phonemod.phone.mixin.CameraAccessor;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * The real front camera: the world drawn a second time from where your phone is (in your hand, out in
 * front of you), looking back at you. You, the world behind you and other players all show up.
 */
public final class SelfieCam {
    /** vertical field of view of the lens */
    public static float FOV = 70f;
    /** where the phone is, from your eyes: forward, to the side of the phone hand, down */
    public static float FORWARD = 0.85f, SIDE = 0.31f, DOWN = 0.24f;
    private static boolean pass;
    private static int debugLeft = 3;
    private static boolean dumpNext = true;
    private static long last;
    private static boolean warned, failed;

    private SelfieCam() {}

    public static boolean inPass() { return pass; }

    /** the real camera can't be used with a shader pack (it draws the world once per frame) */
    public static boolean usable() { return !failed && !Shaders.active(); }

    /** render the world from the phone into the selfie target. @return false if it couldn't */
    static boolean render(GameRenderer gr, DeltaTracker delta, RenderTarget target, int pw, int ph) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (player == null || pass) return false;
        long now = System.nanoTime();
        if (now - last < 30_000_000L) return true; // ~30 fps is plenty, keep the last picture
        last = now;

        Camera cam = gr.getMainCamera();
        CameraAccessor acc = (CameraAccessor) cam;
        Vec3 oldPos = cam.position();
        float oldY = cam.yRot(), oldX = cam.xRot();
        boolean oldDetached = acc.phone$detached();
        float pt = delta.getGameTimeDeltaPartialTick(false);
        try {
            Vec3 eye = player.getEyePosition(pt);
            float yaw = player.getViewYRot(pt);
            double r = Math.toRadians(yaw);
            Vec3 fwd = new Vec3(-Math.sin(r), 0, Math.cos(r));
            Vec3 left = new Vec3(Math.cos(r), 0, Math.sin(r));
            float side = SelfieView.phoneLeft() ? 1 : -1;
            float s = player.getScale();
            // a little hand shake
            double t = System.currentTimeMillis() / 1000.0;
            double shake = 0.006 * s;
            Vec3 pos = eye.add(fwd.scale(FORWARD * s)).add(left.scale(side * SIDE * s)).add(0, -DOWN * s, 0)
                .add(Math.sin(t * 1.7) * shake, Math.sin(t * 2.3) * shake, Math.cos(t * 1.3) * shake);
            Vec3 aim = eye.add(0, -0.08 * s, 0).subtract(pos);
            float camYaw = (float) Math.toDegrees(Math.atan2(-aim.x, aim.z));
            float camPitch = (float) -Math.toDegrees(Math.atan2(aim.y, Math.sqrt(aim.x * aim.x + aim.z * aim.z)));

            acc.phone$setPosition(pos);
            acc.phone$setRotation(camYaw, Mth.clamp(camPitch, -89f, 89f));
            acc.phone$setDetached(true);
            if (debugLeft > 0) {
                debugLeft--;
                System.out.println("[phone] selfie cam eye=" + eye + " yaw=" + yaw + " pos=" + pos + " camYaw=" + camYaw + " camPitch=" + camPitch
                    + " -> cam.pos=" + cam.position() + " cam.yRot=" + cam.yRot() + " cam.xRot=" + cam.xRot() + " detached=" + cam.isDetached()
                    + " target=" + pw + "x" + ph);
            }
            pass = true;
            gr.renderLevel(delta);
        } catch (Throwable e) {
            failed = true;
            if (!warned) { warned = true; System.err.println("[phone] front camera failed, using the simple one: " + e); e.printStackTrace(); }
            return false;
        } finally {
            pass = false;
            acc.phone$setPosition(oldPos);
            acc.phone$setRotation(oldY, oldX);
            acc.phone$setDetached(oldDetached);
        }

        RenderTarget main = mc.getMainRenderTarget();
        CommandEncoder enc = RenderSystem.getDevice().createCommandEncoder();
        if (dumpNext && System.getenv("PHONE_AUTOTEST") != null) {
            dumpNext = false;
            try {
                com.mojang.blaze3d.pipeline.TextureTarget dbg = new com.mojang.blaze3d.pipeline.TextureTarget("phone dbg", main.width, main.height, false);
                enc.copyTextureToTexture(main.getColorTexture(), dbg.getColorTexture(), 0, 0, 0, 0, 0, main.width, main.height);
                net.minecraft.client.Screenshot.takeScreenshot(dbg, img -> {
                    try { img.writeToFile(java.nio.file.Path.of("phone-autotest", "selfie_full.png")); } catch (Exception e) { e.printStackTrace(); }
                    img.close();
                });
            } catch (Throwable e) { e.printStackTrace(); }
        }
        int sx = Math.max(0, (main.width - pw) / 2), sy = Math.max(0, (main.height - ph) / 2);
        enc.copyTextureToTexture(main.getColorTexture(), target.getColorTexture(), 0, 0, 0, sx, sy, pw, ph);
        enc.clearColorAndDepthTextures(main.getColorTexture(), 0, main.getDepthTexture(), 1.0);
        return true;
    }
}
