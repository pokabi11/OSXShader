// Original code of this project.
package io.github.pokabi11.osxshader.shaders.shadow;

import io.github.pokabi11.osxshader.shaders.chunk.FacePen;
import io.github.pokabi11.osxshader.shaders.chunk.PackChunks;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;

/**
 * A chunk as the sun sees it from far away: how high it is at each of its 16 x 16 places. What is under a treetop or a bridge counts
 * as solid: seen in the shadows of one picture dot in a thousand, and a second layer would cost a third more. Heights are in
 * sixteenths of a block above the world's floor; 0 is nothing.
 */
final class Relief {
	private static final int SIDE = 16, UNIT = 16;
	/** The height of blocks that throw a shadow (in sixteenths), 0 for those that don't. The game's own block states: a fixed number. */
	private static final Map<BlockState, Integer> HEIGHTS = new IdentityHashMap<>();
	private static final int LEAF = 1 << 8;

	private final int[] top = new int[SIDE * SIDE];
	private final boolean[] leaves = new boolean[SIDE * SIDE];

	private Relief() {
	}

	static Relief of(LevelChunk chunk) {
		Relief relief = new Relief();
		var sections = chunk.getSections();
		for (int at = 0; at < SIDE * SIDE; at++) {
			int x = at % SIDE, z = at / SIDE;
			for (int y = Math.min(chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - chunk.getMinY(), sections.length * 16 - 1); y >= 0; y--) {
				var section = sections[y >> 4];
				if (section.hasOnlyAir()) {
					y &= ~15;  // (on to the next one)
					continue;
				}
				int block = height(section.getBlockState(x, y & 15, z));
				if (block == 0) continue;
				relief.top[at] = y * UNIT + (block & LEAF - 1);
				relief.leaves[at] = (block & LEAF) != 0;
				break;
			}
		}
		return relief;
	}

	private static int height(BlockState block) {
		Integer known = HEIGHTS.get(block);
		if (known == null) HEIGHTS.put(block, known = measure(block));
		return known;
	}

	/** How high a block is all over: a stair is as high as a slab, a fence throws no shadow worth drawing from afar. */
	private static int measure(BlockState block) {
		if (block.is(BlockTags.LEAVES)) return UNIT | LEAF;
		if (!block.canOcclude()) return 0;
		double height = 0;
		for (AABB box : block.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs())
			if (box.minX <= 0 && box.minZ <= 0 && box.maxX >= 1 && box.maxZ >= 1) height = Math.max(height, box.maxY);
		return (int) (Math.min(height, 1) * UNIT);
	}

	boolean same(Relief other) {
		return other != null && Arrays.equals(this.top, other.top) && Arrays.equals(this.leaves, other.leaves);
	}

	/** Draws it as few large faces. {@code beside}: the chunks to the north, south, west and east, null where not loaded. */
	void draw(FacePen pen, PackChunks look, int chunkX, int floor, int chunkZ, Relief[] beside) {
		Faces faces = new Faces(pen, look, chunkX * SIDE, floor, chunkZ * SIDE);
		this.tops(faces);
		for (int side = 0; side < 4; side++) this.walls(faces, side, beside[side]);
	}

	private void tops(Faces faces) {
		boolean[] done = new boolean[SIDE * SIDE];
		for (int at = 0; at < SIDE * SIDE; at++) {
			if (done[at] || this.top[at] == 0) continue;
			int x = at % SIDE, z = at / SIDE, wide = 1, deep = 1;
			while (x + wide < SIDE && this.alike(at, at + wide, 1, done)) wide++;
			while (z + deep < SIDE && this.alike(at, at + deep * SIDE, wide, done)) deep++;
			for (int row = 0; row < deep; row++) Arrays.fill(done, at + row * SIDE, at + row * SIDE + wide, true);
			faces.top(x, z, wide, deep, this.top[at], this.leaves[at]);
		}
	}

