//#only >=26.4
package dev.nexoclient.nexomod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import dev.nexoclient.nexomod.coords.ObfuscatedDebugEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.core.Registry;
import net.minecraft.core.WritableRegistry;
import net.minecraft.resources.ResourceKey;

/** Swaps the position-printing F3 entries for the coordinate-obscuring ones as vanilla registers them. */
@Mixin(DebugScreenEntries.class)
public abstract class DebugScreenEntriesMixin {
	@Redirect(
			method = "bootstrap",
			at = @At(
					value = "INVOKE",
					target = "Lnet/minecraft/core/Registry;register(Lnet/minecraft/core/WritableRegistry;Lnet/minecraft/resources/ResourceKey;Ljava/lang/Object;)Ljava/lang/Object;"))
	private static Object nexomod$swap(WritableRegistry<DebugScreenEntry> registry, ResourceKey<DebugScreenEntry> key, Object entry) {
		return Registry.register(registry, key, ObfuscatedDebugEntries.replace(key, (DebugScreenEntry) entry));
	}
}
