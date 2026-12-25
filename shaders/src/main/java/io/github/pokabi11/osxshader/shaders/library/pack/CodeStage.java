// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

/** The parts a program can have, by the ending of their file. */
public enum CodeStage {
  VERTEX("vsh"), FRAGMENT("fsh"), COMPUTE("csh"), GEOMETRY("gsh"), TESS_CONTROL("tcs"), TESS_EVALUATION("tes");

  final String ending;

  CodeStage(String ending) {
    this.ending = "." + ending;
  }
}
