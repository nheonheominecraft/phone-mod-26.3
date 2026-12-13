package dev.phonemod.phone.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.phonemod.phone.render.PhoneHand;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FirstPersonHandsAndItemsRenderer;
import net.minecraft.client.renderer.state.level.FirstPersonHandsAndItemsRenderState;
import net.minecraft.client.renderer.state.level.PlayerRenderState;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While the phone is out, the hand that holds it shows your arm holding the phone instead of its item. */
@Mixin(FirstPersonHandsAndItemsRenderer.class)
public abstract class ItemInHandRendererMixin {
    @Inject(method = "submitArmWithItem", at = @At("HEAD"), cancellable = true)
    private void phone$holdPhone(PlayerRenderState playerState, FirstPersonHandsAndItemsRenderState handsState, float partialTick,
                                 float pitch, InteractionHand hand, float swing, ItemStack stack, float equip, PoseStack poseStack,
                                 SubmitNodeCollector collector, int light, CallbackInfo ci) {
        AbstractClientPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        if (PhoneHand.render(player, hand, partialTick, poseStack, collector, light)) ci.cancel();
    }
}
