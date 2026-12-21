package dev.nexoclient.nexomod.hud;

import java.util.List;
import java.util.Optional;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.rendering.v1.ClientTooltipComponentCallback;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.inventory.tooltip.TooltipComponent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.ShulkerBoxBlock;

import dev.nexoclient.nexomod.screen.NexoConfig;

/**
 * A shulker box's contents as a 9x3 grid in its tooltip, the way a bundle shows
 * its items, instead of vanilla's "first five names and N more".
 *
 * <p>Only reads what the client already holds: the {@code CONTAINER} component
 * is part of the item the server sent, so this shows nothing the vanilla
 * tooltip's own text lines don't already expose, only laid out. The two halves
 * are Minecraft's own split: {@link Contents} is the data the stack hands over
 * ({@code ItemStack#getTooltipImage}, supplied by {@code ShulkerTooltipMixin}),
 * and {@link View} is the client-side drawing Fabric's callback maps it to.
 */
public final class NexoShulkerPreview {
	private static final int COLUMNS = 9;
	private static final int ROWS = 3;
	private static final int SLOT = 18;

	/** The shulker's slots in order, empty ones included, so positions in the grid are the real ones. */
	public record Contents(List<ItemStack> slots) implements TooltipComponent {
	}

	private NexoShulkerPreview() {
	}

	// Ctrl pins the grid where it is so the items in it can be hovered. One pin at a time;
	// cleared whenever a screen opens, so it can't outlive the screen it was made on.
	private static ItemStack pinned = ItemStack.EMPTY;
	private static int pinX, pinY;
	private static int lastMx, lastMy;
	// Pinned panel: tooltip background, title, a frame in the box's dye colour around the grid, a hint line.
	private static final int OUT = 5;
	private static final int FP = 5;
	private static final int TITLE_H = 12;
	private static final int PANEL_W = COLUMNS * SLOT + 2 * FP + 2 * OUT;
	private static final int PANEL_H = OUT + TITLE_H + 2 + ROWS * SLOT + 2 * FP + 4 + 10 + OUT;

	/** Hover summary: the first item with the total count of items inside, drawn in a slot in the dye colour. */
	public record Summary(ItemStack first, int total, int rgb) implements TooltipComponent {
	}

	private static int shade(int rgb, float f) {
		int r = (int) (((rgb >> 16) & 0xFF) * f);
		int g = (int) (((rgb >> 8) & 0xFF) * f);
		int b = (int) ((rgb & 0xFF) * f);
		return 0xFF000000 | (r << 16) | (g << 8) | b;
	}

	private static long stackCount(ItemStack stack) {
		return contentsOf(stack).map(c -> ((Contents) c).slots().stream().filter(s -> !s.isEmpty()).count()).orElse(0L);
	}

	/** The lines that replace vanilla's list of contents while the summary shows. */
	public static void addLines(ItemStack stack, java.util.function.Consumer<net.minecraft.network.chat.Component> lines) {
		lines.accept(net.minecraft.network.chat.Component.translatable("nexomod.shulker.stacks", stackCount(stack))
				.withStyle(net.minecraft.ChatFormatting.GRAY));
		lines.accept(net.minecraft.network.chat.Component.translatable("nexomod.shulker.hintPin", pinKeyName())
				.withStyle(net.minecraft.ChatFormatting.GOLD));
	}

	private static boolean armed = true;

	/** Ctrl, or Alt when the ShulkerBoxTooltip mod is installed (its lock key is Ctrl and the two would fight). */
	private static final boolean USE_ALT = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("shulkerboxtooltip");

	public static String pinKeyName() {
		return USE_ALT ? "Alt" : "Ctrl";
	}

	private static boolean pinKeyDown() {
		return USE_ALT
				? InputConstants.isKeyDown(InputConstants.KEY_LALT) || InputConstants.isKeyDown(InputConstants.KEY_RALT)
				: InputConstants.isKeyDown(InputConstants.KEY_LCONTROL) || InputConstants.isKeyDown(InputConstants.KEY_RCONTROL);
	}

	/** True while the pinned panel is under the mouse, so the screen's own tooltip should stay quiet. */
	public static boolean mouseOverPin() {
		return !pinned.isEmpty() && inPanel(lastMx, lastMy);
	}

	private static boolean inPanel(double mx, double my) {
		return mx >= pinX && mx < pinX + PANEL_W && my >= pinY && my < pinY + PANEL_H;
	}

