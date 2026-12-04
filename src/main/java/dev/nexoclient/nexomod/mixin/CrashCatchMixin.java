package dev.nexoclient.nexomod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import dev.nexoclient.nexomod.util.NexoCrashCatcher;

/** A crash in one game tick or frame goes to {@link NexoCrashCatcher} instead of ending the game. */
@Mixin(Minecraft.class)
public class CrashCatchMixin {
	@WrapOperation(method = "run", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;runTick(Z)V"))
	private void nexomod$catchCrash(Minecraft client, boolean advance, Operation<Void> tick) {
		try {
			tick.call(client, advance);
		} catch (Throwable crash) {
			NexoCrashCatcher.handle(client, crash);
		}
	}
}
