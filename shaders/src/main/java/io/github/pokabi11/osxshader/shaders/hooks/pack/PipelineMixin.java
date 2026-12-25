// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.pack;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import io.github.pokabi11.osxshader.shaders.frame.StandIn;
import io.github.pokabi11.osxshader.shaders.frame.WorldPass;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(RenderSystem.class)
public abstract class PipelineMixin {
	@WrapMethod(method = "getCompiledPipelineNullable")
	private static CompiledRenderPipeline osxshader$standIn(RenderPipeline pipeline, RenderPassLayout.Subpass place, Operation<CompiledRenderPipeline> get) {
		return place == WorldPass.WORLD ? StandIn.of(pipeline) : get.call(pipeline, place);
	}
}
