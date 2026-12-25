// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

import java.nio.charset.StandardCharsets;

/** Text files of a pack. */
public final class PackText {
  private PackText() {}

  /** A file's text, every line ending in a plain \n whichever system wrote it. */
  public static String of(byte[] file) {
    return new String(file, StandardCharsets.UTF_8).replace("\r\n", "\n").replace('\r', '\n');
  }

  /**
   * The text with everything between slash-star and star-slash turned into spaces, so lines and columns stay where they were.
   * Neither counts inside a // comment or a "quoted" path.
   */
  public static String withoutBlockComments(String text) {
    char[] out = text.toCharArray();
    int i = 0;
    while (i < out.length) {
      if (text.startsWith("/*", i)) {
        int close = text.indexOf("*/", i + 2), end = close < 0 ? out.length : close + 2;
        for (; i < end; i++) if (out[i] != '\n') out[i] = ' ';
      } else if (text.startsWith("//", i)) {
        int line = text.indexOf('\n', i);
        i = line < 0 ? out.length : line;
      } else if (out[i] == '"') {
        for (i++; i < out.length && out[i] != '"' && out[i] != '\n'; i++) if (out[i] == '\\') i++;
        i++;
      } else i++;
    }
    return new String(out);
  }
}