	/** Whether {@code count} places from {@code from} on are all like {@code at} and not drawn yet. */
	private boolean alike(int at, int from, int count, boolean[] done) {
		for (int i = from; i < from + count; i++) if (done[i] || this.top[i] != this.top[at] || this.leaves[i] != this.leaves[at]) return false;
		return true;
	}

	/** Where a place is higher than the one beside it. Joined along the row where they are the same. */
	private void walls(Faces faces, int side, Relief beside) {
		int outX = side == 2 ? -1 : side == 3 ? 1 : 0, outZ = side == 0 ? -1 : side == 1 ? 1 : 0;
		int alongX = outZ, alongZ = -outX;
		long[] open = new long[SIDE];
		for (int row = 0; row < SIDE; row++) {
			for (int i = 0; i < SIDE; i++) {
				int x = outX != 0 ? row : along(alongX, i), z = outZ != 0 ? row : along(alongZ, i), nextX = x + outX, nextZ = z + outZ;
				Relief next = (nextX | nextZ) >= 0 && nextX < SIDE && nextZ < SIDE ? this : beside;
				int high = this.top[z * SIDE + x], low = next == null ? high : next.top[(nextZ & 15) * SIDE + (nextX & 15)];
				open[i] = high <= low ? 0 : (long) low << 32 | (long) high << 1 | (this.leaves[z * SIDE + x] ? 1 : 0);
			}
			for (int i = 0, end; i < SIDE; i = end) {
				for (end = i + 1; end < SIDE && open[end] == open[i]; ) end++;
				if (open[i] == 0) continue;
				int x = outX != 0 ? row : along(alongX, i), z = outZ != 0 ? row : along(alongZ, i);
				faces.wall(x + (outX > 0 || alongX < 0 ? 1 : 0), z + (outZ > 0 || alongZ < 0 ? 1 : 0), alongX * (end - i), alongZ * (end - i), outX, outZ,
					(int) (open[i] >> 32), (int) open[i] >> 1, (open[i] & 1) != 0);
			}
		}
	}

	private static int along(int direction, int i) {
		return direction > 0 ? i : SIDE - 1 - i;
	}

	/** Writes faces the way the game writes a chunk's, so that a pack's shadow program treats them as terrain. */
	static final class Faces {
		private final FacePen pen;
		private final PackChunks look;
		private final int x, floor, z;
		private final float u, v;

		/** All take their colour from one opaque spot: from so far away, no hole in a leaf is as large as a dot of the shadow map. */
		private Faces(FacePen pen, PackChunks look, int x, int floor, int z) {
			this.pen = pen;
			this.look = look;
			this.x = x;
			this.floor = floor;
			this.z = z;
			TextureAtlasSprite stone = Minecraft.getInstance().getModelManager().getBlockStateModelSet().getParticleMaterial(Blocks.STONE.defaultBlockState()).sprite();
			this.u = stone.getU(0.5f);
			this.v = stone.getV(0.5f);
		}

		private void top(int x, int z, int wide, int deep, int height, boolean leaf) {
			this.begin(x, z, height, leaf);
			float y = this.floor + height / (float) UNIT;
			this.corner(x, y, z);
			this.corner(x, y, z + deep);
			this.corner(x + wide, y, z + deep);
			this.corner(x + wide, y, z);
		}

		private void wall(int x, int z, int alongX, int alongZ, int outX, int outZ, int low, int high, boolean leaf) {
			this.begin(x, z, high, leaf);
			float bottom = this.floor + low / (float) UNIT, top = this.floor + high / (float) UNIT;
			this.corner(x, top, z);
			this.corner(x, bottom, z);
			this.corner(x + alongX, bottom, z + alongZ);
			this.corner(x + alongX, top, z + alongZ);
		}

		private void begin(int x, int z, int height, boolean leaf) {
			this.pen.face(this.look.block((leaf ? Blocks.OAK_LEAVES : Blocks.STONE).defaultBlockState(), this.x + x, this.floor + (height - 1) / UNIT, this.z + z, false));
		}

		private void corner(float x, float y, float z) {
			this.pen.corner(x, y, z, -1, 255, this.u, this.v, 0xF000F0);
		}
	}
}
