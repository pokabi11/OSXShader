// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.mixin;

import io.github.pokabi11.osxshader.shaders.library.Keys;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Our keys are looked at when the game looks at its own. */
@Mixin(Minecraft.class)
abstract class KeysTickMixin {
  @Inject(method = "handleKeybinds", at = @At("HEAD"))
  private void osxshader$keys(CallbackInfo ci) {
    Keys.tick((Minecraft) (Object) this);
  }
}
