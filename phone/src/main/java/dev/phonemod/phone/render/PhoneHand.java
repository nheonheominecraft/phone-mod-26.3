package dev.phonemod.phone.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.phonemod.phone.Phone;
import dev.phonemod.phone.data.Settings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.PlayerModelPart;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * The phone in first person: held low in your off hand (your arm holding it), and raised to the
 * middle of the screen while you use it. Positions are in view space (blocks; x right, y up, -z ahead).
 */
public final class PhoneHand {
    /** phone-unit mouse position for hover effects, or -1 */
    public static int mouseX = -1, mouseY = -1;
    /** where the screen's corners are on the GUI (TL, TR, BR, BL as {x, y}), or null when not visible */
    public static volatile float[][] corners;

    // tuning: where the phone sits while just held, and how it's angled
    public static float HELD_X = -0.47f, HELD_Y = -0.23f, HELD_Z = -0.66f;
    public static float HELD_YAW = 16f, HELD_PITCH = -7f, HELD_ROLL = -5f;
    public static float WIDTH = 0.28f, DEPTH = 0.032f;
    /** nudge for the arm so the hand meets the phone */
    public static float ARM_X = -0.20f, ARM_Y = 0.10f, ARM_Z = -0.04f;

    private static final float HAND_FOV = 70f;

    private PhoneHand() {}

    /** @return true if we drew the phone (and the vanilla item for this hand should be skipped) */
    public static boolean render(AbstractClientPlayer player, InteractionHand hand, float pt, PoseStack ps,
                                 SubmitNodeCollector collector, int light) {
        Phone phone = Phone.get();
        Settings set = Settings.get();
        HumanoidArm arm = set.rightHand ? HumanoidArm.RIGHT : HumanoidArm.LEFT;
        InteractionHand phoneHand = player.getMainArm() == arm ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        if (hand != phoneHand) return false;
        float out = phone.outPrev + (phone.out - phone.outPrev) * pt;
        if (out <= 0.002f) { corners = null; return false; }
        if (overlay()) return true; // drawn flat on the HUD (see PhoneMod#renderHud)
        float focus = phone.focusPrev + (phone.focus - phone.focusPrev) * pt;
        float e = focus * focus * (3 - 2 * focus);
        float o = 1 - (1 - out) * (1 - out);
        float f = arm == HumanoidArm.RIGHT ? 1 : -1;

        float w = WIDTH * set.heldSize;
        float h = PhoneMesh.height(w);
        float tan = (float) Math.tan(Math.toRadians(HAND_FOV / 2));
        float focusZ = -h / (0.9f * 2 * tan);

        float heldX = f > 0 ? -HELD_X : HELD_X;
        float x = lerp(heldX, 0, e);
        float y = lerp(HELD_Y, -0.005f, e) - (1 - o) * 0.6f;
        float z = lerp(HELD_Z, focusZ, e);
        float yaw = lerp(-f * HELD_YAW, 0, e);
        float pitch = lerp(HELD_PITCH, 0, e) - (1 - o) * 30f;
        float roll = lerp(f * HELD_ROLL, 0, e);

        ps.pushPose();
        ps.translate(x, y, z);
        ps.mulPose(Axis.YP.rotationDegrees(yaw));
        ps.mulPose(Axis.XP.rotationDegrees(pitch));
        ps.mulPose(Axis.ZP.rotationDegrees(roll));

        // the arm, placed relative to the phone so it moves with it
        ps.pushPose();
        ps.mulPose(Axis.ZP.rotationDegrees(-f * HELD_ROLL));
        ps.mulPose(Axis.XP.rotationDegrees(-HELD_PITCH));
        ps.mulPose(Axis.YP.rotationDegrees(f * HELD_YAW));
        ps.translate(-heldX - f * ARM_X, -HELD_Y + ARM_Y, -HELD_Z + ARM_Z);
        drawArm(player, ps, collector, light, arm);
        ps.popPose();

        boolean ready = PhoneScreenTexture.get().ready();
        float v0 = PhoneScreenTexture.flipV ? 1 : 0, v1 = PhoneScreenTexture.flipV ? 0 : 1;
        PhoneMesh.draw(ps, collector, light, w, DEPTH, set.caseColor,
            ready ? PhoneScreenTexture.ID : dev.phonemod.phone.Ids.of("textures/entity/phone.png"),
            ready ? 0 : 0.5f, ready ? v0 : 0, ready ? 1 : 0.75f, ready ? v1 : 1, true);

        corners = project(ps.last().pose(), PhoneMesh.screenCorners(w, DEPTH));
        ps.popPose();
        return true;
    }

