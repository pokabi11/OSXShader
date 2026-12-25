// Original code of this project.
package io.github.pokabi11.osxshader.metal.backend;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * The frames handed to the graphics chip and not finished yet. Frames are numbered from 0; what a frame used is given back
 * once it is done. The render thread runs at most {@link #AHEAD} frames in front of the chip. Render thread only.
 */
final class FrameQueue {
	private static final int AHEAD = 2;

	private record Sent(long number, long commands, List<Runnable> afterwards) {
	}

	private final ArrayDeque<Sent> sent = new ArrayDeque<>();
	private List<Runnable> afterwards = new ArrayList<>();
	private long recording, finished = -1;
	private double busyUntil;
	private static volatile long busyNanos;

	/** The frame being recorded. */
	long recording() {
		return this.recording;
	}

	boolean finished(long number) {
		return number <= this.finished;
	}

	/** Runs task when the chip is done with the frame being recorded. */
	void afterwards(Runnable task) {
		this.afterwards.add(task);
	}

	/** The recorded frame is on its way; waits if the chip has fallen too far behind. */
	void sent(long commands) {
		this.sent.add(new Sent(this.recording++, commands, this.afterwards));
		this.afterwards = new ArrayList<>();
		while (this.sent.size() > AHEAD) this.finishOldest();
	}

	/** Whether the frame is done; with wait, not before it is. */
	boolean reached(long number, boolean wait) {
		while (!this.finished(number)) {
			Sent oldest = this.sent.peek();
			if (oldest == null) return false;
			if (!wait && !Native.done(oldest.commands)) return false;
			this.finishOldest();
		}
		return true;
	}

	void drain() {
		while (!this.sent.isEmpty()) this.finishOldest();
	}

	private void finishOldest() {
		Sent frame = this.sent.remove();
		Native.await(frame.commands);
		this.countBusy(Native.started(frame.commands), Native.ended(frame.commands));
		this.finished = frame.number;
		for (Runnable task : frame.afterwards) task.run();
		Native.release(frame.commands);
	}

	/** Frames overlap on the chip: only the part after the last one's end counts. */
	private void countBusy(double start, double end) {
		if (start <= 0 || end <= start) return;
		busyNanos += (long) (1e9 * Math.max(0, end - Math.max(start, this.busyUntil)));
		this.busyUntil = Math.max(this.busyUntil, end);
	}

	/** How long the graphics chip has worked for us since the start. Any thread. */
	static long busyNanos() {
		return busyNanos;
	}
}
