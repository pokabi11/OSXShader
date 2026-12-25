// Original code of this project.
package io.github.pokabi11.osxshader.shaders.translate;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Where a program gets its corners from. Packs ask for them in the words of old OpenGL (gl_Vertex) or of OptiFine (mc_Entity); here
 * is what each word stands for, in the words of what is really there.
 *
 * @param header what has to be declared for that
 * @param corner four numbers for each word
 * @param matrices for each word; one that isn't here comes from the game's values
 * @param begin runs before the program
 * @param values of the game that the above reads, with their types
 * @param taken names that the pack can't have as well
 * @param world it draws something in the world, not over the whole screen
 * @param grey its picture only has a red, which means all four colours
 */
public record Supply(String header, Map<String, String> corner, Map<String, String> matrices, String begin, Map<String, String> values, Set<String> taken, boolean world, boolean grey) {
	/** Light in full. The game counts it from 0 to 240. */
	static final String LIT = "vec4(240.0, 240.0, 0.0, 1.0)", UNLIT = "vec4(0.0, 0.0, 0.0, 1.0)";

	/** What OpenGL gives for something that nobody set, and what Iris does for its own. */
	private static final Map<String, String> UNSET = Map.of("gl_Color", "vec4(1.0)", "gl_Normal", "vec4(0.0, 0.0, 1.0, 1.0)", "mc_Entity", "vec4(-1.0, -1.0, 0.0, 1.0)", "at_tangent", "vec4(1.0, 0.0, 0.0, 1.0)");

	/** Two triangles over a square from 0 to 1, as Iris has them: a pack may move the corners to draw only a part. */
	private static final String SQUARE = """
		const vec2 osx_square[6] = vec2[6](vec2(0.0, 0.0), vec2(1.0, 0.0), vec2(1.0, 1.0), vec2(0.0, 0.0), vec2(1.0, 1.0), vec2(0.0, 1.0));
		""", ON_SQUARE = "vec4(osx_square[gl_VertexIndex], 0.0, 1.0)";

	public static final Supply SCREEN = new Supply(SQUARE, Map.of("gl_Vertex", ON_SQUARE, "gl_MultiTexCoord0", ON_SQUARE), Map.of(), "", Map.of(), Set.of(), false, false);

	private static final String AS_IT_IS = "mat4(1.0)";
	/**
	 * For the pack's sky program, behind everything: it covers what the game leaves open between its two halves of the sky. In the
	 * colour of the fog, as there. Packs work out a direction from the depth, so it is not quite as far away as can be.
	 */
	public static final Supply BEHIND = new Supply(SQUARE, Map.of("gl_Vertex", "vec4(osx_square[gl_VertexIndex] * 2.0 - 1.0, 0.999999, 1.0)", "gl_Color", "vec4(osx_Fog_color.rgb, 1.0)"),
		Map.of("gl_ModelViewMatrix", AS_IT_IS, "gl_ProjectionMatrix", AS_IT_IS, "gl_ModelViewProjectionMatrix", AS_IT_IS), "", Map.of("gl_Fog_color", "vec4"), Set.of(), true, false);

	public Supply {
		// (sorted: the same always has the same text, by which finished translations are found again)
		corner = new TreeMap<>(corner);
		matrices = new TreeMap<>(matrices);
		values = new TreeMap<>(values);
		taken = new TreeSet<>(taken);
	}

	/** Four numbers. */
	String corner(String word) {
		// (OptiFine has the light in both)
		String asked = word.equals("gl_MultiTexCoord2") ? "gl_MultiTexCoord1" : word, given = this.corner.get(asked);
		return given != null ? given : UNSET.getOrDefault(asked, UNLIT);
	}

	/** What is asked for as this type, out of four numbers. */
	static String as(String type, String four) {
		int size = ValueList.rowsOf(type);
		if (type.equals("vec4")) return four;
		return type + "((" + four + ")." + "xyzw".substring(0, size) + ")";
	}

	static Map<String, String> map(String... pairs) {
		Map<String, String> map = new HashMap<>();
		for (int i = 0; i < pairs.length; i += 2) map.put(pairs[i], pairs[i + 1]);
		return map;
	}
}
