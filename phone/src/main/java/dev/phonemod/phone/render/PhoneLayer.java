package dev.phonemod.phone.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.phonemod.phone.Ids;
import dev.phonemod.phone.net.PhoneSeen;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;

/** Draws a phone in the off hand of any player who has theirs out. */
public final class PhoneLayer extends RenderLayer<AvatarRenderState, HumanoidModel<AvatarRenderState>> {
    private static final Identifier TEX = Ids.of("textures/entity/phone.png");

    public PhoneLayer(RenderLayerParent<AvatarRenderState, HumanoidModel<AvatarRenderState>> parent) {
        super(parent);
    }

    @Override
    public void submit(PoseStack ps, SubmitNodeCollector collector, int light, AvatarRenderState state, float yRot, float xRot) {
        PhoneSeen.Holding h = PhoneSeen.forEntity(state.id);
        if (h == null || state.isInvisible) return;
        // the off hand (screenshots showed the model's arm parts are mirrored from what the names suggest here)
        boolean left = state.mainArm == HumanoidArm.RIGHT;
        ModelPart arm = left ? getParentModel().rightArm : getParentModel().leftArm;
        ps.pushPose();
        arm.translateAndRotate(ps);
        float p = 1f / 16f;
        // in arm space (pixels): the hand is at y = 10; the phone sits in the palm and pokes out past it
        float cx = left ? -1f : 1f;
        float x0 = (cx - 1.4f) * p, x1 = (cx + 1.4f) * p;
        float y0 = 8.2f * p, y1 = 13.6f * p;
        float z0 = -2.55f * p, z1 = -2.1f * p;
        int caseColor = h.caseColor() | 0xFF000000;
        boolean lit = h.state() == 2;
        collector.submitCustomGeometry(ps, RenderTypes.entityCutout(TEX), (pose, vc) -> {
            box(pose, vc, x0, y0, z0, x1, y1, z1, caseColor, lit, light);
        });
        ps.popPose();
    }

    /** a box; the -z face is the screen (texture right half), the rest is the case (left half, tinted) */
    private static void box(PoseStack.Pose pose, VertexConsumer vc, float x0, float y0, float z0, float x1, float y1, float z1,
                            int caseColor, boolean lit, int light) {
        int white = 0xFFFFFFFF;
        float su0 = lit ? 0.75f : 0.5f, su1 = lit ? 1f : 0.75f;
        // screen (-z)
        quad(pose, vc, x0, y1, z0, x1, y1, z0, x1, y0, z0, x0, y0, z0, 0, 0, -1, white, su0, su1, lit ? 0xF000F0 : light);
        // back (+z)
        quad(pose, vc, x1, y1, z1, x0, y1, z1, x0, y0, z1, x1, y0, z1, 0, 0, 1, caseColor, 0f, 0.5f, light);
        // sides
        quad(pose, vc, x0, y1, z1, x0, y1, z0, x0, y0, z0, x0, y0, z1, -1, 0, 0, caseColor, 0f, 0.5f, light);
        quad(pose, vc, x1, y1, z0, x1, y1, z1, x1, y0, z1, x1, y0, z0, 1, 0, 0, caseColor, 0f, 0.5f, light);
        quad(pose, vc, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0, 1, 0, caseColor, 0f, 0.5f, light);
        quad(pose, vc, x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0, -1, 0, caseColor, 0f, 0.5f, light);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer vc,
                             float ax, float ay, float az, float bx, float by, float bz,
                             float cx, float cy, float cz, float dx, float dy, float dz,
                             float nx, float ny, float nz, int color, float u0, float u1, int light) {
        v(pose, vc, ax, ay, az, color, u0, 0, light, nx, ny, nz);
        v(pose, vc, bx, by, bz, color, u1, 0, light, nx, ny, nz);
        v(pose, vc, cx, cy, cz, color, u1, 1, light, nx, ny, nz);
        v(pose, vc, dx, dy, dz, color, u0, 1, light, nx, ny, nz);
    }

    private static void v(PoseStack.Pose pose, VertexConsumer vc, float x, float y, float z, int color, float u, float v,
                          int light, float nx, float ny, float nz) {
        vc.addVertex(pose, x, y, z).setColor(color).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
    }
}
