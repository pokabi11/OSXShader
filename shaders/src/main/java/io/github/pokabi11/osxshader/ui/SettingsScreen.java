// Original code of this project.
package io.github.pokabi11.osxshader.ui;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.pokabi11.osxshader.shaders.library.PackSwitch;
import io.github.pokabi11.osxshader.shaders.library.Choices;
import io.github.pokabi11.osxshader.shaders.library.Tell;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * All settings of the mod, and all of the game's Video Settings: a panel with tabs at the left edge, and beside it the world, as sharp as ever, to see what a change does.
 * It is laid out for the smallest window the game allows (320 x 240 units).
 */
public final class SettingsScreen extends Screen {
  public enum Tab {
    PACKS("Shaders"), OPTIONS("Pack"), GRAPHICS("Graphics"), SPEED("Speed"), DISPLAY("Display");

    final String title;

    Tab(String title) {
      this.title = title;
    }
  }

  private static final int EDGE = 5, TOP = 20, FOOT = 18, WIDEST = 270;

  private final Screen before;
  private Tab tab;
  private int left, top, wide, high;

  /** The settings of the pack in use, opened when its tab is; the pages gone into; the text looked for. */
  private PackSession session;
  private final Deque<String> pages = new ArrayDeque<>();
  private String search = "";
  private Rows main;
  private final Map<String, Double> scrolled = new HashMap<>();
  private Component message = Component.empty();
  private String shown = "";
  private final List<Object> textures = textures();

  public SettingsScreen(Screen before, Tab tab) {
    super(Component.literal("OSXShader"));
    this.before = before;
    this.tab = tab;
  }

  // ---- layout ----

  @Override
  protected void init() {
    wide = Math.min(width, WIDEST);
    high = height;
    left = top = 0;
    if (tab == Tab.OPTIONS && Choices.pack().isEmpty()) tab = Tab.PACKS;
    Tab[] tabs = Tab.values();
    for (Tab each : tabs) {
      int from = left + wide * each.ordinal() / tabs.length, to = left + wide * (each.ordinal() + 1) / tabs.length;
      addRenderableWidget(new TabLabel(from, top, to - from - (each.ordinal() < tabs.length - 1 ? 1 : 0), TOP, each.title, each == tab, usable(each), () -> open(each)));
    }
    int x = left + EDGE, y = top + TOP + EDGE, w = wide - 2 * EDGE, h = high - TOP - FOOT - 3 * EDGE;
    switch (tab) {
      case PACKS -> packs(x, y, w, h);
      case OPTIONS -> options(x, y, w, h);
      case SPEED -> Switches.speed(main = list(x, y, w, h));
      case GRAPHICS -> Switches.graphics(main = list(x, y, w, h));
      case DISPLAY -> Switches.display(main = list(x, y, w, h));
    }
    foot();
    main.setScrollAmount(scrolled.getOrDefault(place(), 0.0));
    shown = state();
  }

  private Rows list(int x, int y, int w, int h) {
    return addRenderableWidget(new Rows(x, y, w, h));
  }

  private void foot() {
    List<Cell> cells = new ArrayList<>();
    if (tab == Tab.OPTIONS && session != null) {
      cells.add(Cell.button(Component.literal("Reset"), session::reset).usable(session::changedFromAuthor));
      cells.add(Cell.button(Component.literal("Undo"), session::undo).usable(session::changed));
      cells.add(Cell.button(Component.literal("Apply"), session::save).usable(session::changed).marked(session::changed));
    }
    if (tab == Tab.PACKS) cells.add(Cell.button(Component.literal("Open Folder"), SettingsScreen::openFolder));
    cells.add(Cell.button(CommonComponents.GUI_DONE, this::onClose));
    int w = (wide - 2 * EDGE - 2 * (cells.size() - 1)) / cells.size(), x = left + EDGE;
    for (Cell cell : cells) {
      cell.setRectangle(w, FOOT, x, top + high - FOOT - EDGE);
      addRenderableWidget(cell);
      x += w + 2;
    }
  }

  @Override
  protected void extractBlurredBackground(GuiGraphicsExtractor g) {
    if (minecraft.level == null) super.extractBlurredBackground(g);
  }

