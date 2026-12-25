// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.buffers.TransientMemory;
import com.mojang.renderpearl.api.commands.GpuFence;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.CommandEncoderBackend;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import it.unimi.dsi.fastutil.bytes.ByteList;
import java.nio.ByteBuffer;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * Records the game's drawing, one command buffer a frame. Metal keeps the order of reads and writes itself.
 *
 * <p>A clear is not carried out when the game asks for it. It waits with its texture until the next pass that draws there,
 * which then starts with that value and costs nothing extra; only a texture that is read first gets it written on its own.
 */
final class MetalEncoder implements CommandEncoderBackend {
	/** Up to this size a copy between two resting buffers is done by the processor. */
	private static final int SMALL = 1 << 18;

	private static @Nullable MetalEncoder current;

	final FrameQueue frames = new FrameQueue();
	final TexelViews texels = new TexelViews(this);
	private final PassTimes times;
	private final MetalTransientMemory memory;
	private final MetalRenderPass pass = new MetalRenderPass(this);
	private final Targets targets = new Targets(), clearing = new Targets();
	private final Set<MetalTexture> waitingClears = new LinkedHashSet<>();
	private boolean drawing;

	MetalEncoder() {
		current = this;
		this.memory = new MetalTransientMemory(this);
		this.times = new PassTimes(this);
	}

	/** The one there is; null when the game draws with another renderer. */
	static @Nullable MetalEncoder current() {
		return current;
	}

	// Frames

	@Override
	public void submit() {
		if (this.drawing) throw new IllegalStateException("A render pass is still open");
		this.memory.nextFrame();
		this.texels.nextFrame();
		this.times.beforeSending();
		long commands = Native.send();
		this.times.sent(commands);
		this.frames.sent(commands);
	}

	@Override
	public TransientMemory transientMemory() {
		return this.memory;
	}

	@Override
	public GpuFence createFence() {
		// With nothing recorded since the last frame was sent, that frame is all there is to wait for.
		long number = this.frames.recording() - (Native.nothingRecorded() ? 1 : 0);
		return new GpuFence() {
			@Override
			public boolean awaitCompletion(long timeout) {
				if (number == MetalEncoder.this.frames.recording() && timeout != 0) throw new IllegalStateException("This frame has not been submitted yet");
				return MetalEncoder.this.frames.reached(number, timeout != 0);
			}

			@Override
			public void close() {
			}
		};
	}

	/** buffer, noted as used by the frame being recorded. Everything the graphics chip is to read or write goes through here. */
	MetalBuffer use(GpuBuffer buffer) {
		MetalBuffer own = (MetalBuffer) buffer;
		own.lastFrame = this.frames.recording();
		return own;
	}

	private boolean resting(MetalBuffer buffer) {
		return this.frames.finished(buffer.lastFrame);
	}

	void releaseLater(long handle) {
		this.frames.afterwards(() -> Native.release(handle));
	}

	void afterGpuFinishes(Runnable task) {
		this.frames.afterwards(task);
	}

	void waitIdle() {
		this.frames.drain();
	}

	@Override
	public void writeTimestamp(GpuQueryPool pool, int index) {
	}

	// Passes

	@Override
	public RenderPassBackend createRenderPass(RenderPassDescriptor descriptor) {
		this.openPart(descriptor, 0);
		this.drawing = true;
		this.pass.begin(descriptor, this.targets);
		return this.pass;
	}

	/**
	 * Opens one subpass. Metal has none: each is a pass of its own, and what it reads from the ones before it comes as textures.
	 */
	void openPart(RenderPassDescriptor descriptor, int part) {
		RenderPassLayout.Subpass layout = descriptor.layout().subpass(part);
		ByteList colours = layout.colorAttachments();
		this.targets.begin(colours.size(), descriptor.renderArea().width(), descriptor.renderArea().height());
		for (int slot = 0; slot < colours.size(); slot++) {
			int index = colours.getByte(slot);
			if (index < 0) continue;
			RenderPassDescriptor.Attachment attachment = descriptor.attachments().get(index);
			MetalTexture.View view = (MetalTexture.View) attachment.textureView();
			boolean fresh = !drawnBefore(descriptor, index, part);
			Vector4fc fill = this.takeClear(view);
			if (fresh && attachment.clearValue() != null) fill = attachment.clearValue().color();
			boolean covered = fresh && !attachment.load() && descriptor.renderArea().fillsTexture(view);
			this.targets.colour(slot, view.handle, view.getWidth(0), view.getHeight(0), fill, covered);
		}
		int index = layout.depthStencilAttachment();
		if (index >= 0) {
			RenderPassDescriptor.Attachment attachment = descriptor.attachments().get(index);
			MetalTexture.View view = (MetalTexture.View) attachment.textureView();
			double fill = this.takeDepthClear(view);
			if (attachment.clearValue() != null && !drawnBefore(descriptor, index, part)) fill = attachment.clearValue().depth();
			this.targets.depth(view.handle, view.getWidth(0), view.getHeight(0), fill);
		}
		if (this.targets.open()) this.times.opened(descriptor.label());
	}

