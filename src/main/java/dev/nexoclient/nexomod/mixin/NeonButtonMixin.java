package dev.nexoclient.nexomod.mixin;

import dev.nexoclient.nexomod.compat.NexoCompat;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.GuiGraphicsExtractor;
//#if <1.21.11
import net.minecraft.client.gui.GuiGraphics;
//#endif
import net.minecraft.client.gui.components.AbstractButton;

import dev.nexoclient.nexomod.hud.NexoHudVisibility;
import dev.nexoclient.nexomod.screen.NexoButtonRenderer;
import dev.nexoclient.nexomod.screen.NexoRowRenderer;

/**
 * Draws every vanilla button (stone sprite) as a neon gradient panel
 * instead, game-wide, unless the re-skin is turned off in Nexo Settings.
 * {@code extractDefaultSprite} is the one shared, final method every stock
 * button's background sprite routes through (see AbstractButton), so
 * hooking it once here covers every button in the game without touching
 * each screen's own button-construction code. This doesn't affect
 * {@code NexoButton} (used by this mod's own popups) — those paint
 * themselves directly rather than through this vanilla sprite path, so
 * they stay Nexo-styled regardless of this toggle.
 */
@Mixin(AbstractButton.class)
public abstract class NeonButtonMixin {
//#if <1.21.11
	// 1.21.10 has no separate sprite method: renderWidget draws the sprite with one blitSprite call, so that call is wrapped.
	@com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation(method = "renderWidget", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/GuiGraphics;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/ResourceLocation;IIIII)V"))
	private void nexomod$neonSprite(GuiGraphics graphics, com.mojang.blaze3d.pipeline.RenderPipeline pipeline,
			net.minecraft.resources.ResourceLocation sprite, int x, int y, int w, int h, int color,
			com.llamalad7.mixinextras.injector.wrapoperation.Operation<Void> original) {
		if (!NexoHudVisibility.skinActiveNow()) {
			original.call(graphics, pipeline, sprite, x, y, w, h, color);
			return;
		}
		AbstractButton self = (AbstractButton) (Object) this;
		if (NexoRowRenderer.isFlat(self)) {
			NexoRowRenderer.flatBox(graphics, x, y, x + w, y + h, self.active, NexoCompat.hot(self));
		} else {
			NexoButtonRenderer.draw(graphics, x, y, x + w, y + h, self.active, NexoCompat.hot(self));
		}
	}
//#else
	@Inject(method = "extractDefaultSprite", at = @At("HEAD"), cancellable = true)
	private void nexomod$neonSprite(GuiGraphicsExtractor graphics, CallbackInfo ci) {
		if (!NexoHudVisibility.skinActiveNow()) {
			return;
		}
		AbstractButton self = (AbstractButton) (Object) this;
		if (NexoRowRenderer.isFlat(self)) {
			NexoRowRenderer.flatBox(graphics, self.getX(), self.getY(), self.getX() + self.getWidth(), self.getY() + self.getHeight(),
					self.active, NexoCompat.hot(self));
			ci.cancel();
			return;
		}
		NexoButtonRenderer.draw(graphics, self.getX(), self.getY(), self.getX() + self.getWidth(), self.getY() + self.getHeight(),
				self.active, NexoCompat.hot(self));

		ci.cancel();
	}
//#endif
}
