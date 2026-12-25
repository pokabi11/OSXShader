// Original code of this project.
package io.github.pokabi11.osxshader.shaders.library.pack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleBinaryOperator;
import java.util.function.DoubleUnaryOperator;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;

/**
 * The values a pack computes itself once a frame: {@code uniform.TYPE.NAME=formula} and {@code variable.TYPE.NAME=formula} in
 * shaders.properties. A uniform goes to the pack's shaders, a variable only helps other formulas.
 *
 * <p>Every formula is built once, when the pack loads: a vector's formula once for each component, with every name already
 * tied to the cell that holds its value. A frame then only walks those cells; each is worked out at most once a frame, and
 * only when something asks for it (so a smooth() behind an if() that isn't taken stands still).
 */
public final class Formulas {
  private static final int MOST = 512, LONGEST = 1 << 16, DEEPEST = 200;
  private static final Set<String> TOLD = ConcurrentHashMap.newKeySet();

  /** What the game supplies. */
  public interface Game {
    /** The numbers under a name: one, or those of a vector; null if there is none of that name. */
    double @Nullable [] value(String name);
  }

  /** A piece of a formula. */
  private interface Step {
    double get() throws PackException;
  }

  /** One number of this frame: a formula's (component's) result, or a value from the game. */
  private abstract class Cell implements Step {
    private long when = -1;
    private double value;

    abstract double work() throws PackException;

    @Override
    public final double get() throws PackException {
      if (when != frame) {
        double v = work();
        // as a shader would go on with it: never NaN, never past the largest float (1 / frameTime in the first frame)
        value = v != v ? 0 : Math.max(-Float.MAX_VALUE, Math.min(Float.MAX_VALUE, v));
        when = frame;
      }
      return value;
    }
  }

  /** A formula of the pack; cells: one, or one for each component of a vector. */
  private final class Formula {
    final String type, name;
    final boolean uniform;
    final Computed[] cells;
    final Set<String> uses = new TreeSet<>();
    int visit;

    Formula(String type, String name, boolean uniform) {
      this.type = type;
      this.name = name;
      this.uniform = uniform;
      cells = new Computed[type.startsWith("vec") ? type.charAt(3) - '0' : 1];
      for (int i = 0; i < cells.length; i++) cells[i] = new Computed(type);
    }

    boolean vector() {
      return cells.length > 1;
    }
  }

  private final class Computed extends Cell {
    private final String type;
    Step formula;

    Computed(String type) {
      this.type = type;
    }

    @Override
    double work() throws PackException {
      double v = formula.get();
      return switch (type) {
        case "int" -> (int) v;
        case "bool" -> v != 0 ? 1 : 0;
        default -> v;
      };
    }
  }

  /** What the game supplies under a name: a number, or component c of a vector (c is -1 where one number is wanted). */
  private final class Given extends Cell {
    private final String name;
    private final int c;

    Given(String name, int c) {
      this.name = name;
      this.c = c;
    }

    @Override
    double work() throws PackException {
      double[] given = game.value(name);
      if (given != null) {
        if (given.length == 1) return given[0];
        if (c < 0 || c >= given.length) throw new PackException("Vector " + name + " used where one number is needed");
        return given[c];
      }
      // unset, as an unset uniform in OpenGL: zero
      if (TOLD.add(name)) LoggerFactory.getLogger("osxshader").info("The pack's formulas ask for {}, which isn't supplied: zero", name);
      return 0;
    }
  }

  private final Map<String, Formula> formulas = new TreeMap<>();
  private final Map<String, Given> given = new HashMap<>();
  private final Set<String> inputs = new TreeSet<>();
  private final List<Smooth> smooths = new ArrayList<>();
  // this frame's
  private long frame;
  private double seconds;
  private Game game = name -> null;

  private Formulas() {}

