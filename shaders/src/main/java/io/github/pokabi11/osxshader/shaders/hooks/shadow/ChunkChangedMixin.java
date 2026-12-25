// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.shadow;

import io.github.pokabi11.osxshader.shaders.shadow.FarShadows;
import net.minecraft.client.renderer.extract.LevelExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelExtractor.class)
public abstract class ChunkChangedMixin {
	@Inject(method = "setSectionDirty(IIIZ)V", at = @At("RETURN"))
	private void osxshader$changed(int x, int y, int z, boolean byPlayer, CallbackInfo call) {
		FarShadows.changed(x, z);
	}
}
