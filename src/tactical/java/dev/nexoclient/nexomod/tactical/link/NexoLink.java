package dev.nexoclient.nexomod.tactical.link;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.UUID;
import java.util.regex.Pattern;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.NexoMod;
import dev.nexoclient.nexomod.macro.NexoMacroDispatcher;
import dev.nexoclient.nexomod.util.NexoPaths;

/**
 * Lets one running game drive another on the same computer: a macro line {@code @link use} in the
 * window you play in makes every other window in the same group right-click, {@code @link attack}
 * left-clicks, {@code @link slot 3} picks hotbar slot 3 (so {@code slot 3} then {@code use} throws a pearl).
 *
 * <p>Tactical only: it acts for a player, which the light jar never does.
 *
 * <p>Transport is one small append-only file per group in the shared data folder, so it needs no
 * network, no port and no account, and nothing leaves the machine. A window only acts on lines
 * written after it joined, by someone else, in the last few seconds, and only on the three actions
 * above; anything else in the file is ignored. Other programs running as you can write to that
 * folder, as they already can to the game itself.
 *
 * <p>A window that is not focused pauses on some setups; turn off "Pause on lost focus" (F3+P) in the
 * window that should act.
 */
public final class NexoLink {
	private static final Pattern GROUP = Pattern.compile("[A-Za-z0-9_-]{1,32}");
	private static final Pattern ACTION = Pattern.compile("use|attack|slot [1-9]");
	private static final long MAX_AGE_MILLIS = 3000;
	private static final int MAX_QUEUED = 20;
	private static final long MAX_BUS_BYTES = 64 * 1024;

	private static final String ID = UUID.randomUUID().toString().substring(0, 8);
	private static final Deque<String> QUEUE = new ArrayDeque<>();

	private static String group = "";
	private static long offset;
	private static int tick;

	private NexoLink() {
	}

