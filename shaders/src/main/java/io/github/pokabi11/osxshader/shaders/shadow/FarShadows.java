// Original code of this project.
package io.github.pokabi11.osxshader.shaders.shadow;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.StagingBuffer;
import com.mojang.blaze3d.vertex.UberGpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import io.github.pokabi11.osxshader.shaders.chunk.FacePen;
import io.github.pokabi11.osxshader.shaders.chunk.PackChunks;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DynamicGpuData;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryUtil;

/**
 * Shadows of chunks far from the player, drawn from a simple relief of each (Relief) instead of all its blocks. In the shadow map
 * a dot is about a block wide out there, so the difference is hard to see, and a forest's shadow costs a fraction. Until a chunk's
 * relief is made its real sections are drawn. Render thread.
 */
public final class FarShadows {
	private static final int FROM = 96;
	/** Reliefs are made between frames' work: this long per frame, then the rest waits. */
	private static final long PATIENCE = 1_500_000;
	private static final int HEAP = 16 << 20, WAITING_ROOM = 2 << 20;
	/** An indirect draw: five numbers. */
	private static final int COMMAND = 20;

	private static final class Chunk {
		final int x, z;
		Relief relief;
		boolean changed = true, undrawn = true, ready;
		int faces;
		long usedIn;

		Chunk(int x, int z) {
			this.x = x;
			this.z = z;
		}

		long key() {
			return ChunkPos.pack(this.x, this.z);
		}

		double from(Vec3 eyes) {
			return Math.hypot(this.x * 16 + 8 - eyes.x, this.z * 16 + 8 - eyes.z);
		}
	}

	/** Chunks whose faces lie in the same graphics buffer are drawn by one call. */
	private record Batch(GpuBuffer faces, List<Chunk> chunks) {
	}

	private static volatile boolean on = true;
	private static FarShadows current;

	private final ClientLevel level;
	private final PackChunks look;  // of a corner: it differs from pack to pack
	private final int corner;
	private final Long2ObjectOpenHashMap<Chunk> chunks = new Long2ObjectOpenHashMap<>();
	private final StagingBuffer waiting = StagingBuffer.create("OSXShader far shadows", RenderSystem.getDevice(), WAITING_ROOM);
	private final UberGpuBuffer<Long> faces;
	private final ByteBufferBuilder paper = new ByteBufferBuilder(1 << 18);
	private GpuBuffer places, commands;
	private long frame;
	private int most;
	private List<ChunkSectionsToRender.GpuMultiDrawIndexedIndirect> draws = List.of();

	private FarShadows(ClientLevel level, PackChunks look) {
		this.level = level;
		this.look = look;
		this.corner = PackChunks.SIZE;
		this.faces = new UberGpuBuffer<>("OSXShader far shadows", GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, HEAP / this.corner * this.corner, this.corner, this.waiting);
	}

	public static void set(boolean value) {
		on = value;
	}

	/** Null while there are none: switched off, or no shader pack. */
	public static FarShadows get() {
		ClientLevel level = Minecraft.getInstance().level;
		boolean wanted = on && level != null && PackChunks.current() != null;
		PackChunks look = wanted ? PackChunks.current() : null;
		if (current != null && (!wanted || current.level != level || current.look != look)) release();
		if (current == null && wanted) current = new FarShadows(level, look);
		return current;
	}

	public static void release() {
		if (current == null) return;
		current.faces.close();
		current.waiting.close();
		current.paper.close();
		if (current.places != null) current.places.close();
		if (current.commands != null) current.commands.close();
		current = null;
	}

	/** Whether a section lies far enough from the player, {@code more} blocks further than needed. */
	static boolean far(long section, Vec3 eyes, int more) {
		double x = Math.abs(SectionPos.x(section) * 16 + 8 - eyes.x) - 8, z = Math.abs(SectionPos.z(section) * 16 + 8 - eyes.z) - 8;
		return on && Math.hypot(Math.max(x, 0), Math.max(z, 0)) > FROM + more;
	}

	/** A block changed, or a chunk arrived. */
	public static void changed(int chunkX, int chunkZ) {
		if (current == null) return;
		Chunk chunk = current.chunks.get(ChunkPos.pack(chunkX, chunkZ));
		if (chunk != null) chunk.changed = true;
		else current.redrawBeside(chunkX, chunkZ);
	}

