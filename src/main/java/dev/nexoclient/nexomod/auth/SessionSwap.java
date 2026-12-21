package dev.nexoclient.nexomod.auth;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;

import com.mojang.authlib.exceptions.AuthenticationException;
import com.mojang.authlib.minecraft.UserApiService;
//#if >=26.3
import com.mojang.authlib.services.MinecraftServicesDiscoveryService;
//#else
import com.mojang.authlib.yggdrasil.YggdrasilAuthenticationService;
//#endif

import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import net.minecraft.client.gui.screens.social.PlayerSocialManager;
//#if >=26.2
import net.minecraft.client.gui.screens.social.RemoteFriendListUpdateHandler;
//#endif
import net.minecraft.client.multiplayer.ProfileKeyPairManager;
import net.minecraft.util.Util;

import dev.nexoclient.nexomod.NexoMod;
import dev.nexoclient.nexomod.badge.NexoBadges;
import dev.nexoclient.nexomod.mixin.MinecraftUserAccessor;

/**
 * Makes the game actually use a saved/newly signed-in account. Rebuilds
 * every session-derived field Minecraft normally only sets once at launch
 * (see {@code Minecraft}'s constructor) — not just {@code user} — otherwise
 * things like the chat-signing profile key pair stay bound to whichever
 * account the game actually launched with and start failing with 401s
 * against the previous session's now-mismatched token.
 */
public final class SessionSwap {
	private SessionSwap() {}

	public static void activate(MinecraftAccount account) {
		LauncherAccount.captureIfNeeded();
		User user = new User(account.name(), account.uuid(), account.minecraftAccessToken(), Optional.empty(), Optional.empty());
		if (account.offline()) {
			applyOffline(user);
		} else {
			apply(user);
		}
		// The badge roster registers accounts, not installations, so the one
		// just switched to has to announce itself — otherwise it stays invisible
		// to every other Nexo player until the game is restarted.
		NexoBadges.onAccountChanged();
	}

	/** Switches back to whatever account this game process was actually launched with. */
	public static void restoreLauncherAccount() {
		LauncherAccount.captureIfNeeded();
		LauncherAccount.user().ifPresent(user -> {
			apply(user);
			// Without this the store keeps claiming the previously active stored
			// account, and everything that displays "current account" lies.
			AccountStore.get().markActive(user.getProfileId());
			NexoBadges.onAccountChanged();
		});
	}

	private static void apply(User user) {
		Minecraft mc = Minecraft.getInstance();
		MinecraftUserAccessor accessor = (MinecraftUserAccessor) (Object) mc;

		accessor.nexomod$setUser(user);

		accessor.nexomod$setProfileFuture(CompletableFuture.supplyAsync(
				() -> mc.services().sessionService().fetchProfile(user.getProfileId(), true), Util.nonCriticalIoPool()));

		// A fresh service is equivalent to the one built at launch (it's a stateless
		// HTTP client factory keyed only by the access token passed to each call) —
		// no need to capture the original instance via a constructor-wrapping mixin.
//#if >=26.4
		MinecraftServicesDiscoveryService discovery = MinecraftServicesDiscoveryService.create(mc.getProxy(), true, net.minecraft.SharedConstants.getCurrentVersion().id());
//#elseif >=26.3
		MinecraftServicesDiscoveryService discovery = MinecraftServicesDiscoveryService.create(mc.getProxy(), true);
//#else
		YggdrasilAuthenticationService discovery = new YggdrasilAuthenticationService(mc.getProxy());
//#endif
		UserApiService userApiService = discovery.createUserApiService(user.getAccessToken());
		accessor.nexomod$setUserApiService(userApiService);

		CompletableFuture<UserApiService.UserProperties> properties = CompletableFuture.supplyAsync(() -> {
			try {
				return userApiService.fetchProperties();
			} catch (AuthenticationException e) {
				NexoMod.LOGGER.error("Failed to fetch user properties after account switch", e);
				return UserApiService.OFFLINE_PROPERTIES;
			}
		}, Util.nonCriticalIoPool());
		accessor.nexomod$setUserPropertiesFuture(properties);

		accessor.nexomod$setProfileKeyPairManager(
				ProfileKeyPairManager.create(userApiService, user, mc.gameDirectory.toPath()));
		rebuildSocial(mc, discovery, userApiService, user, properties);

		NexoMod.LOGGER.info("Minecraft session for {} ({}) has been applied", user.getName(), user.getProfileId());
	}