  @Override
  protected void extractMenuBackground(GuiGraphicsExtractor g) {
    if (minecraft.level == null) super.extractMenuBackground(g);
    g.fill(left, top + TOP, left + wide, top + high, Look.PANEL);
  }

  private Stream<Cell> cells() {
    return children().stream().flatMap(child -> child instanceof Rows rows ? rows.cells() : child instanceof Cell one ? Stream.of(one) : Stream.empty());
  }

  /** Which list this is, for finding its place again. */
  private String place() {
    return tab + (tab == Tab.OPTIONS && !pages.isEmpty() ? pages.peek() : "");
  }

  private void rebuild() {
    rebuildWidgets();
  }

  private void remember() {
    if (main != null) scrolled.put(place(), main.scrollAmount());
  }

  private void open(Tab next) {
    remember();
    if (tab == Tab.OPTIONS && session != null) session.save();
    tab = next;
    search = "";
    message = Component.empty();
    rebuild();
  }

  // ---- shader packs ----

  private void packs(int x, int y, int w, int h) {
    main = list(x, y, w, h);
    boolean metal = io.github.pokabi11.osxshader.start.Hooks.metal();
    if (!message.getString().isEmpty()) main.add(Cell.note(message));
    if (!metal) main.add(Cell.note(bad("Shaders need Metal")));
    for (String pack : Choices.packs()) {
      main.add(Cell.button(Component.literal(Choices.title(pack)), () -> use(pack)).row(() -> state(pack), "loading")
          .marked(() -> pack.equals(Choices.pack())).usable(() -> metal));
      String failure = PackSwitch.problem(pack);
      if (!pack.isEmpty() && !Files.exists(Choices.packsFolder().resolve(pack))) main.add(Cell.note(bad("File missing")));
      else if (failure != null) main.add(Cell.note(bad(failure)));
    }
  }

  private void use(String pack) {
    remember();
    message = Component.empty();
    // (the one in use again: only worth it after it failed)
    if (!pack.equals(Choices.pack()) || PackSwitch.problem(pack) != null) Choices.use(pack);
    rebuild();
  }

  /** The colour bar of the row says which pack is chosen; words only while that is not yet, or not, what you see. */
  private static Component state(String pack) {
    if (!pack.isEmpty() && PackSwitch.problem(pack) != null) return bad("failed");
    if (!pack.equals(Choices.pack()) || pack.equals(PackSwitch.drawn())) return Component.empty();
    return Component.literal("loading").withColor(Look.CHANGED);
  }

  /** Changes when the pack tab has something new to say. */
  private String state() {
    return Choices.pack() + '|' + PackSwitch.drawn() + '|' + PackSwitch.wanted() + '|' + PackSwitch.problem(Choices.pack());
  }

  @Override
  public void tick() {
    super.tick();
    if (tab != Tab.PACKS || state().equals(shown)) return;
    remember();
    rebuild();
  }

  @Override
  public void onFilesDrop(List<Path> files) {
    if (tab != Tab.PACKS) open(Tab.PACKS);
    List<String> refused = new ArrayList<>();
    String first = null;
    boolean newer = false;
    for (Path file : files) {
      PackFiles.Result result = PackFiles.add(file);
      if (result == PackFiles.Result.REFUSED) refused.add(String.valueOf(file.getFileName()));
      else if (first == null) {
        first = file.getFileName().toString();
        newer = result == PackFiles.Result.NEWER;
      }
    }
    if (first != null) {
      if (newer && first.equals(PackSwitch.wanted())) PackSwitch.again();
      else use(first);
    }
    message = refused.isEmpty() ? Component.empty() : bad("Not a shader pack: " + String.join(", ", refused));
    rebuild();
  }

  private static void openFolder() {
    try {
      Files.createDirectories(Choices.packsFolder());
      new ProcessBuilder("open", Choices.packsFolder().toAbsolutePath().toString()).start();
    } catch (IOException e) {
      Tell.corner("The packs folder can't be opened", e.toString());
    }
  }

  // ---- the settings of the pack in use ----

