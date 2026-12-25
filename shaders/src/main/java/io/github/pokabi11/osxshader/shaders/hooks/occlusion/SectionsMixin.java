// Original code of this project.
package io.github.pokabi11.osxshader.shaders.hooks.occlusion;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import io.github.pokabi11.osxshader.shaders.occlusion.Occlusion;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender.GpuMultiDrawIndexedIndirect;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Lets Occlusion see the draw commands of prepared terrain. */
@Mixin(ChunkSectionsToRender.DrawIndirect.class)
abstract class SectionsMixin implements Occlusion.Sections {
	@Shadow
	@Final
	private EnumMap<ChunkSectionLayer, List<GpuMultiDrawIndexedIndirect>> drawGroupsPerLayer;
	@Shadow
	@Final
	private GpuBufferSlice chunkSectionInfos;

	@Override
	public Map<ChunkSectionLayer, List<GpuMultiDrawIndexedIndirect>> osxshader$commands() {
		return this.drawGroupsPerLayer;
	}

	@Override
	public GpuBufferSlice osxshader$sections() {
		return this.chunkSectionInfos;
	}
}
