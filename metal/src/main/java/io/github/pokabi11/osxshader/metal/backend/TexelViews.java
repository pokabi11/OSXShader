// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import java.util.HashMap;
import java.util.Map;

/**
 * Parts of buffers that shaders read like textures. Metal wants a texture object for each; they are kept while they are in use,
 * because the game asks for the same ones every frame.
 */
final class TexelViews {
	private static final int UNUSED_FRAMES = 4;

	private record Part(long memory, long offset, long length, GpuFormat format) {
	}

	private static final class Kept {
		long handle, frame;
	}

	private final MetalEncoder encoder;
	private final Map<Part, Kept> kept = new HashMap<>();

	TexelViews(MetalEncoder encoder) {
		this.encoder = encoder;
	}

	long of(GpuBufferSlice slice, GpuFormat format) {
		long memory = this.encoder.use(slice.buffer()).handle;
		Kept view = this.kept.computeIfAbsent(new Part(memory, slice.offset(), slice.length(), format), part -> {
			Kept made = new Kept();
			made.handle = Native.textureOfBuffer(part.memory, part.offset, Formats.pixels(part.format), Math.toIntExact(part.length / part.format.blockSize()), part.format.blockSize());
			return made;
		});
		view.frame = this.encoder.frames.recording();
		return view.handle;
	}

	void nextFrame() {
		long oldest = this.encoder.frames.recording() - UNUSED_FRAMES;
		this.kept.values().removeIf(view -> {
			if (view.frame > oldest) return false;
			this.encoder.releaseLater(view.handle);
			return true;
		});
	}
}
