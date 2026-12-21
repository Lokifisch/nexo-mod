//#only <26.1
package dev.nexoclient.nexomod.chat;

/**
 * Where a chat line came from. Vanilla has this enum only from 26.1; before that the mixins pass
 * {@code null} and the sender comes from the hint alone ({@link NexoChatCapture}).
 */
public enum GuiMessageSource {
	PLAYER, SYSTEM_SERVER, SYSTEM_CLIENT
}
