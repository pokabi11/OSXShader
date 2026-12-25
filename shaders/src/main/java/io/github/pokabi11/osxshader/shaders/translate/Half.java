// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import io.github.pokabi11.osxshader.shaders.translate.Item.Kind;
import io.github.pokabi11.osxshader.shaders.translate.Item.Variable;
import io.github.pokabi11.osxshader.shaders.library.pack.PackException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * One of the two texts of a program, for its corners or for its pixels, or the only one of a compute program: read, and without
 * what it never gets to. Packs put whole libraries into each program and use a few functions of them.
 *
 * @param items in the order they are written
 * @param used every name that is mentioned in what is left
 * @param colours the numbers of the colours it says it draws into, -1 for none; null if it doesn't say
 * @param constants all lines like "const int shadowMapResolution = 2048;", those in comments too
 */
record Half(List<Item> items, Set<String> used, @Nullable List<Integer> colours, String constants) {
	private static final Set<String> BEFORE_TYPES = Set.of("in", "out", "inout", "uniform", "varying", "attribute", "buffer", "shared", "const", "flat", "smooth", "noperspective", "centroid",
		"sample", "patch", "lowp", "mediump", "highp", "invariant", "precise", "readonly", "writeonly", "coherent", "volatile", "restrict");
	private static final Pattern COLOURS = Pattern.compile("/\\*\\s*(DRAWBUFFERS|RENDERTARGETS)\\s*:\\s*([0-9,Nn\\s]+)\\*/"), TOLD = Pattern.compile("(?m)^[ \\t]*const\\s");
	private static final String MAIN = "main";

	static Half read(String code, boolean corners) throws PackException {
		List<Part> parts = new ArrayList<>();
		StringBuilder constants = new StringBuilder();
		List<Integer> colours = null;
		List<Part> all = Preprocessor.run(code);
		for (int i = 0; i < all.size(); i++) {
			Part part = all.get(i);
			if (part.kind() != Part.Kind.NOTE) {
				parts.add(part);
				if (part.first() && part.is("const")) constants.append(line(all, i)).append('\n');
				continue;
			}
			Matcher said = COLOURS.matcher(part.text());
			if (said.matches()) colours = numbers(said.group(1).equals("DRAWBUFFERS"), said.group(2));
			else if (TOLD.matcher(part.text()).find()) constants.append(part.text()).append('\n');
		}
		List<Item> items = new Reader(parts, corners).items();
		Set<String> used = new HashSet<>();
		return new Half(reached(items, corners, used), used, colours, constants.toString());
	}

	/** Up to the next semicolon, without breaks. */
	private static String line(List<Part> all, int from) {
		StringBuilder line = new StringBuilder();
		for (int i = from; i < all.size() && !all.get(i).is(";"); i++) {
			Part part = all.get(i);
			if (part.kind() != Part.Kind.NOTE) new Part(part.kind(), part.text(), part.gap(), false).write(line, part.text());
		}
		return line.append(';').toString();
	}

	/** DRAWBUFFERS has a digit for each colour, RENDERTARGETS has commas; N is none. */
	private static List<Integer> numbers(boolean digits, String text) {
		List<Integer> numbers = new ArrayList<>();
		for (String one : text.replaceAll("\\s", "").split(digits ? "" : ",")) if (!one.isEmpty()) numbers.add(one.equalsIgnoreCase("N") ? -1 : Integer.parseInt(one));
		return List.copyOf(numbers);
	}

	/** What main needs, what that needs, and so on. */
	private static List<Item> reached(List<Item> items, boolean corners, Set<String> used) {
		Map<String, List<Item>> known = new HashMap<>();
		for (Item item : items) for (String name : item.names()) known.computeIfAbsent(name, n -> new ArrayList<>()).add(item);
		Set<Item> kept = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		Deque<Item> next = new ArrayDeque<>(known.getOrDefault(MAIN, List.of()));
		// (a picture that is said to be drawn is one, even if nothing is written to it)
		for (Item item : items) if (item.kind() == Kind.SETTING || item.kind() == Kind.OUT && !corners) next.add(item);
		while (!next.isEmpty()) {
			Item item = next.poll();
			if (!kept.add(item)) continue;
			for (String name : item.mentions()) if (used.add(name)) next.addAll(known.getOrDefault(name, List.of()));
		}
		return items.stream().filter(kept::contains).toList();
	}

	/** Whether it has a variable of its own by that name somewhere. */
	boolean makes(String name) {
		for (Item item : this.items) {
			if (item.kind() != Kind.FUNCTION && item.kind() != Kind.OWN) continue;
			for (int i = 1; i < item.code().size(); i++) if (item.code().get(i).is(name) && item.code().get(i - 1).name() && ValueList.knows(item.code().get(i - 1).text())) return true;
		}
		return false;
	}

	List<Item> all(Kind kind) {
		return this.items.stream().filter(item -> item.kind() == kind).toList();
	}

