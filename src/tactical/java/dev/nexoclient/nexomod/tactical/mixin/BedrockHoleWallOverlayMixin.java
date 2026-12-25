package dev.nexoclient.nexomod.tactical.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.culling.Frustum;
//#if >=26.3
import net.minecraft.client.renderer.extract.LevelExtractor;
//#else
import net.minecraft.client.renderer.ScreenEffectRenderer;
//#endif
import net.minecraft.world.level.block.state.BlockState;

import dev.nexoclient.nexomod.screen.NexoConfig;

/**
 * When the camera sits inside a solid block, vanilla paints that block's texture
 * across the whole screen — and skips it for spectators, which is why hole
 * outlines were visible in spectator but not when standing in the bedrock layer
 * with your head inside it. The outlines draw during the level pass, and this
 * overlay is painted over the finished frame, so no amount of always-on-top
 * helps: the fix has to be here.
 *
 * Freecam drops it too: on 26.3+ the block is picked from the camera, which freecam flies through walls.
 *
 * With the hole finder on, the overlay is dropped, which is what makes the
 * highlights usable while you're actually digging in the layer. Everything else
 * this renderer does — the water and fire overlays, item activation — is
 * untouched, and with the finder off vanilla behaves exactly as before.
 *
 * {@code getViewBlockingState} moved from {@code ScreenEffectRenderer} to
 * {@code LevelExtractor} in 26.3; its caller still null-checks the result, so null is the
 * supported way to say "nothing is blocking the view".
 */
//#if >=26.3
@Mixin(LevelExtractor.class)
//#else
@Mixin(ScreenEffectRenderer.class)
//#endif
public class BedrockHoleWallOverlayMixin {
	@Inject(method = "getViewBlockingState", at = @At("RETURN"), cancellable = true)
//#if >=26.3
	private static void nexomod$seeThroughWallWhileFinding(LocalPlayer player, Frustum frustum, CallbackInfoReturnable<BlockState> cir) {
//#else
	private static void nexomod$seeThroughWallWhileFinding(net.minecraft.world.entity.player.Player player, CallbackInfoReturnable<BlockState> cir) {
//#endif
		if (cir.getReturnValue() != null && (NexoConfig.get().bedrockHoleFinderEnabled() || dev.nexoclient.nexomod.tactical.freecam.NexoFreecam.active())) {
			cir.setReturnValue(null);
		}
	}
}
