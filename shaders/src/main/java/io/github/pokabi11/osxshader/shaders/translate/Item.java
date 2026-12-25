// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * One statement outside of functions, or a function.
 *
 * @param names what it makes known
 * @param head how many of its parts come before the type: words such as const and layout(...)
 * @param layout what is in the brackets of layout(...); without a value: ""
 * @param words const, uniform, flat, readonly...
 * @param variables of an interface: one for each name
 * @param members of a struct, or of a buffer's block
 */
record Item(Kind kind, Set<String> names, List<Part> code, int head, Map<String, String> layout, Set<String> words, List<Variable> variables, List<Variable> members) {
	enum Kind {
		FUNCTION, STRUCT,
		/** Comes from the game: a number, or many. */
		VALUE,
		SAMPLER, IMAGE, BUFFER,
		/** From the game's corners or the program before; to the next program or a picture. */
		IN, OUT,
		/** A variable or constant of the program's own. */
		OWN,
		/** Has no name, and counts for the whole program. */
		SETTING
	}

	/** length: 0 if it isn't a list; start: null if none is given. */
	record Variable(String name, String type, int length, @Nullable List<Part> start) {
		boolean list() {
			return this.length > 0;
		}

		/** "vec3 sky[4]", with another name. */
		String as(String name) {
			return this.type + " " + name + (this.list() ? "[" + this.length + "]" : "");
		}
	}

	/** The names in its code. What follows a point belongs to something else. */
	Set<String> mentions() {
		Set<String> mentioned = new HashSet<>();
		for (int i = this.head; i < this.code.size(); i++) if (this.code.get(i).name() && (i == 0 || !this.code.get(i - 1).is("."))) mentioned.add(this.code.get(i).text());
		return mentioned;
	}

	/** flat, centroid...: how a value gets from the corners to the pixels between them. */
	String between() {
		StringBuilder all = new StringBuilder();
		for (String word : new String[] {"flat", "smooth", "noperspective", "centroid", "sample"}) if (this.words.contains(word)) all.append(word).append(' ');
		return all.toString();
	}
}
