// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.LoggerFactory;

/**
 * What a program asks of the loader with constants in its code: {@code const int shadowMapResolution = 2048;}, also inside a
 * comment where the shader compiler would not know the value ({@code const int colortex1Format = RGBA16F;}). Every constant
 * at the start of a line is kept; only the names someone asks for matter. A value that can't be read counts as not given.
 */
public final class PassConstants {
  public static final PassConstants NONE = new PassConstants(Map.of());

  private static final Pattern LINE = Pattern.compile("(?m)^[ \\t]*const\\s+\\w+\\s+(\\w+)[ \\t]*=[ \\t]*([^;\\n]+);");
  private static final Pattern OF_BUFFER = Pattern.compile("(.+?)(Format|ClearColor|Clear|MipmapEnabled|Mipmap|Nearest)");
  private static final Pattern NUMBERED = Pattern.compile("colortex(\\d{1,3})");
  private static final Pattern SHADOW = Pattern.compile("shadow[cC]olor(\\d{1,3})");
  /** The first eight colour buffers by the names they had before they were numbered. */
  private static final List<String> OLD_NAMES = List.of("gcolor", "gdepth", "gnormal", "composite", "gaux1", "gaux2", "gaux3", "gaux4");

  private final Map<String, String> plain;
  /** "Format", "Clear"... to buffer numbers to what was said; the shadow's own colour buffers apart. */
  private final Map<String, Map<Integer, String>> buffers = new HashMap<>(), shadowBuffers = new HashMap<>();
  private final Set<Integer> mipmapped = new HashSet<>();

  private PassConstants(Map<String, String> said) {
    plain = said;
    said.forEach((name, value) -> {
      Matcher m = OF_BUFFER.matcher(name);
      if (!m.matches()) return;
      Matcher shadow = SHADOW.matcher(m.group(1));
      int buffer = shadow.matches() ? Integer.parseInt(shadow.group(1)) : buffer(m.group(1));
      if (buffer >= 0) (shadow.matches() ? shadowBuffers : buffers).computeIfAbsent(m.group(2), what -> new TreeMap<>()).put(buffer, value);
    });
    buffers("MipmapEnabled").forEach((buffer, value) -> {
      if (yes(value, false)) mipmapped.add(buffer);
    });
  }

  /** From code whose #if parts are already decided; of a name given twice the later value counts. */
  public static PassConstants in(String code) {
    Map<String, String> said = new TreeMap<>();
    Matcher m = LINE.matcher(code);
    while (m.find()) said.put(m.group(1), m.group(2).strip());
    return said.isEmpty() ? NONE : new PassConstants(said);
  }

  /** Both together; where they disagree, later has the last word. */
  public PassConstants and(PassConstants later) {
    if (later.plain.isEmpty()) return this;
    Map<String, String> both = new TreeMap<>(plain);
    both.putAll(later.plain);
    return new PassConstants(both);
  }

  /** The number of a colour buffer, by its present or old name; -1: not one. */
  public static int buffer(String name) {
    Matcher m = NUMBERED.matcher(name);
    return m.matches() ? Integer.parseInt(m.group(1)) : OLD_NAMES.indexOf(name);
  }

  /** What was said about the colour buffers: "Format", "Clear" or "ClearColor". */
  public Map<Integer, String> buffers(String what) {
    return buffers.getOrDefault(what, Map.of());
  }

  /** The same for the shadow's colour buffers; also "Mipmap" and "Nearest". */
  public Map<Integer, String> shadowBuffers(String what) {
    return shadowBuffers.getOrDefault(what, Map.of());
  }

  /** The colour buffers this program reads smaller versions of. */
  public Set<Integer> mipmapped() {
    return mipmapped;
  }

  /** As written, or null. */
  public String text(String name) {
    return plain.get(name);
  }

  public float number(String name, float otherwise) {
    String value = plain.get(name);
    if (value == null) return otherwise;
    Float number = number(value);
    if (number != null) return number;
    LoggerFactory.getLogger("osxshader").warn("Shader pack: {} = {} is not a number; {} is used", name, value, otherwise);
    return otherwise;
  }

  public boolean yes(String name) {
    return yes(plain.get(name), false);
  }

  public static boolean yes(String value, boolean otherwise) {
    return "true".equals(value) || !"false".equals(value) && otherwise;
  }

  /** {@code vec4(r, g, b, a)}, or {@code vec4(all)}; null if it is neither. */
  public static float[] colour(String value) {
    if (value == null) return null;
    int open = value.indexOf('('), close = value.lastIndexOf(')');
    if (close < open || open < 0 || !value.substring(0, open).strip().equals("vec4")) return null;
    String[] parts = value.substring(open + 1, close).split(",");
    if (parts.length != 1 && parts.length != 4) return null;
    float[] colour = new float[4];
    for (int i = 0; i < 4; i++) {
      Float part = number(parts[parts.length == 1 ? 0 : i]);
      if (part == null) return null;
      colour[i] = part;
    }
    return colour;
  }

  /** The preprocessor may have put a space behind a minus. */
  private static Float number(String value) {
    try {
      float number = Float.parseFloat(value.replace(" ", ""));
      return Float.isFinite(number) ? number : null;
    } catch (NumberFormatException e) {
      return null;
    }
  }
}
