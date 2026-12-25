// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import io.github.pokabi11.osxshader.metal.backend.ShaderTranslator.Fixed;
import io.github.pokabi11.osxshader.metal.backend.ShaderTranslator.Place;
import io.github.pokabi11.osxshader.metal.backend.ShaderTranslator.Shader;
import io.github.pokabi11.osxshader.metal.backend.ShaderTranslator.Stage;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.lwjgl.system.MemoryUtil;

/**
 * Compute work in the frame, between passes. The game's interface has none; shader packs do, and our occlusion tests. Each piece of
 * work sees what the one before it wrote. Render thread only.
 */
public final class Compute {
	private static final int EXACT = 0, RELAXED = 1, FAST = 2, SAME_POSITIONS = 4, NEWER = 8, MOST_INLINE = 4096;

	/** A compiled kernel. width: how many threads the chip runs together, the natural size of a group. */
	public record Kernel(long handle, int width) {
	}

	/** A sampler that is part of a pack's kernel. */
	public record Sampler(boolean nearest, boolean repeat, boolean compares) {
	}

	private final MetalEncoder encoder;

	private Compute(MetalEncoder encoder) {
		this.encoder = encoder;
	}

	/** Whether our renderer runs; without it there is no compute work. */
	public static boolean available() {
		return MetalEncoder.current() != null;
	}

	/** Our own kernels: Metal source with several functions. */
	public static List<Kernel> kernels(String source, String... names) {
		long program = Native.program("our kernels", source, FAST);
		try {
			List<Kernel> made = new ArrayList<>();
			for (String name : names) made.add(kernel(program, name));
			return made;
		} finally {
			Native.release(program);
		}
	}

	/**
	 * A pack's kernel from SPIR-V. Its uniforms are binding 0 of set 0 and go to buffer slot 0; its textures are the bindings after that
	 * and go to the texture slots from 0; its extras are set 1.
	 */
	public static Kernel kernel(ByteBuffer spirv, List<Sampler> samplers, List<PackLink.Extra> extras, boolean loose) {
		List<Place> places = new ArrayList<>();
		places.add(new Place(0, 0, 0, 0, 0, null));
		for (Sampler s : samplers) {
			int texture = places.size() - 1;
			places.add(new Place(0, texture + 1, 0, texture, 0, Fixed.simple(!s.nearest, s.repeat, s.compares)));
		}
		extras.forEach(extra -> places.add(extra.place()));
		Shader shader = ShaderTranslator.translate(Stage.COMPUTE, spirv, places, true);
		long program = Native.program("a pack's kernel", shader.source(), NEWER | SAME_POSITIONS | (loose ? RELAXED : EXACT));
		try {
			return kernel(program, shader.function());
		} finally {
			Native.release(program);
		}
	}

	private static Kernel kernel(long program, String name) {
		long handle = Native.kernel(program, name);
		return new Kernel(handle, Native.kernelWidth(handle));
	}

	/** Goes on with the frame's compute work, or starts it. No pass may be open. */
	public static Compute begin() {
		MetalEncoder encoder = MetalEncoder.current();
		encoder.openCompute();
		return new Compute(encoder);
	}

	public void use(Kernel kernel) {
		Native.computeKernel(kernel.handle);
	}

	public void texture(int slot, long texture) {
		Native.computeTexture(slot, texture);
	}

	public void texture(int slot, GpuTexture texture) {
		Native.computeTexture(slot, ((MetalTexture) texture).handle);
	}

	public void buffer(int slot, long buffer) {
		Native.computeBuffer(slot, buffer, 0);
	}

	public void buffer(int slot, GpuBufferSlice slice) {
		Native.computeBuffer(slot, this.encoder.use(slice.buffer()).handle, slice.offset());
	}

	/** Metal takes a copy at once, up to a size; more goes through a buffer of its own. */
	public void bytes(int slot, ByteBuffer data) {
		int length = data.remaining();
		if (length <= MOST_INLINE) {
			Native.computeBytes(slot, MemoryUtil.memAddress(data), length);
			return;
		}
		long buffer = Native.bufferNew(length, false);
		MemoryUtil.memCopy(MemoryUtil.memAddress(data), Native.bufferAddress(buffer), length);
		Native.computeBuffer(slot, buffer, 0);
		this.encoder.releaseLater(buffer);
	}

	public void groups(int x, int y, int z, int groupX, int groupY, int groupZ) {
		if (x > 0 && y > 0 && z > 0) Native.computeRun(true, x, y, z, groupX, groupY, groupZ);
	}

	public void threads(int x, int y, int groupX, int groupY) {
		if (x > 0 && y > 0) Native.computeRun(false, x, y, 1, groupX, groupY, 1);
	}
}
