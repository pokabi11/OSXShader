// Original code of this project.
package io.github.pokabi11.osxshader.ui;

import io.github.pokabi11.osxshader.start.Saved;
import io.github.pokabi11.osxshader.shaders.frame.PackMacros;
import io.github.pokabi11.osxshader.shaders.library.Choices;
import io.github.pokabi11.osxshader.shaders.library.Tell;
import io.github.pokabi11.osxshader.shaders.library.PackSwitch;
import io.github.pokabi11.osxshader.shaders.library.pack.Pack;
import io.github.pokabi11.osxshader.shaders.library.pack.PackException;
import io.github.pokabi11.osxshader.shaders.library.pack.PackOption;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.slf4j.LoggerFactory;

/**
 * The settings of one shader pack while the player changes them: a profile of the pack's author, and on top the options set one by one.
 * Nothing is saved before {@link #save}. The options go to shaderpacks/PACK.txt, the file Iris uses too.
 */
public final class PackSession {
  public final String name;
  private final Pack pack;
  private final Map<String, String> words, layout;
  private String profile, savedProfile;
  private Map<String, String> own, savedOwn;
  /** What the profile alone gives, and what profile and options give together; null after a change. */
  private Map<String, String> base, values;

  private PackSession(String name, String language) throws IOException {
    this.name = name;
    pack = Pack.load(Choices.packsFolder().resolve(name));
    words = words(pack, language);
    savedOwn = Saved.read(file());
    own = new TreeMap<>(savedOwn);
    String chosen = Choices.profile(name);
    savedProfile = profile = Choices.profiles(name).contains(chosen) ? chosen : "";
    layout = pack.properties(values(), PackMacros.all()).values();
  }

  /** Null, and a line in the log, when the pack can't be read. */
  public static PackSession open(String name, String language) {
    try {
      return new PackSession(name, language);
    } catch (IOException | RuntimeException e) {
      LoggerFactory.getLogger("osxshader").warn("The settings of the shader pack {} could not be read", name, e);
      return null;
    }
  }

  // ---- what the pack says about its settings ----

  /** The things on a page in the author's order: options, [pages], &lt;profile&gt;, &lt;empty&gt; and *. "" is the first page. */
  public List<String> page(String page) {
    String key = page.isEmpty() ? "screen" : "screen." + page, text = layout.getOrDefault(key, "").strip();
    if (text.isEmpty()) return page.isEmpty() ? List.of("*") : List.of();
    List<String> things = new ArrayList<>(List.of(text.split("\\s+")));
    // (free places are there to line up the author's columns; that only makes sense with as many columns as we show)
    if (!layout.getOrDefault(key + ".columns", "2").strip().equals("2")) things.removeIf("<empty>"::equals);
    return things;
  }

  public Set<String> options() {
    return new java.util.TreeSet<>(pack.options().keySet());
  }

  /** The title of the first page each option is found on; the ones on no page are missing. */
  public Map<String, String> places() {
    Map<String, String> places = new HashMap<>();
    Set<String> seen = new java.util.HashSet<>(Set.of(""));
    java.util.ArrayDeque<String> open = new java.util.ArrayDeque<>(seen);
    while (!open.isEmpty()) {
      String page = open.poll();
      for (String thing : page(page))
        if (thing.startsWith("[") && thing.endsWith("]")) {
          String inner = thing.substring(1, thing.length() - 1);
          if (seen.add(inner)) open.add(inner);
        } else if (has(thing)) places.putIfAbsent(thing, page.isEmpty() ? "General" : pageTitle(page));
    }
    return places;
  }

  public boolean has(String option) {
    return pack.options().containsKey(option);
  }

  public List<String> allowed(String option) {
    return pack.options().get(option).allowedValues();
  }

  public boolean slider(String option) {
    return List.of(layout.getOrDefault("sliders", "").strip().split("\\s+")).contains(option);
  }

  /** On or off, in the author's words too (some write two numbers and name them ON and OFF). */
  public boolean isSwitch(String option) {
    List<String> allowed = allowed(option);
    return allowed.size() == 2 && isOn(option, allowed.get(0)) != isOn(option, allowed.get(1))
        && allowed.stream().allMatch(value -> isOn(option, value) || plain(option, value).equalsIgnoreCase("off"));
  }

  public boolean isOn(String option, String value) {
    return plain(option, value).equalsIgnoreCase("on");
  }

