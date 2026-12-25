// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import com.mojang.renderpearl.api.textures.GpuTexture;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** What the rest of the mod and its built-in tests may ask the Metal renderer. */
public final class Measure {
	/** Numbers in the log now and then: only in test runs. */
	public static final boolean LOG = System.getProperty("osxshader.selftest") != null;
	/** Pipelines with this in their name draw nothing, to see what they cost. Render thread. */
	public static @Nullable String skip;

	private Measure() {
	}

	static boolean skips(String pipeline) {
		return skip != null && pipeline.contains(skip);
	}

	/** Prints how long the graphics chip takes for each pass (PassTimes). */
	public static void passes() {
		PassTimes.ask();
	}

	/** How long the graphics chip has worked for us since the start. */
	public static long busyNanos() {
		return FrameQueue.busyNanos();
	}

	/** Programs compiled, the milliseconds that took, pipelines made, the milliseconds that took. */
	public static long[] compiled() {
		try (MemoryStack stack = MemoryStack.stackPush()) {
			var four = stack.mallocLong(4);
			Native.compiled(MemoryUtil.memAddress(four));
			return new long[] {four.get(0), four.get(1) / 1_000_000, four.get(2), four.get(3) / 1_000_000};
		}
	}

	/** Counts from now on what the screen shows. */
	public static void countShows() {
		Native.countShows();
	}

	/** Pictures the screen has shown since, and how many came later than one refresh after the one before. */
	public static long[] shows() {
		return new long[] {Native.shows(), Native.lateShows()};
	}

	/** Metal's own object behind a texture. */
	public static long handle(GpuTexture texture) {
		return ((MetalTexture) texture).handle;
	}
}