  public static Formulas compile(PackProperties properties) throws PackException {
    Formulas all = new Formulas();
    Map<Formula, String> texts = new HashMap<>();
    for (var line : properties.values().entrySet()) {
      String[] key = line.getKey().split("\\.", 3);
      boolean uniform = key[0].equals("uniform");
      if (key.length < 3 || !uniform && !key[0].equals("variable")) continue;
      if (!key[1].matches("float|int|bool|vec[234]")) throw new PackException("Formula " + key[2] + " has the unknown type " + key[1]);
      if (!key[2].matches("[A-Za-z_]\\w*")) throw new PackException("Not a name for a formula: " + key[2]);
      if (all.formulas.size() == MOST || line.getValue().length() > LONGEST) throw new PackException("Too many or too long formulas");
      Formula formula = all.new Formula(key[1], key[2], uniform);
      if (all.formulas.put(key[2], formula) != null) throw new PackException("Two formulas are called " + key[2]);
      texts.put(formula, line.getValue());
    }
    for (Formula f : all.formulas.values())
      for (int i = 0; i < f.cells.length; i++) f.cells[i].formula = all.new Reader(f, texts.get(f), f.vector() ? i : -1).all();
    for (Formula f : all.formulas.values()) all.refuseCircles(f);
    return all;
  }

  private void refuseCircles(Formula f) throws PackException {
    if (f.visit == 2) return;
    if (f.visit == 1) throw new PackException("The formula " + f.name + " needs its own result");
    f.visit = 1;
    for (String name : f.uses) refuseCircles(formulas.get(name));
    f.visit = 2;
  }

  /** The names the formulas need from the game, as written: also {@code eyeBrightness.y}, {@code gbufferProjection.1.1}. */
  public Set<String> requiredInputs() {
    return inputs;
  }

  /** Whether the pack makes a uniform of this name itself. */
  public boolean definesUniform(String name) {
    Formula f = formulas.get(name);
    return f != null && f.uniform;
  }

  /** The next frame begins, so many seconds after the last one. Formulas are worked out when they are asked for. */
  public void next(Game game, double seconds) {
    this.game = game;
    this.seconds = seconds;
    frame++;
  }

  /** How many numbers a uniform of the pack's has. */
  public int size(String uniform) {
    return formulas.get(uniform).cells.length;
  }

  /** A uniform of the pack's in this frame. */
  public void work(String uniform, double[] into) throws PackException {
    Computed[] cells = formulas.get(uniform).cells;
    for (int i = 0; i < cells.length; i++) into[i] = cells[i].get();
  }

  /** For tests, all uniforms of the next frame: single numbers are returned, vectors are put into {@code vectorsOut}. */
  public Map<String, Double> evaluate(
      Map<String, Double> numbers, Map<String, float[]> vectors, double seconds, Map<String, float[]> vectorsOut)
      throws PackException {
    if (!(seconds >= 0 && seconds < Double.POSITIVE_INFINITY)) throw new PackException("A frame can't take " + seconds + " s");
    next(name -> {
      if (numbers.containsKey(name)) return new double[] {numbers.get(name)};
      float[] vector = vectors.get(name);
      return vector == null ? null : IntStream.range(0, vector.length).mapToDouble(i -> vector[i]).toArray();
    }, seconds);
    Map<String, Double> out = new HashMap<>();
    for (Formula f : formulas.values()) {
      if (!f.uniform) continue;
      if (!f.vector()) {
        out.put(f.name, f.cells[0].get());
        continue;
      }
      float[] v = new float[f.cells.length];
      for (int i = 0; i < v.length; i++) v[i] = (float) f.cells[i].get();
      vectorsOut.put(f.name, v);
    }
    return out;
  }

  /** The next frame has nothing to do with the last one (another world): smooth() starts at its target again. */
  public void reset() {
    for (Smooth s : smooths) s.started = false;
  }

  /** smooth(target, up, down): follows the target; up and down are the ticks (of 1/20 s) in which half the way is done. */
  private final class Smooth implements Step {
    private final Step target, up, down;
    private boolean started;
    private double at;

