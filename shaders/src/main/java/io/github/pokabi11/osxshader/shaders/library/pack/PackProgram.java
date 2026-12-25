// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

import java.util.Map;

/** A program of a pack ({@code composite1}), the dimension folder it is in ("" at the top) and its files in the pack. */
public record PackProgram(String name, String directory, Map<CodeStage, String> paths) {
  public String identifier() {
    return directory.isEmpty() ? name : directory + "/" + name;
  }
}
