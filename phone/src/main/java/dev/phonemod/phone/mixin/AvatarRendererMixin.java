package dev.phonemod.phone.mixin;

import dev.phonemod.phone.net.PhoneSeen;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.Avatar;
import net.minecraft.world.entity.HumanoidArm;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Raises a player's off-hand arm while they hold or use their phone. */
@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin {
    private static int dbg = 3;
    @Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V",
        at = @At("TAIL"), require = 0)
    private void phone$holdPhone(Avatar entity, AvatarRenderState state, float partialTick, CallbackInfo ci) {
        try {
            if (dev.phonemod.phone.render.SelfieCam.inPass() && entity == net.minecraft.client.Minecraft.getInstance().player) {
                // you, seen by your own front camera: the phone arm reaches out to it and there's no phone drawn
                if (dev.phonemod.phone.render.SelfieView.phoneLeft()) state.leftArmPose = HumanoidModel.ArmPose.EMPTY;
                else state.rightArmPose = HumanoidModel.ArmPose.EMPTY;
                state.id = dev.phonemod.phone.render.SelfieView.STATE_ID;
                if (dbg-- > 0) System.out.println("[phone] selfie player state pos=" + state.x + "," + state.y + "," + state.z
                    + " body=" + state.bodyRot + " yRot=" + state.yRot + " xRot=" + state.xRot + " scale=" + state.scale + " crouch=" + state.isCrouching);
                return;
            }
            PhoneSeen.Holding h = PhoneSeen.of(entity.getUUID());
            PhoneSeen.rememberEntity(state.id, h);
            if (h == null) return;
            HumanoidModel.ArmPose pose = h.state() == 2 ? HumanoidModel.ArmPose.SPYGLASS : HumanoidModel.ArmPose.ITEM;
            if (state.mainArm == HumanoidArm.RIGHT) {
                state.leftArmPose = pose;
            } else {
                state.rightArmPose = pose;
            }
        } catch (Throwable ignored) {
        }
    }
}