	public static void register() {
		group = loadGroup();
		join(group);
		NexoMacroDispatcher.addInterceptor(NexoLink::intercept);
		ClientTickEvents.END_CLIENT_TICK.register(NexoLink::tick);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> dispatcher.register(ClientCommands.literal("nexolink")
				.executes(ctx -> status(ctx.getSource()))
				.then(ClientCommands.literal("off").executes(ctx -> set(ctx.getSource(), "")))
				.then(ClientCommands.literal("join").then(ClientCommands.argument("group", StringArgumentType.word())
						.executes(ctx -> set(ctx.getSource(), StringArgumentType.getString(ctx, "group")))))));
	}

	private static Path bus() {
		return NexoPaths.sharedDataDir().resolve("link").resolve("g-" + group + ".bus");
	}

	private static Path saved() {
		return FabricLoader.getInstance().getConfigDir().resolve("nexomod-link.txt");
	}

	private static String loadGroup() {
		try {
			String name = Files.readString(saved()).trim();
			return GROUP.matcher(name).matches() ? name : "";
		} catch (IOException e) {
			return "";
		}
	}

	private static int status(FabricClientCommandSource source) {
		source.sendFeedback(Component.literal(group.isEmpty()
				? "Linked windows: off. /nexolink join <group> in each window to link them."
				: "Linked windows: group \"" + group + "\". Use '@link use', '@link attack' or '@link slot 1-9' in a macro.")
				.withStyle(ChatFormatting.GRAY));
		return 1;
	}

	private static int set(FabricClientCommandSource source, String name) {
		if (!name.isEmpty() && !GROUP.matcher(name).matches()) {
			source.sendError(Component.literal("A group name is 1-32 letters, digits, - or _."));
			return 0;
		}
		join(name);
		try {
			Files.writeString(saved(), name);
		} catch (IOException e) {
			NexoMod.LOGGER.warn("[nexomod] Could not save the link group: {}", e.toString());
		}
		return status(source);
	}

	/** Starts listening at the end of the group's file, so nothing sent earlier is replayed. */
	private static void join(String name) {
		group = name;
		QUEUE.clear();
		offset = 0;
		if (group.isEmpty()) {
			return;
		}
		try {
			Files.createDirectories(bus().getParent());
			offset = Files.exists(bus()) ? Files.size(bus()) : 0;
		} catch (IOException e) {
			NexoMod.LOGGER.warn("[nexomod] Could not open the link file: {}", e.toString());
		}
	}

	/** A macro line starting {@code @link }: sent to the other windows instead of chat. */
	private static boolean intercept(String line) {
		// Any "@link" line is ours, so a typo never goes to the server as chat.
		if (!line.regionMatches(true, 0, "@link", 0, 5)) {
			return false;
		}
		Minecraft mc = Minecraft.getInstance();
		String action = line.substring(5).trim().toLowerCase(java.util.Locale.ROOT);
		if (group.isEmpty()) {
			message(mc, "Not linked. Run /nexolink join <group> in each window first.");
		} else if (!ACTION.matcher(action).matches()) {
			message(mc, "Unknown link action. Use use, attack or slot 1-9.");
		} else {
			try {
				Files.createDirectories(bus().getParent());
				if (Files.exists(bus()) && Files.size(bus()) > MAX_BUS_BYTES) {
					Files.delete(bus()); // readers notice the file shrank or vanished and start over
				}
				Files.writeString(bus(), ID + "|" + System.currentTimeMillis() + "|" + action + "\n",
						StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
			} catch (IOException e) {
				NexoMod.LOGGER.warn("[nexomod] Could not write to the link file: {}", e.toString());
				message(mc, "Could not write to the link file.");
			}
		}
		return true;
	}

	private static void message(Minecraft mc, String text) {
		if (mc.player != null) {
			mc.player.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.GRAY));
		}
	}

	private static void tick(Minecraft mc) {
		if (group.isEmpty() || mc.player == null) {
			return;
		}
		if (++tick % 2 == 0) {
			read();
		}
		// A window with a screen open (pause menu, chat, inventory) does not act: the click would land on the menu.
		if (mc.gui.screen() != null) {
			QUEUE.clear();
			return;
		}
		String action = QUEUE.poll();
		if (action != null) {
			run(mc, action);
		}
	}

	private static void read() {
		try (SeekableByteChannel in = Files.newByteChannel(bus(), StandardOpenOption.READ)) {
			long size = in.size();
			if (size < offset) {
				offset = 0;
			}
			if (size == offset) {
				return;
			}
			ByteBuffer buffer = ByteBuffer.allocate((int) Math.min(size - offset, 8192));
			in.position(offset);
			int read = in.read(buffer);
			if (read <= 0) {
				return;
			}
			byte[] raw = buffer.array();
			int end = -1;
			for (int i = read - 1; i >= 0; i--) {
				if (raw[i] == '\n') {
					end = i;
					break;
				}
			}
			if (end < 0) {
				if (read < buffer.capacity()) {
					return; // half a line: wait for the rest
				}
				offset += read; // a line far longer than any valid one: skip it
				return;
			}
			offset += end + 1;
			String text = new String(raw, 0, end, StandardCharsets.UTF_8);
			long now = System.currentTimeMillis();
			for (String line : text.split("\n")) {
				String[] parts = line.split("\\|", 3);
				if (parts.length != 3 || parts[0].equals(ID) || !ACTION.matcher(parts[2]).matches()) {
					continue;
				}
				try {
					long sent = Long.parseLong(parts[1]);
					if (now - sent <= MAX_AGE_MILLIS && sent <= now + 1000 && QUEUE.size() < MAX_QUEUED) {
						QUEUE.add(parts[2]);
					}
				} catch (NumberFormatException ignored) {
					// not one of ours
				}
			}
		} catch (java.nio.file.NoSuchFileException e) {
			offset = 0;
		} catch (IOException ignored) {
			// another window is writing it: try again next time
		}
	}

	private static void run(Minecraft mc, String action) {
		switch (action) {
			case "use" -> click(mc.options.keyUse);
			case "attack" -> click(mc.options.keyAttack);
			default -> mc.player.getInventory().setSelectedSlot(Integer.parseInt(action.substring(5)) - 1);
		}
	}

	private static void click(KeyMapping mapping) {
		if (!mapping.isUnbound()) {
			InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(mapping);
			KeyMapping.click(key);
		}
	}
}
