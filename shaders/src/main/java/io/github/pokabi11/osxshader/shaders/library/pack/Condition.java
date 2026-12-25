// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What stands after {@code #if} and {@code program.NAME.enabled=}: numbers, macros and C's signs. A macro without a value
 * counts as 1, an unknown name as 0. Anything it can't read is an error, never silently true or false.
 */
public final class Condition {
  private final String text;
  private final Map<String, String> macros;
  /** The macros being looked into right now: one that leads back to itself is an error. */
  private final Set<String> open;
  /** In shader code, where C's rules hold: true and false are names like any other, a macro without a value counts as 0. */
  private final boolean code;
  private int at;

  private Condition(String text, Map<String, String> macros, Set<String> open, boolean code) {
    this.code = code;
    this.text = text;
    this.macros = macros;
    this.open = open;
  }

  public static boolean test(String text, Map<String, String> macros) throws PackException {
    return new Condition(text, macros, new HashSet<>(), false).whole() != 0;
  }

  public static boolean testCode(String text, Map<String, String> macros) throws PackException {
    return new Condition(text, macros, new HashSet<>(), true).whole() != 0;
  }

  private double whole() throws PackException {
    double v = value(1, true);
    if (next() != 0) throw wrong("can't be read from here on");
    return v;
  }

  /** How tightly a sign binds, as in C; 0: not a sign between two values. */
  private static int strength(String sign) {
    return switch (sign) {
      case "||" -> 1;
      case "&&" -> 2;
      case "|" -> 3;
      case "^" -> 4;
      case "&" -> 5;
      case "==", "!=" -> 6;
      case "<", ">", "<=", ">=" -> 7;
      case "<<", ">>" -> 8;
      case "+", "-" -> 9;
      case "*", "/", "%" -> 10;
      default -> 0;
    };
  }

  private String sign() {
    next();
    for (int length = 2; length > 0; length--)
      if (at + length <= text.length() && strength(text.substring(at, at + length)) > 0) return text.substring(at, at + length);
    return "";
  }

  /** counts: false in the half of || and && that no longer matters; it is read, but an error in its macros isn't one. */
  private double value(int weakest, boolean counts) throws PackException {
    double left = single(counts);
    while (true) {
      String sign = sign();
      int strength = strength(sign);
      if (strength < weakest) return left;  // (also the end: strength 0)
      at += sign.length();
      boolean settled = sign.equals("||") && left != 0 || sign.equals("&&") && left == 0;
      double right = value(strength + 1, counts && !settled);
      if (counts) left = join(sign, left, right);
    }
  }

  private double join(String sign, double a, double b) throws PackException {
    if (b == 0 && (sign.equals("/") || sign.equals("%"))) throw wrong("divides by zero");
    boolean yes;
    switch (sign) {
      case "+": return a + b;
      case "-": return a - b;
      case "*": return a * b;
      case "/": return a == (long) a && b == (long) b ? (long) a / (long) b : a / b;  // (whole numbers: as in C)
      case "%": return a % b;
      case "|": return (long) a | (long) b;
      case "&": return (long) a & (long) b;
      case "^": return (long) a ^ (long) b;
      case "<<": return (long) a << (long) b;
      case ">>": return (long) a >> (long) b;
      case "||": yes = a != 0 || b != 0; break;
      case "&&": yes = a != 0 && b != 0; break;
      case "==": yes = a == b; break;
      case "!=": yes = a != b; break;
      case "<": yes = a < b; break;
      case ">": yes = a > b; break;
      case "<=": yes = a <= b; break;
      default: yes = a >= b;
    }
    return yes ? 1 : 0;
  }

  private double single(boolean counts) throws PackException {
    char c = next();
    if ("!~-+(".indexOf(c) >= 0) {  // (0, the end, is in no string)
      at++;
      if (c == '(') {
        double inside = value(1, counts);
        close();
        return inside;
      }
      double v = single(counts);
      return c == '!' ? (v == 0 ? 1 : 0) : c == '~' ? ~(long) v : c == '-' ? -v : v;
    }
    String word = word(true);
    if (word.isEmpty()) throw wrong("misses a value");
    if (!Names.start(c)) return number(word);
    if (word.equals("defined")) {
      boolean bracket = next() == '(';
      if (bracket) at++;
      next();
      String name = word(false);
      if (!Names.is(name)) throw wrong("needs a name after defined");
      if (bracket) close();
      return macros.containsKey(name) ? 1 : 0;
    }
    if (!counts) return 0;
    if (!code && word.equals("true")) return 1;
    String meaning = macros.get(word);
    if (meaning == null || !code && word.equals("false")) return 0;
    if (meaning.isBlank()) return code ? 0 : 1;
    if (!open.add(word)) throw wrong("uses " + word + ", which is defined by itself");
    double v = new Condition(meaning, macros, open, code).whole();
    open.remove(word);
    return v;
  }

  /** The letters, digits and _ from here; with points in a number (3.14). */
  private String word(boolean numbers) {
    int from = at;
    boolean points = numbers && at < text.length() && !Names.start(text.charAt(at));
    while (at < text.length() && (Names.part(text.charAt(at)) || points && text.charAt(at) == '.')) at++;
    return text.substring(from, at);
  }

  private double number(String word) throws PackException {
    int end = word.length();
    boolean hex = word.length() > 2 && (word.charAt(1) | 32) == 'x' && word.charAt(0) == '0';
    while (end > 1 && (hex ? "uUlL" : "uUlLfF").indexOf(word.charAt(end - 1)) >= 0) end--;
    try {
      return hex ? Long.parseUnsignedLong(word.substring(2, end), 16) : Double.parseDouble(word.substring(0, end));
    } catch (NumberFormatException e) {
      throw wrong("has " + word + " where a number belongs");
    }
  }

  private void close() throws PackException {
    if (next() != ')') throw wrong("misses a )");
    at++;
  }

  private char next() {
    while (at < text.length() && Character.isWhitespace(text.charAt(at))) at++;
    return at < text.length() ? text.charAt(at) : 0;
  }

  private PackException wrong(String what) {
    return new PackException("The condition \"" + text + "\" " + what + " (character " + (at + 1) + ")");
  }
}
