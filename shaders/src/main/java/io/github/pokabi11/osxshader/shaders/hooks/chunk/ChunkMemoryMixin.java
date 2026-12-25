// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import io.github.pokabi11.osxshader.shaders.chunk.ChunkMemory;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(SectionRenderDispatcher.class)
public abstract class ChunkMemoryMixin {
	@Inject(method = "<init>", at = @At("RETURN"))
	private void osxshader$ours(CallbackInfo call) {
		ChunkMemory.fit((SectionRenderDispatcher) (Object) this);
	}
}
