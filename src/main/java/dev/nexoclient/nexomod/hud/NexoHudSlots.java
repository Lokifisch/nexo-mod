package dev.nexoclient.nexomod.hud;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

import org.joml.Matrix3x2fStack;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.network.chat.Component;

/**
 * HUD pieces that draw at coordinates they compute themselves, made movable in
 * the layout editor without touching how they compute them.
 *
 * <p>A slot is registered with the spot the piece draws at on its own (its
 * {@link NexoVanillaHud.Anchor}) and a representative size. {@link #wrap} puts a
 * matrix under the piece that carries it from there to the saved position, the
 * same trick {@code NexoVanillaHud} uses for vanilla's elements. So the piece
 * keeps its own layout code, and anything it draws, whatever the size, moves
 * with it.
 *
 * <p>Keyed by string rather than by {@link NexoHudLayout.Element} so the
 * Tactical jar can register its own pieces without the Legit jar's enum naming
 * them. The Tactical initialiser calls {@link #register}; {@code src/main}
 * never sees those keys.
 *
 * <p>The size is a handle for the editor, not an outline: it only has to be
 * big enough to grab. The <em>anchor</em> is what has to be right: a piece is
 * drawn at where it naturally draws plus (saved position minus anchor), and the
 * handle sits at the saved position, so an anchor that is off from where the
 * piece really draws leaves the handle off its piece by that much, for good.
 * Pieces that move themselves (status bars, which shift for absorption rows or
 * a mount) therefore only have approximate anchors.
 */
public final class NexoHudSlots {
	private static final List<Slot> SLOTS = new CopyOnWriteArrayList<>();

	private NexoHudSlots() {
	}

	/** One coordinate of a draw spot, as a function of the screen and the box size. */
	@FunctionalInterface
	public interface Pos {
		int at(int guiWidth, int guiHeight, int width, int height);
	}

	/** An anchor from two lambdas, so a slot reads as its two formulas. */
	public static NexoVanillaHud.Anchor anchor(Pos x, Pos y) {
		return new NexoVanillaHud.Anchor() {
			@Override
			public int x(int guiWidth, int guiHeight, int width, int height) {
				return x.at(guiWidth, guiHeight, width, height);
			}

			@Override
			public int y(int guiWidth, int guiHeight, int width, int height) {
				return y.at(guiWidth, guiHeight, width, height);
			}
		};
	}

	/**
	 * @param key     the name the position is saved under; never change one once released
	 * @param enabled whether the piece is switched on; the editor only offers pieces that are
	 */
	public record Slot(String key, Component label, int width, int height, NexoVanillaHud.Anchor anchor,
			BooleanSupplier enabled) {

		/** The rectangle the editor drags: the saved position if there is one, else where the piece draws. */
		public ScreenRectangle resolveBounds(int guiWidth, int guiHeight) {
			NexoHudLayout.Position override = NexoHudLayout.get().get(key);
			float scale = override != null ? override.scale : 1f;
			int w = Math.round(width * scale);
			int h = Math.round(height * scale);
			int x = override != null ? override.x : anchor.x(guiWidth, guiHeight, width, height);
			int y = override != null ? override.y : anchor.y(guiWidth, guiHeight, width, height);
			return NexoHudBounds.clamp(x, y, w, h, guiWidth, guiHeight);
		}

		int[] offset(int guiWidth, int guiHeight) {
			if (NexoHudLayout.get().get(key) == null) {
				return new int[]{0, 0};
			}
			// From the clamped box, not the raw saved position: after a window or GUI-scale
			// change a saved spot can lie off screen, and the handle is already kept on it.
			ScreenRectangle box = resolveBounds(guiWidth, guiHeight);
			return new int[]{box.left() - anchor.x(guiWidth, guiHeight, width, height),
					box.top() - anchor.y(guiWidth, guiHeight, width, height)};
		}

		float scale() {
			NexoHudLayout.Position override = NexoHudLayout.get().get(key);
			return override != null ? override.scale : 1f;
		}
	}

	/** Adds a slot to the layout editor. Call once, at startup. */
	public static Slot register(String key, Component label, int width, int height, NexoVanillaHud.Anchor anchor,
			BooleanSupplier enabled) {
		for (Slot existing : SLOTS) {
			if (existing.key().equals(key)) {
				return existing;
			}
		}
		Slot slot = new Slot(key, label, width, height, anchor, enabled);
		SLOTS.add(slot);
		return slot;
	}

	public static List<Slot> all() {
		return SLOTS;
	}

	/** {@code inner}, drawn wherever {@code slot} has been dragged to. */
	public static HudElement wrap(Slot slot, HudElement inner) {
//#if >=26.4
		return (graphics) -> {
			final net.minecraft.client.DeltaTracker delta = graphics.deltaTracker();
//#else
		return (graphics, delta) -> {
//#endif
			int gw = graphics.guiWidth();
			int gh = graphics.guiHeight();
			drawMoved(graphics, delta, inner, slot.offset(gw, gh), slot.scale(),
					slot.anchor().x(gw, gh, slot.width(), slot.height()),
					slot.anchor().y(gw, gh, slot.width(), slot.height()));
		};
	}

	/**
	 * Draws {@code inner} shifted by {@code offset} and scaled about the corner it
	 * naturally draws at, {@code (ax, ay)}, or untouched, with no matrix at all,
	 * when it has never been moved. Shared with the vanilla wrapper in
	 * {@link NexoHudCleaner}.
	 *
	 * <p>The pivot has to be the natural corner, not the saved position: the
	 * matrix is T(offset) · T(a) · S · T(-a), which sends the natural corner to
	 * exactly the saved position at any scale. Pivoting on the saved position
	 * instead leaves a moved, resized piece off by {@code offset * (1 - scale)}.
	 */
	static void drawMoved(GuiGraphicsExtractor graphics, DeltaTracker delta, HudElement inner, int[] offset,
			float scale, int ax, int ay) {
		if (offset[0] == 0 && offset[1] == 0 && scale == 1f) {
//#if >=26.4
			inner.extractRenderState(graphics);
//#else
			inner.extractRenderState(graphics, delta);
//#endif
			return;
		}
		Matrix3x2fStack pose = graphics.pose();
		pose.pushMatrix();
		try {
			pose.translate(offset[0], offset[1]);
			if (scale != 1f) {
				pose.translate(ax, ay);
				pose.scale(scale, scale);
				pose.translate(-ax, -ay);
			}
//#if >=26.4
			inner.extractRenderState(graphics);
//#else
			inner.extractRenderState(graphics, delta);
//#endif
		} finally {
			// A piece that throws must not leave the stack unbalanced for every piece after it.
			pose.popMatrix();
		}
	}
}
