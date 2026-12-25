// Original code of this project.
package io.github.pokabi11.osxshader.shaders.chunk;

import com.mojang.blaze3d.vertex.UberGpuBuffer;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.SectionUberBuffers;

/**
 * The graphics memory the game keeps chunk meshes in: per layer, large blocks for corners and for indices. A corner is bigger with
 * a shader pack than without, and the places in a block are multiples of its size, so switching a pack on or off needs new ones.
 * The blocks are also smaller than the game's (128 MB): the last of each layer is mostly empty, and that adds up.
 */
public final class ChunkMemory {
	private static final int CORNERS = 32 << 20, INDICES = 8 << 20;
	/** What the game puts in them: the usage bits it gives its own, and the size of two indices of a face. */
	private static final int CORNERS_USE = 256 | 32, INDICES_USE = 64, INDICES_STEP = 8;

	private ChunkMemory() {
	}

	/** While all chunks are thrown away and nothing is in the blocks: replaces them if they don't fit any more. */
	public static void fit(SectionRenderDispatcher chunks) {
		int corner = PackChunks.current() != null ? PackChunks.SIZE : BindGroupLayouts.TERRAIN_VERTEX_TEXEL_FORMAT.blockSize();
		chunks.lock();
		try {
			for (ChunkSectionLayer layer : ChunkSectionLayer.values()) {
				SectionUberBuffers old = chunks.chunkUberBuffers.get(layer);
				if (old.vertexBuffer().alignSize == corner && old.vertexBuffer().heapSize == CORNERS) continue;
				chunks.chunkUberBuffers.put(layer, new SectionUberBuffers(
					new UberGpuBuffer<>(layer.label(), CORNERS_USE, CORNERS, corner, chunks.stagingBuffer),
					new UberGpuBuffer<>(layer.label(), INDICES_USE, INDICES, INDICES_STEP, chunks.stagingBuffer)));
				old.vertexBuffer().close();
				old.indexBuffer().close();
			}
		} finally {
			chunks.unlock();
		}
	}
}
