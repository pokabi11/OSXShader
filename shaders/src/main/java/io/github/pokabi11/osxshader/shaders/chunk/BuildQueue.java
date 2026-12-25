// Original code of this project.
package io.github.pokabi11.osxshader.shaders.chunk;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher.RenderSection.SectionTask;
import net.minecraft.world.phys.Vec3;

/**
 * The chunk sections waiting to be built, nearest first. The game looks through its whole list for each one it takes; with shadows
 * thousands wait, and its threads spent more time looking than building.
 */
public final class BuildQueue {
	/** Sorted anew when the player has moved this far. */
	private static final double MOVED = 8;
	/** A section that is already shown and has changed counts as half as far away. */
	private static final double CHANGED = 0.25;

	private record Waiting(SectionTask task, double distance, long number) {
	}

	private final PriorityQueue<Waiting> queue = new PriorityQueue<>(Comparator.comparingDouble(Waiting::distance).thenComparingLong(Waiting::number));
	private Vec3 from = Vec3.ZERO;
	private long number;
	private volatile int size;

	public synchronized void add(SectionTask task) {
		double distance = task.getRenderOrigin().distToCenterSqr(this.from);
		this.queue.add(new Waiting(task, task.isRecompile() ? distance * CHANGED : distance, this.number++));
		this.size = this.queue.size();
	}

	public synchronized SectionTask next(Vec3 eyes) {
		if (!eyes.closerThan(this.from, MOVED)) {
			this.from = eyes;
			List<Waiting> all = new ArrayList<>(this.queue);
			this.queue.clear();
			for (Waiting waiting : all) if (!waiting.task.isCancelled) this.add(waiting.task);
		}
		Waiting nearest = this.queue.poll();
		while (nearest != null && nearest.task.isCancelled) nearest = this.queue.poll();
		this.size = this.queue.size();
		return nearest == null ? null : nearest.task;
	}

	public int size() {
		return this.size;
	}

	public synchronized void clear() {
		for (Waiting waiting : this.queue) waiting.task.cancel();
		this.queue.clear();
		this.size = 0;
	}
}
