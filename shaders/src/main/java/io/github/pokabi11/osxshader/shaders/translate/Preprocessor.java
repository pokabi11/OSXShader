// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import io.github.pokabi11.osxshader.shaders.translate.Part.Kind;
import io.github.pokabi11.osxshader.shaders.library.pack.Condition;
import io.github.pokabi11.osxshader.shaders.library.pack.PackException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Does what the lines with # say and puts in what macros stand for. The game's shader compiler can do it too, but it is stricter
 * than OpenGL's and Iris's are: it takes no {@code #if X == 1.0}, no macro defined twice, no #if without its end.
 */
final class Preprocessor {
	/** parameters: null for a macro without brackets. */
	private record Macro(@Nullable List<String> parameters, List<Part> body) {
	}

	/** An #if that hasn't ended. */
	private static final class Choice {
		/** What is around it counts; this part of it does; one of its parts did. */
		final boolean around;
		boolean live, done;

		Choice(boolean around, boolean live) {
			this.around = around;
			this.live = this.done = live;
		}
	}

	/** In a condition it stands for a macro with parameters: nothing that could be read by mistake. */
	private static final String NOT_A_VALUE = "(";

	private final String code;
	private final Map<String, Macro> macros = new HashMap<>();
	/** The same as text, for conditions. */
	private final Map<String, String> meanings = new HashMap<>();
	private final Deque<Choice> choices = new ArrayDeque<>();
	private final List<Part> out = new ArrayList<>();
	/** Read, but macros aren't put in yet: one with brackets can go on in the next line. */
	private final List<Part> waiting = new ArrayList<>();
	private int at;

	private Preprocessor(String code) {
		this.code = code.replace("\\\n", "");
	}

	/** The parts that count, comments among them as notes. */
	static List<Part> run(String code) throws PackException {
		var run = new Preprocessor(code);
		run.read();
		run.settle();
		return run.out;
	}

	private boolean live() {
		return this.choices.isEmpty() || this.choices.peek().live;
	}

	private void read() throws PackException {
		boolean gap = false, first = true;
		int length = this.code.length();
		while (this.at < length) {
			char c = this.code.charAt(this.at);
			if (c == '\n' || c <= ' ') {
				gap = true;
				first |= c == '\n';
				this.at++;
			} else if (this.code.startsWith("//", this.at)) {
				this.at = this.end("\n", 0);
			} else if (this.code.startsWith("/*", this.at)) {
				int start = this.at;
				this.at = this.end("*/", 2);
				if (this.live()) this.waiting.add(new Part(Kind.NOTE, this.code.substring(start, this.at), true, true));
				gap = true;
			} else if (c == '#' && first) {
				this.at++;
				this.line(this.restOfLine());
			} else if (!this.live()) {
				// (only comments and lines with # matter here)
				this.at++;
				first = false;
			} else {
				Part part = Part.at(this.code, this.at, gap, first);
				this.waiting.add(part);
				this.at += part.text().length();
				gap = first = false;
			}
		}
	}

	/** Behind the next one of these, or at the end. */
	private int end(String mark, int skip) {
		int found = this.code.indexOf(mark, this.at + skip);
		return found < 0 ? this.code.length() : found + skip;
	}

	/** Without comments. */
	private String restOfLine() {
		StringBuilder line = new StringBuilder();
		while (this.at < this.code.length() && this.code.charAt(this.at) != '\n') {
			if (this.code.startsWith("//", this.at)) this.at = this.end("\n", 0);
			else if (this.code.startsWith("/*", this.at)) {
				this.at = this.end("*/", 2);
				line.append(' ');
			} else line.append(this.code.charAt(this.at++));
		}
		return line.toString();
	}

	private void line(String line) throws PackException {
		List<Part> parts = Part.all(line);
		if (parts.isEmpty()) return;
		String what = parts.getFirst().text(), name = parts.size() > 1 ? parts.get(1).text() : "";
		List<Part> rest = parts.subList(1, parts.size());
		switch (what) {
			case "if" -> this.choices.push(new Choice(this.live(), this.live() && this.holds(rest)));
			case "ifdef" -> this.choices.push(new Choice(this.live(), this.live() && this.macros.containsKey(name)));
			case "ifndef" -> this.choices.push(new Choice(this.live(), this.live() && !this.macros.containsKey(name)));
			case "elif", "else" -> {
				Choice choice = this.choices.peek();
				if (choice == null) throw new PackException("an #" + what + " has no #if");
				choice.live = choice.around && !choice.done && (what.equals("else") || this.holds(rest));
				choice.done |= choice.live;
			}
			// (one too many does no harm, and packs have that)
			case "endif" -> this.choices.poll();
			case "define" -> {
				if (this.live()) this.define(rest);
			}
			case "undef" -> {
				if (!this.live()) return;
				this.settle();
				this.macros.remove(name);
				this.meanings.remove(name);
			}
			case "version" -> {
				// (what a pack compares with this is the language it is written in, not ours)
				if (this.live() && !name.isEmpty()) this.define(List.of(new Part(Kind.NAME, "__VERSION__", false, false), new Part(Kind.NUMBER, name, true, false)));
			}
			case "error" -> {
				if (this.live()) throw new NotMeant("it says: " + Part.write(rest));
			}
			default -> {
				// (#extension, #pragma, #line: nothing we'd need)
			}
		}
	}

	private void define(List<Part> parts) throws PackException {
		if (parts.isEmpty() || !parts.getFirst().name()) throw new PackException("a #define has no name");
		this.settle();
		String name = parts.getFirst().text();
		int body = 1;
		List<String> parameters = null;
		if (parts.size() > 1 && parts.get(1).is("(") && !parts.get(1).gap()) {
			parameters = new ArrayList<>();
			for (body = 2; body < parts.size() && !parts.get(body).is(")"); body++) if (parts.get(body).name()) parameters.add(parts.get(body).text());
			body++;
		}
		List<Part> means = List.copyOf(parts.subList(Math.min(body, parts.size()), parts.size()));
		this.macros.put(name, new Macro(parameters, means));
		this.meanings.put(name, parameters != null ? NOT_A_VALUE : Part.write(means));
	}

	private boolean holds(List<Part> condition) throws PackException {
		boolean brackets = false;
		for (Part part : condition) brackets |= NOT_A_VALUE.equals(this.meanings.get(part.text()));
		if (!brackets) return Condition.testCode(Part.write(condition), this.meanings);
		// A macro with parameters: all of them are put in first. "defined" asks about the name itself.
		List<Part> plain = new ArrayList<>();
		for (int i = 0; i < condition.size(); i++) {
			Part part = condition.get(i);
			if (part.is("defined") && i + 1 < condition.size()) {
				boolean bracket = condition.get(i + 1).is("(");
				i += bracket ? 2 : 1;
				boolean known = i < condition.size() && this.macros.containsKey(condition.get(i).text());
				if (bracket) i++;
				plain.add(new Part(Kind.NUMBER, known ? "1" : "0", true, false));
			} else plain.add(part);
		}
		return Condition.testCode(Part.write(this.putIn(plain)), Map.of());
	}

	/** Puts macros into what was read so far, as they are now. */
	private void settle() throws PackException {
		if (this.waiting.isEmpty()) return;
		this.out.addAll(this.macros.isEmpty() ? this.waiting : this.putIn(this.waiting));
		this.waiting.clear();
	}

	private List<Part> putIn(List<Part> code) throws PackException {
		Deque<Part> next = new ArrayDeque<>(code);
		List<Part> done = new ArrayList<>(code.size());
		while (!next.isEmpty()) {
			Part part = next.poll();
			Macro macro = part.name() && !part.from().contains(part.text()) ? this.macros.get(part.text()) : null;
			if (macro == null || macro.parameters != null && (next.isEmpty() || !next.peek().is("("))) {
				done.add(part);
				continue;
			}
			Set<String> from = new HashSet<>(part.from());
			from.add(part.text());
			List<Part> means = macro.parameters == null ? macro.body : this.filled(macro, part.text(), arguments(next, part.text()));
			means = joined(means);
			for (int i = means.size() - 1; i >= 0; i--) {
				Part one = means.get(i);
				Set<String> all = from;
				if (!one.from().isEmpty()) (all = new HashSet<>(from)).addAll(one.from());
				next.push(i == 0 ? one.inPlaceOf(part, all) : new Part(one.kind(), one.text(), one.gap(), false, all));
			}
		}
		return done;
	}

	/** What stands between the brackets, by commas; takes it away. */
	private static List<List<Part>> arguments(Deque<Part> next, String name) throws PackException {
		List<List<Part>> all = new ArrayList<>();
		List<Part> one = new ArrayList<>();
		next.poll();
		for (int depth = 1;;) {
			Part part = next.poll();
			if (part == null) throw new PackException(name + "( has no end");
			if (part.is("(") || part.is("[")) depth++;
			else if ((part.is(")") || part.is("]")) && --depth == 0) break;
			if (part.is(",") && depth == 1) {
				all.add(one);
				one = new ArrayList<>();
			} else if (part.kind() != Kind.NOTE) one.add(part);
		}
		all.add(one);
		return all;
	}

	private List<Part> filled(Macro macro, String name, List<List<Part>> arguments) throws PackException {
		List<String> parameters = macro.parameters;
		if (arguments.size() != parameters.size() && !(parameters.isEmpty() && arguments.size() == 1 && arguments.getFirst().isEmpty()))
			throw new PackException(name + " is used with " + arguments.size() + " parameters instead of " + parameters.size());
		List<Part> filled = new ArrayList<>();
		List<Part> body = macro.body;
		for (int i = 0; i < body.size(); i++) {
			Part part = body.get(i);
			int which = part.name() ? parameters.indexOf(part.text()) : -1;
			if (which < 0) {
				filled.add(part);
				continue;
			}
			boolean joins = i > 0 && body.get(i - 1).is("##") || i + 1 < body.size() && body.get(i + 1).is("##");
			List<Part> given = joins ? arguments.get(which) : this.putIn(arguments.get(which));
			for (int j = 0; j < given.size(); j++) filled.add(j == 0 ? given.get(j).inPlaceOf(part, given.get(j).from()) : given.get(j));
		}
		return filled;
	}

	/** a ## b is one name. */
	private static List<Part> joined(List<Part> parts) {
		if (parts.stream().noneMatch(part -> part.is("##"))) return parts;
		List<Part> joined = new ArrayList<>();
		for (int i = 0; i < parts.size(); i++) {
			if (parts.get(i).is("##") && !joined.isEmpty() && i + 1 < parts.size()) {
				Part before = joined.removeLast();
				joined.add(Part.at(before.text() + parts.get(++i).text(), 0, before.gap(), false));
			} else joined.add(parts.get(i));
		}
		return joined;
	}
}
