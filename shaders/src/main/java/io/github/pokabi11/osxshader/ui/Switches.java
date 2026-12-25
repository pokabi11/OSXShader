// Original code of this project.
package io.github.pokabi11.osxshader.ui;

import com.mojang.blaze3d.platform.MacosUtil;
import com.mojang.blaze3d.platform.Monitor;
import com.mojang.blaze3d.platform.VideoMode;
import com.mojang.blaze3d.platform.Window;
import io.github.pokabi11.osxshader.metal.backend.MetalBackend;
import io.github.pokabi11.osxshader.shaders.chunk.Leaves;
import io.github.pokabi11.osxshader.shaders.shadow.ShadowPace;
import io.github.pokabi11.osxshader.shaders.library.Choices;
import io.github.pokabi11.osxshader.shaders.library.FramePace;
import io.github.pokabi11.osxshader.shaders.library.VideoPage;
import io.github.pokabi11.osxshader.shaders.library.WorldSize;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.TextureFilteringMethod;
import net.minecraft.network.chat.Component;

/** The mod's own settings and the game's Video Settings, sorted by what they are for. All take effect at once, except Retina and the textures. */
final class Switches {
  private static final List<Integer> SIZES = List.of(100, 85, 75, 67, 50);

  private Switches() {}

  static void graphics(Rows rows) {
    Options game = Minecraft.getInstance().options;
    add(rows, game.graphicsPreset());
    rows.add(Cell.heading("Light"));
    add(rows, game.gamma(), game.ambientOcclusion(), game.entityShadows());
    rows.add(Cell.heading("Sky"));
    add(rows, game.cloudStatus(), game.cloudRange(), game.weatherRadius(), game.improvedFog());
    rows.add(Cell.heading("World"));
    add(rows, game.particles(), game.biomeBlendRadius(), game.cutoutLeaves(), game.improvedTransparency(), game.chunkSectionFadeInTime());
    rows.add(Cell.heading("Textures"));
    add(rows, game.mipmapLevels(), game.textureFiltering());
    rows.add(GameOption.cell(game.maxAnisotropyBit()).usable(() -> game.textureFiltering().get() == TextureFilteringMethod.ANISOTROPIC));
  }

  static void speed(Rows rows) {
    Options game = Minecraft.getInstance().options;
    rows.add(Cell.heading("Frames"));
    rows.add(onOff("FPS Counter", () -> VideoPage.showFps, on -> {
      VideoPage.showFps = on;
      Choices.set("fpsCounter", on);
    }));
    add(rows, game.framerateLimit(), game.enableVsync());
    rows.add(Cell.heading("Distance"));
    add(rows, game.renderDistance(), game.simulationDistance(), game.entityDistanceScaling());
    rows.add(Cell.heading("World"));
    rows.add(choice("Sun Shadows", () -> ShadowPace.half() ? "Every 2nd Frame" : "Every Frame", by -> {
      ShadowPace.half(!ShadowPace.half());
      Choices.set("shadowRate", ShadowPace.half() ? 2 : 1);
    }));
    rows.add(choice("Leaves", () -> Leaves.outerOnly() ? "Outer Layers" : "All", by -> Leaves.outerOnly(!Leaves.outerOnly())));
    add(rows, game.prioritizeChunkUpdates());
    rows.add(Cell.heading("Sharpness"));
    rows.add(choice("World Resolution", () -> size() + "%", Switches::stepSize));
    rows.add(choice("Upscaling", () -> WorldSize.upscale().title,
        by -> WorldSize.choose(step(WorldSize.Upscale.values(), WorldSize.upscale(), by))).usable(() -> size() < 100));
    rows.add(Cell.heading("While Away"));
    add(rows, game.inactivityFpsLimit());
    rows.add(choice("Other App in Front", () -> FramePace.slowBehind() ? FramePace.BEHIND + " FPS" : "Full Speed", by -> FramePace.slowBehind(!FramePace.slowBehind())));
  }

  static void display(Rows rows) {
    Options game = Minecraft.getInstance().options;
    rows.add(Cell.heading("Screen"));
    add(rows, game.fullscreen(), game.exclusiveFullscreen());
    rows.add(screenMode().usable(() -> game.exclusiveFullscreen().get()));
    if (MacosUtil.IS_MACOS) add(rows, game.macFullscreenMenuVisibility());
    // (amber, and its name says so, while the game still runs with the old choice)
    rows.add(Cell.choice(text("Retina"), () -> text((retinaNext() ? "On" : "Off") + (retinaNext() == MetalBackend.SHARP ? "" : " after restart")),
        by -> Choices.set("retina", !retinaNext())).changed(() -> retinaNext() != MetalBackend.SHARP));
    rows.add(Cell.heading("Menus"));
    add(rows, game.guiScale(), game.menuBackgroundBlurriness());
    rows.add(Cell.heading("While Playing"));
    add(rows, game.attackIndicator(), game.vignette(), game.showAutosaveIndicator());
  }

  /** Size and refresh rate of the display in exclusive fullscreen; the first stop leaves it as it is. */
  private static Cell screenMode() {
    Window window = Minecraft.getInstance().getWindow();
    Monitor display = window.findBestMonitor();
    int modes = display == null ? 0 : display.modeCount();
    return Cell.slider(text("Fullscreen Resolution"), modes + 1,
        () -> window.getPreferredFullscreenVideoMode().map(mode -> display == null ? 0 : display.indexOfMode(mode) + 1).orElse(0),
        stop -> {
          if (stop == 0) return Component.translatable("options.fullscreen.current");
          VideoMode mode = display.mode(stop - 1);
          return text(mode.getWidth() + " x " + mode.getHeight() + "  " + Math.round(mode.getRefreshRate()) + " Hz");
        },
        stop -> {
          window.setPreferredFullscreenVideoMode(stop == 0 ? Optional.empty() : Optional.of(display.mode(stop - 1)));
          window.changeFullscreenVideoMode();
          Minecraft.getInstance().options.save();
        });
  }

  private static void add(Rows rows, OptionInstance<?>... options) {
    for (OptionInstance<?> option : options) rows.add(GameOption.cell(option));
  }

  private static Component text(String text) {
    return Component.literal(text);
  }

  private static Cell onOff(String name, BooleanSupplier now, Consumer<Boolean> set) {
    return Cell.onOff(text(name), now, () -> set.accept(!now.getAsBoolean()));
  }

  private static Cell choice(String name, Supplier<String> value, IntConsumer step) {
    return Cell.choice(text(name), () -> text(value.get()), step);
  }

  private static <T> T step(T[] all, T now, int by) {
    return all[Math.floorMod(List.of(all).indexOf(now) + by, all.length)];
  }

  private static int size() {
    return Math.round(WorldSize.get() * 100);
  }

  /** To the next listed size (one typed into the file need not be listed). */
  private static void stepSize(int by) {
    int now = size(), at = 0;
    while (at < SIZES.size() - 1 && SIZES.get(at) > now) at++;
    WorldSize.choose(SIZES.get(Math.floorMod(at + by, SIZES.size())) / 100f);
  }

  /** Retina from the next start on (a Java argument goes before the setting, as it will then). */
  private static boolean retinaNext() {
    String argument = System.getProperty("osxshader.retina");
    return argument == null ? Choices.isOn("retina", true) : !argument.strip().equalsIgnoreCase("false");
  }
}
