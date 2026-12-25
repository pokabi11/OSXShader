// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.occlusion;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.pokabi11.osxshader.shaders.occlusion.Occlusion;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import org.spongepowered.asm.mixin.Mixin;

/** Terrain is drawn by way of Occlusion. */
@Mixin(ChunkSectionsToRender.class)
abstract class TerrainMixin {
	@WrapMethod(method = "renderGroup")
	private void osxshader$leaveOutHidden(ChunkSectionLayerGroup group, RenderPass pass, GpuSampler sampler, GpuTextureView atlas,
		ChunkSectionsToRender.ImprovedFogTextures fog, boolean lines, boolean waterMask, Operation<Void> game) {
		Runnable draw = () -> game.call(group, pass, sampler, atlas, fog, lines, waterMask);
		if (!Occlusion.draw((ChunkSectionsToRender) (Object) this, group, pass, draw)) draw.run();
	}
}
