// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * The game's values that a program reads, and where each lies in the memory it gets them in: by the rules that GLSL calls std140.
 * Both halves of a program share it.
 */
public record ValueList(List<Field> fields, int size) {
	/** The name of the block in the program. */
	public static final String BLOCK = "OsxValues";
	private static final int NUMBER = 4, FOUR = 16;
	/** From one column of a matrix to the next, in bytes. */
	public static final int COLUMN = FOUR;

	/**
	 * @param length how many, if it is a list; otherwise 0
	 * @param at where it begins, in bytes
	 * @param step from one of the list to the next, or 0
	 * @param start what it is if the game doesn't know it; null: zero
	 */
	public record Field(String name, String type, int length, int at, int step, float @Nullable [] start) {
		/** Of a matrix; 1 for everything else. */
		public int columns() {
			return columnsOf(this.type);
		}

		/** How many numbers a column has. */
		public int rows() {
			return rowsOf(this.type);
		}

		/** int, uint, bool and lists of them. */
		public boolean whole() {
			return !this.type.startsWith("float") && !this.type.startsWith("vec") && !this.type.startsWith("mat");
		}
	}

	static boolean knows(String type) {
		return type.matches("float|int|uint|bool|[ibu]?vec[234]|mat[234](x[234])?");
	}

	static int columnsOf(String type) {
		return type.startsWith("mat") ? type.charAt(3) - '0' : 1;
	}

	static int rowsOf(String type) {
		char last = type.charAt(type.length() - 1);
		return last >= '2' && last <= '4' ? last - '0' : 1;
	}

	/** The same ones always lie in the same order, so that a program translated again is the one that was compiled before. */
	static ValueList of(Collection<Field> wanted) {
		var sorted = new TreeMap<String, Field>();
		for (Field field : wanted) sorted.put(field.name + " " + field.type + " " + field.length, field);
		List<Field> fields = new ArrayList<>();
		int end = 0;
		for (Field field : sorted.values()) {
			int rows = field.rows(), columns = field.columns();
			boolean list = field.length > 0;
			// (lists and the columns of matrices begin at every fourth number, and so do threes)
			int align = list || field.type.startsWith("mat") || rows > 2 ? FOUR : rows * NUMBER;
			int bytes = field.type.startsWith("mat") ? columns * FOUR : list ? FOUR : rows * NUMBER;
			int at = next(end, align);
			fields.add(new Field(field.name, field.type, field.length, at, list ? bytes : 0, field.start));
			end = at + bytes * Math.max(1, field.length);
		}
		return new ValueList(List.copyOf(fields), next(end, FOUR));
	}

	private static int next(int at, int step) {
		return (at + step - 1) / step * step;
	}
}
