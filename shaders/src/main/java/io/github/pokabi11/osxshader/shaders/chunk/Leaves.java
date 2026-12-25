// Original code of this project.
package io.github.pokabi11.osxshader.shaders.chunk;

import io.github.pokabi11.osxshader.shaders.library.Choices;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;

/**
 * The setting "Leaves". All: every leaf shows all its sides, also deep inside a tree. Outer layers: a side is left out where two more
 * leaves lie behind it, so a treetop is hollow, two leaves in. Holes in leaves are costly to draw, and a tree looks the same from outside.
 */
public final class Leaves {
	private static volatile boolean outerOnly = Boolean.parseBoolean(System.getProperty("osxshader.smartLeaves", Choices.get("smartLeaves", "false")).strip());

	private Leaves() {
	}

	public static boolean outerOnly() {
		return outerOnly;
	}

	public static void outerOnly(boolean value) {
		outerOnly = value;
		Choices.set("smartLeaves", value);
		Minecraft game = Minecraft.getInstance();
		if (game.level != null) game.levelExtractor.allChanged();
	}

	/** Whether to leave out this side of the leaf being built. */
	public static boolean inside(Direction side) {
		BuildNotes notes = outerOnly ? BuildNotes.current() : null;
		return notes != null && notes.twoLeaves(side);
	}
}
