//#only >=1.21.11
package dev.nexoclient.nexomod.mixin;

import dev.nexoclient.nexomod.compat.NexoCompat;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

//#if >=26.4
import net.minecraft.client.gui.GuiPipeline;
//#elseif >=26.3
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
//#else
import com.mojang.blaze3d.pipeline.RenderPipeline;
//#endif

import net.minecraft.client.gui.ActiveTextCollector;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.resources.Identifier;

import dev.nexoclient.nexomod.hud.NexoHudVisibility;
import dev.nexoclient.nexomod.screen.NexoRowRenderer;
import dev.nexoclient.nexomod.screen.NexoSliderRenderer;

/**
 * Draws every vanilla slider (FOV, volume, Sprint Window, etc.) as a
 * settings row — a flat box with the name on the left and a rainbow track,
 * knob and value on the right — instead of vanilla's gray track-plus-handle
 * look with centred text, game-wide, unless the re-skin is turned off in
 * Nexo Settings. {@code extractWidgetRenderState}
 * makes two {@code blitSprite} calls — track first, handle second — the
 * first is redirected to draw the whole box, the second becomes a no-op
 * (no separate handle piece in this design).
 */
@Mixin(AbstractSliderButton.class)
public abstract class NeonSliderMixin {
	@Shadow
	protected double value;

	@Shadow
	protected boolean canChangeValue;

	@Redirect(
			method = "extractWidgetRenderState",
			at = @At(
					value = "INVOKE",
//#if >=26.4
					target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIIII)V",
//#elseif >=26.3
					target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V",
//#else
					target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V",
//#endif
					ordinal = 0))
//#if >=26.4
	private void nexomod$box(GuiGraphicsExtractor graphics, GuiPipeline pipeline, Identifier sprite, int x, int y, int width, int height, int color) {
//#elseif >=26.3
	private void nexomod$box(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite, int x, int y, int width, int height, int color) {
//#else
	private void nexomod$box(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite, int x, int y, int width, int height, int color) {
//#endif
		if (!NexoHudVisibility.skinActiveNow()) {
			graphics.blitSprite(pipeline, sprite, x, y, width, height, color);
			return;
		}
		AbstractSliderButton self = (AbstractSliderButton) (Object) this;
		if (NexoRowRenderer.isFlat(self)) {
			NexoRowRenderer.flatBox(graphics, x, y, x + width, y + height, self.active, NexoCompat.hot(self));
			return;
		}
		NexoSliderRenderer.draw(graphics, x, y, x + width, y + height, value, self.active, NexoCompat.hot(self));
	}

	@Redirect(
			method = "extractWidgetRenderState",
			at = @At(
					value = "INVOKE",
//#if >=26.4
					target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lnet/minecraft/client/gui/GuiPipeline;Lnet/minecraft/resources/Identifier;IIIII)V",
//#elseif >=26.3
					target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/renderpearl/api/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V",
//#else
					target = "Lnet/minecraft/client/gui/GuiGraphicsExtractor;blitSprite(Lcom/mojang/blaze3d/pipeline/RenderPipeline;Lnet/minecraft/resources/Identifier;IIIII)V",
//#endif
					ordinal = 1))
//#if >=26.4
	private void nexomod$handle(GuiGraphicsExtractor graphics, GuiPipeline pipeline, Identifier sprite, int x, int y, int width, int height, int color) {
//#elseif >=26.3
	private void nexomod$handle(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite, int x, int y, int width, int height, int color) {
//#else
	private void nexomod$handle(GuiGraphicsExtractor graphics, RenderPipeline pipeline, Identifier sprite, int x, int y, int width, int height, int color) {
//#endif
		// A slider too narrow for the row layout keeps vanilla's label, so it
		// keeps vanilla's handle too — otherwise it would show no position at all.
		AbstractSliderButton self = (AbstractSliderButton) (Object) this;
		if (!NexoHudVisibility.skinActiveNow() || self.getWidth() < NexoRowRenderer.MIN_ROW_WIDTH) {
			graphics.blitSprite(pipeline, sprite, x, y, width, height, color);
		}
	}

	/** The centred "Name: Value" string becomes a settings row — see {@link NexoRowRenderer#slider}. */
	@WrapOperation(
			method = "extractWidgetRenderState",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/client/gui/components/AbstractSliderButton;extractScrollingStringOverContents(Lnet/minecraft/client/gui/ActiveTextCollector;Lnet/minecraft/network/chat/Component;I)V"))
	private void nexomod$row(AbstractSliderButton self, ActiveTextCollector text, Component message, int margin,
			Operation<Void> original, @Local(argsOnly = true) GuiGraphicsExtractor graphics) {
		if (!NexoHudVisibility.skinActiveNow() || self.getWidth() < NexoRowRenderer.MIN_ROW_WIDTH) {
			original.call(self, text, message, margin);
			return;
		}
		NexoRowRenderer.slider(graphics, self.getX(), self.getY(), self.getX() + self.getWidth(),
				self.getY() + self.getHeight(), message, value, self.active, canChangeValue);
	}
}
