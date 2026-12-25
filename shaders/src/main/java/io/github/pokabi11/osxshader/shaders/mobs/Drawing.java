// Original code of this project.
package io.github.pokabi11.osxshader.shaders.mobs;

import io.github.pokabi11.osxshader.shaders.chunk.PackChunks;
import io.github.pokabi11.osxshader.shaders.frame.ActivePack;
import io.github.pokabi11.osxshader.shaders.sight.Sight;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.feature.submit.SubmitNode;

/**
 * Remembers who something belongs to, from the mob to the draw. The game first lets every mob hand in its parts, then sorts the parts
 * of all mobs so that few draws do, and only then draws them: twice, with a shadow map. So each part carries a note, and only parts
 * with the same note are drawn together. Render thread.
 */
public final class Drawing {
	/** What the game has collected about a mob or a chest for this frame. */
	public interface Seen {
		/** For whom it is drawn, and whether it is the player's own body. */
		void osxshader$note(int eyes, boolean self);

		Who osxshader$who(Who.Kind kind, int number);
	}

	/** One part of it. */
	public interface Part {
		Who osxshader$who();
	}

	private static Who handingIn = Who.OTHER, drawn = Who.OTHER;

	private Drawing() {
	}

	public static void newFrame() {
		handingIn = drawn = Who.OTHER;
	}

	// ---- handing in ----

	public static Who of(EntityRenderState mob) {
		PackChunks pack = PackChunks.current();
		return pack == null ? Who.OTHER : ((Seen) mob).osxshader$who(Who.Kind.MOB, pack.numbers().entity(mob.entityType));
	}

	public static Who of(BlockEntityRenderState chest) {
		PackChunks pack = PackChunks.current();
		return pack == null ? Who.OTHER : ((Seen) chest).osxshader$who(Who.Kind.BLOCK, chest.blockState == null ? -1 : pack.numbers().applyAsInt(chest.blockState));
	}

	/** The parts that follow belong to this one, until {@link #end} is told what this returned. */
	public static Who begin(Who who) {
		Who before = handingIn;
		handingIn = who;
		return before;
	}

	public static void end(Who before) {
		handingIn = before;
	}

	/** (outside the world, as in the inventory, no pack draws) */
	public static Who handingIn() {
		return ActivePack.drawing() ? handingIn : Who.OTHER;
	}

	// ---- sorting ----

	public static Who of(SubmitNode part) {
		return part instanceof Part ours ? ours.osxshader$who() : Who.OTHER;
	}

	/** Parts of the same kind, split so that each lot has one note. Where their order matters, it stays. */
	public static List<Collection<SubmitNode>> lots(Collection<SubmitNode> parts, boolean ordered) {
		Who first = null;
		boolean same = true;
		for (SubmitNode part : parts) {
			Who who = of(part);
			if (first == null) first = who;
			else if (!first.equals(who)) {
				same = false;
				break;
			}
		}
		if (same) return List.of(parts);
		List<Collection<SubmitNode>> lots = new ArrayList<>();
		Map<Who, Collection<SubmitNode>> open = new LinkedHashMap<>();
		Who last = null;
		for (SubmitNode part : parts) {
			Who who = of(part);
			if (ordered && !who.equals(last)) open.clear();
			last = who;
			open.computeIfAbsent(who, one -> {
				Collection<SubmitNode> lot = new ArrayList<>();
				lots.add(lot);
				return lot;
			}).add(part);
		}
		return lots;
	}

	// ---- drawing ----

	/** A lot is about to be drawn. False: it doesn't belong in this picture. */
	public static boolean start(SubmitNode first) {
		Who who = of(first);
		if (!belongs(who)) return false;
		drawn = who;
		return true;
	}

	public static void done() {
		drawn = Who.OTHER;
	}

	public static Who drawn() {
		return drawn;
	}

	private static boolean belongs(Who who) {
		ActivePack pack = ActivePack.drawing() ? ActivePack.get() : null;
		if (pack == null || !pack.inShadow()) return (who.eyes() & Sight.PLAYER) != 0;
		if ((who.eyes() & Sight.SUN) == 0) return false;
		var settings = pack.programs().properties;
		return switch (who.kind()) {
			case OTHER -> true;
			case BLOCK -> !settings.get("shadowBlockEntities", "true").equals("false");
			// (a pack that saves itself the mobs may still ask for the player)
			case MOB -> !settings.get("shadowEntities", "true").equals("false") || who.self() && settings.get("shadowPlayer", "false").equals("true");
		};
	}
}
