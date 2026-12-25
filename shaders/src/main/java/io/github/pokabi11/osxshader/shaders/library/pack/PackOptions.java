// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The settings a pack offers, found where OptiFine and Iris find them: in the code itself. A {@code #define NAME} that the code
 * asks about with #ifdef or #ifndef is a switch; a #define or const with its choices in a comment, {@code // [1 2 3]}, is a
 * choice. Choosing a value rewrites that line before the code is translated.
 */
public final class PackOptions {
  private static final Logger LOG = LoggerFactory.getLogger("osxshader");
  private static final Pattern CODE = Pattern.compile(".*\\.(glsl|vsh|fsh|csh|gsh|tcs|tes|inc)");
  private static final Pattern INCLUDE = Pattern.compile("(?m)^[ \\t]*#[ \\t]*include[ \\t]+\"(?:[^\"]*/)?([^\"/]+)\"");
  private static final Pattern ASKED = Pattern.compile("(?m)^[ \\t]*#[ \\t]*ifn?def[ \\t]+(\\w+)");
  private static final Pattern DEFINE = Pattern.compile("[ \\t]*(?<off>//[ \\t]*)?#[ \\t]*define[ \\t]+(?<name>[A-Za-z_]\\w*)(?<rest>.*)");
  private static final Pattern CONST =
      Pattern.compile("[ \\t]*const[ \\t]+(?:bool|int|float)[ \\t]+(?<name>[A-Za-z_]\\w*)[ \\t]*=(?<value>[^;]+);(?<rest>.*)");
  private static final Pattern CHOICES = Pattern.compile("//\\s*\\[([^]]+)]");
  /** What a value outside the author's list may look like: a number or a name, nothing that could be more code. */
  private static final Pattern HARMLESS = Pattern.compile("[-+]?[0-9.]+[fF]?|[A-Za-z_]\\w*");

  /** The option declared on a line of a file. */
  private record Place(int line, PackOption option) {}

  private final Map<String, PackOption> options = new TreeMap<>();
  private final Map<String, List<Place>> places = new HashMap<>();

  private PackOptions() {}

  public static PackOptions find(Map<String, byte[]> files) {
    PackOptions found = new PackOptions();
    // Files of code: by their ending, or because another one includes them (Sildur's shaders.settings)
    Set<String> included = new HashSet<>();
    files.forEach((path, bytes) -> {
      if (CODE.matcher(path).matches()) INCLUDE.matcher(PackText.of(bytes)).results().forEach(m -> included.add(m.group(1)));
    });
    Map<String, String> code = new TreeMap<>();
    Set<String> asked = new HashSet<>();
    files.forEach((path, bytes) -> {
      if (!CODE.matcher(path).matches() && !included.contains(path.substring(path.lastIndexOf('/') + 1))) return;
      String text = PackText.withoutBlockComments(PackText.of(bytes));
      code.put(path, text);
      ASKED.matcher(text).results().forEach(m -> asked.add(m.group(1)));
    });
    Author author = Author.of(files.get("shaders.properties"));

    Set<String> disputed = new HashSet<>();
    code.forEach((path, text) -> {
      List<Place> here = new ArrayList<>();
      String[] lines = text.split("\n", -1);
      for (int i = 0; i < lines.length; i++) {
        PackOption option = read(lines[i], asked, author);
        if (option == null) continue;
        here.add(new Place(i, option));
        PackOption other = found.options.putIfAbsent(option.name(), option);
        if (other != null && !other.equals(option)) disputed.add(option.name());
      }
      found.places.put(path, here);
    });
    // Two files that disagree about an option: as in Iris it isn't offered, and each file keeps its own value
    found.options.keySet().removeAll(disputed);
    found.places.values().forEach(list -> list.removeIf(p -> disputed.contains(p.option().name())));
    return found;
  }

  /** What the author's settings pages say: whether there are any, and every word on them. */
  private record Author(boolean hasPages, Set<String> words) {
    static Author of(byte[] file) {
      boolean pages = false;
      Set<String> words = new HashSet<>();
      if (file != null)
        for (String line : PackText.of(file).split("\n")) {
          String s = line.stripLeading();
          boolean page = s.startsWith("screen.") || s.startsWith("screen=");
          pages |= page;
          if (!page && !s.startsWith("profile.") && !s.startsWith("program.")) continue;
          for (int i = 0; i < s.length(); i++) {
            int end = Names.end(s, i);
            if (end == i) continue;
            words.add(s.substring(i, end));
            i = end;
          }
        }
      return new Author(pages, words);
    }

    /** A #define that is on may be the code's own business; with settings pages, only those named there are the player's. */
    boolean offers(String name) {
      return !hasPages || words.contains(name);
    }
  }

  private static PackOption read(String line, Set<String> asked, Author author) {
    Matcher m = DEFINE.matcher(line);
    if (m.matches()) {
      String name = m.group("name"), rest = m.group("rest"), value = rest.split("//", 2)[0].trim();
      boolean on = m.group("off") == null;
      if (value.isEmpty() && asked.contains(name) && (!on || author.offers(name))) return PackOption.toggle(name, on);
      return on ? choice(name, PackOption.Kind.DEFINE, value, rest) : null;
    }
    m = CONST.matcher(line);
    return m.matches() ? choice(m.group("name"), PackOption.Kind.CONSTANT, m.group("value").trim(), m.group("rest")) : null;
  }

  private static PackOption choice(String name, PackOption.Kind kind, String value, String rest) {
    Matcher m = CHOICES.matcher(rest);
    return m.find() ? new PackOption(name, kind, value, List.of(m.group(1).trim().split("\\s+"))) : null;
  }

  /** Every option by name, in alphabetical order. */
  public Map<String, PackOption> all() {
    return Collections.unmodifiableMap(options);
  }

  /**
   * Every option's value with these choices made. A choice that doesn't fit is left out and the pack's own value stays: saved
   * settings outlive the pack version they were made for.
   */
  public Map<String, String> values(Map<String, String> chosen) {
    Map<String, String> values = new TreeMap<>();
    options.values().forEach(o -> values.put(o.name(), o.defaultValue()));
    chosen.forEach((name, raw) -> {
      PackOption option = options.get(name);
      String value = raw.strip();
      if (option == null) LOG.warn("The pack has no option {}", name);
      else if (option.allowedValues().contains(value) || option.kind() != PackOption.Kind.SWITCH && HARMLESS.matcher(value).matches())
        values.put(name, value);
      else LOG.warn("The pack's option {} can't be '{}'", name, value);
    });
    return Collections.unmodifiableMap(values);
  }

  /** A file's text with the choices written into it. */
  public String apply(String path, String text, Map<String, String> chosen) {
    List<Place> here = places.getOrDefault(path, List.of());
    if (chosen.isEmpty() || here.isEmpty()) return text;
    String[] lines = text.split("\n", -1);
    for (Place place : here) {
      PackOption option = place.option();
      String value = chosen.get(option.name()), line = lines[place.line()];
      if (value == null) continue;
      lines[place.line()] = switch (option.kind()) {
        case SWITCH -> (value.equals("true") ? "#define " : "//#define ") + option.name();
        case DEFINE -> "#define " + option.name() + " " + value + (line.contains("//") ? " " + line.substring(line.indexOf("//")) : "");
        case CONSTANT -> {
          int equals = line.indexOf('=') + 1;
          yield line.substring(0, equals) + " " + value + line.substring(line.indexOf(';', equals));
        }
      };
    }
    return String.join("\n", lines);
  }
}