  private void options(int x, int y, int w, int h) {
    String pack = Choices.pack();
    if (session == null || !session.name.equals(pack)) {
      session = pack.isEmpty() ? null : PackSession.open(pack, minecraft.options.languageCode);
      pages.clear();
    }
    if (session == null) {
      main = list(x, y, w, h);
      main.add(Cell.note(bad("Unreadable")));
      return;
    }
    int find = 84, back = 0;
    if (!pages.isEmpty()) {
      Cell cell = Cell.button(Component.literal("<"), this::back);
      back = 18;
      cell.setRectangle(back, 16, x, y);
      addRenderableWidget(cell);
      back += EDGE;
    }
    Cell title = Cell.note(Component.literal(pages.isEmpty() ? Choices.title(pack) : session.pageTitle(pages.peek())).withColor(Look.HEADING & 0xFFFFFF));
    title.setRectangle(w - find - back - EDGE, 16, x + back, y);
    addRenderableWidget(title);
    EditBox box = new EditBox(font, x + w - find, y, find, 16, Component.literal("Search"));
    box.setHint(Component.literal("Search").withStyle(ChatFormatting.DARK_GRAY));
    box.setValue(search);
    box.setResponder(text -> {
      search = text;
      fill();
      main.setScrollAmount(0);
    });
    addRenderableWidget(box);
    main = list(x, y + 16 + EDGE, w, h - 16 - EDGE);
    fill();
  }

  private void fill() {
    main.clear();
    String wanted = search.strip().toLowerCase(Locale.ROOT);
    if (!wanted.isEmpty()) {
      List<String> found = session.options().stream()
          .filter(option -> (session.title(option) + ' ' + option).toLowerCase(Locale.ROOT).contains(wanted)).toList();
      // (by page, so that "Strength" says of what)
      Map<String, String> places = session.places();
      Map<String, List<Cell>> pages = new TreeMap<>();
      for (String option : found) pages.computeIfAbsent(places.getOrDefault(option, "Other").replaceAll("§.", ""), page -> new ArrayList<>()).add(option(option));
      pages.forEach((page, cells) -> {
        main.add(Cell.heading(page));
        cells.forEach(main::add);
      });
      return;
    }
    String page = pages.isEmpty() ? "" : pages.peek();
    // (the profile always stands on top of the first page, wherever the author put it)
    if (page.isEmpty() && session.hasProfiles()) main.add(profile());
    List<String> things = session.page(page);
    Set<String> named = new LinkedHashSet<>(things);
    List<Cell> cells = new ArrayList<>();
    for (String thing : things) {
      if (thing.equals("*")) session.options().stream().filter(option -> !named.contains(option)).map(this::option).forEach(cells::add);
      else if (thing.equals("<profile>")) {
        if (!page.isEmpty()) cells.add(profile());
      } else if (thing.startsWith("[") && thing.endsWith("]")) cells.add(page(thing.substring(1, thing.length() - 1)));
      else if (session.has(thing)) cells.add(option(thing));
    }
    // (the author's name for the pack stands above already)
    if (page.isEmpty()) cells.removeIf(cell -> cell.plainName().equalsIgnoreCase(Choices.title(session.name)));
    cells.forEach(main::add);
  }

  private Cell profile() {
    return Cell.choice(Component.literal("Profile"), () -> Component.literal(session.profileTitle()), session::stepProfile)
        .changed(session::changedFromAuthor);
  }

  private Cell page(String page) {
    Cell cell = Cell.button(Component.literal(session.pageTitle(page)), () -> {
      remember();
      pages.push(page);
      rebuild();
    }).row(() -> Component.literal(">"), ">");
    String help = session.pageHelp(page);
    return help == null ? cell : cell.help(help);
  }

  private Cell option(String option) {
    List<String> allowed = session.allowed(option);
    Component name = Component.literal(session.title(option));
    String help = session.help(option);
    Cell cell;
    // (one value only: there to be read, like the author's name)
    if (allowed.size() < 2) cell = Cell.note(name);
    else if (session.slider(option))
      cell = Cell.slider(name, allowed.size(), () -> allowed.indexOf(session.value(option)), stop -> value(option, allowed.get(stop)),
          stop -> session.set(option, allowed.get(stop)));
    else if (session.isSwitch(option)) cell = Cell.onOff(name, () -> session.isOn(option, session.value(option)), () -> session.step(option, 1));
    else cell = Cell.choice(name, () -> value(option, session.value(option)), by -> session.step(option, by));
    cell.changed(() -> !session.value(option).equals(session.original(option)));
    return help == null ? cell : cell.help(help);
  }

