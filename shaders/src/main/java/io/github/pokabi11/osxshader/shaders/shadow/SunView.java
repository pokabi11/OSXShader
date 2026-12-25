// Original code of this project.
package io.github.pokabi11.osxshader.shaders.shadow;

import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import io.github.pokabi11.osxshader.shaders.sight.TwoViews;
import io.github.pokabi11.osxshader.shaders.library.SunwardReach;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongPredicate;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.SectionPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

/**
 * What the sun (or the moon) sees: the shadow map is a picture of the world from there. The player's own view does not say what
 * belongs in it, as a tree behind the player may throw its shadow in front of them. Render thread.
 */
public final class SunView {
	/** How far the map reaches towards the light and away from it, where a pack doesn't say: as with Iris, packs are tuned to it. */
	private static final float TOWARDS = -100.05f, AWAY = 156;
	/** Kept around what is asked for: things move, and lean out of their section. */
	private static final double MARGIN = 16, REACH_MARGIN = 64;
	/** There are tens of thousands of sections, most of them empty: they are looked through in every eighth chunk at a time. */
	private static final int TURNS = 8;

	/** For the tests: with false, also what throws no shadow into view is drawn. */
	public static volatile boolean onlySeen = true;

	private static int turn;
	/** For each chunk in the view, the sections with something in them when it was last looked through. */
	private static RenderSection[][] filled = {};
	/** Sections with chests, signs and the like in the last shadow map. */
	private static List<RenderSection> withBlocks = List.of();

	private SunView() {
	}

	private static @Nullable ActivePack pack() {
		ActivePack pack = ActivePack.get();
		return pack != null && pack.hasShadows() ? pack : null;
	}

	private static Vec3 eyes() {
		return Minecraft.getInstance().gameRenderer.gameRenderState().levelRenderState.cameraRenderState.pos;
	}

	/** Points the view for this frame. */
	public static void aim(ActivePack pack) {
		var values = pack.programs().globals;
		float half = values.number("shadowDistance", 160), step = values.number("shadowIntervalSize", 2);
		if (!(half > 0)) throw new IllegalArgumentException("shadowDistance is " + half);
		Vector3f sun = new Vector3f(pack.values().light());
		Matrix4f view = new Matrix4f().lookAlong(sun.negate(new Vector3f()), Math.abs(sun.y) > 0.99f ? new Vector3f(0, 0, 1) : new Vector3f(0, 1, 0));
		// (it moves in steps, or the edges of all shadows would crawl along with the player)
		Vec3 eyes = eyes();
		if (step > 0) view.translate((float) past(eyes.x, step), (float) past(eyes.y, step), (float) past(eyes.z, step));
		float near = plane(values.number("shadowNearPlane", TOWARDS), -1), far = plane(values.number("shadowFarPlane", AWAY), 1);
		pack.values().sunSees(new Matrix4f().ortho(-half, half, -half, half, near < far ? near : TOWARDS, near < far ? far : AWAY), view);
	}

	private static double past(double at, double step) {
		return at - Math.floor(at / step) * step;
	}

	/** -1 stands for as far as the world is drawn. */
	private static float plane(float value, int side) {
		return value == -1 ? side * Minecraft.getInstance().options.getEffectiveRenderDistance() * 16f : value;
	}

	/** Null without a shadow map. */
	private static @Nullable Frustum volume() {
		ActivePack pack = pack();
		if (pack == null) return null;
		Frustum volume = new Frustum(pack.values().sunView(), new Matrix4f(pack.values().sunProjection()));
		Vec3 eyes = Minecraft.getInstance().gameRenderer.mainCamera().position();
		volume.prepare(eyes.x, eyes.y, eyes.z);
		return volume;
	}

	public static boolean exists() {
		return pack() != null;
	}

	/** For the game's search for mobs: what the player sees, and what the sun sees. */
	public static Frustum with(Frustum player) {
		Frustum sun = volume();
		return sun == null ? player : new TwoViews(player, sun);
	}

	/** Which boxes throw a shadow that the player could see; null without a shadow map. */
	public static @Nullable Predicate<AABB> casts() {
		Frustum volume = volume();
		if (volume == null) return null;
		SunwardReach reach = reach();
		return box -> volume.isVisible(box.inflate(MARGIN)) && (reach == null || reach.intersects(box));
	}

