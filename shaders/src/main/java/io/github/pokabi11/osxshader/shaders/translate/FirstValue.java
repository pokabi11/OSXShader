// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The value a shader gives one of its settings itself: "uniform vec3 tint = vec3(1.0, 0.5, 0.0);". It holds unless the game has a better one. */
final class FirstValue {
	private static final Pattern WORD = Pattern.compile("\\G\\s*(true|false|[-+]?\\s*(?:\\d+\\.?\\d*|\\.\\d+)(?:[eE][-+]?\\d+)?)[fFuU]?\\s*(?:,|$)");

	private FirstValue() {
	}

	/** One number for each part, true as 1; null if it has to be calculated. */
	static float[] of(String type, String text) {
		String list = text.strip();
		if (list.startsWith(type) && list.endsWith(")")) list = list.substring(list.indexOf('(') + 1, list.length() - 1);
		int parts = Character.isDigit(type.charAt(type.length() - 1)) ? type.charAt(type.length() - 1) - '0' : 1, found = 0, end = 0;
		if (type.startsWith("mat")) return null;
		float[] values = new float[parts];
		for (Matcher word = WORD.matcher(list); word.find(); end = word.end()) {
			if (found == parts) return null;
			String one = word.group(1).replaceAll("\\s", "");
			values[found++] = one.equals("true") ? 1 : one.equals("false") ? 0 : Float.parseFloat(one);
		}
		if (end != list.length() || found != 1 && found != parts) return null;
		if (found == 1) Arrays.fill(values, values[0]);  // vec3(0.5)
		return values;
	}
}
