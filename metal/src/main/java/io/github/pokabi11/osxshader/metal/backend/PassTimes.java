// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import org.lwjgl.system.MemoryUtil;

/**
 * How long the graphics chip works on each pass, for the built-in tests: the average of {@link #FRAMES} frames, printed when
 * they are through. Costs nothing until asked for. passes.py reads the lines.
 */
final class PassTimes {
	private static final int FRAMES = 100, PASSES = 512;
	private static volatile boolean asked;

	private final MetalEncoder encoder;
	private final List<String> names = new ArrayList<>();
	private boolean timing;
	private int toTime;
	private Average average;
	private long marks;

	PassTimes(MetalEncoder encoder) {
		this.encoder = encoder;
	}

	static void ask() {
		asked = true;
	}

	/** A pass, or compute work, begins. */
	void opened(Supplier<String> label) {
		if (this.timing && this.names.size() < Native.timed()) this.names.add(label.get());
	}

	/** Takes this frame's marks away from the encoder; they can be read when the frame is done. */
	void beforeSending() {
		if (this.timing) this.marks = Native.takeMarks();
	}

	/** The frame is sent: reads its marks when it is done, and starts on the next frame if there is more to time. */
	void sent(long frame) {
		if (this.timing) {
			Average into = this.average;
			long taken = this.marks;
			List<String> passes = List.copyOf(this.names);
			boolean last = --this.toTime == 0;
			this.encoder.afterGpuFinishes(() -> {
				into.total += 1e6 * (Native.ended(frame) - Native.started(frame));
				into.read(taken, passes);
				if (last) into.print();
			});
		}
		if (asked && this.toTime == 0) {
			asked = false;
			this.toTime = FRAMES;
			this.average = new Average();
		}
		this.names.clear();
		this.timing = this.toTime > 0 && Native.time(PASSES);
		if (!this.timing) this.toTime = 0;
	}

	/** Only frames with the same passes as the first one can be averaged (some packs draw shadows every other frame). */
	private static final class Average {
		private List<String> passes;
		private double[] vertex, fragment;
		private double total;
		private int frames, alike;

		void read(long marks, List<String> labels) {
			this.frames++;
			if (this.passes == null) {
				this.passes = labels;
				this.vertex = new double[labels.size()];
				this.fragment = new double[labels.size()];
			}
			boolean same = this.passes.size() == labels.size();
			long times = MemoryUtil.nmemAllocChecked(PASSES * 32L);
			if (!labels.isEmpty()) Native.readMarks(marks, labels.size() * 4, times);
			Native.release(marks);
			if (same) this.alike++;
			for (int i = 0; same && i < labels.size(); i++) {
				this.vertex[i] += took(times + i * 32L);
				this.fragment[i] += took(times + i * 32L + 16);
			}
			MemoryUtil.nmemFree(times);
		}

		private static double took(long at) {
			double start = MemoryUtil.memGetDouble(at), end = MemoryUtil.memGetDouble(at + 8);
			return start < 0 || end < start ? 0 : end - start;
		}

		void print() {
			System.out.printf(Locale.ROOT, "osxshader gpu: submits of %d frames took %.0f us on average (%d of them alike)%n", this.frames,
				this.total / this.frames, this.alike);
			for (int i = 0; i < this.passes.size(); i++) System.out.printf(Locale.ROOT, "osxshader gpu: #%d vertex %6.0f us, fragment %6.0f us  {%s}%n", i,
				this.vertex[i] / this.alike, this.fragment[i] / this.alike, this.passes.get(i));
		}
	}
}
