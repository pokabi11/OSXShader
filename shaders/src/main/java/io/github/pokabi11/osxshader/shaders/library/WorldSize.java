// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import java.util.Locale;

/**
 * How many pixels the world is drawn with, and what makes the smaller picture full size again. Always the size the player chose:
 * nothing lowers it behind their back. Menus and text are never scaled.
 */
public final class WorldSize {
  public enum Upscale {
    /** Apple's MetalFX. */
    METALFX("Apple MetalFX"),
    /** Cubic, with a little sharpening. */
    SMOOTH("Smooth"),
    /** Linear: the cheapest. */
    FAST("Fast");

    public final String title;

    Upscale(String title) {
      this.title = title;
    }

    static Upscale of(String name) {
      return switch (name.strip().toLowerCase(Locale.ROOT)) {
        case "fast" -> FAST;
        case "smooth" -> SMOOTH;
        default -> METALFX;
      };
    }
  }

  private static final float SMALLEST = 0.5f;
  private static volatile float share = parse(System.getProperty("osxshader.renderScale", Choices.get("renderScale", "1")));
  private static volatile Upscale upscale = Upscale.of(System.getProperty("osxshader.upscaler", Choices.get("upscaler", "metalfx")));

  private WorldSize() {}

  private static float parse(String text) {
    try {
      float value = Float.parseFloat(text.strip());
      return value >= SMALLEST && value <= 1 ? value : value > 0 && value < SMALLEST ? SMALLEST : 1;
    } catch (NumberFormatException e) {
      return 1; // ("auto", from older versions)
    }
  }

  /** The world's width and height as a share of the window's, 0.5 to 1. */
  public static float get() {
    return share;
  }

  public static void choose(float value) {
    share = parse(Float.toString(value));
    Choices.set("renderScale", String.format(Locale.ROOT, "%.2f", share));
  }

  public static Upscale upscale() {
    return upscale;
  }

  public static void choose(Upscale value) {
    upscale = value;
    Choices.set("upscaler", value.name().toLowerCase(Locale.ROOT));
  }

  /** For tests: neither is saved. */
  public static void tryOut(String size, String upscaler) {
    if (size != null) share = parse(size);
    if (upscaler != null) upscale = Upscale.of(upscaler);
  }

  public static boolean metalFx() {
    return upscale == Upscale.METALFX;
  }

  public static boolean fast() {
    return upscale == Upscale.FAST;
  }

  /** Sharpening for the smooth upscale: none at full size, 0.4 at half, in steps of 0.1 (each step is a pipeline of its own). */
  public static float sharpening() {
    return Math.round((1 - share) * 8) / 10f;
  }
}
