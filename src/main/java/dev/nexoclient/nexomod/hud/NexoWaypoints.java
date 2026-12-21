package dev.nexoclient.nexomod.hud;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import dev.nexoclient.nexomod.NexoMod;
import dev.nexoclient.nexomod.coords.CoordObfuscator;
import dev.nexoclient.nexomod.screen.NexoConfig;

/**
 * Named points in the world, drawn as a marker with a name and a distance where
 * they lie in your view, or pinned to the screen edge pointing the way when they
 * don't.
 *
 * <p>Purely local: a waypoint is a name and three numbers in
 * {@code nexomod-waypoints.json}, filed under the server address (or the
 * singleplayer world's name) and the dimension, so the same coordinates in the
 * Nether don't show up in the Overworld. Nothing is sent anywhere and nothing
 * is read from the server beyond your own position. Made with
 * {@code /waypoint add <name> [x y z]} or the (unbound) "Add Waypoint Here" key.
 *
 * <h2>Projection</h2>
 *
 * <p>The HUD has no world-to-screen matrix to hand, so the marker is projected
 * by hand from the player's own view: the offset to the waypoint is split into
 * the view's right, up and forward axes, and divided by the forward distance
 * and the half-field-of-view tangent. It uses the FOV <em>setting</em>, so
 * sprint and potion FOV changes make the marker drift a little toward the edge
 * while they last; it is a pointer, not an overlay on the exact block.
 */
public final class NexoWaypoints implements HudElement {
	private static final Logger LOGGER = LoggerFactory.getLogger("nexomod/waypoints");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type LIST_TYPE = new TypeToken<List<Waypoint>>() {
	}.getType();
	private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("nexomod-waypoints.json");
	private static final Identifier ID = Identifier.fromNamespaceAndPath(NexoMod.MOD_ID, "waypoints");

	/** Per world and dimension, so a long list can't make the HUD loop or the file grow without bound. */
	private static final int MAX_PER_SCOPE = 64;
	private static final int MAX_NAME = 32;
	private static final int EDGE = 14;
	private static final int[] PALETTE = {0xFF55FFFF, 0xFFFF5555, 0xFF55FF55, 0xFFFFFF55, 0xFFFF55FF, 0xFFFFAA00};

	/** One saved point. Public fields because Gson reads and writes them directly. */
	public static final class Waypoint {
		public String world;
		public String dimension;
		public String name;
		public int x;
		public int y;
		public int z;
		public int color;
	}

	private static List<Waypoint> all;
	private static KeyMapping addKey;

	private NexoWaypoints() {
	}

