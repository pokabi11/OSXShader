// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.backend.common.BaseGpuBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/** A buffer in the memory that processor and graphics chip share: mapping it is only a matter of its address. */
class MetalBuffer extends BaseGpuBuffer {
	long handle, address;
	/** The last frame that uses it on the graphics chip. */
	long lastFrame = -1;
	final @Nullable Supplier<String> label;
	private final MetalEncoder encoder;
	private final List<Long> spares = new ArrayList<>();
	private boolean closed, addressGivenOut;

	MetalBuffer(MetalEncoder encoder, long handle, int usage, long size, @Nullable Supplier<String> label) {
		super(usage, size);
		this.encoder = encoder;
		this.label = label;
		this.sitOn(handle);
	}

	private void sitOn(long handle) {
		this.handle = handle;
		this.address = Native.bufferAddress(handle);
	}

	/**
	 * For a write that replaces everything while the chip still reads the old contents: goes on in other memory. The old one
	 * becomes a spare when the chip is done. Not possible once somebody has the address.
	 */
	boolean moveToOtherMemory() {
		if (this.addressGivenOut) return false;
		long old = this.handle;
		this.sitOn(this.spares.isEmpty() ? Native.bufferNew(this.size(), false) : this.spares.removeLast());
		this.lastFrame = -1;
		this.encoder.afterGpuFinishes(() -> {
			if (this.closed) Native.release(old);
			else this.spares.add(old);
		});
		return true;
	}

	@Override
	public GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) {
		if (this.isClosed()) throw new IllegalStateException("The buffer is closed");
		GpuBufferSlice part = this.slice(offset, length);
		this.addressGivenOut = true;
		return new GpuBufferSlice.MappedView(part, MemoryUtil.memByteBuffer(this.address + offset, Math.toIntExact(length)), () -> {
		});
	}

	@Override
	public boolean isClosed() {
		return this.closed;
	}

	@Override
	public void close() {
		if (this.closed) return;
		this.closed = true;
		GpuMemory.forget(this);
		this.encoder.releaseLater(this.handle);
		this.spares.forEach(this.encoder::releaseLater);
		this.spares.clear();
	}

	/** Bytes held, spares included. */
	long held() {
		return this.size() * (1 + this.spares.size());
	}
}
