// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

import java.util.Locale;

/**
 * Which pixels a program keeps, by their alpha: "GREATER 0.1" in shaders.properties. sign compares it in GLSL's words; without
 * one every pixel stays ({@link #OFF}) or, at NEVER, none.
 */
public record AlphaTest(String sign, float reference) {
  private static final String NONE = "never";
  public static final AlphaTest OFF = new AlphaTest("", 0);

  public static AlphaTest above(float reference) {
    return new AlphaTest(">", reference);
  }

  /** What {@code alphaTest.NAME=} says; otherwise where it says nothing, or only "true". */
  public static AlphaTest read(String text, AlphaTest otherwise) throws PackException {
    String[] words = text.strip().toUpperCase(Locale.ROOT).split("\\s+");
    String how = words[0].startsWith("GL_") ? words[0].substring(3) : words[0];
    if (how.isEmpty() || how.equals("TRUE")) return otherwise;
    String sign = switch (how) {
      case "OFF", "FALSE", "ALWAYS" -> "";
      case "NEVER" -> NONE;
      case "LESS" -> "<";
      case "LEQUAL" -> "<=";
      case "EQUAL" -> "==";
      case "NOTEQUAL" -> "!=";
      case "GEQUAL" -> ">=";
      case "GREATER" -> ">";
      default -> throw new PackException("There is no alpha test \"" + text + "\"");
    };
    if (sign.isEmpty()) return OFF;
    try {
      float reference = Float.parseFloat(words[1]);
      if (reference == reference) return new AlphaTest(sign, Math.clamp(reference, 0, 1));
    } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
      // told below
    }
    throw new PackException("The alpha test \"" + text + "\" needs a number");
  }

  public boolean on() {
    return !sign.isEmpty();
  }

  /** The GLSL condition under which a pixel stays. */
  public String keeps(String alpha, String reference) {
    return !on() ? "true" : sign.equals(NONE) ? "false" : "(" + alpha + ") " + sign + " (" + reference + ")";
  }
}
