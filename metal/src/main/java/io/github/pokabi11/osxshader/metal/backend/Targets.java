// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

/**
 * The images one pass draws into and how each of them starts: with what it holds, with one value everywhere, or with
 * whatever is there because the pass covers it. Laid out as mu_pass reads it.
 */
final class Targets {
	private static final int SLOTS = 8, KEEP = 0, FILL = 1, IGNORE = 2, START_BYTES = 5 * Float.BYTES;

	private final long images = MemoryUtil.nmemCallocChecked(SLOTS, Long.BYTES), starts = MemoryUtil.nmemCallocChecked(SLOTS, START_BYTES);
	private int colours, width, height;
	private long depth;
	private boolean fillDepth;
	private float depthValue;

	/** Forgets everything; colours: how many colour slots the pass has, unused ones included; the size counts if there is no image at all. */
	void begin(int colours, int width, int height) {
		if (colours > SLOTS) throw new IllegalArgumentException(colours + " colour targets, Metal has " + SLOTS);
		this.colours = colours;
		MemoryUtil.memSet(this.images, 0, (long) colours * Long.BYTES);
		this.depth = 0;
		this.width = width;
		this.height = height;
		this.keepAll();
	}

	void colour(int slot, long image, int width, int height, @Nullable Vector4fc fill, boolean covered) {
		MemoryUtil.memPutLong(this.images + (long) slot * Long.BYTES, image);
		long start = this.starts + (long) slot * START_BYTES;
		MemoryUtil.memPutFloat(start, fill != null ? FILL : covered ? IGNORE : KEEP);
		if (fill != null) {
			for (int i = 0; i < 4; i++) MemoryUtil.memPutFloat(start + (1 + i) * (long) Float.BYTES, fill.get(i));
		}
		this.width = width;
		this.height = height;
	}

	/** fill: NaN keeps what the image holds. */
	void depth(long image, int width, int height, double fill) {
		this.depth = image;
		this.fillDepth = !Double.isNaN(fill);
		this.depthValue = this.fillDepth ? (float) fill : 0;
		this.width = width;
		this.height = height;
	}

	/** From here on every image keeps its contents: for opening the same pass again in the middle. */
	void keepAll() {
		MemoryUtil.memSet(this.starts, 0, (long) this.colours * START_BYTES);
		this.fillDepth = false;
		this.depthValue = 0;
	}

	/** Starts drawing into these images. False: the pass before had the same ones and simply goes on. */
	boolean open() {
		return !Native.pass(this.colours, this.images, this.starts, this.depth, this.fillDepth, this.depthValue, this.width, this.height);
	}

	int width() {
		return this.width;
	}

	int height() {
		return this.height;
	}
}