	@Nullable Item struct(String name) {
		return this.all(Kind.STRUCT).stream().filter(item -> item.names().contains(name)).findFirst().orElse(null);
	}

	/** Reads the statements one after another. */
	private static final class Reader {
		private final List<Part> code;
		private final boolean corners;
		private final Map<String, Integer> numbers = new HashMap<>();
		private int at;

		Reader(List<Part> code, boolean corners) {
			this.code = code;
			this.corners = corners;
		}

		List<Item> items() throws PackException {
			List<Item> items = new ArrayList<>();
			while (this.at < this.code.size()) {
				if (this.code.get(this.at).is(";")) {
					this.at++;
					continue;
				}
				Item item = this.item();
				if (item != null) items.add(item);
			}
			return items;
		}

		private Part part(int i) throws PackException {
			if (i >= this.code.size()) throw new PackException("the code stops in the middle");
			return this.code.get(i);
		}

		/** The place of the bracket that closes the one at this place. */
		private int close(int open) throws PackException {
			int depth = 0;
			for (int i = open;; i++) {
				String text = this.part(i).text();
				if (text.equals("(") || text.equals("{") || text.equals("[")) depth++;
				else if ((text.equals(")") || text.equals("}") || text.equals("]")) && --depth == 0) return i;
			}
		}

		private @Nullable Item item() throws PackException {
			int start = this.at;
			Map<String, String> layout = new LinkedHashMap<>();
			Set<String> words = new LinkedHashSet<>();
			while (true) {
				Part part = this.part(this.at);
				if (part.is("layout")) {
					int close = this.close(this.at + 1);
					layout(this.code.subList(this.at + 2, close), layout);
					this.at = close + 1;
				} else if (part.name() && BEFORE_TYPES.contains(part.text())) {
					words.add(part.text());
					this.at++;
				} else break;
			}
			int head = this.at - start;
			if (this.part(this.at).is(";")) return new Item(Kind.SETTING, Set.of(), this.upTo(start, ++this.at), head, layout, words, List.of(), List.of());
			if (this.part(this.at).is("precision")) {
				while (!this.part(this.at++).is(";"));
				return null;
			}
			if (this.part(this.at).is("struct")) return this.struct(start, head);
			if (this.part(this.at + 1).is("{")) return this.block(start, head, layout, words);
			Part type = this.part(this.at);
			int name = this.at + 1;
			List<Part> length = null;
			if (this.part(name).is("[")) {
				int close = this.close(name);
				length = this.code.subList(name + 1, close);
				name = close + 1;
			}
			// (only a function has a bracket right behind its name)
			if (this.part(name).name() && this.part(name + 1).is("(")) {
				int end = this.close(name + 1) + 1;
				if (this.part(end).is("{")) end = this.close(end);
				this.at = end + 1;
				return new Item(Kind.FUNCTION, Set.of(this.part(name).text()), this.upTo(start, end + 1), head, layout, words, List.of(), List.of());
			}
			int end = name;
			while (!this.part(end).is(";")) end = this.part(end).is("(") || this.part(end).is("{") || this.part(end).is("[") ? this.close(end) + 1 : end + 1;
			this.at = end + 1;
			Kind kind = this.kind(words, type.text());
			List<Variable> variables = this.variables(type.text(), length, name, end, kind != Kind.OWN);
			Set<String> names = new HashSet<>();
			for (Variable variable : variables) names.add(variable.name());
			if (kind == Kind.OWN && words.contains("const") && variables.size() == 1) this.remember(name, end);
			return new Item(kind, names, this.upTo(start, end + 1), head, layout, words, kind == Kind.OWN ? List.of() : variables, List.of());
		}

		private List<Part> upTo(int from, int end) {
			return List.copyOf(this.code.subList(from, end));
		}

		private Kind kind(Set<String> words, String type) {
			if (words.contains("uniform")) return type.contains("sampler") ? Kind.SAMPLER : type.contains("image") ? Kind.IMAGE : Kind.VALUE;
			if (words.contains("attribute") || words.contains("in")) return Kind.IN;
			if (words.contains("varying")) return this.corners ? Kind.OUT : Kind.IN;
			return words.contains("out") ? Kind.OUT : Kind.OWN;
		}

		private static void layout(List<Part> inside, Map<String, String> into) {
			for (int i = 0; i < inside.size(); i++) {
				if (!inside.get(i).name()) continue;
				boolean value = i + 2 < inside.size() && inside.get(i + 1).is("=");
				into.put(inside.get(i).text(), value ? inside.get(i + 2).text() : "");
				if (value) i += 2;
			}
		}

