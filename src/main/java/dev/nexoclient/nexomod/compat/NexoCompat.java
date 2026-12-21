package dev.nexoclient.nexomod.compat;

import java.util.function.Predicate;

import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;

/**
 * The one place where a Minecraft call that changed between the versions we build for is spelled
 * both ways. Call sites use these instead of their own {@code //#if}; the next break touches this file.
 * What stays at the call sites is only what cannot be wrapped: the signatures of overridden methods.
 */
public final class NexoCompat {
	/** Overlays that draw through gizmos, which only exist from 1.21.11; below that they are inert and hidden. */
	private static final java.util.Set<String> GIZMO_ONLY = java.util.Set.of("damageNumbers", "chunkBorder", "tntTimer",
			"lightOverlay", "oreHighlight", "trajectory", "bedrockHoles");

	/** True when {@code keyOrId} (a lang key or module id, matched by its last segment) names an overlay this build cannot draw. */
	public static boolean inert(String keyOrId) {
//#if >=1.21.11
		return false;
//#else
		return keyOrId != null && GIZMO_ONLY.contains(keyOrId.substring(keyOrId.lastIndexOf('.') + 1));
//#endif
	}

	private NexoCompat() {
	}

	/** Hovered by the mouse or focused by the keyboard. */
	public static boolean hot(AbstractWidget widget) {
//#if >=26.4
		return widget.isHovered() || widget.isFocused();
//#else
		return widget.isHoveredOrFocused();
//#endif
	}

	public static void setVisible(AbstractWidget widget, boolean visible) {
//#if >=26.4
		widget.setVisible(visible);
//#else
		widget.visible = visible;
//#endif
	}

	/** The UI sounds we play. The constants' type differs per version, so call sites name one, not the constant. */
	public enum UiSound {
		UI_BUTTON_CLICK, NOTE_BLOCK_PLING, NOTE_BLOCK_BELL, AMETHYST_BLOCK_CHIME
	}

	/** A UI sound at full volume. */
	public static SimpleSoundInstance uiSound(UiSound sound, float pitch) {
		Holder<SoundEvent> event = switch (sound) {
			case UI_BUTTON_CLICK -> SoundEvents.UI_BUTTON_CLICK;
			case NOTE_BLOCK_PLING -> SoundEvents.NOTE_BLOCK_PLING;
			case NOTE_BLOCK_BELL -> SoundEvents.NOTE_BLOCK_BELL;
			case AMETHYST_BLOCK_CHIME -> Holder.direct(SoundEvents.AMETHYST_BLOCK_CHIME);
		};
//#if >=26.4
		return SimpleSoundInstance.forUI(event, pitch, 1.0F);
//#else
		return SimpleSoundInstance.forUI(event, pitch);
//#endif
	}

	/** For {@code .requires(...)}: operators and singleplayer owners (game master level). */
	public static Predicate<CommandSourceStack> gamemaster() {
//#if >=26.4
		return Commands.hasPermission(new net.minecraft.server.permissions.PermissionCheck.Require(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER));
//#else
		return Commands.hasPermission(Commands.LEVEL_GAMEMASTERS);
//#endif
	}

	@FunctionalInterface
	public interface ExtractHook {
		void draw(Screen screen, GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick);
	}

	/** Runs after the screen has drawn, with the mouse position and partial tick on every version. */
	public static void afterExtract(Screen screen, ExtractHook hook) {
//#if >=26.4
		ScreenEvents.afterExtract(screen).register((s, graphics) -> hook.draw(s, graphics, graphics.mouseX(), graphics.mouseY(), graphics.partialTicks()));
//#elseif >=26.1
		ScreenEvents.afterExtract(screen).register(hook::draw);
//#else
		ScreenEvents.afterRender(screen).register(hook::draw);
//#endif
	}

	/** The keyboard key type: {@code KEYBOARD} from 26.3, {@code KEYSYM} before. */
	public static final com.mojang.blaze3d.platform.InputConstants.Type KEYBOARD =
//#if >=26.3
			com.mojang.blaze3d.platform.InputConstants.Type.KEYBOARD;
//#else
			com.mojang.blaze3d.platform.InputConstants.Type.KEYSYM;
//#endif

