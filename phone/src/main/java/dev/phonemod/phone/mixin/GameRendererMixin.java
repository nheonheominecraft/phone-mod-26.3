package dev.phonemod.phone.mixin;

import dev.phonemod.phone.media.ViewCapture;
import dev.phonemod.phone.render.PhoneScreenTexture;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    /** just before the game's GUI is collected (so the GUI state is free): draw the phone's screen into its texture */
    @Inject(method = "extract(Lnet/minecraft/client/DeltaTracker;Z)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/Gui;extractRenderState(Lnet/minecraft/client/DeltaTracker;ZZ)V"))
    private void phone$drawScreen(DeltaTracker delta, boolean renderLevel, CallbackInfo ci) {
        PhoneScreenTexture.update((GameRenderer) (Object) this, Minecraft.getInstance().getDeltaTracker());
    }

    /** after the world, before hands: grab the view for the camera/FaceTime, without the phone in it */
    @Inject(method = "renderItemInHand", at = @At("HEAD"), require = 0)
    private void phone$capture(CallbackInfo ci) {
        ViewCapture.frame();
    }
}