	/** Everything between what the player sees and the sun; null if this pack needs all of it. */
	private static @Nullable SunwardReach reach() {
		ActivePack pack = pack();
		if (!onlySeen || !pack.programs().shadowReach.allowed()) return null;
		return SunwardReach.of(pack.values().projection(), pack.values().view(), pack.values().light(), eyes(), REACH_MARGIN);
	}

	private static AABB box(ViewArea area, int x, int z) {
		return new AABB(x << 4, area.minSectionY() << 4, z << 4, x + 1 << 4, area.maxSectionY() + 1 << 4, z + 1 << 4);
	}

	/** Its place in {@link #filled}. The chunks move with the player, so sooner or later another one has the same place. */
	private static int place(int x, int z, int side) {
		return Math.floorMod(x, side) * side + Math.floorMod(z, side);
	}

	/** The sections the game should build if they have changed: those the player sees, and some the sun sees. Every frame. */
	public static ObjectArrayList<RenderSection> toBuild(ObjectArrayList<RenderSection> player, @Nullable ViewArea area, SectionUpdateTracker changes) {
		Frustum volume = area == null ? null : volume();
		if (volume == null) return player;
		LongPredicate needless = UnseenChunks.needless();
		List<RenderSection> more = new ArrayList<>(), inChunk = new ArrayList<>();
		SectionPos middle = area.getCameraSectionPos();
		int far = area.getViewDistance(), side = 2 * far + 1;
		if (filled.length != side * side) filled = new RenderSection[side * side][];
		turn = (turn + 1) % TURNS;
		for (int place = turn; place < side * side; place += TURNS) {
			int x = middle.x() - far + place / side, z = middle.z() - far + place % side;
			boolean seen = volume.isVisible(box(area, x, z).inflate(MARGIN));
			inChunk.clear();
			for (int y = area.minSectionY(); y <= area.maxSectionY(); y++) {
				long at = SectionPos.asLong(x, y, z);
				RenderSection section = area.getRenderSection(at);
				if (section == null || section.getSectionNode() != at) continue;
				if (section.getSectionMesh().hasRenderableLayers()) inChunk.add(section);
				if (!seen) continue;
				var state = changes.getDirtyState(at);
				if (state != null && state.isDirty() && (needless == null || !needless.test(at))) more.add(section);
			}
			filled[place(x, z, side)] = inChunk.toArray(RenderSection[]::new);
		}
		return joined(player, more);
	}

	/** Where to look for chests and the like. */
	public static ObjectArrayList<RenderSection> withBlocks(ObjectArrayList<RenderSection> player) {
		if (withBlocks.isEmpty() || !exists()) return player;
		var seen = new java.util.HashSet<>(player);
		return joined(player, withBlocks.stream().filter(section -> !seen.contains(section)).toList());
	}

	private static ObjectArrayList<RenderSection> joined(ObjectArrayList<RenderSection> player, List<RenderSection> more) {
		if (more.isEmpty()) return player;
		ObjectArrayList<RenderSection> all = new ObjectArrayList<>(player.size() + more.size());
		all.addAll(player);
		all.addAll(more);
		return all;
	}

	/** The sections to draw into the shadow map. */
	static ObjectArrayList<RenderSection> toDraw(ViewArea area) {
		Frustum volume = volume();
		SunwardReach reach = reach();
		Predicate<AABB> seen = box -> volume.isVisible(box) && (reach == null || reach.intersects(box));
		ObjectArrayList<RenderSection> all = new ObjectArrayList<>();
		List<RenderSection> blocks = new ArrayList<>();
		SectionPos middle = area.getCameraSectionPos();
		int far = area.getViewDistance(), side = 2 * far + 1;
		for (int x = middle.x() - far; filled.length == side * side && x <= middle.x() + far; x++)
			for (int z = middle.z() - far; z <= middle.z() + far; z++) {
				RenderSection[] inChunk = filled[place(x, z, side)];
				if (inChunk == null || inChunk.length == 0 || !seen.test(box(area, x, z))) continue;
				for (RenderSection section : inChunk) {
					long at = section.getSectionNode();
					if (SectionPos.x(at) != x || SectionPos.z(at) != z || !section.getSectionMesh().hasRenderableLayers() || !seen.test(section.getBoundingBox())) continue;
					all.add(section);
					if (!section.getSectionMesh().getRenderableBlockEntities().isEmpty()) blocks.add(section);
				}
			}
		withBlocks = blocks;
		return all;
	}

	/** The world, or all its sections, are gone. */
	public static void forget() {
		withBlocks = List.of();
		filled = new RenderSection[0][];
	}
}
