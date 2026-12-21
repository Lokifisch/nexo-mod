package dev.nexoclient.nexomod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import dev.nexoclient.nexomod.hud.NexoShulkerPreview;

/** Keeps the slot tooltip quiet while the mouse is on a pinned shulker grid, so only the hovered item's tooltip shows. */
@Mixin(net.minecraft.client.gui.components.inventory.SlotWidget.class)
public abstract class ContainerTooltipPinMixin {
	@Inject(method = "extractTooltipForNextRenderPass", at = @At("HEAD"), cancellable = true)
	private void nexomod$quietUnderPin(GuiGraphicsExtractor graphics, CallbackInfo ci) {
		if (NexoShulkerPreview.mouseOverPin()) {
			ci.cancel();
		}
	}
}
