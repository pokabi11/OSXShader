// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexFormat;
import io.github.pokabi11.osxshader.shaders.chunk.PackPipelines;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** How the corners of something are written... (and {@link CornersDrawnMixin} how they are read) */
@Mixin(RenderType.class)
public abstract class CornersMixin {
	@Shadow
	@Final
	private RenderPipeline nonOitPipeline;

	@ModifyReturnValue(method = "format", at = @At("RETURN"))
	private VertexFormat osxshader$corners(VertexFormat theirs) {
		return PackPipelines.now(this.nonOitPipeline).getVertexFormatBinding(0);
	}
}
