// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

import java.util.List;
import java.util.stream.Stream;

/** A setting of a pack: how it stands in the pack's code, its value there, and the values its author lists. */
public record PackOption(String name, Kind kind, String defaultValue, List<String> allowedValues) {
  public enum Kind {
    /** {@code #define NAME}, switched off as {@code //#define NAME}. */
    SWITCH,
    /** {@code #define NAME value // [choices]}. */
    DEFINE,
    /** {@code const int NAME = value; // [choices]}. */
    CONSTANT
  }

  public PackOption {
    if (allowedValues.contains(defaultValue)) allowedValues = List.copyOf(allowedValues);
    else allowedValues = Stream.concat(Stream.of(defaultValue), allowedValues.stream()).toList();
  }

  static PackOption toggle(String name, boolean on) {
    return new PackOption(name, Kind.SWITCH, String.valueOf(on), List.of("true", "false"));
  }
}
