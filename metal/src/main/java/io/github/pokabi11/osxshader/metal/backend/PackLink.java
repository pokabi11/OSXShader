// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.textures.GpuSampler;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * What our renderer has to know about a shader pack's pipeline and the game's own description of it can't say. It holds for the
 * pipelines compiled inside {@link #during}.
 *
 * @param loose the pixel program may be compiled with relaxed arithmetic
 * @param fixed samplers that are the same at every draw, by the name of the uniform: they can go into the program itself, which a
 *     pack with more than Metal's 16 samplers needs
 * @param extras images, buffers and 3D textures; the program has them in descriptor set 1
 */
public record PackLink(boolean loose, Map<String, GpuSampler> fixed, List<Extra> extras) {
	/** How many extras a program can have. */
	public static final int MOST_EXTRAS = 10;
	private static final int FIRST_BUFFER = 16, FIRST_TEXTURE = 96;
	private static final ScopedValue<PackLink> COMPILING = ScopedValue.newInstance();

	public enum Kind {
		/** A buffer the program reads and writes. */
		BUFFER,
		/** A texture the program reads and writes pixel by pixel. */
		IMAGE,
		/** A texture with a sampler of its own. */
		TEXTURE
	}

	/**
	 * One extra. current: Metal's object for it now, 0 for none; it is asked at every use, because the pack can have it made again.
	 *
	 * @param binding its number in the program's set 1
	 * @param nearest for a TEXTURE: no smoothing
	 * @param repeat for a TEXTURE: goes on past its edges
	 */
	public record Extra(int binding, Kind kind, boolean nearest, boolean repeat, LongSupplier current) {
		/** Metal's slot for it: among the buffers or among the textures. The game's own uniforms stay below. */
		public int slot() {
			return this.binding + (this.kind == Kind.BUFFER ? FIRST_BUFFER : FIRST_TEXTURE);
		}

		ShaderTranslator.Place place() {
			boolean buffer = this.kind == Kind.BUFFER;
			ShaderTranslator.Fixed sampler = this.kind == Kind.TEXTURE ? ShaderTranslator.Fixed.simple(!this.nearest, this.repeat, false) : null;
			return new ShaderTranslator.Place(1, this.binding, buffer ? this.slot() : 0, buffer ? 0 : this.slot(), 0, sampler);
		}
	}

	public <T> T during(Supplier<T> compile) {
		return ScopedValue.where(COMPILING, this).call(compile::get);
	}

	static @Nullable PackLink current() {
		return COMPILING.isBound() ? COMPILING.get() : null;
	}

	/** The first buffer slot, and the first texture slot, that the game's own uniforms can't have. */
	int bufferLimit() {
		return this.extras.isEmpty() ? MetalPipeline.CONSTANTS : FIRST_BUFFER;
	}

	static int textureLimit() {
		return FIRST_TEXTURE;
	}
}
