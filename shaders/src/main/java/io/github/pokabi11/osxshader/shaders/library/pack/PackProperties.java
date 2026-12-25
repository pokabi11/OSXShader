// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * shaders.properties and its relatives (block.properties, dimension.properties ...): lines {@code key=value}, some of them only
 * there under an {@code #if}. Lines that start with any other # are comments.
 */
public final class PackProperties {
  private final Map<String, String> values;

  private PackProperties(Map<String, String> values) {
    this.values = Collections.unmodifiableMap(values);
  }

  /** The keys and values, in alphabetical order. */
  public Map<String, String> values() {
    return values;
  }

  public String get(String key, String otherwise) {
    return values.getOrDefault(key, otherwise);
  }

  /** Whether the pack wants this program now ({@code program.NAME.enabled=condition}). */
  public boolean programEnabled(String program, Map<String, String> macros) throws PackException {
    String condition = get("program." + program + ".enabled", null);
    return condition == null || Condition.test(condition, macros);
  }

  public static PackProperties parse(String text, Map<String, String> macros) throws PackException {
    return new PackProperties(io.github.pokabi11.osxshader.start.Saved.parse(new Lines(macros).kept(text)));
  }

  /** Goes through a file and keeps the lines whose #if applies; the others become empty, so line numbers stay right. */
  private static final class Lines {
    /** An #if: whether its lines apply now, whether one of its parts already did (or none may), whether #else has come. */
    private static final class Block {
      boolean applies, done, last;
    }

    private final Map<String, String> macros;
    private final ArrayDeque<Block> blocks = new ArrayDeque<>();

    Lines(Map<String, String> macros) {
      this.macros = new HashMap<>(macros);
    }

    private boolean applies() {
      return blocks.isEmpty() || blocks.peek().applies;
    }

    String kept(String text) throws PackException {
      StringBuilder out = new StringBuilder(text.length());
      int number = 0;
      for (String line : text.split("\\R", -1)) {
        number++;
        try {
          if (!directive(line) && applies()) out.append(line);
        } catch (PackException e) {
          throw new PackException("Line " + number + ": " + e.getMessage(), e);
        }
        out.append('\n');
      }
      if (!blocks.isEmpty()) throw new PackException("An #if has no #endif");
      return out.toString();
    }

    private boolean directive(String line) throws PackException {
      String s = line.strip();
      if (!s.startsWith("#")) return false;
      s = s.substring(1).stripLeading();
      int end = Names.end(s, 0), comment = s.indexOf("//", end);
      String word = s.substring(0, end), rest = s.substring(end, comment < 0 ? s.length() : comment).strip();
      switch (word) {
        case "if", "ifdef", "ifndef" -> {
          Block b = new Block();
          boolean outside = applies();
          b.applies = outside && (word.equals("if") ? Condition.test(rest, macros) : macros.containsKey(name(rest)) == word.equals("ifdef"));
          b.done = !outside || b.applies;
          blocks.push(b);
        }
        case "elif", "else" -> {
          Block b = current(word);
          if (b.last) throw new PackException("#" + word + " after #else");
          b.last = word.equals("else");
          if (b.last) nothing(word, rest);
          b.applies = !b.done && (b.last || Condition.test(rest, macros));
          b.done |= b.applies;
        }
        case "endif" -> {
          current(word);
          nothing(word, rest);
          blocks.pop();
        }
        case "define" -> {
          if (!applies()) break;
          int gap = Names.end(rest, 0);
          name(rest.split("\\s", 2)[0]);
          macros.put(rest.substring(0, gap), rest.substring(gap).strip());
        }
        case "undef" -> {
          if (applies()) macros.remove(name(rest));
        }
        case "error" -> {
          if (applies()) throw new PackException("The pack stops here: " + rest);
        }
        default -> {
          return false;
        }
      }
      return true;
    }

    private Block current(String word) throws PackException {
      if (blocks.isEmpty()) throw new PackException("#" + word + " without an #if");
      return blocks.peek();
    }

    private static void nothing(String word, String rest) throws PackException {
      if (!rest.isEmpty()) throw new PackException("Nothing may follow #" + word + ": " + rest);
    }

    private static String name(String s) throws PackException {
      if (!Names.is(s)) throw new PackException("Not a name: " + s);
      return s;
    }
  }
}
