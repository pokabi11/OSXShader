// Original code of this project.
package io.github.pokabi11.osxshader.shaders.chunk;

import com.mojang.blaze3d.vertex.MeshData;
import java.nio.ByteBuffer;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.DynamicGpuData.IndexedDraw;
import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3fc;
import org.lwjgl.system.MemoryUtil;

/**
 * Leaves out most of the faces that look away from the player. Whoever stands to the south-east of a chunk section and above it can
 * see none of its north, west and bottom faces, yet the graphics chip would work through the corners of each to find that out. So a
 * section's faces are sorted by where they look, in an order that puts those seen together side by side: a section is still one draw,
 * only a shorter one. Never a visible face is left out; now and then an invisible one stays in between.
 */
public final class FaceOrder {
	private static final int NORTH = 0, WEST = 1, DOWN = 2, SLANTED = 3, UP = 4, EAST = 5, SOUTH = 6, WAYS = 7;
	/** Per layer: the number of the first face of each way, and how many there are. */
	private static final int NUMBERS = WAYS + 1;
	/** Models may stick out of their block, and so out of the section. */
	private static final double STICKING_OUT = 1;

	public static volatile boolean on = true;

	/** A section's mesh, which keeps the numbers. */
	public interface Sorted {
		int[] osxshader$faces();
	}

	private static Vector3fc sun;
	private static Vec3 eyes;
	private static final boolean[] hidesBacks = new boolean[ChunkSectionLayer.values().length];

	private FaceOrder() {
	}

	/** Sorts a finished section's faces, before they are sent to the graphics memory. Null if there is nothing to sort. */
	public static int[] sort(Map<ChunkSectionLayer, MeshData> layers) {
		if (PackChunks.current() == null) return null;
		int[] numbers = null;
		for (var entry : layers.entrySet()) {
			ChunkSectionLayer layer = entry.getKey();
			MeshData mesh = entry.getValue();
			if (layer.translucent() || mesh == null || mesh.indexBuffer() != null) continue;
			// (built before the pack was turned on or changed: the corners look different)
			int corners = mesh.drawState().vertexCount(), size = PackChunks.SIZE;
			if (corners == 0 || mesh.vertexBuffer().remaining() != corners * size) continue;
			if (numbers == null) numbers = new int[hidesBacks.length * NUMBERS];
			sort(mesh.vertexBuffer(), size * 4, corners / 4, numbers, layer.ordinal() * NUMBERS);
		}
		return numbers;
	}

	private static void sort(ByteBuffer mesh, int size, int faces, int[] numbers, int at) {
		long from = MemoryUtil.memAddress(mesh);
		byte[] ways = new byte[faces];
		int[] next = new int[WAYS];
		for (int i = 0; i < faces; i++) next[ways[i] = (byte) way(from + (long) i * size, size / 4)]++;
		for (int way = 0, sum = 0; way < WAYS; way++) {
			numbers[at + way] = sum;
			sum += next[way];
			next[way] = numbers[at + way];
			numbers[at + WAYS] = sum;
		}
		long copy = MemoryUtil.nmemAllocChecked((long) faces * size);
		MemoryUtil.memCopy(from, copy, (long) faces * size);
		for (int i = 0; i < faces; i++) MemoryUtil.memCopy(copy + (long) i * size, from + (long) next[ways[i]]++ * size, size);
		MemoryUtil.nmemFree(copy);
	}

	private static int way(long corner, int step) {
		for (int axis = 0; axis < 3; axis++) {
			float level = get(corner, axis);
			if (get(corner + step, axis) != level || get(corner + 2L * step, axis) != level || get(corner + 3L * step, axis) != level) continue;
			// the corners run around the face against the clock, seen from the front
			int a = (axis + 1) % 3, b = (axis + 2) % 3;
			float turn = (get(corner + step, a) - get(corner, a)) * (get(corner + 2L * step, b) - get(corner, b))
				- (get(corner + step, b) - get(corner, b)) * (get(corner + 2L * step, a) - get(corner, a));
			if (turn == 0) return SLANTED;
			return axis == 0 ? turn > 0 ? EAST : WEST : axis == 1 ? turn > 0 ? UP : DOWN : turn > 0 ? SOUTH : NORTH;
		}
		return SLANTED;
	}

	private static float get(long corner, int axis) {
		return MemoryUtil.memGetFloat(corner + axis * 4L);
	}

	/** The next draws are for the shadow map ({@code toSun}: the way to the sun), or, with null, for the player. */
	public static void lookFrom(Vector3fc toSun) {
		sun = toSun;
	}

	public static boolean forShadows() {
		return sun != null;
	}

	/** Before a frame's draws are put together. */
	public static void begin() {
		eyes = Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos;
		for (ChunkSectionLayer layer : ChunkSectionLayer.values())
			hidesBacks[layer.ordinal()] = on && !layer.translucent() && layer.pipeline(true, false, false, false, null, false).isCull();
	}

	/** One section's draw, without the faces at both ends that can't be seen. */
	public static IndexedDraw draw(Object mesh, BlockPos origin, ChunkSectionLayer layer, int indices, int corner, int number) {
		int[] faces = hidesBacks[layer.ordinal()] && mesh instanceof Sorted sorted ? sorted.osxshader$faces() : null;
		int at = layer.ordinal() * NUMBERS;
		if (faces == null || faces[at + WAYS] * 6 != indices) return new IndexedDraw(indices, 1, 0, corner, number);
		int seen;
		if (sun != null) seen = seen(sun.x(), WEST, EAST) | seen(sun.y(), DOWN, UP) | seen(sun.z(), NORTH, SOUTH);
		else seen = seen(eyes.x - origin.getX(), WEST, EAST, 16) | seen(eyes.y - origin.getY(), DOWN, UP, 16) | seen(eyes.z - origin.getZ(), NORTH, SOUTH, 16);
		seen |= 1 << SLANTED;
		int first = faces[at + Integer.numberOfTrailingZeros(seen)], end = faces[at + 32 - Integer.numberOfLeadingZeros(seen)];
		return new IndexedDraw((end - first) * 6, 1, first * 6, corner, number);
	}

	/** The sun shines from one side only, unless it stands exactly between the two. */
	private static int seen(double toSun, int low, int high) {
		return (toSun < 1e-3 ? 1 << low : 0) | (toSun > -1e-3 ? 1 << high : 0);
	}

	private static int seen(double eyes, int low, int high, int size) {
		return (eyes < size + STICKING_OUT ? 1 << low : 0) | (eyes > -STICKING_OUT ? 1 << high : 0);
	}
}
