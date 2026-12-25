// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.mixin;

import io.github.pokabi11.osxshader.shaders.library.VideoPage;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Wherever the game would open its Video Settings, ours open. */
@Mixin(Gui.class)
abstract class VideoPageMixin {
  @ModifyVariable(method = "setScreen", at = @At("HEAD"), argsOnly = true)
  private Screen osxshader$ours(Screen next) {
    return VideoPage.instead((Gui) (Object) this, next);
  }
}
