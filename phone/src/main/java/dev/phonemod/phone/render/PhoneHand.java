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
    public static float HELD_X = -0.36f, HELD_Y = -0.10f, HELD_Z = -0.66f;
    public static float HELD_YAW = 16f, HELD_PITCH = -7f, HELD_ROLL = 6f;
    public static float WIDTH = 0.28f, DEPTH = 0.032f;
    /** nudge for the arm so the hand meets the phone */
    public static float ARM_X = -0.07f, ARM_Y = 0.10f, ARM_Z = -0.20f;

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
        boolean flat = overlay(); // the arm is drawn here, the phone itself over the HUD (see renderFlat)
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
        if (!flat) PhoneMesh.draw(ps, collector, light, w, DEPTH, set.caseColor,
            ready ? PhoneScreenTexture.ID : dev.phonemod.phone.Ids.of("textures/entity/phone.png"),
            ready ? 0 : 0.5f, ready ? v0 : 0, ready ? 1 : 0.75f, ready ? v1 : 1, true);

        drawGrip(player, ps, collector, light, w, h, f);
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

    private static final String[] CORNER = {"tl", "tr", "br", "bl"};

    /**
     * The phone for {@link #overlay()}: drawn flat over the HUD, but placed exactly where the 3D phone
     * in your hand is (same corners), so your arm still holds it.
     */
    public static void renderFlat(net.minecraft.client.gui.GuiGraphics gg, float pt) {
        float[][] c = corners;
        if (c == null) return;
        Settings set = Settings.get();
        int W = dev.phonemod.phone.ui.G.W, H = dev.phonemod.phone.ui.G.H;
        int CASE = dev.phonemod.phone.ui.PhoneRenderer.CASE, BEZEL = dev.phonemod.phone.ui.PhoneRenderer.BEZEL;
        // affine map from phone units (screen top-left = 0,0) to the GUI, from three projected corners
        float exX = (c[1][0] - c[0][0]) / W, exY = (c[1][1] - c[0][1]) / W;
        float eyX = (c[3][0] - c[0][0]) / H, eyY = (c[3][1] - c[0][1]) / H;
        float k = (float) Math.sqrt(exX * exX + exY * exY);
        if (k < 1e-4f) return;
        var pose = gg.pose();
        pose.pushMatrix();
        pose.mul(new org.joml.Matrix3x2f(exX, exY, eyX, eyY, c[0][0], c[0][1]));
        dev.phonemod.phone.ui.G g = new dev.phonemod.phone.ui.G(gg, k);
        int in = CASE + BEZEL;
        int ow = W + 2 * in, oh = H + 2 * in;
        int caseColor = set.caseColor | 0xFF000000;
        // straight parts of the case and bezel (the round corners come from textures, below)
        g.fill(-in + 34, -in, ow - 68, CASE, caseColor);
        g.fill(-in + 34, H + BEZEL, ow - 68, CASE, caseColor);
        g.fill(-in, -in + 34, CASE, oh - 68, caseColor);
        g.fill(W + BEZEL, -in + 34, CASE, oh - 68, caseColor);
        g.fill(-BEZEL + 26, -BEZEL, W + 2 * BEZEL - 52, BEZEL, 0xFF0B0B0C);
        g.fill(-BEZEL + 26, H, W + 2 * BEZEL - 52, BEZEL, 0xFF0B0B0C);
        g.fill(-BEZEL, -BEZEL + 26, BEZEL, H + 2 * BEZEL - 52, 0xFF0B0B0C);
        g.fill(W, -BEZEL + 26, BEZEL, H + 2 * BEZEL - 52, 0xFF0B0B0C);
        // the screen
        pose.pushMatrix();
        pose.scale(1f / k, 1f / k);
        dev.phonemod.phone.ui.PhoneRenderer.renderScreen(gg, k, mouseX, mouseY, pt);
        pose.popMatrix();
        // corners: case ring + bezel ring, mirrored into each corner
        for (int i = 0; i < 4; i++) {
            boolean right = i == 1 || i == 2, bottom = i >= 2;
            float cx = right ? W + in - 40 : -in, cy = bottom ? H + in - 40 : -in;
            g.image(dev.phonemod.phone.Ids.of("textures/ui/frame_case_" + CORNER[i] + ".png"), cx, cy, 40, 40, 320, 320, caseColor);
            g.image(dev.phonemod.phone.Ids.of("textures/ui/frame_bezel_" + CORNER[i] + ".png"), cx, cy, 40, 40, 320, 320, 0xFF0B0B0C);
        }
        pose.popMatrix();
    }

    /**
     * The hand around the phone (phone space: centre at 0, screen facing +z, y up): the palm behind
     * the lower corner, the thumb over the near edge and fingertips around the far edge, in the
     * player's own skin, so the arm below always looks like it's holding the phone.
     */
    private static void drawGrip(AbstractClientPlayer player, PoseStack ps, SubmitNodeCollector collector, int light,
                                 float w, float h, float f) {
        if (player.isInvisible()) return;
        var skin = player.getSkin().body().texturePath();
        float W2 = w / 2, H2 = h / 2, D2 = DEPTH / 2;
        float side = -f; // +1: the near edge is on the left (phone in the left hand)
        collector.submitCustomGeometry(ps, net.minecraft.client.renderer.rendertype.RenderTypes.entityCutoutNoCull(skin), (pose, vc) -> {
            // palm, behind the lower near corner, showing past the edge
            box(pose, vc, side, -W2 - 0.028f, -W2 + 0.11f, -H2 - 0.03f, -H2 + 0.17f, -D2 - 0.045f, -D2 - 0.002f, light);
            // thumb, over the near edge on the front
            box(pose, vc, side, -W2 - 0.018f, -W2 + 0.026f, -H2 + 0.11f, -H2 + 0.215f, D2 + 0.001f, D2 + 0.019f, light);
            // fingertips curling round the far edge
            for (int i = 0; i < 3; i++) {
                float y0 = -H2 + 0.075f + i * 0.052f;
                box(pose, vc, side, W2 - 0.006f, W2 + 0.014f, y0, y0 + 0.038f, -D2 - 0.006f, D2 - 0.006f, light);
            }
        });
    }

    /** a box textured with the hand part of the skin; x is mirrored when side < 0 */
    private static void box(PoseStack.Pose pose, com.mojang.blaze3d.vertex.VertexConsumer vc, float side,
                            float x0, float x1, float y0, float y1, float z0, float z1, int light) {
        if (side < 0) { float t = -x1; x1 = -x0; x0 = t; }
        float u0 = 36 / 64f, u1 = 39 / 64f, v0 = 59 / 64f, v1 = 63 / 64f;
        // front, back, left, right, top, bottom
        quad(pose, vc, x0, y1, z1, x1, y1, z1, x1, y0, z1, x0, y0, z1, 0, 0, 1, u0, u1, v0, v1, light);
        quad(pose, vc, x1, y1, z0, x0, y1, z0, x0, y0, z0, x1, y0, z0, 0, 0, -1, u0, u1, v0, v1, light);
        quad(pose, vc, x0, y1, z0, x0, y1, z1, x0, y0, z1, x0, y0, z0, -1, 0, 0, u0, u1, v0, v1, light);
        quad(pose, vc, x1, y1, z1, x1, y1, z0, x1, y0, z0, x1, y0, z1, 1, 0, 0, u0, u1, v0, v1, light);
        quad(pose, vc, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, 0, 1, 0, u0, u1, v0, v1, light);
        quad(pose, vc, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, 0, -1, 0, u0, u1, v0, v1, light);
    }

    private static void quad(PoseStack.Pose pose, com.mojang.blaze3d.vertex.VertexConsumer vc,
                             float ax, float ay, float az, float bx, float by, float bz, float cx, float cy, float cz,
                             float dx, float dy, float dz, float nx, float ny, float nz,
                             float u0, float u1, float v0, float v1, int light) {
        int ov = net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
        vc.addVertex(pose, ax, ay, az).setColor(0xFFFFFFFF).setUv(u0, v0).setOverlay(ov).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, bx, by, bz).setColor(0xFFFFFFFF).setUv(u1, v0).setOverlay(ov).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, cx, cy, cz).setColor(0xFFFFFFFF).setUv(u1, v1).setOverlay(ov).setLight(light).setNormal(pose, nx, ny, nz);
        vc.addVertex(pose, dx, dy, dz).setColor(0xFFFFFFFF).setUv(u0, v1).setOverlay(ov).setLight(light).setNormal(pose, nx, ny, nz);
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