    /**
     * With a shader pack the hand is drawn into the finished picture, so the back camera would film
     * the phone itself (a tunnel of phones). While it's on, the phone is drawn flat over the HUD instead.
     */
    public static boolean overlay() {
        return Shaders.active() && dev.phonemod.phone.media.ViewCapture.worldFeed() && Phone.get().visible();
    }

    /** the flat phone for {@link #overlay()}: low in the corner while held, in the middle while in use */
    public static void renderFlat(net.minecraft.client.gui.GuiGraphics gg, float pt) {
        Phone phone = Phone.get();
        Settings set = Settings.get();
        Minecraft mc = Minecraft.getInstance();
        float out = phone.outPrev + (phone.out - phone.outPrev) * pt;
        float focus = phone.focusPrev + (phone.focus - phone.focusPrev) * pt;
        float e = focus * focus * (3 - 2 * focus);
        float o = 1 - (1 - out) * (1 - out);
        int sw = gg.guiWidth(), sh = gg.guiHeight();
        float ph = sh * (0.55f + 0.37f * e) * Math.min(1.4f, set.heldSize);
        float k = ph / dev.phonemod.phone.ui.PhoneRenderer.OUT_H;
        float pw = dev.phonemod.phone.ui.PhoneRenderer.OUT_W * k;
        float side = set.rightHand ? sw - pw * 0.75f - sw * 0.04f : sw * 0.04f + pw * 0.25f;
        float cx = lerp(side, sw / 2f, e);
        float top = lerp(sh - ph * 0.62f, (sh - ph) / 2f, e) + (1 - o) * sh * 0.7f;
        float x0 = cx - pw / 2, y0 = top;

        dev.phonemod.phone.ui.G g = new dev.phonemod.phone.ui.G(gg, 1f);
        int ri = Math.round(34 * k);
        g.round(Math.round(x0), Math.round(y0), Math.round(pw), Math.round(ph), ri, set.caseColor | 0xFF000000);
        float c = dev.phonemod.phone.ui.PhoneRenderer.CASE * k;
        g.round(Math.round(x0 + c), Math.round(y0 + c), Math.round(pw - 2 * c), Math.round(ph - 2 * c),
            Math.round((34 - dev.phonemod.phone.ui.PhoneRenderer.CASE) * k), 0xFF0B0B0C);
        float in = (dev.phonemod.phone.ui.PhoneRenderer.CASE + dev.phonemod.phone.ui.PhoneRenderer.BEZEL) * k;
        float sx = x0 + in, sy = y0 + in;
        float sW = dev.phonemod.phone.ui.G.W * k, sH = dev.phonemod.phone.ui.G.H * k;
        corners = new float[][]{{sx, sy}, {sx + sW, sy}, {sx + sW, sy + sH}, {sx, sy + sH}};
        var pose = gg.pose();
        pose.pushMatrix();
        pose.translate(sx, sy);
        dev.phonemod.phone.ui.PhoneRenderer.renderScreen(gg, k, mouseX, mouseY, pt);
        pose.popMatrix();
        g.roundCorners(sx, sy, sW, sH, 24 * k, 0xFF0B0B0C);
    }

    /** vanilla's first-person arm (ItemInHandRenderer#renderPlayerArm with no swing) */
    private static void drawArm(AbstractClientPlayer player, PoseStack ps, SubmitNodeCollector collector, int light, HumanoidArm arm) {
        if (player.isInvisible()) return;
        float f = arm == HumanoidArm.RIGHT ? 1 : -1;
        ps.translate(f * 0.64000005f, -0.6f, -0.71999997f);
        ps.mulPose(Axis.YP.rotationDegrees(f * 45f));
        ps.translate(f * -1f, 3.6f, 3.5f);
        ps.mulPose(Axis.ZP.rotationDegrees(f * 120f));
        ps.mulPose(Axis.XP.rotationDegrees(200f));
        ps.mulPose(Axis.YP.rotationDegrees(f * -135f));
        ps.translate(f * 5.6f, 0f, 0f);
        Minecraft mc = Minecraft.getInstance();
        AvatarRenderer<?> renderer = mc.getEntityRenderDispatcher().getPlayerRenderer(player);
        var skin = player.getSkin().body().texturePath();
        if (arm == HumanoidArm.RIGHT) {
            renderer.renderRightHand(ps, collector, light, skin, player.isModelPartShown(PlayerModelPart.RIGHT_SLEEVE));
        } else {
            renderer.renderLeftHand(ps, collector, light, skin, player.isModelPartShown(PlayerModelPart.LEFT_SLEEVE));
        }
    }

