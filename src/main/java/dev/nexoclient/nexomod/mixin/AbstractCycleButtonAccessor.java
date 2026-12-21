//#only >=26.4
package dev.nexoclient.nexomod.mixin;

import java.util.function.Function;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import net.minecraft.client.gui.components.AbstractCycleButton;
import net.minecraft.network.chat.Component;

/** 26.4 moved the cycle button's name and stringifier up into {@code AbstractCycleButton}. */
@Mixin(AbstractCycleButton.class)
public interface AbstractCycleButtonAccessor<V> {
	@Accessor("name")
	Component nexomod$name();

	@Accessor("valueStringifier")
	Function<V, Component> nexomod$valueStringifier();
}