    Smooth(Step target, Step up, Step down) {
      this.target = target;
      this.up = up;
      this.down = down;
      smooths.add(this);
    }

    @Override
    public double get() throws PackException {
      double to = target.get(), rise = up.get(), fall = down.get();
      if (!(Math.abs(to) < Double.POSITIVE_INFINITY && rise >= 0 && fall >= 0 && rise + fall < Double.POSITIVE_INFINITY))
        throw new PackException("smooth() needs numbers, and times that aren't negative");
      if (!started) at = to;
      started = true;
      double half = to > at ? rise : fall;
      at += half == 0 ? to - at : (to - at) * -Math.expm1(-Math.log(2) * seconds * 20 / half);
      return at;
    }
  }

  // ---- functions ----

  private interface Many {
    double of(double[] v);
  }

  private static final Map<String, DoubleUnaryOperator> ONE = new HashMap<>();
  private static final Map<String, DoubleBinaryOperator> TWO = new HashMap<>();
  /** Functions of three numbers, or (min, max, in) of two and more. */
  private static final Map<String, Many> MORE = new HashMap<>();

  static {
    ONE.put("sin", Math::sin);
    ONE.put("cos", Math::cos);
    ONE.put("tan", Math::tan);
    ONE.put("asin", Math::asin);
    ONE.put("acos", Math::acos);
    ONE.put("atan", Math::atan);
    ONE.put("exp", Math::exp);
    ONE.put("exp2", x -> Math.pow(2, x));
    ONE.put("exp10", x -> Math.pow(10, x));
    ONE.put("log", Math::log);
    ONE.put("log2", x -> Math.log(x) / Math.log(2));
    ONE.put("log10", Math::log10);
    ONE.put("sqrt", Math::sqrt);
    ONE.put("abs", Math::abs);
    ONE.put("sign", Math::signum);
    ONE.put("signum", Math::signum);
    ONE.put("floor", Math::floor);
    ONE.put("ceil", Math::ceil);
    ONE.put("round", x -> Math.floor(x + 0.5));
    ONE.put("frac", x -> x - Math.floor(x));
    ONE.put("radians", Math::toRadians);
    ONE.put("torad", Math::toRadians);
    ONE.put("degrees", Math::toDegrees);
    ONE.put("todeg", Math::toDegrees);
    TWO.put("atan", Math::atan2);
    TWO.put("atan2", Math::atan2);
    TWO.put("pow", Math::pow);
    TWO.put("log", (base, x) -> Math.log(x) / Math.log(base));
    TWO.put("fmod", (x, y) -> x - y * Math.floor(x / y));
    TWO.put("edge", (edge, x) -> x < edge ? 0 : 1);
    MORE.put("clamp", v -> Math.max(v[1], Math.min(v[2], v[0])));
    MORE.put("mix", v -> v[0] + (v[1] - v[0]) * v[2]);
    MORE.put("lerp", v -> v[1] + (v[2] - v[1]) * v[0]);
    MORE.put("between", v -> v[0] >= v[1] && v[0] <= v[2] ? 1 : 0);
    MORE.put("equals", v -> Math.abs(v[0] - v[1]) <= v[2] ? 1 : 0);
    MORE.put("min", v -> {
      double least = v[0];
      for (double x : v) least = Math.min(least, x);
      return least;
    });
    MORE.put("max", v -> {
      double most = v[0];
      for (double x : v) most = Math.max(most, x);
      return most;
    });
    MORE.put("in", v -> {
      for (int i = 1; i < v.length; i++) if (v[i] == v[0]) return 1;
      return 0;
    });
  }

  private static final Set<String> TWO_AND_MORE = Set.of("min", "max", "in");

  // ---- reading a formula ----

  /** Signs between two values, the loosest first. */
  private static final String[][] SIGNS = {{"||"}, {"&&"}, {"==", "!="}, {"<=", ">=", "<", ">"}, {"+", "-"}, {"*", "/", "%"}};

