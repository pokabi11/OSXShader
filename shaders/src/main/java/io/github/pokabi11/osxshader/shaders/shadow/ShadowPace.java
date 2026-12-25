// Original code of this project.
package io.github.pokabi11.osxshader.shaders.shadow;

import io.github.pokabi11.osxshader.shaders.library.Choices;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Draws the shadow map for every second frame only (the setting "Sun Shadows"). The frame in between looks at the same map from
 * where the player is by then: the ground's shadows stay exactly in place, those of moving things are one frame old.
 */
public final class ShadowPace {
	/** Further than this in one frame is a teleport. */
	private static final double FAR = 4;
	/** The sun turns this much in two seconds; more in one frame means the time was set. */
	private static final double TURNED = Math.toRadians(0.5);

	/** A finished map: what it was drawn into, from where, and how the pack finds a place in it. */
	private record Drawn(Object targets, Vec3 eyes, Vector3f sun, Matrix4f projection, Matrix4f view) {
	}

	private static volatile boolean half = !"1".equals(System.getProperty("osxshader.shadowRate", Choices.get("shadowRate", "2")).strip());
	private static Drawn map;
	private static boolean keeping;

	private ShadowPace() {
	}

	public static boolean half() {
		return half;
	}

	public static void half(boolean value) {
		half = value;
	}

	/** Whether the coming frame will most likely keep the map (known before it looks at the world). */
	public static boolean nextKeeps() {
		return half && map != null && !keeping;
	}

	/** Whether this frame keeps the map. */
	public static boolean keeping() {
		return keeping;
	}

	/** Decides for this frame. Other targets than before hold no map yet. */
	public static boolean keep(Object targets, Vec3 eyes, Vector3fc sun) {
		keeping = nextKeeps() && map.targets == targets && map.eyes.closerThan(eyes, FAR) && map.sun.angle(sun) < TURNED;
		return keeping;
	}

	public static void drew(Object targets, Vec3 eyes, Vector3fc sun, Matrix4fc projection, Matrix4fc view) {
		map = new Drawn(targets, eyes, new Vector3f(sun), new Matrix4f(projection), new Matrix4f(view));
	}

	public static Matrix4fc projection() {
		return map.projection;
	}

	/** Packs look things up relative to the player's eyes, which have moved since. */
	public static Matrix4f view(Vec3 eyes) {
		Vec3 moved = eyes.subtract(map.eyes);
		return map.view.translate((float) moved.x, (float) moved.y, (float) moved.z, new Matrix4f());
	}

	/** The world was left: its map goes. */
	public static void forget() {
		map = null;
		keeping = false;
	}
}