	public static void register() {
		addKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.nexomod.waypointAdd",
				dev.nexoclient.nexomod.compat.NexoCompat.KEYBOARD, InputConstants.UNKNOWN.getValue(), KeyMapping.Category.MISC));
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (addKey.consumeClick()) {
				Minecraft mc = Minecraft.getInstance();
				if (mc.player != null && mc.gui.screen() == null) {
					String result = addHere(null);
					mc.player.sendOverlayMessage(Component.literal(result));
				}
			}
		});
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> dispatcher.register(ClientCommands.literal("waypoint")
				.then(ClientCommands.literal("add")
						.then(ClientCommands.argument("name", StringArgumentType.word())
								.executes(ctx -> say(ctx.getSource(), addHere(StringArgumentType.getString(ctx, "name"))))
								.then(ClientCommands.argument("x", IntegerArgumentType.integer())
										.then(ClientCommands.argument("y", IntegerArgumentType.integer())
												.then(ClientCommands.argument("z", IntegerArgumentType.integer())
														.executes(ctx -> say(ctx.getSource(), add(
																StringArgumentType.getString(ctx, "name"),
																IntegerArgumentType.getInteger(ctx, "x"),
																IntegerArgumentType.getInteger(ctx, "y"),
																IntegerArgumentType.getInteger(ctx, "z")))))))))
				.then(ClientCommands.literal("remove")
						.then(ClientCommands.argument("name", StringArgumentType.word())
								.executes(ctx -> say(ctx.getSource(), remove(StringArgumentType.getString(ctx, "name"))))))
				.then(ClientCommands.literal("list").executes(ctx -> list(ctx.getSource())))
				.then(ClientCommands.literal("clear").executes(ctx -> say(ctx.getSource(), clear())))));
		HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR, ID, new NexoWaypoints());
	}

	// ------------------------------------------------------------------
	// Storage
	// ------------------------------------------------------------------

	private static List<Waypoint> all() {
		if (all == null) {
			all = new ArrayList<>();
			if (Files.exists(PATH)) {
				try {
					List<Waypoint> loaded = GSON.fromJson(Files.readString(PATH, StandardCharsets.UTF_8), LIST_TYPE);
					if (loaded != null) {
						// A hand-edited or half-written entry must not be able to crash the HUD.
						for (Waypoint w : loaded) {
							if (w != null && w.world != null && w.dimension != null && w.name != null) {
								all.add(w);
							}
						}
					}
				} catch (IOException | RuntimeException e) {
					LOGGER.warn("Failed to read {}, starting with no waypoints", PATH, e);
					keepUnreadable();
				}
			}
		}
		return all;
	}

	/**
	 * Sets an unreadable file aside before anything is saved, so the next
	 * {@code /waypoint add} can't overwrite it with a near-empty list.
	 */
	private static void keepUnreadable() {
		try {
			Files.move(PATH, PATH.resolveSibling(PATH.getFileName() + ".bad-" + System.currentTimeMillis()));
		} catch (IOException e) {
			LOGGER.warn("Could not set the unreadable waypoints file aside", e);
		}
	}

	private static void save() {
		try {
			Files.createDirectories(PATH.getParent());
			// Written beside the file and moved over it, so a crash mid-write can't
			// leave half a list behind.
			Path temp = PATH.resolveSibling(PATH.getFileName() + ".tmp");
			Files.writeString(temp, GSON.toJson(all(), LIST_TYPE), StandardCharsets.UTF_8);
			try {
				Files.move(temp, PATH, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			} catch (java.nio.file.AtomicMoveNotSupportedException e) {
				Files.move(temp, PATH, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			LOGGER.warn("Failed to save {}", PATH, e);
		}
	}

	/** The server address or singleplayer world these waypoints belong to, or null when there is neither. */
	private static String worldKey(Minecraft client) {
		if (client.getCurrentServer() != null) {
			// "host" and "host:25565" are the same server.
			return "server:" + client.getCurrentServer().ip.toLowerCase(Locale.ROOT).replaceFirst(":25565$", "");
		}
		if (client.getSingleplayerServer() != null) {
			return "world:" + client.getSingleplayerServer().getWorldData().getLevelName();
		}
		return null;
	}

	private static List<Waypoint> inScope(Minecraft client) {
		String world = worldKey(client);
		if (world == null || client.level == null) {
			return List.of();
		}
		String dimension = client.level.dimension().identifier().toString();
		List<Waypoint> here = new ArrayList<>();
		for (Waypoint w : all()) {
			if (w.world.equals(world) && w.dimension.equals(dimension)) {
				here.add(w);
			}
		}
		return here;
	}

	// ------------------------------------------------------------------
	// Commands
	// ------------------------------------------------------------------

	private static int say(FabricClientCommandSource source, String message) {
		source.sendFeedback(Component.literal(message).withStyle(ChatFormatting.GRAY));
		return 1;
	}

	/** Adds a waypoint at the player's feet; {@code name} may be null for "Waypoint N". Returns what to tell the player. */
	private static String addHere(String name) {
		Minecraft client = Minecraft.getInstance();
		if (client.player == null) {
			return "Not in a world.";
		}
		String label = name;
		if (label == null) {
			// Removing "Waypoint1" must not make the next default "Waypoint2" collide with the one left.
			int n = inScope(client).size() + 1;
			while (nameTaken(client, "Waypoint" + n)) {
				n++;
			}
			label = "Waypoint" + n;
		}
		return add(label, client.player.getBlockX(), client.player.getBlockY(), client.player.getBlockZ());
	}

	private static boolean nameTaken(Minecraft client, String name) {
		for (Waypoint w : inScope(client)) {
			if (w.name.equalsIgnoreCase(name)) {
				return true;
			}
		}
		return false;
	}

	/** The coordinates as text, or nothing while position obscuring is on: chat is archived and can be streamed. */
	private static String coords(int x, int y, int z) {
		return CoordObfuscator.active() ? "" : x + " " + y + " " + z;
	}

	private static String add(String rawName, int x, int y, int z) {
		Minecraft client = Minecraft.getInstance();
		String world = worldKey(client);
		if (world == null || client.level == null) {
			return "Waypoints need a server or a singleplayer world.";
		}
		String name = rawName.strip();
		if (name.isEmpty() || name.length() > MAX_NAME || name.chars().anyMatch(Character::isISOControl)) {
			return "A waypoint name is 1 to " + MAX_NAME + " characters.";
		}
		List<Waypoint> here = inScope(client);
		if (here.size() >= MAX_PER_SCOPE) {
			return "That's " + MAX_PER_SCOPE + " waypoints here already; remove one first.";
		}
		for (Waypoint w : here) {
			if (w.name.equalsIgnoreCase(name)) {
				return "A waypoint called " + w.name + " already exists here.";
			}
		}
		Waypoint w = new Waypoint();
		w.world = world;
		w.dimension = client.level.dimension().identifier().toString();
		w.name = name;
		w.x = x;
		w.y = y;
		w.z = z;
		w.color = PALETTE[here.size() % PALETTE.length];
		all().add(w);
		save();
		return CoordObfuscator.active() ? "Added " + name + "." : "Added " + name + " at " + coords(x, y, z) + ".";
	}

	private static String remove(String name) {
		for (Waypoint w : inScope(Minecraft.getInstance())) {
			if (w.name.equalsIgnoreCase(name)) {
				all().remove(w);
				save();
				return "Removed " + w.name + ".";
			}
		}
		return "No waypoint called " + name + " here.";
	}

	private static String clear() {
		List<Waypoint> here = inScope(Minecraft.getInstance());
		if (here.isEmpty()) {
			return "No waypoints here.";
		}
		all().removeAll(here);
		save();
		return "Removed " + here.size() + " waypoint" + (here.size() == 1 ? "" : "s") + ".";
	}

	private static int list(FabricClientCommandSource source) {
		Minecraft client = Minecraft.getInstance();
		List<Waypoint> here = inScope(client);
		if (here.isEmpty()) {
			return say(source, "No waypoints here. /waypoint add <name> [x y z] makes one.");
		}
		for (Waypoint w : here) {
			double distance = client.player == null ? 0 : Math.sqrt(client.player.distanceToSqr(w.x + 0.5, w.y + 0.5, w.z + 0.5));
			source.sendFeedback(Component.literal(w.name + "  " + coords(w.x, w.y, w.z) + "  (" + Math.round(distance) + " m)")
					.withStyle(style -> style.withColor(w.color & 0xFFFFFF)));
		}
		return here.size();
	}

	// ------------------------------------------------------------------
	// Drawing
	// ------------------------------------------------------------------

	@Override
//#if >=26.4
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		final DeltaTracker delta = graphics.deltaTracker();
//#else
	public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker delta) {
//#endif
		Minecraft client = Minecraft.getInstance();
		if (!NexoConfig.get().waypointsEnabled() || NexoHudVisibility.hidden() || client.player == null
				|| client.level == null || client.gui.hud.isHidden() || !client.options.getCameraType().isFirstPerson()) {
			// Third person draws the camera elsewhere than the eye this projects from.
			return;
		}
		List<Waypoint> here = inScope(client);
		if (here.isEmpty()) {
			return;
		}

		float partial = delta.getGameTimeDeltaPartialTick(false);
		Vec3 eye = client.player.getEyePosition(partial);
		double yaw = Math.toRadians(client.player.getViewYRot(partial));
		double pitch = Math.toRadians(client.player.getViewXRot(partial));
		double fov = Math.toRadians(client.options.fov().get());
		int width = graphics.guiWidth();
		int height = graphics.guiHeight();

		for (Waypoint w : here) {
			double dx = w.x + 0.5 - eye.x;
			double dy = w.y + 0.5 - eye.y;
			double dz = w.z + 0.5 - eye.z;
			double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
			NexoWaypointMath.Point at = NexoWaypointMath.project(dx, dy, dz, yaw, pitch, fov, width, height, EDGE);
			double sx = at.x();
			double sy = at.y();

			int px = (int) Math.round(sx);
			int py = (int) Math.round(sy);
			// A hand-edited colour with no alpha would otherwise draw invisibly.
			int color = w.color | 0xFF000000;
			diamond(graphics, px, py, color);
			String meters = distance >= 1000 ? String.format(Locale.ROOT, "%.1f km", distance / 1000) : Math.round(distance) + " m";
			var font = client.font;
			int labelW = Math.max(font.width(w.name), font.width(meters));
			int tx = Math.clamp(px - labelW / 2, 1, Math.max(1, width - labelW - 1));
			int ty = Math.clamp(py + 6, 1, Math.max(1, height - font.lineHeight * 2 - 1));
			graphics.text(font, w.name, tx, ty, color);
			graphics.text(font, meters, tx, ty + font.lineHeight, 0xFFAAAAAA);
		}
	}

	private static void diamond(GuiGraphicsExtractor graphics, int cx, int cy, int color) {
		for (int dy = -3; dy <= 3; dy++) {
			int half = 3 - Math.abs(dy);
			graphics.fill(cx - half, cy + dy, cx + half + 1, cy + dy + 1, color);
		}
	}
}
