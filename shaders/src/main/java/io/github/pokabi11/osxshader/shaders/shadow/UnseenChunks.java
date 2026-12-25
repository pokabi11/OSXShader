// Original code of this project.
package io.github.pokabi11.osxshader.shaders.shadow;

import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import java.util.Arrays;
import java.util.function.LongPredicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * With shadows, chunk sections outside the player's view are needed too: they may shade what is in it. This finds those that can't,
 * so that they are never built, which saves hundreds of megabytes and most of the loading. Those are the far ones (FarShadows draws
 * their shadow from the blocks themselves), and those underground with nothing in view further along the sunlight.
 *
 * <p>For the second, everything in view is entered on a plane that the sun shines on straight: how far down the light each spot of it
 * reaches. Render thread.
 */
public final class UnseenChunks {
	private static final int SPOTS = 128, SPOT = 16;
	/** Half a section's diagonal, and on the plane also a pack's blur and waving. */
	private static final float HALF = 14, BLUR = 32;
	/** Answers are kept for this many frames. */
	private static final int KEEP = 10;

	private static LongPredicate answers;
	private static int asked;

	private final Vec3 eyes;
	private final ClientLevel level;
	private final Vector3f across = new Vector3f(), up = new Vector3f(), light;
	private final float[] reach = new float[SPOTS * SPOTS];

	private UnseenChunks(Minecraft game, ActivePack pack) {
		this.eyes = game.gameRenderer.mainCamera().position();
		this.level = game.level;
		this.light = new Vector3f(pack.values().light()).normalize().negate();
		this.light.cross(Math.abs(this.light.y) > 0.9f ? new Vector3f(1, 0, 0) : new Vector3f(0, 1, 0), this.across).normalize();
		this.across.cross(this.light, this.up);
		Arrays.fill(this.reach, Float.NEGATIVE_INFINITY);
		this.enter(new Vector3f());
		for (var section : game.levelRenderer.visibleSections()) this.enter(this.middle(section.getSectionNode()));
	}

	/** Which sections not to build unless the player sees them. */
	public static LongPredicate needless() {
		Minecraft game = Minecraft.getInstance();
		ActivePack pack = ActivePack.get();
		if (pack == null || pack.values() == null || game.level == null) return null;
		if (answers == null || ++asked >= KEEP) {
			asked = 0;
			answers = new UnseenChunks(game, pack)::cantMatter;
		}
		return answers;
	}

	public static void forget() {
		answers = null;
	}

	private Vector3f middle(long section) {
		return new Vector3f((float) (SectionPos.x(section) * 16 + 8 - this.eyes.x), (float) (SectionPos.y(section) * 16 + 8 - this.eyes.y),
			(float) (SectionPos.z(section) * 16 + 8 - this.eyes.z));
	}

	private void enter(Vector3f middle) {
		float x = middle.dot(this.across), y = middle.dot(this.up), depth = middle.dot(this.light) + HALF;
		for (int row = spot(y - HALF - BLUR); row <= spot(y + HALF + BLUR); row++)
			for (int column = spot(x - HALF - BLUR); column <= spot(x + HALF + BLUR); column++)
				this.reach[row * SPOTS + column] = Math.max(this.reach[row * SPOTS + column], depth);
	}

	private static int spot(float at) {
		return Math.clamp((int) Math.floor(at / SPOT) + SPOTS / 2, 0, SPOTS - 1);
	}

	private boolean cantMatter(long section) {
		// (one section later than FarShadows takes over: until a relief is made, the real thing is drawn)
		if (FarShadows.far(section, this.eyes, 16)) return true;
		if (!this.underground(section)) return false;
		Vector3f middle = this.middle(section);
		float front = middle.dot(this.light) - HALF;
		int left = spot(middle.dot(this.across) - HALF), right = spot(middle.dot(this.across) + HALF);
		for (int row = spot(middle.dot(this.up) - HALF); row <= spot(middle.dot(this.up) + HALF); row++)
			for (int column = left; column <= right; column++)
				if (this.reach[row * SPOTS + column] > front) return false;
		return true;
	}

	/** (What is above ground is always built: it should be there when the player turns around.) */
	private boolean underground(long section) {
		int x = SectionPos.x(section) * 16, z = SectionPos.z(section) * 16, top = SectionPos.y(section) * 16 + 16;
		for (int i = 0; i < 5; i++) {
			int atX = i == 4 ? x + 8 : x + (i & 1) * 15, atZ = i == 4 ? z + 8 : z + (i >> 1) * 15;
			if (this.level.getHeight(Heightmap.Types.WORLD_SURFACE, atX, atZ) < top) return false;
		}
		return true;
	}
}
