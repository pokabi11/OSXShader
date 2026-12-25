// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import java.util.OptionalDouble;

/** How a texture is read. The game makes a handful and keeps them. */
public record MetalSampler(long handle, AddressMode getAddressModeU, AddressMode getAddressModeV, FilterMode getMinFilter, FilterMode getMagFilter,
	int getMaxAnisotropy, OptionalDouble getMaxLod, boolean comparison) implements GpuSampler {
	/** The name under which the device tells that {@link #comparing} works. */
	public static final String COMPARES_DEPTH = "depth-comparison-lequal";
	private static final int NO_COMPARISON = 0, LESS_EQUAL = 3, MIP_LINEAR = 2, MIP_NONE = 0, EDGE = 0, REPEAT = 2;
	private static final double NO_LIMIT = 1000, BASE_LEVEL_ONLY = 0.25;

	static MetalSampler make(AddressMode u, AddressMode v, FilterMode min, FilterMode mag, int anisotropy, OptionalDouble maxLod, boolean comparison) {
		MetalSampler plan = new MetalSampler(0, u, v, min, mag, anisotropy, maxLod, comparison);
		long handle = Native.samplerNew(u == AddressMode.REPEAT ? REPEAT : EDGE, v == AddressMode.REPEAT ? REPEAT : EDGE, min == FilterMode.LINEAR ? 1 : 0,
			mag == FilterMode.LINEAR ? 1 : 0, plan.usesMips() ? MIP_LINEAR : MIP_NONE, Math.max(anisotropy, 1), (float) plan.lastLevel(), comparison ? LESS_EQUAL : NO_COMPARISON);
		return new MetalSampler(handle, u, v, min, mag, anisotropy, maxLod, comparison);
	}

	double lastLevel() {
		return Math.max(this.getMaxLod.orElse(NO_LIMIT), BASE_LEVEL_ONLY);
	}

	boolean usesMips() {
		return this.lastLevel() > BASE_LEVEL_ONLY;
	}

	/**
	 * The same sampler, comparing the depth it reads with a given one (1 where that is not farther away): shadow edges smoothed
	 * by the hardware. The game's interface has no such sampler.
	 */
	public static GpuSampler comparing(GpuSampler sampler) {
		MetalSampler s = (MetalSampler) sampler;
		return s.comparison ? s : make(s.getAddressModeU, s.getAddressModeV, s.getMinFilter, s.getMagFilter, s.getMaxAnisotropy, s.getMaxLod, true);
	}

	@Override
	public boolean isClosed() {
		return false;
	}

	@Override
	public void close() {
	}
}
