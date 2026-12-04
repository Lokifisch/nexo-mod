package dev.nexoclient.nexomod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;

import dev.nexoclient.nexomod.hud.NexoShulkerPreview;

/** Keeps the slot tooltip quiet while the mouse is on a pinned shulker grid, so only the hovered item's tooltip shows. */
@Mixin(AbstractContainerScreen.class)
public abstract class ContainerTooltipPinMixin {
	@Inject(method = "extractTooltip", at = @At("HEAD"), cancellable = true)
	private void nexomod$quietUnderPin(GuiGraphicsExtractor graphics, int mx, int my, CallbackInfo ci) {
		if (NexoShulkerPreview.mouseOverPin()) {
			ci.cancel();
		}
	}
}
