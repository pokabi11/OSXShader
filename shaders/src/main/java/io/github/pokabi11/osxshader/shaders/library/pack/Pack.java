// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A shader pack: everything in its {@code shaders} folder, read into memory once. After that neither the zip nor the disk is
 * touched, so a pack can be edited or replaced while it is in use. Paths are always inside that folder, with "/" between.
 */
public final class Pack {
  private static final Logger LOG = LoggerFactory.getLogger("osxshader");
  /** Far above any real pack; they stop a broken or hostile zip from filling the memory. */
  private static final int MOST_FILES = 16_384, LARGEST_FILE = 32 << 20, LARGEST_PACK = 256 << 20, LONGEST_CODE = 16 << 20, DEEPEST = 64;
  private static final Pattern INCLUDE = Pattern.compile("\\s*#\\s*include\\s+\"([^\"]+)\"\\s*(//.*)?");
  private static final Pattern VERSION = Pattern.compile("(?m)^\\s*#\\s*version.*\\n?");
  private static final Pattern IF = Pattern.compile("[ \\t]*#[ \\t]*(if|ifdef|ifndef|endif)\\b.*");
  private static final Pattern WORLD = Pattern.compile("(world-?\\d+)/.*");

  private final Path location;
  private final Map<String, byte[]> files;
  private final PackOptions options;
  private final String fingerprint;

  private Pack(Path location, Map<String, byte[]> files) throws PackException {
    if (files.isEmpty()) throw new PackException("The pack's shaders folder is empty");
    this.location = location;
    this.files = Collections.unmodifiableMap(files);
    this.options = PackOptions.find(files);
    this.fingerprint = fingerprint(files);
  }

  // ---- reading it from the disk ----

  public static Pack load(Path place) throws IOException {
    Path location = place.toAbsolutePath().normalize();
    Collector files = new Collector();
    if (Files.isDirectory(location)) fromFolder(location, files);
    else fromZip(location, files);
    return new Pack(location, files.found);
  }

  private static final class Collector {
    final Map<String, byte[]> found = new TreeMap<>();
    private long size;

    void add(String path, InputStream in) throws IOException {
      byte[] bytes = in.readNBytes(LARGEST_FILE + 1);
      size += bytes.length;
      if (bytes.length > LARGEST_FILE || size > LARGEST_PACK || found.size() == MOST_FILES)
        throw new PackException("The pack is too big (at " + path + ")");
      if (found.put(path, bytes) != null) throw new PackException("The pack has two files called " + path);
    }
  }

  private static void fromFolder(Path folder, Collector files) throws IOException {
    Path shaders = folder.resolve("shaders");
    if (!Files.isDirectory(shaders) && folder.endsWith("shaders")) shaders = folder;
    if (!Files.isDirectory(shaders)) throw new PackException("There is no shaders folder in it. Was it unzipped into a folder of its own?");
    try (var all = Files.walk(shaders, new FileVisitOption[0])) {
      for (Path p : (Iterable<Path>) all::iterator) {
        // a link could lead anywhere on this computer
        if (Files.isSymbolicLink(p)) throw new PackException("Packs can't contain links to other places: " + p);
        if (!Files.isRegularFile(p)) continue;
        try (InputStream in = Files.newInputStream(p)) {
          files.add(shaders.relativize(p).toString().replace('\\', '/'), in);
        }
      }
    }
  }

  private static void fromZip(Path file, Collector files) throws IOException {
    try (ZipFile zip = new ZipFile(file.toFile())) {
      if (zip.size() > 2 * MOST_FILES) throw new PackException("The pack has too many files");
      Set<String> roots = new TreeSet<>();
      List<ZipEntry> entries = new ArrayList<>(zip.size());
      for (var e : Collections.list(zip.entries())) {
        String name = e.getName();
        if (name.startsWith("__MACOSX/")) continue;  // (the Finder's own notes)
        for (String part : name.split("/", -1))
          if (part.equals("..") || part.equals(".") || part.isEmpty() && !name.endsWith("/") || part.matches(".*[\\\\:\\x00].*"))
            throw new PackException("The zip has a file with an unsafe name: " + name);
        entries.add(e);
        int at = ("/" + name).indexOf("/shaders/");
        if (at >= 0) roots.add(name.substring(0, at + "shaders/".length()));
      }
      if (!roots.contains("shaders/") && roots.size() != 1)
        throw new PackException(roots.isEmpty() ? "There is no shaders folder in the zip" : "The zip has several shaders folders: " + roots);
      String root = roots.contains("shaders/") ? "shaders/" : roots.iterator().next();
      for (ZipEntry e : entries) {
        if (e.isDirectory() || !e.getName().startsWith(root)) continue;
        try (InputStream in = zip.getInputStream(e)) {
          files.add(e.getName().substring(root.length()), in);
        }
      }
    }
  }