	private void redrawBeside(int x, int z) {
		for (int side = 0; side < 4; side++) {
			Chunk beside = this.chunks.get(ChunkPos.pack(x + (side == 2 ? -1 : side == 3 ? 1 : 0), z + (side == 0 ? -1 : side == 1 ? 1 : 0)));
			if (beside != null) beside.undrawn = true;
		}
	}

	/** Takes over what it can of the sections that throw shadows this frame, and gives back the others. */
	public ObjectArrayList<RenderSection> takeOver(ObjectArrayList<RenderSection> sections, Vec3 eyes) {
		this.frame++;
		List<Chunk> far = new ArrayList<>(), unfinished = new ArrayList<>();
		for (RenderSection section : sections) {
			long at = section.getSectionNode();
			if (!far(at, eyes, 0)) continue;
			int x = SectionPos.x(at), z = SectionPos.z(at);
			Chunk chunk = this.chunks.computeIfAbsent(ChunkPos.pack(x, z), key -> new Chunk(x, z));
			if (chunk.usedIn == this.frame) continue;
			chunk.usedIn = this.frame;
			far.add(chunk);
			if (chunk.changed || chunk.undrawn) unfinished.add(chunk);
		}
		if (!unfinished.isEmpty()) this.make(unfinished, eyes);
		if (this.frame % 512 == 0) this.forgetOld();
		this.arrange(far);
		if (far.isEmpty()) return sections;
		ObjectArrayList<RenderSection> others = new ObjectArrayList<>(sections.size());
		for (RenderSection section : sections) {
			long at = section.getSectionNode();
			Chunk chunk = far(at, eyes, 0) ? this.chunks.get(ChunkPos.pack(SectionPos.x(at), SectionPos.z(at))) : null;
			if (chunk == null || !chunk.ready) others.add(section);
		}
		return others;
	}

	private void make(List<Chunk> unfinished, Vec3 eyes) {
		unfinished.sort(Comparator.comparingDouble(chunk -> chunk.from(eyes)));
		long begin = System.nanoTime();
		for (Chunk chunk : unfinished) {
			if (this.look(chunk)) this.draw(chunk);
			if (System.nanoTime() - begin > PATIENCE) break;
		}
		this.send();
	}

	/** Brings a chunk's relief up to date; false if the chunk is not loaded. */
	private boolean look(Chunk chunk) {
		if (!chunk.changed) return true;
		LevelChunk loaded = this.level.getChunkSource().getChunk(chunk.x, chunk.z, ChunkStatus.FULL, false);
		if (loaded == null) return false;
		chunk.changed = false;
		Relief now = Relief.of(loaded);
		if (now.same(chunk.relief)) return true;  // (something changed inside)
		chunk.relief = now;
		chunk.undrawn = true;
		this.redrawBeside(chunk.x, chunk.z);
		return true;
	}

	private Relief beside(int x, int z) {
		Chunk chunk = this.chunks.computeIfAbsent(ChunkPos.pack(x, z), key -> new Chunk(x, z));
		if (this.look(chunk)) return chunk.relief;
		if (chunk.relief == null) this.chunks.remove(chunk.key());  // (so that its arrival is noticed)
		return chunk.relief;
	}

	private void draw(Chunk chunk) {
		if (!chunk.undrawn) return;
		Relief[] beside = {this.beside(chunk.x, chunk.z - 1), this.beside(chunk.x, chunk.z + 1), this.beside(chunk.x - 1, chunk.z), this.beside(chunk.x + 1, chunk.z)};
		chunk.undrawn = false;  // (only now: looking at new neighbours marks this one)
		FacePen pen = new FacePen(this.paper, this.look);
		chunk.relief.draw(pen, this.look, chunk.x, this.level.getMinY(), chunk.z, beside);
		chunk.faces = pen.faces();
		chunk.ready = true;
		try (MeshData drawn = pen.build()) {
			if (drawn == null) {  // (nothing in it: nothing to draw either)
				this.faces.removeAllocation(chunk.key());
				return;
			}
			// (what the buffer holds for this chunk is replaced. Never remove it first: that would also drop the new faces)
			ByteBuffer bytes = drawn.vertexBuffer();
			if (this.faces.addAllocation(chunk.key(), done -> { }, bytes)) return;
			this.send();  // (the waiting room is full)
			if (!this.faces.addAllocation(chunk.key(), done -> { }, bytes)) chunk.ready = false;
		}
	}

