// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4d;
import org.joml.Matrix4fc;
import org.joml.Vector3d;
import org.joml.Vector3fc;

/**
 * Everything that could shadow a point in view: the view volume, swept towards the sun (or moon).
 *
 * <p>For any direction d that does not point towards the light (d . light <= 0), no point of the swept volume lies further along
 * d than the furthest corner of the view volume does. A box that lies wholly beyond that limit, plus a margin, can be left out
 * of the shadow map. Whatever directions are chosen, the test never leaves out a box it should keep; good directions only make it
 * leave out more. Used here: the outline of the view volume as seen from the light, straight away from the light, and the view
 * volume's own sides.
 */
public final class SunwardReach {
  /** One direction (x, y, z) and how far along it the swept volume reaches, margin included. */
  private record Limit(double x, double y, double z, double reach) {}

  private final Limit[] limits;
  private final Vec3 camera;
  private final Vector3d light;

  private SunwardReach(List<Limit> limits, Vec3 camera, Vector3d light) {
    this.limits = limits.toArray(Limit[]::new);
    this.camera = new Vec3(camera.x, camera.y, camera.z);
    this.light = light;
  }

  /**
   * Null when the view can't be used (a broken matrix, no light): then every caster is drawn.
   *
   * @param margin blocks kept around the volume: the pack's blur and offsets, waving plants, one frame of movement
   */
  public static SunwardReach of(Matrix4fc projection, Matrix4fc view, Vector3fc towardLight, Vec3 camera, double margin) {
    Vector3d light = new Vector3d(towardLight.x(), towardLight.y(), towardLight.z());
    double length = light.length();
    if (!(length > 1e-9) || !Double.isFinite(length) || !(margin >= 0)) return null;
    light.div(length);

    // the view volume's corners, and the eye: light shafts and the hand are sampled in front of the near side
    List<Vector3d> corners = new ArrayList<>(9);
    Matrix4d unproject = new Matrix4d(projection).mul(new Matrix4d(view)).invert();
    for (int i = 0; i < 8; i++)
      corners.add(unproject.transformProject(new Vector3d((i & 1) * 2 - 1, (i & 2) - 1, (i & 4) / 2 - 1)));
    corners.add(new Matrix4d(view).invert().transformPosition(new Vector3d()));
    for (Vector3d c : corners) if (!c.isFinite() || c.lengthSquared() > 1e14) return null;

    List<Limit> limits = new ArrayList<>(20);
    add(limits, new Vector3d(light).negate(), corners, margin);
    outline(limits, light, corners, margin);
    int[][] sides = {{0, 1, 2}, {4, 5, 6}, {0, 1, 4}, {2, 3, 6}, {0, 2, 4}, {1, 3, 5}};
    for (int[] s : sides) {
      Vector3d a = corners.get(s[0]);
      Vector3d normal = new Vector3d(corners.get(s[1])).sub(a).cross(new Vector3d(corners.get(s[2])).sub(a));
      if (!(normal.length() > 1e-9)) continue;
      normal.normalize();
      // of a side's two directions, the one not facing the light
      if (normal.dot(light) > 0) normal.negate();
      add(limits, normal, corners, margin);
    }
    return new SunwardReach(limits, camera, light);
  }

  private static void add(List<Limit> limits, Vector3d d, List<Vector3d> corners, double margin) {
    double reach = Double.NEGATIVE_INFINITY;
    for (Vector3d c : corners) reach = Math.max(reach, c.dot(d));
    limits.add(new Limit(d.x, d.y, d.z, reach + margin));
  }

  /** One direction per edge of the corners' convex outline, seen along the light. */
  private static void outline(List<Limit> limits, Vector3d light, List<Vector3d> corners, double margin) {
    Vector3d right = new Vector3d(light).cross(Math.abs(light.y) < 0.9 ? new Vector3d(0, 1, 0) : new Vector3d(1, 0, 0)).normalize();
    Vector3d up = new Vector3d(right).cross(light);
    List<double[]> flat = new ArrayList<>(corners.size());
    for (Vector3d c : corners) flat.add(new double[] {c.dot(right), c.dot(up)});
    // around the outline: from each corner to the one that leaves all others on its left
    double[] start = flat.stream().min(Comparator.<double[]>comparingDouble(p -> p[0]).thenComparingDouble(p -> p[1])).orElseThrow();
    double[] at = start;
    for (int step = 0; step < flat.size(); step++) {
      double[] next = null;
      for (double[] p : flat) {
        if (p[0] == at[0] && p[1] == at[1]) continue;
        if (next == null) {
          next = p;
          continue;
        }
        double turn = (next[0] - at[0]) * (p[1] - at[1]) - (next[1] - at[1]) * (p[0] - at[0]);
        if (turn < 0 || turn == 0 && Math.hypot(p[0] - at[0], p[1] - at[1]) > Math.hypot(next[0] - at[0], next[1] - at[1])) next = p;
      }
      if (next == null) return;
      double ex = next[0] - at[0], ey = next[1] - at[1], edge = Math.hypot(ex, ey);
      Vector3d outward = new Vector3d(right).mul(ey / edge).add(new Vector3d(up).mul(-ex / edge));
      // (rounding may leave it a hair towards the light, which would cut off very distant casters)
      outward.sub(new Vector3d(light).mul(outward.dot(light)));
      add(limits, outward, corners, margin);
      at = next;
      if (at[0] == start[0] && at[1] == start[1]) return;
    }
  }

  public int size() {
    return limits.length;
  }

  public boolean intersects(AABB box) {
    double x = (box.minX + box.maxX) / 2 - camera.x, y = (box.minY + box.maxY) / 2 - camera.y, z = (box.minZ + box.maxZ) / 2 - camera.z;
    double hx = (box.maxX - box.minX) / 2, hy = (box.maxY - box.minY) / 2, hz = (box.maxZ - box.minZ) / 2;
    for (Limit l : limits) {
      double nearest = x * l.x + y * l.y + z * l.z - (hx * Math.abs(l.x) + hy * Math.abs(l.y) + hz * Math.abs(l.z));
      if (nearest > l.reach) return ShadowReach.nearSunLine(light, x, y, z, Math.sqrt(hx * hx + hy * hy + hz * hz));
    }
    return true;
  }

  /** Nothing here changes after construction, so other threads may use it as it is. */}
