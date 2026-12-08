package dev.phonemod.phone.mixin;

import dev.phonemod.phone.render.SelfieView;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** In the front camera, the arm holding the phone reaches out towards it, like a real selfie. */
@Mixin(HumanoidModel.class)
public abstract class HumanoidModelMixin {
    @Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"), require = 0)
    private void phone$selfieArm(HumanoidRenderState state, CallbackInfo ci) {
        if (!(state instanceof net.minecraft.client.renderer.entity.state.AvatarRenderState a) || a.id != SelfieView.STATE_ID) return;
        HumanoidModel<?> m = (HumanoidModel<?>) (Object) this;
        boolean left = SelfieView.phoneLeft();
        ModelPart arm = left ? m.leftArm : m.rightArm;
        if (dev.phonemod.phone.render.SelfieCam.inPass()) {
            // the arm reaches out to the phone, the hand just below and outside the lens so it
            // doesn't cover the picture; you see the arm come in from the bottom corner
            arm.xRot = -(float) Math.PI / 2 + 0.32f;
            arm.yRot = m.head.yRot + (left ? -0.32f : 0.32f);
        } else {
            arm.xRot = SelfieView.ARM_X;
            arm.yRot = (left ? 1 : -1) * SelfieView.ARM_Y;
        }
        arm.zRot = 0;
    }
}
