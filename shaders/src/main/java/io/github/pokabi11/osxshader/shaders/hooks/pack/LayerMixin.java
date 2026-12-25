// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import io.github.pokabi11.osxshader.shaders.chunk.PackPipelines;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ChunkSectionLayer.class)
public abstract class LayerMixin {
	@ModifyReturnValue(method = "pipeline", at = @At("RETURN"))
	private RenderPipeline osxshader$corners(RenderPipeline theirs) {
		return PackPipelines.now(theirs);
	}
}
