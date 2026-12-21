package dev.nexoclient.nexomod.screen;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.hud.NexoHudVisibility;
import dev.nexoclient.nexomod.mixin.ScreenWidgetInvoker;

/**
 * The two buttons Nexo adds to vanilla menus, through Fabric's after-init event instead of a mixin on each
 * screen's {@code init}: "Nexo Settings" on the options screen (top right) and the account button on the
 * multiplayer list (top left). The event fires on every re-init too, which is what the settings toggle relies on.
 */
public final class NexoMenuButtons {
	private NexoMenuButtons() {
	}

	public static void register() {
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (screen instanceof OptionsScreen) {
				// Omitted entirely while the HUD is hidden: an invisible widget would still swallow clicks.
				if (!NexoHudVisibility.hidden()) {
					((ScreenWidgetInvoker) screen).nexomod$addRenderableWidget(NexoButton.builder(
							Component.translatable("nexomod.settings.title"),
							() -> Minecraft.getInstance().gui.setScreen(new NexoSettingsScreen(screen)))
							.bounds(width - 104, 4, 100, 20)
							.build());
				}
			} else if (screen instanceof JoinMultiplayerScreen) {
				((ScreenWidgetInvoker) screen).nexomod$addRenderableWidget(NexoButton.builder(loginLabel(),
						() -> Minecraft.getInstance().gui.setScreen(new AccountSwitcherScreen(screen)))
						// Live: a switch that finishes after this screen was built must not leave the old name showing.
						.liveLabel(NexoMenuButtons::loginLabel)
						.bounds(4, 4, 90, 20)
						.build());
			}
		});
	}

	private static Component loginLabel() {
		// The live session is the only thing that is never stale; the account store's "active" marker misses the launcher's session.
		String name = Minecraft.getInstance().getUser().getName();
		return name == null || name.isBlank()
				? Component.translatable("nexomod.login.signIn")
				: Component.literal(name);
	}
}
