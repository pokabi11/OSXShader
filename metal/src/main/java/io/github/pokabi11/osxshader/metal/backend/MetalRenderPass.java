// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.backend.api.BackendRenderPipeline;
import com.mojang.renderpearl.backend.api.RenderPassBackend;
import com.mojang.renderpearl.util.TextureViewAndSampler;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryUtil;

/**
 * The drawing inside a pass. Everything set here is remembered, for two reasons: the game sends every uniform again with each
 * pipeline, and most of them are already in place; and a pass that had to be interrupted is put back as it was.
 * One object serves all passes, one after the other.
 */
final class MetalRenderPass implements RenderPassBackend {
	private static final int VERTEX_BUFFERS = MetalPipeline.BUFFERS - MetalPipeline.FIRST_VERTICES;

	private record Area(int x, int y, int width, int height) {
	}

	private final MetalEncoder encoder;
	private RenderPassDescriptor descriptor;
	private Targets targets;
	private int part;

	private @Nullable MetalPipeline pipeline;
	private boolean skipped;
	/** What the next draw needs, by the uniform's number. */
	private Object[] wanted = new Object[64];
	/** The uniforms below this number may not be in place yet. */
	private int unchecked;
	/** What Metal has, by slot. */
	private final Object[] buffers = new Object[MetalPipeline.CONSTANTS], textures = new Object[PackLink.textureLimit()], samplers = new Object[MetalPipeline.SAMPLERS];
	private final GpuBufferSlice[] vertexBuffers = new GpuBufferSlice[VERTEX_BUFFERS];
	private @Nullable GpuBuffer indexBuffer;
	private boolean wideIndices;
	private Area scissor, viewport;
	private long constants = MemoryUtil.nmemAllocChecked(256);
	private int constantsRoom = 256, constantsLength;

	MetalRenderPass(MetalEncoder encoder) {
		this.encoder = encoder;
	}

	void begin(RenderPassDescriptor descriptor, Targets targets) {
		this.descriptor = descriptor;
		this.targets = targets;
		this.part = 0;
		this.indexBuffer = null;
		this.constantsLength = 0;
		Arrays.fill(this.vertexBuffers, null);
		this.beginPart();
	}

	private void beginPart() {
		this.pipeline = null;
		this.unchecked = 0;
		Arrays.fill(this.wanted, null);
		this.forgetSlots();
		// (always set: Metal's encoder may be the one of the pass before)
		this.setViewport(0, 0, this.targets.width(), this.targets.height());
		this.disableScissor();
	}

	private void forgetSlots() {
		Arrays.fill(this.buffers, null);
		Arrays.fill(this.textures, null);
		Arrays.fill(this.samplers, null);
	}

	@Override
	public void nextSubpass() {
		this.encoder.openPart(this.descriptor, ++this.part);
		this.beginPart();
		this.setBuffersAgain();
	}

	/** Sets everything once more, in a Metal encoder that starts empty. */
	void setAgain() {
		Native.view(this.viewport.x, this.viewport.y, this.viewport.width, this.viewport.height);
		Native.crop(this.scissor.x, this.scissor.y, this.scissor.width, this.scissor.height);
		this.setBuffersAgain();
		this.forgetSlots();
		if (this.pipeline == null) return;
		this.apply(this.pipeline);
		this.unchecked = this.pipeline.slots.size();
	}

	private void setBuffersAgain() {
		for (int slot = 0; slot < VERTEX_BUFFERS; slot++) this.setVertexBuffer(slot, this.vertexBuffers[slot]);
		if (this.indexBuffer != null) this.setIndexBuffer(this.indexBuffer, this.wideIndices ? IndexType.INT : IndexType.SHORT);
		if (this.constantsLength > 0) Native.useBytes(MetalPipeline.CONSTANTS, this.constants, this.constantsLength);
	}

