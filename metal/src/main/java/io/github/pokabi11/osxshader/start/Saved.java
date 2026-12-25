// Original code of this project.
package io.github.pokabi11.osxshader.start;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.Properties;
import java.util.TreeMap;
import net.fabricmc.loader.api.FabricLoader;

/** Files of name=value lines in the config folder. */
public final class Saved {
  /** What the player chose in the game. */
  public static final String CHOICES = "osxshader-shaders.properties";
  /** Switches for testing, as they would stand behind -D; not there unless somebody makes it. */
  static final String SWITCHES = "osxshader.properties";

  private Saved() {}

  public static Path file(String name) {
    return FabricLoader.getInstance().getConfigDir().resolve(name);
  }

  /** What a file says; empty if there is none. Read line by line, so that one damaged line does not cost the others. */
  public static Map<String, String> read(Path file) {
    Map<String, String> found = new TreeMap<>();
    if (!Files.isRegularFile(file)) return found;
    try {
      // (never fails on odd bytes, as reading it as UTF-8 text would)
      return parse(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    } catch (IOException e) {
      System.out.println("[osxshader] " + file.getFileName() + " could not be read: " + e);
      return found;
    }
  }

  public static Map<String, String> parse(String text) {
    Map<String, String> found = new TreeMap<>();
    StringBuilder whole = new StringBuilder();
    for (String line : (text + "\n").split("\\R", -1)) {
      // (a line that ends in a single \\ goes on in the next one, unless it is a remark)
      whole.append(line).append('\n');
      int end = line.length();
      while (end > 0 && line.charAt(end - 1) == '\\') end--;
      if ((line.length() - end) % 2 == 1 && !whole.toString().stripLeading().matches("(?s)[#!].*")) continue;
      Properties one = new Properties();
      try {
        one.load(new StringReader(whole.toString()));
      } catch (IOException | IllegalArgumentException e) {
        // (a damaged line)
      }
      one.forEach((name, value) -> found.put(name.toString(), value.toString().strip()));
      whole.setLength(0);
    }
    return found;
  }

  /** Whole or not at all: a crash half way leaves the old file. */
  public static void write(Path file, String remark, Map<String, String> content) throws IOException {
    StringBuilder text = new StringBuilder("# ").append(remark).append('\n');
    content.forEach((name, value) -> text.append(escaped(name, true)).append('=').append(escaped(value, false)).append('\n'));
    Files.createDirectories(file.getParent());
    Path draft = file.resolveSibling(file.getFileName() + ".new");
    Files.writeString(draft, text);
    Files.move(draft, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
  }

  /** Characters that mean something in such a file, and those not every reader of it knows. */
  private static String escaped(String text, boolean name) {
    StringBuilder out = new StringBuilder();
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '\n') out.append("\\n");
      else if (c > 126) out.append(String.format("\\u%04x", (int) c));
      else {
        if (c == '\\' || c == ' ' && (name || i == 0) || name && (c == '=' || c == ':' || i == 0 && (c == '#' || c == '!'))) out.append('\\');
        out.append(c);
      }
    }
    return out.toString();
  }

  /** A choice as it was when the game started: a -D switch of that name first, then the file. */
  public static String atStart(String name, String otherwise) {
    String given = System.getProperty("osxshader." + name);
    return given != null ? given.strip() : read(file(CHOICES)).getOrDefault(name, otherwise);
  }
}
