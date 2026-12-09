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
            // the arm reaches up to the phone from underneath it (the lens sits above your hand), so
            // it comes into the picture from the bottom corner and you never see inside it
            arm.xRot = -(float) Math.PI / 2 + dev.phonemod.phone.render.SelfieCam.armDown();
            arm.yRot = m.head.yRot + (left ? -dev.phonemod.phone.render.SelfieCam.armOut() : dev.phonemod.phone.render.SelfieCam.armOut());
            // the wide (.5x) lens sees much more around it: the arm reaches further, so the hand
            // ends up past and below the lens, out of the picture
            arm.yScale = dev.phonemod.phone.render.SelfieCam.passFov > 85f ? dev.phonemod.phone.render.SelfieCam.WIDE_STRETCH : 1f;
        } else {
            arm.yScale = 1f;
            arm.xRot = SelfieView.ARM_X;
            arm.yRot = (left ? 1 : -1) * SelfieView.ARM_Y;
        }
        arm.zRot = 0;
    }
}
