package dev.phonemod.phone.mixin;

import com.mojang.blaze3d.pipeline.RenderTarget;
import dev.phonemod.phone.render.PhoneScreenTexture;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** While the phone screen is being drawn, the GUI renderer draws into the phone's own render target. */
@Mixin(GuiRenderer.class)
public abstract class GuiRendererMixin {
    @Redirect(method = "draw", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;mainRenderTarget()Lcom/mojang/blaze3d/pipeline/RenderTarget;"))
    private RenderTarget phone$target(GameRenderer gr) {
        RenderTarget t = PhoneScreenTexture.passTarget();
        return t != null ? t : gr.mainRenderTarget();
    }
}