  private Component value(String option, String value) {
    return Component.literal(session.valueTitle(option, value).replaceAll("§.", ""));
  }

  private void back() {
    pages.pop();
    search = "";
    rebuild();
  }

  // ---- keys, leaving ----

  /** (Another GUI Scale, another window size.) */
  @Override
  protected void repositionElements() {
    remember();
    super.repositionElements();
  }

  /** What the block textures are made from: they are only made anew once the settings close, as in the game, since it takes a while. */
  private static List<Object> textures() {
    Options game = Minecraft.getInstance().options;
    return List.of(game.mipmapLevels().get(), game.maxAnisotropyBit().get(), game.textureFiltering().get());
  }

  @Override
  public void removed() {
    super.removed();
    if (textures.equals(textures())) return;
    minecraft.updateMaxMipLevel(minecraft.options.mipmapLevels().get());
    minecraft.delayTextureReload();
  }

  @Override
  public boolean keyPressed(KeyEvent event) {
    if (event.isCycleFocus() && event.hasControlDown()) {
      int by = event.hasShiftDown() ? -1 : 1, next = tab.ordinal();
      do next = Math.floorMod(next + by, Tab.values().length);
      while (!usable(Tab.values()[next]));
      open(Tab.values()[next]);
      return true;
    }
    // (Esc goes up one page before it leaves)
    if (event.isEscape() && tab == Tab.OPTIONS && session != null && !pages.isEmpty()) {
      back();
      return true;
    }
    return super.keyPressed(event);
  }

  @Override
  public void onClose() {
    if (session != null) session.save();
    minecraft.gui.setScreen(before);
  }

  private static Component bad(String text) {
    return Component.literal(text).withColor(Look.BAD);
  }

  /** Where the world begins beside the panel, for the FPS number; 0 when our settings are not open. */
  public static int edge(Screen screen) {
    return screen instanceof SettingsScreen settings ? settings.wide : 0;
  }

  private static boolean usable(Tab tab) {
    return tab != Tab.OPTIONS || !Choices.pack().isEmpty();
  }

  // ---- for the self-test ----

  /**
   * The first cell whose name starts with {@code name}, clicked with the mouse at its middle, or, with {@code part} 0 to 1,
   * held at the middle, drawn to that part of its width and let go. What became of it.
   */
  public static String press(Screen screen, String name, boolean leftButton, double part) {
    if (!(screen instanceof SettingsScreen settings)) return "our settings are not open";
    Cell cell = settings.cells().filter(one -> one.plainName().toLowerCase(Locale.ROOT).startsWith(name.toLowerCase(Locale.ROOT))).findFirst().orElse(null);
    if (cell == null) return "nothing of that name";
    settings.main.show(cell);
    double x = cell.getX() + cell.getWidth() * (part >= 0 && !cell.isSlider() ? part : 0.5), y = cell.getY() + cell.getHeight() / 2.0;
    MouseButtonInfo info = new MouseButtonInfo(leftButton ? InputConstants.MOUSE_BUTTON_LEFT : InputConstants.MOUSE_BUTTON_RIGHT, 0);
    MouseButtonEvent event = new MouseButtonEvent(x, y, info);
    boolean taken = settings.mouseClicked(event, false);
    if (part >= 0 && cell.isSlider()) {
      event = new MouseButtonEvent(cell.getX() + cell.getWidth() * part, y, info);
      settings.mouseDragged(event, event.x() - x, 0);
    }
    settings.mouseReleased(event);
    return cell.getMessage().getString() + (taken ? "" : " (click not taken)");
  }

  public static void search(Screen screen, String text) {
    if (screen instanceof SettingsScreen settings)
      settings.children().stream().filter(EditBox.class::isInstance).findFirst().ifPresent(box -> ((EditBox) box).setValue(text));
  }
}
