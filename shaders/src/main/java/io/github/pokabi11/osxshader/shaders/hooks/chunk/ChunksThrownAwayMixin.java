// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.chunk;

import io.github.pokabi11.osxshader.shaders.chunk.ChunkMemory;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class ChunksThrownAwayMixin {
	@Shadow private SectionRenderDispatcher sectionRenderDispatcher;

	/** The old chunks are gone, the new ones not yet begun. */
	@Inject(method = "invalidateCompiledGeometry", at = @At(value = "NEW", target = "net/minecraft/client/renderer/ViewArea"))
	private void osxshader$fit(CallbackInfo call) {
		ChunkMemory.fit(this.sectionRenderDispatcher);
	}
}
