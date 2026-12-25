// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import java.util.Map;
import org.joml.Vector3d;

/**
 * For which packs casters whose shadow can't be seen may be left out of the shadow map. Only packs whose source was read, in
 * that exact version, and only in the Overworld.
 *
 * <p>All of them look up the shadow of surfaces in view and of points between them and the eye (light shafts, fog, water).
 * What does not fit that:
 * <ul>
 * <li>Coloured block light is built from the blocks the shadow pass draws, all around the player.
 * <li>Unbound and Reimagined (one source, two styles): world-space reflections look up shadows of what they reflect, which may
 * be behind the camera. And their "scene-aware" light shafts sample a 5 x 5 grid in the middle of the map
 * (volumetricLight.glsl, step 4), whichever way the camera looks. The grid's corner is 0.487 from the centre of the distorted
 * map; undoing the distortion (shadowMapBias = 1 - 25.6 / distance) that is 25.6 * 0.487 / (1 - 0.487) = 24.3 blocks at most,
 * for every shadow distance. {@link #nearSunLine} keeps everything within 32 blocks of the line through the player to the sun.
 * </ul>
 *
 * <p>Reading is not enough, every pack here was also compared in the game with and without it: no pixel changes, also with the sun on the
 * horizon. That comparison turns the far shadow meshes (FarShadows) off: they fill the open air under tree tops, and leaving
 * their columns out makes the picture more right, not less. Left out: BSL 10.1.10 (sun just up, looking towards it: a few hundred
 * pixels of far trees get lighter, reason not found; it would save 0.2 ms) and MakeUp 9.6b (its picture never stands still, so it
 * can't be compared).
 */
public final class ShadowReach {
  /** Whether casters may be left out for a pack, and why (not), for the log. */
  public record Answer(boolean allowed, String reason) {}

  /** A pack that was read, and the values some of its options must have. */
  private record Known(String name, Map<String, String> needs) {}

  private static final double KEEP = 32;
  private static final Map<String, String> COMPLEMENTARY = Map.of("COLORED_LIGHTING", "0", "WORLD_SPACE_REFLECTIONS", "-1");
  /** By the pack's contentFingerprint. */
  private static final Map<String, Known> READ = Map.of(
      "3d0aa0d3cf1a4b0406202ea73b546cf76bd18f9cce2876e77783e89824d4fcb9", new Known("Complementary Unbound r5.10.1", COMPLEMENTARY),
      "f45b208e39d96a8aa00c94d22ced6eab4bb2e2d7ae267d4c0bc7ac227ccc5df0", new Known("Complementary Reimagined r5.10.1", COMPLEMENTARY),
      "bdc116e0080760e6167b33ebf858c4ee0cf70c60b1721a487ddd3561afbb3654", new Known("Photon 1.4", Map.of("COLORED_LIGHTS", "false")));

  private ShadowReach() {}

  public static Answer assess(String fingerprint, Map<String, String> options, String dimension) {
    Known pack = READ.get(fingerprint);
    if (pack == null) return new Answer(false, "pack not read");
    for (var need : pack.needs.entrySet())
      if (!need.getValue().equals(options.get(need.getKey()))) return new Answer(false, pack.name + ": " + need.getKey());
    if (!"minecraft:overworld".equals(dimension)) return new Answer(false, pack.name + ": not the Overworld");
    return new Answer(true, pack.name);
  }

  /** Whether a ball around (x, y, z), relative to the camera, comes within KEEP blocks of the line along the (unit) light. */
  static boolean nearSunLine(Vector3d light, double x, double y, double z, double radius) {
    double along = x * light.x + y * light.y + z * light.z;
    double aside = Math.sqrt(Math.max(0, x * x + y * y + z * z - along * along));
    return aside <= KEEP + radius;
  }
}