	/** Mirrors Minecraft's own constructor branching for offline-developer-mode — no network calls for an invalid token. */
	private static void applyOffline(User user) {
		MinecraftUserAccessor accessor = (MinecraftUserAccessor) (Object) Minecraft.getInstance();

		accessor.nexomod$setUser(user);
		accessor.nexomod$setProfileFuture(CompletableFuture.completedFuture(null));
		accessor.nexomod$setUserApiService(UserApiService.OFFLINE);
		CompletableFuture<UserApiService.UserProperties> properties = CompletableFuture.completedFuture(UserApiService.OFFLINE_PROPERTIES);
		accessor.nexomod$setUserPropertiesFuture(properties);
		accessor.nexomod$setProfileKeyPairManager(ProfileKeyPairManager.EMPTY_KEY_MANAGER);
		Minecraft mc = Minecraft.getInstance();
//#if >=26.4
		rebuildSocial(mc, MinecraftServicesDiscoveryService.createOffline(mc.getProxy(), net.minecraft.SharedConstants.getCurrentVersion().id()), UserApiService.OFFLINE, user, properties);
//#elseif >=26.3
		rebuildSocial(mc, MinecraftServicesDiscoveryService.createOffline(mc.getProxy()), UserApiService.OFFLINE, user, properties);
//#else
		rebuildSocial(mc, YggdrasilAuthenticationService.createOffline(mc.getProxy()), UserApiService.OFFLINE, user, properties);
//#endif

		NexoMod.LOGGER.info("Offline session for {} has been applied", user.getName());
	}

	/**
	 * Friends (26.3) and the block list live in objects built once from the
	 * launch session. The old account is signed out of presence first, so its
	 * friends don't keep seeing it online, and its poller is closed so two
	 * accounts never poll at once. The new objects wait for the account's
	 * properties: {@code PlayerSocialManager}'s constructor reads them (via
	 * {@code friendsEnabled()}), which would otherwise block the render thread
	 * on that fetch. Like Minecraft's constructor, the poller only starts for
	 * an account that has the friend list enabled.
	 */
	private static final java.util.concurrent.atomic.AtomicInteger SOCIAL_GENERATION = new java.util.concurrent.atomic.AtomicInteger();

//#if >=26.3
	private static void rebuildSocial(Minecraft mc, MinecraftServicesDiscoveryService discovery,
//#else
	private static void rebuildSocial(Minecraft mc, YggdrasilAuthenticationService discovery,
//#endif
			UserApiService userApiService, User user, CompletableFuture<?> properties) {
		MinecraftUserAccessor accessor = (MinecraftUserAccessor) (Object) mc;
//#if >=26.3
		var oldPresence = mc.getPlayerSocialManager().getPresenceHandler();
		Util.nonCriticalIoPool().execute(oldPresence::sendOfflinePresence);
//#endif
//#if >=26.2
		accessor.nexomod$getRemoteFriendListUpdateHandler().close();
//#endif
		int generation = SOCIAL_GENERATION.incrementAndGet();
		properties.thenRunAsync(() -> {
			// A later switch already replaced this one.
			if (generation != SOCIAL_GENERATION.get()) {
				return;
			}
//#if >=26.2
			var friends = discovery.createFriendsService(user.getAccessToken());
			RemoteFriendListUpdateHandler handler = new RemoteFriendListUpdateHandler(friends, mc);
			PlayerSocialManager manager = new PlayerSocialManager(mc, userApiService, friends, handler);
			accessor.nexomod$setRemoteFriendListUpdateHandler(handler);
			accessor.nexomod$setPlayerSocialManager(manager);
			if (manager.isFriendListEnabled()) {
				handler.start();
			}
//#else
			// 26.1 has no friend list: only the block list is bound to the account.
			accessor.nexomod$setPlayerSocialManager(new PlayerSocialManager(mc, userApiService));
//#endif
		}, mc);
	}
}