	@Override
	public void setPipeline(BackendRenderPipeline chosen) {
		MetalPipeline next = (MetalPipeline) chosen;
		int count = next.slots.size();
		if (count > this.wanted.length) this.wanted = new Object[count];
		if (next != this.pipeline) {
			this.apply(next);
			this.pipeline = next;
			this.skipped = Measure.skips(next.name);
		}
		Arrays.fill(this.wanted, 0, count, null);
		this.unchecked = count;
	}

	private void apply(MetalPipeline p) {
		Native.usePipeline(p.handle, p.depthTest, p.hideBacks, p.lines, p.bias, p.slopeBias, p.shape);
		for (PackLink.Extra extra : p.extras) {
			long object = extra.current().getAsLong();
			if (object == 0) continue;
			if (extra.kind() == PackLink.Kind.BUFFER) Native.useBuffer(extra.slot(), object, 0);
			else Native.useTexture(extra.slot(), object);
		}
	}

	@Override
	public void setUniform(int number, Object value) {
		this.wanted[number] = value;
		if (number >= this.unchecked) this.unchecked = number + 1;
	}

	@Override
	public void pushConstants(ByteBuffer values) {
		// (the shader's structure ends at a multiple of 16)
		int given = values.remaining(), length = Math.ceilDiv(given, 16) * 16;
		if (length > this.constantsRoom) {
			this.constants = MemoryUtil.nmemReallocChecked(this.constants, length);
			this.constantsRoom = length;
		}
		MemoryUtil.memCopy(MemoryUtil.memAddress(values), this.constants, given);
		MemoryUtil.memSet(this.constants + given, 0, length - given);
		this.constantsLength = length;
		Native.useBytes(MetalPipeline.CONSTANTS, this.constants, length);
	}

	@Override
	public void setVertexBuffer(int slot, @Nullable GpuBufferSlice vertices) {
		if (vertices == null) return;
		if (slot >= VERTEX_BUFFERS) throw new IllegalArgumentException("Vertex buffer " + slot + ": there are only " + VERTEX_BUFFERS);
		this.vertexBuffers[slot] = vertices;
		Native.useVertices(MetalPipeline.FIRST_VERTICES + slot, this.encoder.use(vertices.buffer()).handle, vertices.offset());
	}

	@Override
	public void setIndexBuffer(GpuBuffer indices, IndexType type) {
		this.indexBuffer = indices;
		this.wideIndices = type == IndexType.INT;
		Native.useIndices(this.encoder.use(indices).handle, this.wideIndices);
	}

	@Override
	public void setViewport(int x, int y, int width, int height) {
		this.viewport = new Area(x, y, width, height);
		Native.view(x, y, width, height);
	}

	@Override
	public void enableScissor(int x, int y, int width, int height) {
		this.scissor = new Area(x, y, width, height);
		Native.crop(x, y, width, height);
	}

	@Override
	public void disableScissor() {
		RenderPass.RenderArea all = this.descriptor.renderArea();
		this.enableScissor(all.x(), all.y(), all.width(), all.height());
	}

	/** Puts the uniforms in place. False: this draw is left out (a measurement). */
	private boolean ready() {
		if (this.skipped) return false;
		if (this.unchecked == 0) return true;
		if (this.pipeline == null) throw new IllegalStateException("Nothing can be drawn before a pipeline is set");
		if (this.encoder.clearsWaiting()) {
			for (int i = this.unchecked - 1; i >= 0; i--) {
				MetalTexture read = textureOf(this.wanted[i]);
				if (read != null) this.encoder.settle(read);
			}
		}
		int count = Math.min(this.unchecked, this.pipeline.slots.size());
		for (int i = 0; i < count; i++) {
			MetalPipeline.Slot slot = this.pipeline.slots.get(i);
			if (this.wanted[i] == null) throw new IllegalStateException(this.pipeline.name + " needs a value for " + slot.uniform().name());
			this.put(slot, this.wanted[i]);
		}
		this.unchecked = 0;
		return true;
	}

