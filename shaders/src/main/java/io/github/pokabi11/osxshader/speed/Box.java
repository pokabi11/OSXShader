// Original code of this project.
package io.github.pokabi11.osxshader.speed;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.UvMapping;
import net.minecraft.util.ARGB;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * One box of an entity's model, laid out for writing: its corners once each (the game moves every corner three times, for each side that
 * meets there), and which of them the vertices use. Render thread only.
 */
public final class Box {
  /** What a box keeps of itself. */
  public interface Holder {
    Box osxshader$box();
  }

  private static final Vector3f MOVED = new Vector3f();
  private static float[] places = new float[24];

  private final Vector3fc[] corners, normals;
  /** For each vertex its corner, and its place in the picture. */
  private final int[] corner;
  private final float[] u, v;
  /** The number of the first vertex of each side, and at the end the number of vertices. */
  private final int[] sides;

  public Box(ModelPart.Polygon[] polygons) {
    List<Vector3f> places = new ArrayList<>();
    int all = 0;
    for (ModelPart.Polygon side : polygons) all += side.vertices().length;
    corner = new int[all];
    u = new float[all];
    v = new float[all];
    normals = new Vector3fc[polygons.length];
    sides = new int[polygons.length + 1];
    int at = 0;
    for (int side = 0; side < polygons.length; side++) {
      normals[side] = polygons[side].normal();
      sides[side] = at;
      for (ModelPart.Vertex vertex : polygons[side].vertices()) {
        Vector3f place = new Vector3f(vertex.worldX(), vertex.worldY(), vertex.worldZ());
        int known = places.indexOf(place);
        if (known < 0) {
          known = places.size();
          places.add(place);
        }
        corner[at] = known;
        u[at] = vertex.u();
        v[at++] = vertex.v();
      }
    }
    sides[polygons.length] = at;
    corners = places.toArray(Vector3fc[]::new);
  }

  /** False: nothing written, the game must do it. */
  public boolean write(EntityBuffer buffer, PoseStack.Pose pose, UvMapping picture, int light, int overlay, int colour) {
    long at = buffer.osxshader$take(corner.length);
    if (at == 0) return false;
    if (places.length < corners.length * 3) places = new float[corners.length * 3];
    float[] moved = places;
    Matrix4f matrix = pose.pose();
    for (int i = 0; i < corners.length; i++) {
      Vector3f place = matrix.transformPosition(corners[i], MOVED);
      moved[i * 3] = place.x;
      moved[i * 3 + 1] = place.y;
      moved[i * 3 + 2] = place.z;
    }
    int bytes = ARGB.toABGR(colour);
    for (int side = 0; side < normals.length; side++) {
      int normal = EntityBuffer.normal(pose.transformNormal(normals[side], MOVED));
      for (int i = sides[side]; i < sides[side + 1]; i++, at += EntityBuffer.SIZE) {
        int from = corner[i] * 3;
        EntityBuffer.write(at, moved[from], moved[from + 1], moved[from + 2], bytes, picture == null ? u[i] : picture.getU(u[i]),
            picture == null ? v[i] : picture.getV(v[i]), overlay, light, normal);
      }
    }
    return true;
  }
}
