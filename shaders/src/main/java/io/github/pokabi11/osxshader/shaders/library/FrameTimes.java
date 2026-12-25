// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import io.github.pokabi11.osxshader.metal.backend.Measure;
import java.util.Arrays;
import java.util.Locale;

/** Measures the frames being drawn, for the built-in tests. Written on the render thread, read from any. */
public final class FrameTimes {
  /** One second of frames: time from frame to frame and time the graphics chip worked, in milliseconds per frame. */
  public record Second(long number, double frameMs, double gpuMs) {}

  private static final long SECOND = 1_000_000_000L;
  /** A longer gap is a pause (a menu, a world loading), not a slow frame. */
  private static final long PAUSE = SECOND / 4;

  private static volatile Second last = new Second(0, 0, 0);
  private static volatile long count, thread = -1;
  private static final long[] ends = new long[8192];
  private static long before, began, gpuBegan, summed;
  private static int frames;

  private FrameTimes() {}

  /** Once per frame, always at the same point of it. */
  public static void frame() {
    long now = System.nanoTime(), took = now - before;
    before = now;
    if (thread < 0) thread = Thread.currentThread().threadId();
    ends[(int) (count % ends.length)] = now;
    count++;
    if (took > PAUSE || began == 0) {
      began = now;
      gpuBegan = Measure.busyNanos();
      summed = frames = 0;
      return;
    }
    summed += took;
    frames++;
    if (now - began < SECOND) return;
    long gpu = Measure.busyNanos();
    double perFrame = 1e6 * frames, frameMs = summed / perFrame;
    // (no graphics timing on this system: the frame time stands in)
    last = new Second(last.number + 1, frameMs, gpu > gpuBegan ? (gpu - gpuBegan) / perFrame : frameMs);
    began = now;
    gpuBegan = gpu;
    summed = frames = 0;
  }

  public static Second last() {
    return last;
  }

  public static long count() {
    return count;
  }

  /** The render thread's id, -1 before the first frame. */
  public static long thread() {
    return thread;
  }

  /** The slowest frames of the last ten seconds, in words. */
  public static String slowest() {
    long[] times = ends.clone();
    Arrays.sort(times);
    long since = System.nanoTime() - 10 * SECOND;
    double[] gaps = new double[times.length];
    int n = 0;
    for (int i = 1; i < times.length; i++) if (times[i - 1] > since) gaps[n++] = (times[i] - times[i - 1]) / 1e6;
    if (n == 0) return "no frames";
    Arrays.sort(gaps, 0, n);
    return String.format(Locale.ROOT, "worst %.0f ms, 99th pct %.0f ms over %d frames", gaps[n - 1], gaps[(int) (n * 0.99)], n);
  }
}
