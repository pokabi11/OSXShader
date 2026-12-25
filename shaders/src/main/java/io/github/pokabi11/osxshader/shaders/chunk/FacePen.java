// Original code of this project.
package io.github.pokabi11.osxshader.shaders.chunk;

import static io.github.pokabi11.osxshader.shaders.chunk.PackChunks.*;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import net.minecraft.util.ARGB;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/** Writes faces of four corners the way {@link PackChunks} describes them. */
public final class FacePen {
	private static final int CORNERS = 4;

	/** What the game collects a layer's faces in. */
	public interface Owner {
		/** Null if they are written the game's way. */
		@Nullable FacePen osxshader$pen(boolean fluid);
	}

	private final ByteBufferBuilder paper;
	private final boolean shadeInAlpha;
	private int faces, corner, block;
	private long face;

	public FacePen(ByteBufferBuilder paper, PackChunks chunks) {
		this.paper = paper;
		this.shadeInAlpha = chunks.shadeInAlpha();
	}

	/** Four corners follow, against the clock as seen from the front. {@code block}: {@link PackChunks#block}. */
	public FacePen face(int block) {
		this.block = block;
		this.corner = 0;
		this.face = this.paper.reserve(CORNERS * SIZE);
		return this;
	}

	/** @param shade how little of a soft shadow lies on it, up to 255 */
	public void corner(float x, float y, float z, int color, int shade, float u, float v, int light) {
		long at = this.face + (long) this.corner * SIZE;
		MemoryUtil.memPutFloat(at, x);
		MemoryUtil.memPutFloat(at + 4, y);
		MemoryUtil.memPutFloat(at + 8, z);
		MemoryUtil.memPutInt(at + COLOR, ARGB.toABGR(this.shadeInAlpha ? color & 0xffffff | shade << 24 : ARGB.scaleRGB(color, shade)));
		MemoryUtil.memPutFloat(at + PICTURE, u);
		MemoryUtil.memPutFloat(at + PICTURE + 4, v);
		MemoryUtil.memPutInt(at + LIGHT, light);  // (two halves already)
		MemoryUtil.memPutInt(at + BLOCK, this.block);
		if (++this.corner == CORNERS) this.finish();
	}

	/** What only the whole face tells. Its two diagonals span it, in space as in the picture. */
	private void finish() {
		float x1 = this.across(0, 0), y1 = this.across(0, 4), z1 = this.across(0, 8), u1 = this.across(0, PICTURE), v1 = this.across(0, PICTURE + 4);
		float x2 = this.across(1, 0), y2 = this.across(1, 4), z2 = this.across(1, 8), u2 = this.across(1, PICTURE), v2 = this.across(1, PICTURE + 4);
		int normal = direction(y1 * z2 - z1 * y2, z1 * x2 - x1 * z2, x1 * y2 - y1 * x2, 0);

		// the tangent: the way in which u grows and v stays the same
		float turn = u1 * v2 - u2 * v1, side = Math.signum(turn);
		int tangent = turn == 0 ? direction(x1, y1, z1, 127)
			: direction(side * (v2 * x1 - v1 * x2), side * (v2 * y1 - v1 * y2), side * (v2 * z1 - v1 * z2), turn > 0 ? -127 : 127);

		int middle = fraction(this.middle(PICTURE)) | fraction(this.middle(PICTURE + 4)) << 16;
		for (long at = this.face, end = at + CORNERS * SIZE; at < end; at += SIZE) {
			MemoryUtil.memPutInt(at + NORMAL, normal);
			MemoryUtil.memPutInt(at + MIDDLE, middle);
			MemoryUtil.memPutInt(at + TANGENT, tangent);
		}
		this.faces++;
	}

	private float get(int corner, int part) {
		return MemoryUtil.memGetFloat(this.face + (long) corner * SIZE + part);
	}

	/** From a corner to the one across. */
	private float across(int corner, int part) {
		return this.get(corner + 2, part) - this.get(corner, part);
	}

	private float middle(int part) {
		return (this.get(0, part) + this.get(1, part) + this.get(2, part) + this.get(3, part)) / 4;
	}

	/** Of length 1, a byte each. One without a length points up. */
	private static int direction(float x, float y, float z, int last) {
		float length = (float) Math.sqrt(x * x + y * y + z * z), scale = 127 / length;
		if (length < 1e-9f) return 127 << 8 | last << 24;
		return Math.round(x * scale) & 255 | (Math.round(y * scale) & 255) << 8 | (Math.round(z * scale) & 255) << 16 | last << 24;
	}

	private static int fraction(float part) {
		return Math.clamp(Math.round(part * 65536), 0, 65535);
	}

	public int faces() {
		return this.faces;
	}

	/** Null if nothing was written. */
	public @Nullable MeshData build() {
		ByteBufferBuilder.Result written = this.faces == 0 ? null : this.paper.build();
		if (written == null) return null;
		int corners = this.faces * CORNERS;
		return new MeshData(written, new MeshData.DrawState(corners, PrimitiveTopology.QUADS.indexCount(corners), PrimitiveTopology.QUADS, IndexType.least(corners)));
	}
}
