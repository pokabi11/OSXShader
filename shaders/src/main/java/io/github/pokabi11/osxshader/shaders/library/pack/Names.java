// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

/** Names in shader code: a letter or _, then letters, digits and _. */
final class Names {
  private Names() {}

  static boolean start(char c) {
    return c == '_' || c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z';
  }

  static boolean part(char c) {
    return start(c) || c >= '0' && c <= '9';
  }

  static boolean is(String s) {
    return !s.isEmpty() && start(s.charAt(0)) && end(s, 0) == s.length();
  }

  /** Where the name that begins at from ends; from itself when none begins there. */
  static int end(String s, int from) {
    int i = from;
    if (i < s.length() && start(s.charAt(i))) while (i < s.length() && part(s.charAt(i))) i++;
    return i;
  }
}