	/** The shulker's dye colour as ARGB; an undyed box gets vanilla's purple. */
//#if >=26.4
	/** Vanilla's dye texture colours; 26.4 no longer exposes them on {@code DyeColor}. */
	private static int dyeRgb(net.minecraft.world.item.DyeColor c) {
		return switch (c) {
			case WHITE -> 0xF9FFFE; case ORANGE -> 0xF9801D; case MAGENTA -> 0xC74EBD; case LIGHT_BLUE -> 0x3AB3DA;
			case YELLOW -> 0xFED83D; case LIME -> 0x80C71F; case PINK -> 0xF38BAA; case GRAY -> 0x474F52;
			case LIGHT_GRAY -> 0x9D9D97; case CYAN -> 0x169C9C; case PURPLE -> 0x8932B8; case BLUE -> 0x3C44AA;
			case BROWN -> 0x835432; case GREEN -> 0x5E7C16; case RED -> 0xB02E26; case BLACK -> 0x1D1D21;
		};
	}

//#endif
	private static int borderColor(ItemStack stack) {
		if (stack.getItem() instanceof BlockItem b && b.getBlock() instanceof ShulkerBoxBlock box && box.getColor() != null) {
//#if >=26.4
			return 0xFF000000 | dyeRgb(box.getColor());
//#else
			return 0xFF000000 | box.getColor().getTextureDiffuseColor();
//#endif
		}
		return 0xFF956A9E;
	}

	public static void register() {
		net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
			pinned = ItemStack.EMPTY;
			// A key already held as the screen opens (Ctrl is sprint) must be let go once before it counts.
			armed = !pinKeyDown();
			if (!(screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>)) {
				return;
			}
			net.fabricmc.fabric.api.client.screen.v1.ScreenKeyboardEvents.allowKeyPress(screen).register((s, event) -> {
				if (!pinned.isEmpty() && event.key() == InputConstants.KEY_ESCAPE) { // Esc drops the pin first
					pinned = ItemStack.EMPTY;
					return false;
				}
				// Q, number keys, F and the rest would act on the slot hidden under the panel.
				return pinned.isEmpty() || !inPanel(lastMx, lastMy);
			});
			net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseScroll(screen).register((s, mx, my, h2, v) ->
					pinned.isEmpty() || !inPanel(mx, my));
			net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents.allowMouseClick(screen).register((s, click) -> {
				if (pinned.isEmpty()) {
					return true;
				}
				return !inPanel(click.x(), click.y()); // clicks on the grid must not reach the slots underneath
			});
//#if >=26.4
			net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.afterExtract(screen).register((s, graphics) -> {
			final int mx = graphics.mouseX(), my = graphics.mouseY();
			final float dt = graphics.partialTicks();
//#else
			net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.afterExtract(screen).register((s, graphics, mx, my, dt) -> {
//#endif
				lastMx = mx;
				lastMy = my;
				// Polled, not read from key events: 26.x key codes are SDL's, and another mod may eat the event.
				// Hold, not toggle: the panel shows while the key is down and goes when it is released.
				if (!pinKeyDown()) {
					pinned = ItemStack.EMPTY;
					armed = true;
				} else if (pinned.isEmpty() && armed) {
//#if >=26.4
					var widget = ((dev.nexoclient.nexomod.mixin.AbstractContainerScreenAccessor) s).nexomod$getHoveredSlot();
					var slot = widget == null ? null : widget.slot();
//#else
					var slot = ((dev.nexoclient.nexomod.mixin.AbstractContainerScreenAccessor) s).nexomod$getHoveredSlot();
//#endif
					if (slot != null && contentsOf(slot.getItem()).isPresent()) {
						pinned = slot.getItem().copy();
						pinX = Math.max(2, Math.min(mx + 8, s.width - PANEL_W - 2));
						pinY = Math.max(2, Math.min(my + 8, s.height - PANEL_H - 2));
					}
				}
				if (pinned.isEmpty()) {
					return;
				}
				var contents = contentsOf(pinned);
				if (contents.isEmpty() || !(contents.get() instanceof Contents c)) {
					pinned = ItemStack.EMPTY; // setting turned off or box emptied
					return;
				}
				Font font = client.font;
				int rgb = borderColor(pinned) & 0xFFFFFF;
				graphics.fill(pinX, pinY, pinX + PANEL_W, pinY + PANEL_H, 0xF0100010);
				graphics.outline(pinX, pinY, PANEL_W, PANEL_H, 0xFF2A1060);
				graphics.text(font, font.plainSubstrByWidth(pinned.getHoverName().getString(), PANEL_W - 2 * OUT), pinX + OUT, pinY + OUT, 0xFFFFFFFF);
				int frameX = pinX + OUT;
				int frameY = pinY + OUT + TITLE_H + 2;
				int frameW = COLUMNS * SLOT + 2 * FP;
				int frameH = ROWS * SLOT + 2 * FP;
				graphics.fill(frameX, frameY, frameX + frameW, frameY + frameH, shade(rgb, 0.45f));
				graphics.fill(frameX + 1, frameY + 1, frameX + frameW - 1, frameY + frameH - 1, 0xFF000000 | rgb);
				graphics.text(font, net.minecraft.network.chat.Component.translatable("nexomod.shulker.hintClose", pinKeyName())
						.withStyle(net.minecraft.ChatFormatting.GOLD), pinX + OUT, frameY + frameH + 4, 0xFFFFFFFF);
				ItemStack hover = ItemStack.EMPTY;
				for (int i = 0; i < COLUMNS * ROWS; i++) {
					int sx = frameX + FP + (i % COLUMNS) * SLOT;
					int sy = frameY + FP + (i / COLUMNS) * SLOT;
					graphics.fill(sx, sy, sx + SLOT, sy + SLOT, shade(rgb, 0.55f));
					graphics.fill(sx + 1, sy + 1, sx + SLOT - 1, sy + SLOT - 1, shade(rgb, 0.8f));
					boolean over = mx >= sx && mx < sx + SLOT && my >= sy && my < sy + SLOT;
					if (over) {
						graphics.fill(sx + 1, sy + 1, sx + SLOT - 1, sy + SLOT - 1, 0x80FFFFFF);
					}
					if (i < c.slots().size() && !c.slots().get(i).isEmpty()) {
						ItemStack st = c.slots().get(i);
						graphics.item(st, sx + 1, sy + 1);
						graphics.itemDecorations(font, st, sx + 1, sy + 1);
						if (over) {
							hover = st;
						}
					}
				}
				if (!hover.isEmpty()) {
					graphics.setTooltipForNextFrame(font, hover, mx, my);
				}
			});
		});
		// Null for anything that isn't ours: Fabric then asks the next callback.
		ClientTooltipComponentCallback.EVENT.register(data -> data instanceof Summary summary ? new SummaryView(summary) : null);
	}

