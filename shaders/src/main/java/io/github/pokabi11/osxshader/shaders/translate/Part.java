// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * One of the smallest parts of shader code: a name, a number or a sign.
 *
 * @param gap there is white space before it
 * @param first it begins a line
 * @param from the macros it came out of, which it can't be again
 */
record Part(Kind kind, String text, boolean gap, boolean first, Set<String> from) {
	enum Kind {
		NAME, NUMBER, SIGN,
		/** A comment in which a pack may tell us something. */
		NOTE
	}

	/** Those of more than one character; longer ones first. */
	private static final String[] SIGNS = {"<<=", ">>=", "<<", ">>", "<=", ">=", "==", "!=", "&&", "||", "^^", "++", "--", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "##"};
	/** Two signs that would be another one without a space between them begin and end like this. */
	private static final String JOINING = "<>=!&|^+-*/%#";

	Part(Kind kind, String text, boolean gap, boolean first) {
		this(kind, text, gap, first, Set.of());
	}

	boolean is(String text) {
		return this.text.equals(text) && this.kind != Kind.NOTE;
	}

	boolean name() {
		return this.kind == Kind.NAME;
	}

	/** The same, standing where another stood. */
	Part inPlaceOf(Part other, Set<String> from) {
		return new Part(this.kind, this.text, other.gap, other.first, from);
	}

	static boolean startsName(char c) {
		return c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_';
	}

	private static boolean digit(char c) {
		return c >= '0' && c <= '9';
	}

	/** The name, number or sign that begins at this place. */
	static Part at(String code, int start, boolean gap, boolean first) {
		char c = code.charAt(start);
		int end = start + 1, length = code.length();
		if (startsName(c)) {
			while (end < length && (startsName(code.charAt(end)) || digit(code.charAt(end)))) end++;
			return new Part(Kind.NAME, code.substring(start, end).intern(), gap, first);
		}
		if (digit(c) || c == '.' && end < length && digit(code.charAt(end))) {
			boolean hex = c == '0' && end < length && (code.charAt(end) == 'x' || code.charAt(end) == 'X');
			for (; end < length; end++) {
				char next = code.charAt(end), before = code.charAt(end - 1);
				if (!digit(next) && !startsName(next) && next != '.' && !((next == '+' || next == '-') && !hex && (before == 'e' || before == 'E'))) break;
			}
			return new Part(Kind.NUMBER, code.substring(start, end), gap, first);
		}
		for (String sign : SIGNS) if (code.startsWith(sign, start)) return new Part(Kind.SIGN, sign, gap, first);
		return new Part(Kind.SIGN, String.valueOf(c).intern(), gap, first);
	}

	/** Of code without comments and lines for the preprocessor. */
	static List<Part> all(String code) {
		List<Part> parts = new ArrayList<>();
		boolean gap = false, first = true;
		for (int at = 0; at < code.length();) {
			char c = code.charAt(at);
			if (Character.isWhitespace(c)) {
				gap = true;
				first |= c == '\n';
				at++;
				continue;
			}
			Part part = at(code, at, gap, first);
			parts.add(part);
			at += part.text.length();
			gap = first = false;
		}
		return parts;
	}

	/** Writes it behind what is there. */
	void write(StringBuilder out, String as) {
		if (!out.isEmpty()) {
			char before = out.charAt(out.length() - 1), now = as.charAt(0);
			if (this.first) out.append('\n');
			else if (this.gap || (startsName(before) || digit(before)) && (startsName(now) || digit(now)) || JOINING.indexOf(before) >= 0 && JOINING.indexOf(now) >= 0) out.append(' ');
		}
		out.append(as);
	}

	static String write(Iterable<Part> parts) {
		StringBuilder out = new StringBuilder();
		for (Part part : parts) part.write(out, part.text);
		return out.toString();
	}
}
