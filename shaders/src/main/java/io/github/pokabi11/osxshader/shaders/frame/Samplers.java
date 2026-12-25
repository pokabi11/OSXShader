// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.AddressMode;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import io.github.pokabi11.osxshader.metal.backend.MetalSampler;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;
import java.util.Map;

/** The ways to read a picture: smoothed or pixel by pixel, repeated or not. Each is made once. Any thread. */
final class Samplers implements AutoCloseable {
	private record Way(AddressMode across, AddressMode down, FilterMode small, FilterMode large, int slanted, OptionalDouble lastLevel) {
	}

	private final GpuDevice device;
	private final Map<Way, GpuSampler> made = new ConcurrentHashMap<>();
	/** Smoothed, with the smaller levels too. */
	final GpuSampler smoothLevels;
	/** Smoothed; only the full-size picture. */
	final GpuSampler smooth;
	/** Exactly one pixel. */
	final GpuSampler exact;
	/** For shadow maps: how much of a place is nearer to the sun than a given depth. */
	final GpuSampler comparing;

	Samplers(GpuDevice device) {
		this.device = device;
		this.smoothLevels = this.get(new Way(AddressMode.CLAMP_TO_EDGE, AddressMode.CLAMP_TO_EDGE, FilterMode.LINEAR, FilterMode.LINEAR, 1, OptionalDouble.empty()));
		this.smooth = this.plain(true, false);
		this.exact = this.plain(false, false);
		this.comparing = MetalSampler.comparing(this.smoothLevels);
	}

	private GpuSampler get(Way way) {
		return this.made.computeIfAbsent(way, w -> this.device.createSampler(w.across, w.down, w.small, w.large, w.slanted, w.lastLevel));
	}

	GpuSampler plain(boolean smooth, boolean repeated) {
		AddressMode edge = repeated ? AddressMode.REPEAT : AddressMode.CLAMP_TO_EDGE;
		FilterMode filter = smooth ? FilterMode.LINEAR : FilterMode.NEAREST;
		return this.get(new Way(edge, edge, filter, filter, 1, OptionalDouble.of(0)));
	}

	/** The same, but with sharp pixels close up. The game leaves that to its own shader, which a pack replaces. */
	GpuSampler sharpUpClose(GpuSampler theirs) {
		if (theirs.getMagFilter() == FilterMode.NEAREST) return theirs;
		return this.get(new Way(theirs.getAddressModeU(), theirs.getAddressModeV(), theirs.getMinFilter(), FilterMode.NEAREST, theirs.getMaxAnisotropy(), theirs.getMaxLod()));
	}

	static boolean repeated(GpuSampler how) {
		return how.getAddressModeU() == AddressMode.REPEAT;
	}

	@Override
	public void close() {
		this.comparing.close();
		this.made.values().forEach(GpuSampler::close);
		this.made.clear();
	}
}