  private String plain(String option, String value) {
    return valueTitle(option, value).replaceAll("§.", "").strip();
  }

  public String title(String option) {
    return words.getOrDefault("option." + option, option.replace('_', ' '));
  }

  public String pageTitle(String page) {
    return words.getOrDefault("screen." + page, page.replace('_', ' '));
  }

  /** The author's explanation, or null. */
  public String help(String option) {
    return words.get("option." + option + ".comment");
  }

  public String pageHelp(String page) {
    return words.get("screen." + page + ".comment");
  }

  public String valueTitle(String option, String value) {
    String named = words.get("value." + option + "." + value);
    if (named != null) return named;
    if (pack.options().get(option).kind() == PackOption.Kind.SWITCH) return value.equals("true") ? "On" : "Off";
    return words.getOrDefault("prefix." + option, "") + value + words.getOrDefault("suffix." + option, "");
  }

  // ---- what is chosen ----

  public String value(String option) {
    return values().getOrDefault(option, original(option));
  }

  public String original(String option) {
    return pack.options().get(option).defaultValue();
  }

  public void set(String option, String value) {
    own.remove(option);
    values = null;
    if (!value(option).equals(value)) own.put(option, value);
    values = null;
  }

  public void step(String option, int by) {
    List<String> allowed = allowed(option);
    set(option, allowed.get(Math.floorMod(Math.max(0, allowed.indexOf(value(option))) + by, allowed.size())));
  }

  public boolean hasProfiles() {
    return !Choices.profiles(name).isEmpty();
  }

  /** The next profile. It sets the options it names; the ones set by hand are dropped, as in Iris. */
  public void stepProfile(int by) {
    List<String> all = new ArrayList<>(List.of(""));
    all.addAll(Choices.profiles(name));
    profile = all.get(Math.floorMod(all.indexOf(profile) + by, all.size()));
    own.clear();
    base = values = null;
  }

  public String profileTitle() {
    return own.isEmpty() ? profile.isEmpty() ? "Default" : words.getOrDefault("profile." + profile, profile).replaceAll("§.", "") : "Custom";
  }

  public boolean changedFromAuthor() {
    return !profile.isEmpty() || !own.isEmpty();
  }

  /** Everything as the author made it. */
  public void reset() {
    profile = "";
    own.clear();
    base = values = null;
  }

  /** Back to what was saved last. */
  public void undo() {
    profile = savedProfile;
    own = new TreeMap<>(savedOwn);
    base = values = null;
  }

  public boolean changed() {
    return !profile.equals(savedProfile) || !own.equals(savedOwn);
  }

  /** Writes the settings, and loads the pack again if it is the one in use. */
  public void save() {
    if (!changed()) return;
    try {
      if (own.isEmpty()) Files.deleteIfExists(file());
      else Saved.write(file(), "Settings of this shader pack", own);
    } catch (IOException e) {
      LoggerFactory.getLogger("osxshader").warn("The settings of {} could not be saved", name, e);
      Tell.corner("Settings not saved", e.toString());
      return;
    }
    Choices.setProfile(name, profile);
    savedProfile = profile;
    savedOwn = new TreeMap<>(own);
    if (name.equals(PackSwitch.wanted())) PackSwitch.again();
  }

  private Map<String, String> values() {
    if (values != null) return values;
    if (base == null)
      try {
        base = profile.isEmpty() ? Map.of() : pack.profileOverrides(profile);
      } catch (PackException e) {
        base = Map.of(); // (a profile the author broke: as if it were empty)
      }
    Map<String, String> chosen = new TreeMap<>(base);
    chosen.putAll(own);
    return values = pack.optionValues(chosen);
  }

  private Path file() {
    return Choices.packsFolder().resolve(name + ".txt");
  }

  /** The pack's names and explanations: English, and over it the game's language where the pack has it. */
  private static Map<String, String> words(Pack pack, String language) {
    Map<String, String> words = new HashMap<>();
    for (String wanted : List.of("en_us", language))
      for (String path : pack.files())
        if (path.equalsIgnoreCase("lang/" + wanted + ".lang"))
          try {
            for (String line : pack.text(path).split("\\R")) {
              int equals = line.indexOf('=');
              if (equals > 0 && !line.startsWith("#")) words.put(line.substring(0, equals).strip(), line.substring(equals + 1).strip());
            }
          } catch (PackException e) {
            // (without it the options go by their plain names)
          }
    return words;
  }
}