	private static boolean drawnBefore(RenderPassDescriptor descriptor, int attachment, int part) {
		List<RenderPassLayout.Subpass> parts = descriptor.layout().subpasses().subList(0, part);
		return parts.stream().anyMatch(p -> p.depthStencilAttachment() == attachment || p.colorAttachments().contains((byte) attachment));
	}

	@Override
	public void submitRenderPass() {
		if (!this.drawing) throw new IllegalStateException("No render pass is open");
		this.drawing = false;
	}

	/** Compute work comes next. It reads textures we aren't told of, so no clear may be waiting. */
	void openCompute() {
		if (this.drawing) throw new IllegalStateException("Compute work can't start inside a pass");
		this.settleAll();
		if (!Native.compute()) this.times.opened(() -> "compute");
	}

	// Clears

	private void clearLater(MetalTexture texture, @Nullable Vector4fc colour, double depth) {
		texture.waitingColour = colour;
		texture.waitingDepth = depth;
		this.waitingClears.add(texture);
		if (texture.getMipLevels() == 1) Native.lose(texture.handle);
		else this.settle(texture);  // (only level 0 is meant, and whoever draws into another one would take the clear for theirs)
	}

	private @Nullable Vector4fc takeClear(MetalTexture.View view) {
		MetalTexture texture = view.metalTexture();
		Vector4fc colour = texture.waitingColour;
		if (colour != null) this.dropClear(texture);
		return colour;
	}

	private double takeDepthClear(MetalTexture.View view) {
		MetalTexture texture = view.metalTexture();
		double depth = texture.waitingDepth;
		if (!Double.isNaN(depth)) this.dropClear(texture);
		return depth;
	}

	/** Something is about to overwrite all of texture: its clear is not needed any more. */
	void dropClear(MetalTexture texture) {
		texture.waitingColour = null;
		texture.waitingDepth = Double.NaN;
		this.waitingClears.remove(texture);
	}

	boolean clearsWaiting() {
		return !this.waitingClears.isEmpty();
	}

	/** Carries out texture's waiting clear, because it is about to be read. An open pass is interrupted and continued. */
	void settle(MetalTexture texture) {
		if (!this.waitingClears.contains(texture)) return;
		if (texture.waitingColour != null) {
			this.clearing.begin(1, 0, 0);
			this.clearing.colour(0, texture.handle, texture.getWidth(0), texture.getHeight(0), texture.waitingColour, false);
		} else {
			this.clearing.begin(0, 0, 0);
			this.clearing.depth(texture.handle, texture.getWidth(0), texture.getHeight(0), texture.waitingDepth);
		}
		this.dropClear(texture);
		if (this.clearing.open()) this.times.opened(() -> "clear");
		if (!this.drawing) return;
		this.targets.keepAll();
		if (this.targets.open()) this.times.opened(() -> "after a clear");
		this.pass.setAgain();
	}

	void settleAll() {
		for (MetalTexture texture : List.copyOf(this.waitingClears)) {
			if (texture.isClosed()) this.dropClear(texture);
			else this.settle(texture);
		}
	}

	@Override
	public void clearColorTexture(GpuTexture texture, Vector4fc colour) {
		this.clearLater((MetalTexture) texture, colour, Double.NaN);
	}

	@Override
	public void clearDepthTexture(GpuTexture texture, double depth) {
		this.clearLater((MetalTexture) texture, null, depth);
	}

