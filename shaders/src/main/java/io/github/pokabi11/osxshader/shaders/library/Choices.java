// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library;

import io.github.pokabi11.osxshader.start.Saved;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.LoggerFactory;

/**
 * What the player chose, kept in config/osxshader-shaders.properties, and
 * the shader packs there are to choose from.
 *
 * <p>The file is read again whenever it has changed on disk, so an edit by hand counts, and lines this class does not know are kept.
 */
public final class Choices {
  private static Map<String, String> known = Map.of();
  private static long readStamp = Long.MIN_VALUE;

  private Choices() {}

  public static Path file() {
    return Saved.file(Saved.CHOICES);
  }

  public static synchronized String get(String name, String otherwise) {
    refresh();
    return known.getOrDefault(name, otherwise);
  }

  public static boolean isOn(String name, boolean otherwise) {
    String text = get(name, "").strip();
    return text.isEmpty() ? otherwise : text.equalsIgnoreCase("true");
  }

  public static synchronized void set(String name, Object value) {
    refresh();
    Map<String, String> next = new TreeMap<>(known);
    next.put(name, value.toString());
    known = next;
    try {
      Saved.write(file(), "Shader settings, written by the game (Video Settings). An empty pack= means shaders off.", next);
      readStamp = stamp();
    } catch (IOException e) {
      LoggerFactory.getLogger("osxshader").warn("The shader settings could not be saved to {}", file(), e);
    }
  }

  private static long stamp() {
    try {
      return Files.getLastModifiedTime(file()).toMillis() * 31 + Files.size(file());
    } catch (IOException e) {
      return -1; // (no file yet)
    }
  }

  private static void refresh() {
    long now = stamp();
    if (now == readStamp) return;
    readStamp = now;
    known = now == -1 ? Map.of() : Saved.read(file());
  }

  // ---- the shader pack ----

  public static Path packsFolder() {
    return FabricLoader.getInstance().getGameDir().resolve("shaderpacks");
  }

  /** The chosen pack's file name; empty when shaders are off. */
  public static String pack() {
    return System.getProperty("osxshader.shaders.pack", get("pack", "")).strip();
  }

  /** "" (off) first, then what lies in the packs folder, then the chosen pack if its file has gone. */
  public static List<String> packs() {
    LinkedHashSet<String> names = new LinkedHashSet<>(List.of(""));
    try (Stream<Path> files = Files.list(packsFolder())) {
      files.filter(file -> Files.isDirectory(file) || file.toString().toLowerCase().endsWith(".zip"))
          .map(file -> file.getFileName().toString())
          .filter(name -> !name.startsWith("."))
          .sorted(String.CASE_INSENSITIVE_ORDER)
          .forEach(names::add);
    } catch (IOException e) {
      // (no such folder: no packs)
    }
    names.add(pack());
    return List.copyOf(names);
  }

  /** From now on this pack ("" for none). */
  public static void use(String pack) {
    String before = pack();
    if (pack.isEmpty() && !before.isEmpty()) set("lastPack", before);
    set("pack", pack);
    PackSwitch.to(pack);
  }

  /** Off, or back to the pack used last. False: there is none to go back to. */
  public static boolean toggle() {
    if (!pack().isEmpty()) {
      use("");
      return true;
    }
    String last = get("lastPack", "");
    if (last.isEmpty() || !packs().contains(last)) return false;
    use(last);
    return true;
  }

  /** A pack's file name as people write it. */
  public static String title(String pack) {
    return pack.isEmpty() ? "Off" : pack.replaceFirst("(?i)\\.zip$", "").replace('_', ' ');
  }

  /** The quality profile chosen for a pack; "" for the pack's own choice. */
  public static String profile(String pack) {
    return get("profile." + pack, get("profile", "")).strip();
  }

  public static void setProfile(String pack, String profile) {
    set("profile." + pack, profile);
  }

  /** The profiles a pack offers, in its own order. */
  public static List<String> profiles(String pack) {
    if (pack.isEmpty()) return List.of();
    Path place = packsFolder().resolve(pack);
    try {
      if (Files.isDirectory(place)) return profilesIn(place);
      try (FileSystem zip = FileSystems.newFileSystem(place)) {
        return profilesIn(zip.getPath("/"));
      }
    } catch (IOException | RuntimeException e) {
      return List.of(); // (not readable: nothing to offer)
    }
  }

  private static List<String> profilesIn(Path root) throws IOException {
    Path file = root.resolve("shaders/shaders.properties");
    if (!Files.exists(file))
      // (packed together with its folder)
      try (Stream<Path> inside = Files.list(root)) {
        file = inside.map(folder -> folder.resolve("shaders/shaders.properties")).filter(Files::exists).findFirst().orElse(null);
      }
    List<String> names = new ArrayList<>();
    if (file == null) return names;
    for (String line : Files.readString(file, StandardCharsets.ISO_8859_1).split("\\R")) {
      int equals = line.indexOf('=');
      String key = equals < 0 ? "" : line.substring(0, equals).strip();
      if (key.startsWith("profile.") && key.length() > 8 && !names.contains(key.substring(8))) names.add(key.substring(8));
    }
    return names;
  }
}
