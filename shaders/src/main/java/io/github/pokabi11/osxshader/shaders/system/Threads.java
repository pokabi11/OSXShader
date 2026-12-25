// Original code of this project.
package io.github.pokabi11.osxshader.shaders.system;

import com.mojang.blaze3d.systems.RenderSystem;
import io.github.pokabi11.osxshader.metal.backend.Mac;
import io.github.pokabi11.osxshader.metal.backend.Mac.Urgency;

/** Tells macOS which of the game's threads the player waits for. It then gives them the fastest cores. */
public final class Threads {
	/**
	 * Building chunks is a lot of work and may take a moment. On a chip with cores between the fastest and the slowest (M6: 2, 4 and 6)
	 * it is sent there, so that the few fastest are free for drawing. Elsewhere it stays as it is, or it would end up on the slowest.
	 */
	private static final boolean MIDDLE_CORES = Mac.number("hw.nperflevels") > 2;
	private static final ThreadLocal<Boolean> TOLD = ThreadLocal.withInitial(() -> false);

	private Threads() {
	}

	public static void drawing() {
		Mac.urgency(Urgency.NOW);
	}

	public static void world() {
		Mac.urgency(Urgency.SOON);
	}

	/** Called for every chunk section. A few are built by the thread that draws; that one stays as it is. */
	public static void building() {
		if (!MIDDLE_CORES || TOLD.get()) return;
		TOLD.set(true);
		if (!RenderSystem.isOnRenderThread()) Mac.urgency(Urgency.LATER);
	}
}
