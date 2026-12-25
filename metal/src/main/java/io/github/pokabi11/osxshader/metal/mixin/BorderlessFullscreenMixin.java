// Original code of this project.
package io.github.pokabi11.osxshader.metal.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.platform.Window;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Fullscreen is always a window as large as the screen. The other kind changes the screen's resolution, and on a Mac the picture then ends up beside it. */
@Mixin(Window.class)
abstract class BorderlessFullscreenMixin {
	@ModifyExpressionValue(method = "applyFullscreenMode", at = @At(value = "FIELD", target = "Lcom/mojang/blaze3d/platform/Window;exclusiveFullscreen:Z"))
	private boolean osxshader$neverExclusive(boolean asked) {
		return false;
	}
}
