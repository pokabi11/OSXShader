// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.backend.util.TransientBlockAllocator;
import com.mojang.renderpearl.backend.util.TransientBlockAllocator.Allocator;
import java.nio.ByteBuffer;
import java.util.List;
import org.lwjgl.system.MemoryUtil;

/**
 * Memory for one frame, handed out from blocks by the game's own allocator. The interface tells staging memory, chip memory and
 * mapped chip memory apart; here they are the same thing.
 */
final class MetalTransientMemory implements TransientMemory {
	private static final long BLOCK = 1 << 20;

	private final MetalEncoder encoder;
	private final TransientBlockAllocator<Allocator.CpuBlock> plain = new TransientBlockAllocator<>(BLOCK, 16, Allocator.CpuBlock.memalloc());
	private final TransientBlockAllocator<Block> shared;

	MetalTransientMemory(MetalEncoder encoder) {
		this.encoder = encoder;
		// (a Metal buffer starts on a memory page: no alignment inside a block is too much)
		this.shared = new TransientBlockAllocator<>(BLOCK, Long.MAX_VALUE, Allocator.create(size -> new Block(Native.bufferNew(size, false), size), b -> Native.release(b.handle)));
	}

	/** The frame is recorded: its blocks can be used again when the chip is done with it. */
	void nextFrame() {
		this.plain.rotate().run();
		this.encoder.afterGpuFinishes(this.shared.rotate());
	}

	private static final class Block implements Allocator.Block {
		final long handle, size;
		private FrameBuffer lent;

		Block(long handle, long size) {
			this.handle = handle;
			this.size = size;
		}

		@Override
		public boolean suboptimal() {
			return false;
		}
	}

	/** A block as the game sees it, for one frame. */
	private final class FrameBuffer extends MetalBuffer {
		private final long frame = MetalTransientMemory.this.encoder.frames.recording();

		FrameBuffer(Block block, int usage) {
			super(MetalTransientMemory.this.encoder, block.handle, usage, block.size, null);
		}

		@Override
		public boolean isClosed() {
			return this.frame != MetalTransientMemory.this.encoder.frames.recording();
		}

		@Override
		public void close() {
		}

		@Override
		boolean moveToOtherMemory() {
			return false;
		}

		@Override
		public GpuBufferSlice.MappedView map(long offset, long length, boolean read, boolean write) {
			throw new IllegalStateException("Memory of one frame can't be mapped");
		}
	}

	private GpuBufferSlice.MappedView take(long size, long alignment, int usage, long atLeast, long element) {
		TransientBlockAllocator.Allocation<Block> place = this.shared.allocate(size, alignment, atLeast, element);
		Block block = place.block();
		if (block.lent == null || block.lent.isClosed() || block.lent.usage() != usage) block.lent = new FrameBuffer(block, usage);
		ByteBuffer bytes = MemoryUtil.memByteBuffer(block.lent.address + place.offset(), Math.toIntExact(place.size()));
		return new GpuBufferSlice.MappedView(new GpuBufferSlice(block.lent, place.offset(), place.size()), bytes, () -> {
		});
	}

	/** The pieces one after the other, each aligned; what doesn't fit into the memory we got is left out, as the interface allows. */
	private GpuBufferSlice fill(List<ByteBuffer> pieces, long alignment, int usage, long atLeast, long element) {
		long size = 0;
		for (ByteBuffer piece : pieces) size = aligned(size, alignment) + piece.remaining();
		GpuBufferSlice.MappedView place = this.take(aligned(size, alignment), alignment, usage, atLeast, element);
		long start = MemoryUtil.memAddress(place.data()), room = place.slice().length(), at = 0;
		for (ByteBuffer piece : pieces) {
			at = aligned(at, alignment);
			if (at >= room) break;
			MemoryUtil.memCopy(MemoryUtil.memAddress(piece), start + at, Math.min(piece.remaining(), room - at));
			at += piece.remaining();
		}
		return place.slice();
	}

	private static long aligned(long value, long alignment) {
		return Math.ceilDiv(value, alignment) * alignment;
	}

	private List<GpuBufferSlice> fillEach(List<ByteBuffer> pieces, long alignment, int usage) {
		return pieces.stream().map(piece -> this.fill(List.of(piece), alignment, usage, piece.remaining(), 1)).toList();
	}

	@Override
	public ByteBuffer allocateCpu(long size, long alignment, long atLeast, long element) {
		var place = this.plain.allocate(size, alignment, atLeast, element);
		return MemoryUtil.memByteBuffer(place.block().address() + place.offset(), Math.toIntExact(place.size()));
	}

	@Override
	public GpuBufferSlice.MappedView allocateStaging(long size, long alignment, @GpuBuffer.Usage int usage, long atLeast, long element) {
		return this.take(size, alignment, usage, atLeast, element);
	}

	@Override
	public GpuBufferSlice allocateGpu(long size, long alignment, @GpuBuffer.Usage int usage, long atLeast, long element) {
		return this.take(size, alignment, usage, atLeast, element).slice();
	}

	@Override
	public GpuBufferSlice.MappedView allocateGpuMapped(long size, long alignment, @GpuBuffer.Usage int usage, long atLeast, long element) {
		return this.take(size, alignment, usage, atLeast, element);
	}

	@Override
	public GpuBufferSlice uploadStaging(List<ByteBuffer> pieces, long alignment, @GpuBuffer.Usage int usage, long atLeast, long element) {
		return this.fill(pieces, alignment, usage, atLeast, element);
	}

	@Override
	public GpuBufferSlice uploadGpu(List<ByteBuffer> pieces, long alignment, @GpuBuffer.Usage int usage, long atLeast, long element) {
		return this.fill(pieces, alignment, usage, atLeast, element);
	}

	@Override
	public List<GpuBufferSlice> multiUploadStaging(List<ByteBuffer> pieces, long alignment, @GpuBuffer.Usage int usage) {
		return this.fillEach(pieces, alignment, usage);
	}

	@Override
	public List<GpuBufferSlice> multiUploadGpu(List<ByteBuffer> pieces, long alignment, @GpuBuffer.Usage int usage) {
		return this.fillEach(pieces, alignment, usage);
	}
}
