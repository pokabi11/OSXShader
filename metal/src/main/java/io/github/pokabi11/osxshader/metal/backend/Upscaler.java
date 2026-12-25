// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import org.jspecify.annotations.Nullable;

/** Apple's own upscaler (MetalFX): a picture drawn small, made as large as the screen. Render thread only. */
public final class Upscaler {
	/** What the current one is for. An upscaler is made for two sizes and formats. */
	private record Job(int width, int height, Object format, int toWidth, int toHeight, Object toFormat) {
	}

	private static @Nullable Job job;
	private static long scaler;

	private Upscaler() {
	}

	/** All of from onto all of to; false if this can't be done here. */
	public static boolean run(GpuTextureView from, GpuTextureView to) {
		if (!(from instanceof MetalTexture.View small) || !(to instanceof MetalTexture.View large)) return false;
		MetalTexture source = small.metalTexture(), target = large.metalTexture();
		Job wanted = new Job(source.getWidth(0), source.getHeight(0), source.getFormat(), target.getWidth(0), target.getHeight(0), target.getFormat());
		if (!wanted.equals(job)) {
			if (scaler != 0) source.encoder.releaseLater(scaler);
			scaler = Native.upscaler(source.handle, target.handle);
			job = wanted;
			if (scaler == 0) System.out.println("[osxshader] MetalFX doesn't do " + wanted);
		}
		if (scaler == 0) return false;
		source.encoder.settle(source);
		source.encoder.dropClear(target);
		Native.upscale(scaler, source.handle, target.handle);
		return true;
	}
}
