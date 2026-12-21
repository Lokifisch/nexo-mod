package dev.nexoclient.nexomod.screen;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;
import net.minecraft.world.entity.player.PlayerSkin;

/** One row in the account switcher: face icon + name, click to switch to this account. */
public class AccountRowWidget extends AbstractButton {
	private static final int ICON_SIZE = 16;
	/**
	 * The switcher screen is rebuilt from scratch on every switch/logout/return,
	 * so without this each rebuild re-fetched every account's profile and skin
	 * over the network and the face icons popped in late every single time.
	 */
	private static final Map<UUID, PlayerSkin> SKIN_CACHE = new ConcurrentHashMap<>();

	/** Accounts with a lookup running, so each screen rebuild doesn't start another chain. */
	private static final java.util.Set<UUID> IN_FLIGHT = ConcurrentHashMap.newKeySet();

	private final UUID uuid;
	private final boolean isCurrent;
	private final boolean isLauncherAccount;
	private final boolean isOffline;
	private final Runnable onSelect;
	private volatile PlayerSkin skin;

	public AccountRowWidget(int x, int y, int width, int height, UUID uuid, String name, boolean isCurrent,
			boolean isLauncherAccount, boolean isOffline, Runnable onSelect) {
		super(x, y, width, height, Component.literal(name));
		this.uuid = uuid;
		this.isCurrent = isCurrent;
		this.isLauncherAccount = isLauncherAccount;
		this.isOffline = isOffline;
		this.onSelect = onSelect;

		if (isOffline) {
			this.skin = DefaultPlayerSkin.get(uuid);
			return;
		}

		PlayerSkin cached = SKIN_CACHE.get(uuid);
		if (cached != null) {
			this.skin = cached;
			return;
		}

		// A bare GameProfile(uuid, name) has no "textures" property, and SkinManager
		// only reads a property that's already on the profile — it doesn't resolve
		// one itself. Fetching the real profile first is what actually gets the
		// account's skin instead of silently falling back to default Steve/Alex.
		if (IN_FLIGHT.add(uuid)) {
			fetchSkin(Minecraft.getInstance(), uuid, 0);
		}
	}

	/** Retries while Mojang answers without skin data (429 at launch), 5s, 10s... up to 5 times. */
	private void fetchSkin(Minecraft mc, UUID uuid, int attempt) {
		CompletableFuture.supplyAsync(() -> mc.services().sessionService().fetchProfile(uuid, false), Util.nonCriticalIoPool())
				.thenCompose(result -> result != null && result.profile().properties().containsKey("textures")
						? mc.getSkinManager().get(result.profile()) : CompletableFuture.completedFuture(java.util.Optional.<PlayerSkin>empty()))
				.whenComplete((result, error) -> {
					if (result != null && result.isPresent()) {
						SKIN_CACHE.put(uuid, result.get());
						this.skin = result.get();
						IN_FLIGHT.remove(uuid);
					} else if (attempt < 5) {
						CompletableFuture.delayedExecutor(5L << attempt, java.util.concurrent.TimeUnit.SECONDS)
								.execute(() -> fetchSkin(mc, uuid, attempt + 1));
					} else {
						IN_FLIGHT.remove(uuid);
						org.slf4j.LoggerFactory.getLogger("nexomod").warn("Skin lookup for an account gave up", error);
					}
				});
	}

	@Override
	public void onPress(InputWithModifiers input) {
		onSelect.run();
	}

	@Override
//#if >=26.4
	protected void extractContents(GuiGraphicsExtractor graphics) {
		final int mouseX = graphics.mouseX(), mouseY = graphics.mouseY();
		final float partialTick = graphics.partialTicks();
//#else
	protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
//#endif
		int x0 = getX();
		int y0 = getY();
		int x1 = getX() + getWidth();
		int y1 = getY() + getHeight();

		if (isCurrent) {
			graphics.fill(x0, y0, x1, y1, NexoStyle.PANEL_BG_RAISED);
			graphics.fill(x0, y0, x0 + 2, y1, NexoStyle.TEXT_ACTIVE_ACCENT);
//#if >=26.4
		} else if ((isHovered() || isFocused())) {
//#else
		} else if (isHoveredOrFocused()) {
//#endif
			graphics.fill(x0, y0, x1, y1, NexoStyle.PANEL_BG_RAISED);
			graphics.fill(x0, y0, x0 + 2, y1, NexoStyle.BORDER_DIM);
		}

		int iconX = getX() + 4;
		int iconY = getY() + (getHeight() - ICON_SIZE) / 2;
		PlayerSkin shown = skin != null ? skin : SKIN_CACHE.get(uuid);
		if (shown != null) {
			PlayerFaceExtractor.extractRenderState(graphics, shown, iconX, iconY, ICON_SIZE);
		}

		boolean hasBottomTag = isLauncherAccount || isOffline;
		Component nameLabel = getMessage()
				.copy()
				.withStyle(style -> style.withColor(isCurrent ? NexoStyle.TEXT_ACTIVE_ACCENT : NexoStyle.TEXT_PRIMARY));
		int nameY = hasBottomTag ? getY() + 2 : getY() + (getHeight() - 8) / 2;
		graphics.text(Minecraft.getInstance().font, nameLabel, iconX + ICON_SIZE + 6, nameY, -1);

		if (hasBottomTag) {
			Component tag = Component.translatable(isLauncherAccount ? "nexomod.accounts.launcherTag" : "nexomod.accounts.offlineTag")
					.withStyle(style -> style.withColor(NexoStyle.TEXT_SECONDARY));
			graphics.text(Minecraft.getInstance().font, tag, iconX + ICON_SIZE + 6, getY() + getHeight() - 10, -1);
		}
	}

	@Override
	protected void updateWidgetNarration(NarrationElementOutput output) {
		this.defaultButtonNarrationText(output);
	}
}
