// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.platform.FramerateLimitTracker;
import io.github.pokabi11.osxshader.shaders.library.FramePace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FramerateLimitTracker.class)
abstract class FramePaceMixin {
  @ModifyReturnValue(method = "getFramerateLimit", at = @At("RETURN"))
  private int osxshader$limit(int limit) {
    return FramePace.limit(limit);
  }
}
