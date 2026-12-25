// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import io.github.pokabi11.osxshader.metal.backend.Measure;
import io.github.pokabi11.osxshader.metal.backend.Resources;

/** A picture on the graphics chip: something a pack draws into, or that came with it. */
final class Picture implements AutoCloseable {
	private static final int ANY_USE = GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT;

	final GpuTexture texture;
	/** All of it, to be read. */
	final GpuTextureView whole;
	private final GpuTextureView[] levels;
	/** Whether the smaller levels still show the same as the first. */
	boolean levelsFit;

	/** pixelwise: programs also write single pixels of it, as an image. */
	Picture(GpuDevice device, String name, GpuFormat format, int width, int height, int levels, boolean pixelwise) {
		this(device, pixelwise ? Resources.writable("shader pack " + name, ANY_USE, format, width, height, levels)
			: device.createTexture("shader pack " + name, ANY_USE, format, width, height, 1, levels));
	}

	Picture(GpuDevice device, GpuTexture texture) {
		this.texture = texture;
		this.whole = device.createTextureView(texture);
		this.levels = new GpuTextureView[texture.getMipLevels()];
		// (views of one level are for drawing into it, which nobody does with a picture that has depth)
		if (texture.getDepthOrLayers() == 1) for (int i = 0; i < this.levels.length; i++) this.levels[i] = device.createTextureView(texture, i, 1);
	}

	static int levels(int width, int height) {
		return 32 - Integer.numberOfLeadingZeros(Math.max(width, height));
	}

	GpuTextureView level(int level) {
		return this.levels[level];
	}

	int width() {
		return this.texture.getWidth(0);
	}

	int height() {
		return this.texture.getHeight(0);
	}

	long handle() {
		return Measure.handle(this.texture);
	}

	@Override
	public void close() {
		for (GpuTextureView level : this.levels) if (level != null) level.close();
		this.whole.close();
		this.texture.close();
	}
}
