// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import io.github.pokabi11.osxshader.metal.backend.Mac;
import io.github.pokabi11.osxshader.metal.backend.MetalSurface;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;

/**
 * The frame limit on top of Max Framerate, and what the display is told about it.
 *
 * <p>While another app is in front the game draws 15 frames a second (it goes on running as before); a choice in Video Settings.
 *
 * <p>With a limit, frames leave the game evenly but still reach the display a little early or late, so now and then one refresh shows
 * two frames' worth of movement and the next none. The display is therefore told the shortest time to keep each frame, when the
 * limit is a whole number of refreshes: 240, 120, 80, 60 on a 240 Hz display. Other limits it could only round, so they are left alone.
 */
public final class FramePace {
  public static final int BEHIND = 15;
  private static final double CLOSE = 0.03;

  /** For tests: as if another app were in front. */
  public static volatile boolean pretendBehind;

  private static volatile boolean slowBehind = Choices.isOn("backgroundFps", true);
  private static int hertz = 60, told = -1;
  private static long asked;

  private FramePace() {}

  public static boolean slowBehind() {
    return slowBehind;
  }

  public static void slowBehind(boolean on) {
    slowBehind = on;
    Choices.set("backgroundFps", on);
  }

  /** The limit to use where the game wants {@code limit}. Render thread, every frame. */
  public static int limit(int limit) {
    Minecraft game = Minecraft.getInstance();
    boolean behind = pretendBehind || game.getWindow() != null && !game.getWindow().isFocused();
    var server = game.getSingleplayerServer();
    // (friends playing in this world over LAN: macOS must not put it to sleep)
    Mac.stayAwake(behind && server != null && server.isPublished());
    if (behind && slowBehind) limit = Math.min(limit, BEHIND);
    tellDisplay(limit);
    return limit;
  }

  private static void tellDisplay(int limit) {
    long now = System.nanoTime();
    if (asked == 0 || now - asked > 2_000_000_000L) { // (the window may have moved to another display)
      asked = now;
      int rate = Math.max(30, Mac.screenRate());
      if (rate != hertz) told = -1;
      hertz = rate;
    }
    if (limit == told) return;
    told = limit;
    boolean limited = limit > 0 && limit < Options.UNLIMITED_FRAMERATE_CUTOFF;
    double refreshes = limited ? (double) hertz / limit : 0;
    boolean even = refreshes > 1 - CLOSE && Math.abs(refreshes - Math.round(refreshes)) <= CLOSE * refreshes;
    // (a hair less than the full time, or a frame that is exactly on time would wait for one refresh more)
    MetalSurface.showAtLeast(even ? 0.97 / limit : 0);
    // one frame per refresh on a fast display: show them in step with it
    MetalSurface.changeOnRefresh(even && limit > 60 && Math.round(refreshes) == 1);
  }
}