	/** Whether the mixin should hide vanilla's text lines for this stack too: only when the grid replaces them. */
	public static boolean replacesLines(ItemStack stack) {
		return imageFor(stack).isPresent();
	}

	/** The grid for {@code stack}, or empty when the setting is off, it isn't a shulker box, or it holds nothing. */
	public static Optional<TooltipComponent> imageFor(ItemStack stack) {
		if (!NexoConfig.get().shulkerPreviewEnabled()) {
			return Optional.empty();
		}
		return contentsOf(stack).map(c -> {
			List<ItemStack> slots = ((Contents) c).slots();
			ItemStack first = slots.stream().filter(s -> !s.isEmpty()).findFirst().orElse(ItemStack.EMPTY);
			int total = slots.stream().mapToInt(ItemStack::getCount).sum();
			return new Summary(first, total, borderColor(stack) & 0xFFFFFF);
		});
	}

	/** Same, but ignoring the setting: the Ctrl pin works on its own, the hover grid is the opt-in part. */
	public static Optional<TooltipComponent> contentsOf(ItemStack stack) {
		if (!(stack.getItem() instanceof BlockItem block)
				|| !(block.getBlock() instanceof ShulkerBoxBlock)) {
			return Optional.empty();
		}
		ItemContainerContents held = stack.get(DataComponents.CONTAINER);
		if (held == null) {
			return Optional.empty();
		}
		List<ItemStack> slots = held.itemCopies().toList();
		if (slots.stream().allMatch(ItemStack::isEmpty)) {
			return Optional.empty();
		}
		return Optional.of(new Contents(slots));
	}

	private record SummaryView(Summary summary) implements ClientTooltipComponent {
		@Override
		public int getHeight(Font font) {
			return SLOT + 4;
		}

		@Override
		public int getWidth(Font font) {
			return Math.max(SLOT, font.width(String.valueOf(summary.total())) + 2);
		}

		@Override
		public boolean showTooltipWithItemInHand() {
			return false;
		}

		@Override
		public void extractImage(Font font, int x, int y, int width, int height, GuiGraphicsExtractor graphics) {
			int rgb = summary.rgb();
			graphics.fill(x, y + 2, x + SLOT, y + 2 + SLOT, shade(rgb, 0.55f));
			graphics.fill(x + 1, y + 3, x + SLOT - 1, y + 1 + SLOT, shade(rgb, 0.8f));
			if (!summary.first().isEmpty()) {
				graphics.item(summary.first(), x + 1, y + 3);
				graphics.itemDecorations(font, summary.first(), x + 1, y + 3, String.valueOf(summary.total()));
			}
		}
	}
}
