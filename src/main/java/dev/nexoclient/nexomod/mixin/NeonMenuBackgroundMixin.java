package dev.nexoclient.nexomod.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.GenericMessageScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.WinScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import dev.nexoclient.nexomod.hud.NexoHudVisibility;
import dev.nexoclient.nexomod.screen.NexoBackground;
import dev.nexoclient.nexomod.screen.NexoHudEditorScreen;
import dev.nexoclient.nexomod.screen.NexoQolOverlayScreen;

/**
 * Replaces vanilla's dirt-blur/panorama background on every menu-style
 * screen with whichever style is set in Nexo Settings (starfield or matrix
 * rain), unless the whole re-skin is turned off there. Deny-list rather
 * than allow-list, specifically so that OTHER mods' menu screens (anything
 * that just extends {@code Screen} and relies on the vanilla default
 * background, e.g. a config/macro-editor screen added by another mod) get
 * the same treatment automatically, instead of only the vanilla screens
 * this mod happens to know about. Two hook points are needed: most screens
 * draw their background in {@code extractBackground}, but
 * {@code TitleScreen} leaves that empty and draws its panorama from inside
 * {@code extractPanorama} instead (called from its own
 * {@code extractRenderState}) — so that's hooked too, gated the same way;
 * a screen that overrides {@code extractPanorama} the same way TitleScreen
 * does (a mod with its own rotating-panorama menu) is caught by this
 * without needing to name it explicitly.
 *
 * Only screens that need their OWN real background are excluded:
 * container/inventory screens (item slots need a normal backdrop, not
 * stars), the pause menu and chat (need the actual world visible behind
 * them), and the win/credits screen (its own animation). Everything else —
 * including screens contributed by other mods — gets reskinned.
 */
@Mixin(Screen.class)
public abstract class NeonMenuBackgroundMixin {
	@Inject(method = "extractBackground", at = @At("HEAD"), cancellable = true)
//#if >=26.4
	private void nexomod$neonBackground(GuiGraphicsExtractor graphics, CallbackInfo ci) {
//#else
	private void nexomod$neonBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
//#endif
		Screen self = (Screen) (Object) this;
		if (!NexoHudVisibility.skinActiveFor(self) || nexomod$keepsVanillaBackground(self)
				|| Minecraft.getInstance().level != null) {
			return;
		}
		NexoBackground.draw(graphics, self.width, self.height);
		ci.cancel();
	}

	/**
	 * In a world, vanilla's blurred game stays and the effect goes over it
	 * translucently, as on the pause menu (e.g. the server list from Switch Server).
	 */
	@Inject(method = "extractBackground", at = @At("TAIL"))
//#if >=26.4
	private void nexomod$seeThroughBackground(GuiGraphicsExtractor graphics, CallbackInfo ci) {
//#else
	private void nexomod$seeThroughBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick, CallbackInfo ci) {
//#endif
		Screen self = (Screen) (Object) this;
		if (NexoHudVisibility.skinActiveFor(self) && Minecraft.getInstance().level != null
				&& !self.isInGameUi() && !nexomod$keepsVanillaBackground(self)) {
			NexoBackground.drawSeeThrough(graphics, self.width, self.height);
		}
	}

	@Inject(method = "extractPanorama", at = @At("HEAD"), cancellable = true)
//#if >=26.4
	private void nexomod$neonPanorama(GuiGraphicsExtractor graphics, CallbackInfo ci) {
//#else
	private void nexomod$neonPanorama(GuiGraphicsExtractor graphics, float partialTick, CallbackInfo ci) {
//#endif
		Screen self = (Screen) (Object) this;
		if (!NexoHudVisibility.skinActiveFor(self) || nexomod$keepsVanillaBackground(self)) {
			return;
		}
		NexoBackground.draw(graphics, self.width, self.height);
		ci.cancel();
	}

	private static boolean nexomod$keepsVanillaBackground(Screen screen) {
		return screen instanceof AbstractContainerScreen
				|| screen instanceof PauseScreen
				|| screen instanceof ChatScreen
				|| screen instanceof GenericMessageScreen
				|| screen instanceof WinScreen
				// The QoL overlay's whole visual point is the real, blurred game
				// showing through — replacing it with the neon starfield would be
				// exactly the "overtaken" look it's deliberately avoiding.
				|| screen instanceof NexoQolOverlayScreen
				// A module's quick-settings page opened from that menu keeps its look.
				|| (screen instanceof dev.nexoclient.nexomod.screen.NexoModalScreen modal && modal.inShell())
				// Same reasoning, more strongly: the editor needs the crisp real
				// game (not even blurred) to align things precisely against it.
				|| screen instanceof NexoHudEditorScreen;
	}
}
