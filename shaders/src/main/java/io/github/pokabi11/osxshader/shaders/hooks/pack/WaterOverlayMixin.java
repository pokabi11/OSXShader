// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The blue film over the picture under water. */
@Mixin(ScreenEffectRenderer.class)
public abstract class WaterOverlayMixin {
	@Inject(method = "submitWater", at = @At("HEAD"), cancellable = true)
	private static void osxshader$unwanted(CallbackInfo call) {
		if (ActivePack.unwanted("underwaterOverlay")) call.cancel();
	}
}
