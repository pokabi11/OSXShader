// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import net.minecraft.client.gui.Hud;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The dark corners. A pack may have its own. */
@Mixin(Hud.class)
public abstract class VignetteMixin {
	@Inject(method = "extractVignette", at = @At("HEAD"), cancellable = true)
	private void osxshader$unwanted(CallbackInfo call) {
		if (ActivePack.unwanted("vignette")) call.cancel();
	}
}
