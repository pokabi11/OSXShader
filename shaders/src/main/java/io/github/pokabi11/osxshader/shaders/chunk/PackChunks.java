// Original code of this project.
package io.github.pokabi11.osxshader.shaders.chunk;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import io.github.pokabi11.osxshader.shaders.library.PackIds;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/**
 * How chunks are built for a shader pack. The game keeps a face as a short note and lets its own shader work out the corners; a
 * pack's programs want four whole corners, with things the game has no use for: which block it is, where the face looks, how its
 * picture lies on it.
 *
 * @param shadeInAlpha the pack wants the soft shadows of corners by themselves, in the colour's alpha
 */
public record PackChunks(PackIds numbers, boolean shadeInAlpha) {
	/** One corner. The names are those the programs are given in GameDraws. */
	public static final VertexFormat CORNER = VertexFormat.builder(0)
		.addAttribute("Position", GpuFormat.RGB32_FLOAT)
		.addAttribute("Color", GpuFormat.RGBA8_UNORM)
		.addAttribute("UV0", GpuFormat.RG32_FLOAT)
		.addAttribute("UV2", GpuFormat.RG16_SINT)
		.addAttribute("Normal", GpuFormat.RGBA8_SNORM)
		.addAttribute("PackMetadata", GpuFormat.R32_UINT)
		.addAttribute("PackMidUV", GpuFormat.RG16_UINT)
		.addAttribute("PackTangent", GpuFormat.RGBA8_SNORM)
		.build();
	/** Its size, and where the parts begin. */
	public static final int SIZE = 44;
	static final int COLOR = 12, PICTURE = 16, LIGHT = 24, NORMAL = 28, BLOCK = 32, MIDDLE = 36, TANGENT = 40;

	private static volatile @Nullable PackChunks current;

	/** Null while chunks are the game's own. A thread that builds a section keeps to what it began with. */
	public static @Nullable PackChunks current() {
		return current;
	}

	public static void use(@Nullable PackChunks chunks) {
		current = chunks;
	}

	/** Whether chunks built for one are right for the other too. */
	public static boolean same(@Nullable PackChunks a, @Nullable PackChunks b) {
		return a == b || a != null && b != null && a.shadeInAlpha == b.shadeInAlpha && a.numbers.differences(b.numbers) == 0;
	}

	/** A block in one number: the pack's for it (16 bits), whether it is a fluid (1), and its place in the section (4 each). */
	public int block(BlockState block, int x, int y, int z, boolean fluid) {
		return this.numbers.applyAsInt(block) & 0xffff | (fluid ? 1 << 16 : 0) | (x & 15) << 17 | (y & 15) << 21 | (z & 15) << 25;
	}
}
