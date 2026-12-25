// Original code of this project.
package io.github.pokabi11.osxshader.ui;

import io.github.pokabi11.osxshader.shaders.library.mixin.OptionTextAccess;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.network.chat.Component;

/** One of the game's own options as a cell: named by the game, in the player's language, and set the way the game sets it. */
final class GameOption {
  /** Finer steps than this can't be aimed at in a bar of our width. */
  private static final int FINEST = 200, SAMPLES = 2000;

  private GameOption() {}

  static <T> Cell cell(OptionInstance<T> option) {
    OptionTextAccess<T> texts = access(option);
    Component name = texts.osxshader$caption();
    Function<T, Component> text = texts.osxshader$text();
    if (option.get() instanceof Boolean) {
      @SuppressWarnings("unchecked") OptionInstance<Boolean> flag = (OptionInstance<Boolean>) option;
      return Cell.onOff(name, flag::get, () -> set(flag, !flag.get()));
    }
    if (option.values() instanceof OptionInstance.CycleableValueSet<T> choices)
      return Cell.choice(name, () -> value(text.apply(option.get())), by -> {
        List<T> all = choices.valueListSupplier().getSelectedList();
        set(option, all.get(Math.floorMod(all.indexOf(option.get()) + by, all.size())));
      });
    if (option.values() instanceof OptionInstance.SliderableValueSet<T> range) {
      List<T> stops = stops(range);
      return Cell.slider(name, stops.size(), () -> nearest(range, stops, option.get()), stop -> value(text.apply(stops.get(stop))),
          stop -> set(option, stops.get(stop)));
    }
    return Cell.note(name);
  }

  static <T> void set(OptionInstance<T> option, T value) {
    option.set(value);
    Minecraft.getInstance().options.save();
  }

  /** Every value the game's own slider can reach; of a continuous one, whole percents. */
  private static <T> List<T> stops(OptionInstance.SliderableValueSet<T> range) {
    List<T> all = distinct(range, SAMPLES);
    return all.size() <= FINEST ? all : distinct(range, 100);
  }

  private static <T> List<T> distinct(OptionInstance.SliderableValueSet<T> range, int samples) {
    List<T> all = new ArrayList<>();
    for (int i = 0; i <= samples; i++) {
      T value = range.fromSliderValue((double) i / samples);
      if (all.isEmpty() || !all.getLast().equals(value)) all.add(value);
    }
    return all;
  }

  private static <T> int nearest(OptionInstance.SliderableValueSet<T> range, List<T> stops, T now) {
    int exact = stops.indexOf(now);
    if (exact >= 0) return exact;
    double place = range.toSliderValue(now);
    int best = 0;
    for (int i = 1; i < stops.size(); i++)
      if (Math.abs(range.toSliderValue(stops.get(i)) - place) < Math.abs(range.toSliderValue(stops.get(best)) - place)) best = i;
    return best;
  }

  /** The game writes "Clouds: 128 chunks" on its sliders; the name already stands on the left of ours. */
  private static Component value(Component text) {
    String words = text.getString();
    int colon = Math.max(words.indexOf(':'), words.indexOf('\uFF1A'));
    return Component.literal(colon < 0 ? words : words.substring(colon + 1).strip());
  }

  @SuppressWarnings("unchecked")
  private static <T> OptionTextAccess<T> access(OptionInstance<T> option) {
    return (OptionTextAccess<T>) (Object) option;
  }
}