	private static @Nullable MetalTexture textureOf(@Nullable Object value) {
		GpuTextureView view = value instanceof TextureViewAndSampler both ? both.view() : value instanceof GpuTextureView alone ? alone : null;
		return view == null ? null : ((MetalTexture.View) view).metalTexture();
	}

	private static boolean replace(Object[] slots, int slot, Object value) {
		if (value.equals(slots[slot])) return false;
		slots[slot] = value;
		return true;
	}

	private void put(MetalPipeline.Slot slot, Object value) {
		switch (slot.uniform().type()) {
			case UNIFORM_BUFFER -> {
				GpuBufferSlice slice = (GpuBufferSlice) value;
				if (replace(this.buffers, slot.number(), slice)) Native.useBuffer(slot.number(), this.encoder.use(slice.buffer()).handle, slice.offset());
			}
			case TEXEL_BUFFER -> this.putTexture(slot, this.encoder.texels.of((GpuBufferSlice) value, slot.uniform().gpuFormat()));
			case INPUT_ATTACHMENT -> this.putTexture(slot, ((MetalTexture.View) value).handle);
			case COMBINED_IMAGE_SAMPLER -> {
				TextureViewAndSampler both = (TextureViewAndSampler) value;
				this.putTexture(slot, ((MetalTexture.View) both.view()).handle);
				if (slot.sampler() >= 0 && replace(this.samplers, slot.sampler(), both.sampler())) Native.useSampler(slot.sampler(), ((MetalSampler) both.sampler()).handle());
			}
		}
	}

	private void putTexture(MetalPipeline.Slot slot, long texture) {
		if (replace(this.textures, slot.number(), texture)) Native.useTexture(slot.number(), texture);
	}

	@Override
	public void draw(int vertices, int instances, int firstVertex, int firstInstance) {
		if (this.ready()) Native.draw(firstVertex, vertices, firstInstance, instances);
	}

	@Override
	public void multiDraw(IntBuffer draws, int instances, int firstInstance, int count) {
		if (this.ready()) Native.draws(MemoryUtil.memAddress(draws), count, firstInstance, instances);
	}

	@Override
	public void multiDraw(IntBuffer firstVertices, IntBuffer vertices, int count) {
		if (this.ready()) Native.drawsApart(MemoryUtil.memAddress(firstVertices), MemoryUtil.memAddress(vertices), count);
	}

	@Override
	public void drawIndirect(GpuBufferSlice commands, int count) {
		if (this.ready()) Native.drawsFrom(this.encoder.use(commands.buffer()).handle, commands.offset(), count, false);
	}

	@Override
	public void drawIndexed(int indices, int instances, int firstIndex, int vertexOffset, int firstInstance) {
		if (this.ready()) Native.drawIndexed(firstIndex, indices, vertexOffset, firstInstance, instances);
	}

	@Override
	public void multiDrawIndexed(IntBuffer draws, int instances, int firstInstance, int count) {
		if (this.ready()) Native.drawsIndexed(MemoryUtil.memAddress(draws), count, firstInstance, instances);
	}

	@Override
	public void multiDrawIndexed(PointerBuffer indexOffsets, IntBuffer indices, IntBuffer vertexOffsets, int count) {
		if (this.ready()) Native.drawsIndexedApart(MemoryUtil.memAddress(indexOffsets), MemoryUtil.memAddress(indices),
			MemoryUtil.memAddress(vertexOffsets), count);
	}

	@Override
	public void drawIndexedIndirect(GpuBufferSlice commands, int count) {
		if (this.ready()) Native.drawsFrom(this.encoder.use(commands.buffer()).handle, commands.offset(), count, true);
	}

	@Override
	public void pushDebugGroup(Supplier<String> label) {
	}

	@Override
	public void popDebugGroup() {
	}

	@Override
	public void writeTimestamp(GpuQueryPool pool, int index) {
	}
}
