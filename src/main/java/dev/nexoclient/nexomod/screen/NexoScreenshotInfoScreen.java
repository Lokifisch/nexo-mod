package dev.nexoclient.nexomod.screen;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

import dev.nexoclient.nexomod.util.NexoScreenshotMeta;

/** The album, tags and note of one screenshot. Saved when Save is pressed, not before. */
class NexoScreenshotInfoScreen extends NexoModalScreen {
	private static final int ROW_WIDTH = 240;

	private final NexoScreenshotMeta meta;
	private final String file;
	private EditBox album;
	private EditBox tags;
	private EditBox note;

	NexoScreenshotInfoScreen(Screen parent, NexoScreenshotMeta meta, String file) {
		super(Component.translatable("nexomod.shots.info.title"), parent);
		this.meta = meta;
		this.file = file;
	}

	@Override
	protected void init() {
		// Kept across the rebuild a resize triggers, so half-typed text survives it.
		String keepAlbum = album != null ? album.getValue() : null;
		String keepTags = tags != null ? tags.getValue() : null;
		String keepNote = note != null ? note.getValue() : null;
		super.init();
		// Tight, so Save and Cancel are on screen without scrolling even at a large GUI scale.
		layout.spacing(3);
		layout.defaultCellSetting().alignHorizontallyCenter();
		layout.addChild(new StringWidget(title.copy().withStyle(style -> style.withColor(NexoStyle.TEXT_PRIMARY).withBold(true)), font));
		NexoScreenshotMeta.Info info = meta.get(file);

		section("nexomod.shots.info.album");
		album = field(NexoScreenshotMeta.MAX_ALBUM_LENGTH, keepAlbum != null ? keepAlbum : info.album(), "nexomod.shots.info.album.hint");
		section("nexomod.shots.info.tags");
		tags = field(NexoScreenshotMeta.MAX_TAGS * (NexoScreenshotMeta.MAX_TAG_LENGTH + 1),
				keepTags != null ? keepTags : String.join(", ", info.tags()), "nexomod.shots.info.tags.hint");
		section("nexomod.shots.info.note");
		note = field(NexoScreenshotMeta.MAX_NOTE_LENGTH, keepNote != null ? keepNote : info.note(), "nexomod.shots.info.note.hint");

		LinearLayout buttons = layout.addChild(LinearLayout.horizontal().spacing(4));
		buttons.addChild(Button.builder(Component.translatable("nexomod.shots.info.save"), b -> save()).width(ROW_WIDTH / 2 - 2).build());
		buttons.addChild(Button.builder(CommonComponents.GUI_CANCEL, b -> onClose()).width(ROW_WIDTH / 2 - 2).build());
		finishLayout();
	}

	private EditBox field(int maxLength, String value, String hintKey) {
		EditBox box = layout.addChild(new EditBox(font, ROW_WIDTH, 20, Component.translatable(hintKey)));
		box.setMaxLength(maxLength);
		box.setValue(value);
		box.setHint(Component.translatable(hintKey));
		return box;
	}

	private void save() {
		meta.set(file, NexoScreenshotMeta.info(album.getValue(), tags.getValue(), note.getValue()));
		onClose();
	}
}