    /** view-space points -> GUI coordinates, using the hand's fixed 70 degree projection */
    private static float[][] project(Matrix4f pose, float[][] pts) {
        Minecraft mc = Minecraft.getInstance();
        float gw = mc.getWindow().getGuiScaledWidth(), gh = mc.getWindow().getGuiScaledHeight();
        float aspect = (float) mc.getWindow().getWidth() / Math.max(1, mc.getWindow().getHeight());
        float fy = 1f / (float) Math.tan(Math.toRadians(HAND_FOV / 2));
        // Minecraft splits the hand's transform between the pose stack and the model-view matrix
        Matrix4f full = new Matrix4f(com.mojang.blaze3d.systems.RenderSystem.getModelViewStack()).mul(pose);
        float[][] out = new float[pts.length][];
        for (int i = 0; i < pts.length; i++) {
            Vector4f v = full.transform(new Vector4f(pts[i][0], pts[i][1], pts[i][2], 1));
            float zz = Math.max(0.01f, -v.z);
            float nx = v.x / zz * fy / aspect, ny = v.y / zz * fy;
            out[i] = new float[]{(nx + 1) / 2 * gw, (1 - ny) / 2 * gh};
        }
        return out;
    }

    /** homography from the unit square (u right, v down) to the screen quad on the GUI */
    private static double[] homography(float[][] c) {
        double x0 = c[0][0], y0 = c[0][1], x1 = c[1][0], y1 = c[1][1], x2 = c[2][0], y2 = c[2][1], x3 = c[3][0], y3 = c[3][1];
        double dx1 = x1 - x2, dx2 = x3 - x2, dx3 = x0 - x1 + x2 - x3;
        double dy1 = y1 - y2, dy2 = y3 - y2, dy3 = y0 - y1 + y2 - y3;
        double den = dx1 * dy2 - dx2 * dy1;
        double g = (dx3 * dy2 - dx2 * dy3) / den, h = (dx1 * dy3 - dx3 * dy1) / den;
        return new double[]{x1 - x0 + g * x1, x3 - x0 + h * x3, x0, y1 - y0 + g * y1, y3 - y0 + h * y3, y0, g, h, 1};
    }

    /** phone screen units -> GUI point */
    public static double[] toGui(double px, double py) {
        float[][] c = corners;
        if (c == null) return null;
        double[] m = homography(c);
        double u = px / dev.phonemod.phone.ui.G.W, v = py / dev.phonemod.phone.ui.G.H;
        double w = m[6] * u + m[7] * v + m[8];
        return new double[]{(m[0] * u + m[1] * v + m[2]) / w, (m[3] * u + m[4] * v + m[5]) / w};
    }

    /** GUI point -> phone screen units, or null if the phone isn't on screen */
    public static double[] toPhone(double gx, double gy) {
        float[][] c = corners;
        if (c == null) return null;
        double[] m = homography(c);
        // invert the 3x3 matrix
        double a = m[0], b = m[1], cc = m[2], d = m[3], e = m[4], f = m[5], g = m[6], h = m[7], i = m[8];
        double A = e * i - f * h, B = -(d * i - f * g), C = d * h - e * g;
        double D = -(b * i - cc * h), E = a * i - cc * g, F = -(a * h - b * g);
        double Gm = b * f - cc * e, H = -(a * f - cc * d), I = a * e - b * d;
        double det = a * A + b * B + cc * C;
        if (Math.abs(det) < 1e-12) return null;
        double u = (A * gx + D * gy + Gm) / det, v = (B * gx + E * gy + H) / det, w = (C * gx + F * gy + I) / det;
        if (Math.abs(w) < 1e-12) return null;
        return new double[]{u / w * dev.phonemod.phone.ui.G.W, v / w * dev.phonemod.phone.ui.G.H};
    }

    /** is a GUI point over the phone (with a margin for the case) */
    public static boolean over(double gx, double gy) {
        double[] p = toPhone(gx, gy);
        return p != null && p[0] > -14 && p[1] > -14 && p[0] < dev.phonemod.phone.ui.G.W + 14 && p[1] < dev.phonemod.phone.ui.G.H + 14;
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
}
