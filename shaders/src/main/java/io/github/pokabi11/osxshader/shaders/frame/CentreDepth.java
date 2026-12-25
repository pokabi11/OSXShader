// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.device.GpuDevice;
import java.nio.ByteOrder;

/**
 * How far away is what the player looks at: the depth in the middle of the picture, for packs that focus on it. It is read a few
 * frames late, because waiting for the graphics chip would cost more than all the rest.
 */
final class CentreDepth implements AutoCloseable {
	/** So many frames can be on their way to the screen, and one more. */
	private static final int LATE = 4;

	private final GpuDevice device;
	private final GpuBuffer[] read = new GpuBuffer[LATE];
	private int frame;

	CentreDepth(GpuDevice device) {
		this.device = device;
	}

	/** Asks for this frame's, and returns the one from {@link #LATE} frames ago; 1 (as far as can be) at first. */
	float next(Picture depth) {
		int slot = this.frame++ % LATE;
		float before = 1;
		if (this.read[slot] == null) {
			this.read[slot] = this.device.createBuffer(() -> "Shader pack centre depth", GpuBuffer.USAGE_COPY_DST | GpuBuffer.USAGE_MAP_READ, GpuFormat.D32_FLOAT.blockSize());
		} else {
			try (var view = this.read[slot].map(true, false)) {
				before = view.data().order(ByteOrder.nativeOrder()).getFloat(0);
			}
		}
		this.device.createCommandEncoder().copyTextureToBuffer(depth.texture, this.read[slot], 0, 0, depth.width() / 2, depth.height() / 2, 1, 1);
		return before >= 0 && before <= 1 ? before : 1;
	}

	@Override
	public void close() {
		for (GpuBuffer one : this.read) if (one != null) one.close();
	}
}
