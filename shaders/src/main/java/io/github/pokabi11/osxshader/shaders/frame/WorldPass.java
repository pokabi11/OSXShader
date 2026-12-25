// Original code of this project.
package io.github.pokabi11.osxshader.shaders.frame;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.frontend.FrontendRenderPipeline;
import io.github.pokabi11.osxshader.shaders.chunk.PackPipelines;
import io.github.pokabi11.osxshader.shaders.mobs.Drawing;
import io.github.pokabi11.osxshader.shaders.mobs.Who;
import io.github.pokabi11.osxshader.shaders.shadow.ShadowPass;
import io.github.pokabi11.osxshader.shaders.library.PackSwitch;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.renderer.RenderPassLayouts;
import org.jspecify.annotations.Nullable;
import org.lwjgl.PointerBuffer;

/**
 * What the game draws the world into while a pack is on. To the game it is one pass. In truth programs of a pack draw into different
 * pictures, so there are several, opened when something is drawn and closed when the next program needs others. All that the game
 * has set is kept here and set again in each of them.
 */
public final class WorldPass implements RenderPass {
	/** By this the game's requests for pipelines are recognised: see {@link StandIn}. */
	public static final RenderPassLayout.Subpass WORLD = RenderPassLayout.simple("Shader pack world", GpuFormat.RGBA8_UNORM, GpuFormat.D32_FLOAT).subpass(0);
	private static final int BUFFERS = 4;

	private record Indices(GpuBuffer buffer, IndexType type) {
	}

	private record Area(int x, int y, int width, int height) {
	}

	private final ActivePack pack;
	private final RenderPassLayout layout;
	private final Map<String, GpuBufferSlice> data = new LinkedHashMap<>();
	private final Map<String, Feed.Shown> shown = new LinkedHashMap<>();
	private final GpuBufferSlice[] corners = new GpuBufferSlice[BUFFERS];
	private final Deque<Supplier<String>> groups = new ArrayDeque<>();
	private @Nullable Indices indices;
	private @Nullable ByteBuffer constants;
	private @Nullable Area viewport, scissor;
	/** The one that is open now. */
	private @Nullable RenderPass real;
	/** What draws next, or null if that is to be left out. */
	private @Nullable ReadyProgram program;
	/** What the open pass is set to. */
	private Feed.@Nullable State state;
	private boolean closed;

	public WorldPass(ActivePack pack) {
		this(pack, RenderPassLayouts.COLOR_DEPTH);
	}

	public WorldPass(ActivePack pack, RenderPassLayout layout) {
		this.pack = pack;
		this.layout = layout;
		pack.opened(this);
	}

	@Override
	public void setPipeline(CompiledRenderPipeline theirs) {
		ReadyProgram next = null;
		try {
			if (!(theirs instanceof StandIn(RenderPipeline original))) throw new IllegalStateException("Something draws in the world with a pipeline made for another place: " + theirs);
			if (!this.pack.inShadow() || !ShadowPass.leavesOut(original))
				next = this.pack.world(new WorldDraw(original, this.pack.inHand(), this.pack.inShadow(), Drawing.drawn().kind() == Who.Kind.BLOCK));
		} catch (RuntimeException failure) {
			PackSwitch.frameFailed(failure);
		}
		this.program = next != null && next.draws() && !ActivePack.skip.contains(next.name()) ? next : null;
	}

	/** Everything that is drawn comes through here. If it fails the game must be able to finish its frame; then the pack is taken off. */
	private void draw(Consumer<RenderPass> how) {
		if (this.closed) throw new IllegalStateException("This pass is closed");
		if (this.program == null) return;
		try {
			how.accept(this.ready(this.program));
		} catch (RuntimeException failure) {
			PackSwitch.frameFailed(failure);
			this.program = null;
		}
	}

	private RenderPass ready(ReadyProgram program) {
		Feed feed = this.pack.feed();
		ReadyProgram before = this.state == null ? null : this.state.program();
		if (before != null && before != program && (!before.sameTargets(program) || feed.mustPrepare(program))) this.suspend();
		if (this.real == null) {
			this.real = this.pack.open(program);
			this.setAll(this.real);
		}
		Feed.State now = feed.state(program, this.shown);
		if (this.state == null || this.state.program() != program) {
			this.real.setPipeline(program.pipeline);
			if (this.constants != null && takesConstants(program.pipeline)) this.real.pushConstants(this.constants.duplicate());
			feed.pictures(program, this.real, this.shown);
			feed.values(now, this.real);
		} else if (!now.equals(this.state)) {
			feed.values(now, this.real);
		}
		this.state = now;
		return this.real;
	}

	private static boolean takesConstants(CompiledRenderPipeline pipeline) {
		return pipeline instanceof FrontendRenderPipeline known && known.pushConstantSize() > 0;
	}

	private void setAll(RenderPass pass) {
		this.groups.forEach(pass::pushDebugGroup);
		this.data.forEach(pass::setUniform);
		this.shown.forEach((name, shown) -> pass.setUniform(name, shown.picture(), shown.how()));
		for (int slot = 0; slot < BUFFERS; slot++) if (this.corners[slot] != null) pass.setVertexBuffer(slot, this.corners[slot]);
		if (this.indices != null) pass.setIndexBuffer(this.indices.buffer, this.indices.type);
		if (this.viewport != null) pass.setViewport(this.viewport.x, this.viewport.y, this.viewport.width, this.viewport.height);
		if (this.scissor != null) pass.enableScissor(this.scissor.x, this.scissor.y, this.scissor.width, this.scissor.height);
	}