		/** names from, the semicolon at end. exact: how long lists are has to be known. */
		private List<Variable> variables(String type, @Nullable List<Part> length, int from, int end, boolean exact) throws PackException {
			List<Variable> variables = new ArrayList<>();
			for (int i = from; i < end; i++) {
				String name = this.part(i).text();
				List<Part> own = length, start = null;
				if (this.part(i + 1).is("[")) {
					int close = this.close(i + 1);
					own = this.code.subList(i + 2, close);
					i = close;
				}
				if (this.part(i + 1).is("[") && exact) throw new PackException(name + " is a list of lists");
				int comma = i + 1;
				while (comma < end && !this.part(comma).is(",")) comma = this.part(comma).is("(") || this.part(comma).is("{") || this.part(comma).is("[") ? this.close(comma) + 1 : comma + 1;
				if (this.part(i + 1).is("=")) start = this.upTo(i + 2, comma);
				variables.add(new Variable(name, type, own == null ? 0 : this.number(name, own, exact), start));
				i = comma;
			}
			return variables;
		}

		/** exact: it has to be readable; otherwise -1 if it isn't. */
		private int number(String name, List<Part> written, boolean exact) throws PackException {
			Integer number = new Sum(written).all();
			if (number != null && number > 0) return number;
			if (!exact) return -1;
			throw new PackException("the length of " + name + " can't be read: " + Part.write(written));
		}

		/** const int COUNT = 4; may be how long something is. */
		private void remember(int name, int end) throws PackException {
			if (!this.part(name + 1).is("=")) return;
			Integer number = new Sum(this.code.subList(name + 2, end)).all();
			if (number != null) this.numbers.put(this.part(name).text(), number);
		}

		/** "BINS / 4 + 1" with whole numbers; null wherever something else comes. */
		private final class Sum {
			private final List<Part> parts;
			private int next;

			Sum(List<Part> parts) {
				this.parts = parts;
			}

			@Nullable Integer all() {
				Integer all = this.sum();
				return this.next == this.parts.size() ? all : null;
			}

			private boolean sign(String sign) {
				if (this.next >= this.parts.size() || !this.parts.get(this.next).is(sign)) return false;
				this.next++;
				return true;
			}

			private @Nullable Integer sum() {
				Integer all = this.product();
				while (all != null) {
					boolean plus = this.sign("+");
					if (!plus && !this.sign("-")) break;
					Integer more = this.product();
					all = more == null ? null : plus ? all + more : all - more;
				}
				return all;
			}

			private @Nullable Integer product() {
				Integer all = this.one();
				while (all != null) {
					String sign = this.sign("*") ? "*" : this.sign("/") ? "/" : this.sign("%") ? "%" : "";
					if (sign.isEmpty()) break;
					Integer by = this.one();
					all = by == null || by == 0 && !sign.equals("*") ? null : sign.equals("*") ? (Integer) (all * by) : sign.equals("/") ? (Integer) (all / by) : (Integer) (all % by);
				}
				return all;
			}

			private @Nullable Integer one() {
				if (this.sign("(")) {
					Integer inside = this.sum();
					return this.sign(")") ? inside : null;
				}
				if (this.next >= this.parts.size()) return null;
				String text = this.parts.get(this.next++).text();
				return text.matches("\\d{1,9}[uU]?") ? (Integer) Integer.parseInt(text.replaceAll("[uU]", "")) : Reader.this.numbers.get(text);
			}
		}

		private Item struct(int start, int head) throws PackException {
			Set<String> names = new HashSet<>();
			int open = this.at + 1;
			if (this.part(open).name()) names.add(this.part(open++).text());
			int close = this.close(open), end = close + 1;
			for (; !this.part(end).is(";"); end++) if (this.part(end).name()) names.add(this.part(end).text());
			List<Variable> members = this.members(open + 1, close);
			this.at = end + 1;
			return new Item(Kind.STRUCT, names, this.upTo(start, end + 1), head, Map.of(), Set.of(), List.of(), members);
		}

		private List<Variable> members(int from, int close) throws PackException {
			List<Variable> members = new ArrayList<>();
			for (int i = from; i < close;) {
				while (BEFORE_TYPES.contains(this.part(i).text())) i++;
				int name = i + 1, end = i;
				List<Part> length = null;
				if (this.part(name).is("[")) {
					int bracket = this.close(name);
					length = this.code.subList(name + 1, bracket);
					name = bracket + 1;
				}
				while (!this.part(end).is(";")) end++;
				members.addAll(this.variables(this.part(i).text(), length, name, end, false));
				i = end + 1;
			}
			return members;
		}

		/** uniform NAME { ... } or buffer NAME { ... } name; */
		private Item block(int start, int head, Map<String, String> layout, Set<String> words) throws PackException {
			String name = this.part(this.at).text();
			if (!words.contains("buffer")) throw new PackException("it has a block (" + name + ") that OptiFine and Iris don't know");
			int close = this.close(this.at + 1), end = close + 1;
			Set<String> names = new HashSet<>(Set.of(name));
			if (this.part(end).name()) names.add(this.part(end).text());
			else for (Variable member : this.members(this.at + 2, close)) names.add(member.name());
			while (!this.part(end).is(";")) end++;
			this.at = end + 1;
			return new Item(Kind.BUFFER, names, this.upTo(start, end + 1), head, layout, words, List.of(), List.of());
		}
	}
}
