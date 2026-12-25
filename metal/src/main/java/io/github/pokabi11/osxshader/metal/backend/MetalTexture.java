// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.backend.common.BaseGpuTexture;
import com.mojang.renderpearl.backend.common.BaseGpuTextureView;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;

/** A texture. The game may close it before the views of it; the memory goes with the last of them. */
final class MetalTexture extends BaseGpuTexture {
	/** The kinds mu_texture knows. */
	static final int FLAT = 0, CUBE = 1, VOLUME = 2;
	/** MTLTextureUsage */
	static final int SHADERS_READ = 1, SHADERS_WRITE = 2, DRAWN_TO = 4;

	final long handle;
	final MetalEncoder encoder;
	/** A clear that was asked for and not carried out (MetalEncoder). */
	@Nullable Vector4fc waitingColour;
	double waitingDepth = Double.NaN;
	private boolean closed;
	private int users = 1;

	private MetalTexture(MetalEncoder encoder, long handle, int usage, String label, GpuFormat format, int width, int height, int layers, int mips) {
		super(usage, label, format, width, height, layers, mips);
		this.encoder = encoder;
		this.handle = handle;
		GpuMemory.remember(this);
	}

	static MetalTexture make(MetalEncoder encoder, String label, int usage, GpuFormat format, int width, int height, int layers, int mips, int kind, boolean shadersWrite) {
		int allowed = SHADERS_READ | (shadersWrite ? SHADERS_WRITE : 0) | ((usage & USAGE_RENDER_ATTACHMENT) != 0 ? DRAWN_TO : 0);
		long handle = Native.textureNew(kind, Formats.pixels(format), width, height, kind == VOLUME ? layers : 1, mips, allowed);
		if (handle == 0) throw new IllegalStateException("Metal made no texture '" + label + "' of " + width + "x" + height + " " + format);
		return new MetalTexture(encoder, handle, usage, label, format, width, height, layers, mips);
	}

	// (the game's own answer is 0 for the small levels of a narrow texture; Metal's levels are never smaller than 1)
	@Override
	public int getWidth(int mip) {
		return Math.max(super.getWidth(mip), 1);
	}

	@Override
	public int getHeight(int mip) {
		return Math.max(super.getHeight(mip), 1);
	}

	@Override
	public boolean isClosed() {
		return this.closed;
	}

	@Override
	public void close() {
		if (this.closed) return;
		this.closed = true;
		this.leave();
	}

	private void leave() {
		if (--this.users > 0) return;
		this.encoder.dropClear(this);
		GpuMemory.forget(this);
		this.encoder.releaseLater(this.handle);
	}

	/** Some or all mip levels. For all of them the texture itself serves. */
	static final class View extends BaseGpuTextureView {
		final long handle;
		private boolean closed;

		View(MetalTexture texture, int firstMip, int mips) {
			super(texture, firstMip, mips);
			boolean all = firstMip == 0 && mips == texture.getMipLevels();
			this.handle = all ? texture.handle : Native.textureLevels(texture.handle, firstMip, mips);
			texture.users++;
		}

		MetalTexture metalTexture() {
			return (MetalTexture) this.texture();
		}

		@Override
		public boolean isClosed() {
			return this.closed;
		}

		@Override
		public void close() {
			if (this.closed) return;
			this.closed = true;
			MetalTexture texture = this.metalTexture();
			if (this.handle != texture.handle) texture.encoder.releaseLater(this.handle);
			texture.leave();
		}
	}
}