	@Override
	public void clearColorAndDepthTextures(GpuTexture colourTexture, Vector4fc colour, GpuTexture depthTexture, double depth) {
		this.clearColorTexture(colourTexture, colour);
		this.clearDepthTexture(depthTexture, depth);
	}

	@Override
	public void clearStencilTexture(GpuTexture texture, byte value) {
		throw new UnsupportedOperationException("This renderer has no stencil buffer");
	}

	// Copies

	/**
	 * Processor and graphics chip share their memory, so a buffer at rest is written directly. One in use, if all of it is
	 * replaced, gets other memory; for the rest the chip copies the bytes at this point of the frame.
	 */
	@Override
	public void writeToBuffer(GpuBufferSlice destination, ByteBuffer data) {
		MetalBuffer to = (MetalBuffer) destination.buffer();
		int length = data.remaining();
		boolean all = length == to.size() && length <= SMALL;
		if (this.resting(to) || all && to.moveToOtherMemory()) {
			MemoryUtil.memCopy(MemoryUtil.memAddress(data), to.address + destination.offset(), length);
			return;
		}
		GpuBufferSlice from = this.memory.uploadStaging(data, 4, GpuBuffer.USAGE_COPY_SRC);
		Native.copy(this.use(from.buffer()).handle, from.offset(), this.use(to).handle, destination.offset(), length);
	}

	@Override
	public void copyToBuffer(GpuBufferSlice source, GpuBufferSlice destination) {
		MetalBuffer from = (MetalBuffer) source.buffer(), to = (MetalBuffer) destination.buffer();
		if (source.length() <= SMALL && this.resting(from) && this.resting(to)) {
			MemoryUtil.memCopy(from.address + source.offset(), to.address + destination.offset(), source.length());
			return;
		}
		Native.copy(this.use(from).handle, source.offset(), this.use(to).handle, destination.offset(), source.length());
	}

	@Override
	public void writeToTexture(GpuTexture destination, ByteBuffer source, int mip, int layer, int x, int y, int width, int height) {
		GpuBufferSlice from = this.memory.uploadStaging(source, 16, GpuBuffer.USAGE_COPY_SRC);
		this.copyBufferToTexture(from, 0, 0, width, height, destination, x, y, width, height, mip, layer);
	}

	@Override
	public void copyBufferToTexture(GpuBufferSlice source, int sourceX, int sourceY, int sourceWidth, int sourceHeight, GpuTexture destination,
		int x, int y, int width, int height, int mip, int layer) {
		MetalTexture to = (MetalTexture) destination;
		this.settle(to);
		int pixel = to.getFormat().blockSize(), row = sourceWidth * pixel;
		long start = source.offset() + (long) sourceY * row + (long) sourceX * pixel;
		Native.copyIn(this.use(source.buffer()).handle, start, row, to.handle, layer, mip, x, y, width, height, 1);
	}

	/** All of a 3D texture, slice after slice. */
	void fillVolume(MetalTexture volume, ByteBuffer source, int width, int height, int depth) {
		GpuBufferSlice from = this.memory.uploadStaging(source, 16, GpuBuffer.USAGE_COPY_SRC);
		Native.copyIn(this.use(from.buffer()).handle, from.offset(), width * volume.getFormat().blockSize(), volume.handle, 0, 0, 0, 0, width, height, depth);
	}

	@Override
	public void copyTextureToBuffer(GpuTexture source, GpuBuffer destination, long offset, int mip, int x, int y, int width, int height) {
		MetalTexture from = (MetalTexture) source;
		this.settle(from);
		Native.copyOut(from.handle, mip, x, y, width, height, this.use(destination).handle, offset, width * from.getFormat().blockSize());
	}

	@Override
	public void copyTextureToTexture(GpuTexture source, GpuTexture destination, int mip, int x, int y, int sourceX, int sourceY, int width, int height) {
		MetalTexture from = (MetalTexture) source, to = (MetalTexture) destination;
		this.settle(from);
		this.settle(to);
		Native.copyPicture(from.handle, sourceX, sourceY, to.handle, x, y, width, height, mip);
	}

	/** Puts the finished picture on the window's next image. */
	void present(long drawable, GpuTextureView picture) {
		MetalTexture.View view = (MetalTexture.View) picture;
		this.settle(view.metalTexture());
		Native.show(drawable, view.handle);
	}
}