	private void send() {
		var device = RenderSystem.getDevice();
		try (var uploader = this.waiting.startUploading(device.createCommandEncoder())) {
			this.faces.uploadStagedAllocations(device, uploader);
		}
	}

	private void forgetOld() {
		this.chunks.values().removeIf(chunk -> {
			boolean old = this.frame - chunk.usedIn > 2048;
			if (old) this.faces.removeAllocation(chunk.key());
			return old;
		});
	}

	/** Writes down this frame's draws, as the game does for its own chunks. */
	private void arrange(List<Chunk> far) {
		this.draws = List.of();
		Map<GpuBuffer, Batch> batches = new LinkedHashMap<>();
		int count = 0;
		this.most = 0;
		for (Chunk chunk : far) {
			var place = chunk.ready && chunk.faces > 0 ? this.faces.getAllocation(chunk.key()) : null;
			if (place == null) continue;
			batches.computeIfAbsent(this.faces.getGpuBuffer(place), buffer -> new Batch(buffer, new ArrayList<>())).chunks.add(chunk);
			this.most = Math.max(this.most, chunk.faces * 6);
			count++;
		}
		if (count == 0) return;
		int placeSize = DynamicGpuData.CHUNK_SECTION_UBO_SIZE;
		this.places = room(this.places, GpuBuffer.USAGE_VERTEX, count * placeSize);
		this.commands = room(this.commands, GpuBuffer.USAGE_INDIRECT_PARAMETERS, count * COMMAND);
		var numbers = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
		GpuBuffer indices = numbers.getBuffer(this.most);
		this.draws = new ArrayList<>();
		ByteBuffer place = MemoryUtil.memCalloc(count * placeSize), command = MemoryUtil.memAlloc(count * COMMAND);
		try {
			int number = 0;
			for (Batch batch : batches.values()) {
				this.draws.add(new ChunkSectionsToRender.GpuMultiDrawIndexedIndirect(batch.faces.slice(), indices.slice(), numbers.type(),
					this.commands.slice((long) number * COMMAND, (long) batch.chunks.size() * COMMAND), batch.chunks.size()));
				for (Chunk chunk : batch.chunks) {
					place.putInt(number * placeSize, chunk.x * 16).putInt(number * placeSize + 8, chunk.z * 16).putFloat(number * placeSize + 12, 1);  // (1: fully faded in)
					int first = (int) (this.faces.getAllocation(chunk.key()).getOffsetFromHeap() / this.corner);
					command.putInt(chunk.faces * 6).putInt(1).putInt(0).putInt(first).putInt(number++);
				}
			}
			var encoder = RenderSystem.getDevice().createCommandEncoder();
			encoder.writeToBuffer(this.places.slice(0, place.remaining()), place);
			encoder.writeToBuffer(this.commands.slice(0, command.flip().remaining()), command);
		} finally {
			MemoryUtil.memFree(place);
			MemoryUtil.memFree(command);
		}
	}

	private static GpuBuffer room(GpuBuffer buffer, int use, int size) {
		if (buffer != null && buffer.size() >= size) return buffer;
		if (buffer != null) buffer.close();
		return RenderSystem.getDevice().createBuffer(() -> "OSXShader far shadow draws", use | GpuBuffer.USAGE_COPY_DST, Math.max(size * 2, 8192));
	}

	/** For the tests: how many chunks the last shadow map took from here. */
	public static String drawn() {
		return current == null ? "none" : current.draws.stream().mapToInt(ChunkSectionsToRender.GpuMultiDrawIndexedIndirect::drawCount).sum() + " chunks";
	}

	/** Into the open shadow map, moved like the terrain drawn just before. */
	public void draw(RenderPass pass, ChunkSectionsToRender terrain, GpuSampler sampler, GpuTextureView blocks) {
		if (this.draws.isEmpty()) return;
		var layers = new EnumMap<ChunkSectionLayer, List<ChunkSectionsToRender.GpuMultiDrawIndexedIndirect>>(ChunkSectionLayer.class);
		for (ChunkSectionLayer layer : ChunkSectionLayer.values()) layers.put(layer, layer == ChunkSectionLayer.SOLID ? this.draws : List.of());
		new ChunkSectionsToRender.DrawIndirect(terrain.terrainTransformUBO, layers, this.most, this.places.slice())
			.renderGroup(ChunkSectionLayerGroup.OPAQUE, pass, sampler, blocks, null, false, false);
	}
}