	/** Whether a key is held right now. */
	public static boolean isKeyDown(int key) {
//#if >=26.3
		return com.mojang.blaze3d.platform.InputConstants.isKeyDown(key);
//#else
		return com.mojang.blaze3d.platform.InputConstants.isKeyDown(net.minecraft.client.Minecraft.getInstance().getWindow(), key);
//#endif
	}

	/** Turns the pose half way round (yaw 180). */
	public static void rotateYaw180(com.mojang.blaze3d.vertex.PoseStack poseStack) {
//#if >=26.3
		poseStack.rotateDegrees(com.mojang.math.Axis.YP, 180F);
//#else
		poseStack.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180F));
//#endif
	}

	/** Copies of the stacks in a container component, empty slots included. */
	public static java.util.stream.Stream<net.minecraft.world.item.ItemStack> itemCopies(net.minecraft.world.item.component.ItemContainerContents contents) {
//#if >=26.3
		return contents.itemCopies();
//#elseif >=26.1
		return contents.allItemsCopyStream();
//#else
		return contents.stream().map(net.minecraft.world.item.ItemStack::copy);
//#endif
	}

	public static void openUri(java.net.URI uri) {
//#if >=26.3
		com.mojang.blaze3d.Blaze3D.openUri(uri);
//#else
		net.minecraft.util.Util.getPlatform().openUri(uri);
//#endif
	}

	/** Draws a posed model with a skin texture in the GUI. */
//#if >=26.2
	public static void skin(GuiGraphicsExtractor graphics, net.minecraft.client.model.Model.Simple model,
//#else
	public static void skin(GuiGraphicsExtractor graphics, net.minecraft.client.model.player.PlayerModel model,
//#endif
			net.minecraft.resources.Identifier texture, float scale, float rotX, float rotY, float yOffset,
			int x0, int y0, int x1, int y1) {
		graphics.skin(model, texture, scale, rotX, rotY, yOffset, x0, y0, x1, y1);
	}

//#if <26.2
	private static final String[] PLAYER_PARTS = {"head", "hat", "body", "right_arm", "left_arm", "right_leg", "left_leg",
			"ear", "cloak", "left_sleeve", "right_sleeve", "left_pants", "right_pants", "jacket"};

	/**
	 * Before 26.2 vanilla's GUI draw only takes a {@code PlayerModel}, so the hand-baked player and cape
	 * models are wrapped in one (source written for 26.2+ says {@code new Model.Simple(root, ...)}; the
	 * build rewrites it to this). A cape root has no limbs: it goes into a player's body slot with every
	 * other part hidden.
	 */
	public static net.minecraft.client.model.player.PlayerModel legacyModel(net.minecraft.client.model.geom.ModelPart root) {
		if (!(root.hasChild("body") && root.getChild("body").hasChild("cape"))) {
			return new net.minecraft.client.model.player.PlayerModel(root, false);
		}
		net.minecraft.client.model.geom.ModelPart base = Minecraft.getInstance().getEntityModels()
				.bakeLayer(net.minecraft.client.model.geom.ModelLayers.PLAYER);
		java.util.Map<String, net.minecraft.client.model.geom.ModelPart> children = new java.util.HashMap<>();
		for (String name : PLAYER_PARTS) {
			if (base.hasChild(name)) {
				net.minecraft.client.model.geom.ModelPart part = base.getChild(name);
				part.visible = false;
				children.put(name, part);
			}
		}
		net.minecraft.client.model.geom.ModelPart capeBody = root.getChild("body");
		java.util.Map<String, net.minecraft.client.model.geom.ModelPart> bodyChildren = new java.util.HashMap<>();
		bodyChildren.put("cape", capeBody.getChild("cape"));
		if (base.getChild("body").hasChild("jacket")) {
			net.minecraft.client.model.geom.ModelPart jacket = base.getChild("body").getChild("jacket");
			jacket.visible = false;
			bodyChildren.put("jacket", jacket);
		}
		children.put("body", new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), bodyChildren));
		return new net.minecraft.client.model.player.PlayerModel(
				new net.minecraft.client.model.geom.ModelPart(java.util.List.of(), children), false);
	}
//#endif
}
