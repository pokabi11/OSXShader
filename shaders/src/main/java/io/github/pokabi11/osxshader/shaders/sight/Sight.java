// Original code of this project.
package io.github.pokabi11.osxshader.shaders.sight;

import io.github.pokabi11.osxshader.shaders.mobs.Drawing;
import io.github.pokabi11.osxshader.shaders.hooks.sight.CullBox;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import io.github.pokabi11.osxshader.shaders.shadow.SunView;
import io.github.pokabi11.osxshader.shaders.shadow.ShadowPace;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.phys.AABB;

/**
 * Which pictures of a frame a mob, chest or particle belongs in: the player's, the sun's (the shadow map), both or none. The game
 * itself finds out which chunk sections can be seen from where the player stands; what stands only in others is behind something.
 * This only ever leaves things out. Render thread.
 */
public final class Sight {
	public static final int NOBODY = 0, PLAYER = 1, SUN = 2, BOTH = PLAYER | SUN;
	/** Wider than this many sections: not worth looking at each. */
	private static final int LARGE = 3;

	private static final Minecraft GAME = Minecraft.getInstance();
	private static volatile boolean on = true;

	/** Answers for this frame, by section: a crowd or a cloud of smoke asks for the same few over and over. */
	private static final long[] askedSection = new long[256];
	private static final int[] answer = new int[256];  // frame * 2, plus 1 if it can be seen
	private static int frame = 1;

	private static final LongOpenHashSet drawnSections = new LongOpenHashSet();
	private static boolean drawnSectionsKnown, pack, sunLooks;
	/** Whether something in this box could throw a shadow the player sees; null: it always could. */
	private static Predicate<AABB> throwsShadow;

	private static Entity decided;
	private static int decision;

	private Sight() {
	}

	public static void set(boolean value) {
		on = value;
	}

	/** Before the game collects what this frame shows. */
	public static void newFrame() {
		frame = (frame + 1) & 0x3fffffff;
		drawnSectionsKnown = false;
		decided = null;
		pack = ActivePack.get() != null;
		throwsShadow = on && pack ? SunView.casts() : null;
		sunLooks = !ShadowPace.nextKeeps();
	}

	/** Whether to draw a mob that the game would draw. */
	public static boolean of(Entity entity, Frustum view, float partialTick) {
		decided = null;
		if (!on) return true;
		AABB box = box(entity, partialTick);
		if (box == null) return true;
		int who = BOTH;
		if (view instanceof TwoViews two) {
			if (!two.asked()) return true;
			who = (two.player() ? PLAYER : NOBODY) | (two.sun() && sunLooks && (throwsShadow == null || throwsShadow.test(box)) ? SUN : NOBODY);
		} else if (!pack) who = PLAYER;
		if ((who & PLAYER) != 0 && hidden(entity, box)) who = view instanceof TwoViews ? who & ~PLAYER : NOBODY;
		decided = entity;
		decision = who;
		return who != NOBODY;
	}

	/** The mob's picture was made: notes for whom. */
	public static void made(Entity entity, EntityRenderState state) {
		if (state != null && pack) ((Drawing.Seen) state).osxshader$note(entity == decided ? decision : BOTH, entity == GAME.player);
	}

	/** For whom to draw a chest, sign, bell... (far-reaching ones, such as beacon beams: for everybody). */
	public static int ofBlock(BlockPos at, boolean farReaching) {
		if (!on || !pack || farReaching) return BOTH;
		if (!drawnSectionsKnown) {  // (only now: when the frame begins, the game has not yet chosen them)
			drawnSectionsKnown = true;
			drawnSections.clear();
			for (var section : GAME.levelRenderer.visibleSections()) drawnSections.add(section.getSectionNode());
		}
		int who = drawnSections.contains(SectionPos.asLong(at)) ? PLAYER : NOBODY;
		if (!sunLooks) return who;
		BlockPos corner = SectionPos.of(at).origin();
		return throwsShadow == null || throwsShadow.test(new AABB(corner).expandTowards(15, 15, 15)) ? who | SUN : who;
	}

	public static boolean ofParticle(double x, double y, double z) {
		return !on || seen(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(y), SectionPos.blockToSectionCoord(z));
	}

	/** The box the game itself tests; null for a mob that is always to be drawn. */
	private static AABB box(Entity entity, float partialTick) {
		if (entity instanceof Leashable tied && tied.getLeashHolder() != null) return null;  // (the rope reaches out of it)
		CullBox renderer = (CullBox) GAME.getEntityRenderDispatcher().getRenderer(entity);
		if (!renderer.osxshader$canBeCulled(entity)) return null;
		AABB box = renderer.osxshader$box(entity, partialTick).inflate(0.5);
		return box.hasNaN() || box.getSize() == 0 ? AABB.ofSize(entity.position(), 4, 4, 4) : box;
	}

	private static boolean hidden(Entity entity, AABB box) {
		Entity eyes = GAME.getCameraEntity();
		if (eyes != null && entity.getRootVehicle() == eyes.getRootVehicle()) return false;  // (oneself, one's horse)
		if (GAME.shouldEntityAppearGlowing(entity)) return false;  // (the game shows those through walls)
		int fromX = SectionPos.blockToSectionCoord(box.minX), toX = SectionPos.blockToSectionCoord(box.maxX);
		int fromY = SectionPos.blockToSectionCoord(box.minY), toY = SectionPos.blockToSectionCoord(box.maxY);
		int fromZ = SectionPos.blockToSectionCoord(box.minZ), toZ = SectionPos.blockToSectionCoord(box.maxZ);
		if (Math.max(toX - fromX, Math.max(toY - fromY, toZ - fromZ)) >= LARGE) return false;
		for (int x = fromX; x <= toX; x++)
			for (int y = fromY; y <= toY; y++)
				for (int z = fromZ; z <= toZ; z++)
					if (seen(x, y, z)) return false;
		return true;
	}

	/** Whether the game's search from the player's eyes got into this section. Where it knows nothing: yes. */
	private static boolean seen(int x, int y, int z) {
		long section = SectionPos.asLong(x, y, z);
		int slot = (x * 31 + z) * 31 + y & askedSection.length - 1;
		if (askedSection[slot] != section || answer[slot] >> 1 != frame) {
			askedSection[slot] = section;
			answer[slot] = frame << 1 | (search(x, y, z) ? 1 : 0);
		}
		return (answer[slot] & 1) != 0;
	}

	private static boolean search(int x, int y, int z) {
		var sections = GAME.levelRenderer.viewArea();
		var section = sections == null ? null : sections.getRenderSectionAt(SectionPos.of(x, y, z).origin());
		if (section == null) return true;  // (above or below the world, or too far away)
		try {
			return GAME.levelRenderer.sectionOcclusionGraph().getNode(section) != null;
		} catch (NullPointerException e) {
			return true;  // (the world has just been opened: the game has not searched yet)
		}
	}
}
