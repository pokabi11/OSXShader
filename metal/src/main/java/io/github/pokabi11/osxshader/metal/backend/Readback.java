// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.textures.GpuTexture;

/** A texture copied to a buffer, and what to run once the GPU has done it (26.4 dropped the callback from the game's own copy). */
public final class Readback {
	private Readback() {
	}

	public static void copy(CommandEncoder encoder, GpuTexture source, GpuBuffer destination, long offset, Runnable done, int mip) {
		encoder.copyTextureToBuffer(source, destination, offset, mip);
		MetalEncoder.current().afterGpuFinishes(done);
	}
}