  private static Step join(String sign, Step a, Step b) {
    return switch (sign) {
      case "||" -> () -> a.get() != 0 || b.get() != 0 ? 1 : 0;
      case "&&" -> () -> a.get() != 0 && b.get() != 0 ? 1 : 0;
      case "==" -> () -> a.get() == b.get() ? 1 : 0;
      case "!=" -> () -> a.get() != b.get() ? 1 : 0;
      case "<=" -> () -> a.get() <= b.get() ? 1 : 0;
      case ">=" -> () -> a.get() >= b.get() ? 1 : 0;
      case "<" -> () -> a.get() < b.get() ? 1 : 0;
      case ">" -> () -> a.get() > b.get() ? 1 : 0;
      case "+" -> () -> a.get() + b.get();
      case "-" -> () -> a.get() - b.get();
      case "*" -> () -> a.get() * b.get();
      case "/" -> () -> a.get() / b.get();
      default -> () -> a.get() % b.get();
    };
  }

  /** Builds one formula for one component (-1: the formula makes a single number). */
  private final class Reader {
    private final Formula owner;
    private final String text;
    private final int component;
    private int at, depth;

    Reader(Formula owner, String text, int component) {
      this.owner = owner;
      this.text = text;
      this.component = component;
    }

    Step all() throws PackException {
      Step whole = value(0);
      if (peek() != 0) throw wrong("nothing more was expected");
      return whole;
    }

    /** A value whose signs bind at least as tightly as SIGNS[level]. */
    private Step value(int level) throws PackException {
      if (level == SIGNS.length) return single();
      Step left = value(level + 1);
      for (String sign; (sign = sign(level)) != null; ) {
        at += sign.length();
        left = join(sign, left, value(level + 1));
      }
      return left;
    }

    private String sign(int level) {
      peek();
      for (String s : SIGNS[level]) if (text.startsWith(s, at)) return s;
      return null;
    }

    private Step single() throws PackException {
      if (++depth > DEEPEST) throw wrong("too deeply nested");
      char c = peek();
      Step step;
      if (c == '-' || c == '!') {
        at++;
        Step x = single();
        step = c == '-' ? () -> -x.get() : () -> x.get() == 0 ? 1 : 0;
      } else if (c == '+') {
        at++;
        step = single();
      } else if (c == '(') {
        at++;
        step = value(0);
        expect(')');
      } else if (c == '.' || c >= '0' && c <= '9') step = number();
      else if (c == '_' || Character.isLetter(c)) {
        int from = at;
        while (at < text.length() && (Character.isLetterOrDigit(text.charAt(at)) || "_.".indexOf(text.charAt(at)) >= 0)) at++;
        String name = text.substring(from, at);
        step = peek() == '(' ? function(name, arguments()) : named(name);
      } else throw wrong("a value was expected");
      depth--;
      return step;
    }

    private Step number() throws PackException {
      int from = at;
      digits();
      if (at < text.length() && text.charAt(at) == '.') {
        at++;
        digits();
      }
      if (at - from == 1 && text.charAt(from) == '.') throw wrong("a number was expected");
      int mantissa = at;
      if (at < text.length() && (text.charAt(at) | 32) == 'e') {
        at++;
        if (at < text.length() && "+-".indexOf(text.charAt(at)) >= 0) at++;
        int exponent = at;
        digits();
        if (at == exponent) at = mantissa;
      }
      double v = Double.parseDouble(text.substring(from, at));
      if (at < text.length() && (text.charAt(at) | 32) == 'f') at++;
      return () -> v;
    }

    private void digits() {
      while (at < text.length() && text.charAt(at) >= '0' && text.charAt(at) <= '9') at++;
    }

