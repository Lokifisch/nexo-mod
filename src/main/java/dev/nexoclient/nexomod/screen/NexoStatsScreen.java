package dev.nexoclient.nexomod.screen;

import java.util.function.Supplier;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.hud.NexoLifetimeStats.Totals;
import dev.nexoclient.nexomod.hud.NexoStatsFormat;
import dev.nexoclient.nexomod.hud.NexoStatsHud;

/**
 * The Stats tab of the QoL menu: this account's lifetime totals and, in a world,
 * the running session. Read-only — what is shown on the HUD is picked in the
 * Stats module's own settings. The numbers come from {@link NexoStatsHud}, which
 * folds each session into a file on this machine; nothing is sent anywhere.
 *
 * <p>Deliberately not titled like the Stats module ({@code nexomod.stats.title}):
 * {@link NexoModalScreen} matches a screen to a module by title and would put this
 * one in that module's quick-settings layout.
 */
public class NexoStatsScreen extends NexoModalScreen {
	private static final int ROW_WIDTH = 220;

	public NexoStatsScreen(Screen parent) {
		super(Component.translatable("nexomod.stats.lifetime.title"), parent);
	}

	@Override
	protected void init() {
		super.init();
		layout.defaultCellSetting().alignHorizontallyCenter();
		layout.addChild(new StringWidget(title.copy().withStyle(style -> style.withColor(NexoStyle.TEXT_PRIMARY).withBold(true)), font));

		section("nexomod.stats.lifetime.section");
		line("nexomod.stats.lifetime.play", () -> NexoStatsFormat.playTime(lifetime().playSeconds()));
		line("nexomod.stats.lifetime.sessions", () -> NexoStatsFormat.count(lifetime().sessions()));
		line("nexomod.stats.lifetime.average", () -> NexoStatsFormat.averageSession(lifetime().playSeconds(), lifetime().sessions()));
		line("nexomod.stats.lifetime.deaths", () -> NexoStatsFormat.count(lifetime().deaths()));
		line("nexomod.stats.lifetime.blocks", () -> NexoStatsFormat.count(lifetime().blocks()));

		// Outside a world there is no session to show, and a row of zeros would read as one.
		if (minecraft.level != null) {
			section("nexomod.stats.session.section");
			line("nexomod.stats.session", () -> NexoStatsFormat.playTime(session().playSeconds()));
			line("nexomod.stats.deaths", () -> NexoStatsFormat.count(session().deaths()));
			line("nexomod.stats.blocks", () -> NexoStatsFormat.count(session().blocks()));
		}

		layout.addChild(new StringWidget(Component.translatable("nexomod.stats.lifetime.local")
				.withStyle(style -> style.withColor(NexoStyle.MUTED)), font));
		finishLayout();
	}

	private static Totals lifetime() {
		return NexoStatsHud.lifetimeTotals();
	}

	private static Totals session() {
		return NexoStatsHud.sessionTotals();
	}

	private void line(String labelKey, Supplier<String> value) {
		layout.addChild(new Line(Component.translatable(labelKey), value));
	}

	/** A label on the left, a live value on the right, a hairline under it. Not focusable or clickable. */
	private static final class Line extends AbstractWidget {
		private final Supplier<String> value;

		Line(Component label, Supplier<String> value) {
			super(0, 0, ROW_WIDTH, 16, label);
			this.value = value;
			active = false;
		}

		@Override
//#if >=26.4
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics) {
		final int mouseX = graphics.mouseX(), mouseY = graphics.mouseY();
		final float partialTick = graphics.partialTicks();
//#else
		protected void extractWidgetRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
//#endif
			var font = Minecraft.getInstance().font;
			int y = getY() + (getHeight() - 8) / 2;
			graphics.text(font, getMessage(), getX() + 4, y, NexoStyle.TEXT_SECONDARY);
			String text = value.get();
			graphics.text(font, text, getX() + getWidth() - 4 - font.width(text), y, NexoStyle.TEXT_PRIMARY);
			graphics.fill(getX() + 2, getY() + getHeight() - 1, getX() + getWidth() - 2, getY() + getHeight(), NexoStyle.LINE);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(NarratedElementType.TITLE, Component.empty().append(getMessage()).append(": " + value.get()));
		}
	}
}
