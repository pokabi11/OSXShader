// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import java.nio.ByteBuffer;

/**
 * Textures and buffers of kinds that shader packs have and the game's interface doesn't: written by shaders, with depth, or for the
 * graphics chip alone. Those the game never sees are plain Metal objects. Render thread only.
 */
public final class Resources {
	private Resources() {
	}

	/** Like the game's own, but shaders can also write to it. */
	public static GpuTexture writable(String label, int usage, GpuFormat format, int width, int height, int mips) {
		return MetalTexture.make(MetalEncoder.current(), label, usage, format, width, height, 1, mips, MetalTexture.FLAT, true);
	}

	/** A 3D texture with its contents: row after row, layer after layer. */
	public static GpuTexture volume(String label, GpuFormat format, int width, int height, int depth, ByteBuffer pixels) {
		MetalEncoder encoder = MetalEncoder.current();
		int usage = GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_DST;
		MetalTexture made = MetalTexture.make(encoder, label, usage, format, width, height, depth, 1, MetalTexture.VOLUME, false);
		encoder.fillVolume(made, pixels, width, height, depth);
		return made;
	}

	/** An image only shaders use, all 0. */
	public static long image(GpuFormat format, boolean volume, int width, int height, int depth) {
		long made = Native.textureNew(volume ? MetalTexture.VOLUME : MetalTexture.FLAT, Formats.pixels(format), width, height, depth, 1,
			MetalTexture.SHADERS_READ | MetalTexture.SHADERS_WRITE);
		if (made == 0) throw new UnsupportedOperationException("Metal makes no " + format + " image of " + width + "x" + height + "x" + depth);
		Native.zeroTexture(made, format.blockSize());
		return made;
	}

	public static void zero(long image, GpuFormat format) {
		Native.zeroTexture(image, format.blockSize());
	}

	/** A buffer only shaders use, all 0; 0 if there is not that much memory. */
	public static long buffer(long size) {
		long made = Native.bufferNew(size, true);
		if (made != 0) Native.zeroBuffer(made);
		return made;
	}

	/** Gives back an image, a buffer or a kernel, once the frames that use it are done. */
	public static void release(long made) {
		MetalEncoder encoder = MetalEncoder.current();
		if (made != 0 && encoder != null) encoder.releaseLater(made);
	}

	/** All smaller levels from the largest. */
	public static void makeMips(GpuTexture texture) {
		MetalTexture own = (MetalTexture) texture;
		own.encoder.settle(own);
		Native.makeMips(own.handle);
	}

	/** One level as a texture, for a kernel to write. The caller releases it. */
	public static long level(long image, int level) {
		return Native.textureLevels(image, level, 1);
	}

	/** An image with this many levels, not cleared. */
	public static long layered(GpuFormat format, int width, int height, int levels) {
		return Native.textureNew(MetalTexture.FLAT, Formats.pixels(format), width, height, 1, levels, MetalTexture.SHADERS_READ | MetalTexture.SHADERS_WRITE);
	}

	/** Carries out a clear of texture that is still waiting. Before a pass that reads it, so that the pass needn't be interrupted. */
	public static void settle(GpuTexture texture) {
		if (texture instanceof MetalTexture own) own.encoder.settle(own);
	}
}