    private Step named(String name) {
      switch (name) {
        case "pi": return () -> Math.PI;
        case "true": return () -> 1;
        case "false": return () -> 0;
        default:
      }
      Formula own = formulas.get(name);
      if (own != null) return cell(own, component);
      int dot = name.indexOf('.');
      int part = dot > 0 && name.length() == dot + 2 ? "xyzwrgba".indexOf(name.charAt(dot + 1)) % 4 : -1;
      if (dot > 0 && (own = formulas.get(name.substring(0, dot))) != null) return cell(own, part);
      inputs.add(name);
      Step whole = given(name, component);
      if (part < 0) return whole;
      Step ofVector = given(name.substring(0, dot), part);
      return () -> game.value(name) != null ? whole.get() : ofVector.get();
    }

    private Step given(String name, int c) {
      return given.computeIfAbsent(name + "#" + c, k -> new Given(name, c));
    }

    private Step cell(Formula own, int c) {
      owner.uses.add(own.name);
      if (!own.vector()) return own.cells[0];
      if (c >= 0 && c < own.cells.length) return own.cells[c];
      return () -> {
        throw new PackException("The vector " + own.name + " used where one number is needed, in " + owner.name);
      };
    }

    private List<Step> arguments() throws PackException {
      List<Step> list = new ArrayList<>();
      expect('(');
      if (peek() != ')') {
        list.add(value(0));
        while (peek() == ',') {
          at++;
          list.add(value(0));
        }
      }
      expect(')');
      return list;
    }

    private Step function(String name, List<Step> a) throws PackException {
      int n = a.size();
      switch (name) {
        case "if", "ifb":
          if (n < 3 || n % 2 == 0) break;
          Step[] parts = a.toArray(Step[]::new);
          return () -> {
            int i = 0;
            while (i < parts.length - 1 && parts[i].get() == 0) i += 2;
            return parts[Math.min(i + 1, parts.length - 1)].get();
          };
        case "vec2", "vec3", "vec4":
          if (n != 1 && n != name.charAt(3) - '0') break;
          if (component >= 0 && (n == 1 || component < n)) return a.get(n == 1 ? 0 : component);
          return () -> {
            throw new PackException(name + "() used where one number is needed, in " + owner.name);
          };
        case "smooth":
          if (n < 1 || n > 4) break;
          if (n == 4) a.removeFirst();  // (an id from OptiFine's days; every smooth() here has its own state)
          Step up = a.size() > 1 ? a.get(1) : () -> 1;
          return new Smooth(a.getFirst(), up, a.size() > 2 ? a.get(2) : up);
        case "random":
          if (n == 0) return () -> ThreadLocalRandom.current().nextDouble();
          if (n != 2) break;
          return () -> {
            double from = a.get(0).get();
            return from + (a.get(1).get() - from) * ThreadLocalRandom.current().nextDouble();
          };
        default:
          if (n == 1 && ONE.containsKey(name)) {
            DoubleUnaryOperator f = ONE.get(name);
            Step x = a.getFirst();
            return () -> f.applyAsDouble(x.get());
          }
          if (n == 2 && TWO.containsKey(name)) {
            DoubleBinaryOperator f = TWO.get(name);
            Step x = a.get(0), y = a.get(1);
            return () -> f.applyAsDouble(x.get(), y.get());
          }
          if (MORE.containsKey(name) && (n == 3 || n >= 2 && TWO_AND_MORE.contains(name))) {
            Many f = MORE.get(name);
            Step[] steps = a.toArray(Step[]::new);
            return () -> {
              double[] v = new double[steps.length];
              for (int i = 0; i < v.length; i++) v[i] = steps[i].get();
              return f.of(v);
            };
          }
      }
      throw wrong("there is no " + name + "() with " + n + " values");
    }

    /** The next character that isn't a space; 0 at the end. */
    private char peek() {
      while (at < text.length() && Character.isWhitespace(text.charAt(at))) at++;
      return at < text.length() ? text.charAt(at) : 0;
    }

    private void expect(char c) throws PackException {
      if (peek() != c) throw wrong("'" + c + "' was expected");
      at++;
    }

    private PackException wrong(String what) {
      return new PackException("Formula " + owner.name + ", character " + (at + 1) + ": " + what);
    }
  }
}
