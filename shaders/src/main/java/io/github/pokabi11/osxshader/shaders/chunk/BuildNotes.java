// Original code of this project.
package io.github.pokabi11.osxshader.shaders.chunk;

import java.util.Arrays;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.chunk.RenderSectionRegion;
import net.minecraft.client.renderer.chunk.SectionCopy;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.util.LightCoordsUtil;
import net.minecraft.world.level.BlockAndLightGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What a thread has already looked up for the chunk section it is building. Each block is asked about by its neighbours, for hidden
 * faces, soft shadows, light and the blending of biome colours, dozens of times; here each answer is found once and noted down, for
 * the section and what touches it. The world is copied before a section is built, so the answers stay true. One of these per thread.
 */
public final class BuildNotes implements LightCoordsUtil.BrightnessGetter {
	private static final int SIDE = 18;
	/** Biome colours are blended up to 7 blocks far. */
	private static final int BLEND = 8, WIDE = 16 + 2 * BLEND;
	private static final int NO_LIGHT = -1;
	private static final ThreadLocal<BuildNotes> MINE = ThreadLocal.withInitial(BuildNotes::new);

	/** For the tests. */
	private static final boolean TIMED = System.getProperty("osxshader.selftest") != null;
	private static final LongAdder built = new LongAdder(), nanos = new LongAdder();
	public static volatile boolean on = true;

	private final BlockState[] blocks = new BlockState[SIDE * SIDE * SIDE];
	private final int[] light = new int[SIDE * SIDE * SIDE];
	private final float[] shade = new float[SIDE * SIDE * SIDE];
	@SuppressWarnings("unchecked")
	private final Holder<Biome>[] biomes = new Holder[WIDE * WIDE * SIDE];
	private int x, y, z;
	private long began;
	private RenderSectionRegion region;
	private PackChunks pack;
	private BlockPos block;
	/** The block in {@link PackChunks#block}, once a face has asked: as a block, and as the fluid in it. */
	private final int[] number = new int[2];
	private final boolean[] numbered = new boolean[2];

	private BuildNotes() {
	}

	/** This thread's notes, null while it builds nothing. */
	public static BuildNotes current() {
		BuildNotes notes = MINE.get();
		return notes.region != null ? notes : null;
	}

	public static BuildNotes begin(SectionPos section, RenderSectionRegion region) {
		BuildNotes notes = MINE.get();
		notes.x = section.minBlockX() - 1;
		notes.y = section.minBlockY() - 1;
		notes.z = section.minBlockZ() - 1;
		Arrays.fill(notes.light, NO_LIGHT);
		Arrays.fill(notes.shade, Float.NaN);
		notes.region = region;
		notes.pack = PackChunks.current();
		if (TIMED) notes.began = System.nanoTime();
		return notes;
	}

	public void end() {
		this.region = null;
		this.pack = null;
		this.block = null;
		Arrays.fill(this.blocks, null);  // (nothing of the world is held on to)
		Arrays.fill(this.biomes, null);
		if (TIMED) {
			built.increment();
			nanos.add(System.nanoTime() - this.began);
		}
	}

	/** Sections built since the last call, and how long one took. */
	public static String times() {
		long count = built.sumThenReset(), time = nanos.sumThenReset();
		return count == 0 ? "none built" : count + " built, " + time / count / 1000 + " us each";
	}

	private int spot(BlockPos at) {
		int dx = at.getX() - this.x, dy = at.getY() - this.y, dz = at.getZ() - this.z;
		return on && dx >= 0 && dy >= 0 && dz >= 0 && dx < SIDE && dy < SIDE && dz < SIDE ? (dy * SIDE + dz) * SIDE + dx : -1;
	}

	public BlockState block(SectionCopy section, BlockPos at) {
		int spot = this.spot(at);
		if (spot < 0) return section.getBlockState(at);
		BlockState block = this.blocks[spot];
		return block != null ? block : (this.blocks[spot] = section.getBlockState(at));
	}

	@Override
	public int packedBrightness(BlockAndLightGetter world, BlockPos at) {
		int spot = this.spot(at);
		if (spot >= 0 && this.light[spot] != NO_LIGHT) return this.light[spot];
		int light = LightCoordsUtil.BrightnessGetter.DEFAULT.packedBrightness(world, at);
		if (spot >= 0) this.light[spot] = light;
		return light;
	}

	public float shade(BlockState block, BlockGetter world, BlockPos at) {
		int spot = this.spot(at);
		if (spot >= 0 && !Float.isNaN(this.shade[spot])) return this.shade[spot];
		float shade = block.getShadeBrightness(world, at);
		if (spot >= 0) this.shade[spot] = shade;
		return shade;
	}

	public Holder<Biome> biome(ClientLevel world, BlockPos at) {
		int dx = at.getX() - this.x - 1 + BLEND, dy = at.getY() - this.y, dz = at.getZ() - this.z - 1 + BLEND;
		if (!on || dx < 0 || dy < 0 || dz < 0 || dx >= WIDE || dy >= SIDE || dz >= WIDE) return world.getBiome(at);
		int spot = (dy * WIDE + dz) * WIDE + dx;
		Holder<Biome> biome = this.biomes[spot];
		return biome != null ? biome : (this.biomes[spot] = world.getBiome(at));
	}

	/** The block being built. */
	public void at(BlockPos block) {
		this.block = block;
		this.numbered[0] = this.numbered[1] = false;
	}

	/** Null if the section is built for the game's own shaders. */
	public PackChunks pack() {
		return this.pack;
	}

	/** What the pack is told about the block being built. */
	public int number(boolean fluid) {
		int which = fluid ? 1 : 0;
		if (!this.numbered[which]) {
			this.numbered[which] = true;
			BlockState block = this.region.getBlockState(this.block);
			this.number[which] = this.pack.block(fluid ? block.getFluidState().createLegacyBlock() : block, this.block.getX(), this.block.getY(), this.block.getZ(), fluid);
		}
		return this.number[which];
	}

	/** Whether two leaves in a row lie on that side of the block being built. */
	boolean twoLeaves(Direction side) {
		return this.block != null && this.region.getBlockState(this.block.relative(side)).getBlock() instanceof LeavesBlock
			&& this.region.getBlockState(this.block.relative(side, 2)).getBlock() instanceof LeavesBlock;
	}
}