	/** Closes what is open, so that something else can be done. Drawing goes on afterwards as if nothing had been. */
	public void suspend() {
		if (this.real == null) return;
		for (int i = 0; i < this.groups.size(); i++) this.real.popDebugGroup();
		this.real.close();
		this.real = null;
		this.state = null;
	}

	/** The depth that is drawn with now, if any. */
	public @Nullable GpuTexture depth() {
		return this.program == null || this.program.depth < 0 ? null : this.pack.pictures().depth(this.program.depth).texture;
	}

	/** Keeps something for the passes to come, and sets it in the one that is open. */
	private void set(Consumer<RenderPass> how) {
		if (this.real != null) how.accept(this.real);
	}

	@Override
	public void setUniform(String name, GpuTextureView picture, GpuSampler how) {
		this.shown.put(name, new Feed.Shown(picture, how));
		if (this.real == null) return;
		this.real.setUniform(name, picture, how);
		if (this.state != null) this.pack.feed().picturesOf(name, this.state.program(), this.real, this.shown);
	}

	@Override
	public void setUniform(String name, GpuBuffer buffer) {
		this.setUniform(name, buffer.slice());
	}

	@Override
	public void setUniform(String name, GpuBufferSlice buffer) {
		if (name.equals("TerrainVertexBuffer")) {
			// (the game's own shader looks the corners up in it; for packs it has theirs, and Metal reads them)
			this.setVertexBuffer(PackPipelines.CHUNK_SLOT, buffer);
			return;
		}
		this.data.put(name, buffer);
		this.set(pass -> pass.setUniform(name, buffer));
	}

	/** Only for the game's other way to draw glass, which is off with a pack. */
	@Override
	public void setUniform(String name, GpuTextureView attachment) {
	}

	@Override
	public void setVertexBuffer(int slot, GpuBufferSlice buffer) {
		this.corners[slot] = buffer;
		this.set(pass -> pass.setVertexBuffer(slot, buffer));
	}

	@Override
	public void setIndexBuffer(GpuBuffer buffer, IndexType type) {
		this.indices = new Indices(buffer, type);
		this.set(pass -> pass.setIndexBuffer(buffer, type));
	}

	@Override
	public void pushConstants(ByteBuffer values) {
		if (this.constants == null || this.constants.capacity() < values.remaining()) this.constants = ByteBuffer.allocateDirect(values.remaining());
		this.constants.clear().put(values.duplicate()).flip();
		if (this.state != null && takesConstants(this.state.program().pipeline)) this.real.pushConstants(this.constants.duplicate());
	}

	@Override
	public void setViewport(int x, int y, int width, int height) {
		this.viewport = new Area(x, y, width, height);
		this.set(pass -> pass.setViewport(x, y, width, height));
	}

	@Override
	public void enableScissor(int x, int y, int width, int height) {
		this.scissor = new Area(x, y, width, height);
		this.set(pass -> pass.enableScissor(x, y, width, height));
	}

	@Override
	public void disableScissor() {
		this.scissor = null;
		this.set(RenderPass::disableScissor);
	}

	@Override
	public void pushDebugGroup(Supplier<String> name) {
		this.groups.addLast(name);
		this.set(pass -> pass.pushDebugGroup(name));
	}

	@Override
	public void popDebugGroup() {
		this.groups.removeLast();
		this.set(RenderPass::popDebugGroup);
	}

	@Override
	public void writeTimestamp(GpuQueryPool pool, int query) {
		if (this.real != null) this.real.writeTimestamp(pool, query);
		else this.pack.device().createCommandEncoder().writeTimestamp(pool, query);
	}

	@Override
	public RenderPassLayout layout() {
		return this.layout;
	}

	@Override
	public RenderPassLayout.Subpass activeSubpass() {
		return WORLD;
	}

	@Override
	public void nextSubpass() {
		throw new IllegalStateException("There is only one");
	}

	@Override
	public void draw(int a, int b, int c, int d) {
		this.draw(pass -> pass.draw(a, b, c, d));
	}

	@Override
	public void drawIndexed(int a, int b, int c, int d, int e) {
		this.draw(pass -> pass.drawIndexed(a, b, c, d, e));
	}

	@Override
	public void drawIndirect(GpuBufferSlice commands, int count) {
		this.draw(pass -> pass.drawIndirect(commands, count));
	}

	@Override
	public void drawIndexedIndirect(GpuBufferSlice commands, int count) {
		this.draw(pass -> pass.drawIndexedIndirect(commands, count));
	}

	@Override
	public void multiDraw(IntBuffer a, int b, int c, int d) {
		this.draw(pass -> pass.multiDraw(a, b, c, d));
	}

	@Override
	public void multiDraw(IntBuffer a, IntBuffer b, int c) {
		this.draw(pass -> pass.multiDraw(a, b, c));
	}

	@Override
	public void multiDrawIndexed(IntBuffer a, int b, int c, int d) {
		this.draw(pass -> pass.multiDrawIndexed(a, b, c, d));
	}

	@Override
	public void multiDrawIndexed(PointerBuffer a, IntBuffer b, IntBuffer c, int d) {
		this.draw(pass -> pass.multiDrawIndexed(a, b, c, d));
	}

	@Override
	public <T> void drawMultipleIndexed(Collection<Draw<T>> draws, Collection<String> changing, T with) {
		this.draw(pass -> pass.drawMultipleIndexed(draws, changing, with));
	}

	@Override
	public void close() {
		if (this.closed) return;
		this.suspend();
		this.closed = true;
		this.pack.closed(this);
	}
}
