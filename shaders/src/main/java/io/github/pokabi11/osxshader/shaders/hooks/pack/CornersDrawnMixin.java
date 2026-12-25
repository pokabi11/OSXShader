// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import io.github.pokabi11.osxshader.shaders.chunk.PackPipelines;
import net.minecraft.client.renderer.rendertype.PreparedRenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(PreparedRenderType.class)
public abstract class CornersDrawnMixin {
	@ModifyArg(method = "drawFromBuffer", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/rendertype/PreparedRenderType;draw(Lnet/minecraft/client/renderer/StagedVertexBuffer$ExecuteInfo;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/blaze3d/pipeline/RenderPipeline;)V"))
	private RenderPipeline osxshader$corners(RenderPipeline theirs) {
		return PackPipelines.now(theirs);
	}
}