  /** The same for the same files, however they are packed. */
  private static String fingerprint(Map<String, byte[]> files) {
    try {
      MessageDigest sha = MessageDigest.getInstance("SHA-256");
      files.forEach((path, bytes) -> {
        sha.update((path + "\n" + bytes.length + "\n").getBytes(StandardCharsets.UTF_8));
        sha.update(bytes);
      });
      return HexFormat.of().formatHex(sha.digest());
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);  // (every Java has SHA-256)
    }
  }

  // ---- its files ----

  public Path location() {
    return location;
  }

  public String name() {
    return location.getFileName().toString();
  }

  public Set<String> files() {
    return files.keySet();
  }

  public String contentFingerprint() {
    return fingerprint;
  }

  public boolean contains(String path) throws PackException {
    return files.containsKey(clean(path));
  }

  public byte[] bytes(String path) throws PackException {
    return file(path).clone();
  }

  public String text(String path) throws PackException {
    return PackText.of(file(path));
  }

  private byte[] file(String path) throws PackException {
    byte[] bytes = files.get(clean(path));
    if (bytes == null) throw new PackException("The pack has no file " + path);
    return bytes;
  }

  /** "a/./b//../c" as "a/c"; a path that would leave the pack is refused. */
  private static String clean(String path) throws PackException {
    Deque<String> parts = new ArrayDeque<>();
    for (String part : path.split("/")) {
      if (part.matches(".*[\\\\:\\x00].*") || part.equals("..") && parts.isEmpty()) throw new PackException("Not a path inside the pack: " + path);
      if (part.equals("..")) parts.removeLast();
      else if (!part.isEmpty() && !part.equals(".")) parts.addLast(part);
    }
    return String.join("/", parts);
  }

  // ---- its settings ----

  public Map<String, PackOption> options() {
    return options.all();
  }

  public Map<String, String> optionValues(Map<String, String> chosen) {
    return options.values(chosen);
  }

  /** The macros the pack's settings files see: ours, and its options. A switch that is off doesn't exist; a value of 0 does. */
  public Map<String, String> definitions(Map<String, String> chosen, Map<String, String> ours) {
    Map<String, String> macros = new TreeMap<>(ours);
    options.values(chosen).forEach((name, value) -> {
      if (options.all().get(name).kind() != PackOption.Kind.SWITCH) macros.put(name, value);
      else if (value.equals("true")) macros.put(name, "");
      else macros.remove(name);
    });
    return Collections.unmodifiableMap(macros);
  }

  public PackProperties properties(Map<String, String> chosen, Map<String, String> ours) throws PackException {
    return PackProperties.parse(contains("shaders.properties") ? text("shaders.properties") : "", definitions(chosen, ours));
  }

  /** What a profile chooses; nothing when the pack has no such profile (one saved for another pack or version). */
  public Map<String, String> profileOverrides(String profile) throws PackException {
    Map<String, String> settings = properties(Map.of(), io.github.pokabi11.osxshader.shaders.frame.PackMacros.all()).values();
    Map<String, String> chosen = new TreeMap<>();
    if (settings.containsKey("profile." + profile)) profile("profile." + profile, settings, chosen, new ArrayDeque<>());
    else LOG.warn("{} has no profile {}: its own settings are used", name(), profile);
    chosen.keySet().retainAll(options.all().keySet());
    return Collections.unmodifiableMap(chosen);
  }

  /** A profile's words: OPTION, !OPTION, OPTION:value, OPTION=value, or profile.OTHER to start from another one. */
  private static void profile(String key, Map<String, String> settings, Map<String, String> chosen, Deque<String> inside) throws PackException {
    if (inside.contains(key)) throw new PackException("The pack's " + key + " leads back to itself");
    inside.push(key);
    for (String word : settings.get(key).trim().split("\\s+")) {
      String[] pair = word.split("[:=]", 2);
      if (word.startsWith("profile.")) {
        if (settings.containsKey(word)) profile(word, settings, chosen, inside);
        else LOG.warn("The pack's {} names {}, which it doesn't have", key, word);
      } else if (word.startsWith("!")) chosen.put(word.substring(1), "false");
      else if (!word.isEmpty()) chosen.put(pair[0], pair.length == 2 ? pair[1] : "true");
    }
    inside.pop();
  }

  // ---- its programs ----

  /**
   * The folder with a dimension's programs, "" for the top. dimension.properties decides where there is one; else world0,
   * world-1 (Nether) and world1 (End), and the top for a dimension without its folder.
   */
  public String dimensionFolder(String dimension) throws PackException {
    String wanted = full(dimension);
    if (contains("dimension.properties")) {
      String named = null, others = null;
      for (var line : PackProperties.parse(text("dimension.properties"), Map.of()).values().entrySet()) {
        if (!line.getKey().startsWith("dimension.")) continue;
        String folder = clean(line.getKey().substring("dimension.".length()));
        for (String id : line.getValue().split("\\s+")) {
          if (id.equals("*")) others = only(others, folder, "*");
          else if (full(id).equals(wanted)) named = only(named, folder, id);
        }
      }
      return named != null ? named : others != null ? others : "";
    }
    String folder = wanted.equals("minecraft:the_nether") ? "world-1" : wanted.equals("minecraft:the_end") ? "world1" : "world0";
    return files.keySet().stream().map(WORLD::matcher).anyMatch(m -> m.matches() && m.group(1).equals(folder)) ? folder : "";
  }

  private static String full(String id) {
    return id.contains(":") ? id : "minecraft:" + id;
  }

  private static String only(String before, String now, String id) throws PackException {
    if (before != null && !before.equals(now)) throw new PackException("dimension.properties gives " + id + " two folders");
    return now;
  }

  /** The programs in a folder, in alphabetical order. */
  public List<PackProgram> programs(String directory) throws PackException {
    String folder = clean(directory), inside = folder.isEmpty() ? "" : folder + "/";
    Map<String, Map<CodeStage, String>> found = new TreeMap<>();
    for (String path : files.keySet()) {
      if (!path.startsWith(inside)) continue;
      String file = path.substring(inside.length());
      for (CodeStage stage : CodeStage.values()) {
        if (!file.endsWith(stage.ending)) continue;
        String name = file.substring(0, file.length() - stage.ending.length());
        if (Names.is(name)) found.computeIfAbsent(name, n -> new EnumMap<>(CodeStage.class)).put(stage, path);
      }
    }
    List<PackProgram> programs = new ArrayList<>();
    found.forEach((name, paths) -> programs.add(new PackProgram(name, folder, Collections.unmodifiableMap(paths))));
    return programs;
  }

  /** A file of code as it is translated: with everything it includes, the player's choices, and our macros at the top. */
  public String source(String path, Map<String, String> chosen, Map<String, String> ours) throws PackException {
    StringBuilder out = new StringBuilder();
    include(clean(path), chosen, new ArrayDeque<>(), new LinkedHashMap<>(), out);
    if (ours.isEmpty()) return out.toString();

    StringBuilder macros = new StringBuilder();
    for (var macro : new TreeMap<>(ours).entrySet()) {
      if (!Names.is(macro.getKey()) || macro.getValue().matches("(?s).*[#\\n\\r].*")) throw new PackException("Not a macro: " + macro);
      macros.append("#define ").append(macro.getKey()).append(' ').append(macro.getValue()).append('\n');
    }
    Matcher version = VERSION.matcher(out);
    if (!version.find()) throw new PackException(path + " has no #version line");
    // Right after #version, as GLSL wants it; but before an #if around that line (Miniature), which already asks for them.
    // The translator writes its own #version, so either place works.
    boolean asks = out.substring(0, version.start()).lines().map(IF::matcher).anyMatch(m -> m.matches() && !m.group(1).equals("endif"));
    if (asks) out.insert(0, macros);
    else out.insert(version.end(), "\n" + macros);
    return out.toString();
  }

  /** numbers: every file so far and its number in the #line marks, by which an error message finds its file again. */
  private void include(String path, Map<String, String> chosen, Deque<String> inside, Map<String, Integer> numbers, StringBuilder out)
      throws PackException {
    if (inside.contains(path)) throw new PackException(path + " includes itself");
    if (inside.size() == DEEPEST) throw new PackException("Files include each other too deeply at " + path);
    inside.push(path);
    int number = numbers.computeIfAbsent(path, p -> numbers.size()), open = 0;
    String text = options.apply(path, text(path), chosen);
    String[] lines = text.split("\n", -1), visible = PackText.withoutBlockComments(text).split("\n", -1);
    for (int i = 0; i < lines.length; i++) {
      Matcher include = INCLUDE.matcher(visible[i]), condition = IF.matcher(visible[i]);
      if (condition.matches()) open = condition.group(1).equals("endif") ? Math.max(0, open - 1) : open + 1;
      if (include.matches()) {
        String other = include.group(1);
        other = clean(other.startsWith("/") ? other : path.substring(0, path.lastIndexOf('/') + 1) + other);
        out.append("#line 1 ").append(numbers.computeIfAbsent(other, p -> numbers.size())).append('\n');
        include(other, chosen, inside, numbers, out);
        out.append("#line ").append(i + 2).append(' ').append(number).append('\n');
      } else out.append(lines[i]).append('\n');
      if (out.length() > LONGEST_CODE) throw new PackException("The code of " + path + " is too long");
    }
    // An #if a file leaves open ends with the file, as in Iris; else it would swallow the rest of the file that includes it
    out.repeat("#endif\n", open);
    inside.pop();
  }
}
