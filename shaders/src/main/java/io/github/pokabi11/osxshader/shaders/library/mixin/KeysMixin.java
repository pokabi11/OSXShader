// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.mixin;

import io.github.pokabi11.osxshader.shaders.library.Keys;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Options;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Our keys join the game's before it loads the player's choice of buttons. */
@Mixin(Options.class)
abstract class KeysMixin {
  @Shadow @Final @Mutable public KeyMapping[] keyMappings;

  @Inject(method = "load", at = @At("HEAD"))
  private void osxshader$addKeys(CallbackInfo ci) {
    keyMappings = Keys.with(keyMappings);
  }
}
