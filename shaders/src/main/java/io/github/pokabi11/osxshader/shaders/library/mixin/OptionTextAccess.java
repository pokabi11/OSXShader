// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.mixin;

import java.util.function.Function;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The name of a game option, and its words for a value. */
@Mixin(OptionInstance.class)
public interface OptionTextAccess<T> {
  @Accessor("caption")
  Component osxshader$caption();

  @Accessor("toString")
  Function<T, Component> osxshader$text();
}
