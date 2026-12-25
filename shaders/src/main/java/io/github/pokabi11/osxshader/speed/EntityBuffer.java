// Original code of this project.
package io.github.pokabi11.osxshader.speed;

import com.mojang.blaze3d.vertex.VertexConsumer;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

/**
 * The game's vertex buffer, when entities go into it. The game writes such vertices one call at a time through an interface with many
 * kinds of receivers, and with the same checks for each; here a run of them is taken at once and written straight to memory.
 *
 * <p>The numbers must be the game's to the last bit: a glint or an outline is drawn over the same model by the game's own path, and shows
 * only where both have the same depth. So positions and normals come from the same library calls the game makes.
 */
public interface EntityBuffer {
  /** Bytes from one vertex to the next. */
  int SIZE = 36;

  /** Memory for this many vertices, counted as written; 0 if the buffer holds something else, or is in the middle of a vertex. */
  long osxshader$take(int vertices);

  /** The buffer behind this receiver, or null. */
  static EntityBuffer of(VertexConsumer receiver) {
    return receiver instanceof EntityBuffer buffer ? buffer : null;
  }

  /** A normal in the three bytes the game makes of it. */
  static int normal(Vector3f n) {
    return part(n.x) | part(n.y) << 8 | part(n.z) << 16;
  }

  private static int part(float f) {
    return (int) (Math.clamp(f, -1f, 1f) * 127f) & 255;
  }

  /** Colour as red, green, blue, alpha from the lowest byte up; the byte after the normal belongs to nothing. */
  static void write(long at, float x, float y, float z, int colour, float u, float v, int overlay, int light, int normal) {
    MemoryUtil.memPutFloat(at, x);
    MemoryUtil.memPutFloat(at + 4, y);
    MemoryUtil.memPutFloat(at + 8, z);
    MemoryUtil.memPutInt(at + 12, colour);
    MemoryUtil.memPutFloat(at + 16, u);
    MemoryUtil.memPutFloat(at + 20, v);
    MemoryUtil.memPutInt(at + 24, overlay);
    MemoryUtil.memPutInt(at + 28, light);
    MemoryUtil.memPutInt(at + 32, normal);
  }
}
