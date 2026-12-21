package dev.nexoclient.nexomod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import dev.nexoclient.nexomod.hud.NexoShulkerPreview;

/** Keeps the slot tooltip quiet while the mouse is on a pinned shulker grid, so only the hovered item's tooltip shows. */
//#if >=26.4
@Mixin(net.minecraft.client.gui.components.inventory.SlotWidget.class)
//#else
@Mixin(AbstractContainerScreen.class)
//#endif
public abstract class ContainerTooltipPinMixin {
//#if >=26.4
	@Inject(method = "extractTooltipForNextRenderPass", at = @At("HEAD"), cancellable = true)
	private void nexomod$quietUnderPin(GuiGraphicsExtractor graphics, CallbackInfo ci) {
//#else
	@Inject(method = "extractTooltip", at = @At("HEAD"), cancellable = true)
	private void nexomod$quietUnderPin(GuiGraphicsExtractor graphics, int mx, int my, CallbackInfo ci) {
//#endif
		if (NexoShulkerPreview.mouseOverPin()) {
			ci.cancel();
		}
	}
}
