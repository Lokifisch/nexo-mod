package dev.nexoclient.nexomod.mixin;

import java.util.Optional;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.TooltipDisplay;

import java.util.function.Consumer;

import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.hud.NexoShulkerPreview;

/**
 * Gives a shulker box a tooltip image (the grid) and drops vanilla's text list
 * of its contents while the grid is showing. Only a bundle returns an image
 * on its own, so this fills the gap for the one item type that doesn't.
 */
@Mixin(ItemStack.class)
public abstract class ShulkerTooltipMixin {
	@Inject(method = "getTooltipImage", at = @At("RETURN"), cancellable = true)
	private void nexomod$shulkerImage(CallbackInfoReturnable<Optional<TooltipComponent>> cir) {
		if (cir.getReturnValue().isEmpty()) {
			NexoShulkerPreview.imageFor((ItemStack) (Object) this).ifPresent(image -> cir.setReturnValue(Optional.of(image)));
		}
	}

	// Pinned to the five-argument overload: ItemStack has a second addToTooltip (with a
	// component getter) that this handler's signature does not fit.
	@Inject(method = "addToTooltip(Lnet/minecraft/core/component/DataComponentType;Lnet/minecraft/world/item/Item$TooltipContext;Lnet/minecraft/world/item/component/TooltipDisplay;Ljava/util/function/Consumer;Lnet/minecraft/world/item/TooltipFlag;)V",
			at = @At("HEAD"), cancellable = true)
	private void nexomod$hideShulkerLines(DataComponentType<?> type, Item.TooltipContext context, TooltipDisplay display,
			Consumer<Component> lines, TooltipFlag flag, CallbackInfo ci) {
		if (type == DataComponents.CONTAINER && NexoShulkerPreview.replacesLines((ItemStack) (Object) this)) {
			NexoShulkerPreview.addLines((ItemStack) (Object) this, lines);
			ci.cancel();
		}
	}
}
